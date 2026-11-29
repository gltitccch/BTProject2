package com.example.btproject2

import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.UserProfile
import com.example.btproject2.utils.ClanVaultPinManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClanVaultPinManagerTest {

    @Test
    fun weakPinsAndSequentialRunsAreBlocked() {
        val weakSamples = listOf("0000", "1111", "7777", "1234", "4321", "2345", "9876", "2026", "12", "abcd")
        for (sample in weakSamples) {
            assertTrue("Expected $sample to be blocked as weak", ClanVaultPinManager.isWeakPin(sample))
            assertNotNull("Expected error message for $sample", ClanVaultPinManager.validateNewPin(sample))
        }
    }

    @Test
    fun strongPinsPassValidationAndSaltedHashingWorks() {
        assertNull(ClanVaultPinManager.validateNewPin("2468"))
        assertNull(ClanVaultPinManager.validateNewPin("8391"))

        val salt1 = ClanVaultPinManager.generateSalt()
        val salt2 = ClanVaultPinManager.generateSalt()
        assertNotEquals(salt1, salt2)

        val hash = ClanVaultPinManager.hashSecret("2468", salt1)
        assertEquals(64, hash.length)
        assertTrue(ClanVaultPinManager.verifyPin("2468", hash, salt1))
        assertFalse(ClanVaultPinManager.verifyPin("2469", hash, salt1))
        assertFalse(ClanVaultPinManager.verifyPin("2468", hash, salt2))
    }

    @Test
    fun recoveryAnswerVerificationIsCaseInsensitiveAndTrimmed() {
        val salt = ClanVaultPinManager.generateSalt()
        val answerHash = ClanVaultPinManager.hashSecret("Cebu City", salt)

        assertTrue(ClanVaultPinManager.verifyRecoveryAnswer("cebu city", answerHash, salt))
        assertTrue(ClanVaultPinManager.verifyRecoveryAnswer("  CEBU CITY ", answerHash, salt))
        assertFalse(ClanVaultPinManager.verifyRecoveryAnswer("Davao City", answerHash, salt))
        assertFalse(ClanVaultPinManager.verifyRecoveryAnswer("", answerHash, salt))
    }

    @Test
    fun daysRemainingAndPurgeBoundaryComputeAccurately() {
        val dayMs = 24L * 60L * 60L * 1000L
        val now = 1_700_000_000_000L
        val purgeAt = now + ClanVaultPinManager.RECOVERY_WINDOW_MS

        assertEquals(30, ClanVaultPinManager.daysRemainingInRecovery(purgeAt, now))
        assertFalse(ClanVaultPinManager.isExpiredForPurge(purgeAt, now))

        assertEquals(1, ClanVaultPinManager.daysRemainingInRecovery(purgeAt, purgeAt - 1000L))
        assertFalse(ClanVaultPinManager.isExpiredForPurge(purgeAt, purgeAt - 1000L))

        assertEquals(0, ClanVaultPinManager.daysRemainingInRecovery(purgeAt, purgeAt))
        assertTrue(ClanVaultPinManager.isExpiredForPurge(purgeAt, purgeAt))
        assertEquals(15, ClanVaultPinManager.daysRemainingInRecovery(purgeAt, now + (15L * dayMs)))
    }

    @Test
    fun strictOwnerRejectsBlankOwnerAndCollaborators() {
        val legacyBlankTree = FamilyTree(id = "t1", name = "Blank Owner", ownerId = "")
        assertFalse(legacyBlankTree.isStrictOwner("user_123"))

        val ownedTree = FamilyTree(
            id = "t2",
            name = "Santos Family",
            ownerId = "owner_1",
            coOwnerIds = listOf("co_2")
        )
        assertTrue(ownedTree.isStrictOwner("owner_1"))
        assertTrue(ownedTree.isStrictOwner("co_2"))
        assertFalse(ownedTree.isStrictOwner("editor_3"))
        assertFalse(ownedTree.isStrictOwner(""))
    }

    @Test
    fun userProfileHasVaultPinReflectsHashAndSaltPresence() {
        val emptyProfile = UserProfile(id = "u1")
        assertFalse(emptyProfile.hasVaultPin)

        val lockedProfile = emptyProfile.copy(vaultPinHash = "abc", vaultPinSalt = "def")
        assertTrue(lockedProfile.hasVaultPin)
    }
}
