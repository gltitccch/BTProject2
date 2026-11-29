package com.example.btproject2

import com.example.btproject2.models.Person
import com.example.btproject2.sync.AffectedScope
import com.example.btproject2.sync.InteractiveTreeSyncCoordinator
import com.example.btproject2.sync.SyncChangeType
import com.example.btproject2.sync.TreeSyncEvent
import com.example.btproject2.utils.GenderMedallionPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GenderMedallionAndPhotoSyncTest {

    @Test
    fun genderMedallionPalette_distinctBluePinkNeutralAndDeceasedAcrossThemes() {
        for (isDark in listOf(false, true)) {
            val male = GenderMedallionPalette.resolveColors("Male", isLiving = true, isDark = isDark)
            val female = GenderMedallionPalette.resolveColors("Female", isLiving = true, isDark = isDark)
            val neutral = GenderMedallionPalette.resolveColors("", isLiving = true, isDark = isDark)

            assertNotEquals("Male and Female ring must differ (isDark=$isDark)", male.ring, female.ring)
            assertNotEquals("Male and Female fill must differ (isDark=$isDark)", male.fill, female.fill)
            assertNotEquals("Male and Neutral ring must differ (isDark=$isDark)", male.ring, neutral.ring)
            assertNotEquals("Female and Neutral ring must differ (isDark=$isDark)", female.ring, neutral.ring)

            val deadMale = GenderMedallionPalette.resolveColors("Male", isLiving = false, isDark = isDark)
            val deadFemale = GenderMedallionPalette.resolveColors("Female", isLiving = false, isDark = isDark)
            assertNotEquals("Deceased Male and Female rings must stay distinguishable", deadMale.ring, deadFemale.ring)
            assertEquals("Deceased fills share unified memorial slate tone", deadMale.fill, deadFemale.fill)
            assertNotEquals("Living and Deceased Male rings must differ", male.ring, deadMale.ring)
        }

        val darkMale = GenderMedallionPalette.resolveColors("Male", isLiving = true, isDark = true)
        val lightMale = GenderMedallionPalette.resolveColors("Male", isLiving = true, isDark = false)
        assertNotEquals("Light and Dark Male rings adapt cleanly", darkMale.ring, lightMale.ring)
    }

    @Test
    fun photoSignature_detectsAdditionChangeAndRemoval() {
        assertEquals("", GenderMedallionPalette.photoSignature(null))
        assertEquals("", GenderMedallionPalette.photoSignature("   "))
        val sig1 = GenderMedallionPalette.photoSignature("abc123==")
        val sig2 = GenderMedallionPalette.photoSignature("xyz789==")
        assertTrue(sig1.isNotBlank())
        assertNotEquals(sig1, sig2)
    }

    @Test
    fun syncCoordinator_evictsCachedAvatarWhenPhotoAddedReplacedOrRemoved() {
        val original = Person(
            id = "p_edward",
            treeId = "t1",
            firstName = "Edward",
            lastName = "Russell",
            gender = "Male",
            photoBase64 = "initialPhotoBase64"
        )
        val evictedIds = mutableListOf<String>()
        val coordinator = InteractiveTreeSyncCoordinator(
            treeId = "t1",
            allPersonsList = listOf(original),
            onMemberEvictedFromAvatarCache = { evictedIds.add(it) }
        )

        // 1. Replace photo (even without explicit "photo" affectedField flag)
        val replaced = original.copy(photoBase64 = "updatedPhotoBase64")
        coordinator.applySyncEvent(
            TreeSyncEvent(
                changeType = SyncChangeType.PROFILE_EDITED,
                treeId = "t1",
                primaryPerson = replaced,
                scope = AffectedScope(
                    treeId = "t1",
                    primaryPersonId = "p_edward",
                    affectedFields = setOf("notes")
                )
            )
        )
        assertTrue("Replaced photo must evict stale tree avatar cache", evictedIds.contains("p_edward"))

        // 2. Remove / clear photo back to blank (regression fix: previously skipped when photoBase64 was empty!)
        evictedIds.clear()
        val cleared = replaced.copy(photoBase64 = "")
        coordinator.applySyncEvent(
            TreeSyncEvent(
                changeType = SyncChangeType.PROFILE_EDITED,
                treeId = "t1",
                primaryPerson = cleared,
                scope = AffectedScope(
                    treeId = "t1",
                    primaryPersonId = "p_edward",
                    affectedFields = setOf("notes")
                )
            )
        )
        assertTrue("Cleared photo must evict cached portrait so initials + gender color return", evictedIds.contains("p_edward"))
    }
}
