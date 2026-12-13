package com.example.btproject2.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailPrivacyMaskerTest {

    @Test
    fun mask_standardEmail_masksAllButFirstCharAndDomain() {
        assertEquals("j***@gmail.com", EmailPrivacyMasker.mask("juan.delacruz@gmail.com"))
        assertEquals("a***@kintrace.ph", EmailPrivacyMasker.mask("admin@kintrace.ph"))
        assertEquals("x***@test.org", EmailPrivacyMasker.mask("x@test.org"))
    }

    @Test
    fun mask_blankOrInvalid_returnsSafeFallback() {
        assertEquals("your email", EmailPrivacyMasker.mask(null))
        assertEquals("your email", EmailPrivacyMasker.mask(""))
        assertEquals("your email", EmailPrivacyMasker.mask("   "))
        assertEquals("your email", EmailPrivacyMasker.mask("not-an-email"))
    }

    @Test
    fun validatePasswordChange_blocksBlankCurrentAndReuseAndMismatch() {
        assertNotNull(EmailPrivacyMasker.validatePasswordChange("", "Strong@2026", "Strong@2026"))
        assertNotNull(EmailPrivacyMasker.validatePasswordChange("OldPass@1", "weak", "weak"))
        val reuseErr = EmailPrivacyMasker.validatePasswordChange("Strong@2026", "Strong@2026", "Strong@2026")
        assertNotNull(reuseErr)
        assertTrue(reuseErr!!.contains("same as your current password", ignoreCase = true))

        val mismatchErr = EmailPrivacyMasker.validatePasswordChange("OldPass@1", "Strong@2026", "Other@2026")
        assertNotNull(mismatchErr)

        assertNull(EmailPrivacyMasker.validatePasswordChange("OldPass@1", "Strong@2026", "Strong@2026"))
    }

    @Test
    fun friendlyReauthError_mapsRawFirebaseMessagesToPlainEnglish() {
        val wrong = EmailPrivacyMasker.friendlyReauthError(Exception("The supplied auth credential is incorrect, malformed or has expired."))
        assertTrue(wrong.contains("Current password is incorrect", ignoreCase = true))

        val throttled = EmailPrivacyMasker.friendlyReauthError(Exception("We have blocked all requests from this device due to unusual activity."))
        assertTrue(throttled.contains("Too many attempts", ignoreCase = true))
    }
}
