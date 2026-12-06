package com.example.btproject2

import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.ChildLinkingEligibilityEngine
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.KinshipTitleHelper
import com.example.btproject2.engine.MemberLinkingEligibilityEngine
import com.example.btproject2.engine.RelativeAdoptionRuleEngine
import com.example.btproject2.models.Person
import com.example.btproject2.service.FamilyRelationshipService
import com.example.btproject2.utils.AddChildBiologicalParentDialogHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comprehensive unit test suite verifying Global Relative Adoption under Philippine Law
 * (Republic Act No. 11642 Sec. 4, 21, 22(h), 41–42 & Family Code Arts. 37–38) and
 * Strict Biological-Only UI/Picker Isolation across KinTrace.
 */
class RelativeAdoptionRA11642Test {

    private val bloodlineTracer = BloodlineTracer()
    private val service = FamilyRelationshipService()

    private fun buildSantosClan(): List<Person> {
        val loloJose = Person(id = "jose", firstName = "Jose", lastName = "Santos", gender = "Male", birthDate = "1952-03-10", spouseId = "elena", maritalStatus = "Married", treeId = "t1")
        val lolaElena = Person(id = "elena", firstName = "Elena", lastName = "Santos", gender = "Female", birthDate = "1954-07-15", spouseId = "jose", maritalStatus = "Married", treeId = "t1")

        // 3 children of Jose & Elena: Roberto (birth father of Mateo), Tito Marco (uncle), Tita Ana (aunt), plus Young Uncle Nico (24)
        val roberto = Person(id = "roberto", firstName = "Roberto", lastName = "Santos", gender = "Male", birthDate = "1980-02-11", fatherId = "jose", motherId = "elena", spouseId = "liza", maritalStatus = "Married", treeId = "t1")
        val liza = Person(id = "liza", firstName = "Liza", lastName = "Santos", gender = "Female", birthDate = "1982-06-20", spouseId = "roberto", maritalStatus = "Married", treeId = "t1")
        val mateo = Person(id = "mateo", firstName = "Mateo", lastName = "Santos", gender = "Male", birthDate = "2012-05-01", fatherId = "roberto", motherId = "liza", treeId = "t1")

        val marco = Person(id = "marco", firstName = "Marco", lastName = "Santos", gender = "Male", birthDate = "1978-04-08", fatherId = "jose", motherId = "elena", spouseId = "clara", maritalStatus = "Married", treeId = "t1")
        val clara = Person(id = "clara", firstName = "Clara", lastName = "Santos", gender = "Female", birthDate = "1980-09-12", spouseId = "marco", maritalStatus = "Married", treeId = "t1")

        // Tita Ana (40, b. 1986) married to younger husband Paolo (28, b. 1998) — Paolo is Lucas's step-father!
        val ana = Person(id = "ana", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "1986-01-19", fatherId = "jose", motherId = "elena", spouseId = "paolo", maritalStatus = "Married", treeId = "t1")
        val paolo = Person(id = "paolo", firstName = "Paolo", lastName = "Lopez", gender = "Male", birthDate = "1998-03-04", spouseId = "ana", maritalStatus = "Married", treeId = "t1")
        val lucas = Person(id = "lucas", firstName = "Lucas", lastName = "Santos", gender = "Male", birthDate = "2012-08-14", motherId = "ana", treeId = "t1")

        // Young Uncle Nico (born 2002 -> age 24 in 2026) and Close-Age Uncle Ben (born 1998 -> 14-yr gap to Mateo)
        val nico = Person(id = "nico", firstName = "Nico", lastName = "Santos", gender = "Male", birthDate = "2002-11-15", fatherId = "jose", motherId = "elena", maritalStatus = "Single", treeId = "t1")
        val ben = Person(id = "ben", firstName = "Ben", lastName = "Santos", gender = "Male", birthDate = "1998-02-01", fatherId = "jose", motherId = "elena", maritalStatus = "Single", treeId = "t1")

        // 1st Cousin Sophia (daughter of Marco & Clara, b. 1995 -> age 31) and 1st Cousin's child Baby Mia (daughter of Mateo? No, daughter of Cousin Carlo b. 1994)
        val sophia = Person(id = "sophia", firstName = "Sophia", lastName = "Santos", gender = "Female", birthDate = "1995-05-10", fatherId = "marco", motherId = "clara", maritalStatus = "Single", treeId = "t1")
        val carlo = Person(id = "carlo", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "1996-03-15", fatherId = "roberto", motherId = "liza", maritalStatus = "Single", treeId = "t1")
        val mia = Person(id = "mia", firstName = "Mia", lastName = "Santos", gender = "Female", birthDate = "2020-07-07", fatherId = "carlo", treeId = "t1")

        return listOf(loloJose, lolaElena, roberto, liza, mateo, marco, clara, ana, paolo, lucas, nico, ben, sophia, carlo, mia)
    }

    @Test
    fun `1 uncle and auntie jointly adopt sibling child preserving 25pct blood and dual-tie titles`() {
        val clan = buildSantosClan()
        val marco = clan.first { it.id == "marco" }
        val clara = clan.first { it.id == "clara" }
        val mateo = clan.first { it.id == "mateo" }

        val eval = RelativeAdoptionRuleEngine.evaluateAdoption(marco, mateo, clan)
        assertTrue("Tito Marco + Tita Clara adopting Nephew Mateo must pass RA 11642: ${eval.shortReason}", eval.isAllowed)
        assertEquals(RelativeAdoptionRuleEngine.AdoptionClassification.RELATIVE_4TH_DEGREE, eval.classification)
        assertEquals("Clara must be auto-included as mandatory joint spouse under Sec. 21", "clara", eval.requiredJointSpouse?.id)
        assertEquals(3, eval.bioTie.civilDegree)
        assertEquals(25.0, eval.bioTie.sharedBloodPct, 0.01)
        assertEquals("RELATIVE ADOPT", eval.nodeCardBadge)

        // After linking into dedicated adoptive slots, birth parents & 25% blood remain untouched
        val adoptedMateo = mateo.copy(adoptiveFatherId = "marco", adoptiveMotherId = "clara")
        val updatedClan = clan.map { if (it.id == "mateo") adoptedMateo else it }
        assertEquals("roberto", adoptedMateo.fatherId)
        assertEquals("liza", adoptedMateo.motherId)

        val trace = bloodlineTracer.trace("marco", "mateo", updatedClan.associateBy { it.id })
        assertTrue("Biological bloodline between Uncle Marco & Mateo must stay intact", trace.isBiologicalBloodRelated)
        assertEquals(25.0, trace.sharedBloodPercentage, 0.01)

        // Dual-tie kinship titles (both perspectives!)
        val uncleTitle = KinshipTitleHelper.resolveTitle(target = marco, focal = adoptedMateo, allMembers = updatedClan)
        val uncleSub = KinshipTitleHelper.resolveSubtitle(target = marco, focal = adoptedMateo, allMembers = updatedClan)
        assertTrue("Must show both Adoptive Father & Bio Uncle: $uncleTitle", uncleTitle.contains("ADOPTIVE FATHER") && uncleTitle.contains("UNCLE"))
        assertTrue("Subtitle must show 25% blood & uncle: $uncleSub", uncleSub.contains("25%") && uncleSub.contains("Uncle"))
        val nephewTitle = KinshipTitleHelper.resolveTitle(target = adoptedMateo, focal = marco, allMembers = updatedClan)
        assertTrue("Must show both Adoptive Son & Bio Nephew: $nephewTitle", nephewTitle.contains("ADOPTIVE SON") && nephewTitle.contains("NEPHEW"))
    }

    @Test
    fun `2 uncle adopting nephew with missing birth father saves strictly to adoptiveFatherId without sibling co-parent collision`() {
        val clan = buildSantosClan()
        val singleUncle = clan.first { it.id == "marco" }.copy(spouseId = null, maritalStatus = "Single")
        val sisterMom = clan.first { it.id == "ana" }.copy(spouseId = null, maritalStatus = "Single")
        val nephewNoDad = Person(id = "nephew_nodad", firstName = "Leo", lastName = "Santos", gender = "Male", birthDate = "2014-04-04", fatherId = null, motherId = "ana", treeId = "t1")
        val tree = (clan.filterNot { it.id in setOf("marco", "ana", "clara", "paolo") } + listOf(singleUncle, sisterMom, nephewNoDad)).associateBy { it.id }

        val res = service.addAdoptiveParent(
            childId = "nephew_nodad",
            parentId = "marco",
            tree = tree,
            role = FamilyRelationshipService.ParentRole.FATHER
        )
        assertTrue("Uncle adopting sister's son with blank fatherId must succeed: ${res.message}", res.isSuccess)
        val saved = res.data!!["nephew_nodad"]!!
        assertNull("Biological fatherId must remain null (never overwritten by uncle)", saved.fatherId)
        assertEquals("ana", saved.motherId)
        assertEquals("marco", saved.adoptiveFatherId)
    }

    @Test
    fun `3 married auntie with younger husband is blocked from adopting nephew by RA 11642 Sec 21 joint-spouse rule`() {
        val clan = buildSantosClan()
        val ana = clan.first { it.id == "ana" }     // b. 1986 (age 40, 26-yr gap to Mateo)
        val mateo = clan.first { it.id == "mateo" } // b. 2012 (age 14, Paolo b. 1998 is only 14 yrs older!)

        val eval = RelativeAdoptionRuleEngine.evaluateAdoption(ana, mateo, clan, enforceJointSpouse = true)
        assertFalse("Tita Ana + Paolo must be blocked because joint spouse Paolo is only 14 yrs older than Mateo", eval.isAllowed)
        assertTrue("Block reason must cite Joint spouse Paolo & Sec. 21: ${eval.shortReason}", eval.shortReason.contains("Paolo") && eval.shortReason.contains("16"))
    }

    @Test
    fun `4 step-parent exception allows younger husband to adopt wife biological son with 14-year gap`() {
        val clan = buildSantosClan()
        val paolo = clan.first { it.id == "paolo" } // b. 1998 (age 28 >= 25), married to Ana
        val lucas = clan.first { it.id == "lucas" } // b. 2012 (age 14, bio son of Ana -> 14-yr gap to Paolo!)

        val eval = RelativeAdoptionRuleEngine.evaluateAdoption(paolo, lucas, clan, enforceJointSpouse = true)
        assertTrue("Step-father Paolo adopting wife Ana's bio son Lucas must pass RA 11642 Sec. 21(a): ${eval.shortReason}", eval.isAllowed)
        assertTrue("Must flag step-parent waiver", eval.isStepParentWaiver)
        assertEquals(RelativeAdoptionRuleEngine.AdoptionClassification.STEP_PARENT, eval.classification)
        assertNull("Step-parent does not force biological parent into an adoptive slot", eval.requiredJointSpouse)
        assertEquals("STEP-ADOPTED", eval.nodeCardBadge)
    }

    @Test
    fun `5 first cousin adopting first cousin child is allowed as Extended Relative 5th degree`() {
        val clan = buildSantosClan()
        val sophia = clan.first { it.id == "sophia" } // b. 1995 (age 31), 1st cousin of Carlo
        val mia = clan.first { it.id == "mia" }       // b. 2020 (age 6, 25-yr gap), daughter of Carlo -> 5th degree!

        val eval = RelativeAdoptionRuleEngine.evaluateAdoption(sophia, mia, clan)
        assertTrue("1st cousin Sophia adopting 1st cousin Carlo's daughter Mia must pass RA 11642: ${eval.shortReason}", eval.isAllowed)
        assertEquals(RelativeAdoptionRuleEngine.AdoptionClassification.EXTENDED_RELATIVE_5TH_PLUS, eval.classification)
        assertEquals(5, eval.bioTie.civilDegree)
        assertEquals(6.25, eval.bioTie.sharedBloodPct, 0.01)
    }

    @Test
    fun `6 grandparent adopting grandchild is allowed as Relative Adoption 2nd degree preserving 25pct blood`() {
        val clan = buildSantosClan()
        val loloJose = clan.first { it.id == "jose" }
        val mateo = clan.first { it.id == "mateo" }

        val eval = RelativeAdoptionRuleEngine.evaluateAdoption(loloJose, mateo, clan)
        assertTrue("Lolo Jose + Lola Elena adopting grandson Mateo must pass RA 11642: ${eval.shortReason}", eval.isAllowed)
        assertEquals(RelativeAdoptionRuleEngine.AdoptionClassification.RELATIVE_4TH_DEGREE, eval.classification)
        assertEquals("elena", eval.requiredJointSpouse?.id)
        assertEquals(2, eval.bioTie.civilDegree)
        assertEquals(25.0, eval.bioTie.sharedBloodPct, 0.01)
    }

    @Test
    fun `7 young uncle under 25 and close-age uncle under 16-year gap are strictly blocked`() {
        val clan = buildSantosClan()
        val nico = clan.first { it.id == "nico" }   // b. 2002 (age 24 < 25)
        val ben = clan.first { it.id == "ben" }     // b. 1998 (age 28 >= 25, but only 14 yrs older than Mateo b. 2012)
        val mateo = clan.first { it.id == "mateo" }
        val mia = clan.first { it.id == "mia" }     // b. 2020 (18-yr gap from Nico, but Nico is still < 25!)

        val nicoEval = RelativeAdoptionRuleEngine.evaluateAdoption(nico, mia, clan)
        assertFalse("Uncle under 25 must be blocked by RA 11642 Sec. 21(a)", nicoEval.isAllowed)
        assertTrue("Reason must state minimum age 25: ${nicoEval.shortReason}", nicoEval.shortReason.contains("25"))

        val benEval = RelativeAdoptionRuleEngine.evaluateAdoption(ben, mateo, clan)
        assertFalse("Non-step-parent uncle with 14-yr gap must be blocked by RA 11642 Sec. 21(a)", benEval.isAllowed)
        assertTrue("Reason must state 16-year gap: ${benEval.shortReason}", benEval.shortReason.contains("16"))
    }

    @Test
    fun `8 deceased adopter age-at-death under 25 and passing before child birth are strictly blocked`() {
        val clan = buildSantosClan()
        val mateo = clan.first { it.id == "mateo" } // b. 2012-05-01

        val passedYoung = Person(id = "late_young", firstName = "Dante", lastName = "Santos", gender = "Male", birthDate = "1991-01-01", isLiving = false, deathDate = "2014-01-01", treeId = "t1")
        val youngEval = RelativeAdoptionRuleEngine.evaluateAdoption(passedYoung, mateo, clan + passedYoung)
        assertFalse("Deceased adopter who passed away at age 23 must be blocked", youngEval.isAllowed)

        val passedBeforeBirth = Person(id = "late_before", firstName = "Ramon", lastName = "Santos", gender = "Male", birthDate = "1970-01-01", isLiving = false, deathDate = "2010-06-01", treeId = "t1")
        val chronoEval = RelativeAdoptionRuleEngine.evaluateAdoption(passedBeforeBirth, mateo, clan + passedBeforeBirth)
        assertFalse("Deceased adopter who passed away before child's birth must be blocked", chronoEval.isAllowed)
    }

    @Test
    fun `9 strict biological-only mode completely hides adoptive UI and picker adoptive candidates`() {
        val bioPlan = AddChildBiologicalParentDialogHelper.resolveParentFormUiPlan(
            childModeExtra = AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL,
            presetIsAdoptive = false,
            hasExistingAdoptiveParent = true,
            hasExistingBirthParent = true
        )
        assertEquals(AddChildBiologicalParentDialogHelper.ParentFormVisibilityMode.STRICT_BIOLOGICAL, bioPlan.mode)
        assertFalse("Adoptive section MUST NOT exist in strict biological mode", bioPlan.showAdoptiveSection)
        assertFalse("Adoptive drawer MUST NOT expand in strict biological mode", bioPlan.expandAdoptiveByDefault)

        val clan = buildSantosClan()
        val marco = clan.first { it.id == "marco" }
        val bioPickerPartition = ChildLinkingEligibilityEngine.evaluateCandidates(
            parent = marco,
            allMembers = clan,
            includeDualAdoptiveCandidates = true, // even if caller flips flag, BIOLOGICAL_ONLY strictly blocks adoptive!
            pickerScope = ChildLinkingEligibilityEngine.PickerScope.BIOLOGICAL_ONLY
        )
        assertTrue(
            "Nephew Mateo (already has 2 birth parents) must NOT appear in BIOLOGICAL_ONLY picker",
            bioPickerPartition.eligible.none { it.person.id == "mateo" }
        )
        assertTrue(
            "No candidate in BIOLOGICAL_ONLY picker may expose Adoptive linking",
            bioPickerPartition.eligible.all { !it.canBeAdoptive && it.defaultRelationshipType == "Biological" }
        )

        // Contrast: ADOPTIVE_ONLY picker DOES show Nephew Mateo with RA 11642 relative & joint-spouse badges!
        val adoptPickerPartition = ChildLinkingEligibilityEngine.evaluateCandidates(
            parent = marco,
            allMembers = clan,
            pickerScope = ChildLinkingEligibilityEngine.PickerScope.ADOPTIVE_ONLY
        )
        val mateoCand = adoptPickerPartition.eligible.firstOrNull { it.person.id == "mateo" }
        assertNotNull("Nephew Mateo MUST appear in ADOPTIVE_ONLY picker for Tito Marco", mateoCand)
        assertEquals("Adoptive", mateoCand!!.defaultRelationshipType)
        assertEquals("clara", mateoCand.requiredJointSpouse?.id)
        assertTrue(mateoCand.adoptionBadgeLabel.orEmpty().contains("3rd Deg"))
    }

    @Test
    fun `10 permanent blood and adoptive marriage prohibitions under Family Code Arts 37 and 38 remain enforced`() {
        val clan = buildSantosClan()
        val adoptedMateo = clan.first { it.id == "mateo" }.copy(adoptiveFatherId = "marco", adoptiveMotherId = "clara")
        val updatedClan = clan.map { if (it.id == "mateo") adoptedMateo else it }
        val sophia = updatedClan.first { it.id == "sophia" } // biological 1st cousin AND now adoptive sister of Mateo!
        val liza = updatedClan.first { it.id == "liza" }     // biological mother of Mateo

        // 1. Adopted Mateo cannot marry adoptive sister / biological 1st cousin Sophia
        val spouseCheckCousinAdoptSis = FamilyLinkValidator.validateSpouse(adoptedMateo, sophia, updatedClan)
        assertFalse("Mateo must remain barred from marrying Sophia (both 1st cousin & adoptive sibling)", spouseCheckCousinAdoptSis.isValid)

        // 2. Adopted Mateo cannot marry biological mother Liza (bloodline stays permanent under RA 11642 Sec. 41-42)
        val spouseCheckBioMom = FamilyLinkValidator.validateSpouse(adoptedMateo, liza, updatedClan)
        assertFalse("Mateo must remain barred from marrying his biological mother after adoption", spouseCheckBioMom.isValid)

        // 3. Adopted Mateo cannot marry Adoptive Mother Clara (Family Code Art. 38(4))
        val clara = updatedClan.first { it.id == "clara" }
        val spouseCheckAdoptMom = FamilyLinkValidator.validateSpouse(adoptedMateo, clara, updatedClan)
        assertFalse("Mateo must be barred from marrying his Adoptive Mother under Art. 38(4)", spouseCheckAdoptMom.isValid)

        // 4. MemberLinkingEligibilityEngine for ADOPTIVE_FATHER surfaces Marco as eligible for Mateo
        val fatherAdoptPartition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = MemberLinkingEligibilityEngine.LinkRole.ADOPTIVE_FATHER,
            draftPerson = clan.first { it.id == "mateo" },
            allMembers = clan
        )
        assertTrue("Tito Marco must be eligible in Adoptive Father picker for Mateo", fatherAdoptPartition.eligible.any { it.person.id == "marco" })
        assertTrue("Young Uncle Nico (<25) must be locked in Restricted tab", fatherAdoptPartition.restricted.any { it.person.id == "nico" })
    }
}
