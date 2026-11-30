package com.example.btproject2

import com.example.btproject2.models.FamilyMoment
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.MomentPhoto
import com.example.btproject2.utils.FamilyMomentPolicy
import com.example.btproject2.utils.FamilyMomentPolicy.HomeMomentsDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyMomentsPolicyTest {

    @Test
    fun allApprovedRolesCanPostAndInteract_pendingAndBlankBlocked() {
        assertTrue(FamilyMomentPolicy.canPostOrInteract("Owner", isTreeOwner = true))
        assertTrue(FamilyMomentPolicy.canPostOrInteract("Co-Owner"))
        assertTrue(FamilyMomentPolicy.canPostOrInteract("Editor"))
        assertTrue(FamilyMomentPolicy.canPostOrInteract("Backup_Steward"))
        assertTrue(FamilyMomentPolicy.canPostOrInteract("Viewer"))

        assertFalse(FamilyMomentPolicy.canPostOrInteract("Pending_Join"))
        assertFalse(FamilyMomentPolicy.canPostOrInteract("Revoked"))
        assertFalse(FamilyMomentPolicy.canPostOrInteract(""))
        assertFalse(FamilyMomentPolicy.canPostOrInteract(null))
    }

    @Test
    fun ownerCanModerateAnyPost_editorAndViewerCanDeleteOwnPostsOnly() {
        val editorsPost = FamilyMoment(id = "m1", authorUserId = "uid_editor", authorRole = "Editor")

        assertTrue(FamilyMomentPolicy.canDeleteMoment(editorsPost, "uid_owner", "Owner", isTreeOwner = true))
        assertTrue(FamilyMomentPolicy.canDeleteMoment(editorsPost, "uid_co", "Co-Owner"))
        assertTrue(FamilyMomentPolicy.canDeleteMoment(editorsPost, "uid_editor", "Editor"))
        assertFalse(FamilyMomentPolicy.canDeleteMoment(editorsPost, "uid_other_viewer", "Viewer"))

        val viewersOwnPost = FamilyMoment(id = "m2", authorUserId = "uid_viewer", authorRole = "Viewer")
        assertTrue(FamilyMomentPolicy.canDeleteMoment(viewersOwnPost, "uid_viewer", "Viewer"))
        assertFalse(FamilyMomentPolicy.canDeleteMoment(viewersOwnPost, "uid_editor", "Editor"))
    }

    @Test
    fun heritagePassTierLimitsAndEligibilityChecks() {
        val freeTree = FamilyTree(id = "t_free", isPremium = false, momentQuota = 15)
        val premiumTree = FamilyTree(id = "t_pro", isPremium = true, momentQuota = 300)
        val boostedTree = FamilyTree(id = "t_boost", isPremium = true, momentQuota = 600)

        assertEquals(2, FamilyMomentPolicy.maxPhotosPerPost(freeTree))
        assertEquals(15, FamilyMomentPolicy.maxMomentsForTree(freeTree))
        assertEquals(3, FamilyMomentPolicy.maxPhotosPerPost(premiumTree))
        assertEquals(300, FamilyMomentPolicy.maxMomentsForTree(premiumTree))
        assertEquals(600, FamilyMomentPolicy.maxMomentsForTree(boostedTree))

        // 2 photos within cap allowed on Free
        val freeOk = FamilyMomentPolicy.evaluatePostEligibility(freeTree, currentMomentCount = 14, requestedPhotoCount = 2)
        assertTrue(freeOk.allowed)

        // 3rd photo on Free triggers Heritage Pass upgrade prompt
        val free3Photos = FamilyMomentPolicy.evaluatePostEligibility(freeTree, currentMomentCount = 2, requestedPhotoCount = 3)
        assertFalse(free3Photos.allowed)
        assertTrue(free3Photos.needsHeritagePassUpgrade)

        // 15th moment already reached on Free
        val freeCapped = FamilyMomentPolicy.evaluatePostEligibility(freeTree, currentMomentCount = 15, requestedPhotoCount = 1)
        assertFalse(freeCapped.allowed)
        assertTrue(freeCapped.needsHeritagePassUpgrade)

        // Heritage Pass allows 3 photos at count 150
        val proOk = FamilyMomentPolicy.evaluatePostEligibility(premiumTree, currentMomentCount = 150, requestedPhotoCount = 3)
        assertTrue(proOk.allowed)
    }

    @Test
    fun adaptiveHomePlacementNeverCrowdsGrowFromYou() {
        // Fresh account with Grow From You visible: ALWAYS compact row below Storybook even if moments exist
        assertEquals(
            HomeMomentsDisplayMode.COMPACT_ROW_BELOW_STORYBOOK,
            FamilyMomentPolicy.resolveHomeDisplayMode(isGrowFromYouVisible = true, momentCount = 0)
        )
        assertEquals(
            HomeMomentsDisplayMode.COMPACT_ROW_BELOW_STORYBOOK,
            FamilyMomentPolicy.resolveHomeDisplayMode(isGrowFromYouVisible = true, momentCount = 3)
        )

        // Active tree with Grow From You gone, 0 moments: stays slim compact row
        assertEquals(
            HomeMomentsDisplayMode.COMPACT_ROW_BELOW_STORYBOOK,
            FamilyMomentPolicy.resolveHomeDisplayMode(isGrowFromYouVisible = false, momentCount = 0)
        )

        // Active tree with Grow From You gone & 1+ moments: promotes to Rich top card
        assertEquals(
            HomeMomentsDisplayMode.RICH_CARD_AT_TOP,
            FamilyMomentPolicy.resolveHomeDisplayMode(isGrowFromYouVisible = false, momentCount = 1)
        )
    }

    @Test
    fun reactionToggleAndSummaryFormattingWorkCleanly() {
        val (r1, n1) = FamilyMomentPolicy.applyReactionToggle(
            currentReactions = emptyMap(),
            currentNames = emptyMap(),
            userId = "u1",
            displayFirstName = "Renzy",
            reactionType = FamilyMoment.REACTION_HEART
        )
        assertEquals(FamilyMoment.REACTION_HEART, r1["u1"])
        assertEquals("Renzy", n1["u1"])

        // Switching heart -> candle updates instead of duplicating
        val (r2, n2) = FamilyMomentPolicy.applyReactionToggle(
            currentReactions = r1,
            currentNames = n1,
            userId = "u1",
            displayFirstName = "Renzy",
            reactionType = FamilyMoment.REACTION_CANDLE
        )
        assertEquals(FamilyMoment.REACTION_CANDLE, r2["u1"])
        assertEquals(1, r2.size)

        // Tapping candle again removes reaction cleanly
        val (r3, n3) = FamilyMomentPolicy.applyReactionToggle(
            currentReactions = r2,
            currentNames = n2,
            userId = "u1",
            displayFirstName = "Renzy",
            reactionType = FamilyMoment.REACTION_CANDLE
        )
        assertTrue(r3.isEmpty())
        assertTrue(n3.isEmpty())

        val summary = FamilyMomentPolicy.formatReactorsSummary(
            reactions = mapOf("u2" to "heart", "u1" to "heart"),
            reactionNames = mapOf("u2" to "Sofia", "u1" to "Renzy"),
            currentUserId = "u1"
        )
        assertEquals("Sofia, You", summary)
    }

    @Test
    fun cloudPayloadSafetyCapProtectsFirestoreDocumentLimit() {
        val safePhotos = listOf(
            MomentPhoto(id = "1", photoBase64 = "a".repeat(200_000)),
            MomentPhoto(id = "2", photoBase64 = "b".repeat(200_000)),
            MomentPhoto(id = "3", photoBase64 = "c".repeat(200_000))
        )
        assertTrue(FamilyMomentPolicy.isPayloadWithinCloudSafetyCap(safePhotos))

        val oversized = listOf(
            MomentPhoto(id = "1", photoBase64 = "a".repeat(450_000)),
            MomentPhoto(id = "2", photoBase64 = "b".repeat(450_000))
        )
        assertFalse(FamilyMomentPolicy.isPayloadWithinCloudSafetyCap(oversized))
    }
}
