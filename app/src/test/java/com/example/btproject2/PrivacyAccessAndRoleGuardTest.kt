package com.example.btproject2

import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.InviteCodeRecord
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.models.TreeMember
import com.example.btproject2.utils.ExportPrivacySanitizer
import com.example.btproject2.utils.TreePrivacyPolicyEngine
import com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole
import com.example.btproject2.utils.TreePrivacyPolicyEngine.ManageIndicatorState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class PrivacyAccessAndRoleGuardTest {

    private fun sampleTree(ownerId: String = "owner_1", coOwners: List<String> = emptyList()) = FamilyTree(
        id = "tree_1",
        name = "Santos Heritage Tree",
        ownerId = ownerId,
        coOwnerIds = coOwners,
        isPrivate = true
    )

    @Test
    fun resolveEffectiveRole_failsClosedOnErrorsOrMissingMembership() {
        val tree = sampleTree()
        val privacy = PrivacySettings(treeId = "tree_1", isPrivateTree = true)

        assertEquals(
            EffectiveTreeRole.REVOKED,
            TreePrivacyPolicyEngine.resolveEffectiveRole("editor_1", tree, null, privacy, networkFailed = true)
        )
        assertEquals(
            EffectiveTreeRole.REVOKED,
            TreePrivacyPolicyEngine.resolveEffectiveRole("", tree, null, privacy)
        )
        assertEquals(
            EffectiveTreeRole.REVOKED,
            TreePrivacyPolicyEngine.resolveEffectiveRole("editor_1", null, null, privacy)
        )
        assertEquals(
            EffectiveTreeRole.REVOKED,
            TreePrivacyPolicyEngine.resolveEffectiveRole("stranger", tree, null, privacy)
        )
    }

    @Test
    fun resolveEffectiveRole_distinguishesOwnerCoOwnerStewardEditorViewerAndPending() {
        val tree = sampleTree(ownerId = "owner_1", coOwners = listOf("co_1"))
        val privacy = PrivacySettings(treeId = "tree_1", backupStewardUserId = "steward_1")

        assertEquals(
            EffectiveTreeRole.OWNER,
            TreePrivacyPolicyEngine.resolveEffectiveRole("owner_1", tree, null, privacy)
        )
        assertEquals(
            EffectiveTreeRole.CO_OWNER,
            TreePrivacyPolicyEngine.resolveEffectiveRole("co_1", tree, null, privacy)
        )
        assertEquals(
            EffectiveTreeRole.BACKUP_STEWARD,
            TreePrivacyPolicyEngine.resolveEffectiveRole(
                "steward_1",
                tree,
                TreeMember(userId = "steward_1", treeId = "tree_1", role = "Editor", status = "Approved"),
                privacy
            )
        )
        assertEquals(
            EffectiveTreeRole.EDITOR,
            TreePrivacyPolicyEngine.resolveEffectiveRole(
                "ed_1",
                tree,
                TreeMember(userId = "ed_1", treeId = "tree_1", role = "Editor", status = "Approved"),
                privacy
            )
        )
        assertEquals(
            EffectiveTreeRole.VIEWER,
            TreePrivacyPolicyEngine.resolveEffectiveRole(
                "v_1",
                tree,
                TreeMember(userId = "v_1", treeId = "tree_1", role = "Viewer", status = "Role_Upgrade_Pending"),
                privacy
            )
        )
        assertEquals(
            EffectiveTreeRole.EDITOR,
            TreePrivacyPolicyEngine.resolveEffectiveRole(
                "ed_up",
                tree,
                TreeMember(userId = "ed_up", treeId = "tree_1", role = "Editor", status = "Role_Upgrade_Pending"),
                privacy
            )
        )
        assertEquals(
            EffectiveTreeRole.PENDING_JOIN,
            TreePrivacyPolicyEngine.resolveEffectiveRole(
                "p_1",
                tree,
                TreeMember(userId = "p_1", treeId = "tree_1", role = "Pending_Join", status = "Pending"),
                privacy
            )
        )
    }

    @Test
    fun capabilities_enforceClearOwnerVsEditorVsViewerBoundariesAndTreeLock() {
        val defaults = PrivacySettings(treeId = "tree_1")

        val ownerCaps = TreePrivacyPolicyEngine.capabilitiesFor(EffectiveTreeRole.OWNER, defaults)
        assertTrue(ownerCaps.canMergeBranches)
        assertTrue(ownerCaps.canExportRawBackup)
        assertTrue(ownerCaps.canDeleteRelative)
        assertTrue(ownerCaps.canTransferOwnership)

        val editorCaps = TreePrivacyPolicyEngine.capabilitiesFor(EffectiveTreeRole.EDITOR, defaults)
        assertTrue(editorCaps.canAddRelative)
        assertTrue(editorCaps.canEditProfile)
        assertFalse(editorCaps.canDeleteRelative) // Default OFF
        assertFalse(editorCaps.canMergeBranches) // Owner/Co-Owner ONLY
        assertFalse(editorCaps.canExportRawBackup) // Owner/Co-Owner ONLY
        assertTrue(editorCaps.canExportKeepsake)

        val viewerCaps = TreePrivacyPolicyEngine.capabilitiesFor(EffectiveTreeRole.VIEWER, defaults)
        assertTrue(viewerCaps.canViewTree)
        assertFalse(viewerCaps.canAddRelative)
        assertFalse(viewerCaps.canExportKeepsake) // Default OFF

        val lockedWithAllowDelete = defaults.copy(
            isTreeLocked = true,
            allowEditorDelete = true,
            allowViewerExport = true
        )
        val lockedEditorCaps = TreePrivacyPolicyEngine.capabilitiesFor(EffectiveTreeRole.EDITOR, lockedWithAllowDelete)
        assertFalse(lockedEditorCaps.canAddRelative)
        assertFalse(lockedEditorCaps.canEditProfile)
        assertFalse(lockedEditorCaps.canDeleteRelative)

        val lockedOwnerCaps = TreePrivacyPolicyEngine.capabilitiesFor(EffectiveTreeRole.OWNER, lockedWithAllowDelete)
        assertFalse(lockedOwnerCaps.canMergeBranches)
        assertTrue(lockedOwnerCaps.canToggleTreeLock)
    }

    @Test
    fun canManageTargetMember_protectsPrimaryOwnerAndCoOwners() {
        val tree = sampleTree(ownerId = "owner_1", coOwners = listOf("co_1"))
        val primaryOwnerRow = TreeMember(userId = "owner_1", treeId = "tree_1", role = "Owner", status = "Approved")
        val coOwnerRow = TreeMember(userId = "co_1", treeId = "tree_1", role = "Editor", status = "Approved")
        val editorRow = TreeMember(userId = "ed_1", treeId = "tree_1", role = "Editor", status = "Approved")

        assertFalse(TreePrivacyPolicyEngine.canManageTargetMember(EffectiveTreeRole.CO_OWNER, primaryOwnerRow, tree))
        assertFalse(TreePrivacyPolicyEngine.canManageTargetMember(EffectiveTreeRole.CO_OWNER, coOwnerRow, tree))
        assertFalse(TreePrivacyPolicyEngine.canManageTargetMember(EffectiveTreeRole.EDITOR, editorRow, tree))
        assertTrue(TreePrivacyPolicyEngine.canManageTargetMember(EffectiveTreeRole.OWNER, editorRow, tree))
    }

    @Test
    fun ra10173LivingShielding_masksLivingSensitiveFieldsButKeepsRecognizableName() {
        val livingRelative = Person(
            id = "p_living",
            firstName = "Maria",
            lastName = "Santos",
            birthDate = "14 May 1995",
            birthPlace = "Cebu City",
            biography = "Medical volunteer in Visayas",
            isLiving = true,
            isPrivate = false
        )
        val privateRelative = Person(
            id = "p_priv",
            firstName = "Hidden",
            lastName = "Cousin",
            birthDate = "01 Jan 2001",
            isLiving = true,
            isPrivate = true
        )
        val privacy = PrivacySettings(
            treeId = "tree_1",
            protectLivingRelatives = true,
            hideBirthDates = false,
            hideDeceasedStatus = true
        )

        // Viewer keeps name for living non-private relative, shields birthDate/notes/vital
        assertEquals("Maria Santos", TreePrivacyPolicyEngine.displayNameFor(livingRelative, privacy, EffectiveTreeRole.VIEWER))
        assertEquals("Protected", TreePrivacyPolicyEngine.displayBirthDateFor(livingRelative, privacy, EffectiveTreeRole.VIEWER))
        assertEquals("Protected", TreePrivacyPolicyEngine.displayVitalStatusLabel(livingRelative, privacy, EffectiveTreeRole.VIEWER))
        assertTrue(TreePrivacyPolicyEngine.shouldHideNotes(livingRelative, privacy, EffectiveTreeRole.VIEWER))
        assertTrue(TreePrivacyPolicyEngine.shouldHideDocuments(livingRelative, privacy, EffectiveTreeRole.VIEWER))

        // Private person hides identity from Viewers
        assertEquals("Protected Relative", TreePrivacyPolicyEngine.displayNameFor(privateRelative, privacy, EffectiveTreeRole.VIEWER))

        // Editors and Owners see full unredacted info
        assertEquals("14 May 1995", TreePrivacyPolicyEngine.displayBirthDateFor(livingRelative, privacy, EffectiveTreeRole.EDITOR))
        assertEquals("Living", TreePrivacyPolicyEngine.displayVitalStatusLabel(livingRelative, privacy, EffectiveTreeRole.OWNER))
    }

    @Test
    fun hideDeceasedStatus_returnsUniformProtectedForLivingAndDeceased() {
        val living = Person(id = "p1", firstName = "Ana", isLiving = true)
        val deceased = Person(id = "p2", firstName = "Lolo", isLiving = false, deathDate = "10 Nov 1999")
        val privacy = PrivacySettings(treeId = "tree_1", hideDeceasedStatus = true)

        assertEquals("Protected", TreePrivacyPolicyEngine.displayVitalStatusLabel(living, privacy, EffectiveTreeRole.VIEWER))
        assertEquals("Protected", TreePrivacyPolicyEngine.displayVitalStatusLabel(deceased, privacy, EffectiveTreeRole.VIEWER))
        assertEquals("Protected", TreePrivacyPolicyEngine.displayDeathDateFor(deceased, privacy, EffectiveTreeRole.VIEWER))

        val policy = ExportPrivacySanitizer.resolvePolicy(privacy, isOwner = false, userProtectToggle = false)
        assertTrue(policy.hideDeceasedStatus)
        assertEquals("Protected", ExportPrivacySanitizer.formatLifespan(deceased, policy))
    }

    @Test
    fun safeSearch_blocksViewerOracleQueriesOnHiddenDatesNotesAndPrivateNames() {
        val person = Person(
            id = "p1",
            firstName = "Carlos",
            lastName = "Reyes",
            birthDate = "22 Aug 1988",
            birthPlace = "Davao",
            biography = "Confidential medical archive",
            isLiving = true
        )
        val hiddenPerson = person.copy(id = "p2", firstName = "Secret", isPrivate = true)
        val privacy = PrivacySettings(treeId = "tree_1", protectLivingRelatives = true, hideBirthDates = true, hideNotes = true)

        assertTrue(TreePrivacyPolicyEngine.matchesSafeSearchQuery(person, "Carlos", privacy, EffectiveTreeRole.VIEWER))
        assertFalse(TreePrivacyPolicyEngine.matchesSafeSearchQuery(person, "1988", privacy, EffectiveTreeRole.VIEWER))
        assertFalse(TreePrivacyPolicyEngine.matchesSafeSearchQuery(person, "Confidential", privacy, EffectiveTreeRole.VIEWER))
        assertFalse(TreePrivacyPolicyEngine.matchesSafeSearchQuery(hiddenPerson, "Secret", privacy, EffectiveTreeRole.VIEWER))
        assertTrue(TreePrivacyPolicyEngine.matchesSafeSearchQuery(hiddenPerson, "Secret", privacy, EffectiveTreeRole.OWNER))
    }

    @Test
    fun recoveryCountdownAndLiveBadgePriority_workCorrectly() {
        val now = 1_700_000_000_000L
        val sevenDaysLater = now + TimeUnit.DAYS.toMillis(7)
        val activeRecovery = PrivacySettings(
            treeId = "tree_1",
            backupStewardUserId = "steward_1",
            recoveryRequestedAt = now,
            recoveryExpiresAt = sevenDaysLater
        )

        assertTrue(TreePrivacyPolicyEngine.isRecoveryActive(activeRecovery, now))
        assertEquals(7, TreePrivacyPolicyEngine.calculateRemainingRecoveryDays(activeRecovery, now))
        assertFalse(TreePrivacyPolicyEngine.isRecoveryReadyToComplete(activeRecovery, now + TimeUnit.DAYS.toMillis(6)))
        assertTrue(TreePrivacyPolicyEngine.isRecoveryReadyToComplete(activeRecovery, sevenDaysLater))

        val urgentBadge = TreePrivacyPolicyEngine.computeBadgeState(2, 1, activeRecovery, now)
        assertEquals(ManageIndicatorState.URGENT_RED_RECOVERY, urgentBadge.indicatorState)

        val greenBadge = TreePrivacyPolicyEngine.computeBadgeState(1, 0, PrivacySettings(treeId = "tree_1"), now)
        assertEquals(ManageIndicatorState.GREEN_PENDING_REQUESTS, greenBadge.indicatorState)

        val clearBadge = TreePrivacyPolicyEngine.computeBadgeState(0, 0, PrivacySettings(treeId = "tree_1"), now)
        assertEquals(ManageIndicatorState.NONE, clearBadge.indicatorState)

        val futureTs = System.currentTimeMillis() + 60_000L
        val activeKey = InviteCodeRecord(
            code = "ABC123",
            status = InviteCodeRecord.STATUS_ACTIVE,
            expiresAt = futureTs,
            usageLimit = 5,
            usageCount = 2
        )
        assertTrue(activeKey.isValid())
        assertFalse(activeKey.copy(status = InviteCodeRecord.STATUS_REVOKED).isValid())
    }
}
