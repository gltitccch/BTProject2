package com.example.btproject2.utils

/**
 * Pure Kotlin single source of truth for KinTrace Botanical Family-Tree Role Badges,
 * capability clearance rules, and hard safety bounds for the 60fps botanical animations.
 */
object BotanicalRolePolicy {

    const val MAX_TREE_RECURSION_DEPTH = 3
    const val MAX_TOTAL_BRANCH_SEGMENTS = 7 // 2^3 - 1 = 7 segments total
    const val MAX_PARTICLE_POOL_SIZE = 20
    const val AUTO_REST_TIMEOUT_MS = 600_000L // Continuous 10-minute loop while popup is open
    const val WATCHDOG_FRAME_LIMIT_MS = 180L // Only trips on genuine UI freeze, never on 30fps untouched idle
    const val WATCHDOG_STRIKE_LIMIT = 8

    enum class BotanicalTier(
        val tierLevel: Int,
        val roleKey: String,
        val displayRoleName: String,
        val symbol: String,
        val botanicalTitle: String,
        val shortTag: String,
        val primaryColorHex: Int,
        val summary: String,
        val canExplore: Boolean,
        val canEditMembers: Boolean,
        val canManagePrivacy: Boolean
    ) {
        SPROUT_VIEWER(
            tierLevel = 1,
            roleKey = "Viewer",
            displayRoleName = "Viewer",
            symbol = "•",
            botanicalTitle = "Viewer (Read-Only)",
            shortTag = "VIEWER • READ-ONLY",
            primaryColorHex = 0xFF4ADE80.toInt(),
            summary = "As a Viewer in this family tree, you can browse the interactive tree, trace bloodlines, and read family stories.",
            canExplore = true,
            canEditMembers = false,
            canManagePrivacy = false
        ),
        BRANCH_EDITOR(
            tierLevel = 2,
            roleKey = "Editor",
            displayRoleName = "Editor",
            symbol = "•",
            botanicalTitle = "Editor (Contributor)",
            shortTag = "EDITOR • CONTRIBUTOR",
            primaryColorHex = 0xFF34D399.toInt(),
            summary = "As an Editor, you can add, edit, and connect relatives, upload documents, and merge approved family branches.",
            canExplore = true,
            canEditMembers = true,
            canManagePrivacy = false
        ),
        CANOPY_OWNER(
            tierLevel = 3,
            roleKey = "Owner",
            displayRoleName = "Owner",
            symbol = "•",
            botanicalTitle = "Tree Owner (Administrator)",
            shortTag = "OWNER • ADMIN",
            primaryColorHex = 0xFFD4AF37.toInt(),
            summary = "As the Tree Owner, you manage privacy controls, Vault PIN protection, invite codes, member roles, and 30-day tree recovery.",
            canExplore = true,
            canEditMembers = true,
            canManagePrivacy = true
        );
    }

    data class CapabilityItem(
        val icon: String,
        val label: String,
        val isUnlocked: Boolean,
        val statusText: String
    )

    /**
     * Maps any raw role string ("Owner", "Admin", "Editor", "Contributor", "Viewer", etc.)
     * to its official [BotanicalTier].
     */
    fun resolveTier(rawRole: String?, isTreeOwner: Boolean = false): BotanicalTier {
        if (isTreeOwner) return BotanicalTier.CANOPY_OWNER
        val normalized = rawRole?.trim()?.lowercase().orEmpty()
        return when {
            normalized.contains("owner") || normalized.contains("admin") || normalized.contains("creator") ->
                BotanicalTier.CANOPY_OWNER
            normalized.contains("editor") || normalized.contains("collaborator") || normalized.contains("contributor") ->
                BotanicalTier.BRANCH_EDITOR
            else ->
                BotanicalTier.SPROUT_VIEWER
        }
    }

    /**
     * Checks whether [userTier] has clearance for an action requiring [requiredTier].
     */
    fun hasClearance(userTier: BotanicalTier, requiredTier: BotanicalTier): Boolean {
        return userTier.tierLevel >= requiredTier.tierLevel
    }

    /**
     * Builds the 4-row Botanical Capabilities Checklist for the given [tier].
     */
    fun buildCapabilitiesChecklist(tier: BotanicalTier): List<CapabilityItem> {
        return listOf(
            CapabilityItem(
                icon = "•",
                label = "Explore Tree Canvas, Pedigree & Fan Chart",
                isUnlocked = tier.canExplore,
                statusText = "Allowed"
            ),
            CapabilityItem(
                icon = "•",
                label = "Browse 5-Tab Records, Trace & View-Only Pages",
                isUnlocked = tier.canExplore,
                statusText = "Allowed"
            ),
            CapabilityItem(
                icon = "•",
                label = "Add & Edit Family Members (Viewers Locked Out)",
                isUnlocked = tier.canEditMembers,
                statusText = if (tier.canEditMembers) "Allowed" else "Editor Role"
            ),
            CapabilityItem(
                icon = "•",
                label = "Privacy Rules, Merge Clans, Raw Backups & Backup Steward",
                isUnlocked = tier.canManagePrivacy,
                statusText = if (tier.canManagePrivacy) "Allowed" else "Owner Role"
            )
        )
    }

    /**
     * Returns the exact number of branch segments drawn for a given recursion depth,
     * clamped strictly to [MAX_TREE_RECURSION_DEPTH].
     */
    fun computeSafeBranchSegmentCount(requestedDepth: Int): Int {
        val safeDepth = requestedDepth.coerceIn(1, MAX_TREE_RECURSION_DEPTH)
        return (1 shl safeDepth) - 1
    }
}
