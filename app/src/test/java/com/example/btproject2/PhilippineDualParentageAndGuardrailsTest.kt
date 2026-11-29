package com.example.btproject2

import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.ChildLinkingEligibilityEngine
import com.example.btproject2.engine.ConsistencyValidator
import com.example.btproject2.engine.FanChartLayoutEngine
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.engine.MarriageValidationEngine
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.models.ArchivedMemberRecord
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end verification of Dual-Parentage (Biological + Legal Adoptive slots),
 * the 4 Guardrails (Single-node canvas placement, 4-parent slot cap & duplicate prevention,
 * adoptive gender lock, Art. 38 adoptive sibling ban & Dual-Ledger auto-hide/auto-show),
 * plus Tree/Fan/Hierarchy/Chronology fixes under Philippine Family Code standards.
 */
class PhilippineDualParentageAndGuardrailsTest {

    @Test
    fun `1_pureBiologicalBloodline_keepsLegalSecondaryRolesEmptyForAutoHide`() {
        val gFather = Person(id = "gf", firstName = "Roberto", lastName = "Santos", gender = "Male", birthDate = "1945-01-01", spouseId = "gm")
        val gMother = Person(id = "gm", firstName = "Elena", lastName = "Santos", gender = "Female", birthDate = "1948-01-01", spouseId = "gf")
        val father = Person(id = "f", firstName = "Marco", lastName = "Santos", gender = "Male", birthDate = "1972-03-10", fatherId = "gf", motherId = "gm", spouseId = "m")
        val mother = Person(id = "m", firstName = "Clara", lastName = "Reyes", gender = "Female", birthDate = "1974-05-12", spouseId = "f")
        val tita = Person(id = "tita", firstName = "Rosa", lastName = "Santos", gender = "Female", birthDate = "1976-08-20", fatherId = "gf", motherId = "gm")
        val child = Person(id = "ch", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "2002-02-14", fatherId = "f", motherId = "m")
        val cousin = Person(id = "cz", firstName = "Lia", lastName = "Ramos", gender = "Female", birthDate = "2003-04-11", motherId = "tita")

        val map = listOf(gFather, gMother, father, mother, tita, child, cousin).associateBy { it.id }
        val tracer = BloodlineTracer()

        val auntTrace = tracer.trace("tita", "ch", map)
        assertTrue(auntTrace.isBiologicalBloodRelated)
        assertTrue("Pure bloodline Aunt-Nephew must have empty secondaryRelationships so UI auto-hides Legal Role", auntTrace.secondaryRelationships.isEmpty())

        val cousinTrace = tracer.trace("ch", "cz", map)
        assertTrue(cousinTrace.isBiologicalBloodRelated)
        assertTrue("Pure bloodline First Cousins must have empty secondaryRelationships", cousinTrace.secondaryRelationships.isEmpty())
    }

    @Test
    fun `2_titaAdoptsNieceKeepingBirthParents_surfacesBothBloodlineAndArt38LegalRole`() {
        val lolo = Person(id = "gf", firstName = "Tomas", lastName = "Dela Cruz", gender = "Male", birthDate = "1945-01-01", spouseId = "gm")
        val lola = Person(id = "gm", firstName = "Lucia", lastName = "Ramos", gender = "Female", birthDate = "1948-01-01", spouseId = "gf")
        val juan = Person(id = "juan", firstName = "Juan", lastName = "Dela Cruz", gender = "Male", birthDate = "1972-01-01", fatherId = "gf", motherId = "gm", spouseId = "elena")
        val elena = Person(id = "elena", firstName = "Elena", lastName = "Perez", gender = "Female", birthDate = "1974-01-01", spouseId = "juan")
        val titaRosa = Person(id = "rosa", firstName = "Rosa", lastName = "Dela Cruz", gender = "Female", birthDate = "1976-01-01", fatherId = "gf", motherId = "gm")
        val maria = Person(
            id = "maria", firstName = "Maria", lastName = "Dela Cruz", gender = "Female", birthDate = "2004-06-01",
            fatherId = "juan", motherId = "elena", adoptiveMotherId = "rosa"
        )

        val map = listOf(lolo, lola, juan, elena, titaRosa, maria).associateBy { it.id }
        val trace = BloodlineTracer().trace("rosa", "maria", map)

        assertTrue(trace.isBiologicalBloodRelated)
        assertEquals(25.0, trace.sharedBloodPercentage, 0.01)
        assertEquals(3, trace.degreeOfConsanguinity)
        assertTrue("Dual-parented niece adopted by Aunt must surface Legal Adoptive secondary role", trace.secondaryRelationships.isNotEmpty())
        assertTrue(trace.secondaryRelationships.any { it.relationshipLabel.contains("Adoptive", ignoreCase = true) })
        assertTrue(trace.isMarriageProhibited)

        val marriageRes = MarriageValidationEngine().validateSpouseConnection("rosa", "maria", map)
        assertFalse(marriageRes.isAllowed)
        assertTrue(marriageRes.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP))
    }

    @Test
    fun `3_unrelatedOr6thDegreeAdoption_overridesMarriageEligibilityIntoBlocked`() {
        val gFather = Person(id = "gfa", firstName = "Mateo", lastName = "Diaz", gender = "Male", birthDate = "1920-01-01")
        val bro1 = Person(id = "b1", firstName = "Carlos", lastName = "Diaz", gender = "Male", birthDate = "1948-01-01", fatherId = "gfa")
        val bro2 = Person(id = "b2", firstName = "Arturo", lastName = "Diaz", gender = "Male", birthDate = "1950-01-01", fatherId = "gfa")
        val parent1 = Person(id = "p1", firstName = "Miguel", lastName = "Diaz", gender = "Male", birthDate = "1974-01-01", fatherId = "b1")
        val parent2 = Person(id = "p2", firstName = "Victor", lastName = "Diaz", gender = "Male", birthDate = "1976-01-01", fatherId = "b2")
        val adopter = Person(id = "adp", firstName = "Ramon", lastName = "Mendoza", gender = "Male", birthDate = "1970-01-01")
        // Second cousins (6th degree - normally allowed in PH) BOTH adopted by Ramon (Art. 38(8) blocks marriage!)
        val c2Male = Person(id = "c2m", firstName = "Paolo", lastName = "Diaz", gender = "Male", birthDate = "2000-01-01", fatherId = "p1", adoptiveFatherId = "adp")
        val c2Female = Person(id = "c2f", firstName = "Bea", lastName = "Diaz", gender = "Female", birthDate = "2001-01-01", fatherId = "p2", adoptiveFatherId = "adp")

        val map = listOf(gFather, bro1, bro2, parent1, parent2, adopter, c2Male, c2Female).associateBy { it.id }
        val trace = BloodlineTracer().trace("c2m", "c2f", map)
        assertEquals(6, trace.degreeOfConsanguinity)
        assertTrue(trace.secondaryRelationships.isNotEmpty())
        assertTrue("Art. 38(8) must override 6th-degree blood marriage eligibility", trace.isMarriageProhibited)

        val marriageRes = MarriageValidationEngine().validateSpouseConnection("c2m", "c2f", map)
        assertFalse(marriageRes.isAllowed)
        assertTrue(marriageRes.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP))
    }

    @Test
    fun `4_guardrail2_fourParentCapAndCrossSlotDuplicateRejection`() {
        val bioDad = Person(id = "bd", firstName = "Juan", gender = "Male", birthDate = "1970-01-01")
        val bioMom = Person(id = "bm", firstName = "Elena", gender = "Female", birthDate = "1972-01-01")
        val adoptDad = Person(id = "ad", firstName = "Ramon", gender = "Male", birthDate = "1968-01-01")
        val adoptMom = Person(id = "am", firstName = "Lydia", gender = "Female", birthDate = "1971-01-01")
        val spouseOfChild = Person(id = "sp", firstName = "Leo", gender = "Male", birthDate = "1998-01-01", spouseId = "ch")
        val child = Person(
            id = "ch", firstName = "Ana", gender = "Female", birthDate = "2000-01-01",
            fatherId = "bd", motherId = "bm", adoptiveFatherId = "ad", adoptiveMotherId = "am", spouseId = "sp"
        )
        val all = listOf(bioDad, bioMom, adoptDad, adoptMom, spouseOfChild, child)

        assertEquals(4, child.allParentIds().size)

        // Cannot assign bio father into adoptive father slot
        val dupBioCheck = FamilyLinkValidator.validateAdoptiveParentSlot(bioDad, child, "adoptive father", all)
        assertFalse(dupBioCheck.isValid)

        // Cannot self-adopt
        val selfCheck = FamilyLinkValidator.validateAdoptiveParentSlot(child, child, "adoptive mother", all)
        assertFalse(selfCheck.isValid)

        // Cannot assign spouse as adoptive parent
        val spouseCheck = FamilyLinkValidator.validateAdoptiveParentSlot(spouseOfChild, child, "adoptive father", all)
        assertFalse(spouseCheck.isValid)
    }

    @Test
    fun `5_guardrail3_adoptiveGenderLockDetectsLockedChildrenAndClearsOnUnlink`() {
        val adopter = Person(id = "adp_m", firstName = "Clara", gender = "Female", birthDate = "1970-01-01")
        val child = Person(id = "kid", firstName = "Lino", gender = "Male", birthDate = "2005-01-01", adoptiveMotherId = "adp_m")
        val unrelated = Person(id = "u1", firstName = "Pedro", gender = "Male", birthDate = "1995-01-01")

        val locking = FamilyLinkValidator.findAdoptiveChildrenLockingGender(adopter.id, listOf(adopter, child, unrelated))
        assertEquals(1, locking.size)
        assertEquals("kid", locking.first().first.id)

        val unlinkedChild = child.copy(adoptiveMotherId = null)
        val cleared = FamilyLinkValidator.findAdoptiveChildrenLockingGender(adopter.id, listOf(adopter, unlinkedChild, unrelated))
        assertTrue(cleared.isEmpty())
    }

    @Test
    fun `6_guardrail4_art38AdoptiveSiblingBansAcrossDualAndLegacySlots`() {
        val adopter = Person(id = "adp", firstName = "Diego", gender = "Male", birthDate = "1965-01-01", spouseId = "sp_adp")
        val adopterSpouse = Person(id = "sp_adp", firstName = "Alma", gender = "Female", birthDate = "1967-01-01", spouseId = "adp")
        val dualAdopted = Person(id = "c_dual", firstName = "Bea", gender = "Female", birthDate = "2000-01-01", fatherId = "bio_f", adoptiveFatherId = "adp")
        val legacyAdopted = Person(id = "c_leg", firstName = "Gino", gender = "Male", birthDate = "1999-01-01", fatherId = "adp", fatherRelationshipType = "Adopted")
        val bioChild = Person(id = "c_bio", firstName = "Carlo", gender = "Male", birthDate = "1998-01-01", fatherId = "adp", fatherRelationshipType = "Biological")
        val map = listOf(adopter, adopterSpouse, dualAdopted, legacyAdopted, bioChild).associateBy { it.id }

        val mve = MarriageValidationEngine()
        // Art. 38(7): dual adopted <-> bio child of adopter
        val r7 = mve.validateSpouseConnection("c_dual", "c_bio", map)
        assertFalse(r7.isAllowed)
        assertTrue(r7.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP))

        // Art. 38(8): dual adopted <-> legacy adopted child of same adopter
        val r8 = mve.validateSpouseConnection("c_dual", "c_leg", map)
        assertFalse(r8.isAllowed)
        assertTrue(r8.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP))

        // Art. 38(5): surviving/current spouse of adopter <-> dual adopted child
        val r5 = mve.validateSpouseConnection("sp_adp", "c_dual", map)
        assertFalse(r5.isAllowed)
        assertTrue(r5.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.ADOPTIVE_RELATIONSHIP))
    }

    @Test
    fun `7_childLinkingEligibility_dualAdoptionModeUnlocksParentedChildWhileDefaultStaysStrict`() {
        val bioDad = Person(id = "bd", firstName = "Juan", lastName = "Cruz", gender = "Male", birthDate = "1972-01-01")
        val bioMom = Person(id = "bm", firstName = "Elena", lastName = "Reyes", gender = "Female", birthDate = "1974-01-01")
        val adopter = Person(id = "adp", firstName = "Tita Rosa", lastName = "Cruz", gender = "Female", birthDate = "1975-01-01")
        val child = Person(id = "kid", firstName = "Maya", lastName = "Cruz", gender = "Female", birthDate = "2008-05-01", fatherId = "bd", motherId = "bm")
        val all = listOf(bioDad, bioMom, adopter, child)

        val defaultRes = ChildLinkingEligibilityEngine.evaluateCandidates(adopter, all, includeDualAdoptiveCandidates = false)
        assertFalse(defaultRes.eligible.any { it.person.id == "kid" })

        val dualRes = ChildLinkingEligibilityEngine.evaluateCandidates(adopter, all, includeDualAdoptiveCandidates = true)
        val cand = dualRes.eligible.firstOrNull { it.person.id == "kid" }
        assertNotNull(cand)
        assertFalse(cand!!.canBeBiological)
        assertEquals("Adoptive", cand.defaultRelationshipType)
    }

    @Test
    fun `8_adoptiveDeathChronologyZeroDayStrictAndNoChildbirthAgeFalseWarnings`() {
        // Adopter died BEFORE child's birth -> must BLOCK strictly (0-day grace, not 280-day paternal grace)
        val lateAdopter = Person(
            id = "adp_dead", firstName = "Mario", gender = "Male",
            birthDate = "1960-01-01", isLiving = false, deathDate = "2010-01-01"
        )
        val childBornAfter = Person(
            id = "ch_after", firstName = "Lester", gender = "Male",
            birthDate = "2010-06-01", adoptiveFatherId = "adp_dead"
        )
        val deathErr = FamilyLinkValidator.validateAdoptiveParentDeathChronology(lateAdopter, childBornAfter, "Adoptive father")
        assertNotNull("Adoptive parent passing before child birth must have zero postpartum grace", deathErr)

        // Young/Older adopter (e.g. 70 yrs old at child's birth) must NOT get biological >65 childbirth warnings
        val elderAdopter = Person(id = "elder", firstName = "Nora", gender = "Female", birthDate = "1940-01-01")
        val childAdopted = Person(id = "ch_ok", firstName = "Lia", gender = "Female", birthDate = "2012-01-01", adoptiveMotherId = "elder")
        val consistency = ConsistencyValidator().validatePerson(childAdopted, listOf(elderAdopter, childAdopted))
        assertTrue(consistency.isValid)
        assertTrue("Elder adoptive mother must NOT trigger biological childbirth warnings", consistency.warnings.none { it.message.contains("childbirth", true) })
    }

    @Test
    fun `9_generationHierarchyEngine_biologicalFirstAndNoCrossGenGen65Drift`() {
        val founder = Person(id = "r", firstName = "Lolo", gender = "Male", birthDate = "1920-01-01")
        val gen2A = Person(id = "g2a", firstName = "Tio", gender = "Male", birthDate = "1948-01-01", fatherId = "r")
        val gen2B = Person(id = "g2b", firstName = "Tia", gender = "Female", birthDate = "1950-01-01", fatherId = "r")
        val gen3 = Person(id = "g3", firstName = "Parent", gender = "Male", birthDate = "1975-01-01", fatherId = "g2a")
        // Cross-generation marriage + dual adoptive link back across generations
        val crossSpouse = Person(id = "g2b_sp", firstName = "CousinSp", gender = "Female", birthDate = "1976-01-01", fatherId = "g2b", spouseId = "gen4_m")
        val gen4 = Person(id = "gen4_m", firstName = "Marco", gender = "Male", birthDate = "1998-01-01", fatherId = "g3", spouseId = "g2b_sp", adoptiveFatherId = "g2a")

        val all = listOf(founder, gen2A, gen2B, gen3, crossSpouse, gen4)
        val gen1 = GenerationHierarchyEngine.computeGenerations1Based(all)

        val maxGen = gen1.values.maxOrNull() ?: 0
        assertTrue("Cross-gen marriage + dual adoption must never spiral into Gen 65+ drift (got Gen $maxGen)", maxGen <= 10)
        // Biological placement priority: gen4 strictly below gen3
        assertTrue((gen1["gen4_m"] ?: 0) > (gen1["g3"] ?: 0))
    }

    @Test
    fun `10_fanChartPerBranchVisited_rendersSharedAncestorsInBothCousinWedges`() {
        val ancestor = Person(id = "anc", firstName = "Shared", lastName = "Lolo", gender = "Male", birthDate = "1910-01-01")
        val aMaternal = Person(id = "am", firstName = "Lola", gender = "Female", birthDate = "1914-01-01")
        val branchA = Person(id = "ba", firstName = "Ramon", gender = "Male", birthDate = "1940-01-01", fatherId = "anc", motherId = "am")
        val branchB = Person(id = "bb", firstName = "Elena", gender = "Female", birthDate = "1942-01-01", fatherId = "anc", motherId = "am")
        val father = Person(id = "f", firstName = "Carlos", gender = "Male", birthDate = "1970-01-01", fatherId = "ba")
        val mother = Person(id = "m", firstName = "Lucia", gender = "Female", birthDate = "1972-01-01", motherId = "bb")
        val focal = Person(id = "foc", firstName = "Nico", gender = "Male", birthDate = "2000-01-01", fatherId = "f", motherId = "m")

        val all = listOf(ancestor, aMaternal, branchA, branchB, father, mother, focal)
        val res = FanChartLayoutEngine.computeLayout(
            persons = all,
            mode = FanChartLayoutEngine.FanMode.ANCESTOR_WHEEL,
            focalPersonId = "foc"
        )
        val ancestorOccurrences = res.slices.count { it.person?.id == "anc" }
        assertTrue("Shared ancestor in pedigree collapse must appear in BOTH paternal and maternal wedges (count=$ancestorOccurrences)", ancestorOccurrences >= 2)
    }

    @Test
    fun `11_treeGridSingleNodeForDualParentedChildAndArchivePreservesAdoptiveIds`() {
        val bioDad = Person(id = "bd", firstName = "Juan", gender = "Male", birthDate = "1970-01-01", spouseId = "bm")
        val bioMom = Person(id = "bm", firstName = "Elena", gender = "Female", birthDate = "1972-01-01", spouseId = "bd")
        val adopter = Person(id = "adp", firstName = "Rosa", gender = "Female", birthDate = "1974-01-01")
        val dualChild = Person(
            id = "dc", firstName = "Maya", gender = "Female", birthDate = "2002-01-01",
            fatherId = "bd", motherId = "bm", adoptiveMotherId = "adp"
        )

        val layout = TreeGridLayoutEngine.computeLayout(listOf(bioDad, bioMom, adopter, dualChild))
        val placementsForChild = layout.nodes.count { it.person.id == "dc" }
        assertEquals("Dual-parented child must render ONCE on canvas (no duplicate node)", 1, placementsForChild)

        val archived = ArchivedMemberRecord(
            id = "dc",
            person = dualChild,
            originalAdoptiveFatherId = null,
            originalAdoptiveMotherId = "adp"
        )
        assertEquals("adp", archived.originalAdoptiveMotherId)
        assertEquals("adp", archived.person.adoptiveMotherId)
    }

    @Test
    fun `12_marriedBiologicalParentsNeverTriggerFalseStepChildSecondaryRole`() {
        val kevin = Person(
            id = "kc", firstName = "Kevin Charles", lastName = "Cremen",
            gender = "Male", birthDate = "1997-08-30", maritalStatus = "Married", spouseId = "dc"
        )
        val dominique = Person(
            id = "dc", firstName = "Dominique Nicole", lastName = "Cremen",
            gender = "Female", birthDate = "1998-05-10", maritalStatus = "Married", spouseId = "kc"
        )
        val maraiah = Person(
            id = "mc", firstName = "Maraiah Queen", lastName = "Cremen",
            gender = "Female", birthDate = "2020-12-08",
            fatherId = "kc", fatherRelationshipType = "Biological",
            motherId = "dc", motherRelationshipType = "Biological"
        )
        val map = listOf(kevin, dominique, maraiah).associateBy { it.id }

        val res = BloodlineTracer().trace("mc", "kc", map)
        assertEquals("Parent / Child", res.relationshipType)
        assertEquals(1, res.degreeOfConsanguinity)
        assertTrue(
            "Married biological father and daughter must never show false Also: Step-Child role, got: ${res.secondaryRelationships}",
            res.secondaryRelationships.isEmpty()
        )
    }

    @Test
    fun `13_liveValidatorBlocksInvalidAdoptiveFatherWithClearFix`() {
        val bioDad = Person(id = "bd", firstName = "Carlos", lastName = "Reyes", gender = "Male", birthDate = "1972-01-01")
        val femaleCandidate = Person(id = "f1", firstName = "Elena", lastName = "Santos", gender = "Female", birthDate = "1975-01-01")
        val childDraft = MemberFormLiveValidator.MemberFormDraft(
            existingPersonId = "c1",
            firstName = "Maya",
            lastName = "Reyes",
            gender = "Female",
            birthDate = "2002-05-05",
            father = bioDad,
            adoptiveFather = femaleCandidate
        )

        val summary = MemberFormLiveValidator.validateMemberFormLive(
            draft = childDraft,
            allMembers = listOf(bioDad, femaleCandidate),
            touchedFields = emptySet(),
            enforceAllRequiredOnStep = null
        )
        val issue = summary.issueFor(MemberFormLiveValidator.FIELD_ADOPTIVE_FATHER)
        assertNotNull("Invalid female adoptive father must emit an inline guard issue", issue)
        assertEquals(MemberFormLiveValidator.FixActionType.CLEAR_ADOPTIVE_FATHER, issue?.fixType)
        assertEquals(1, issue?.stepIndex)
    }
}
