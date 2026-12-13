package com.example.btproject2

import com.example.btproject2.engine.MergeBridgeValidator
import com.example.btproject2.engine.MergeSimulationEngine
import com.example.btproject2.models.ClanMergeRequest
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.NotificationRecord
import com.example.btproject2.models.Person
import com.example.btproject2.utils.NotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Comprehensive unit test suite covering:
 * - Smart 3-Tier Bridge Filtering (Eligible, Policy 1 Review, Excluded with exact reasons)
 * - Strict Marriage rules (18+, maritalStatus=="Married" even with blank spouseId, Separated, lifespan, zero Policy 1 bypass)
 * - Biological Parent & Child (unmarried co-parents, age bounds, Policy 1 Pedigree Collapse gate & simulation)
 * - Legal Adoptive Parent & Child under RA 11642 (dual 4-parent support leaving birth parents untouched)
 * - Strict Same Relative identity checks (name, vital status, birth diff, child paradox)
 * - Merge Request notification category filtering & FamilyTree bridge flag persistence
 */
class MergeNotificationsAndBridgeFilteringTest {

    private lateinit var validator: MergeBridgeValidator
    private lateinit var simEngine: MergeSimulationEngine

    @Before
    fun setUp() {
        validator = MergeBridgeValidator()
        simEngine = MergeSimulationEngine()
    }

    // =========================================================================
    // 1. MARRIAGE (HUSBAND & WIFE) — STRICT LEGAL RULES
    // =========================================================================

    @Test
    fun marriage_blocksMarriedStatusEvenWhenSpouseIdIsBlank() {
        val marriedNoLink = Person(
            id = "m1", firstName = "Rizaldy", lastName = "Ojeda", gender = "Male",
            birthDate = "1977-01-01", maritalStatus = "Married", spouseId = null
        )
        val singleWoman = Person(
            id = "f1", firstName = "Clarisse", lastName = "Javier", gender = "Female",
            birthDate = "1982-01-01", maritalStatus = "Single"
        )
        val map = mapOf(marriedNoLink.id to marriedNoLink, singleWoman.id to singleWoman)

        val res = validator.validateSpousalUnion(marriedNoLink, singleWoman, map)
        assertFalse("maritalStatus == Married must block marriage even with blank spouseId", res.isAllowed)
        assertTrue(res.shortReason.contains("Already married", ignoreCase = true))
    }

    @Test
    fun marriage_blocksLegallySeparatedAndAllowsWidowedOrAnnulled() {
        val separated = Person(
            id = "s1", firstName = "Marco", lastName = "Cruz", gender = "Male",
            birthDate = "1980-01-01", maritalStatus = "Separated"
        )
        val widowed = Person(
            id = "w1", firstName = "Mateo", lastName = "Ojeda", gender = "Male",
            birthDate = "1978-01-01", maritalStatus = "Widowed"
        )
        val annulled = Person(
            id = "a1", firstName = "Elena", lastName = "Reyes", gender = "Female",
            birthDate = "1982-01-01", maritalStatus = "Annulled"
        )
        val map = mapOf(separated.id to separated, widowed.id to widowed, annulled.id to annulled)

        val sepRes = validator.validateSpousalUnion(separated, annulled, map)
        assertFalse("Legal separation does not dissolve marriage bond", sepRes.isAllowed)
        assertTrue(sepRes.shortReason.contains("separated", ignoreCase = true))

        val validRes = validator.validateSpousalUnion(widowed, annulled, map)
        assertTrue("Widowed + Annulled opposite-gender adults must be eligible", validRes.isAllowed)
    }

    @Test
    fun marriage_blocksLifespanMismatchAndBlankGender() {
        val deceased1990 = Person(
            id = "d1", firstName = "Lolo", lastName = "Mateo", gender = "Male",
            birthDate = "1930-01-01", deathDate = "1990-01-01", isLiving = false, maritalStatus = "Widowed"
        )
        val born2001 = Person(
            id = "b1", firstName = "Clarisse", lastName = "Javier", gender = "Female",
            birthDate = "2001-01-01", maritalStatus = "Single"
        )
        val blankGender = Person(
            id = "bg1", firstName = "Sam", lastName = "Reyes", gender = "",
            birthDate = "1995-01-01", maritalStatus = "Single"
        )
        val map = mapOf(deceased1990.id to deceased1990, born2001.id to born2001, blankGender.id to blankGender)

        val lifeRes = validator.validateSpousalUnion(deceased1990, born2001, map)
        assertFalse("Passed away before birth must be blocked", lifeRes.isAllowed)
        assertTrue(lifeRes.shortReason.contains("Passed away", ignoreCase = true))

        val genderRes = validator.validateSpousalUnion(blankGender, born2001, map)
        assertFalse("Blank gender must be blocked for marriage", genderRes.isAllowed)
        assertTrue(genderRes.shortReason.contains("gender", ignoreCase = true))
    }

    @Test
    fun marriage_hasZeroPedigreeCollapseExceptionForCloseRelatives() {
        val dad = Person(id = "p1", firstName = "Dad", lastName = "Santos", gender = "Male", birthDate = "1970-01-01")
        val mom = Person(id = "p2", firstName = "Mom", lastName = "Santos", gender = "Female", birthDate = "1972-01-01")
        val brother = Person(id = "b1", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "1995-01-01", fatherId = "p1", motherId = "p2")
        val sister = Person(id = "s1", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "1997-01-01", fatherId = "p1", motherId = "p2")
        val map = mapOf(dad.id to dad, mom.id to mom, brother.id to brother, sister.id to sister)

        val res = validator.validateSpousalUnion(brother, sister, map)
        assertFalse("Marriage between siblings must be strictly blocked", res.isAllowed)
        assertFalse("Marriage must NEVER offer Policy 1 Pedigree Collapse confirmation", res.requiresPedigreeCollapseConfirmation)
    }

    // =========================================================================
    // 2. BIOLOGICAL PARENT & CHILD — UNMARRIED CO-PARENTS + POLICY 1 GATE
    // =========================================================================

    @Test
    fun parentChildBio_marriedMotherAllowedAsUnmarriedCoParentWithoutMarriageLink() {
        val fatherA = Person(id = "a_dad", firstName = "Junnie", lastName = "Ojeda", gender = "Male", birthDate = "2000-01-01", maritalStatus = "Single")
        val childA = Person(id = "a_child", firstName = "Noele", lastName = "Javier", gender = "Female", birthDate = "2018-01-01", fatherId = "a_dad")

        val husbandB = Person(id = "b_hub", firstName = "Mark", lastName = "Cayatano", gender = "Male", birthDate = "1999-01-01", spouseId = "b_mom", maritalStatus = "Married")
        val motherB = Person(id = "b_mom", firstName = "Angelica", lastName = "Cayatano", gender = "Female", birthDate = "2000-01-01", spouseId = "b_hub", maritalStatus = "Married")

        val sim = simEngine.simulate(
            tree1Members = listOf(fatherA, childA),
            tree2Members = listOf(husbandB, motherB),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
                personAId = childA.id,
                personBId = motherB.id,
                parentIsTreeB = true,
                isAdoptiveParent = false
            )
        )

        assertTrue("Married biological mother must stay eligible for unmarried co-parent bridge: ${sim.blockReason}", sim.isSafe)
        val simChild = sim.simulatedMembers.first { it.firstName == "Noele" }
        val simFather = sim.simulatedMembers.first { it.firstName == "Junnie" }
        val simMother = sim.simulatedMembers.first { it.firstName == "Angelica" }
        val simHusband = sim.simulatedMembers.first { it.firstName == "Mark" }

        assertEquals(simFather.id, simChild.fatherId)
        assertEquals(simMother.id, simChild.motherId)
        assertEquals("Biological", simChild.motherRelationshipType)
        assertNull("Unmarried biological father must NOT gain a marriage link", simFather.spouseId)
        assertEquals("Mother's existing lawful marriage must remain untouched", simHusband.id, simMother.spouseId)
    }

    @Test
    fun parentChildBio_pedigreeCollapseTriggersReviewTierAndRequiresExplicitPolicy1Confirmation() {
        // Shared hub context: Grandpa -> Daughter -> Granddaughter; Child has biological mother = Granddaughter
        val grandpa = Person(id = "gp", firstName = "Mateo", lastName = "Ojeda", gender = "Male", birthDate = "1960-01-01")
        val mom = Person(id = "m1", firstName = "Rosa", lastName = "Ojeda", gender = "Female", birthDate = "1982-01-01", fatherId = "gp")
        val granddaughter = Person(id = "gd", firstName = "Lia", lastName = "Ojeda", gender = "Female", birthDate = "2002-01-01", motherId = "m1")
        val baby = Person(id = "baby", firstName = "Baby", lastName = "Ojeda", gender = "Male", birthDate = "2022-01-01", motherId = "gd")

        val map = listOf(grandpa, mom, granddaughter, baby).associateBy { it.id }

        // Without confirmation: blocked with Policy 1 review flag
        val unconfirmed = validator.validateParentChildLink(
            proposedParent = grandpa,
            proposedChild = baby,
            combinedMap = map,
            isAdoptiveParent = false,
            allowPedigreeCollapseConfirmed = false
        )
        assertFalse(unconfirmed.isAllowed)
        assertTrue("Close-relative biological co-parents must trigger Policy 1 review", unconfirmed.requiresPedigreeCollapseConfirmation)

        // Partition puts grandpa in PEDIGREE_REVIEW tier (not hidden, not blindly eligible)
        val part = validator.partitionBridgeCandidates(
            sideMembers = listOf(grandpa),
            oppositeMembers = listOf(mom, granddaughter, baby),
            isSideA = false,
            mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
            parentIsTreeB = true,
            isAdoptiveParent = false,
            otherSelected = baby
        )
        assertEquals(0, part.eligible.size)
        assertEquals(1, part.review.size)
        assertEquals(0, part.excluded.size)
        assertTrue(part.review.first().reviewPrompt.isNotBlank())

        // Confirmed Policy 1 in unified map allows the biological link as warning-only (zero marriage)
        val confirmedCheck = validator.validateParentChildLink(
            proposedParent = grandpa,
            proposedChild = baby,
            combinedMap = map,
            isAdoptiveParent = false,
            allowPedigreeCollapseConfirmed = true
        )
        assertTrue("Confirmed Policy 1 biological birth must be allowed: ${confirmedCheck.reason}", confirmedCheck.isAllowed)
        assertTrue("Confirmed Policy 1 biological birth must carry warning-only flag", confirmedCheck.isWarningOnly)

        // Simulation WITH Policy 1 confirmation succeeds, sets isVerifiedConsanguineousBirth, and creates ZERO marriage link
        val confirmedSim = simEngine.simulate(
            tree1Members = listOf(mom, granddaughter, baby),
            tree2Members = listOf(grandpa),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
                personAId = baby.id,
                personBId = grandpa.id,
                parentIsTreeB = true,
                allowPedigreeCollapseConfirmed = true
            )
        )
        assertTrue("Confirmed Policy 1 biological birth must succeed: ${confirmedSim.blockReason}", confirmedSim.isSafe)
        val simBaby = confirmedSim.simulatedMembers.first { it.firstName == "Baby" }
        val simGrandpa = confirmedSim.simulatedMembers.first { it.firstName == "Mateo" }
        val simGd = confirmedSim.simulatedMembers.first { it.firstName == "Lia" }
        assertTrue("Child must be marked verified consanguineous birth", simBaby.isVerifiedConsanguineousBirth)
        assertEquals(simGrandpa.id, simBaby.fatherId)
        assertEquals(simGd.id, simBaby.motherId)
        assertNull("No marriage link may be created on Policy 1 birth", simGrandpa.spouseId)
        assertNull("No marriage link may be created on Policy 1 birth", simGd.spouseId)
    }

    // =========================================================================
    // 3. ADOPTIVE PARENT & CHILD (RA 11642 — DUAL 4-PARENT SUPPORT)
    // =========================================================================

    @Test
    fun parentChildAdoptive_allowsChildWithBothBioParentsAndEnforcesRA11642AgeGap() {
        val bioDad = Person(id = "bd", firstName = "BioDad", lastName = "Ojeda", gender = "Male", birthDate = "1985-01-01")
        val bioMom = Person(id = "bm", firstName = "BioMom", lastName = "Ojeda", gender = "Female", birthDate = "1987-01-01")
        val childWithBothBio = Person(
            id = "c1", firstName = "Pichi", lastName = "Ojeda", gender = "Female",
            birthDate = "2020-01-01", fatherId = "bd", motherId = "bm"
        )
        val youngAdopter = Person(id = "ya", firstName = "YoungAunt", lastName = "Javier", gender = "Female", birthDate = "2008-01-01") // age 18, only 12 yrs older (<16)
        val validAdopter = Person(id = "va", firstName = "TitaGrace", lastName = "Javier", gender = "Female", birthDate = "1990-01-01") // 30 yrs older (>=16)

        // In BIOLOGICAL mode, childWithBothBio is EXCLUDED with helpful hint to switch to Adoptive
        val bioPart = validator.partitionBridgeCandidates(
            sideMembers = listOf(childWithBothBio),
            oppositeMembers = listOf(validAdopter),
            isSideA = true,
            mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
            parentIsTreeB = true,
            isAdoptiveParent = false
        )
        assertEquals(0, bioPart.eligible.size)
        assertEquals(1, bioPart.excluded.size)
        assertTrue(bioPart.excluded.first().reason.contains("Adoptive", ignoreCase = true))

        // In ADOPTIVE mode, childWithBothBio IS ELIGIBLE while youngAdopter (<16 yr gap) is EXCLUDED
        val adoptChildPart = validator.partitionBridgeCandidates(
            sideMembers = listOf(childWithBothBio),
            oppositeMembers = listOf(youngAdopter, validAdopter),
            isSideA = true,
            mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
            parentIsTreeB = true,
            isAdoptiveParent = true
        )
        assertEquals(1, adoptChildPart.eligible.size)

        val adoptParentPart = validator.partitionBridgeCandidates(
            sideMembers = listOf(youngAdopter, validAdopter),
            oppositeMembers = listOf(bioDad, bioMom, childWithBothBio),
            isSideA = false,
            mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
            parentIsTreeB = true,
            isAdoptiveParent = true,
            otherSelected = childWithBothBio
        )
        assertEquals(1, adoptParentPart.eligible.size)
        assertEquals(validAdopter.id, adoptParentPart.eligible.first().person.id)
        assertEquals(1, adoptParentPart.excluded.size)
        assertTrue(adoptParentPart.excluded.first().reason.contains("16", ignoreCase = true))

        // Simulation attaches adoptiveMotherId while keeping fatherId and motherId 100% intact!
        val sim = simEngine.simulate(
            tree1Members = listOf(bioDad, bioMom, childWithBothBio),
            tree2Members = listOf(validAdopter),
            config = MergeSimulationEngine.BridgeConfig(
                mode = MergeBridgeValidator.BridgeMode.PARENT_CHILD,
                personAId = childWithBothBio.id,
                personBId = validAdopter.id,
                parentIsTreeB = true,
                isAdoptiveParent = true
            )
        )
        assertTrue(sim.blockReason ?: "", sim.isSafe)
        val simChild = sim.simulatedMembers.first { it.firstName == "Pichi" }
        val simBioDad = sim.simulatedMembers.first { it.firstName == "BioDad" }
        val simBioMom = sim.simulatedMembers.first { it.firstName == "BioMom" }
        val simAdoptMom = sim.simulatedMembers.first { it.firstName == "TitaGrace" }

        assertEquals("Biological father must stay untouched", simBioDad.id, simChild.fatherId)
        assertEquals("Biological mother must stay untouched", simBioMom.id, simChild.motherId)
        assertEquals("Adoptive mother slot must be linked", simAdoptMom.id, simChild.adoptiveMotherId)
        assertTrue(sim.bridgeDescription.contains("Adoptive", ignoreCase = true))
    }

    // =========================================================================
    // 4. SAME RELATIVE (SHARED_ANCESTOR) — STRICT IDENTITY & PARTITIONING
    // =========================================================================

    @Test
    fun sameRelative_enforcesNameVitalStatusAndChildChronologyParadox() {
        val noeleA = Person(id = "a1", firstName = "Noele Rose", lastName = "Javier", gender = "Female", birthDate = "2015-05-01", isLiving = true)
        val noeleB = Person(id = "b1", firstName = "Noele Rose", lastName = "Ojeda", gender = "Female", birthDate = "2015-05-01", isLiving = true)
        val differentName = Person(id = "b2", firstName = "Clarisse", lastName = "Javier", gender = "Female", birthDate = "2015-05-01", isLiving = true)
        val deceasedConflict = Person(id = "b3", firstName = "Noele Rose", lastName = "Javier", gender = "Female", birthDate = "2015-05-01", isLiving = false, deathDate = "2024-01-01")

        val map = listOf(noeleA, noeleB, differentName, deceasedConflict).associateBy { it.id }

        assertTrue(validator.validateSharedAncestor(noeleA, noeleB, map).isAllowed)
        assertFalse(validator.validateSharedAncestor(noeleA, differentName, map).isAllowed)
        val deceasedCheck = validator.validateSharedAncestor(noeleA, deceasedConflict, map)
        assertFalse("Unconfirmed vital status mismatch requires review confirmation", deceasedCheck.isAllowed)
        assertTrue("Vital status mismatch surfaces as Amber PROFILE_REVIEW", deceasedCheck.requiresProfileReviewConfirmation)
        assertTrue(
            "Confirmed vital status mismatch allows merge with chosen primary",
            validator.validateSharedAncestor(noeleA, deceasedConflict, map, allowProfileReviewConfirmed = true).isAllowed
        )

        // Partition surfaces exact match in eligible, vital-status mismatch in review (PROFILE_REVIEW), and different name in excluded
        val partB = validator.partitionBridgeCandidates(
            sideMembers = listOf(noeleB, differentName, deceasedConflict),
            oppositeMembers = listOf(noeleA),
            isSideA = false,
            mode = MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR,
            otherSelected = noeleA
        )
        assertEquals(1, partB.eligible.size)
        assertEquals(noeleB.id, partB.eligible.first().person.id)
        assertEquals(1, partB.review.size)
        assertEquals(deceasedConflict.id, partB.review.first().person.id)
        assertEquals(MergeBridgeValidator.CandidateTier.PROFILE_REVIEW, partB.review.first().tier)
        assertEquals(1, partB.excluded.size)
        assertEquals(differentName.id, partB.excluded.first().person.id)
    }

    // =========================================================================
    // 5. MERGE NOTIFICATIONS CATEGORY & FAMILY TREE PERSISTENCE FLAGS
    // =========================================================================

    @Test
    fun mergeNotifications_appearUnderAccessAndAllFiltersAndTreePersistsBridgeFlags() {
        val approved = NotificationRecord(
            id = "n1", treeId = "t1", userId = "u1",
            title = "Merge Request Approved!",
            message = "Tap to continue straight to Step 2: Set Bridge.",
            type = "CLAN_MERGE_REQUEST", targetId = "req_123", timestamp = 3000L
        )
        val declined = NotificationRecord(
            id = "n2", treeId = "t1", userId = "u1",
            title = "Merge Request Declined",
            message = "Declined by owner.",
            type = "CLAN_MERGE_REQUEST", targetId = "req_456", timestamp = 2000L
        )

        val accessFiltered = NotificationHelper.filterNotifications(listOf(declined, approved), NotificationHelper.CATEGORY_ACCESS)
        assertEquals(2, accessFiltered.size)
        assertEquals("n1", accessFiltered.first().id)

        val req = ClanMergeRequest(id = "req_123", status = ClanMergeRequest.STATUS_APPROVED, expiresAt = System.currentTimeMillis() + 60_000L)
        assertTrue(req.canUnlockSynthesis())

        val tree = FamilyTree(
            id = "clan1",
            name = "Ojeda – Javier Clan",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            bridgeParentIsAdoptive = true,
            bridgeAllowPedigreeCollapse = true
        )
        assertTrue(tree.bridgeParentIsAdoptive)
        assertTrue(tree.bridgeAllowPedigreeCollapse)
    }
}
