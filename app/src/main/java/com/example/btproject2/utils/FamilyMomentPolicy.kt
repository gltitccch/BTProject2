package com.example.btproject2.utils

import com.example.btproject2.models.FamilyMoment
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.MomentPhoto

/**
 * Pure-Kotlin policy engine for KinTrace Family Moments:
 * - All approved tree members (Owner, Co-Owner, Editor, Viewer) can view, post, react, and comment.
 * - Owners/Co-Owners can moderate (delete) any post; Editors & Viewers can delete their own posts.
 * - Enforces Free vs Heritage Pass tier limits and Firestore document size safety.
 * - Determines adaptive Home placement so fresh accounts never collide with "Grow From You".
 */
object FamilyMomentPolicy {

    const val MAX_TOTAL_BASE64_BYTES = 760_000
    const val MAX_SINGLE_PHOTO_KB = 165
    const val MAX_CAPTION_LENGTH = 500
    const val MAX_COMMENT_LENGTH = 260

    enum class HomeMomentsDisplayMode {
        COMPACT_ROW_BELOW_STORYBOOK,
        RICH_CARD_AT_TOP
    }

    data class QuotaEvaluation(
        val allowed: Boolean,
        val currentCount: Int,
        val maxAllowed: Int,
        val maxPhotosPerPost: Int,
        val needsHeritagePassUpgrade: Boolean,
        val message: String = ""
    )

    fun isApprovedRole(role: String?): Boolean {
        val clean = role?.trim().orEmpty()
        if (clean.isEmpty()) return false
        return clean.equals("Owner", ignoreCase = true) ||
            clean.equals("Co-Owner", ignoreCase = true) ||
            clean.equals("Editor", ignoreCase = true) ||
            clean.equals("Backup_Steward", ignoreCase = true) ||
            clean.equals("Viewer", ignoreCase = true)
    }

    fun isOwnerRole(role: String?): Boolean {
        val clean = role?.trim().orEmpty()
        return clean.equals("Owner", ignoreCase = true) ||
            clean.equals("Co-Owner", ignoreCase = true)
    }

    fun canPostOrInteract(role: String?, isTreeOwner: Boolean = false): Boolean {
        return isTreeOwner || isApprovedRole(role)
    }

    fun canDeleteMoment(
        moment: FamilyMoment,
        currentUserId: String,
        role: String?,
        isTreeOwner: Boolean = false
    ): Boolean {
        if (currentUserId.isBlank()) return false
        if (isTreeOwner || isOwnerRole(role)) return true
        return moment.authorUserId == currentUserId
    }

    fun maxPhotosPerPost(tree: FamilyTree?): Int {
        return if (tree?.isPremium == true) {
            FamilyTree.PREMIUM_PHOTOS_PER_MOMENT
        } else {
            FamilyTree.FREE_PHOTOS_PER_MOMENT
        }
    }

    fun maxMomentsForTree(tree: FamilyTree?): Int {
        return tree?.effectiveMomentQuota() ?: FamilyTree.FREE_MOMENTS_CAP
    }

    fun evaluatePostEligibility(
        tree: FamilyTree?,
        currentMomentCount: Int,
        requestedPhotoCount: Int
    ): QuotaEvaluation {
        val maxMoments = maxMomentsForTree(tree)
        val maxPhotos = maxPhotosPerPost(tree)
        val isPremium = tree?.isPremium == true

        if (currentMomentCount >= maxMoments) {
            val msg = if (isPremium) {
                "Your clan reached $maxMoments Moments. Add an Expansion Booster (+300 Moments) to keep sharing."
            } else {
                "Your free tree reached $maxMoments Family Moments. Upgrade to Heritage Pass (₱99) to unlock 300 Moments & up to 3 photos per post."
            }
            return QuotaEvaluation(
                allowed = false,
                currentCount = currentMomentCount,
                maxAllowed = maxMoments,
                maxPhotosPerPost = maxPhotos,
                needsHeritagePassUpgrade = true,
                message = msg
            )
        }

        if (requestedPhotoCount > maxPhotos) {
            val msg = if (isPremium) {
                "You can attach up to $maxPhotos photos per Family Moment."
            } else {
                "Free trees include up to $maxPhotos photos per Moment. Upgrade to Heritage Pass (₱99) for 3 photos per post & 300 Moments."
            }
            return QuotaEvaluation(
                allowed = false,
                currentCount = currentMomentCount,
                maxAllowed = maxMoments,
                maxPhotosPerPost = maxPhotos,
                needsHeritagePassUpgrade = !isPremium,
                message = msg
            )
        }

        return QuotaEvaluation(
            allowed = true,
            currentCount = currentMomentCount,
            maxAllowed = maxMoments,
            maxPhotosPerPost = maxPhotos,
            needsHeritagePassUpgrade = false
        )
    }

    fun isPayloadWithinCloudSafetyCap(photos: List<MomentPhoto>): Boolean {
        val totalChars = photos.sumOf { it.photoBase64.length }
        return totalChars <= MAX_TOTAL_BASE64_BYTES
    }

    fun applyReactionToggle(
        currentReactions: Map<String, String>,
        currentNames: Map<String, String>,
        userId: String,
        displayFirstName: String,
        reactionType: String
    ): Pair<Map<String, String>, Map<String, String>> {
        if (userId.isBlank()) return currentReactions to currentNames
        val nextReactions = currentReactions.toMutableMap()
        val nextNames = currentNames.toMutableMap()
        val existing = nextReactions[userId]
        if (existing != null && existing.equals(reactionType, ignoreCase = true)) {
            nextReactions.remove(userId)
            nextNames.remove(userId)
        } else {
            nextReactions[userId] = reactionType
            val cleanName = displayFirstName.trim().ifBlank { "Family Member" }
            nextNames[userId] = cleanName
        }
        return nextReactions to nextNames
    }

    fun formatReactorsSummary(
        reactions: Map<String, String>,
        reactionNames: Map<String, String>,
        currentUserId: String
    ): String {
        if (reactions.isEmpty()) return ""
        val names = mutableListOf<String>()
        var hasSelf = false
        reactions.keys.forEach { uid ->
            if (uid == currentUserId) {
                hasSelf = true
            } else {
                val n = reactionNames[uid]?.trim().orEmpty()
                if (n.isNotEmpty()) names.add(n)
            }
        }
        if (hasSelf) names.add("You")
        if (names.isEmpty()) return "${reactions.size} family member${if (reactions.size == 1) "" else "s"}"
        return when {
            names.size <= 3 -> names.joinToString(", ")
            else -> "${names.take(3).joinToString(", ")} +${names.size - 3} more"
        }
    }

    fun resolveHomeDisplayMode(
        isGrowFromYouVisible: Boolean,
        momentCount: Int
    ): HomeMomentsDisplayMode {
        return if (!isGrowFromYouVisible && momentCount > 0) {
            HomeMomentsDisplayMode.RICH_CARD_AT_TOP
        } else {
            HomeMomentsDisplayMode.COMPACT_ROW_BELOW_STORYBOOK
        }
    }
}
