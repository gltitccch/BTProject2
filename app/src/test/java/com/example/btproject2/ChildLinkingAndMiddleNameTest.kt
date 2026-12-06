package com.example.btproject2

import com.example.btproject2.engine.ChildLinkingEligibilityEngine
import com.example.btproject2.models.Person
import com.example.btproject2.service.FamilyRelationshipService
import com.example.btproject2.ui.activities.TraceActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the unified ChildLinkingEligibilityEngine rules, Middle Name intelligence,
 * married biological co-parent vs. prior-union adoptive clarity, and full middle-name search.
 */
class ChildLinkingAndMiddleNameTest {

    private fun buildSampleFamily(): Triple<Person, Person, List<Person>> {
        val grandfather = Person(
            id = "gf1", firstName = "Arthur", lastName = "Russell",
            gender = "Male", birthDate = "1934-03-12", isLiving = false, deathDate = "2011-05-19",
            spouseId = "gm1", treeId = "t1"
        )
        val grandmother = Person(
            id = "gm1", firstName = "Eleanor", lastName = "Russell", maidenName = "Vance",
            gender = "Female", birthDate = "1937-08-24", isLiving = false, deathDate = "2018-11-04",
            spouseId = "gf1", treeId = "t1"
        )
        val father = Person(
            id = "f1", firstName = "George", middleName = "Vance", lastName = "Russell",
            gender = "Male", birthDate = "1959-07-18", fatherId = "gf1", motherId = "gm1",
            spouseId = "m1", treeId = "t1"
        )
        val mother = Person(
            id = "m1", firstName = "Margaret", lastName = "Russell", maidenName = "Bennett",
            gender = "Female", birthDate = "1962-04-22", spouseId = "f1", treeId = "t1"
        )
        val augustine = Person(
            id = "aug", firstName = "Augustine", middleName = "Bennett", lastName = "Russell",
            gender = "Male", birthDate = "1988-05-10", fatherId = "f1", motherId = "m1",
            spouseId = "vic", maritalStatus = "Married", marriageDate = "2015-06-12", treeId = "t1"
        )
        val victoria = Person(
            id = "vic", firstName = "Victoria", lastName = "Russell", maidenName = "Hayes",
            gender = "Female", birthDate = "1990-02-14", spouseId = "aug",
            maritalStatus = "Married", marriageDate = "2015-06-12", treeId = "t1"
        )
        val samuel = Person(
            id = "sam", firstName = "Samuel", middleName = "Bennett", lastName = "Russell",
            gender = "Male", birthDate = "1991-09-01", fatherId = "f1", motherId = "m1", treeId = "t1"
        )
        val beatrice = Person(
            id = "bea", firstName = "Beatrice", middleName = "Bennett", lastName = "Russell",
            gender = "Female", birthDate = "1992-11-20", fatherId = "f1", motherId = "m1",
            spouseId = "inlaw", treeId = "t1"
        )
        val davidInLaw = Person(
            id = "inlaw", firstName = "David", lastName = "Palmer",
            gender = "Male", birthDate = "1989-03-03", spouseId = "bea", treeId = "t1"
        )
        val grandDaughterViaBeatrice = Person(
            id = "gc1", firstName = "Olive", lastName = "Palmer",
            gender = "Female", birthDate = "2020-01-10", fatherId = "inlaw", motherId = "bea", treeId = "t1"
        )
        val bothParentsFilledChild = Person(
            id = "aria", firstName = "Aria", middleName = "Hayes", lastName = "Russell",
            gender = "Female", birthDate = "2019-08-10", fatherId = "aug", motherId = "vic", treeId = "t1"
        )
        val openSpouseChild = Person(
            id = "leo", firstName = "Leo", middleName = "Hayes", lastName = "Russell",
            gender = "Male", birthDate = "2016-04-05", motherId = "vic", treeId = "t1"
        )
        val all = listOf(
            grandfather, grandmother, father, mother, augustine, victoria, samuel,
            beatrice, davidInLaw, grandDaughterViaBeatrice, bothParentsFilledChild, openSpouseChild
        )
        return Triple(augustine, victoria, all)
    }

    @Test
    fun `excludes self, spouse, parents, grandparents, siblings, and already parented relatives`() {
        val (augustine, _, members) = buildSampleFamily()
        val augustinePartition = ChildLinkingEligibilityEngine.evaluateCandidates(augustine, members)
        val eligibleById = augustinePartition.eligible.associateBy { it.person.id }
        val lockedById = augustinePartition.locked.associateBy { it.person.id }

        assertFalse("aug" in eligibleById)
        assertFalse("vic" in eligibleById)
        assertFalse("f1" in eligibleById)
        assertFalse("gf1" in eligibleById)
        assertFalse("sam" in eligibleById)
        assertTrue("Already linked daughter stays visible for management", eligibleById["aria"]?.isAlreadyLinked == true)

        assertTrue(lockedById["vic"]?.reason?.contains("spouse", ignoreCase = true) == true)
        assertTrue(lockedById["f1"]?.reason?.contains("parent", ignoreCase = true) == true)
        assertTrue(lockedById["gf1"]?.reason?.contains("ancestor", ignoreCase = true) == true)
        assertTrue(lockedById["sam"]?.reason?.contains("sibling", ignoreCase = true) == true)

        // Meanwhile another male member (Samuel) cannot link Aria because she already has 2 parents
        val samuel = members.first { it.id == "sam" }
        val samuelLocked = ChildLinkingEligibilityEngine.evaluateCandidates(samuel, members).locked.associateBy { it.person.id }
        assertTrue(samuelLocked["aria"]?.reason?.contains("2 parents", ignoreCase = true) == true)
    }

    @Test
    fun `excludes older and same-year candidates cleanly`() {
        val (augustine, _, members) = buildSampleFamily()
        val olderStranger = Person(id = "old", firstName = "Pedro", lastName = "Cruz", gender = "Male", birthDate = "1980", treeId = "t1")
        val sameYearStranger = Person(id = "same", firstName = "Paolo", lastName = "Cruz", gender = "Male", birthDate = "1988", treeId = "t1")

        val partition = ChildLinkingEligibilityEngine.evaluateCandidates(
            augustine, members + olderStranger + sameYearStranger
        )
        val lockedById = partition.locked.associateBy { it.person.id }
        assertTrue(lockedById["old"]?.reason?.contains("Older", ignoreCase = true) == true)
        assertTrue(lockedById["same"]?.reason?.contains("same year", ignoreCase = true) == true)
    }

    @Test
    fun `allows historical candidate with blank birthdate`() {
        val (augustine, _, members) = buildSampleFamily()
        val noBirthKid = Person(id = "nb1", firstName = "Tomas", lastName = "Russell", gender = "Male", birthDate = "", treeId = "t1")

        val partition = ChildLinkingEligibilityEngine.evaluateCandidates(augustine, members + noBirthKid)
        assertTrue(partition.eligible.any { it.person.id == "nb1" })
    }

    @Test
    fun `excludes son-in-law and daughter-in-law as biological or adoptive child conflict`() {
        val (_, _, members) = buildSampleFamily()
        val george = members.first { it.id == "f1" }
        val davidInLaw = members.first { it.id == "inlaw" } // married to George's daughter Beatrice

        val partition = ChildLinkingEligibilityEngine.evaluateCandidates(george, members)
        val eligibleIds = partition.eligible.map { it.person.id }
        assertFalse("George must not link his son-in-law David", davidInLaw.id in eligibleIds)
    }

    @Test
    fun `excludes collateral niece or nephew and grandchild generational leap`() {
        val (augustine, _, members) = buildSampleFamily()
        // Augustine's niece Olive (daughter of sister Beatrice) cannot be linked as Augustine's child
        val augPartition = ChildLinkingEligibilityEngine.evaluateCandidates(augustine, members)
        val augLocked = augPartition.locked.associateBy { it.person.id }
        assertTrue(augPartition.eligible.none { it.person.id == "gc1" })
        assertNotNull(augLocked["gc1"])

        // George's granddaughter Olive cannot be linked directly as George's child
        val george = members.first { it.id == "f1" }
        val geoPartition = ChildLinkingEligibilityEngine.evaluateCandidates(george, members)
        assertTrue(geoPartition.eligible.none { it.person.id == "gc1" })
    }

    @Test
    fun `allows married biological co-parent with allowSpouseCoParent and confirms in service`() {
        val (augustine, _, members) = buildSampleFamily()
        val partition = ChildLinkingEligibilityEngine.evaluateCandidates(augustine, members)
        val leoCand = partition.eligible.firstOrNull { it.person.id == "leo" }

        assertNotNull("Leo (already has mother Victoria) must be eligible for spouse Augustine", leoCand)
        assertTrue(leoCand!!.isSpouseChild)
        assertFalse(leoCand.isSpousePriorUnion)
        assertTrue(leoCand.canBeBiological)
        assertEquals("Biological", leoCand.defaultRelationshipType)

        // Confirm FamilyRelationshipService accepts BIOLOGICAL_CHILD when allowSpouseCoParent = true
        val svc = FamilyRelationshipService()
        val check = svc.checkProposedRelationship(
            type = FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_CHILD,
            primaryPersonId = augustine.id,
            secondaryPersonId = "leo",
            tree = members.associateBy { it.id },
            allowSpouseCoParent = true
        )
        assertTrue("Married co-parent should be permitted when explicitly confirmed", check.isAllowed)
    }

    @Test
    fun `flags prior union spouse child cleanly and defaults to Adoptive`() {
        val (augustine, _, members) = buildSampleFamily()
        val claraStep = Person(
            id = "clara_step", firstName = "Clara", middleName = "Hayes", lastName = "Cruz",
            gender = "Female", birthDate = "2012-03-01", motherId = "vic", treeId = "t1"
        )
        val partition = ChildLinkingEligibilityEngine.evaluateCandidates(augustine, members + claraStep)
        val cand = partition.eligible.firstOrNull { it.person.id == "clara_step" }

        assertNotNull(cand)
        assertTrue(cand!!.isSpouseChild)
        assertTrue("Born 2012 before 2015 marriage must flag prior union", cand.isSpousePriorUnion)
        assertEquals("Adoptive", cand.defaultRelationshipType)
    }

    @Test
    fun `middle name matching mother maiden name ranks first and gets match flag`() {
        val (augustine, victoria, _) = buildSampleFamily()
        val matchingChild = Person(
            id = "c_match", firstName = "Carlo", middleName = "Hayes", lastName = "Russell",
            gender = "Male", birthDate = "2016", fatherId = "aug", treeId = "t1"
        )
        val otherChild = Person(
            id = "c_other", firstName = "Tomas", middleName = "", lastName = "Cruz",
            gender = "Male", birthDate = "2020", treeId = "t1"
        )
        val members = listOf(augustine, victoria, otherChild, matchingChild)

        val partition = ChildLinkingEligibilityEngine.evaluateCandidates(victoria, members)
        val matchCand = partition.eligible.first { it.person.id == "c_match" }
        val otherCand = partition.eligible.first { it.person.id == "c_other" }

        assertTrue(matchCand.middleNameMatchesMother)
        assertFalse(matchCand.canOptInFillBlankMiddleName)
        assertNull(matchCand.middleNameMismatchHeadsUp)
        assertTrue("Matching middle name + spouse child should outrank unrelated child", matchCand.sortPriority < otherCand.sortPriority)
    }

    @Test
    fun `blank middle name with father and biological mother offers opt-in fill`() {
        val (augustine, victoria, _) = buildSampleFamily()
        val blankMidChild = Person(
            id = "c_blank", firstName = "Felix", middleName = "", lastName = "Russell", suffix = "Jr.",
            gender = "Male", birthDate = "2018", fatherId = "aug", treeId = "t1"
        )
        val partition = ChildLinkingEligibilityEngine.evaluateCandidates(
            victoria, listOf(augustine, victoria, blankMidChild)
        )
        val cand = partition.eligible.first { it.person.id == "c_blank" }

        assertTrue(cand.canOptInFillBlankMiddleName)
        assertEquals("Hayes", cand.motherBirthSurname)
        assertNull(cand.middleNameMismatchHeadsUp)
    }

    @Test
    fun `mismatched middle name remains eligible with calm heads-up`() {
        val (augustine, victoria, _) = buildSampleFamily()
        val diffMidChild = Person(
            id = "c_diff", firstName = "Mateo", middleName = "Mendoza", lastName = "Russell",
            gender = "Male", birthDate = "2014", fatherId = "aug", treeId = "t1"
        )
        val partition = ChildLinkingEligibilityEngine.evaluateCandidates(
            victoria, listOf(augustine, victoria, diffMidChild)
        )
        val cand = partition.eligible.firstOrNull { it.person.id == "c_diff" }

        assertNotNull("Different middle name must NOT hard-block eligibility", cand)
        assertFalse(cand!!.middleNameMatchesMother)
        assertNotNull(cand.middleNameMismatchHeadsUp)
        assertTrue(cand.middleNameMismatchHeadsUp!!.contains("Mendoza"))
        assertTrue(cand.middleNameMismatchHeadsUp!!.contains("Hayes"))
    }

    @Test
    fun `biological gap under 12 locks biological option and obeys RA 11642 16-year step-parent waiver`() {
        // Non-step-parent 8-year gap must be blocked from BOTH Biological (<12y) and Adoptive (<16y under RA 11642 Sec. 21(a))
        val unmarriedAdopter = Person(id = "yp", firstName = "Marco", lastName = "Santos", gender = "Male", birthDate = "2000", treeId = "t1")
        val unrelatedChild = Person(id = "adp", firstName = "Gino", lastName = "Santos", gender = "Male", birthDate = "2008", treeId = "t1")

        val nonStepPartition = ChildLinkingEligibilityEngine.evaluateCandidates(unmarriedAdopter, listOf(unmarriedAdopter, unrelatedChild))
        assertTrue(
            "Non-step-parent with 8y gap must be locked under RA 11642 Sec. 21(a)",
            nonStepPartition.eligible.none { it.person.id == "adp" }
        )

        // Step-parent 8-year gap (adopter is 25+ and married to the child's biological mother) locks Biological (<12y)
        // while keeping Legal Adoptive available under RA 11642 Sec. 21(a) step-parent waiver!
        val bioMother = Person(id = "bm", firstName = "Elena", lastName = "Santos", gender = "Female", birthDate = "1988", spouseId = "yp", maritalStatus = "Married", treeId = "t1")
        val stepFather = unmarriedAdopter.copy(spouseId = "bm", maritalStatus = "Married")
        val stepChild = unrelatedChild.copy(motherId = "bm")

        val stepPartition = ChildLinkingEligibilityEngine.evaluateCandidates(stepFather, listOf(stepFather, bioMother, stepChild))
        val cand = stepPartition.eligible.firstOrNull { it.person.id == "adp" }

        assertNotNull("Step-parent with 8y gap (age 25+) must allow Adoptive linking under RA 11642 Sec. 21(a)", cand)
        assertFalse("8y gap must NOT allow Biological parentage", cand!!.canBeBiological)
        assertEquals("Adoptive", cand.defaultRelationshipType)
        assertNotNull(cand.biologicalBlockedNote)
    }

    @Test
    fun `full middle name search works in eligibility helper and TraceActivity`() {
        val leo = Person(id = "l1", firstName = "Leo", middleName = "Mendoza", lastName = "Russell", birthDate = "2016")
        assertTrue(ChildLinkingEligibilityEngine.matchesSearchQuery(leo, "mendoza"))
        assertTrue(ChildLinkingEligibilityEngine.matchesSearchQuery(leo, "Leo Mendoza"))
        assertEquals(1, TraceActivity.filterTraceMembers(listOf(leo), "Mendoza").size)
    }
}
