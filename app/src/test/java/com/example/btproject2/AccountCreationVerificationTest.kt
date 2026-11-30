package com.example.btproject2

import com.example.btproject2.utils.EmailDeliverabilityVerifier
import com.example.btproject2.utils.EmailDeliverabilityVerifier.EmailCheckStatus
import com.example.btproject2.utils.EmailDeliverabilityVerifier.MxLookupOutcome
import com.example.btproject2.utils.OnboardingIdentityHelper
import com.example.btproject2.utils.RegistrationValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AccountCreationVerificationTest {

    @Before
    fun setUp() {
        EmailDeliverabilityVerifier.clearCacheForTesting()
    }

    @Test
    fun `suggestEmailTypoCorrection catches common misspelled domains`() {
        assertEquals("renzy@gmail.com", RegistrationValidator.suggestEmailTypoCorrection("renzy@gamil.com"))
        assertEquals("renzy@gmail.com", RegistrationValidator.suggestEmailTypoCorrection("renzy@gmial.com"))
        assertEquals("renzy@yahoo.com", RegistrationValidator.suggestEmailTypoCorrection("renzy@yaho.com"))
        assertEquals("renzy@outlook.com", RegistrationValidator.suggestEmailTypoCorrection("renzy@outlok.com"))
        assertEquals("renzy@icloud.com", RegistrationValidator.suggestEmailTypoCorrection("renzy@iclod.com"))
        assertNull(RegistrationValidator.suggestEmailTypoCorrection("renzy@gmail.com"))
    }

    @Test
    fun `parseDnsOverHttpsMxJson parses active MX, NXDOMAIN, null MX, and errors`() {
        val validMxJson = """
            {"Status":0,"Answer":[{"name":"gmail.com.","type":15,"TTL":3600,"data":"5 gmail-smtp-in.l.google.com."}]}
        """.trimIndent()
        assertEquals(MxLookupOutcome.HAS_MAIL_SERVER, EmailDeliverabilityVerifier.parseDnsOverHttpsMxJson(validMxJson))

        val nxDomainJson = """{"Status":3,"Comment":"Non-Existent Domain"}"""
        assertEquals(MxLookupOutcome.NO_MAIL_SERVER, EmailDeliverabilityVerifier.parseDnsOverHttpsMxJson(nxDomainJson))

        val noAnswerJson = """{"Status":0,"Question":[{"name":"nomail.example.","type":15}]}"""
        assertEquals(MxLookupOutcome.NO_MAIL_SERVER, EmailDeliverabilityVerifier.parseDnsOverHttpsMxJson(noAnswerJson))

        val nullMxJson = """
            {"Status":0,"Answer":[{"name":"example.com.","type":15,"TTL":3600,"data":"0 ."}]}
        """.trimIndent()
        assertEquals(MxLookupOutcome.NO_MAIL_SERVER, EmailDeliverabilityVerifier.parseDnsOverHttpsMxJson(nullMxJson))

        assertEquals(MxLookupOutcome.NETWORK_ERROR, EmailDeliverabilityVerifier.parseDnsOverHttpsMxJson("not-json"))
    }

    @Test
    fun `verifySync runs full 4-layer pipeline cleanly across all outcomes`() {
        val emptyRes = EmailDeliverabilityVerifier.verifySync("   ")
        assertEquals(EmailCheckStatus.EMPTY, emptyRes.status)
        assertFalse(emptyRes.allowsContinuation)

        val badFormat = EmailDeliverabilityVerifier.verifySync("renzy-invalid-email")
        assertEquals(EmailCheckStatus.INVALID_FORMAT, badFormat.status)
        assertFalse(badFormat.allowsContinuation)

        val typoRes = EmailDeliverabilityVerifier.verifySync("renzy@gamil.com")
        assertEquals(EmailCheckStatus.TYPO_SUGGESTED, typoRes.status)
        assertEquals("renzy@gmail.com", typoRes.suggestedEmail)
        assertFalse(typoRes.allowsContinuation)

        val burnerRes = EmailDeliverabilityVerifier.verifySync("temp@mailinator.com")
        assertEquals(EmailCheckStatus.DISPOSABLE_BLOCKED, burnerRes.status)
        assertFalse(burnerRes.allowsContinuation)

        val fakeDomainRes = EmailDeliverabilityVerifier.verifySync("juan@notarealdomain999.com") {
            MxLookupOutcome.NO_MAIL_SERVER
        }
        assertEquals(EmailCheckStatus.MAIL_SERVER_NOT_FOUND, fakeDomainRes.status)
        assertFalse(fakeDomainRes.allowsContinuation)

        val verifiedRes = EmailDeliverabilityVerifier.verifySync("renzy.bugarin@gmail.com") {
            MxLookupOutcome.HAS_MAIL_SERVER
        }
        assertEquals(EmailCheckStatus.VERIFIED, verifiedRes.status)
        assertTrue(verifiedRes.allowsContinuation)

        val offlineRes = EmailDeliverabilityVerifier.verifySync("renzy@gmail.com") {
            MxLookupOutcome.NETWORK_ERROR
        }
        assertEquals(EmailCheckStatus.OFFLINE_FALLBACK_ALLOWED, offlineRes.status)
        assertTrue(offlineRes.allowsContinuation)
    }

    @Test
    fun `nameplate tree suggestions derive cleanly from Philippine surnames`() {
        val suggestions = OnboardingIdentityHelper.suggestTreeNames("Bugarin", "Santos")
        assertEquals(listOf("Bugarin Family", "Bugarin Clan", "Bugarin–Santos Family"), suggestions)
    }
}
