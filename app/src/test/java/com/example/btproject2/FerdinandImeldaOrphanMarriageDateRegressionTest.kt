package com.example.btproject2

import com.example.btproject2.engine.ConflictScanner
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.MarriageValidationEngine
import com.example.btproject2.engine.MemberLinkingEligibilityEngine
import com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import com.example.btproject2.service.FamilyRelationshipService
import com.example.btproject2.utils.SpouseValidationMessageHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FerdinandImeldaOrphanMarriageDateRegressionTest {

    @Test
    fun singleAdultWithOrphanEarlyMarriageDate_doesNotLockOutFerdinandOrImeldaInSelectSpouse() {
        val ferdinand = Person(
            id = "p_ferdinand",
            firstName = "Ferdinand",
            middleName = "Teodoro",
            lastName = "Cremen",
            gender = "Male",
            birthDate = "1972-11-10",
            isLiving = true,
            maritalStatus = "Single",
            spouseId = null,
            marriageDate = ""
        )
        // Live Cremen Family bug reproduction: Imelda is Single (spouseId = null) but still carries
        // a hidden leftover 1990 wedding date + ghost marriageRecord from before unlinking.
        val imeldaWithOrphanDate = Person(
            id = "p_imelda",
            firstName = "Imelda",
            middleName = "Marcos",
            lastName = "Cremen",
            gender = "Female",
            birthDate = "1973-07-16",
            isLiving = true,
            maritalStatus = "Single",
            spouseId = null,
            marriageDate = "1990",
            marriageRecords = listOf(MarriageRecord(spouseId = "p_ferdinand", startDate = "1990", status = "Active"))
        )
        val gabrielChild = Person(
            id = "p_gabriel",
            firstName = "Gabriel",
            lastName = "Cremen",
            gender = "Male",
            birthDate = "1995-03-10",
            fatherId = "p_ferdinand",
            motherId = "p_imelda"
        )
        val agustineAdult = Person(
            id = "p_agustine",
            firstName = "Agustine",
            lastName = "Reyes",
            gender = "Male",
            birthDate = "1972-04-01",
            maritalStatus = "Single"
        )
        val alexanderAdult = Person(
            id = "p_alexander",
            firstName = "Alexander",
            lastName = "Suarez",
            gender = "Male",
            birthDate = "2000-05-12",
            maritalStatus = "Single"
        )
        val minorChild = Person(
            id = "p_minor",
            firstName = "Alexander",
            lastName = "Cremen II",
            gender = "Male",
            birthDate = "2018-01-01",
            maritalStatus = "Single"
        )

        val members = listOf(ferdinand, imeldaWithOrphanDate, gabrielChild, agustineAdult, alexanderAdult, minorChild)

        // 1. Ferdinand opening Select Spouse must see Imelda in Eligible (NOT Restricted!)
        val ferdPartition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.SPOUSE,
            draftPerson = ferdinand,
            allMembers = members
        )
        assertTrue(
            "Imelda (b. 1973, age 53) must be Eligible for Ferdinand despite leftover orphan 1990 date",
            ferdPartition.eligible.any { it.person.id == imeldaWithOrphanDate.id }
        )
        assertTrue(
            "Child Gabriel must remain Restricted",
            ferdPartition.restricted.any { it.person.id == gabrielChild.id }
        )
        assertTrue(
            "Same-gender Agustine must remain Restricted",
            ferdPartition.restricted.any { it.person.id == agustineAdult.id }
        )

        // 2. Imelda opening Select Spouse must NOT get Eligible (0) — adult unrelated males must be Eligible
        val imeldaPartition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.SPOUSE,
            draftPerson = imeldaWithOrphanDate,
            allMembers = members
        )
        val imeldaEligibleIds = imeldaPartition.eligible.map { it.person.id }.toSet()
        assertTrue("Ferdinand must be Eligible for Imelda", ferdinand.id in imeldaEligibleIds)
        assertTrue("Agustine (b. 1972) must be Eligible for Imelda", agustineAdult.id in imeldaEligibleIds)
        assertTrue("Alexander (b. 2000, age 26) must be Eligible for Imelda", alexanderAdult.id in imeldaEligibleIds)
        assertTrue("Son Gabriel must remain Restricted for Imelda", imeldaPartition.restricted.any { it.person.id == gabrielChild.id })
        assertTrue("Minor (b. 2018) must remain Restricted for Imelda", imeldaPartition.restricted.any { it.person.id == minorChild.id })

        // 3. FamilyLinkValidator.getEligibleSpouses & validateSpouse must stay 100% in sync
        val validatorEligibleForFerd = FamilyLinkValidator.getEligibleSpouses(ferdinand, members)
        assertTrue(validatorEligibleForFerd.any { it.id == imeldaWithOrphanDate.id })
        val freshLinkCheck = FamilyLinkValidator.validateSpouse(ferdinand, imeldaWithOrphanDate, members)
        assertTrue("Re-linking Ferdinand & Imelda without supplying an invalid wedding date must pass", freshLinkCheck.isValid)
    }

    @Test
    fun explicitPre18WeddingDateOnAdults_staysBlockedUnderRA11596_withClearWeddingDatePrimaryMessage() {
        val ferdinand = Person(
            id = "p_ferd",
            firstName = "Ferdinand",
            lastName = "Cremen",
            gender = "Male",
            birthDate = "1972-11-10",
            maritalStatus = "Married",
            spouseId = "p_imelda",
            marriageDate = "1990"
        )
        val imelda = Person(
            id = "p_imelda",
            firstName = "Imelda",
            lastName = "Cremen",
            gender = "Female",
            birthDate = "1973-07-16",
            maritalStatus = "Married",
            spouseId = "p_ferd",
            marriageDate = "1990"
        )

        val engine = MarriageValidationEngine()
        val res = engine.validateSpouseConnection(ferdinand.id, imelda.id, mapOf(ferdinand.id to ferdinand, imelda.id to imelda))
        assertFalse("Explicit 1990 wedding date when Imelda was 17 must still be flagged under Art. 5 / RA 11596", res.isAllowed)
        assertTrue(res.failedValidations.contains(MarriageValidationEngine.SpouseValidationFailureReason.MINIMUM_AGE))

        val primaryMsg = SpouseValidationMessageHelper.getPrimaryErrorMessage(ferdinand, imelda, res)
        assertTrue(
            "Primary error message must explicitly mention wedding date 1990 instead of calling a 53yo adult underage: $primaryMsg",
            primaryMsg.contains("1990") && primaryMsg.contains("Imelda", ignoreCase = true)
        )
        assertFalse(
            "Primary error message must not hide the wedding date behind the vague generic minimum-age wording: $primaryMsg",
            primaryMsg.equals("Unable to add this person as a spouse because a member does not meet the minimum age requirement.", ignoreCase = true)
        )
    }

    @Test
    fun conflictScanner_marriedAdultsWithPre18WeddingDate_emitsNonDestructiveDateConflictAndNeverAutoUnlinks() {
        val ferdinand = Person(
            id = "p_ferd",
            firstName = "Ferdinand",
            lastName = "Cremen",
            gender = "Male",
            birthDate = "1972-11-10",
            maritalStatus = "Married",
            spouseId = "p_imelda",
            marriageDate = "1990"
        )
        val imelda = Person(
            id = "p_imelda",
            firstName = "Imelda",
            lastName = "Cremen",
            gender = "Female",
            birthDate = "1973-07-16",
            maritalStatus = "Married",
            spouseId = "p_ferd",
            marriageDate = "1990"
        )

        val conflicts = ConflictScanner().scanAll(listOf(ferdinand, imelda))
        val dateConflict = conflicts.firstOrNull { it.type == "marriage_date_conflict" }
        assertNotNull("Must emit non-destructive marriage_date_conflict for adult couple with wedding-date typo", dateConflict)
        assertFalse("Auto-Fix must NEVER silently unlink married adults over a wedding-date typo", dateConflict!!.canAutoFix)
        assertEquals(
            "Default option #1 must be Edit Profile (not Unlink!)",
            ConflictScanner.ResolutionActionType.EDIT_PROFILE,
            dateConflict.options.first().actionType
        )
        assertTrue(
            "Must offer safe 1-tap Clear Wedding Date (Keep Married) option",
            dateConflict.options.any { it.actionType == ConflictScanner.ResolutionActionType.CLEAR_MARRIAGE_DATE }
        )
        assertTrue(
            "Must not emit destructive prohibited_spouse error for wedding-date-only conflict on two adults",
            conflicts.none { it.type == "prohibited_spouse" }
        )
    }

    @Test
    fun removeRelationshipSpouse_clearsOrphanMarriageDateAndRecordsOnBothPartners() {
        val ferdinand = Person(
            id = "p_ferd",
            firstName = "Ferdinand",
            lastName = "Cremen",
            gender = "Male",
            birthDate = "1972-11-10",
            maritalStatus = "Married",
            spouseId = "p_imelda",
            marriageDate = "1990",
            marriageRecords = listOf(MarriageRecord(spouseId = "p_imelda", startDate = "1990", status = "Active"))
        )
        val imelda = Person(
            id = "p_imelda",
            firstName = "Imelda",
            lastName = "Cremen",
            gender = "Female",
            birthDate = "1973-07-16",
            maritalStatus = "Married",
            spouseId = "p_ferd",
            marriageDate = "1990",
            marriageRecords = listOf(MarriageRecord(spouseId = "p_ferd", startDate = "1990", status = "Active"))
        )

        val service = FamilyRelationshipService()
        val res = service.removeRelationship(
            primaryPersonId = ferdinand.id,
            secondaryPersonId = imelda.id,
            relationshipToRemove = FamilyRelationshipService.RelationshipToRemove.SPOUSE,
            tree = mapOf(ferdinand.id to ferdinand, imelda.id to imelda)
        )
        assertTrue(res.isSuccess)
        val after = res.data!!
        assertEquals("", after[ferdinand.id]!!.marriageDate)
        assertEquals("", after[imelda.id]!!.marriageDate)
        assertTrue(after[ferdinand.id]!!.marriageRecords.isEmpty())
        assertTrue(after[imelda.id]!!.marriageRecords.isEmpty())
    }

    @Test
    fun planTreeDeduplication_clearingAsymmetricalSpouse_alsoClearsOrphanSingleMarriageDate() {
        val husband = Person(
            id = "h1",
            firstName = "Mario",
            lastName = "Cruz",
            gender = "Male",
            birthDate = "1970-01-01",
            maritalStatus = "Married",
            spouseId = "w1",
            marriageDate = "1995"
        )
        val wife1 = Person(
            id = "w1",
            firstName = "Liza",
            lastName = "Cruz",
            gender = "Female",
            birthDate = "1972-01-01",
            maritalStatus = "Married",
            spouseId = "h1",
            marriageDate = "1995"
        )
        // Asymmetrical third profile pointing to living husband who is reciprocally married to wife1
        val asymmetrical = Person(
            id = "w2",
            firstName = "Nora",
            lastName = "Reyes",
            gender = "Female",
            birthDate = "1975-01-01",
            maritalStatus = "Married",
            spouseId = "h1",
            marriageDate = "1990"
        )

        val plan = FirestoreHelper.planTreeDeduplication(listOf(husband, wife1, asymmetrical))
        val cleanedNora = plan.cleanedMembers.first { it.id == "w2" }
        assertEquals("Single", cleanedNora.maritalStatus)
        assertEquals("", cleanedNora.marriageDate)
    }
}
