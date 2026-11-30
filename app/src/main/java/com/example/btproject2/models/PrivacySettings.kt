package com.example.btproject2.models

import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName

@IgnoreExtraProperties
data class PrivacySettings(
    val treeId: String = "",
    @get:PropertyName("isPrivateTree") @set:PropertyName("isPrivateTree") var isPrivateTree: Boolean = true,
    val hideBirthDates: Boolean = false,
    val hideNotes: Boolean = false,
    val hideDeceasedStatus: Boolean = false,
    // RA 10173 Living Relative Privacy Shield (ON by default for Viewers)
    val protectLivingRelatives: Boolean = true,
    // Emergency Tree Lock (temporarily freezes edits, joins & merges)
    @get:PropertyName("isTreeLocked") @set:PropertyName("isTreeLocked") var isTreeLocked: Boolean = false,
    // Owner-delegated Editor & Viewer safety controls
    val allowEditorDelete: Boolean = false,
    val allowViewerExport: Boolean = false,
    // Trusted Backup Steward & 7-Day Safety Countdown Recovery
    val backupStewardUserId: String = "",
    val backupStewardName: String = "",
    val backupStewardEmail: String = "",
    val recoveryRequestedByUid: String = "",
    val recoveryRequestedByName: String = "",
    val recoveryRequestedAt: Long = 0L,
    val recoveryExpiresAt: Long = 0L,
    // Backward compatibility fields
    val publicTree: Boolean = false,
    val hideLivingMembers: Boolean = false,
    val requireLogin: Boolean = true,
    val viewerApproval: Boolean = false
)

/**
 * Plain-English activity entry recorded in the tree's Security & Access Log.
 */
@IgnoreExtraProperties
data class TreeSecurityLogEntry(
    val id: String = "",
    val treeId: String = "",
    val actorUid: String = "",
    val actorName: String = "",
    val action: String = "",
    val detail: String = "",
    val severity: String = "info", // "info", "warn", "urgent"
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Fallback account-recovery ticket submitted when both the Owner and Backup Steward
 * are unreachable or compromised and require verification in the System Admin Portal.
 */
@IgnoreExtraProperties
data class OwnershipRecoveryTicket(
    val id: String = "",
    val treeId: String = "",
    val treeName: String = "",
    val requesterUid: String = "",
    val requesterName: String = "",
    val requesterEmail: String = "",
    val reason: String = "",
    val relationshipProof: String = "",
    val status: String = "Pending", // "Pending", "Approved", "Rejected"
    val createdAt: Long = System.currentTimeMillis(),
    val reviewedAt: Long = 0L,
    val reviewedBy: String = ""
)