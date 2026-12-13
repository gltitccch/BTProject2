package com.example.btproject2.models

import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName

/**
 * Structured record of an original family-joining bridge inside a Merged Master Clan Tree.
 * Stores the exact remapped Master Clan member IDs so [MasterClanBridgeGuard] can protect
 * ONLY the founding union link(s) across Marriage Union, Parent+Child (Bio/Adoptive),
 * Same Relative, and Sibling Lineage — never interfering with regular non-bridge edits.
 */
@IgnoreExtraProperties
data class MasterClanBridgeRecord(
    val bridgeMode: String = "",
    val mergedPersonAId: String = "",
    val mergedPersonBId: String = "",
    val mergedPersonAName: String = "",
    val mergedPersonBName: String = "",
    val parentIsTreeB: Boolean = false,
    val isAdoptiveParent: Boolean = false,
    val sourceTreeAId: String = "",
    val sourceTreeBId: String = "",
    val summary: String = "",
    val sharedFatherId: String = "",
    val sharedMotherId: String = ""
)

@IgnoreExtraProperties
data class FamilyTree(
    val id: String = "",
    val name: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val ownerEmail: String = "",
    val inviteCode: String = "",
    @get:PropertyName("isPrivate") @set:PropertyName("isPrivate") var isPrivate: Boolean = false,
    val memberCount: Int = 1,
    val memberQuota: Int = DEFAULT_FREEMIUM_QUOTA,
    val previousMemberQuota: Int = DEFAULT_FREEMIUM_QUOTA,
    @get:PropertyName("quotaExpansionRequested") @set:PropertyName("quotaExpansionRequested") var quotaExpansionRequested: Boolean = false,
    val quotaRequestedAt: Long = 0L,
    val quotaApprovedAt: Long = 0L,
    val quotaApprovedBy: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val treeType: String = TREE_TYPE_PERSONAL,
    val bridgeDescription: String = "",
    val mergeInviteCode: String = "",
    val sourceTree1Id: String = "",
    val sourceTree2Id: String = "",
    val coOwnerIds: List<String> = emptyList(),
    val founderRole: String = "",
    val founderPersonId: String = "",
    @get:PropertyName("isPremium") @set:PropertyName("isPremium") var isPremium: Boolean = false,
    val connectedSourceTreeIds: List<String> = emptyList(),
    val connectedSourceNames: List<String> = emptyList(),
    val bridgeMode: String = "",
    val bridgePersonAId: String = "",
    val bridgePersonBId: String = "",
    val bridgeParentIsTreeB: Boolean = false,
    val bridgeParentIsAdoptive: Boolean = false,
    val bridgeAllowPedigreeCollapse: Boolean = false,
    val bridgePreferTreeBPrimary: Boolean = false,
    val bridgeAllowSharedRelativeReview: Boolean = false,
    val bridgeHistory: List<String> = emptyList(),
    val originalBridges: List<MasterClanBridgeRecord> = emptyList(),
    val updatedAt: Long = 0L,
    val lastSyncedAt: Long = 0L,
    @get:PropertyName("isSoftDeleted") @set:PropertyName("isSoftDeleted") var isSoftDeleted: Boolean = false,
    val deletedAt: Long = 0L,
    val purgeAfter: Long = 0L,
    val deletedByUserId: String = "",
    val deletedByName: String = "",
    val momentQuota: Int = FREE_MOMENTS_CAP
) {
    val isFreeTier: Boolean
        get() = !isPremium

    fun isAudioCapped(storiesCount: Int): Boolean {
        return !isPremium && storiesCount >= FREE_AUDIO_CAP
    }

    fun effectiveMomentQuota(): Int {
        return when {
            momentQuota > FREE_MOMENTS_CAP -> momentQuota
            isPremium -> HERITAGE_PASS_MOMENTS_CAP
            momentQuota > 0 -> momentQuota
            else -> FREE_MOMENTS_CAP
        }
    }

    val effectiveQuota: Int
        get() = if (memberQuota > 0) memberQuota else DEFAULT_FREEMIUM_QUOTA

    fun isCapped(liveMemberCount: Int = memberCount): Boolean {
        return liveMemberCount >= effectiveQuota
    }

    fun isNearCap(liveMemberCount: Int = memberCount): Boolean {
        val threshold = (effectiveQuota * NEAR_CAP_RATIO).toInt().coerceAtLeast(1)
        return liveMemberCount in threshold until effectiveQuota
    }

    fun nextExpandedQuota(increment: Int = EXPANSION_STEP): Int {
        return when {
            effectiveQuota < 200 -> 200
            effectiveQuota < 500 -> 500
            else -> effectiveQuota + increment
        }
    }

    @com.google.firebase.firestore.Exclude
    fun isOwnedBy(userId: String): Boolean {
        return ownerId.isEmpty() || (userId.isNotBlank() && (ownerId == userId || coOwnerIds.contains(userId)))
    }

    /**
     * Strict ownership check for destructive actions (delete tree, recovery restore).
     * Never falls back to true when [ownerId] or [userId] is blank.
     */
    @com.google.firebase.firestore.Exclude
    fun isStrictOwner(userId: String): Boolean {
        return userId.isNotBlank() && (ownerId == userId || coOwnerIds.contains(userId))
    }

    @com.google.firebase.firestore.Exclude
    fun isMergedClan(): Boolean {
        return treeType.equals(TREE_TYPE_MERGED_CLAN, ignoreCase = true)
    }

    @com.google.firebase.firestore.Exclude
    fun switcherDisplayLabel(): String {
        return if (isMergedClan()) "🏛️ $name (Merged Clan)" else name
    }

    @com.google.firebase.firestore.Exclude
    fun effectiveSourceTreeIds(): List<String> {
        return (connectedSourceTreeIds + listOf(sourceTree1Id, sourceTree2Id))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    @com.google.firebase.firestore.Exclude
    fun effectiveSourceNames(): List<String> {
        return connectedSourceNames
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    companion object {
        const val TREE_TYPE_PERSONAL = "PERSONAL"
        const val TREE_TYPE_MERGED_CLAN = "MERGED_CLAN"
        const val DEFAULT_FREEMIUM_QUOTA = 50
        const val EXPANSION_STEP = 150
        const val NEAR_CAP_RATIO = 0.85
        const val FREE_AUDIO_CAP = 5
        const val FREE_MOMENTS_CAP = 15
        const val FREE_PHOTOS_PER_MOMENT = 2
        const val HERITAGE_PASS_MOMENTS_CAP = 300
        const val PREMIUM_PHOTOS_PER_MOMENT = 3
        const val BOOSTER_MOMENTS_STEP = 300
        const val HERITAGE_PASS_PRICE_PHP = 99.0
        const val EXPANSION_BOOSTER_PRICE_PHP = 50.0
    }
}
