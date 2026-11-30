package com.example.btproject2.models

import com.google.firebase.firestore.IgnoreExtraProperties

@IgnoreExtraProperties
data class MomentPhoto(
    val id: String = "",
    /**
     * Future-proof cloud file storage URL (e.g., Cloudflare R2 / Firebase Storage).
     * When non-blank, loaders prefer [photoUrl] over [photoBase64].
     */
    val photoUrl: String = "",
    /**
     * Compressed phone-screen JPEG encoded as Base64 for zero-cost Firebase Spark support.
     * Kept under ~165 KB per photo so 1-3 photos stay safely under Firestore's 1 MB doc cap.
     */
    val photoBase64: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val sizeKb: Int = 0
)

@IgnoreExtraProperties
data class MomentComment(
    val id: String = "",
    val authorUserId: String = "",
    val authorPersonId: String = "",
    val authorName: String = "",
    val text: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@IgnoreExtraProperties
data class FamilyMoment(
    val id: String = "",
    val treeId: String = "",
    val authorUserId: String = "",
    val authorPersonId: String = "",
    val authorName: String = "",
    val authorRole: String = "Member",
    val occasion: String = OCCASION_REUNION,
    val caption: String = "",
    val place: String = "",
    val momentDateLabel: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val photos: List<MomentPhoto> = emptyList(),
    val taggedPersonIds: List<String> = emptyList(),
    /**
     * Map of userId -> reaction key ("heart", "candle", or "celebrate").
     */
    val reactions: Map<String, String> = emptyMap(),
    /**
     * Map of userId -> short display first name for showing "Elena, Sofia, You".
     */
    val reactionNames: Map<String, String> = emptyMap(),
    val comments: List<MomentComment> = emptyList()
) {
    fun countReaction(type: String): Int {
        return reactions.values.count { it.equals(type, ignoreCase = true) }
    }

    fun userReaction(userId: String): String? {
        if (userId.isBlank()) return null
        return reactions[userId]?.takeIf { it.isNotBlank() }
    }

    fun totalReactionsCount(): Int = reactions.size

    companion object {
        const val OCCASION_ALL = "All"
        const val OCCASION_REUNION = "Reunion"
        const val OCCASION_BIRTHDAY = "Birthday"
        const val OCCASION_MEMORIAL = "Memorial"
        const val OCCASION_MILESTONE = "Milestone"
        const val OCCASION_THROWBACK = "Throwback"
        const val OCCASION_EVERYDAY = "Everyday"

        val FILTER_OCCASIONS = listOf(
            OCCASION_ALL,
            OCCASION_REUNION,
            OCCASION_BIRTHDAY,
            OCCASION_MEMORIAL,
            OCCASION_MILESTONE,
            OCCASION_THROWBACK,
            OCCASION_EVERYDAY
        )

        val COMPOSER_OCCASIONS = listOf(
            OCCASION_REUNION,
            OCCASION_BIRTHDAY,
            OCCASION_MEMORIAL,
            OCCASION_MILESTONE,
            OCCASION_THROWBACK,
            OCCASION_EVERYDAY
        )

        const val REACTION_HEART = "heart"
        const val REACTION_CANDLE = "candle"
        const val REACTION_CELEBRATE = "celebrate"
    }
}
