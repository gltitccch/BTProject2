package com.example.btproject2.utils

import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.models.TreeMember
import java.util.concurrent.TimeUnit

/**
 * Single Source of Truth for fail-closed role resolution, Owner vs. Editor vs. Viewer
 * permission boundaries, RA 10173 living-relative data redaction, 7-day stewardship recovery
 * calculations, and live Manage/Privacy badge state.
 */
object TreePrivacyPolicyEngine {

    const val STEWARDSHIP_COOLDOWN_MS: Long = 7L * 24L * 60L * 60L * 1000L

    enum class EffectiveTreeRole {
        OWNER,
        CO_OWNER,
        BACKUP_STEWARD,
        EDITOR,
        VIEWER,
        PENDING_JOIN,
        REVOKED;

        val isOwnerOrCoOwner: Boolean
            get() = this == OWNER || this == CO_OWNER

        val hasEditRights: Boolean
            get() = this == OWNER || this == CO_OWNER || this == BACKUP_STEWARD || this == EDITOR

        val isReadOnlyViewer: Boolean
            get() = this == VIEWER

        val hasActiveAccess: Boolean
            get() = this != PENDING_JOIN && this != REVOKED
    }

    enum class ManageIndicatorState {
        NONE,
        GREEN_PENDING_REQUESTS,
        URGENT_RED_RECOVERY
    }

    data class ManageBadgeSummary(
        val indicatorState: ManageIndicatorState,
        val pendingJoinCount: Int,
        val pendingRoleUpgradeCount: Int,
        val isRecoveryActive: Boolean,
        val recoveryRemainingDays: Int
    ) {
        val totalPendingCount: Int get() = pendingJoinCount + pendingRoleUpgradeCount
    }

    data class RoleCapabilities(
        val role: EffectiveTreeRole,
        val isTreeLocked: Boolean,
        val canViewTree: Boolean,
        val canAddRelative: Boolean,
        val canEditProfile: Boolean,
        val canDeleteRelative: Boolean,
        val canMergeBranches: Boolean,
        val canManageInviteKeys: Boolean,
        val canApproveRequests: Boolean,
        val canChangePrivacyRules: Boolean,
        val canExportRawBackup: Boolean,
        val canExportKeepsake: Boolean,
        val canTransferOwnership: Boolean,
        val canAppointBackupSteward: Boolean,
        val canToggleTreeLock: Boolean,
        val canRequestStewardshipRecovery: Boolean,
        val canCancelStewardshipRecovery: Boolean
    )

    /**
     * Resolves a signed-in user's exact role cleanly and fails closed on missing data or errors.
     * Never defaults to Owner or Editor when the network fails or membership is absent.
     */
    fun resolveEffectiveRole(
        currentUserId: String,
        tree: FamilyTree?,
        member: TreeMember?,
        privacy: PrivacySettings?,
        networkFailed: Boolean = false
    ): EffectiveTreeRole {
        if (networkFailed || currentUserId.isBlank() || tree == null) {
            return EffectiveTreeRole.REVOKED
        }

        if (tree.ownerId == currentUserId) {
            return EffectiveTreeRole.OWNER
        }

        if (tree.coOwnerIds.contains(currentUserId)) {
            return EffectiveTreeRole.CO_OWNER
        }

        // Legacy single-owner trees with blank ownerId remain accessible only if explicitly unowned locally
        if (tree.ownerId.isBlank() && member == null) {
            return EffectiveTreeRole.OWNER
        }

        val memberStatus = member?.status?.trim().orEmpty()
        if (memberStatus.equals("Pending_Join", ignoreCase = true) ||
            memberStatus.equals("Pending", ignoreCase = true)
        ) {
            return EffectiveTreeRole.PENDING_JOIN
        }

        if (member == null) {
            val isPrivate = privacy?.isPrivateTree ?: true
            return if (!isPrivate && privacy?.publicTree == true) {
                EffectiveTreeRole.VIEWER
            } else {
                EffectiveTreeRole.REVOKED
            }
        }

        val normalizedRole = member.role.trim()
        if (normalizedRole.equals("Owner", ignoreCase = true)) {
            return EffectiveTreeRole.CO_OWNER
        }

        val isSteward = privacy != null &&
            privacy.backupStewardUserId.isNotBlank() &&
            privacy.backupStewardUserId == currentUserId
        if (isSteward) {
            return EffectiveTreeRole.BACKUP_STEWARD
        }

        return if (normalizedRole.equals("Editor", ignoreCase = true) ||
            normalizedRole.equals("Collaborator", ignoreCase = true)
        ) {
            EffectiveTreeRole.EDITOR
        } else {
            EffectiveTreeRole.VIEWER
        }
    }

    /**
     * Computes every capability allowed for [role] under [privacy].
     * While [PrivacySettings.isTreeLocked] is true, all structural mutations, invites,
     * deletes, and merges are frozen until an Owner unlocks the tree.
     */
    fun capabilitiesFor(
        role: EffectiveTreeRole,
        privacy: PrivacySettings = PrivacySettings()
    ): RoleCapabilities {
        val locked = privacy.isTreeLocked
        val canView = role.hasActiveAccess
        val canMutateProfiles = canView && !locked && role.hasEditRights
        val canDelete = when {
            !canView || locked -> false
            role.isOwnerOrCoOwner -> true
            role == EffectiveTreeRole.EDITOR || role == EffectiveTreeRole.BACKUP_STEWARD -> privacy.allowEditorDelete
            else -> false
        }
        val canExportKeepsake = when {
            !canView -> false
            role.isOwnerOrCoOwner || role == EffectiveTreeRole.EDITOR || role == EffectiveTreeRole.BACKUP_STEWARD -> true
            role == EffectiveTreeRole.VIEWER -> privacy.allowViewerExport
            else -> false
        }
        val recoveryRequested = privacy.recoveryRequestedAt > 0L && privacy.recoveryExpiresAt > 0L
        return RoleCapabilities(
            role = role,
            isTreeLocked = locked,
            canViewTree = canView,
            canAddRelative = canMutateProfiles,
            canEditProfile = canMutateProfiles,
            canDeleteRelative = canDelete,
            canMergeBranches = canView && !locked && role.isOwnerOrCoOwner,
            canManageInviteKeys = canView && role.isOwnerOrCoOwner,
            canApproveRequests = canView && role.isOwnerOrCoOwner,
            canChangePrivacyRules = canView && role.isOwnerOrCoOwner,
            canExportRawBackup = canView && role.isOwnerOrCoOwner,
            canExportKeepsake = canExportKeepsake,
            canTransferOwnership = canView && role == EffectiveTreeRole.OWNER,
            canAppointBackupSteward = canView && role.isOwnerOrCoOwner,
            canToggleTreeLock = canView && role.isOwnerOrCoOwner,
            canRequestStewardshipRecovery = canView && role == EffectiveTreeRole.BACKUP_STEWARD && !recoveryRequested,
            canCancelStewardshipRecovery = canView && role.isOwnerOrCoOwner && recoveryRequested
        )
    }

    /**
     * Prevents Primary Owner / Co-Owner records from being modified or removed by non-owners
     * or by each other outside primary ownership transfer.
     */
    fun canManageTargetMember(
        actorRole: EffectiveTreeRole,
        targetMember: TreeMember,
        tree: FamilyTree?
    ): Boolean {
        if (!actorRole.isOwnerOrCoOwner) return false
        if (tree != null && (targetMember.userId == tree.ownerId || tree.coOwnerIds.contains(targetMember.userId))) {
            return false
        }
        if (targetMember.role.equals("Owner", ignoreCase = true)) return false
        return true
    }

    // ════════════════════════════════════════════════════════════════════════
    // RA 10173 CROSS-SCREEN VIEWER PRIVACY MASKING
    // ════════════════════════════════════════════════════════════════════════

    fun isPrivacyRedactedForRole(role: EffectiveTreeRole): Boolean {
        return role == EffectiveTreeRole.VIEWER ||
            role == EffectiveTreeRole.PENDING_JOIN ||
            role == EffectiveTreeRole.REVOKED
    }

    /**
     * Hides a relative's name/identity ONLY when flagged individually private or when legacy
     * full-profile hiding (`hideLivingMembers`) is enabled — never hides living names merely
     * because RA 10173 detail shielding (`protectLivingRelatives`) is active.
     */
    fun shouldHideIdentity(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): Boolean {
        if (!isPrivacyRedactedForRole(role)) return false
        return person.isPrivate || (person.isLiving && (privacy?.hideLivingMembers == true))
    }

    /**
     * RA 10173 Living Relatives Protection: keeps relative's name recognizable while shielding
     * sensitive living fields (exact birth date, place, personal notes, and attached proof documents).
     */
    fun shouldShieldLivingDetails(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): Boolean {
        if (!isPrivacyRedactedForRole(role)) return false
        return person.isLiving && (privacy?.protectLivingRelatives ?: true)
    }

    fun shouldProtectPersonProfile(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): Boolean = shouldHideIdentity(person, privacy, role)

    fun shouldHideBirthDate(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): Boolean {
        if (!isPrivacyRedactedForRole(role)) return false
        return (privacy?.hideBirthDates == true) ||
            shouldShieldLivingDetails(person, privacy, role) ||
            shouldHideIdentity(person, privacy, role)
    }

    fun shouldHideNotes(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): Boolean {
        if (!isPrivacyRedactedForRole(role)) return false
        return (privacy?.hideNotes == true) ||
            shouldShieldLivingDetails(person, privacy, role) ||
            shouldHideIdentity(person, privacy, role)
    }

    fun shouldHideDocuments(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): Boolean {
        if (!isPrivacyRedactedForRole(role)) return false
        return shouldShieldLivingDetails(person, privacy, role) ||
            shouldHideIdentity(person, privacy, role) ||
            (privacy?.hideBirthDates == true) ||
            (privacy?.hideDeceasedStatus == true)
    }

    fun shouldHideVitalStatus(
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): Boolean {
        if (!isPrivacyRedactedForRole(role)) return false
        return privacy?.hideDeceasedStatus == true
    }

    fun displayNameFor(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): String {
        if (shouldHideIdentity(person, privacy, role)) {
            return "Protected Relative"
        }
        return person.standardDisplayName.ifBlank { person.formalFullName }.ifBlank { "Unknown Relative" }
    }

    fun displayShortNameFor(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): String {
        if (shouldHideIdentity(person, privacy, role)) {
            return "Protected"
        }
        return listOf(person.firstName, person.lastName)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifBlank { "Relative" }
    }

    fun displayBirthDateFor(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): String {
        if (shouldHideBirthDate(person, privacy, role)) return "Protected"
        return person.birthDate?.takeIf { it.isNotBlank() } ?: "Unknown"
    }

    fun displayDeathDateFor(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): String {
        if (shouldHideVitalStatus(privacy, role) || shouldHideBirthDate(person, privacy, role)) {
            return "Protected"
        }
        return person.deathDate?.takeIf { it.isNotBlank() } ?: "Not recorded"
    }

    fun displayPlaceFor(
        place: String?,
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): String {
        if (shouldHideIdentity(person, privacy, role) ||
            shouldHideBirthDate(person, privacy, role)
        ) {
            return "Protected"
        }
        return place?.takeIf { it.isNotBlank() } ?: "Not specified"
    }

    fun displayNotesFor(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): String {
        if (shouldHideNotes(person, privacy, role)) {
            return "Hidden by tree privacy rules"
        }
        return person.biography?.takeIf { it.isNotBlank() } ?: ""
    }

    /**
     * Uniform status string so Viewers cannot tell whether any relative is living or deceased
     * when `hideDeceasedStatus` is enabled (both living and deceased return `"Protected"`).
     */
    fun displayVitalStatusLabel(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): String {
        if (shouldHideVitalStatus(privacy, role) || shouldHideIdentity(person, privacy, role)) {
            return "Protected"
        }
        return if (person.isLiving) "Living" else "Deceased"
    }

    /**
     * Produces a safe non-mutating copy of [person] with sensitive fields masked according to [role] and [privacy].
     */
    fun redactPersonForRole(
        person: Person,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): Person {
        if (!isPrivacyRedactedForRole(role)) return person
        val hideIdentity = shouldHideIdentity(person, privacy, role)
        val hideBirth = shouldHideBirthDate(person, privacy, role)
        val hideNotes = shouldHideNotes(person, privacy, role)
        val hideVital = shouldHideVitalStatus(privacy, role)
        val hideDocs = shouldHideDocuments(person, privacy, role)
        return person.copy(
            firstName = if (hideIdentity) "Protected" else person.firstName,
            middleName = if (hideIdentity) "" else person.middleName,
            lastName = if (hideIdentity) "Relative" else person.lastName,
            maidenName = if (hideIdentity) "" else person.maidenName,
            suffix = if (hideIdentity) "" else person.suffix,
            birthDate = if (hideBirth) "" else person.birthDate,
            birthPlace = if (hideBirth) "" else person.birthPlace,
            deathDate = if (hideVital || hideBirth) "" else person.deathDate,
            deathPlace = if (hideVital || hideBirth) "" else person.deathPlace,
            biography = if (hideNotes) "" else person.biography,
            documents = if (hideDocs) emptyList() else person.documents,
            photoUri = if (hideIdentity) "" else person.photoUri,
            photoBase64 = if (hideIdentity) "" else person.photoBase64
        )
    }

    /**
     * Safe search matcher ensuring Viewers cannot probe hidden dates, places, notes, or private names.
     */
    fun matchesSafeSearchQuery(
        person: Person,
        query: String,
        privacy: PrivacySettings?,
        role: EffectiveTreeRole
    ): Boolean {
        val needle = query.trim().lowercase()
        if (needle.isBlank()) return true

        val visibleName = displayNameFor(person, privacy, role).lowercase()
        if (visibleName.contains(needle)) return true

        if (!shouldHideIdentity(person, privacy, role) && !shouldHideBirthDate(person, privacy, role)) {
            if (person.birthDate?.lowercase()?.contains(needle) == true) return true
            if (person.birthPlace?.lowercase()?.contains(needle) == true) return true
            if (!shouldHideVitalStatus(privacy, role)) {
                if (person.deathDate?.lowercase()?.contains(needle) == true) return true
                if (person.deathPlace?.lowercase()?.contains(needle) == true) return true
            }
        }

        if (!shouldHideNotes(person, privacy, role)) {
            if (person.biography?.lowercase()?.contains(needle) == true) return true
        }

        return false
    }

    // ════════════════════════════════════════════════════════════════════════
    // 7-DAY STEWARDSHIP RECOVERY & LIVE DOT INDICATOR MATH
    // ════════════════════════════════════════════════════════════════════════

    fun isRecoveryActive(privacy: PrivacySettings?, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (privacy == null) return false
        return privacy.recoveryRequestedAt > 0L && privacy.recoveryExpiresAt > 0L && privacy.backupStewardUserId.isNotBlank()
    }

    fun isRecoveryReadyToComplete(privacy: PrivacySettings?, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isRecoveryActive(privacy, nowMs)) return false
        return nowMs >= (privacy?.recoveryExpiresAt ?: Long.MAX_VALUE)
    }

    fun calculateRemainingRecoveryDays(
        privacy: PrivacySettings?,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (privacy == null || privacy.recoveryExpiresAt <= 0L) return 0
        val diff = (privacy.recoveryExpiresAt - nowMs).coerceAtLeast(0L)
        if (diff == 0L) return 0
        val days = TimeUnit.MILLISECONDS.toDays(diff).toInt()
        return if (days == 0 && diff > 0L) 1 else days
    }

    fun computeBadgeState(
        pendingJoinCount: Int,
        pendingRoleUpgradeCount: Int,
        privacy: PrivacySettings?,
        nowMs: Long = System.currentTimeMillis()
    ): ManageBadgeSummary {
        val recoveryActive = isRecoveryActive(privacy, nowMs)
        val total = pendingJoinCount.coerceAtLeast(0) + pendingRoleUpgradeCount.coerceAtLeast(0)
        val state = when {
            recoveryActive -> ManageIndicatorState.URGENT_RED_RECOVERY
            total > 0 -> ManageIndicatorState.GREEN_PENDING_REQUESTS
            else -> ManageIndicatorState.NONE
        }
        return ManageBadgeSummary(
            indicatorState = state,
            pendingJoinCount = pendingJoinCount.coerceAtLeast(0),
            pendingRoleUpgradeCount = pendingRoleUpgradeCount.coerceAtLeast(0),
            isRecoveryActive = recoveryActive,
            recoveryRemainingDays = calculateRemainingRecoveryDays(privacy, nowMs)
        )
    }
}
