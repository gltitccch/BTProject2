package com.example.btproject2.engine

import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Automated regression suite for KinTrace's Global Strict Zero-Save Validation Shield
 * and Silent Behind-the-Scenes Tree Safety Filter (Olive T. De Perio Revision Item 1).
 */
class AgeGapConsistencyShieldTest {

    private fun person(
        id: String,
        first: String,
        last: String = "Santos",
        gender: String = "Male",
        birthDate: String = "",
        fatherId: String? = null,
        motherId: String? = null,
        adoptiveFatherId: String? = null,
        adoptiveMotherId: String? = null,
        treeId: String = "tree_1"
    ) = Person(
        id = id,
        firstName = first,
        lastName = last,
        gender = gender,
        birthDate = birthDate,
        fatherId = fatherId,
        motherId = motherId,
        adoptiveFatherId = adoptiveFatherId,
        adoptiveMotherId = adoptiveMotherId,
        treeId = treeId
    )

    // ─── 1. DOWNWARD EXISTING-CHILDREN VALIDATION GATE ───────────────────────

    @Test
    fun downwardUpdate_blocksBiologicalFatherEditedBelow12YearGap() {
        val father = person("f1", "Tomas", gender = "Male", birthDate = "1976-05-10")
        val child = person("c1", "Marco", gender = "Male", birthDate = "2005-03-15", fatherId = "f1")

        val editedFather = father.copy(birthDate = "1998-05-10") // 7-year gap < 12!
        val res = FamilyLinkValidator.validateDownwardChildrenForPersonUpdate(editedFather, listOf(father, child))

        assertFalse("Editing father to 7-year gap must be blocked downward", res.isValid)
        assertTrue(res.errors.first().message.contains("12", ignoreCase = true))
    }

    @Test
    fun downwardUpdate_blocksBiologicalMotherEditedYoungerThanChild() {
        val mother = person("m1", "Elena", gender = "Female", birthDate = "1978-04-01")
        val child = person("c1", "Marco", gender = "Male", birthDate = "2005-03-15", motherId = "m1")

        val editedMother = mother.copy(birthDate = "2008-04-01") // Younger than child!
        val res = FamilyLinkValidator.validateDownwardChildrenForPersonUpdate(editedMother, listOf(mother, child))

        assertFalse("Mother edited younger than existing child must be blocked", res.isValid)
        assertTrue(res.errors.first().title.contains("Younger", ignoreCase = true))
    }

    @Test
    fun downwardUpdate_blocksBiologicalFatherGenderFlippedToFemale() {
        val father = person("f1", "Tomas", gender = "Male", birthDate = "1976-05-10")
        val child = person("c1", "Marco", gender = "Male", birthDate = "2005-03-15", fatherId = "f1")

        val editedFather = father.copy(gender = "Female")
        val res = FamilyLinkValidator.validateDownwardChildrenForPersonUpdate(editedFather, listOf(father, child))

        assertFalse("Flipping biological father gender to Female must be blocked downward", res.isValid)
    }

    @Test
    fun downwardUpdate_blocksAdoptiveParentEditedBelowRA11642Gap() {
        val adopter = person("a1", "Lorna", last = "Reyes", gender = "Female", birthDate = "1984-01-10")
        val child = person("c1", "Marco", gender = "Male", birthDate = "2005-03-15", adoptiveMotherId = "a1")

        val editedAdopter = adopter.copy(birthDate = "1995-01-10") // Only 10-year gap (< 16 under RA 11642)
        val res = FamilyLinkValidator.validateDownwardChildrenForPersonUpdate(editedAdopter, listOf(adopter, child))

        assertFalse("Editing adoptive mother below RA 11642 16-year gap must be blocked downward", res.isValid)
    }

    @Test
    fun downwardUpdate_allowsValidParentBirthdateEdit() {
        val father = person("f1", "Tomas", gender = "Male", birthDate = "1976-05-10")
        val child = person("c1", "Marco", gender = "Male", birthDate = "2005-03-15", fatherId = "f1")

        val editedFather = father.copy(birthDate = "1974-05-10") // 31-year gap >= 12
        val res = FamilyLinkValidator.validateDownwardChildrenForPersonUpdate(editedFather, listOf(father, child))

        assertTrue("Valid parent birth-year adjustment must pass downward check", res.isValid)
    }

    // ─── 2. STYLE 3 SMART VALID-YEAR CUTOFF HINTS ────────────────────────────

    @Test
    fun style3CutoffHints_computeExactBiologicalAndAdoptiveYears() {
        val child = person("c1", "Marco", birthDate = "2005-03-15")
        val father = person("f1", "Tomas", birthDate = "1976-05-10")

        val bioParentHint = MemberFormLiveValidator.buildParentBirthYearCutoffHint(child, isAdoptive = false)
        assertNotNull(bioParentHint)
        assertTrue(bioParentHint!!.contains("1993 or earlier"))

        val adoptParentHint = MemberFormLiveValidator.buildParentBirthYearCutoffHint(child, isAdoptive = true)
        assertNotNull(adoptParentHint)
        assertTrue(adoptParentHint!!.contains("1989 or earlier"))
        assertTrue(adoptParentHint.contains("RA 11642"))

        val bioChildHint = MemberFormLiveValidator.buildChildBirthYearCutoffHint(father, isAdoptive = false)
        assertNotNull(bioChildHint)
        assertTrue(bioChildHint!!.contains("1988 or later"))

        val minAgeHint = MemberFormLiveValidator.buildMinBiologicalParentAgeCutoffHint(currentYear = 2026)
        assertTrue(minAgeHint.contains("2014 or earlier"))
    }

    @Test
    fun liveFormValidator_attachesStyle3CutoffHintOnDownwardAndUpwardAgeConflicts() {
        val father = person("f1", "Tomas", gender = "Male", birthDate = "1976-05-10")
        val child = person("c1", "Marco", gender = "Male", birthDate = "2005-03-15", fatherId = "f1")

        // Downward conflict: editing Tomas to 1998 while Marco is 2005
        val downwardDraft = MemberFormLiveValidator.MemberFormDraft(
            existingPersonId = "f1",
            treeId = "tree_1",
            firstName = "Tomas",
            lastName = "Santos",
            gender = "Male",
            birthDate = "1998-05-10"
        )
        val downwardSummary = MemberFormLiveValidator.validateMemberFormLive(downwardDraft, listOf(father, child))
        val downwardBirthIssue = downwardSummary.issueFor(MemberFormLiveValidator.FIELD_BIRTH_DATE)
        assertNotNull("Downward child conflict must appear on birthDate field", downwardBirthIssue)
        assertTrue(downwardBirthIssue!!.cutoffHint.orEmpty().contains("1993 or earlier"))

        // Upward conflict: creating child born 1982 for father Tomas born 1976 (6-year gap)
        val upwardDraft = MemberFormLiveValidator.MemberFormDraft(
            treeId = "tree_1",
            firstName = "Marco",
            lastName = "Santos",
            gender = "Male",
            birthDate = "1982-03-15",
            father = father
        )
        val upwardSummary = MemberFormLiveValidator.validateMemberFormLive(upwardDraft, listOf(father))
        val upwardBirthIssue = upwardSummary.issueFor(MemberFormLiveValidator.FIELD_BIRTH_DATE)
        assertNotNull("Upward parent conflict must appear on birthDate field", upwardBirthIssue)
        assertTrue(upwardBirthIssue!!.cutoffHint.orEmpty().contains("1988 or later"))
    }

    // ─── 3. SILENT BEHIND-THE-SCENES TREE SAFETY FILTER ──────────────────────

    @Test
    fun silentTreeGuard_withholdsInvalidUnder12MotherWhilePreservingValidFather() {
        val validFather = person("f1", "Tomas", gender = "Male", birthDate = "1976-05-10")
        val invalidMother = person("m1", "Elena", gender = "Female", birthDate = "1998-08-20")
        val child = person("c1", "Marco", gender = "Male", birthDate = "2005-03-15", fatherId = "f1", motherId = "m1")

        val raw = listOf(validFather, invalidMother, child)
        val safe = TreeValidationIntegrityGuard.sanitizeForTreePlotting(raw)
        val safeChild = safe.first { it.id == "c1" }

        assertEquals("Valid 29-year father link must stay plotted", "f1", safeChild.fatherId)
        assertNull("Invalid 7-year mother link must NEVER be plotted as accepted biological parent", safeChild.motherId)
        assertEquals(1, TreeValidationIntegrityGuard.countWithheldInvalidParentLinks(raw))
        assertEquals("All 3 person objects remain intact without deleting nodes", 3, safe.size)
    }

    @Test
    fun silentTreeGuard_withholdsYoungerAndSameYearParentsAndCycles() {
        val youngerFather = person("f1", "Young", gender = "Male", birthDate = "2010")
        val sameYearMother = person("m1", "Same", gender = "Female", birthDate = "2005")
        val child = person("c1", "Marco", gender = "Male", birthDate = "2005", fatherId = "f1", motherId = "m1")

        val safe = TreeValidationIntegrityGuard.sanitizeForTreePlotting(listOf(youngerFather, sameYearMother, child))
        val safeChild = safe.first { it.id == "c1" }

        assertNull(safeChild.fatherId)
        assertNull(safeChild.motherId)
        assertEquals(2, TreeValidationIntegrityGuard.countWithheldInvalidParentLinks(listOf(youngerFather, sameYearMother, child)))
    }

    @Test
    fun silentTreeGuard_preservesExact12YearBoundaryUnknownDatesAndOlderAdoptiveParent() {
        val boundaryMother = person("m1", "Boundary", gender = "Female", birthDate = "1993") // 2005 - 1993 = 12 yrs (valid)
        val unknownFather = person("f1", "UnknownDate", gender = "Male", birthDate = "")
        val olderStepAdopter = person("a1", "StepMom", gender = "Female", birthDate = "1995") // Older than 2005 child
        val impossibleYoungerAdopter = person("a2", "TooYoungAdopter", gender = "Male", birthDate = "2007")
        val child = person(
            id = "c1",
            first = "Marco",
            birthDate = "2005",
            fatherId = "f1",
            motherId = "m1",
            adoptiveMotherId = "a1",
            adoptiveFatherId = "a2"
        )

        val safe = TreeValidationIntegrityGuard.sanitizeForTreePlotting(
            listOf(boundaryMother, unknownFather, olderStepAdopter, impossibleYoungerAdopter, child)
        )
        val safeChild = safe.first { it.id == "c1" }

        assertEquals("Exact 12-year gap must be preserved", "m1", safeChild.motherId)
        assertEquals("Unknown birth year must be preserved", "f1", safeChild.fatherId)
        assertEquals("Older adoptive parent (including step-parent waiver) must be preserved", "a1", safeChild.adoptiveMotherId)
        assertNull("Adopter younger than child must be withheld", safeChild.adoptiveFatherId)
    }
}
