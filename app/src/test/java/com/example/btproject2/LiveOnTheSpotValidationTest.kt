package com.example.btproject2

import com.example.btproject2.engine.ChildLinkingEligibilityEngine.ChildLinkSelection
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.engine.MemberFormLiveValidator.FixActionType
import com.example.btproject2.engine.MemberFormLiveValidator.MemberFormDraft
import com.example.btproject2.engine.MemberLinkingEligibilityEngine
import com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole
import com.example.btproject2.models.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveOnTheSpotValidationTest {

    private fun person(
        id: String,
        first: String,
        last: String,
        gender: String = "Male",
        birthDate: String = "",
        isLiving: Boolean = true,
        deathDate: String = "",
        marriageDate: String = "",
        fatherId: String? = null,
        motherId: String? = null,
        spouseId: String? = null,
        maritalStatus: String = "Single"
    ) = Person(
        id = id,
        firstName = first,
        lastName = last,
        gender = gender,
        birthDate = birthDate,
        isLiving = isLiving,
        deathDate = deathDate,
        marriageDate = marriageDate,
        fatherId = fatherId,
        motherId = motherId,
        spouseId = spouseId,
        maritalStatus = maritalStatus,
        treeId = "tree_russell"
    )

    @Test
    fun namingLoop_untouchedCalm_digitsBlock_symbolsBlock_validClears() {
        assertNull(
            MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_FIRST_NAME,
                value = "",
                fieldLabel = "First Name",
                required = true,
                enforceRequired = false
            )
        )

        val digitsIssue = MemberFormLiveValidator.validatePersonalNameLive(
            fieldKey = MemberFormLiveValidator.FIELD_FIRST_NAME,
            value = "Leonidas99",
            fieldLabel = "First Name",
            required = true,
            enforceRequired = false
        )
        assertNotNull(digitsIssue)
        assertEquals(FixActionType.CLEAN_NAME, digitsIssue!!.fixType)
        assertEquals("Leonidas", digitsIssue.fixPayload)

        val symbolIssue = MemberFormLiveValidator.validatePersonalNameLive(
            fieldKey = MemberFormLiveValidator.FIELD_FIRST_NAME,
            value = "Leo@#$",
            fieldLabel = "First Name",
            required = true,
            enforceRequired = false
        )
        assertNotNull(symbolIssue)
        assertEquals("Leo", symbolIssue!!.fixPayload)

        assertNull(
            MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_FIRST_NAME,
                value = "Leonidas Peña-Cruz",
                fieldLabel = "First Name",
                required = true,
                enforceRequired = true
            )
        )
    }

    @Test
    fun sophieCircularLoop_motherPickerLocksSelectedChildImmediately() {
        val sophie = person("p_sophie", "Sophie", "Clark", gender = "Female", birthDate = "1993-04-12")
        val aria = person("p_aria", "Aria", "Russell", gender = "Female", birthDate = "2019-06-01")
        val margaret = person("p_margaret", "Margaret", "Bennett", gender = "Female", birthDate = "1945-03-10")
        val all = listOf(sophie, aria, margaret)

        val leonidasDraft = person("", "Leonidas", "Russell", gender = "Male", birthDate = "1968-05-05")
        val selectedChildren = listOf(ChildLinkSelection(child = sophie, relationshipType = "Biological"))

        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = leonidasDraft,
            allMembers = all,
            selectedChildLinks = selectedChildren
        )

        assertTrue("Margaret should be eligible", partition.eligible.any { it.person.id == "p_margaret" })
        assertFalse("Sophie must NOT be eligible as Mother", partition.eligible.any { it.person.id == "p_sophie" })
        assertFalse("Aria (born 2019) must NOT be eligible as Mother", partition.eligible.any { it.person.id == "p_aria" })

        val lockedSophie = partition.restricted.find { it.person.id == "p_sophie" }
        assertNotNull("Sophie must appear in Restricted with clear reason", lockedSophie)
        assertTrue(lockedSophie!!.reason.contains("child", ignoreCase = true))

        val lockedAria = partition.restricted.find { it.person.id == "p_aria" }
        assertNotNull("Aria must appear in Restricted", lockedAria)
    }

    @Test
    fun sophieCircularLoop_liveFormValidatorFlagsStep1WithOneTapFix() {
        val sophie = person("p_sophie", "Sophie", "Clark", gender = "Female", birthDate = "1993-04-12")
        val draft = MemberFormDraft(
            firstName = "Leonidas",
            lastName = "Russell",
            gender = "Male",
            birthDate = "1968-05-05",
            mother = sophie,
            selectedChildren = listOf(ChildLinkSelection(child = sophie, relationshipType = "Biological"))
        )

        val summary = MemberFormLiveValidator.validateMemberFormLive(draft, listOf(sophie))
        assertTrue(summary.hasBlockingErrors)
        assertTrue(1 in summary.errorSteps)
        val motherIssue = summary.issueFor(MemberFormLiveValidator.FIELD_MOTHER)
        assertNotNull(motherIssue)
        assertEquals(FixActionType.CLEAR_MOTHER, motherIssue!!.fixType)
    }

    @Test
    fun badDateLoop_2005Blocks_1986BlocksWithAdoptiveFix_1968Clears() {
        val bioMom = person("p_elena", "Elena", "Clark", gender = "Female", birthDate = "1972-02-10")
        val sophie = person("p_sophie", "Sophie", "Clark", gender = "Female", birthDate = "1993-04-12", motherId = "p_elena")
        val childSel = listOf(ChildLinkSelection(child = sophie, relationshipType = "Biological"))

        val res2005 = MemberFormLiveValidator.validateMemberFormLive(
            MemberFormDraft(firstName = "Leonidas", lastName = "Russell", gender = "Male", birthDate = "2005", selectedChildren = childSel),
            listOf(bioMom, sophie)
        )
        assertNotNull("2005 should flag birthDate conflict", res2005.issueFor(MemberFormLiveValidator.FIELD_BIRTH_DATE))
        assertTrue(2 in res2005.errorSteps)

        // Unmarried 7-year gap cannot suggest Adoptive under RA 11642 Sec. 21(a)
        val res1986Unmarried = MemberFormLiveValidator.validateMemberFormLive(
            MemberFormDraft(firstName = "Leonidas", lastName = "Russell", gender = "Male", birthDate = "1986", selectedChildren = childSel),
            listOf(bioMom, sophie)
        )
        val issue1986Unmarried = res1986Unmarried.issueFor(MemberFormLiveValidator.FIELD_BIRTH_DATE)
        assertNotNull("1986 unmarried should flag <12yr bio age gap", issue1986Unmarried)
        assertEquals(FixActionType.NONE, issue1986Unmarried!!.fixType)

        // Married to Sophie's biological mother -> Step-Parent Waiver under RA 11642 Sec. 21(a) offers SWITCH_TO_ADOPTIVE
        val res1986StepParent = MemberFormLiveValidator.validateMemberFormLive(
            MemberFormDraft(
                firstName = "Leonidas",
                lastName = "Russell",
                gender = "Male",
                birthDate = "1986",
                spouse = bioMom,
                maritalStatus = "Married",
                selectedChildren = childSel
            ),
            listOf(bioMom, sophie)
        )
        val issue1986Step = res1986StepParent.issueFor(MemberFormLiveValidator.FIELD_BIRTH_DATE)
        assertNotNull("1986 step-parent should flag <12yr bio age gap", issue1986Step)
        assertEquals(FixActionType.SWITCH_TO_ADOPTIVE, issue1986Step!!.fixType)

        val res1968 = MemberFormLiveValidator.validateMemberFormLive(
            MemberFormDraft(firstName = "Leonidas", lastName = "Russell", gender = "Male", birthDate = "1968", selectedChildren = childSel),
            listOf(bioMom, sophie)
        )
        assertNull("1968 should clear birthDate issue", res1968.issueFor(MemberFormLiveValidator.FIELD_BIRTH_DATE))
        assertFalse(res1968.hasBlockingErrors)
    }

    @Test
    fun civilStatusMismatchMapsToStep2WithMarriedFix() {
        val elena = person("p_elena", "Elena", "Reyes", gender = "Female", birthDate = "1970")
        val summary = MemberFormLiveValidator.validateMemberFormLive(
            MemberFormDraft(
                firstName = "Leonidas",
                lastName = "Russell",
                gender = "Male",
                birthDate = "1968",
                spouse = elena,
                maritalStatus = "Single"
            ),
            listOf(elena)
        )
        val issue = summary.issueFor(MemberFormLiveValidator.FIELD_CIVIL_STATUS)
        assertNotNull(issue)
        assertEquals(2, issue!!.stepIndex)
        assertEquals(FixActionType.SET_MARITAL_MARRIED, issue.fixType)
    }

    @Test
    fun spousePicker_locksChildSiblingMinorAndSameGender() {
        val father = person("p_dad", "Arthur", "Russell", gender = "Male", birthDate = "1940")
        val leonidas = person("p_leo", "Leonidas", "Russell", gender = "Male", birthDate = "1968", fatherId = "p_dad")
        val sister = person("p_sis", "Clara", "Russell", gender = "Female", birthDate = "1970", fatherId = "p_dad")
        val child = person("p_sophie", "Sophie", "Russell", gender = "Female", birthDate = "1993", fatherId = "p_leo")
        val minor = person("p_minor", "Lily", "Cruz", gender = "Female", birthDate = "2018")
        val malePeer = person("p_mark", "Mark", "Santos", gender = "Male", birthDate = "1969")
        val validWife = person("p_elena", "Elena", "Reyes", gender = "Female", birthDate = "1971")

        val all = listOf(father, leonidas, sister, child, minor, malePeer, validWife)
        val part = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.SPOUSE,
            draftPerson = leonidas,
            allMembers = all
        )

        assertEquals(listOf("p_elena"), part.eligible.map { it.person.id })
        val lockedIds = part.restricted.map { it.person.id }.toSet()
        assertTrue("Sister locked", "p_sis" in lockedIds)
        assertTrue("Child locked", "p_sophie" in lockedIds)
        assertTrue("Minor locked", "p_minor" in lockedIds)
        assertTrue("Same-gender peer locked", "p_mark" in lockedIds)
    }

    @Test
    fun passingAndMarriageDates_blockInvalidDatesImmediately() {
        val mother = person(
            id = "p_mom",
            first = "Elena",
            last = "Reyes",
            gender = "Female",
            birthDate = "1970-05-01",
            maritalStatus = "Married",
            marriageDate = "1992-06-15"
        )
        val child = person(
            id = "p_kid",
            first = "Marco",
            last = "Russell",
            gender = "Male",
            birthDate = "1995-08-20",
            motherId = "p_mom"
        )
        val all = listOf(mother, child)

        assertNotNull(MemberFormLiveValidator.validatePassingDateLive(mother, "1965-01-01", all))
        assertNotNull(MemberFormLiveValidator.validatePassingDateLive(mother, "1990-01-01", all))
        assertNotNull(MemberFormLiveValidator.validatePassingDateLive(mother, "1994-01-01", all))
        assertNull(MemberFormLiveValidator.validatePassingDateLive(mother, "2020-01-01", all))

        // Marriage date checks
        assertNotNull(MemberFormLiveValidator.validateMarriageDateLive(mother, null, "1985-01-01")) // 14 yrs old
        assertNotNull(MemberFormLiveValidator.validateMarriageDateLive(mother.copy(isLiving = false, deathDate = "2010-01-01"), null, "2012-01-01"))
        assertNull(MemberFormLiveValidator.validateMarriageDateLive(mother, null, "1992-06-15"))
    }

    @Test
    fun accountAndTreeLiveValidators_behaveAsExpected() {
        assertNull(MemberFormLiveValidator.validateInviteCodeLive("", enforceRequired = false))
        assertNotNull(MemberFormLiveValidator.validateInviteCodeLive("AB1", enforceRequired = false))
        assertNotNull(MemberFormLiveValidator.validateInviteCodeLive("AB-123", enforceRequired = false))
        assertNull(MemberFormLiveValidator.validateInviteCodeLive("KT2026", enforceRequired = true))

        assertNotNull(MemberFormLiveValidator.validateTreeNameLive("A", enforceRequired = false))
        assertNull(MemberFormLiveValidator.validateTreeNameLive("Russell Family", enforceRequired = true))

        // Founder 18+ blocks Patriarch but permits adapted Youth Member role
        assertNotNull(MemberFormLiveValidator.validateFounderBirthdateLive("2018-01-01", founderRole = "Patriarch", enforceRequired = true))
        assertNull(MemberFormLiveValidator.validateFounderBirthdateLive("2018-01-01", founderRole = "Member", enforceRequired = true))
        assertNull(MemberFormLiveValidator.validateFounderBirthdateLive("1995-04-12", founderRole = "Patriarch", enforceRequired = true))

        assertNotNull(MemberFormLiveValidator.validateEmailLive("not-an-email", enforceRequired = false))
        assertNotNull(MemberFormLiveValidator.validateEmailLive("test@mailinator.com", enforceRequired = true, checkDisposable = true))
        assertNull(MemberFormLiveValidator.validateEmailLive("juan.santos@gmail.com", enforceRequired = true, checkDisposable = true))
    }
}
