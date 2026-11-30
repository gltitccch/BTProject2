package com.example.btproject2.ui.activities

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import android.widget.Switch
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.example.btproject2.education.EducationalContentRepository
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.InviteCodeRecord
import com.example.btproject2.models.OwnershipRecoveryTicket
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.models.TreeMember
import com.example.btproject2.models.TreeSecurityLogEntry
import com.example.btproject2.models.UserProfile
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.ui.adapters.AuthorizedMemberAdapter
import com.example.btproject2.ui.adapters.PendingRequestAdapter
import com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.ClanVaultPinManager
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.KinTraceSpotlightManager
import com.example.btproject2.utils.ManagePrivacyBadgeCoordinator
import com.example.btproject2.utils.TreePreferences
import com.example.btproject2.utils.TreePrivacyPolicyEngine
import com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PrivacyControlsActivity : AppCompatActivity() {

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()

    private var treeId: String = ""
    private var currentTree: FamilyTree? = null
    private var currentMembership: TreeMember? = null
    private var currentPrivacy: PrivacySettings = PrivacySettings()
    private var currentInviteRecord: InviteCodeRecord? = null
    private var currentUserProfile: UserProfile? = null
    private var effectiveRole: EffectiveTreeRole = EffectiveTreeRole.REVOKED

    private var approvedMembersList: List<TreeMember> = emptyList()
    private var pendingJoinRequestsList: List<TreeMember> = emptyList()
    private var pendingUpgradeRequestsList: List<TreeMember> = emptyList()
    private var pendingOutgoingTreeName: String = ""
    private var outgoingApplicantTreeId: String = ""

    private var membersListenerReg: ListenerRegistration? = null
    private var privacyListenerReg: ListenerRegistration? = null
    private var activePendingSheetRefresh: (() -> Unit)? = null
    private var suppressSwitchCallbacks = false
    private var privacySpotlightQueued = false

    // Root views
    private lateinit var rootPrivacyControls: View
    private lateinit var tvPrivacyHeaderSubtitle: TextView
    private lateinit var layoutPrivacyLoading: View
    private lateinit var layoutOwnerView: ScrollView
    private lateinit var layoutNonOwnerView: ScrollView
    private lateinit var layoutApplicantPendingJoin: ScrollView

    // Owner view widgets
    private lateinit var layoutRecoveryWarningBanner: View
    private lateinit var tvRecoveryBannerTitle: TextView
    private lateinit var tvRecoveryBannerMessage: TextView
    private lateinit var btnCancelStewardshipRecovery: Button

    private lateinit var rowInviteKey: View
    private lateinit var tvInviteKeyRowTitle: TextView
    private lateinit var tvInviteKeyRowSub: TextView
    private lateinit var switchPrivateTree: Switch
    private lateinit var switchEmergencyLock: Switch
    private lateinit var wrapLockIcon: View
    private lateinit var ivEmergencyLockIcon: ImageView
    private lateinit var tvEmergencyLockSub: TextView

    private lateinit var btnInviteMember: TextView
    private lateinit var rvAuthorizedMembers: RecyclerView
    private lateinit var memberAdapter: AuthorizedMemberAdapter
    private lateinit var cardOutgoingPendingJoinTile: View
    private lateinit var btnOpenOutgoingPendingJoin: View
    private lateinit var tvOutgoingPendingTreeTitle: TextView
    private lateinit var tvOutgoingPendingTreeSubtitle: TextView

    private lateinit var btnOpenPendingRequestsSheet: View
    private lateinit var viewPrivacyPendingDot: View
    private lateinit var wrapPendingClockBg: View
    private lateinit var ivPendingClockIcon: ImageView
    private lateinit var tvPendingRequestsSub: TextView
    private lateinit var tvPendingCountBadge: TextView

    private lateinit var switchProtectLiving: Switch
    private lateinit var switchHideBirthDates: Switch
    private lateinit var switchHideNotes: Switch
    private lateinit var switchHideDeceasedStatus: Switch
    private lateinit var btnPreviewViewerMode: View

    private lateinit var rowRolePermissions: View
    private lateinit var tvRolePermissionsSummary: TextView
    private lateinit var rowOwnerContinuity: View
    private lateinit var tvContinuityRowSub: TextView
    private lateinit var tvContinuityRowBadge: TextView
    private lateinit var rowSecurityLog: View
    private lateinit var tvSecurityLogRowSub: TextView
    private lateinit var btnPrivacyViewTermsCovenant: View

    // Non-owner views
    private lateinit var tvNonOwnerRoleTitle: TextView
    private lateinit var tvNonOwnerRoleMeta: TextView
    private lateinit var tvNonOwnerRoleDesc: TextView
    private lateinit var btnGateSendLeafRequest: Button
    private lateinit var layoutStewardRecoveryCard: View
    private lateinit var tvStewardRecoveryStatusTitle: TextView
    private lateinit var tvStewardRecoveryStatusDesc: TextView
    private lateinit var btnRequestStewardshipRecovery: Button
    private lateinit var layoutNonOwnerViewerPreview: View
    private lateinit var rowNonOwnerOpenPreview: View
    private lateinit var tvNonOwnerPrivacySummary: TextView
    private lateinit var rowNonOwnerRoleMatrix: View
    private lateinit var rowReportLostOwnerAdmin: View
    private lateinit var btnGateBackToHome: Button

    // Pending join applicant views
    private lateinit var tvPrivacyPendingTreeTitle: TextView
    private lateinit var tvPrivacyPendingMessage: TextView
    private lateinit var btnPrivacyWithdrawJoinRequest: Button
    private lateinit var btnPrivacyPendingBackHome: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_privacy_controls)

        treeId = intent.getStringExtra("TREE_ID")
            ?.takeIf { it.isNotBlank() }
            ?: TreePreferences.getActiveTreeId(this)

        bindViews()
        AdaptiveLayoutHelper.applySerifHeading(findViewById(R.id.tvPrivacyHeaderTitle))
        val ownerScrollContent = findViewById<View>(R.id.layoutOwnerScrollContent)
        val nonOwnerScrollContent = findViewById<View>(R.id.layoutNonOwnerScrollContent)
        AdaptiveLayoutHelper.applySafeSystemBarInsets(
            topContentView = findViewById(R.id.layoutPrivacyHeaderBar),
            bottomNavContainer = ownerScrollContent,
            extraTopDp = 12,
            extraBottomDp = 40
        )
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(nonOwnerScrollContent) { view, insets ->
            val navInsets = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.navigationBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout()
            )
            val extra = (40 * resources.displayMetrics.density).toInt()
            view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, navInsets.bottom + extra)
            insets
        }
        setupStaticListeners()
        loadInitialFailClosed()
    }

    override fun onStart() {
        super.onStart()
        attachLiveListeners()
    }

    override fun onStop() {
        detachLiveListeners()
        super.onStop()
    }

    private fun bindViews() {
        rootPrivacyControls = findViewById(R.id.rootPrivacyControls)
        tvPrivacyHeaderSubtitle = findViewById(R.id.tvPrivacyHeaderSubtitle)
        layoutPrivacyLoading = findViewById(R.id.layoutPrivacyLoading)
        layoutOwnerView = findViewById(R.id.layoutOwnerView)
        layoutNonOwnerView = findViewById(R.id.layoutNonOwnerView)
        layoutApplicantPendingJoin = findViewById(R.id.layoutApplicantPendingJoin)

        layoutRecoveryWarningBanner = findViewById(R.id.layoutRecoveryWarningBanner)
        tvRecoveryBannerTitle = findViewById(R.id.tvRecoveryBannerTitle)
        tvRecoveryBannerMessage = findViewById(R.id.tvRecoveryBannerMessage)
        btnCancelStewardshipRecovery = findViewById(R.id.btnCancelStewardshipRecovery)

        rowInviteKey = findViewById(R.id.rowInviteKey)
        tvInviteKeyRowTitle = findViewById(R.id.tvInviteKeyRowTitle)
        tvInviteKeyRowSub = findViewById(R.id.tvInviteKeyRowSub)
        switchPrivateTree = findViewById(R.id.switchPrivateTree)
        switchEmergencyLock = findViewById(R.id.switchEmergencyLock)
        wrapLockIcon = findViewById(R.id.wrapLockIcon)
        ivEmergencyLockIcon = findViewById(R.id.ivEmergencyLockIcon)
        tvEmergencyLockSub = findViewById(R.id.tvEmergencyLockSub)

        btnInviteMember = findViewById(R.id.btnInviteMember)
        rvAuthorizedMembers = findViewById(R.id.rvAuthorizedMembers)
        cardOutgoingPendingJoinTile = findViewById(R.id.cardOutgoingPendingJoinTile)
        btnOpenOutgoingPendingJoin = findViewById(R.id.btnOpenOutgoingPendingJoin)
        tvOutgoingPendingTreeTitle = findViewById(R.id.tvOutgoingPendingTreeTitle)
        tvOutgoingPendingTreeSubtitle = findViewById(R.id.tvOutgoingPendingTreeSubtitle)

        btnOpenPendingRequestsSheet = findViewById(R.id.btnOpenPendingRequestsSheet)
        viewPrivacyPendingDot = findViewById(R.id.viewPrivacyPendingDot)
        wrapPendingClockBg = findViewById(R.id.wrapPendingClockBg)
        ivPendingClockIcon = findViewById(R.id.ivPendingClockIcon)
        tvPendingRequestsSub = findViewById(R.id.tvPendingRequestsSub)
        tvPendingCountBadge = findViewById(R.id.tvPendingCountBadge)

        switchProtectLiving = findViewById(R.id.switchProtectLiving)
        switchHideBirthDates = findViewById(R.id.switchHideBirthDates)
        switchHideNotes = findViewById(R.id.switchHideNotes)
        switchHideDeceasedStatus = findViewById(R.id.switchHideDeceasedStatus)
        btnPreviewViewerMode = findViewById(R.id.btnPreviewViewerMode)

        rowRolePermissions = findViewById(R.id.rowRolePermissions)
        tvRolePermissionsSummary = findViewById(R.id.tvRolePermissionsSummary)
        rowOwnerContinuity = findViewById(R.id.rowOwnerContinuity)
        tvContinuityRowSub = findViewById(R.id.tvContinuityRowSub)
        tvContinuityRowBadge = findViewById(R.id.tvContinuityRowBadge)
        rowSecurityLog = findViewById(R.id.rowSecurityLog)
        tvSecurityLogRowSub = findViewById(R.id.tvSecurityLogRowSub)
        btnPrivacyViewTermsCovenant = findViewById(R.id.btnPrivacyViewTermsCovenant)

        tvNonOwnerRoleTitle = findViewById(R.id.tvNonOwnerRoleTitle)
        tvNonOwnerRoleMeta = findViewById(R.id.tvNonOwnerRoleMeta)
        tvNonOwnerRoleDesc = findViewById(R.id.tvNonOwnerRoleDesc)
        btnGateSendLeafRequest = findViewById(R.id.btnGateSendLeafRequest)
        layoutStewardRecoveryCard = findViewById(R.id.layoutStewardRecoveryCard)
        tvStewardRecoveryStatusTitle = findViewById(R.id.tvStewardRecoveryStatusTitle)
        tvStewardRecoveryStatusDesc = findViewById(R.id.tvStewardRecoveryStatusDesc)
        btnRequestStewardshipRecovery = findViewById(R.id.btnRequestStewardshipRecovery)
        layoutNonOwnerViewerPreview = findViewById(R.id.layoutNonOwnerViewerPreview)
        rowNonOwnerOpenPreview = findViewById(R.id.rowNonOwnerOpenPreview)
        tvNonOwnerPrivacySummary = findViewById(R.id.tvNonOwnerPrivacySummary)
        rowNonOwnerRoleMatrix = findViewById(R.id.rowNonOwnerRoleMatrix)
        rowReportLostOwnerAdmin = findViewById(R.id.rowReportLostOwnerAdmin)
        btnGateBackToHome = findViewById(R.id.btnGateBackToHome)

        tvPrivacyPendingTreeTitle = findViewById(R.id.tvPrivacyPendingTreeTitle)
        tvPrivacyPendingMessage = findViewById(R.id.tvPrivacyPendingMessage)
        btnPrivacyWithdrawJoinRequest = findViewById(R.id.btnPrivacyWithdrawJoinRequest)
        btnPrivacyPendingBackHome = findViewById(R.id.btnPrivacyPendingBackHome)

        rvAuthorizedMembers.layoutManager = LinearLayoutManager(this)
    }

    private fun setupStaticListeners() {
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnQuickAssistPrivacy).setOnClickListener {
            KinTraceQuickAssistBottomSheet.show(
                this,
                EducationalContentRepository.QuickAssistContext.PRIVACY_CONTROLS
            )
        }

        rowInviteKey.setOnClickListener { openInviteKeyVaultSheet() }
        btnInviteMember.setOnClickListener { openInviteKeyVaultSheet() }
        btnOpenPendingRequestsSheet.setOnClickListener { openPendingRequestsSheet() }
        btnPreviewViewerMode.setOnClickListener { openViewerPreviewSheet() }
        rowRolePermissions.setOnClickListener { openRolePermissionsSheet(allowEdits = true) }
        rowOwnerContinuity.setOnClickListener { openContinuityAndTransferSheet() }
        rowSecurityLog.setOnClickListener { openSecurityLogSheet() }
        btnPrivacyViewTermsCovenant.setOnClickListener { showTermsCovenantDialog() }
        btnCancelStewardshipRecovery.setOnClickListener { confirmAndCancelRecoveryWithPin() }

        btnGateBackToHome.setOnClickListener { navigateHomeCleanly() }
        btnPrivacyPendingBackHome.setOnClickListener { navigateHomeCleanly() }
        rowNonOwnerOpenPreview.setOnClickListener { openViewerPreviewSheet() }
        rowNonOwnerRoleMatrix.setOnClickListener { openRolePermissionsSheet(allowEdits = false) }
        rowReportLostOwnerAdmin.setOnClickListener { openReportLostOwnerAdminDialog() }

        bindAutoSaveSwitches()
    }

    private fun bindAutoSaveSwitches() {
        switchPrivateTree.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks || !effectiveRole.isOwnerOrCoOwner) return@setOnCheckedChangeListener
            autoSavePrivacyChange(
                updated = currentPrivacy.copy(isPrivateTree = isChecked),
                logAction = if (isChecked) "Tree Set Private" else "Tree Set Public",
                logDetail = if (isChecked) {
                    "Only approved family members can open this tree."
                } else {
                    "Public visibility enabled."
                },
                toastLabel = if (isChecked) "Private tree enabled" else "Public tree enabled"
            )
        }

        switchProtectLiving.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks || !effectiveRole.isOwnerOrCoOwner) return@setOnCheckedChangeListener
            autoSavePrivacyChange(
                updated = currentPrivacy.copy(protectLivingRelatives = isChecked),
                logAction = "Living Relative Shield Updated",
                logDetail = if (isChecked) {
                    "Living relatives' birth dates, notes & documents shielded from Viewers (RA 10173)."
                } else {
                    "RA 10173 living-detail default shielding turned off."
                },
                toastLabel = "Saved"
            )
        }

        switchHideBirthDates.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks || !effectiveRole.isOwnerOrCoOwner) return@setOnCheckedChangeListener
            autoSavePrivacyChange(
                updated = currentPrivacy.copy(hideBirthDates = isChecked),
                logAction = "Birth Date Visibility Updated",
                logDetail = if (isChecked) {
                    "All birth dates hidden from Viewers across screens, searches, exports & alerts."
                } else {
                    "Ancestor birth dates visible again (living shield still applies if active)."
                },
                toastLabel = "Saved"
            )
        }

        switchHideNotes.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks || !effectiveRole.isOwnerOrCoOwner) return@setOnCheckedChangeListener
            autoSavePrivacyChange(
                updated = currentPrivacy.copy(hideNotes = isChecked),
                logAction = "Notes Privacy Updated",
                logDetail = if (isChecked) "Personal notes hidden from Viewers." else "Notes visible per role.",
                toastLabel = "Saved"
            )
        }

        switchHideDeceasedStatus.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks || !effectiveRole.isOwnerOrCoOwner) return@setOnCheckedChangeListener
            autoSavePrivacyChange(
                updated = currentPrivacy.copy(hideDeceasedStatus = isChecked),
                logAction = "Deceased Status Visibility Updated",
                logDetail = if (isChecked) {
                    "Living/deceased status labels uniformly show Protected to Viewers."
                } else {
                    "Deceased status markers shown to Viewers."
                },
                toastLabel = "Saved"
            )
        }

        switchEmergencyLock.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchCallbacks || !effectiveRole.isOwnerOrCoOwner) return@setOnCheckedChangeListener
            if (isChecked) {
                // Turning Emergency Lock ON requires PIN verification
                suppressSwitchCallbacks = true
                switchEmergencyLock.isChecked = false
                suppressSwitchCallbacks = false
                requireOwnerPin(
                    title = "Lock Tree With PIN",
                    message = "Enter your 4-digit Security PIN to freeze all new joins, member edits, and branch merges."
                ) {
                    autoSavePrivacyChange(
                        updated = currentPrivacy.copy(isTreeLocked = true),
                        logAction = "Emergency Tree Lock Enabled",
                        logDetail = "Owner froze joins, edits & merges using Security PIN.",
                        toastLabel = "Tree locked",
                        severity = "warn"
                    )
                }
            } else {
                requireOwnerPin(
                    title = "Unlock Tree With PIN",
                    message = "Enter your 4-digit Security PIN to reopen member edits and invites."
                ) {
                    autoSavePrivacyChange(
                        updated = currentPrivacy.copy(isTreeLocked = false),
                        logAction = "Emergency Tree Lock Lifted",
                        logDetail = "Owner unlocked normal tree collaboration using Security PIN.",
                        toastLabel = "Tree unlocked",
                        severity = "info"
                    )
                }
            }
        }
    }

    private fun loadInitialFailClosed() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isBlank() || treeId.isBlank()) {
            showFailClosedGate("Sign in and select a family tree to manage privacy and access.")
            return
        }

        // Start strictly hidden until backend confirms role
        layoutPrivacyLoading.visibility = View.VISIBLE
        layoutOwnerView.visibility = View.GONE
        layoutNonOwnerView.visibility = View.GONE
        layoutApplicantPendingJoin.visibility = View.GONE

        firestoreHelper.getUserProfile(
            uid,
            onSuccess = { profile -> currentUserProfile = profile },
            onFailure = {}
        )

        firestoreHelper.getTree(
            treeId = treeId,
            onSuccess = { tree ->
                if (isFinishing || isDestroyed) return@getTree
                if (tree == null) {
                    effectiveRole = EffectiveTreeRole.REVOKED
                    showFailClosedGate("This family tree is no longer available or you do not have access.")
                    return@getTree
                }
                currentTree = tree
                tvPrivacyHeaderSubtitle.text = "${tree.name} · Privacy & access controls"

                firestoreHelper.getPrivacySettings(
                    treeId = tree.id,
                    onSuccess = { privacy ->
                        if (isFinishing || isDestroyed) return@getPrivacySettings
                        currentPrivacy = privacy

                        firestoreHelper.getUserMembership(
                            userId = uid,
                            treeId = tree.id,
                            onSuccess = { membership ->
                                if (isFinishing || isDestroyed) return@getUserMembership
                                currentMembership = membership
                                applyResolvedAccessState(uid, networkFailed = false)
                            },
                            onFailure = {
                                if (!isFinishing && !isDestroyed) {
                                    applyResolvedAccessState(uid, networkFailed = true)
                                }
                            }
                        )
                    },
                    onFailure = {
                        if (!isFinishing && !isDestroyed) {
                            applyResolvedAccessState(uid, networkFailed = true)
                        }
                    }
                )
            },
            onFailure = {
                if (!isFinishing && !isDestroyed) {
                    showFailClosedGate("Could not verify your permissions right now. Please check your connection and try again.")
                }
            }
        )
    }

    private fun applyResolvedAccessState(uid: String, networkFailed: Boolean) {
        val role = TreePrivacyPolicyEngine.resolveEffectiveRole(
            currentUserId = uid,
            tree = currentTree,
            member = currentMembership,
            privacy = currentPrivacy,
            networkFailed = networkFailed
        )
        effectiveRole = role
        layoutPrivacyLoading.visibility = View.GONE

        when {
            role == EffectiveTreeRole.PENDING_JOIN -> {
                showApplicantPendingJoinState()
            }
            role.isOwnerOrCoOwner -> {
                renderOwnerLedger()
            }
            role == EffectiveTreeRole.REVOKED -> {
                showFailClosedGate(
                    "Your permissions could not be verified or your access to this tree was removed."
                )
            }
            else -> {
                renderNonOwnerState(uid, role)
            }
        }
    }

    private fun renderOwnerLedger() {
        val tree = currentTree ?: return
        val uid = authHelper.getCurrentUserId().orEmpty()

        layoutOwnerView.visibility = View.VISIBLE
        layoutNonOwnerView.visibility = View.GONE
        layoutApplicantPendingJoin.visibility = View.GONE

        memberAdapter = AuthorizedMemberAdapter(
            actorRole = effectiveRole,
            currentUserId = uid,
            treeProvider = { currentTree },
            backupStewardUidProvider = { currentPrivacy.backupStewardUserId },
            onSetRole = { member, newRole -> updateMemberRole(member, newRole) },
            onSetBackupSteward = { member -> handleToggleBackupSteward(member) },
            onTransferOwnership = { member -> handleTransferOwnership(member) },
            onRemoveMember = { member -> confirmRemoveMember(member) }
        )
        rvAuthorizedMembers.adapter = memberAdapter

        bindPrivacyToOwnerSwitches()
        if (tree.inviteCode.isNotBlank()) {
            tvInviteKeyRowTitle.text = "Invite Key · ${tree.inviteCode.trim().uppercase()}"
        }
        loadInviteKeyRecordWithoutReset(tree)
        loadMembersAndOutgoingStatus()
        loadSecurityLogCount()

        if (!privacySpotlightQueued) {
            privacySpotlightQueued = true
            layoutOwnerView.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    KinTraceSpotlightManager.showTutorialIfNotSeen(
                        this,
                        KinTraceSpotlightManager.TutorialFeatureKey.PRIVACY_CONTROLS,
                        treeId = tree.id
                    )
                }
            }, 350L)
        }
    }

    private fun bindPrivacyToOwnerSwitches() {
        suppressSwitchCallbacks = true
        switchPrivateTree.isChecked = currentPrivacy.isPrivateTree
        switchEmergencyLock.isChecked = currentPrivacy.isTreeLocked
        switchProtectLiving.isChecked = currentPrivacy.protectLivingRelatives
        switchHideBirthDates.isChecked = currentPrivacy.hideBirthDates
        switchHideNotes.isChecked = currentPrivacy.hideNotes
        switchHideDeceasedStatus.isChecked = currentPrivacy.hideDeceasedStatus
        suppressSwitchCallbacks = false

        // Emergency Lock visual feedback
        if (currentPrivacy.isTreeLocked) {
            wrapLockIcon.setBackgroundResource(R.drawable.bg_pillar_ic_danger)
            ivEmergencyLockIcon.setColorFilter(ContextCompat.getColor(this, R.color.folio_danger))
            tvEmergencyLockSub.text = "Locked · Joins, edits & merges frozen"
            tvEmergencyLockSub.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
        } else {
            wrapLockIcon.setBackgroundResource(R.drawable.bg_pillar_ic_slate)
            ivEmergencyLockIcon.setColorFilter(ContextCompat.getColor(this, R.color.pillar_slate))
            tvEmergencyLockSub.text = "Unlocked · Tap switch to freeze edits & joins"
            tvEmergencyLockSub.setTextColor(ContextCompat.getColor(this, R.color.pillar_ink_2))
        }

        // Urgent 7-day Recovery Warning Banner
        if (TreePrivacyPolicyEngine.isRecoveryActive(currentPrivacy)) {
            val days = TreePrivacyPolicyEngine.calculateRemainingRecoveryDays(currentPrivacy)
            val steward = currentPrivacy.recoveryRequestedByName.ifBlank {
                currentPrivacy.backupStewardName.ifBlank { "Your Backup Steward" }
            }
            layoutRecoveryWarningBanner.visibility = View.VISIBLE
            tvRecoveryBannerTitle.text = "Recovery Countdown · $days Day(s) Left"
            tvRecoveryBannerMessage.text = "$steward requested lost-owner recovery. If your account is safe, enter your 4-digit Security PIN to stop the handover."
            tvContinuityRowBadge.visibility = View.VISIBLE
            tvContinuityRowBadge.text = "${days}d active"
        } else {
            layoutRecoveryWarningBanner.visibility = View.GONE
            tvContinuityRowBadge.visibility = View.GONE
        }

        // Role summary subtitle
        val delText = if (currentPrivacy.allowEditorDelete) "Editors can delete" else "Delete is Owner-only"
        val expText = if (currentPrivacy.allowViewerExport) "Masked viewer export on" else "Exports locked for Viewers"
        tvRolePermissionsSummary.text = "$delText · $expText"

        // Backup Steward subtitle
        val stewardName = currentPrivacy.backupStewardName.ifBlank { "No Backup Steward set" }
        tvContinuityRowSub.text = if (currentPrivacy.backupStewardUserId.isNotBlank()) {
            "Backup Steward: $stewardName · PIN protected"
        } else {
            "No Backup Steward set · PIN protected"
        }
    }

    private fun autoSavePrivacyChange(
        updated: PrivacySettings,
        logAction: String,
        logDetail: String,
        toastLabel: String,
        severity: String = "info"
    ) {
        val tree = currentTree ?: return
        val prev = currentPrivacy
        currentPrivacy = updated.copy(treeId = tree.id)
        bindPrivacyToOwnerSwitches()

        firestoreHelper.savePrivacySettings(
            settings = currentPrivacy,
            onSuccess = {
                if (isFinishing || isDestroyed) return@savePrivacySettings
                val actorUid = authHelper.getCurrentUserId().orEmpty()
                val actorName = currentUserProfile?.standardDisplayName?.ifBlank { currentUserProfile?.email.orEmpty() }
                    ?: authHelper.getCurrentUser()?.displayName
                    ?: "Owner"
                firestoreHelper.logSecurityEvent(
                    treeId = tree.id,
                    actorUid = actorUid,
                    actorName = actorName,
                    action = logAction,
                    detail = logDetail,
                    severity = severity
                )
                loadSecurityLogCount()
                KinTraceAlert.show(this, toastLabel)
            },
            onFailure = { err ->
                if (isFinishing || isDestroyed) return@savePrivacySettings
                currentPrivacy = prev
                bindPrivacyToOwnerSwitches()
                KinTraceAlert.show(this, err.message ?: "Could not save setting. Please try again.")
            }
        )
    }

    private fun loadInviteKeyRecordWithoutReset(tree: FamilyTree) {
        val uid = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.ensureInviteCodeExistsWithoutReset(
            tree = tree,
            actorUid = uid,
            onSuccess = { record ->
                if (isFinishing || isDestroyed) return@ensureInviteCodeExistsWithoutReset
                currentInviteRecord = record
                currentTree = tree.copy(inviteCode = record.code)
                updateInviteKeyRowSummary(record)
            },
            onFailure = {
                if (!isFinishing && !isDestroyed && tree.inviteCode.isNotBlank()) {
                    tvInviteKeyRowTitle.text = "Invite Key · ${tree.inviteCode.trim().uppercase()}"
                    tvInviteKeyRowSub.text = "Tap to copy, set expiry, limit uses, or pause"
                }
            }
        )
    }

    private fun updateInviteKeyRowSummary(record: InviteCodeRecord) {
        val pausedLabel = when {
            record.isRevoked() -> "Paused"
            record.isExpired() -> "Expired"
            record.isUsageLimitReached() -> "Limit reached"
            else -> "Active"
        }
        val usesText = if (record.usageLimit > 0) {
            "${record.usageCount}/${record.usageLimit} uses"
        } else {
            "${record.usageCount} used · Unlimited"
        }
        val expiryText = formatExpiryShort(record.expiresAt)
        tvInviteKeyRowTitle.text = "Invite Key · ${record.code}"
        tvInviteKeyRowSub.text = "$usesText · $expiryText · $pausedLabel"
    }

    private fun formatExpiryShort(expiresAt: Long): String {
        if (expiresAt <= 0L) return "No expiry"
        val diff = expiresAt - System.currentTimeMillis()
        if (diff <= 0L) return "Expired"
        val hours = diff / (60L * 60L * 1000L)
        return when {
            hours < 24 -> "Expires in ${hours.coerceAtLeast(1)}h"
            else -> "Expires in ${((hours + 23) / 24)}d"
        }
    }

    private fun attachLiveListeners() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (treeId.isBlank() || uid.isBlank()) return

        detachLiveListeners()
        privacyListenerReg = firestoreHelper.listenToPrivacySettings(
            treeId = treeId,
            onUpdate = { privacy ->
                if (isFinishing || isDestroyed) return@listenToPrivacySettings
                currentPrivacy = privacy
                if (effectiveRole.isOwnerOrCoOwner && layoutOwnerView.visibility == View.VISIBLE) {
                    bindPrivacyToOwnerSwitches()
                } else if (layoutNonOwnerView.visibility == View.VISIBLE) {
                    renderNonOwnerState(uid, effectiveRole)
                }
            }
        )

        membersListenerReg = firestoreHelper.listenToTreeMembersLive(
            treeId = treeId,
            onUpdate = { list ->
                if (isFinishing || isDestroyed) return@listenToTreeMembersLive
                partitionAndRenderMembers(list)
                activePendingSheetRefresh?.invoke()
            }
        )
    }

    private fun detachLiveListeners() {
        try { membersListenerReg?.remove() } catch (_: Throwable) {}
        try { privacyListenerReg?.remove() } catch (_: Throwable) {}
        membersListenerReg = null
        privacyListenerReg = null
    }

    private fun loadMembersAndOutgoingStatus() {
        if (treeId.isBlank()) return
        firestoreHelper.getTreeMembers(
            treeId = treeId,
            onSuccess = { members ->
                if (!isFinishing && !isDestroyed) {
                    partitionAndRenderMembers(members)
                }
            },
            onFailure = {}
        )
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isNotBlank()) {
            firestoreHelper.getUserPendingJoinRequests(
                userId = uid,
                onSuccess = { pendingList ->
                    if (isFinishing || isDestroyed) return@getUserPendingJoinRequests
                    val otherPending = pendingList.filter { it.treeId != treeId }
                    if (otherPending.isEmpty()) {
                        cardOutgoingPendingJoinTile.visibility = View.GONE
                    } else {
                        val firstPending = otherPending.first()
                        cardOutgoingPendingJoinTile.visibility = View.VISIBLE
                        firestoreHelper.getTree(
                            firstPending.treeId,
                            onSuccess = { t ->
                                val tName = t?.name?.ifBlank { "Family Tree" } ?: "Family Tree"
                                tvOutgoingPendingTreeTitle.text = "Join Request Sent · $tName"
                                tvOutgoingPendingTreeSubtitle.text = "Awaiting Owner approval"
                            },
                            onFailure = {}
                        )
                        btnOpenOutgoingPendingJoin.setOnClickListener {
                            val joinIntent = Intent(this, JoinTreeActivity::class.java)
                            startActivity(joinIntent)
                        }
                    }
                },
                onFailure = {}
            )
        }
    }

    private fun partitionAndRenderMembers(allMembers: List<TreeMember>) {
        val tree = currentTree
        val pendingJoins = mutableListOf<TreeMember>()
        val pendingUpgrades = mutableListOf<TreeMember>()
        val approved = mutableListOf<TreeMember>()

        // Always keep Owner row visible at top cleanly
        val hasOwnerRow = allMembers.any {
            it.userId == tree?.ownerId || it.role.equals("Owner", ignoreCase = true)
        }
        if (tree != null && tree.ownerId.isNotBlank() && !hasOwnerRow) {
            val ownerDisplayName = if (tree.ownerId == authHelper.getCurrentUserId()) {
                currentUserProfile?.standardDisplayName?.ifBlank {
                    authHelper.getCurrentUser()?.displayName ?: "Tree Owner"
                } ?: "Tree Owner"
            } else {
                "Primary Owner"
            }
            val ownerEmail = if (tree.ownerId == authHelper.getCurrentUserId()) {
                authHelper.getCurrentUser()?.email.orEmpty()
            } else ""
            approved.add(
                TreeMember(
                    id = "${tree.id}_${tree.ownerId}",
                    treeId = tree.id,
                    userId = tree.ownerId,
                    userName = ownerDisplayName,
                    userEmail = ownerEmail,
                    role = "Owner",
                    status = "Approved"
                )
            )
        }

        for (member in allMembers) {
            when {
                member.status.equals("Pending", ignoreCase = true) ||
                    member.status.equals("Pending_Join", ignoreCase = true) ||
                    member.role.equals("Pending_Join", ignoreCase = true) -> {
                    pendingJoins.add(member)
                }
                member.status.equals("Role_Upgrade_Pending", ignoreCase = true) -> {
                    approved.add(member)
                    pendingUpgrades.add(member)
                }
                else -> {
                    approved.add(member)
                }
            }
        }

        pendingJoinRequestsList = pendingJoins
        pendingUpgradeRequestsList = pendingUpgrades
        approvedMembersList = approved.sortedWith(
            compareBy<TreeMember>(
                {
                    when {
                        it.role.equals("Owner", true) || (tree != null && it.userId == tree.ownerId) -> 0
                        tree != null && tree.coOwnerIds.contains(it.userId) -> 1
                        it.role.equals("Editor", true) -> 2
                        else -> 3
                    }
                },
                { it.userName.lowercase() }
            )
        )

        if (::memberAdapter.isInitialized) {
            memberAdapter.submitList(approvedMembersList)
        }
        updatePendingRequestsRowBadge()
    }

    private fun updatePendingRequestsRowBadge() {
        val joins = pendingJoinRequestsList.size
        val upgrades = pendingUpgradeRequestsList.size
        val badgeSummary = TreePrivacyPolicyEngine.computeBadgeState(joins, upgrades, currentPrivacy)
        tvPendingRequestsSub.text = "$joins join · $upgrades role upgrade"
        val total = badgeSummary.totalPendingCount
        if (total > 0) {
            tvPendingCountBadge.text = "$total waiting"
            tvPendingCountBadge.setTextColor(ContextCompat.getColor(this, R.color.pillar_sage))
            wrapPendingClockBg.setBackgroundResource(R.drawable.bg_pillar_ic_sage)
            ivPendingClockIcon.setColorFilter(ContextCompat.getColor(this, R.color.pillar_sage))
        } else {
            tvPendingCountBadge.text = "None"
            tvPendingCountBadge.setTextColor(ContextCompat.getColor(this, R.color.pillar_ink_3))
            wrapPendingClockBg.setBackgroundResource(R.drawable.bg_pillar_ic_slate)
            ivPendingClockIcon.setColorFilter(ContextCompat.getColor(this, R.color.pillar_slate))
        }
        ManagePrivacyBadgeCoordinator.applyStateToViews(badgeSummary, listOf(viewPrivacyPendingDot))
    }

    // ════════════════════════════════════════════════════════════════════════
    // MEMBER ROLE & SAFETY ACTIONS
    // ════════════════════════════════════════════════════════════════════════

    private fun updateMemberRole(member: TreeMember, newRole: String) {
        val tree = currentTree ?: return
        if (!TreePrivacyPolicyEngine.canManageTargetMember(effectiveRole, member, tree)) {
            KinTraceAlert.show(this, "Owners and Co-Owners cannot be modified here.")
            return
        }
        val updated = member.copy(role = newRole, status = "Approved")
        firestoreHelper.addTreeMember(
            treeMember = updated,
            onSuccess = {
                if (isFinishing || isDestroyed) return@addTreeMember
                firestoreHelper.logSecurityEvent(
                    treeId = tree.id,
                    actorUid = authHelper.getCurrentUserId().orEmpty(),
                    actorName = currentActorName(),
                    action = "Member Role Updated",
                    detail = "${member.userName.ifBlank { member.userEmail }} changed to $newRole.",
                    severity = "info"
                )
                CentralTreeSynchronizer.getInstance().notifyMemberAccessChanged(tree.id, member.userId, newRole)
                KinTraceAlert.show(this, "${member.userName.ifBlank { "Member" }} is now $newRole.")
                loadMembersAndOutgoingStatus()
                loadSecurityLogCount()
            },
            onFailure = { err ->
                if (!isFinishing && !isDestroyed) {
                    KinTraceAlert.show(this, err.message ?: "Failed to update role.")
                }
            }
        )
    }

    private fun confirmRemoveMember(member: TreeMember) {
        val tree = currentTree ?: return
        if (!TreePrivacyPolicyEngine.canManageTargetMember(effectiveRole, member, tree)) {
            KinTraceAlert.show(this, "Owners and Co-Owners cannot be removed here.")
            return
        }
        val name = member.userName.ifBlank { member.userEmail }
        KinTraceModalDialog.Builder(this)
            .setTitle("Remove $name?")
            .setMessage("$name will immediately lose access to ${tree.name} across every open screen.")
            .setPositiveButton("Remove Access") { _, _ ->
                firestoreHelper.revokeTreeMemberAccess(
                    member = member,
                    treeId = tree.id,
                    onSuccess = {
                        if (isFinishing || isDestroyed) return@revokeTreeMemberAccess
                        firestoreHelper.logSecurityEvent(
                            treeId = tree.id,
                            actorUid = authHelper.getCurrentUserId().orEmpty(),
                            actorName = currentActorName(),
                            action = "Member Access Removed",
                            detail = "Removed $name from ${tree.name}.",
                            severity = "warn"
                        )
                        KinTraceAlert.show(this, "Removed $name from ${tree.name}.")
                        loadMembersAndOutgoingStatus()
                        loadSecurityLogCount()
                    },
                    onFailure = { err ->
                        if (!isFinishing && !isDestroyed) {
                            KinTraceAlert.show(this, err.message ?: "Could not remove member.")
                        }
                    }
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handleToggleBackupSteward(member: TreeMember) {
        val tree = currentTree ?: return
        if (!effectiveRole.isOwnerOrCoOwner) return
        val name = member.userName.ifBlank { member.userEmail }
        val isAlreadySteward = currentPrivacy.backupStewardUserId == member.userId

        if (isAlreadySteward) {
            requireOwnerPin(
                title = "Remove Backup Steward",
                message = "Enter your 4-digit Security PIN to remove $name as Backup Steward."
            ) {
                firestoreHelper.clearBackupSteward(
                    privacy = currentPrivacy,
                    actorUid = authHelper.getCurrentUserId().orEmpty(),
                    actorName = currentActorName(),
                    onSuccess = { updated ->
                        if (isFinishing || isDestroyed) return@clearBackupSteward
                        currentPrivacy = updated
                        bindPrivacyToOwnerSwitches()
                        if (::memberAdapter.isInitialized) memberAdapter.notifyDataSetChanged()
                        loadSecurityLogCount()
                        KinTraceAlert.show(this, "Backup Steward removed.")
                    },
                    onFailure = { err -> KinTraceAlert.show(this, err.message ?: "Could not update steward.") }
                )
            }
        } else {
            requireOwnerPin(
                title = "Appoint Backup Steward",
                message = "Enter your 4-digit Security PIN to trust $name as Backup Steward for lost-account recovery."
            ) {
                firestoreHelper.appointBackupSteward(
                    privacy = currentPrivacy,
                    steward = member,
                    actorUid = authHelper.getCurrentUserId().orEmpty(),
                    actorName = currentActorName(),
                    onSuccess = { updated ->
                        if (isFinishing || isDestroyed) return@appointBackupSteward
                        currentPrivacy = updated
                        bindPrivacyToOwnerSwitches()
                        if (::memberAdapter.isInitialized) memberAdapter.notifyDataSetChanged()
                        loadSecurityLogCount()
                        KinTraceAlert.show(this, "$name appointed as Backup Steward.")
                    },
                    onFailure = { err -> KinTraceAlert.show(this, err.message ?: "Could not appoint steward.") }
                )
            }
        }
    }

    private fun handleTransferOwnership(member: TreeMember, onDone: (() -> Unit)? = null) {
        val tree = currentTree ?: return
        if (effectiveRole != EffectiveTreeRole.OWNER) {
            KinTraceAlert.show(this, "Only the primary Owner can transfer tree ownership.")
            return
        }
        val name = member.userName.ifBlank { member.userEmail }
        requireOwnerPin(
            title = "Transfer Ownership",
            message = "Enter your 4-digit Security PIN to transfer primary ownership of ${tree.name} to $name. You will become an Editor."
        ) {
            firestoreHelper.transferTreeOwnership(
                tree = tree,
                privacy = currentPrivacy,
                newOwner = member,
                oldOwnerUid = authHelper.getCurrentUserId().orEmpty(),
                oldOwnerName = currentActorName(),
                onSuccess = {
                    if (isFinishing || isDestroyed) return@transferTreeOwnership
                    onDone?.invoke()
                    KinTraceAlert.show(this, "Ownership transferred to $name.")
                    loadInitialFailClosed()
                },
                onFailure = { err ->
                    if (!isFinishing && !isDestroyed) {
                        KinTraceAlert.show(this, err.message ?: "Could not transfer ownership.")
                    }
                }
            )
        }
    }

    private fun confirmAndCancelRecoveryWithPin() {
        val tree = currentTree ?: return
        requireOwnerPin(
            title = "Stop 7-Day Recovery",
            message = "Enter your 4-digit Security PIN to confirm your owner account is safe and cancel stewardship recovery."
        ) {
            firestoreHelper.cancelStewardshipRecovery(
                tree = tree,
                privacy = currentPrivacy,
                actorUid = authHelper.getCurrentUserId().orEmpty(),
                actorName = currentActorName(),
                onSuccess = { updated ->
                    if (isFinishing || isDestroyed) return@cancelStewardshipRecovery
                    currentPrivacy = updated
                    bindPrivacyToOwnerSwitches()
                    loadSecurityLogCount()
                    KinTraceAlert.show(this, "Recovery countdown cancelled.")
                },
                onFailure = { err ->
                    if (!isFinishing && !isDestroyed) {
                        KinTraceAlert.show(this, err.message ?: "Could not cancel recovery.")
                    }
                }
            )
        }
    }

    // ════════════════════════════════════════════════════════════════════════
    // STYLE C 4-DIGIT SECURITY PIN DIALOG (CLANVAULTPINMANAGER)
    // ════════════════════════════════════════════════════════════════════════

    private fun requireOwnerPin(
        title: String,
        message: String,
        onVerified: () -> Unit
    ) {
        val uid = authHelper.getCurrentUserId().orEmpty()
        val profile = currentUserProfile
        if (profile == null || !profile.hasVaultPin) {
            KinTraceModalDialog.Builder(this)
                .setTitle("Set 4-Digit Security PIN First")
                .setMessage("Protect sensitive tree actions with a 4-digit Security PIN once before using Emergency Lock, Backup Steward, or Ownership Transfer.")
                .setPositiveButton("Set Security PIN") { _, _ ->
                    startActivity(
                        ClanVaultPinActivity.createIntent(
                            context = this,
                            mode = ClanVaultPinActivity.MODE_SETUP_FIRST_CLAN,
                            treeName = currentTree?.name ?: "Family Tree"
                        )
                    )
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        val lockoutMs = ClanVaultPinManager.getLockoutRemainingMs(this, uid)
        if (lockoutMs > 0L) {
            val mins = ((lockoutMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
            KinTraceAlert.show(this, "Too many wrong PIN entries. Wait $mins minute(s) before trying again.")
            return
        }

        val dialog = Dialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_verify_vault_pin, null)
        dialog.setContentView(view)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        view.findViewById<TextView>(R.id.tvPinDialogTitle).text = title
        view.findViewById<TextView>(R.id.tvPinDialogMessage).text = message
        val etPin = view.findViewById<EditText>(R.id.etVerifyVaultPin)
        val tvError = view.findViewById<TextView>(R.id.tvPinDialogError)
        val btnCancel = view.findViewById<Button>(R.id.btnPinDialogCancel)
        val btnConfirm = view.findViewById<Button>(R.id.btnPinDialogConfirm)

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnConfirm.setOnClickListener {
            val pin = etPin.text?.toString()?.trim().orEmpty()
            if (pin.length != 4) {
                tvError.text = "Enter your 4-digit Security PIN."
                tvError.visibility = View.VISIBLE
                return@setOnClickListener
            }
            if (ClanVaultPinManager.verifyPin(pin, profile.vaultPinHash, profile.vaultPinSalt)) {
                ClanVaultPinManager.clearFailedAttempts(this, uid)
                dialog.dismiss()
                onVerified()
            } else {
                val left = ClanVaultPinManager.recordFailedAttempt(this, uid)
                tvError.text = if (left > 0) {
                    "Incorrect PIN ($left attempt(s) left)."
                } else {
                    "PIN temporarily locked for 15 minutes."
                }
                tvError.visibility = View.VISIBLE
                etPin.setText("")
            }
        }
        dialog.show()
    }

    // ════════════════════════════════════════════════════════════════════════
    // CONCEPT 1 FOCUSED BOTTOM SHEETS
    // ════════════════════════════════════════════════════════════════════════

    private fun createStyledBottomSheet(layoutResId: Int): Pair<BottomSheetDialog, View> {
        val dialog = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(layoutResId, null)
        dialog.setContentView(view)
        dialog.window?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(Color.TRANSPARENT)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        return dialog to view
    }

    private fun openInviteKeyVaultSheet() {
        val tree = currentTree ?: return
        val record = currentInviteRecord ?: InviteCodeRecord(
            code = tree.inviteCode.ifBlank { "------" },
            treeId = tree.id,
            treeName = tree.name
        )
        var working = record

        val (dialog, view) = createStyledBottomSheet(R.layout.layout_invite_key_sheet)
        val tvSub = view.findViewById<TextView>(R.id.tvInviteKeySubtitle)
        val tiles = listOf(
            view.findViewById<TextView>(R.id.tvCodeTile0),
            view.findViewById<TextView>(R.id.tvCodeTile1),
            view.findViewById<TextView>(R.id.tvCodeTile2),
            view.findViewById<TextView>(R.id.tvCodeTile3),
            view.findViewById<TextView>(R.id.tvCodeTile4),
            view.findViewById<TextView>(R.id.tvCodeTile5)
        )
        val chip24h = view.findViewById<TextView>(R.id.chipExpiry24h)
        val chip7d = view.findViewById<TextView>(R.id.chipExpiry7d)
        val chip30d = view.findViewById<TextView>(R.id.chipExpiry30d)
        val chipNever = view.findViewById<TextView>(R.id.chipExpiryNever)
        val chip1 = view.findViewById<TextView>(R.id.chipLimit1)
        val chip5 = view.findViewById<TextView>(R.id.chipLimit5)
        val chip10 = view.findViewById<TextView>(R.id.chipLimit10)
        val chipUnlim = view.findViewById<TextView>(R.id.chipLimitUnlimited)
        val btnPause = view.findViewById<Button>(R.id.btnSheetTogglePauseKey)

        fun styleChip(chip: TextView, selected: Boolean) {
            chip.setBackgroundResource(if (selected) R.drawable.bg_pillar_btn_primary else R.drawable.bg_pillar_chip)
            chip.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (selected) R.color.pillar_accent_fg else R.color.pillar_ink_2
                )
            )
        }

        fun renderKeyUi() {
            val code = working.code.padEnd(6, '-').take(6)
            val isPaused = working.isRevoked()
            tiles.forEachIndexed { idx, tv ->
                tv.text = code[idx].toString()
                tv.setBackgroundResource(if (isPaused) R.drawable.bg_code_tile_paused else R.drawable.bg_code_tile_active)
                tv.setTextColor(
                    ContextCompat.getColor(
                        this,
                        if (isPaused) R.color.pillar_ink_3 else R.color.pillar_ink
                    )
                )
            }
            val limitLabel = if (working.usageLimit > 0) "${working.usageCount}/${working.usageLimit}" else "${working.usageCount}"
            val stateLabel = if (isPaused) "Paused" else "Active"
            tvSub.text = "$limitLabel used · ${formatExpiryShort(working.expiresAt)} · $stateLabel"

            val remainingMs = working.expiresAt - System.currentTimeMillis()
            val selectedExpiry = when {
                working.expiresAt <= 0L -> 0
                remainingMs <= 36L * 3_600_000L -> 24
                remainingMs <= 14L * 86_400_000L -> 7
                else -> 30
            }
            styleChip(chip24h, selectedExpiry == 24)
            styleChip(chip7d, selectedExpiry == 7)
            styleChip(chip30d, selectedExpiry == 30)
            styleChip(chipNever, selectedExpiry == 0)

            styleChip(chip1, working.usageLimit == 1)
            styleChip(chip5, working.usageLimit == 5)
            styleChip(chip10, working.usageLimit == 10)
            styleChip(chipUnlim, working.usageLimit == 0)

            btnPause.text = if (isPaused) "Resume Invite Key" else "Pause This Key"
            btnPause.setBackgroundResource(if (isPaused) R.drawable.bg_pillar_btn_sage_soft else R.drawable.bg_pillar_btn_danger_soft)
            btnPause.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (isPaused) R.color.pillar_sage else R.color.folio_danger
                )
            )
        }

        fun saveUpdatedPolicy(nextRecord: InviteCodeRecord, toast: String, logDetail: String) {
            firestoreHelper.updateInviteCodePolicy(
                record = nextRecord,
                onSuccess = { saved ->
                    if (isFinishing || isDestroyed) return@updateInviteCodePolicy
                    working = saved
                    currentInviteRecord = saved
                    updateInviteKeyRowSummary(saved)
                    renderKeyUi()
                    firestoreHelper.logSecurityEvent(
                        treeId = tree.id,
                        actorUid = authHelper.getCurrentUserId().orEmpty(),
                        actorName = currentActorName(),
                        action = "Invite Key Updated",
                        detail = logDetail
                    )
                    loadSecurityLogCount()
                    KinTraceAlert.show(this, toast)
                },
                onFailure = { err -> KinTraceAlert.show(this, err.message ?: "Could not update invite key.") }
            )
        }

        renderKeyUi()

        view.findViewById<View>(R.id.btnCloseInviteKeySheet).setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.btnSheetCopyInviteKey).setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("KinTrace Invite Key", working.code))
            KinTraceAlert.show(this, "Copied invite key ${working.code}")
        }
        view.findViewById<View>(R.id.btnSheetRegenerateInviteKey).setOnClickListener {
            firestoreHelper.regenerateTreeInviteCode(
                tree = tree,
                actorUid = authHelper.getCurrentUserId().orEmpty(),
                expiresAt = working.expiresAt,
                usageLimit = working.usageLimit,
                onSuccess = { fresh ->
                    if (isFinishing || isDestroyed) return@regenerateTreeInviteCode
                    working = fresh
                    currentInviteRecord = fresh
                    currentTree = tree.copy(inviteCode = fresh.code)
                    updateInviteKeyRowSummary(fresh)
                    renderKeyUi()
                    firestoreHelper.logSecurityEvent(
                        treeId = tree.id,
                        actorUid = authHelper.getCurrentUserId().orEmpty(),
                        actorName = currentActorName(),
                        action = "Invite Key Regenerated",
                        detail = "Previous code revoked; new key ${fresh.code} created.",
                        severity = "warn"
                    )
                    loadSecurityLogCount()
                    KinTraceAlert.show(this, "New invite key generated: ${fresh.code}")
                },
                onFailure = { err -> KinTraceAlert.show(this, err.message ?: "Could not generate new key.") }
            )
        }

        val now = System.currentTimeMillis()
        chip24h.setOnClickListener {
            saveUpdatedPolicy(working.copy(expiresAt = now + 24L * 3_600_000L), "Key expires in 24 hours", "Invite key auto-expiry set to 24 hours.")
        }
        chip7d.setOnClickListener {
            saveUpdatedPolicy(working.copy(expiresAt = now + 7L * 86_400_000L), "Key expires in 7 days", "Invite key auto-expiry set to 7 days.")
        }
        chip30d.setOnClickListener {
            saveUpdatedPolicy(working.copy(expiresAt = now + 30L * 86_400_000L), "Key expires in 30 days", "Invite key auto-expiry set to 30 days.")
        }
        chipNever.setOnClickListener {
            saveUpdatedPolicy(working.copy(expiresAt = 0L), "Key set to never expire", "Invite key auto-expiry set to Never.")
        }

        chip1.setOnClickListener {
            saveUpdatedPolicy(working.copy(usageLimit = 1), "Key limited to 1 use", "Invite key usage limit set to 1.")
        }
        chip5.setOnClickListener {
            saveUpdatedPolicy(working.copy(usageLimit = 5), "Key limited to 5 uses", "Invite key usage limit set to 5.")
        }
        chip10.setOnClickListener {
            saveUpdatedPolicy(working.copy(usageLimit = 10), "Key limited to 10 uses", "Invite key usage limit set to 10.")
        }
        chipUnlim.setOnClickListener {
            saveUpdatedPolicy(working.copy(usageLimit = 0), "Key usage limit removed", "Invite key usage limit set to Unlimited.")
        }

        btnPause.setOnClickListener {
            val nextStatus = if (working.isRevoked()) InviteCodeRecord.STATUS_ACTIVE else InviteCodeRecord.STATUS_REVOKED
            saveUpdatedPolicy(
                working.copy(status = nextStatus),
                if (nextStatus == InviteCodeRecord.STATUS_ACTIVE) "Invite key resumed" else "Invite key paused",
                if (nextStatus == InviteCodeRecord.STATUS_ACTIVE) "Owner resumed invite key ${working.code}." else "Owner paused invite key ${working.code}."
            )
        }

        dialog.show()
    }

    private fun openPendingRequestsSheet() {
        val tree = currentTree ?: return
        val (dialog, view) = createStyledBottomSheet(R.layout.layout_pending_requests_sheet)

        val tabJoins = view.findViewById<View>(R.id.tabPendingJoins)
        val tabUpgrades = view.findViewById<View>(R.id.tabPendingUpgrades)
        val tvJoinLabel = view.findViewById<TextView>(R.id.tvTabJoinLabel)
        val tvUpgradeLabel = view.findViewById<TextView>(R.id.tvTabUpgradeLabel)
        val dotJoin = view.findViewById<View>(R.id.viewTabJoinDot)
        val dotUpgrade = view.findViewById<View>(R.id.viewTabUpgradeDot)
        val lineJoin = view.findViewById<View>(R.id.viewTabJoinUnderline)
        val lineUpgrade = view.findViewById<View>(R.id.viewTabUpgradeUnderline)
        val layoutEmpty = view.findViewById<View>(R.id.layoutPendingSheetEmpty)
        val rv = view.findViewById<RecyclerView>(R.id.rvPendingRequestsSheet)
        rv.layoutManager = LinearLayoutManager(this)

        var activeTabJoins = pendingJoinRequestsList.isNotEmpty() || pendingUpgradeRequestsList.isEmpty()

        val adapter = PendingRequestAdapter(
            onApprove = { member ->
                val isJoin = member.role.equals("Pending_Join", ignoreCase = true) ||
                    member.status.equals("Pending", ignoreCase = true) ||
                    member.status.equals("Pending_Join", ignoreCase = true)
                val targetRole = if (isJoin) "Viewer" else "Editor"
                val approvedMember = member.copy(role = targetRole, status = "Approved")
                firestoreHelper.addTreeMember(
                    treeMember = approvedMember,
                    onSuccess = {
                        if (isFinishing || isDestroyed) return@addTreeMember
                        firestoreHelper.addNotification(
                            treeId = tree.id,
                            userId = member.userId,
                            title = if (isJoin) "Welcome to ${tree.name}" else "Editor Access Approved",
                            message = if (isJoin) {
                                "Your request to join ${tree.name} was approved as Viewer."
                            } else {
                                "Your request to become an Editor in ${tree.name} was approved."
                            },
                            type = "role_approved",
                            targetId = tree.id
                        )
                        firestoreHelper.logSecurityEvent(
                            treeId = tree.id,
                            actorUid = authHelper.getCurrentUserId().orEmpty(),
                            actorName = currentActorName(),
                            action = if (isJoin) "Join Request Approved" else "Editor Upgrade Approved",
                            detail = "${member.userName.ifBlank { member.userEmail }} approved as $targetRole."
                        )
                        CentralTreeSynchronizer.getInstance().notifyMemberAccessChanged(tree.id, member.userId, targetRole)
                        loadMembersAndOutgoingStatus()
                        loadSecurityLogCount()
                        KinTraceAlert.show(this, "${member.userName.ifBlank { "Member" }} approved as $targetRole")
                    },
                    onFailure = { err -> KinTraceAlert.show(this, err.message ?: "Approval failed.") }
                )
            },
            onReject = { member ->
                val isJoin = member.role.equals("Pending_Join", ignoreCase = true) ||
                    member.status.equals("Pending", ignoreCase = true) ||
                    member.status.equals("Pending_Join", ignoreCase = true)
                if (isJoin) {
                    firestoreHelper.revokeTreeMemberAccess(
                        member = member,
                        treeId = tree.id,
                        onSuccess = {
                            if (isFinishing || isDestroyed) return@revokeTreeMemberAccess
                            firestoreHelper.logSecurityEvent(
                                treeId = tree.id,
                                actorUid = authHelper.getCurrentUserId().orEmpty(),
                                actorName = currentActorName(),
                                action = "Join Request Declined",
                                detail = "Declined join request from ${member.userName.ifBlank { member.userEmail }}."
                            )
                            loadMembersAndOutgoingStatus()
                            loadSecurityLogCount()
                            KinTraceAlert.show(this, "Join request declined.")
                        },
                        onFailure = { err -> KinTraceAlert.show(this, err.message ?: "Decline failed.") }
                    )
                } else {
                    val keptViewer = member.copy(status = "Approved")
                    firestoreHelper.addTreeMember(
                        treeMember = keptViewer,
                        onSuccess = {
                            if (isFinishing || isDestroyed) return@addTreeMember
                            firestoreHelper.logSecurityEvent(
                                treeId = tree.id,
                                actorUid = authHelper.getCurrentUserId().orEmpty(),
                                actorName = currentActorName(),
                                action = "Role Upgrade Declined",
                                detail = "Kept ${member.userName.ifBlank { member.userEmail }} at ${keptViewer.role}."
                            )
                            loadMembersAndOutgoingStatus()
                            loadSecurityLogCount()
                            KinTraceAlert.show(this, "Role request declined.")
                        },
                        onFailure = { err -> KinTraceAlert.show(this, err.message ?: "Decline failed.") }
                    )
                }
            }
        )
        rv.adapter = adapter

        fun refreshSheet() {
            tvJoinLabel.text = "Join Requests (${pendingJoinRequestsList.size})"
            tvUpgradeLabel.text = "Role Upgrades (${pendingUpgradeRequestsList.size})"
            dotJoin.visibility = if (pendingJoinRequestsList.isNotEmpty()) View.VISIBLE else View.GONE
            dotUpgrade.visibility = if (pendingUpgradeRequestsList.isNotEmpty()) View.VISIBLE else View.GONE

            lineJoin.visibility = if (activeTabJoins) View.VISIBLE else View.INVISIBLE
            lineUpgrade.visibility = if (!activeTabJoins) View.VISIBLE else View.INVISIBLE
            tvJoinLabel.setTextColor(ContextCompat.getColor(this, if (activeTabJoins) R.color.pillar_ink else R.color.pillar_ink_3))
            tvUpgradeLabel.setTextColor(ContextCompat.getColor(this, if (!activeTabJoins) R.color.pillar_ink else R.color.pillar_ink_3))

            val list = if (activeTabJoins) pendingJoinRequestsList else pendingUpgradeRequestsList
            adapter.submitList(list)
            layoutEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            rv.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        }

        activePendingSheetRefresh = { refreshSheet() }
        refreshSheet()

        tabJoins.setOnClickListener {
            activeTabJoins = true
            refreshSheet()
        }
        tabUpgrades.setOnClickListener {
            activeTabJoins = false
            refreshSheet()
        }
        view.findViewById<View>(R.id.btnCloseSheet).setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener { activePendingSheetRefresh = null }
        dialog.show()
    }

    private fun openViewerPreviewSheet() {
        val (dialog, view) = createStyledBottomSheet(R.layout.layout_viewer_preview_sheet)
        val tvLivingTitle = view.findViewById<TextView>(R.id.tvPreviewLivingTitle)
        val tvLivingDetails = view.findViewById<TextView>(R.id.tvPreviewLivingDetails)
        val tvDeceasedTitle = view.findViewById<TextView>(R.id.tvPreviewDeceasedTitle)
        val tvDeceasedDetails = view.findViewById<TextView>(R.id.tvPreviewDeceasedDetails)

        val hideDeceasedStatus = currentPrivacy.hideDeceasedStatus
        val hideBirthDates = currentPrivacy.hideBirthDates
        val hideNotes = currentPrivacy.hideNotes
        val protectLiving = currentPrivacy.protectLivingRelatives

        tvLivingTitle.text = if (hideDeceasedStatus) "Elena Cruz · Protected" else "Elena Cruz · Living"
        val livingParts = mutableListOf<String>()
        livingParts.add(if (protectLiving || hideBirthDates) "Birth date hidden" else "Born May 14, 1996")
        livingParts.add(if (protectLiving || hideNotes) "Notes & docs hidden" else "Lives in Cebu · Birth cert attached")
        tvLivingDetails.text = livingParts.joinToString(" · ")

        tvDeceasedTitle.text = if (hideDeceasedStatus) "Lolo Tomas Cruz · Protected" else "Lolo Tomas Cruz · Deceased"
        val deceasedDate = when {
            hideBirthDates && hideDeceasedStatus -> "Dates hidden"
            hideBirthDates -> "Birth hidden · Honored ancestor"
            hideDeceasedStatus -> "Born 1938"
            else -> "1938 – 2021"
        }
        val deceasedNote = if (hideNotes) "Notes hidden" else "Family patriarch"
        tvDeceasedDetails.text = "$deceasedDate · $deceasedNote"

        view.findViewById<View>(R.id.btnClosePreviewSheet).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun openRolePermissionsSheet(allowEdits: Boolean) {
        val (dialog, view) = createStyledBottomSheet(R.layout.layout_role_permissions_sheet)
        val cardSwitches = view.findViewById<View>(R.id.cardRoleDelegateSwitches)
        val switchDel = view.findViewById<Switch>(R.id.switchAllowEditorDelete)
        val switchExp = view.findViewById<Switch>(R.id.switchAllowViewerExport)
        val container = view.findViewById<LinearLayout>(R.id.containerRoleMatrixRows)

        fun renderMatrix() {
            container.removeAllViews()
            val delEditor = if (currentPrivacy.allowEditorDelete) "If Allowed" else "No"
            val expViewer = if (currentPrivacy.allowViewerExport) "Masked" else "No"
            val rows = listOf(
                listOf("Capability", "Owner", "Editor", "Viewer"),
                listOf("View & trace lineage", "Yes", "Yes", "Yes"),
                listOf("Add & edit profiles", "Yes", "Yes", "No"),
                listOf("Delete relatives", "Yes", delEditor, "No"),
                listOf("Merge two clans", "Yes", "No", "No"),
                listOf("Manage invite keys", "Yes", "No", "No"),
                listOf("Export PDF / Poster", "Yes", "Yes", expViewer),
                listOf("Raw CSV / GEDCOM", "Yes", "No", "No"),
                listOf("Privacy & Continuity", "Yes", "No", "No")
            )
            rows.forEachIndexed { idx, cols ->
                val rowLayout = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 18, 0, 18)
                }
                val isHeader = idx == 0
                cols.forEachIndexed { colIdx, text ->
                    val tv = TextView(this).apply {
                        this.text = text
                        textSize = if (isHeader) 10.5f else 11.5f
                        setTypeface(null, if (isHeader || colIdx == 0) Typeface.BOLD else Typeface.NORMAL)
                        val colorRes = when {
                            isHeader -> R.color.pillar_ink_3
                            colIdx == 0 -> R.color.pillar_ink
                            text == "Yes" -> R.color.pillar_sage
                            text == "No" -> R.color.pillar_ink_3
                            else -> R.color.pillar_accent
                        }
                        setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, colorRes))
                        gravity = if (colIdx == 0) Gravity.START else Gravity.CENTER
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            if (colIdx == 0) 1.7f else 0.7f
                        )
                    }
                    rowLayout.addView(tv)
                }
                container.addView(rowLayout)
                if (idx < rows.lastIndex) {
                    container.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2)
                        setBackgroundColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_border_hair))
                    })
                }
            }
        }

        if (allowEdits && effectiveRole.isOwnerOrCoOwner) {
            cardSwitches.visibility = View.VISIBLE
            switchDel.isChecked = currentPrivacy.allowEditorDelete
            switchExp.isChecked = currentPrivacy.allowViewerExport

            switchDel.setOnCheckedChangeListener { _, checked ->
                autoSavePrivacyChange(
                    updated = currentPrivacy.copy(allowEditorDelete = checked),
                    logAction = "Editor Delete Rule Changed",
                    logDetail = if (checked) "Editors allowed to delete relatives (Owner notified)." else "Deleting relatives locked to Owner-only.",
                    toastLabel = "Saved"
                )
                renderMatrix()
            }
            switchExp.setOnCheckedChangeListener { _, checked ->
                autoSavePrivacyChange(
                    updated = currentPrivacy.copy(allowViewerExport = checked),
                    logAction = "Viewer Export Rule Changed",
                    logDetail = if (checked) "Viewers allowed masked keepsake PDF/Poster export." else "Viewer keepsake export locked.",
                    toastLabel = "Saved"
                )
                renderMatrix()
            }
        } else {
            cardSwitches.visibility = View.GONE
        }

        renderMatrix()
        view.findViewById<View>(R.id.btnCloseRoleSheet).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun openContinuityAndTransferSheet() {
        val tree = currentTree ?: return
        val (dialog, view) = createStyledBottomSheet(R.layout.layout_owner_continuity_sheet)
        val tvStewardName = view.findViewById<TextView>(R.id.tvContinuityStewardName)
        val btnClear = view.findViewById<Button>(R.id.btnContinuityClearSteward)
        val container = view.findViewById<LinearLayout>(R.id.containerContinuityCandidates)
        val tvEmpty = view.findViewById<TextView>(R.id.tvContinuityEmptyHint)

        fun renderContinuity() {
            if (currentPrivacy.backupStewardUserId.isNotBlank()) {
                tvStewardName.text = "${currentPrivacy.backupStewardName.ifBlank { "Appointed Member" }} (Trusted Steward)"
                btnClear.visibility = View.VISIBLE
            } else {
                tvStewardName.text = "None chosen yet"
                btnClear.visibility = View.GONE
            }

            val candidates = approvedMembersList.filter { member ->
                TreePrivacyPolicyEngine.canManageTargetMember(effectiveRole, member, tree)
            }
            container.removeAllViews()
            if (candidates.isEmpty()) {
                container.visibility = View.GONE
                tvEmpty.visibility = View.VISIBLE
                return
            }
            container.visibility = View.VISIBLE
            tvEmpty.visibility = View.GONE

            candidates.forEachIndexed { idx, candidate ->
                val isCurrentSteward = candidate.userId == currentPrivacy.backupStewardUserId
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(36, 30, 36, 30)
                }
                val title = TextView(this).apply {
                    text = candidate.userName.ifBlank { candidate.userEmail }
                    textSize = 13.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_ink))
                }
                val sub = TextView(this).apply {
                    text = "${candidate.role} · ${candidate.userEmail}"
                    textSize = 11.5f
                    setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_ink_2))
                }
                row.addView(title)
                row.addView(sub)

                val btns = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 22, 0, 0)
                }
                val btnSteward = androidx.appcompat.widget.AppCompatButton(this).apply {
                    text = if (isCurrentSteward) "Backup Steward ✓" else "Set Backup Steward"
                    textSize = 11.5f
                    isAllCaps = false
                    stateListAnimator = null
                    setTypeface(null, Typeface.BOLD)
                    setBackgroundResource(if (isCurrentSteward) R.drawable.bg_pillar_btn_sage else R.drawable.bg_pillar_btn_secondary)
                    setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, if (isCurrentSteward) R.color.pillar_accent_fg else R.color.pillar_ink))
                    layoutParams = LinearLayout.LayoutParams(0, 96, 1f).apply { marginEnd = 16 }
                    setOnClickListener {
                        dialog.dismiss()
                        handleToggleBackupSteward(candidate)
                    }
                }
                btns.addView(btnSteward)

                if (effectiveRole == EffectiveTreeRole.OWNER) {
                    val btnTransfer = androidx.appcompat.widget.AppCompatButton(this).apply {
                        text = "Transfer Ownership"
                        textSize = 11.5f
                        isAllCaps = false
                        stateListAnimator = null
                        setTypeface(null, Typeface.BOLD)
                        setBackgroundResource(R.drawable.bg_pillar_btn_primary)
                        setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_accent_fg))
                        layoutParams = LinearLayout.LayoutParams(0, 96, 1f)
                        setOnClickListener {
                            handleTransferOwnership(candidate) { dialog.dismiss() }
                        }
                    }
                    btns.addView(btnTransfer)
                }

                row.addView(btns)
                container.addView(row)
                if (idx < candidates.lastIndex) {
                    container.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2)
                        setBackgroundColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_border_hair))
                    })
                }
            }
        }

        renderContinuity()

        btnClear.setOnClickListener {
            val stewardDummy = TreeMember(userId = currentPrivacy.backupStewardUserId, userName = currentPrivacy.backupStewardName)
            dialog.dismiss()
            handleToggleBackupSteward(stewardDummy)
        }
        view.findViewById<View>(R.id.btnCloseContinuitySheet).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun openSecurityLogSheet() {
        val tree = currentTree ?: return
        val (dialog, view) = createStyledBottomSheet(R.layout.layout_security_log_sheet)
        val container = view.findViewById<LinearLayout>(R.id.containerSecurityLogItems)
        view.findViewById<View>(R.id.btnCloseSecurityLogSheet).setOnClickListener { dialog.dismiss() }

        val loadingTv = TextView(this).apply {
            text = "Loading recent security events..."
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_ink_2))
            setPadding(8, 24, 8, 24)
        }
        container.addView(loadingTv)

        firestoreHelper.getSecurityLogs(
            treeId = tree.id,
            limitCount = 40L,
            onSuccess = { logs ->
                if (isFinishing || isDestroyed) return@getSecurityLogs
                container.removeAllViews()
                if (logs.isEmpty()) {
                    container.addView(TextView(this).apply {
                        text = "No security changes recorded yet for ${tree.name}."
                        textSize = 12.5f
                        setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_ink_2))
                        setPadding(8, 24, 8, 24)
                    })
                    return@getSecurityLogs
                }
                val df = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_pillar_card_18)
                }
                logs.forEachIndexed { idx, entry ->
                    val item = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(36, 28, 36, 28)
                    }
                    val top = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    top.addView(TextView(this).apply {
                        text = entry.action
                        textSize = 13f
                        setTypeface(null, Typeface.BOLD)
                        val cRes = when (entry.severity) {
                            "urgent" -> R.color.folio_danger
                            "warn" -> R.color.pillar_accent
                            else -> R.color.pillar_ink
                        }
                        setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, cRes))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    top.addView(TextView(this).apply {
                        text = df.format(Date(entry.timestamp))
                        textSize = 11f
                        setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_ink_3))
                    })
                    item.addView(top)
                    item.addView(TextView(this).apply {
                        text = "${entry.detail} · By ${entry.actorName}"
                        textSize = 11.5f
                        setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_ink_2))
                        setPadding(0, 8, 0, 0)
                    })
                    card.addView(item)
                    if (idx < logs.lastIndex) {
                        card.addView(View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2)
                            setBackgroundColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_border_hair))
                        })
                    }
                }
                container.addView(card)
            },
            onFailure = {
                container.removeAllViews()
                container.addView(TextView(this).apply {
                    text = "Could not load security log."
                    textSize = 12.5f
                    setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.folio_danger))
                    setPadding(8, 24, 8, 24)
                })
            }
        )
        dialog.show()
    }

    private fun loadSecurityLogCount() {
        val id = currentTree?.id ?: treeId
        if (id.isBlank()) return
        firestoreHelper.getSecurityLogs(
            treeId = id,
            limitCount = 40L,
            onSuccess = { logs ->
                if (!isFinishing && !isDestroyed) {
                    tvSecurityLogRowSub.text = if (logs.isEmpty()) {
                        "No recent changes recorded yet"
                    } else {
                        "${logs.size} recent events · Last: ${logs.first().action}"
                    }
                }
            },
            onFailure = {}
        )
    }

    // ════════════════════════════════════════════════════════════════════════
    // TAILORED NON-OWNER VIEWS (BACKUP STEWARD / EDITOR / VIEWER / APPLICANT)
    // ════════════════════════════════════════════════════════════════════════

    private fun renderNonOwnerState(uid: String, role: EffectiveTreeRole) {
        val tree = currentTree ?: return
        layoutOwnerView.visibility = View.GONE
        layoutNonOwnerView.visibility = View.VISIBLE
        layoutApplicantPendingJoin.visibility = View.GONE

        when (role) {
            EffectiveTreeRole.BACKUP_STEWARD -> {
                tvNonOwnerRoleTitle.text = "Backup Steward · Editor"
                tvNonOwnerRoleMeta.text = "${tree.name} · Trusted account recovery"
                tvNonOwnerRoleDesc.text =
                    "You can add and edit family profiles in ${tree.name}. Because the owner appointed you Backup Steward, you can also request lost-owner recovery if needed."
                btnGateSendLeafRequest.visibility = View.GONE
                layoutNonOwnerViewerPreview.visibility = View.GONE
                layoutStewardRecoveryCard.visibility = View.VISIBLE
                bindBackupStewardRecoveryUi(tree, uid)
            }
            EffectiveTreeRole.EDITOR -> {
                tvNonOwnerRoleTitle.text = "Editor Access"
                tvNonOwnerRoleMeta.text = "${tree.name} · Family contributor"
                tvNonOwnerRoleDesc.text =
                    "You can add and edit relatives across ${tree.name}. Invite keys, branch merging, raw backups, deleting rules, and privacy controls belong strictly to the Tree Owner."
                btnGateSendLeafRequest.visibility = View.GONE
                layoutStewardRecoveryCard.visibility = View.GONE
                layoutNonOwnerViewerPreview.visibility = View.GONE
            }
            else -> {
                tvNonOwnerRoleTitle.text = "Viewer · Read-Only"
                tvNonOwnerRoleMeta.text = "${tree.name} · Protected browsing"
                tvNonOwnerRoleDesc.text =
                    "You can explore approved lineage inside ${tree.name}. Ask the owner for Editor access if you want to help add or update family members."
                layoutStewardRecoveryCard.visibility = View.GONE
                layoutNonOwnerViewerPreview.visibility = View.VISIBLE

                val hiddenCount = listOf(
                    currentPrivacy.protectLivingRelatives,
                    currentPrivacy.hideBirthDates,
                    currentPrivacy.hideNotes,
                    currentPrivacy.hideDeceasedStatus
                ).count { it }
                tvNonOwnerPrivacySummary.text = "$hiddenCount privacy shield rule(s) active in ${tree.name}"

                val alreadyRequested = currentMembership?.status.equals("Role_Upgrade_Pending", ignoreCase = true)
                btnGateSendLeafRequest.visibility = View.VISIBLE
                if (alreadyRequested) {
                    btnGateSendLeafRequest.text = "Editor Request Pending"
                    btnGateSendLeafRequest.isEnabled = false
                    btnGateSendLeafRequest.alpha = 0.65f
                } else {
                    btnGateSendLeafRequest.text = "Request Editor Access"
                    btnGateSendLeafRequest.isEnabled = true
                    btnGateSendLeafRequest.alpha = 1f
                    btnGateSendLeafRequest.setOnClickListener {
                        btnGateSendLeafRequest.isEnabled = false
                        firestoreHelper.sendRoleUpgradeRequestToOwner(
                            treeId = tree.id,
                            treeName = tree.name,
                            ownerId = tree.ownerId,
                            requesterId = uid,
                            requesterName = currentActorName(),
                            currentRole = "Viewer",
                            requestedRole = "Editor",
                            featureName = "Add & edit relatives",
                            requesterEmail = authHelper.getCurrentUser()?.email.orEmpty()
                        ) { ok ->
                            runOnUiThread {
                                if (isFinishing || isDestroyed) return@runOnUiThread
                                if (ok) {
                                    btnGateSendLeafRequest.text = "Editor Request Sent"
                                    KinTraceAlert.show(this, "Sent Editor access request to the owner.")
                                } else {
                                    btnGateSendLeafRequest.isEnabled = true
                                    KinTraceAlert.show(this, "Could not send request. Please try again.")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun bindBackupStewardRecoveryUi(tree: FamilyTree, stewardUid: String) {
        val active = TreePrivacyPolicyEngine.isRecoveryActive(currentPrivacy)
        val ready = TreePrivacyPolicyEngine.isRecoveryReadyToComplete(currentPrivacy)
        val daysLeft = TreePrivacyPolicyEngine.calculateRemainingRecoveryDays(currentPrivacy)

        if (!active) {
            tvStewardRecoveryStatusTitle.text = "Start Lost-Owner Recovery"
            tvStewardRecoveryStatusDesc.text =
                "Use this ONLY if the owner lost access or passed away. A 7-day warning countdown starts immediately, giving the owner 7 days to cancel with their 4-digit PIN."
            btnRequestStewardshipRecovery.text = "Request Stewardship Recovery (7-Day Wait)"
            btnRequestStewardshipRecovery.isEnabled = true
            btnRequestStewardshipRecovery.setOnClickListener {
                KinTraceModalDialog.Builder(this)
                    .setTitle("Start 7-Day Stewardship Recovery?")
                    .setMessage("This will immediately alert the owner of ${tree.name}. If they do not cancel with their Security PIN within 7 days, you can complete the handover.")
                    .setPositiveButton("Start 7-Day Countdown") { _, _ ->
                        firestoreHelper.requestStewardshipRecovery(
                            tree = tree,
                            privacy = currentPrivacy,
                            requesterUid = stewardUid,
                            requesterName = currentActorName(),
                            onSuccess = { updated ->
                                if (isFinishing || isDestroyed) return@requestStewardshipRecovery
                                currentPrivacy = updated
                                bindBackupStewardRecoveryUi(tree, stewardUid)
                                KinTraceAlert.show(this, "7-day safety countdown started.")
                            },
                            onFailure = { err -> KinTraceAlert.show(this, err.message ?: "Failed to start recovery.") }
                        )
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        } else if (!ready) {
            tvStewardRecoveryStatusTitle.text = "Safety Countdown Active · $daysLeft Day(s) Left"
            tvStewardRecoveryStatusDesc.text =
                "The owner was notified. Stewardship transfer unlocks automatically when the 7-day waiting window ends."
            btnRequestStewardshipRecovery.text = "Waiting Period Active ($daysLeft d left)"
            btnRequestStewardshipRecovery.isEnabled = false
        } else {
            tvStewardRecoveryStatusTitle.text = "7-Day Safety Window Complete"
            tvStewardRecoveryStatusDesc.text =
                "No cancellation PIN was entered during the 7-day countdown. You can now claim primary ownership of ${tree.name}."
            btnRequestStewardshipRecovery.text = "Complete Stewardship Handover"
            btnRequestStewardshipRecovery.isEnabled = true
            btnRequestStewardshipRecovery.setOnClickListener {
                firestoreHelper.completeStewardshipRecoveryIfElapsed(
                    tree = tree,
                    privacy = currentPrivacy,
                    stewardUid = stewardUid,
                    stewardName = currentActorName(),
                    onSuccess = {
                        if (isFinishing || isDestroyed) return@completeStewardshipRecoveryIfElapsed
                        KinTraceAlert.show(this, "You are now primary Owner of ${tree.name}.")
                        loadInitialFailClosed()
                    },
                    onFailure = { err -> KinTraceAlert.show(this, err.message ?: "Could not complete handover.") }
                )
            }
        }
    }

    private fun openReportLostOwnerAdminDialog() {
        val tree = currentTree ?: return
        val uid = authHelper.getCurrentUserId().orEmpty()
        val email = authHelper.getCurrentUser()?.email.orEmpty()

        val reasonInput = EditText(this).apply {
            hint = "Explain what happened (e.g. owner phone stolen / email locked)"
            setTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_ink))
            setHintTextColor(ContextCompat.getColor(this@PrivacyControlsActivity, R.color.pillar_ink_3))
            minLines = 2
            setPadding(36, 28, 36, 28)
        }
        KinTraceModalDialog.Builder(this)
            .setTitle("Report Lost or Hacked Owner")
            .setMessage("If neither the Owner nor Backup Steward can unlock ${tree.name}, send an account-recovery ticket to the System Admin Portal for review.")
            .setView(reasonInput)
            .setPositiveButton("Submit Ticket") { _, _ ->
                val reason = reasonInput.text?.toString()?.trim().orEmpty()
                if (reason.length < 8) {
                    KinTraceAlert.show(this, "Please explain briefly why recovery is needed.")
                    return@setPositiveButton
                }
                firestoreHelper.submitLostOwnerAdminTicket(
                    ticket = OwnershipRecoveryTicket(
                        treeId = tree.id,
                        treeName = tree.name,
                        requesterUid = uid,
                        requesterName = currentActorName(),
                        requesterEmail = email,
                        reason = reason
                    ),
                    onSuccess = {
                        if (!isFinishing && !isDestroyed) {
                            KinTraceAlert.show(this, "Submitted recovery ticket to System Admin Portal.")
                        }
                    },
                    onFailure = { err ->
                        if (!isFinishing && !isDestroyed) {
                            KinTraceAlert.show(this, err.message ?: "Could not submit ticket.")
                        }
                    }
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showApplicantPendingJoinState() {
        layoutPrivacyLoading.visibility = View.GONE
        layoutOwnerView.visibility = View.GONE
        layoutNonOwnerView.visibility = View.GONE
        layoutApplicantPendingJoin.visibility = View.VISIBLE

        val treeTitle = currentTree?.name?.ifBlank { "Family Tree" } ?: "Family Tree"
        tvPrivacyPendingTreeTitle.text = "Waiting for Approval · $treeTitle"
        tvPrivacyPendingMessage.text =
            "Your request to join $treeTitle is waiting for the Tree Owner to review. You will unlock the tree automatically once approved."

        btnPrivacyWithdrawJoinRequest.setOnClickListener {
            val member = currentMembership ?: return@setOnClickListener
            firestoreHelper.revokeTreeMemberAccess(
                member = member,
                treeId = treeId,
                onSuccess = {
                    if (isFinishing || isDestroyed) return@revokeTreeMemberAccess
                    KinTraceAlert.show(this, "Join request withdrawn.")
                    navigateHomeCleanly()
                },
                onFailure = { err ->
                    if (!isFinishing && !isDestroyed) {
                        KinTraceAlert.show(this, err.message ?: "Could not withdraw request.")
                    }
                }
            )
        }
    }

    private fun showFailClosedGate(message: String) {
        layoutPrivacyLoading.visibility = View.GONE
        layoutOwnerView.visibility = View.GONE
        layoutApplicantPendingJoin.visibility = View.GONE
        layoutNonOwnerView.visibility = View.VISIBLE

        tvNonOwnerRoleTitle.text = "Access Unavailable"
        tvNonOwnerRoleMeta.text = currentTree?.name ?: "Privacy & Access"
        tvNonOwnerRoleDesc.text = message
        btnGateSendLeafRequest.visibility = View.GONE
        layoutStewardRecoveryCard.visibility = View.GONE
        layoutNonOwnerViewerPreview.visibility = View.GONE
        rowNonOwnerRoleMatrix.visibility = View.GONE
        rowReportLostOwnerAdmin.visibility = View.GONE
    }

    private fun showTermsCovenantDialog() {
        KinTraceModalDialog.Builder(this)
            .setTitle("Clan Stewardship & RA 10173 Covenant")
            .setMessage(
                "Family records include sensitive personal details protected under the Philippine Data Privacy Act (RA 10173).\n\n" +
                    "1. Owners control invite keys, privacy rules, branch merges, and raw backups.\n" +
                    "2. Living relatives' birth dates, notes, and documents remain shielded for read-only Viewers by default.\n" +
                    "3. Backup Stewards provide a safe 7-day emergency handover path that only the Owner's 4-digit PIN can cancel."
            )
            .setPositiveButton("Close", null)
            .show()
    }

    private fun navigateHomeCleanly() {
        val intent = Intent(this, HomeActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        startActivity(intent)
        finish()
    }

    private fun currentActorName(): String {
        return currentUserProfile?.standardDisplayName?.takeIf { it.isNotBlank() }
            ?: authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() }
            ?: authHelper.getCurrentUser()?.email?.substringBefore("@")
            ?: "Owner"
    }
}
