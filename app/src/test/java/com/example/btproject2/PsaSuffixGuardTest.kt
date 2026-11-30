package com.example.btproject2

import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.engine.MemberFormLiveValidator.FixActionType
import com.example.btproject2.engine.MemberFormLiveValidator.GuardSeverity
import com.example.btproject2.engine.MemberFormLiveValidator.MemberFormDraft
import com.example.btproject2.models.Person
import com.example.btproject2.service.FamilyRelationshipService
import com.example.btproject2.service.FamilyRelationshipService.AuditSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PsaSuffixGuardTest {

    private val fatherPedro = Person(
        id = "father_pedro",
        firstName = "Pedro",
        middleName = "Reyes",
        lastName = "Cruz",
        suffix = "Sr.",
        gender = "Male",
        birthDate = "1970-05-10",
        isLiving = true
    )

    @Test
    fun mismatchedJrSonWithLinkedFather_emitsSoftNamingTipAndNeverBlocksSave() {
        val draft = MemberFormDraft(
            existingPersonId = "child_carlo",
            firstName = "Carlo",
            middleName = "Santos",
            lastName = "Cruz",
            suffix = "Jr.",
            gender = "Male",
            father = fatherPedro
        )

        val summary = MemberFormLiveValidator.validateMemberFormLive(
            draft = draft,
            allMembers = listOf(fatherPedro),
            touchedFields = setOf(MemberFormLiveValidator.FIELD_FIRST_NAME, MemberFormLiveValidator.FIELD_LAST_NAME)
        )

        assertFalse("Soft PSA naming tip must not block Save", summary.hasBlockingErrors)

        val suffixIssue = summary.issueFor(MemberFormLiveValidator.FIELD_SUFFIX)
        assertEquals(GuardSeverity.SOFT_HINT, suffixIssue?.severity)
        assertEquals("Naming Tip", suffixIssue?.badge)
        assertEquals(FixActionType.MATCH_FATHER_NAME_FOR_JR, suffixIssue?.fixType)
        assertEquals("Match Father's Name", suffixIssue?.fixLabel)

        val fatherIssue = summary.issueFor(MemberFormLiveValidator.FIELD_FATHER)
        assertEquals(GuardSeverity.SOFT_HINT, fatherIssue?.severity)
        assertEquals(FixActionType.MATCH_FATHER_NAME_FOR_JR, fatherIssue?.fixType)
    }

    @Test
    fun philippineMiddleNameDifferenceWithMatchingJrFirstAndLast_isFullyValid() {
        val draft = MemberFormDraft(
            existingPersonId = "child_pedro_jr",
            firstName = "Pedro",
            middleName = "Santos", // Mother's maiden surname differs from father's ("Reyes")
            lastName = "Cruz",
            suffix = "Jr.",
            gender = "Male",
            father = fatherPedro
        )

        val summary = MemberFormLiveValidator.validateMemberFormLive(
            draft = draft,
            allMembers = listOf(fatherPedro)
        )

        assertFalse(summary.hasBlockingErrors)
        assertNull(summary.issueFor(MemberFormLiveValidator.FIELD_SUFFIX))
        assertNull(summary.issueFor(MemberFormLiveValidator.FIELD_FATHER))
    }

    @Test
    fun femaleWithJrOrSr_emitsSoftNamingTipWithClearSuffixFix() {
        val draft = MemberFormDraft(
            existingPersonId = "daughter_maria",
            firstName = "Maria",
            lastName = "Cruz",
            suffix = "Jr.",
            gender = "Female",
            father = fatherPedro
        )

        val summary = MemberFormLiveValidator.validateMemberFormLive(
            draft = draft,
            allMembers = listOf(fatherPedro)
        )

        assertFalse(summary.hasBlockingErrors)
        val suffixIssue = summary.issueFor(MemberFormLiveValidator.FIELD_SUFFIX)
        assertEquals(GuardSeverity.SOFT_HINT, suffixIssue?.severity)
        assertEquals(FixActionType.CLEAR_SUFFIX, suffixIssue?.fixType)
        assertEquals("Clear Suffix", suffixIssue?.fixLabel)
    }

    @Test
    fun jrWithoutFatherLinkedOrNumeralII_hasNoWarning() {
        val noFatherDraft = MemberFormDraft(
            firstName = "Carlo",
            lastName = "Cruz",
            suffix = "Jr.",
            gender = "Male",
            father = null
        )
        val numeralDraft = MemberFormDraft(
            firstName = "Carlo",
            lastName = "Cruz",
            suffix = "II",
            gender = "Male",
            father = fatherPedro
        )

        val noFatherSummary = MemberFormLiveValidator.validateMemberFormLive(noFatherDraft, listOf(fatherPedro))
        val numeralSummary = MemberFormLiveValidator.validateMemberFormLive(numeralDraft, listOf(fatherPedro))

        assertNull(noFatherSummary.issueFor(MemberFormLiveValidator.FIELD_SUFFIX))
        assertNull(numeralSummary.issueFor(MemberFormLiveValidator.FIELD_SUFFIX))
    }

    @Test
    fun treeAudit_flagsMismatchedJrAsWarningOnlyAndAcceptsValidMiddleNameMatch() {
        val mismatchChild = Person(
            id = "child_carlo",
            firstName = "Carlo",
            middleName = "Santos",
            lastName = "Cruz",
            suffix = "Jr.",
            gender = "Male",
            birthDate = "1998-04-12",
            fatherId = fatherPedro.id
        )
        val validChild = Person(
            id = "child_pedro_jr",
            firstName = "Pedro",
            middleName = "Santos",
            lastName = "Cruz",
            suffix = "Jr.",
            gender = "Male",
            birthDate = "2000-08-20",
            fatherId = fatherPedro.id
        )

        val service = FamilyRelationshipService()
        val report = service.auditFamilyTree(
            mapOf(
                fatherPedro.id to fatherPedro,
                mismatchChild.id to mismatchChild,
                validChild.id to validChild
            )
        )

        val jrWarnings = report.issues.filter { it.title == "Double-Check \"Jr.\" Suffix" }
        assertEquals(1, jrWarnings.size)
        assertEquals(AuditSeverity.WARNING, jrWarnings.first().severity)
        assertTrue(jrWarnings.first().description.contains("Carlo"))
        assertEquals(0, report.criticalErrorCount)
    }
}
