package com.example.btproject2.ui.activities

import com.example.btproject2.utils.KinTraceAlert

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.ActivityRecord
import com.example.btproject2.models.Person
import com.example.btproject2.models.UserProfile
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.TreePreferences
import com.example.btproject2.sync.CentralTreeSynchronizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import com.example.btproject2.utils.ThemePreferences
import com.example.btproject2.ui.dialogs.WelcomeStoryDialogFragment
import com.example.btproject2.ui.dialogs.ClanProfileBottomSheet
import com.example.btproject2.ui.dialogs.FamilyTreeSwitcherBottomSheet
import com.example.btproject2.utils.OnboardingPreferences
import com.example.btproject2.models.UserOnboardingState
import android.widget.ProgressBar
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged

class HomeActivity : AppCompatActivity() {

    companion object {
        private var isRecreatingFromEmptyStateThemeSwitch: Boolean = false
        private var pendingCornerDockMorph: Boolean = false
        private var pendingCornerButtonPop: Boolean = false
        private var pendingThemeWaveMode: String = ThemePreferences.THEME_DARK
        private var justCompletedThemeMorphInSession: Boolean = false
        private var isPlayingThemeMorphAnimation: Boolean = false
        private var lastSessionUserId: String = ""

        fun resetThemeSessionFlags() {
            isRecreatingFromEmptyStateThemeSwitch = false
            pendingCornerDockMorph = false
            pendingCornerButtonPop = false
            justCompletedThemeMorphInSession = false
            isPlayingThemeMorphAnimation = false
        }
    }

    private var isFirstResumeAfterCreate: Boolean = true
    private val activeThemeOnboardingAnimators = mutableListOf<android.animation.ValueAnimator>()

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()
    private var treeId: String = ""
    private var currentActiveTreeRole: String = "Viewer"
    private var currentTreePrivacy: com.example.btproject2.models.PrivacySettings =
        com.example.btproject2.models.PrivacySettings(protectLivingRelatives = true)
    private var currentEffectiveRole: com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole =
        com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
    private var latestLoadedPersons: List<Person> = emptyList()
    private var userOwnedTrees: List<FamilyTree> = emptyList()
    private var userPendingTrees: List<FamilyTree> = emptyList()
    private val recentlyDeletedIds = mutableSetOf<String>()

    private lateinit var tvUserName: TextView
    private lateinit var tvProfileInitial: TextView
    private var ivHomeProfilePhoto: ImageView? = null
    private lateinit var layoutStatsHeader: View
    private lateinit var layoutEmptyState: LinearLayout
    private lateinit var layoutPopulatedState: LinearLayout

    private val memberDetailLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val deletedId = result.data?.getStringExtra("deletedPersonId")
            if (!deletedId.isNullOrEmpty()) {
                recentlyDeletedIds.add(deletedId)
                resolveAndLoadTree()
                val deletedName = result.data?.getStringExtra(
                    com.example.btproject2.utils.MemberDeleteUndoHelper.EXTRA_DELETED_PERSON_NAME
                ).orEmpty()
                com.example.btproject2.utils.MemberDeleteUndoHelper.showUndoDeleteBar(
                    activity = this,
                    personId = deletedId,
                    personName = deletedName,
                    firestoreHelper = firestoreHelper,
                    onRestored = {
                        recentlyDeletedIds.remove(deletedId)
                        resolveAndLoadTree()
                    }
                )
            }
        }
    }
    private lateinit var btnEmptyCreateTree: View
    private lateinit var btnEmptyJoinTree: View
    private lateinit var btnEmptyAddMember: View
    private lateinit var cardInsightsBanner: LinearLayout
    private lateinit var tvInsightsBannerSub: TextView
    private lateinit var containerRecentItems: LinearLayout
    private lateinit var tvNoRecentActivity: TextView
    private lateinit var viewNotifBadge: View

    private val reloadDebounceHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val reloadTreeRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            resolveAndLoadTree()
        }
    }

    private fun debounceReloadTree(delayMs: Long = 300L) {
        reloadDebounceHandler.removeCallbacks(reloadTreeRunnable)
        reloadDebounceHandler.postDelayed(reloadTreeRunnable, delayMs)
    }

    private val homeSyncListener = object : com.example.btproject2.sync.SyncEventListener {
        override val subscriberKey: String = "HomeActivity@${System.identityHashCode(this)}"
        override val screenType: com.example.btproject2.sync.AffectedScreen = com.example.btproject2.sync.AffectedScreen.HOME_OVERVIEW
        override val interestedTreeId: String? = null

        override fun onSyncEvent(event: com.example.btproject2.sync.TreeSyncEvent) {
            if (event.changeType == com.example.btproject2.sync.SyncChangeType.ACTIVE_TREE_SWITCHED) {
                if (event.treeId.isNotBlank() && event.treeId != treeId) {
                    runOnUiThread {
                        treeId = event.treeId
                        resolveAndLoadTree()
                        refreshQuestHudUi()
                    }
                    return
                }
            }
            if (event.changeType == com.example.btproject2.sync.SyncChangeType.TREE_RENAMED) {
                if (event.treeId == treeId) {
                    val renamed = event.relationshipChange?.newValue
                    runOnUiThread {
                        if (!renamed.isNullOrBlank()) {
                            findViewById<TextView?>(R.id.tvTreeTitle)?.text = renamed
                        }
                        debounceReloadTree()
                    }
                    return
                }
            }
            if (event.changeType == com.example.btproject2.sync.SyncChangeType.TREE_DELETED) {
                if (event.treeId == treeId) {
                    runOnUiThread {
                        treeId = ""
                        resolveAndLoadTree()
                    }
                    return
                }
            }
            if (event.changeType == com.example.btproject2.sync.SyncChangeType.MOMENT_CHANGED) {
                if (event.treeId == treeId) {
                    runOnUiThread { updateHomeMomentsCard() }
                }
                return
            }
            // Only reload if the event belongs to this activity's active tree or is global
            if (event.treeId.isNotEmpty() && treeId.isNotEmpty() && event.treeId != treeId) {
                return
            }
            runOnUiThread {
                debounceReloadTree()
                refreshQuestHudUi()
            }
        }

        override fun onConflictDetected(
            conflict: com.example.btproject2.sync.SyncConflictEvent,
            resolver: (com.example.btproject2.sync.ConflictChoice) -> Unit
        ) {
            resolver(com.example.btproject2.sync.ConflictChoice.REFRESH)
        }
    }

    private var announcementListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var liveNotificationsListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var liveMembershipsListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var liveMomentsListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var latestTreeMoments: List<com.example.btproject2.models.FamilyMoment> = emptyList()
    private val momentsThumbExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val alertedJoinRequestNotifIds = mutableSetOf<String>()
    private val alertedMergeNotifIds = mutableSetOf<String>()
    private var hadPendingMembershipInSession = false
    private var currentAnnouncement: com.example.btproject2.models.SystemAnnouncement? = null
    private var isBannerDismissedSession = false

    private val networkListener: (com.example.btproject2.utils.NetworkStateMonitor.NetworkState) -> Unit = { state ->
        com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.updateNetworkState(
            activity = this,
            state = state,
            onRetryClicked = { resolveAndLoadTree() }
        )
    }

    private val accessGuard = com.example.btproject2.sync.ActiveTreeAccessGuard()

    private fun attachHomeAccessGuard(targetTreeId: String) {
        if (targetTreeId.isBlank()) {
            accessGuard.detach()
            return
        }
        accessGuard.attach(
            activity = this,
            treeId = targetTreeId,
            onEvicted = {
                if (!isFinishing && !isDestroyed) {
                    val uid = authHelper.getCurrentUserId().orEmpty()
                    val fallback = TreePreferences.getRememberedTreesForUser(this, uid)
                        .firstOrNull { it.id.isNotBlank() && it.id != targetTreeId }
                    if (fallback != null) {
                        treeId = fallback.id
                        TreePreferences.setActiveTree(this, fallback.id, fallback.name, uid)
                        loadStatsForTree(fallback.id)
                    } else {
                        treeId = ""
                        showNoTreeEmptyState()
                    }
                }
            },
            onRoleOrPrivacyUpdated = {
                if (!isFinishing && !isDestroyed && this.treeId == targetTreeId) {
                    loadStatsForTree(targetTreeId)
                }
            }
        )
    }

    override fun onStart() {
        super.onStart()
        com.example.btproject2.sync.CentralTreeSynchronizer.getInstance().registerListener(homeSyncListener)
        val activePrefId = TreePreferences.getActiveTreeId(this).ifBlank { treeId }
        attachHomeAccessGuard(activePrefId)
        announcementListener?.remove()
        announcementListener = firestoreHelper.listenToActiveSystemAnnouncement { announcement ->
            currentAnnouncement = announcement
            runOnUiThread {
                updateMaintenanceBannerUi(announcement)
                refreshNotificationBadge()
            }
        }
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isNotBlank()) {
            liveNotificationsListener?.remove()
            liveNotificationsListener = firestoreHelper.listenToUserNotifications(uid) { notifs ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val hasUnread = notifs.any { !it.isRead }
                    if (hasUnread) {
                        viewNotifBadge.visibility = View.VISIBLE
                    } else {
                        refreshNotificationBadge()
                    }
                    // Alert Tree Owner if a fresh unread join request just arrived
                    val recentJoinNotif = notifs.firstOrNull {
                        !it.isRead &&
                            (it.type.equals("join_request", ignoreCase = true) ||
                                it.title.contains("Join Request Pending Approval", ignoreCase = true)) &&
                            (System.currentTimeMillis() - it.timestamp < 20_000L)
                    }
                    if (recentJoinNotif != null && alertedJoinRequestNotifIds.add(recentJoinNotif.id)) {
                        KinTraceAlert.show(this, "🔑 New join request received! Tap Notifications to review in Privacy & Access.")
                    }

                    // Trigger real Android top-bar / lock-screen security notification for unread Security Alerts
                    val recentSecurityNotif = notifs.firstOrNull {
                        !it.isRead &&
                            it.type.equals(com.example.btproject2.utils.NotificationHelper.CATEGORY_SECURITY, ignoreCase = true) &&
                            (it.title.contains("30-Day Recovery", ignoreCase = true) ||
                                it.title.contains("Security PIN Reset", ignoreCase = true)) &&
                            (System.currentTimeMillis() - it.timestamp < 5 * 60_000L)
                    }
                    if (recentSecurityNotif != null) {
                        val openRecovery = recentSecurityNotif.title.contains("Moved to 30-Day Recovery", ignoreCase = true)
                        com.example.btproject2.services.SecurityAlertNotificationManager.showSecurityAlert(
                            context = this,
                            alertId = recentSecurityNotif.id,
                            title = com.example.btproject2.utils.NotificationHelper.sanitizeNotificationTitle(recentSecurityNotif.title),
                            body = recentSecurityNotif.message,
                            openRecoveryVault = openRecovery,
                            treeId = recentSecurityNotif.treeId
                        )
                    }

                    // Live Clan Merge Request updates (Approved, Declined, Incoming) -> top-bar notification + 1-tap in-app banner
                    val recentMergeNotif = notifs.firstOrNull {
                        !it.isRead &&
                            it.type.equals("CLAN_MERGE_REQUEST", ignoreCase = true) &&
                            (System.currentTimeMillis() - it.timestamp in 0L..(5 * 60_000L))
                    }
                    if (recentMergeNotif != null) {
                        val cleanTitle = com.example.btproject2.utils.NotificationHelper.sanitizeNotificationTitle(recentMergeNotif.title)
                        val mergeStatus = when {
                            cleanTitle.contains("Approved", ignoreCase = true) -> "APPROVED"
                            cleanTitle.contains("Declined", ignoreCase = true) -> "DECLINED"
                            else -> "INCOMING"
                        }
                        com.example.btproject2.services.SecurityAlertNotificationManager.showMergeRequestAlert(
                            context = this,
                            alertId = recentMergeNotif.id,
                            title = cleanTitle,
                            body = recentMergeNotif.message,
                            requestId = recentMergeNotif.targetId,
                            status = mergeStatus,
                            treeId = recentMergeNotif.treeId
                        )
                        if (alertedMergeNotifIds.add(recentMergeNotif.id)) {
                            val actionLabel = when (mergeStatus) {
                                "APPROVED" -> "Set Bridge ▸"
                                "DECLINED" -> "View"
                                else -> "Review ▸"
                            }
                            KinTraceAlert.mergeUpdate(
                                context = this,
                                title = cleanTitle,
                                message = recentMergeNotif.message,
                                isDanger = mergeStatus == "DECLINED",
                                actionText = actionLabel
                            ) {
                                firestoreHelper.markNotificationAsRead(recentMergeNotif.id)
                                val jumpIntent = Intent(this, MergeBranchesActivity::class.java).apply {
                                    if (treeId.isNotBlank()) putExtra("TREE_ID", treeId)
                                    when (mergeStatus) {
                                        "APPROVED" -> putExtra(MergeBranchesActivity.EXTRA_APPROVED_MERGE_REQUEST_ID, recentMergeNotif.targetId)
                                        "DECLINED" -> putExtra(MergeBranchesActivity.EXTRA_OPEN_REQUESTS_TAB, 1)
                                        else -> putExtra(MergeBranchesActivity.EXTRA_OPEN_REQUESTS_TAB, 0)
                                    }
                                }
                                startActivity(jumpIntent)
                            }
                        }
                    }
                }
            }

            liveMembershipsListener?.remove()
            liveMembershipsListener = firestoreHelper.listenToUserMemberships(uid) { memberships ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val pendingList = memberships.filter {
                        it.status.equals("Pending", ignoreCase = true) ||
                            it.status.equals("Pending_Join", ignoreCase = true) ||
                            it.role.equals("Pending_Join", ignoreCase = true)
                    }
                    val hasPending = pendingList.isNotEmpty()
                    val hasApproved = memberships.any { it.status.equals("Approved", ignoreCase = true) }

                    if (pendingList.isEmpty()) {
                        userPendingTrees = emptyList()
                    } else {
                        val pendingTreeIds = pendingList.map { it.treeId }.filter { it.isNotBlank() }.distinct()
                        val resolvedPendingTrees = java.util.Collections.synchronizedList(mutableListOf<FamilyTree>())
                        val remaining = java.util.concurrent.atomic.AtomicInteger(pendingTreeIds.size)
                        for (pTreeId in pendingTreeIds) {
                            firestoreHelper.getTree(pTreeId,
                                onSuccess = { t ->
                                    if (t != null) resolvedPendingTrees.add(t)
                                    if (remaining.decrementAndGet() == 0) {
                                        userPendingTrees = resolvedPendingTrees.toList()
                                    }
                                },
                                onFailure = {
                                    if (remaining.decrementAndGet() == 0) {
                                        userPendingTrees = resolvedPendingTrees.toList()
                                    }
                                }
                            )
                        }
                    }

                    if (hasPending) {
                        hadPendingMembershipInSession = true
                    } else if (hadPendingMembershipInSession && hasApproved) {
                        hadPendingMembershipInSession = false
                        KinTraceAlert.show(this, "🎉 Your join request was accepted! Updating family trees...")
                        resolveAndLoadTree()
                    }

                    // Real-time eviction check: if the user is currently viewing a non-owned tree and their membership was removed
                    val activeTreeObj = userOwnedTrees.firstOrNull { it.id == treeId }
                    if (treeId.isNotBlank() && activeTreeObj != null && activeTreeObj.ownerId.isNotBlank() && activeTreeObj.ownerId != uid && !activeTreeObj.coOwnerIds.contains(uid)) {
                        val stillApprovedInActiveTree = memberships.any {
                            it.treeId == treeId &&
                                (it.status.equals("Approved", ignoreCase = true) ||
                                    it.status.equals("Role_Upgrade_Pending", ignoreCase = true))
                        }
                        if (!stillApprovedInActiveTree) {
                            val removedTreeName = activeTreeObj.name.ifBlank { "Family Tree" }
                            userOwnedTrees = userOwnedTrees.filter { it.id != treeId }
                            TreePreferences.saveUserTreesList(this, uid, userOwnedTrees)
                            val fallbackTree = userOwnedTrees.firstOrNull()
                            if (fallbackTree != null) {
                                this.treeId = fallbackTree.id
                                TreePreferences.setActiveTree(this, fallbackTree.id, fallbackTree.name, uid)
                            } else {
                                this.treeId = ""
                                TreePreferences.clear(this)
                                TreePreferences.clearUserRememberedTree(this, uid)
                            }
                            KinTraceAlert.show(this, "🚫 Your access to \"$removedTreeName\" was removed by the tree owner.")
                            resolveAndLoadTree()
                        }
                    }
                }
            }
        }
        com.example.btproject2.utils.NetworkStateMonitor.startMonitoring(this)
        com.example.btproject2.utils.NetworkStateMonitor.addListener(networkListener)
    }

    override fun onDestroy() {
        super.onDestroy()
        reloadDebounceHandler.removeCallbacks(reloadTreeRunnable)
        com.example.btproject2.sync.CentralTreeSynchronizer.getInstance().unregisterListener(homeSyncListener)
        announcementListener?.remove()
        announcementListener = null
        liveNotificationsListener?.remove()
        liveNotificationsListener = null
        liveMembershipsListener?.remove()
        liveMembershipsListener = null
        liveMomentsListener?.remove()
        liveMomentsListener = null
        momentsThumbExecutor.shutdownNow()
        com.example.btproject2.utils.NetworkStateMonitor.removeListener(networkListener)
        stopThemeOnboardingLoopAnimators()
        findViewById<View?>(R.id.layoutHomeShimmer)?.let { com.example.btproject2.utils.KinTraceShimmerHelper.stopShimmer(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val activeUser = authHelper.getCurrentUser()
        val isAdmin = com.example.btproject2.models.DemoAccountRepository.isAdminEmail(activeUser?.email)
        if (isAdmin) {
            startActivity(Intent(this, AdminPortalActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_home)
        com.example.btproject2.utils.ThemeTransitionController.consumePendingGustIfAny(this)

        com.example.btproject2.sync.MergedClanAutoSyncCoordinator.getInstance()
            .attachToSynchronizer(com.example.btproject2.sync.CentralTreeSynchronizer.getInstance())

        window.decorView.post {
            com.example.btproject2.utils.InAppUpdateManager.syncCurrentReleaseToFirestore {
                if (!isFinishing && !isDestroyed) {
                    com.example.btproject2.utils.InAppUpdateManager.checkForUpdates(this@HomeActivity, onNoUpdate = {
                        if (!isFinishing && !isDestroyed) {
                            com.example.btproject2.utils.InAppUpdateManager.checkAndShowPostUpdateWhatsNew(this@HomeActivity)
                        }
                    })
                }
            }
        }

        val tvGreeting = findViewById<TextView>(R.id.tvGreeting)
        if (com.example.btproject2.models.DemoAccountRepository.isNewUserPreviewEmail(authHelper.getCurrentUser()?.email) &&
            !isRecreatingFromEmptyStateThemeSwitch && !pendingCornerDockMorph && !pendingCornerButtonPop && !justCompletedThemeMorphInSession && !isPlayingThemeMorphAnimation
        ) {
            OnboardingPreferences.setHasChosenInitialTheme(this, false)
            OnboardingPreferences.setHasSeenWelcomeStory(this, false)
        }
        tvUserName = findViewById(R.id.tvUserName)
        tvProfileInitial = findViewById(R.id.tvProfileInitial)
        ivHomeProfilePhoto = findViewById(R.id.ivHomeProfilePhoto)
        val tvMemberCount = findViewById<TextView>(R.id.tvMemberCount)
        val tvBranchCount = findViewById<TextView>(R.id.tvBranchCount)
        val tvRecentCount = findViewById<TextView>(R.id.tvRecentCount)

        val serifBold = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD)
        com.example.btproject2.utils.AdaptiveLayoutHelper.applySerifHeading(
            tvProfileInitial,
            findViewById(R.id.tvGenerationCountLarge),
            findViewById(R.id.tvGenerationWordHero),
            findViewById(R.id.tvStorybookCardTitle)
        )

        layoutStatsHeader = findViewById(R.id.layoutStatsHeader)
        layoutEmptyState = findViewById(R.id.layoutEmptyState)
        layoutPopulatedState = findViewById(R.id.layoutPopulatedState)
        btnEmptyCreateTree = findViewById(R.id.btnEmptyCreateTree)
        btnEmptyJoinTree = findViewById(R.id.btnEmptyJoinTree)
        btnEmptyAddMember = findViewById(R.id.btnEmptyAddMember)
        cardInsightsBanner = findViewById(R.id.cardInsightsBanner)
        tvInsightsBannerSub = findViewById(R.id.tvInsightsBannerSub)
        containerRecentItems = findViewById(R.id.containerRecentItems)
        tvNoRecentActivity = findViewById(R.id.tvNoRecentActivity)
        viewNotifBadge = findViewById(R.id.viewNotifBadge)

        val tvHeaderDate = findViewById<TextView?>(R.id.tvHeaderDate)
        tvHeaderDate?.text = SimpleDateFormat("EEEE · MMM d", Locale.getDefault()).format(Date()).uppercase()

        // Responsive Adaptive Screen Layout
        val homeScrollContent = findViewById<View?>(R.id.layoutHomeScrollContent)
        com.example.btproject2.utils.AdaptiveLayoutHelper.applyMaxContentWidth(homeScrollContent)
        com.example.btproject2.utils.AdaptiveLayoutHelper.adaptDashboardGrid(
            findViewById(R.id.layoutHomeResponsiveGrid),
            layoutStatsHeader,
            layoutPopulatedState
        )
        com.example.btproject2.utils.AdaptiveLayoutHelper.applySafeSystemBarInsets(
            homeScrollContent,
            findViewById(R.id.containerFloatingNav)
        )

        // ── Family Insights Navigation ────────────────────────────
        val openInsights = View.OnClickListener {
            val intent = Intent(this, InsightsActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }
        findViewById<View>(R.id.btnFamilyInsightsHero)?.setOnClickListener(openInsights)
        cardInsightsBanner.setOnClickListener(openInsights)
        findViewById<View>(R.id.btnSeeAllInsights)?.setOnClickListener(openInsights)

        // ── Hero & Style C Stream Doorway Actions ─────────────────
        findViewById<View>(R.id.btnAddMemberHero)?.setOnClickListener {
            if (currentActiveTreeRole.equals("Viewer", ignoreCase = true)) {
                KinTraceAlert.show(this, "You have View-Only access in this family tree.")
                return@setOnClickListener
            }
            val intent = Intent(this, AddMemberActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }
        findViewById<View>(R.id.btnViewTreeHero)?.setOnClickListener {
            OnboardingPreferences.setMilestoneCanvasInspected(this, true)
            refreshQuestHudUi()
            val intent = Intent(this, FamilyTreeActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }
        findViewById<View?>(R.id.cardStorybookStream)?.setOnClickListener {
            val intent = Intent(this, TraceActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
                putExtra("OPEN_STORYBOOK", true)
                flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            }
            startActivity(intent)
            overridePendingTransition(0, 0)
        }

        // Family Moments Home Entry Actions (Adaptive Rich Card + Compact Row)
        fun openFamilyMomentsScreen(openComposer: Boolean = false) {
            val intent = Intent(this, FamilyMomentsActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
                if (openComposer) putExtra("OPEN_COMPOSER", true)
            }
            startActivity(intent)
        }
        findViewById<View?>(R.id.cardMomentsRich)?.setOnClickListener { openFamilyMomentsScreen(false) }
        findViewById<View?>(R.id.rowHomeMomentPreview)?.setOnClickListener { openFamilyMomentsScreen(false) }
        findViewById<View?>(R.id.btnOpenMomentsFooter)?.setOnClickListener { openFamilyMomentsScreen(false) }
        findViewById<View?>(R.id.btnHomeShareMomentRich)?.setOnClickListener { openFamilyMomentsScreen(true) }
        findViewById<View?>(R.id.cardMomentsCompact)?.setOnClickListener { openFamilyMomentsScreen(false) }
        findViewById<View?>(R.id.btnHomeShareMomentCompact)?.setOnClickListener { openFamilyMomentsScreen(true) }
        findViewById<View?>(R.id.cardLearnStream)?.setOnClickListener {
            val intent = Intent(this, LearnHubActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
                flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            }
            startActivity(intent)
            overridePendingTransition(0, 0)
        }
        findViewById<View?>(R.id.btnGuidedTour)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.HOME_DASHBOARD
            )
        }
        findViewById<View>(R.id.cardTraceSpotlight)?.setOnClickListener {
            val intent = Intent(this, TraceActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }
        findViewById<View>(R.id.btnNotificationBell)?.setOnClickListener {
            val intent = Intent(this, NotificationsActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }
        findViewById<View>(R.id.btnKinAcademy)?.setOnClickListener {
            val intent = Intent(this, KinAcademyActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }

        // ── Tree Switcher on Tree Title ──────────────────────────
        val tvTreeTitle = findViewById<TextView?>(R.id.tvTreeTitle)
        tvTreeTitle?.setOnClickListener {
            showTreeSelectionDialog()
        }

        // ── Theme Toggle (Light / Dark Mode) beside Family Tree Banner & Empty State Top-Left Corner ──
        val btnThemeToggle = findViewById<View?>(R.id.btnThemeToggle)
        val btnEmptyThemeToggle = findViewById<View?>(R.id.btnEmptyThemeToggle)
        val cardChooseLightMode = findViewById<View?>(R.id.cardChooseLightMode)
        val cardChooseDarkMode = findViewById<View?>(R.id.cardChooseDarkMode)

        updateAllThemeToggles()

        btnThemeToggle?.setOnClickListener { view ->
            requestThemeToggleWithSpinAndWave(view)
        }

        btnEmptyThemeToggle?.setOnClickListener { view ->
            requestThemeToggleWithSpinAndWave(view)
        }

        btnEmptyThemeToggle?.setOnLongClickListener {
            showThemeOnboardingOverlay(forceShow = true)
            true
        }

        cardChooseLightMode?.setOnClickListener {
            handleNewUserThemeChoice(ThemePreferences.THEME_LIGHT)
        }

        cardChooseDarkMode?.setOnClickListener {
            handleNewUserThemeChoice(ThemePreferences.THEME_DARK)
        }

        // ── Empty State Action Buttons (Figure 4) ──────────────────
        btnEmptyCreateTree.setOnClickListener {
            startActivity(
                Intent(this, CreateTreeActivity::class.java).apply {
                    putExtra(CreateTreeActivity.EXTRA_RETURN_TO_HOME, true)
                }
            )
        }
        btnEmptyJoinTree.setOnClickListener {
            startActivity(
                Intent(this, JoinTreeActivity::class.java).apply {
                    putExtra(JoinTreeActivity.EXTRA_FORCE_JOIN_FORM, true)
                }
            )
        }

        val btnEmptyReplayTour = findViewById<View?>(R.id.btnEmptyReplayTour)
        btnEmptyReplayTour?.setOnClickListener {
            com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialForced(
                this,
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.HOME_STAGE1_EMPTY
            )
        }
        btnEmptyAddMember.setOnClickListener {
            val intent = Intent(this, AddMemberActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }

        val btnEmptyJoinKinClash = findViewById<View?>(R.id.btnEmptyJoinKinClash)
        btnEmptyJoinKinClash?.setOnClickListener {
            com.example.btproject2.ui.dialogs.JoinKinClashDialog.show(supportFragmentManager) { pin, nickname ->
                val intent = Intent(this, ReunionPlayerActivity::class.java).apply {
                    putExtra("PIN", pin)
                    putExtra("NICKNAME", nickname)
                }
                startActivity(intent)
            }
        }

        val btnEmptyHostKinClash = findViewById<View?>(R.id.btnEmptyHostKinClash)
        btnEmptyHostKinClash?.setOnClickListener {
            val intent = Intent(this, ReunionHostActivity::class.java).apply {
                val activeId = TreePreferences.getActiveTreeId(this@HomeActivity).ifEmpty { treeId }
                if (activeId.isNotEmpty()) putExtra("TREE_ID", activeId)
            }
            startActivity(intent)
        }

        // ── Populated State Action Buttons (Figure 6) ──────────────
        val cardExportTree = findViewById<LinearLayout?>(R.id.cardExportTree) ?: findViewById<LinearLayout?>(R.id.cardAddMember)
        val cardViewTree = findViewById<LinearLayout>(R.id.cardViewTree)
        val cardTrace = findViewById<LinearLayout>(R.id.cardTrace)
        val cardRecords = findViewById<LinearLayout>(R.id.cardRecords)
        val cardMerge = findViewById<LinearLayout>(R.id.cardMerge)
        val btnCreateTree = findViewById<LinearLayout?>(R.id.btnCreateTree)
        val btnJoinTree = findViewById<LinearLayout?>(R.id.btnJoinTree)
        val btnSeeAllRecentActivities = findViewById<View?>(R.id.btnSeeAllRecentActivities) ?: findViewById<View?>(R.id.btnExportTree)
        val btnPrivacy = findViewById<LinearLayout>(R.id.btnPrivacy)

        btnCreateTree?.setOnClickListener {
            startActivity(
                Intent(this, CreateTreeActivity::class.java).apply {
                    putExtra(CreateTreeActivity.EXTRA_RETURN_TO_HOME, true)
                }
            )
        }

        btnJoinTree?.setOnClickListener {
            startActivity(
                Intent(this, JoinTreeActivity::class.java).apply {
                    putExtra(JoinTreeActivity.EXTRA_FORCE_JOIN_FORM, true)
                }
            )
        }

        tvGreeting.text = "Hi, "

        val currentUser = authHelper.getCurrentUser()
        val displayName = com.example.btproject2.utils.OnboardingIdentityHelper.resolveFriendlyGreetingName(
            profile = null,
            authDisplayName = currentUser?.displayName,
            authEmail = currentUser?.email
        )
        tvUserName.text = displayName
        tvProfileInitial.text = displayName.firstOrNull()?.uppercase() ?: "F"

        tvProfileInitial.setOnClickListener { showAccountProfileDialog() }
        ivHomeProfilePhoto?.setOnClickListener { showAccountProfileDialog() }
        findViewById<View?>(R.id.layoutHomeAvatarContainer)?.setOnClickListener { showAccountProfileDialog() }
        tvUserName.setOnClickListener { showAccountProfileDialog() }
        loadUserAvatarPhoto()

        cardExportTree?.setOnClickListener {
            val intent = Intent(this, ExportTreeActivity::class.java).apply {
                val activeId = TreePreferences.getActiveTreeId(this@HomeActivity).ifEmpty { treeId }
                if (activeId.isNotEmpty()) putExtra("TREE_ID", activeId)
            }
            startActivity(intent)
        }

        val cardHostKinClash = findViewById<View?>(R.id.cardHostKinClash)
        cardHostKinClash?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinClashModeSelectDialog.show(
                supportFragmentManager,
                onHost = {
                    val intent = Intent(this, ReunionHostActivity::class.java).apply {
                        val activeId = TreePreferences.getActiveTreeId(this@HomeActivity).ifEmpty { treeId }
                        if (activeId.isNotEmpty()) putExtra("TREE_ID", activeId)
                    }
                    startActivity(intent)
                },
                onJoin = {
                    com.example.btproject2.ui.dialogs.JoinKinClashDialog.show(supportFragmentManager) { pin, nickname ->
                        val intent = Intent(this, ReunionPlayerActivity::class.java).apply {
                            putExtra("PIN", pin)
                            putExtra("NICKNAME", nickname)
                        }
                        startActivity(intent)
                    }
                }
            )
        }

        cardViewTree.setOnClickListener {
            OnboardingPreferences.setMilestoneCanvasInspected(this, true)
            refreshQuestHudUi()
            val intent = Intent(this, FamilyTreeActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }

        cardTrace.setOnClickListener {
            val intent = Intent(this, TraceActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }

        cardRecords.setOnClickListener {
            val intent = Intent(this, FamilyRecordsActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }

        cardMerge.setOnClickListener {
            val intent = Intent(this, MergeBranchesActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }

        btnSeeAllRecentActivities?.setOnClickListener {
            val intent = Intent(this, RecentActivitiesActivity::class.java).apply {
                val activeId = TreePreferences.getActiveTreeId(this@HomeActivity).ifEmpty { treeId }
                if (activeId.isNotEmpty()) putExtra("TREE_ID", activeId)
            }
            startActivity(intent)
        }

        btnPrivacy.setOnClickListener {
            val intent = Intent(this, PrivacyControlsActivity::class.java).apply {
                val activeId = TreePreferences.getActiveTreeId(this@HomeActivity).ifEmpty { treeId }
                if (activeId.isNotEmpty()) putExtra("TREE_ID", activeId)
            }
            startActivity(intent)
        }

        // ── Floating Heritage Island Bottom Navigation Coordinator ──
        com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.setup(
            activity = this,
            activeTab = com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.NavTab.HOME,
            treeIdProvider = { treeId },
            onProfileClicked = { showAccountProfileDialog() },
            onLockedTabTapped = { tab, tappedView ->
                handleLockedEmptyNavTap(tab, tappedView)
            }
        )



        setupQuestHud()
        resolveAndLoadTree()
        handleMilestoneIntent(intent)
        requestNotificationPermissionIfNecessary()
    }

    private fun requestNotificationPermissionIfNecessary() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (androidx.core.content.ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                androidx.core.app.ActivityCompat.requestPermissions(
                    this,
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val passedTreeId = intent.getStringExtra("NEWLY_PLANTED_TREE_ID")
            ?: intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
        if (!passedTreeId.isNullOrBlank()) {
            treeId = passedTreeId
            findViewById<android.widget.ScrollView?>(R.id.scrollHome)?.scrollTo(0, 0)
            resolveAndLoadTree()
            refreshQuestHudUi()
        }
        handleMilestoneIntent(intent)
    }

    private fun handleMilestoneIntent(inIntent: Intent?) {
        if (inIntent == null) return
        val shouldOpen = inIntent.getBooleanExtra(
            com.example.btproject2.services.MilestoneNotificationManager.EXTRA_OPEN_HERITAGE_DIALOG,
            false
        )
        if (!shouldOpen) return

        val categoryStr = inIntent.getStringExtra(
            com.example.btproject2.services.MilestoneNotificationManager.EXTRA_MILESTONE_CATEGORY
        ) ?: return

        val category = try {
            com.example.btproject2.utils.HeritageMilestoneEngine.MilestoneCategory.valueOf(categoryStr)
        } catch (_: Throwable) {
            com.example.btproject2.utils.HeritageMilestoneEngine.MilestoneCategory.BIRTHDAY
        }

        val personId = inIntent.getStringExtra(
            com.example.btproject2.services.MilestoneNotificationManager.EXTRA_MILESTONE_PERSON_ID
        ).orEmpty()
        val personName = inIntent.getStringExtra(
            com.example.btproject2.services.MilestoneNotificationManager.EXTRA_MILESTONE_PERSON_NAME
        ).orEmpty()
        val years = inIntent.getIntExtra(
            com.example.btproject2.services.MilestoneNotificationManager.EXTRA_MILESTONE_YEARS,
            0
        )
        val title = inIntent.getStringExtra(
            com.example.btproject2.services.MilestoneNotificationManager.EXTRA_MILESTONE_TITLE
        ).orEmpty()
        val subtitle = inIntent.getStringExtra(
            com.example.btproject2.services.MilestoneNotificationManager.EXTRA_MILESTONE_SUBTITLE
        ).orEmpty()
        val isBabangLuksa = inIntent.getBooleanExtra(
            com.example.btproject2.services.MilestoneNotificationManager.EXTRA_MILESTONE_BABANG_LUKSA,
            false
        )
        val tId = inIntent.getStringExtra(
            com.example.btproject2.services.MilestoneNotificationManager.EXTRA_MILESTONE_TREE_ID
        ).orEmpty()

        val milestone = com.example.btproject2.utils.HeritageMilestoneEngine.Milestone(
            category = category,
            personId = personId,
            personName = personName,
            milestoneYears = years,
            eventTitle = title,
            eventSubtitle = subtitle,
            isBabangLuksa = isBabangLuksa
        )

        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                com.example.btproject2.ui.dialogs.HeritageMilestoneDialog.show(this, milestone, tId.ifBlank { treeId })
            }
        }
    }

    private var hasCheckedTodayMilestoneInSession = false

    override fun onStop() {
        accessGuard.detach()
        super.onStop()
    }

    private fun checkAndShowTodayMilestoneIfEligible(persons: List<com.example.btproject2.models.Person>) {
        if (hasCheckedTodayMilestoneInSession) return
        val privacy = currentTreePrivacy
        val role = currentEffectiveRole
        val filteredMilestones = com.example.btproject2.utils.HeritageMilestoneEngine.findMilestonesForDate(persons)
            .filter { m ->
                val person = persons.firstOrNull { it.id == m.personId }
                when (m.category) {
                    com.example.btproject2.utils.HeritageMilestoneEngine.MilestoneCategory.BIRTHDAY ->
                        person == null || !com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(person, privacy, role)
                    com.example.btproject2.utils.HeritageMilestoneEngine.MilestoneCategory.MEMORIAL,
                    com.example.btproject2.utils.HeritageMilestoneEngine.MilestoneCategory.UNDAS_REMEMBRANCE ->
                        !com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(privacy, role)
                    else -> true
                }
            }
        hasCheckedTodayMilestoneInSession = true
        if (filteredMilestones.isNotEmpty()) {
            val topMilestone = filteredMilestones.first()
            window.decorView.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    com.example.btproject2.ui.dialogs.HeritageMilestoneDialog.show(
                        context = this@HomeActivity,
                        milestone = topMilestone,
                        treeId = treeId,
                        canEditProfiles = currentEffectiveRole.hasEditRights
                    )
                }
            }, 800)
        }
    }

    override fun onResume() {
        super.onResume()
        com.example.btproject2.utils.MemberDeleteUndoHelper.consumePendingUndoIfAny(
            activity = this,
            firestoreHelper = firestoreHelper,
            onRestored = { restored ->
                recentlyDeletedIds.remove(restored.id)
                resolveAndLoadTree()
            }
        )

        updateAllThemeToggles()

        val resumeUser = authHelper.getCurrentUser()
        val quickName = com.example.btproject2.utils.OnboardingIdentityHelper.resolveFriendlyGreetingName(
            profile = null,
            authDisplayName = resumeUser?.displayName,
            authEmail = resumeUser?.email
        )
        if (!quickName.equals("Friend", ignoreCase = true) || tvUserName.text.isNullOrBlank()) {
            tvUserName.text = quickName
            tvProfileInitial.text = quickName.firstOrNull()?.uppercase() ?: "F"
        }
        loadUserAvatarPhoto()

        refreshQuestHudUi()
        refreshNotificationBadge()
        if (isFirstResumeAfterCreate) {
            isFirstResumeAfterCreate = false
        } else {
            resolveAndLoadTree()
        }
    }

    private fun updateAllThemeToggles() {
        val isDark = ThemePreferences.isDarkTheme(this)
        val btnThemeToggle = findViewById<View?>(R.id.btnThemeToggle)
        val tvThemeToggleIcon = findViewById<TextView?>(R.id.tvThemeToggleIcon)
        val ivThemeToggleIcon = findViewById<ImageView?>(R.id.ivThemeToggleIcon)
        tvThemeToggleIcon?.text = if (isDark) "☀️" else "🌙"
        ivThemeToggleIcon?.setImageResource(
            if (isDark) R.drawable.ic_pillar_sun else R.drawable.ic_pillar_moon
        )
        btnThemeToggle?.contentDescription = if (isDark) "Switch to Light Theme" else "Switch to Dark Theme"

        val btnEmptyThemeToggle = findViewById<View?>(R.id.btnEmptyThemeToggle)
        val tvEmptyIcon = findViewById<TextView?>(R.id.tvEmptyThemeToggleIcon)
        val tvEmptyLabel = findViewById<TextView?>(R.id.tvEmptyThemeToggleLabel)
        tvEmptyIcon?.text = if (isDark) "🌙" else "☀️"
        tvEmptyLabel?.text = if (isDark) "Dark" else "Light"
        btnEmptyThemeToggle?.contentDescription = if (isDark) "Current: Dark Mode. Tap to switch to Light Mode" else "Current: Light Mode. Tap to switch to Dark Mode"
    }

    private fun resolveAndLoadTree() {
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        if (currentUserId.isEmpty()) {
            showNoTreeEmptyState()
            return
        }

        if (lastSessionUserId.isNotEmpty() && lastSessionUserId != currentUserId) {
            resetThemeSessionFlags()
        }
        lastSessionUserId = currentUserId

        val isNewUserPreview = com.example.btproject2.models.DemoAccountRepository.isNewUserPreviewEmail(
            authHelper.getCurrentUser()?.email
        )

        var cachedTreeId = TreePreferences.getActiveTreeId(this)
        var cachedTreeName = TreePreferences.getActiveTreeName(this)

        // Restore per-user remembered tree at 0ms if active session was cleared on account switch
        if (cachedTreeId.isEmpty() && !isNewUserPreview) {
            val rememberedId = TreePreferences.getRememberedTreeIdForUser(this, currentUserId)
            val rememberedName = TreePreferences.getRememberedTreeNameForUser(this, currentUserId)
            if (rememberedId.isNotEmpty()) {
                cachedTreeId = rememberedId
                cachedTreeName = rememberedName
                TreePreferences.setActiveTree(this, rememberedId, rememberedName, currentUserId)
            }
            val rememberedTrees = TreePreferences.getRememberedTreesForUser(this, currentUserId)
            if (rememberedTrees.isNotEmpty() && userOwnedTrees.isEmpty()) {
                userOwnedTrees = rememberedTrees
            }
        }

        val layoutHomeShimmer = findViewById<View?>(R.id.layoutHomeShimmer)

        if (cachedTreeId.isNotEmpty()) {
            this.treeId = cachedTreeId
            layoutStatsHeader.visibility = View.VISIBLE
            findViewById<TextView?>(R.id.tvTreeTitle)?.text = cachedTreeName.ifEmpty { "Family Tree" }
            CentralTreeSynchronizer.getInstance().startRealtimeListener(cachedTreeId)
            loadStatsForTree(cachedTreeId)
            if (pendingCornerButtonPop) {
                pendingCornerButtonPop = false
                isRecreatingFromEmptyStateThemeSwitch = false
                justCompletedThemeMorphInSession = true
                playPostRecreateSpinAndWave(pendingThemeWaveMode, isEmptyCornerPill = false)
            }
        } else if (isRecreatingFromEmptyStateThemeSwitch || isPlayingThemeMorphAnimation || pendingCornerDockMorph || pendingCornerButtonPop) {
            // Instant 0ms Empty State restoration ONLY during an active theme switch animation
            layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.hideInstantly(it) }
            showNoTreeEmptyState()
        } else {
            // Fresh login / switch account: preserve shimmer skeleton while Firestore resolves user's trees (prevents premature empty state)
            layoutStatsHeader.visibility = View.GONE
            layoutPopulatedState.visibility = View.GONE
            layoutEmptyState.visibility = View.GONE
            layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.startShimmer(it) }
        }

        var resolvedProfileTreeId = ""
        firestoreHelper.getUserProfile(currentUserId,
            onSuccess = { profile ->
                resolvedProfileTreeId = profile?.currentTreeId.orEmpty()
            },
            onFailure = {}
        )

        firestoreHelper.getUserTrees(currentUserId, includeMergedClan = true,
            onSuccess = { trees ->
                val applyResolvedTrees: (List<FamilyTree>) -> Unit = { allCombinedTrees ->
                    if (allCombinedTrees.isNotEmpty()) {
                        val sortedTrees = allCombinedTrees
                            .distinctBy { it.id }
                            .sortedBy { if (it.isMergedClan()) 1 else 0 }
                        userOwnedTrees = sortedTrees
                        TreePreferences.saveUserTreesList(this, currentUserId, sortedTrees)

                        val mergedClans = sortedTrees.filter { it.isMergedClan() }
                        if (mergedClans.isNotEmpty()) {
                            val sourceTreesById = sortedTrees
                                .filter { !it.isMergedClan() && it.id.isNotBlank() }
                                .associateBy { it.id }
                            com.example.btproject2.sync.MergedClanAutoSyncCoordinator.getInstance()
                                .checkAndAutoSyncStaleClans(mergedClans, sourceTreesById)
                        }

                        val currentActivePrefId = TreePreferences.getActiveTreeId(this)
                        val targetTree = sortedTrees.firstOrNull { it.id == currentActivePrefId }
                            ?: sortedTrees.firstOrNull { !it.isMergedClan() && it.isOwnedBy(currentUserId) }
                            ?: sortedTrees.firstOrNull { !it.isMergedClan() && it.id == resolvedProfileTreeId }
                            ?: sortedTrees.firstOrNull { !it.isMergedClan() }
                            ?: sortedTrees.first()

                        val treeChanged = this.treeId != targetTree.id
                        this.treeId = targetTree.id
                        TreePreferences.setActiveTree(this, targetTree.id, targetTree.name, currentUserId)
                        CentralTreeSynchronizer.getInstance().startRealtimeListener(targetTree.id)

                        layoutStatsHeader.visibility = View.VISIBLE
                        layoutEmptyState.visibility = View.GONE
                        findViewById<TextView?>(R.id.tvTreeTitle)?.text = targetTree.name
                        if (treeChanged || cachedTreeId.isEmpty() || layoutPopulatedState.visibility != View.VISIBLE) {
                            loadStatsForTree(targetTree.id)
                        }
                    }
                }

                if (trees.isNotEmpty()) {
                    applyResolvedTrees(trees)
                    // Also discover any partner-synthesized Merged Clan Trees where this user's personal tree is a source tree
                    firestoreHelper.getMergedClanTrees(currentUserId,
                        onSuccess = { clanTrees ->
                            if (clanTrees.isNotEmpty()) {
                                val combined = (trees + clanTrees).distinctBy { it.id }
                                if (combined.size != userOwnedTrees.size || combined.any { c -> userOwnedTrees.none { it.id == c.id } }) {
                                    applyResolvedTrees(combined)
                                }
                            }
                        },
                        onFailure = {}
                    )
                    return@getUserTrees
                }

                // Fallback: if getUserTrees returned empty, verify if user profile has a currentTreeId before declaring no tree
                val fallbackTreeId = resolvedProfileTreeId.ifEmpty { cachedTreeId }
                if (fallbackTreeId.isNotEmpty() && !isNewUserPreview) {
                    firestoreHelper.getTree(fallbackTreeId,
                        onSuccess = { fallbackTree ->
                            if (fallbackTree != null) {
                                userOwnedTrees = listOf(fallbackTree)
                                TreePreferences.saveUserTreesList(this, currentUserId, userOwnedTrees)
                                this.treeId = fallbackTree.id
                                TreePreferences.setActiveTree(this, fallbackTree.id, fallbackTree.name, currentUserId)
                                CentralTreeSynchronizer.getInstance().startRealtimeListener(fallbackTree.id)
                                layoutStatsHeader.visibility = View.VISIBLE
                                layoutEmptyState.visibility = View.GONE
                                findViewById<TextView?>(R.id.tvTreeTitle)?.text = fallbackTree.name
                                loadStatsForTree(fallbackTree.id)
                            } else {
                                this.treeId = ""
                                TreePreferences.clear(this)
                                TreePreferences.clearUserRememberedTree(this, currentUserId)
                                layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.hideInstantly(it) }
                                showNoTreeEmptyState()
                            }
                        },
                        onFailure = {
                            if (this.treeId.isEmpty()) {
                                layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.hideInstantly(it) }
                                showNoTreeEmptyState()
                            }
                        }
                    )
                } else {
                    this.treeId = ""
                    TreePreferences.clear(this)
                    TreePreferences.clearUserRememberedTree(this, currentUserId)
                    layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.hideInstantly(it) }
                    showNoTreeEmptyState()
                }
            },
            onFailure = {
                if (this.treeId.isEmpty() && cachedTreeId.isEmpty()) {
                    layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.hideInstantly(it) }
                    showNoTreeEmptyState()
                }
            }
        )

        firestoreHelper.getOnboardingState(currentUserId,
            onSuccess = { cloudState ->
                if (cloudState != null) {
                    val local = OnboardingPreferences.getOnboardingState(this, currentUserId)
                    var changed = false
                    if (cloudState.hasChosenInitialTheme && !local.hasChosenInitialTheme &&
                        !com.example.btproject2.models.DemoAccountRepository.isNewUserPreviewEmail(authHelper.getCurrentUser()?.email)) {
                        OnboardingPreferences.setHasChosenInitialTheme(this, true, currentUserId)
                        changed = true
                    }
                    if (cloudState.hasSeenWelcomeStory && !local.hasSeenWelcomeStory &&
                        !com.example.btproject2.models.DemoAccountRepository.isNewUserPreviewEmail(authHelper.getCurrentUser()?.email)) {
                        OnboardingPreferences.setHasSeenWelcomeStory(this, true, currentUserId)
                        changed = true
                    }
                    if (cloudState.isQuestDismissed && !local.isQuestDismissed) {
                        OnboardingPreferences.setQuestDismissed(this, true, currentUserId)
                        changed = true
                    }
                    if (cloudState.questCanvasInspected && !local.questCanvasInspected && (userOwnedTrees.isNotEmpty() || treeId.isNotEmpty())) {
                        OnboardingPreferences.setMilestoneCanvasInspected(this, true, currentUserId)
                        changed = true
                    }
                    if (cloudState.questCodeShared && !local.questCodeShared && (userOwnedTrees.isNotEmpty() || treeId.isNotEmpty())) {
                        OnboardingPreferences.setMilestoneCodeShared(this, true, currentUserId)
                        changed = true
                    }
                    if (changed) {
                        runOnUiThread { refreshQuestHudUi() }
                    }
                }
            },
            onFailure = {}
        )
    }

    private fun showNoTreeEmptyState() {
        runOnUiThread {
            this.treeId = ""
            layoutStatsHeader.visibility = View.GONE
            layoutPopulatedState.visibility = View.GONE
            layoutEmptyState.visibility = View.VISIBLE
            findViewById<TextView?>(R.id.tvTreeTitle)?.text = "Family Tree"
            updateAllThemeToggles()

            when {
                isPlayingThemeMorphAnimation -> {
                    // Do not interrupt an in-flight Celestial Corner Dock Morph animation
                }
                pendingCornerDockMorph -> {
                    pendingCornerDockMorph = false
                    isRecreatingFromEmptyStateThemeSwitch = false
                    justCompletedThemeMorphInSession = true
                    playCornerDockMorphAnimation(pendingThemeWaveMode)
                }
                pendingCornerButtonPop -> {
                    pendingCornerButtonPop = false
                    isRecreatingFromEmptyStateThemeSwitch = false
                    justCompletedThemeMorphInSession = true
                    stopThemeOnboardingLoopAnimators()
                    findViewById<View?>(R.id.layoutEmptyThemeOnboardingOverlay)?.visibility = View.GONE
                    findViewById<View?>(R.id.viewEmptyCornerPulseRing)?.visibility = View.GONE
                    findViewById<View?>(R.id.layoutEmptyStateNormalBody)?.apply {
                        alpha = 1f
                        scaleX = 1f
                        scaleY = 1f
                        translationY = 0f
                    }
                    playPostRecreateSpinAndWave(pendingThemeWaveMode, isEmptyCornerPill = true)
                }
                !OnboardingPreferences.hasChosenInitialTheme(this@HomeActivity) -> {
                    OnboardingPreferences.setHasChosenInitialTheme(this@HomeActivity, true)
                    stopThemeOnboardingLoopAnimators()
                    findViewById<View?>(R.id.layoutEmptyThemeOnboardingOverlay)?.visibility = View.GONE
                    findViewById<View?>(R.id.viewEmptyCornerPulseRing)?.visibility = View.GONE
                    playEmptyWelcomeEntrance()
                }
                else -> {
                    stopThemeOnboardingLoopAnimators()
                    findViewById<View?>(R.id.layoutEmptyThemeOnboardingOverlay)?.visibility = View.GONE
                    findViewById<View?>(R.id.viewEmptyCornerPulseRing)?.visibility = View.GONE
                    playEmptyWelcomeEntrance()
                }
            }

            // In Phase 1 (No trees yet), Milestone 1 (Roots) is NOT completed
            OnboardingPreferences.setMilestoneRoots(this@HomeActivity, false)
            refreshQuestHudUi(0)
            refreshEmptyStateRecoveryStrip()
        }
    }

    private fun refreshEmptyStateRecoveryStrip() {
        val strip = findViewById<View?>(R.id.cardEmptyRecoveryStrip) ?: return
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isBlank()) {
            strip.visibility = View.GONE
            return
        }
        firestoreHelper.getSoftDeletedTreesForOwner(uid,
            onSuccess = { deletedTrees ->
                if (isFinishing || isDestroyed) return@getSoftDeletedTreesForOwner
                if (deletedTrees.isEmpty()) {
                    strip.visibility = View.GONE
                } else {
                    val latest = deletedTrees.first()
                    val daysLeft = com.example.btproject2.utils.ClanVaultPinManager.daysRemainingInRecovery(latest.purgeAfter)
                    findViewById<TextView?>(R.id.tvEmptyRecoveryTitle)?.text =
                        if (deletedTrees.size == 1) "${latest.name} in Recovery Vault"
                        else "${deletedTrees.size} trees in Recovery Vault"
                    findViewById<TextView?>(R.id.tvEmptyRecoverySub)?.text =
                        "Saved for $daysLeft day(s) · Restore anytime"
                    strip.visibility = View.VISIBLE
                    strip.setOnClickListener {
                        startActivity(Intent(this, DeletedTreesRecoveryActivity::class.java))
                    }
                }
            },
            onFailure = {
                if (!isFinishing && !isDestroyed) strip.visibility = View.GONE
            }
        )
    }

    private fun showThemeOnboardingOverlay(forceShow: Boolean = false) {
        val overlay = findViewById<View?>(R.id.layoutEmptyThemeOnboardingOverlay) ?: return
        val spotlightContent = findViewById<View?>(R.id.layoutThemeSpotlightContent)
        val normalBody = findViewById<View?>(R.id.layoutEmptyStateNormalBody)
        val pulseRing = findViewById<View?>(R.id.viewEmptyCornerPulseRing)
        val tvBadge = findViewById<View?>(R.id.tvThemeOnboardingBadge)
        val tvSun = findViewById<View?>(R.id.tvOrbSunIcon)
        val tvMoon = findViewById<View?>(R.id.tvOrbMoonIcon)

        stopThemeOnboardingLoopAnimators()

        val density = resources.displayMetrics.density
        normalBody?.apply {
            alpha = 0.06f
            scaleX = 0.96f
            scaleY = 0.96f
            translationY = 10f * density
        }

        overlay.apply {
            visibility = View.VISIBLE
            alpha = 1f
            setBackgroundColor(android.graphics.Color.argb(236, 11, 10, 9))
        }

        spotlightContent?.apply {
            alpha = 1f
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
            translationY = 0f
        }

        pulseRing?.apply {
            visibility = View.VISIBLE
            alpha = 0.75f
            scaleX = 1f
            scaleY = 1f
        }

        // 1. Floating Orb Animation on Sun & Moon (matches @keyframes floatOrb)
        listOfNotNull(tvSun, tvMoon).forEachIndexed { idx, orbView ->
            val floatAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2400L
                startDelay = if (idx == 1) 300L else 0L
                repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.REVERSE
                interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    val fraction = anim.animatedValue as Float
                    orbView.translationY = -5f * density * fraction
                    orbView.rotation = 6f * fraction
                }
                start()
            }
            activeThemeOnboardingAnimators.add(floatAnim)
        }

        // 2. Attention Flash Pulse on "✨ WELCOME TO KINTRACE" Badge
        tvBadge?.let { badgeView ->
            val badgeAnim = android.animation.ValueAnimator.ofFloat(1f, 1.05f).apply {
                duration = 1500L
                repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.REVERSE
                addUpdateListener { anim ->
                    val s = anim.animatedValue as Float
                    badgeView.scaleX = s
                    badgeView.scaleY = s
                }
                start()
            }
            activeThemeOnboardingAnimators.add(badgeAnim)
        }

        // 3. Target Ring Pulse around Top-Left Corner Button
        pulseRing?.let { ringView ->
            val ringAnim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1200L
                repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.REVERSE
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    val s = 1f + (0.08f * f)
                    ringView.scaleX = s
                    ringView.scaleY = s
                    ringView.alpha = 0.75f - (0.45f * f)
                }
                start()
            }
            activeThemeOnboardingAnimators.add(ringAnim)
        }
    }

    private fun stopThemeOnboardingLoopAnimators() {
        activeThemeOnboardingAnimators.forEach { it.cancel() }
        activeThemeOnboardingAnimators.clear()
    }

    private fun handleNewUserThemeChoice(chosenMode: String) {
        if (isPlayingThemeMorphAnimation) return
        OnboardingPreferences.setHasChosenInitialTheme(this, true)
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        if (currentUserId.isNotEmpty()) {
            firestoreHelper.saveOnboardingState(
                currentUserId,
                OnboardingPreferences.getOnboardingState(this, currentUserId)
            )
        }

        val currentlyDark = ThemePreferences.isDarkTheme(this)
        val wantsDark = (chosenMode == ThemePreferences.THEME_DARK)
        pendingThemeWaveMode = chosenMode

        if (currentlyDark != wantsDark) {
            // Switch the entire Activity theme at 0ms so 100% of views (cards, header, bottom nav, background)
            // render in the chosen theme simultaneously with 0.0s hybrid delay, then play the 60fps morph animation!
            isRecreatingFromEmptyStateThemeSwitch = true
            pendingCornerDockMorph = true
            ThemePreferences.setThemeMode(this, chosenMode)
            overridePendingTransition(0, 0)
        } else {
            ThemePreferences.setThemeMode(this, chosenMode)
            playCornerDockMorphAnimation(chosenMode)
        }
    }

    private fun requestThemeToggleWithSpinAndWave(anchorView: View? = null) {
        if (isPlayingThemeMorphAnimation) return
        OnboardingPreferences.setHasChosenInitialTheme(this, true)
        val currentlyDark = ThemePreferences.isDarkTheme(this)
        val newMode = if (currentlyDark) ThemePreferences.THEME_LIGHT else ThemePreferences.THEME_DARK

        // Stage a 1-frame snapshot for the 60fps Gust of Heritage Leaves reveal and commit the global theme
        // switch seamlessly with zero flicker.
        isRecreatingFromEmptyStateThemeSwitch = true
        pendingCornerButtonPop = true
        pendingThemeWaveMode = newMode
        justCompletedThemeMorphInSession = true
        com.example.btproject2.utils.ThemeTransitionController.switchThemeWithLeafGust(
            activity = this,
            anchorView = anchorView,
            targetMode = newMode
        )
    }

    private fun runWallClockAnimation(
        durationMs: Long,
        interpolator: android.animation.TimeInterpolator = android.view.animation.DecelerateInterpolator(),
        onUpdate: (Float) -> Unit,
        onEnd: (() -> Unit)? = null
    ) {
        val startTime = android.os.SystemClock.uptimeMillis()
        val choreographer = android.view.Choreographer.getInstance()
        val callback = object : android.view.Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (isFinishing || isDestroyed) return
                val elapsed = android.os.SystemClock.uptimeMillis() - startTime
                val rawFraction = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                val eased = interpolator.getInterpolation(rawFraction)
                onUpdate(eased)
                if (rawFraction < 1f) {
                    choreographer.postFrameCallback(this)
                } else {
                    onEnd?.invoke()
                }
            }
        }
        choreographer.postFrameCallback(callback)
    }

    private fun playCornerDockMorphAnimation(chosenMode: String) {
        isPlayingThemeMorphAnimation = true
        justCompletedThemeMorphInSession = true
        val overlay = findViewById<View?>(R.id.layoutEmptyThemeOnboardingOverlay)
        val spotlightContent = findViewById<View?>(R.id.layoutThemeSpotlightContent)
        val cornerBtn = findViewById<View?>(R.id.btnEmptyThemeToggle)
        val normalBody = findViewById<View?>(R.id.layoutEmptyStateNormalBody)
        val pulseRing = findViewById<View?>(R.id.viewEmptyCornerPulseRing)
        val tappedCard = findViewById<View?>(
            if (chosenMode == ThemePreferences.THEME_DARK) R.id.cardChooseDarkMode else R.id.cardChooseLightMode
        )

        stopThemeOnboardingLoopAnimators()

        val density = resources.displayMetrics.density

        // Tactile press pop on the chosen card (60fps wall-clock)
        if (tappedCard != null) {
            runWallClockAnimation(
                durationMs = 150L,
                onUpdate = { f ->
                    val scale = 1f + 0.045f * kotlin.math.sin(f * Math.PI).toFloat()
                    tappedCard.scaleX = scale
                    tappedCard.scaleY = scale
                }
            )
        }

        // Start in initial full-screen spotlight position so user sees the smooth morph into top-left corner
        overlay?.apply {
            visibility = View.VISIBLE
            alpha = 1f
            setBackgroundColor(android.graphics.Color.argb(236, 11, 10, 9))
        }
        spotlightContent?.apply {
            alpha = 1f
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
            translationY = 0f
        }
        normalBody?.apply {
            alpha = 0.25f
            scaleX = 0.96f
            scaleY = 0.96f
            translationY = 10f * density
        }
        pulseRing?.apply {
            visibility = View.VISIBLE
            alpha = 0.9f
        }

        // Wait for layout pass so spotlightContent and cornerBtn have exact screen coordinates
        overlay?.post {
            if (isFinishing || isDestroyed) {
                isPlayingThemeMorphAnimation = false
                isRecreatingFromEmptyStateThemeSwitch = false
                return@post
            }

            triggerRadialThemeWave(chosenMode)

            overlay.postDelayed({
                if (isFinishing || isDestroyed) {
                    isPlayingThemeMorphAnimation = false
                    isRecreatingFromEmptyStateThemeSwitch = false
                    return@postDelayed
                }

                // Compute exact screen delta from spotlight center to top-left corner pill
                var targetDeltaX = -118f * density
                var targetDeltaY = -260f * density
                if (spotlightContent != null && cornerBtn != null && spotlightContent.width > 0 && cornerBtn.width > 0) {
                    val spotLoc = IntArray(2)
                    val cornerLoc = IntArray(2)
                    spotlightContent.getLocationOnScreen(spotLoc)
                    cornerBtn.getLocationOnScreen(cornerLoc)
                    val spotCenterX = spotLoc[0] + spotlightContent.width / 2f
                    val spotCenterY = spotLoc[1] + spotlightContent.height / 2f
                    val cornerCenterX = cornerLoc[0] + cornerBtn.width / 2f
                    val cornerCenterY = cornerLoc[1] + cornerBtn.height / 2f
                    targetDeltaX = cornerCenterX - spotCenterX
                    targetDeltaY = cornerCenterY - spotCenterY
                }

                val morphInterpolator = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)
                var hasPoppedCornerBtn = false

                // 60fps Choreographer wall-clock animation (immune to animator_duration_scale = 0 / Battery Saver)
                runWallClockAnimation(
                    durationMs = 920L,
                    interpolator = morphInterpolator,
                    onUpdate = { f ->
                        // 1. Shrink and glide spotlight cards directly into the top-left corner pill
                        spotlightContent?.apply {
                            translationX = targetDeltaX * f
                            translationY = targetDeltaY * f
                            val s = 1f - (0.88f * f)
                            scaleX = s
                            scaleY = s
                            // Stay bright during travel, fade out only in the final 35%
                            alpha = if (f < 0.65f) 1f else ((1f - f) / 0.35f).coerceIn(0f, 1f)
                        }

                        // 2. Smoothly dissolve ONLY the dimmed backdrop color alpha (236 -> 0)
                        val scrimAlpha = (236f * (1f - f)).toInt().coerceIn(0, 236)
                        overlay.setBackgroundColor(android.graphics.Color.argb(scrimAlpha, 11, 10, 9))

                        // 3. Smoothly un-blur and rise Empty State interface into full focus
                        normalBody?.apply {
                            alpha = 0.25f + (0.75f * f)
                            val bodyScale = 0.96f + (0.04f * f)
                            scaleX = bodyScale
                            scaleY = bodyScale
                            translationY = 10f * density * (1f - f)
                        }

                        // 4. Pop the top-left corner button right as the shrinking card docks into it
                        if (!hasPoppedCornerBtn && f >= 0.72f) {
                            hasPoppedCornerBtn = true
                            popEmptyCornerThemeButton()
                        }

                        // 5. Fade out the dashed target ring in the final stretch
                        if (f > 0.75f) {
                            pulseRing?.alpha = (0.9f * ((1f - f) / 0.25f)).coerceIn(0f, 0.9f)
                        }
                    },
                    onEnd = {
                        isPlayingThemeMorphAnimation = false
                        isRecreatingFromEmptyStateThemeSwitch = false
                        overlay.visibility = View.GONE
                        overlay.setBackgroundColor(android.graphics.Color.argb(236, 11, 10, 9))
                        pulseRing?.visibility = View.GONE
                        spotlightContent?.apply {
                            translationX = 0f
                            translationY = 0f
                            scaleX = 1f
                            scaleY = 1f
                            alpha = 1f
                        }
                        updateAllThemeToggles()
                        // Launch 3-slide Welcome Storybook right after new user finishes picking their initial theme
                        if (treeId.isEmpty()) {
                            WelcomeStoryDialogFragment.showIfNotSeen(this@HomeActivity)
                        }
                    }
                )
            }, 140L)
        }
    }

    private fun playPostRecreateSpinAndWave(
        mode: String,
        isEmptyCornerPill: Boolean
    ) {
        val anchorButton = findViewById<View?>(
            if (isEmptyCornerPill) R.id.btnEmptyThemeToggle else R.id.btnThemeToggle
        ) ?: return
        val iconView = findViewById<View?>(
            if (isEmptyCornerPill) R.id.tvEmptyThemeToggleIcon else R.id.ivThemeToggleIcon
        )
        val wave = findViewById<View?>(R.id.viewThemeRadialWave)
        val wantsDark = (mode == ThemePreferences.THEME_DARK)

        anchorButton.post {
            if (isFinishing || isDestroyed) return@post

            // Hide legacy flat radial circle since LeafGustTransitionOverlayView handles the full-screen sweep
            wave?.visibility = View.GONE

            val spinInterpolator = android.view.animation.PathInterpolator(0.22f, 1f, 0.36f, 1f)

            runWallClockAnimation(
                durationMs = 640L,
                interpolator = spinInterpolator,
                onUpdate = { f ->
                    // Playful 360° Celestial Spin on the Sun/Moon glyph + Spring Pop on the Pill
                    iconView?.rotation = 360f * f
                    val springScale = 1f + 0.30f * kotlin.math.sin(f * Math.PI).toFloat()
                    anchorButton.scaleX = springScale
                    anchorButton.scaleY = springScale
                },
                onEnd = {
                    iconView?.rotation = 0f
                    anchorButton.scaleX = 1f
                    anchorButton.scaleY = 1f
                }
            )
        }
    }

    private fun triggerRadialThemeWave(mode: String) {
        val wave = findViewById<View?>(R.id.viewThemeRadialWave) ?: return
        val isDarkWave = (mode == ThemePreferences.THEME_DARK)
        wave.setBackgroundResource(
            if (isDarkWave) R.drawable.bg_theme_wave_dark else R.drawable.bg_theme_wave_light
        )
        wave.visibility = View.VISIBLE
        wave.scaleX = 0f
        wave.scaleY = 0f
        wave.alpha = 0.88f

        runWallClockAnimation(
            durationMs = 820L,
            interpolator = android.view.animation.DecelerateInterpolator(),
            onUpdate = { f ->
                val s = 54f * f
                wave.scaleX = s
                wave.scaleY = s
                wave.alpha = 0.88f * (1f - f)
            },
            onEnd = {
                wave.visibility = View.GONE
                wave.scaleX = 0f
                wave.scaleY = 0f
            }
        )
    }

    private fun popEmptyCornerThemeButton() {
        val cornerBtn = findViewById<View?>(R.id.btnEmptyThemeToggle) ?: return
        runWallClockAnimation(
            durationMs = 420L,
            interpolator = android.view.animation.LinearInterpolator(),
            onUpdate = { f ->
                val s = if (f < 0.4f) {
                    1f + 0.28f * (f / 0.4f)
                } else {
                    1.28f - 0.28f * ((f - 0.4f) / 0.6f)
                }
                cornerBtn.scaleX = s
                cornerBtn.scaleY = s
            },
            onEnd = {
                cornerBtn.scaleX = 1f
                cornerBtn.scaleY = 1f
            }
        )
    }

    private fun applyHeroRoleAccess(roleLabel: String) {
        currentActiveTreeRole = roleLabel
        val btn = findViewById<View?>(R.id.btnAddMemberHero) ?: return
        val icon = findViewById<ImageView?>(R.id.ivAddMemberHeroIcon)
        val label = findViewById<TextView?>(R.id.tvAddMemberHeroLabel)
        val isViewer = roleLabel.equals("Viewer", ignoreCase = true)
        if (isViewer) {
            btn.setBackgroundResource(R.drawable.bg_pillar_btn_secondary)
            btn.alpha = 0.86f
            icon?.setImageResource(R.drawable.ic_pillar_lock)
            icon?.setColorFilter(androidx.core.content.ContextCompat.getColor(this, R.color.pillar_ink_2))
            label?.text = "View Only"
            label?.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.pillar_ink_2))
        } else {
            btn.setBackgroundResource(R.drawable.bg_pillar_btn_primary)
            btn.alpha = 1f
            icon?.setImageResource(R.drawable.ic_pillar_plus)
            icon?.setColorFilter(androidx.core.content.ContextCompat.getColor(this, R.color.pillar_accent_fg))
            label?.text = "Add Member"
            label?.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.pillar_accent_fg))
        }
    }

    private fun updateTreeTitlePill(tree: FamilyTree?) {
        val pill = findViewById<TextView?>(R.id.tvTreeTitle) ?: return
        val title = tree?.name?.takeIf { it.isNotBlank() } ?: "Family Tree"
        pill.text = title
        val endDrawable = androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_pillar_chevron_down)?.apply {
            setTint(androidx.core.content.ContextCompat.getColor(this@HomeActivity, R.color.pillar_ink_2))
        }
        val startDrawable = if (tree?.isMergedClan() == true) {
            androidx.core.content.ContextCompat.getDrawable(this, R.drawable.ic_pillar_linked_rings)?.apply {
                setBounds(0, 0, (14 * resources.displayMetrics.density).toInt(), (14 * resources.displayMetrics.density).toInt())
                setTint(androidx.core.content.ContextCompat.getColor(this@HomeActivity, R.color.pillar_sage))
            }
        } else null
        pill.setCompoundDrawablesRelativeWithIntrinsicBounds(startDrawable, null, endDrawable, null)
    }

    private fun showTreeSelectionDialog() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        val remembered = FirestoreHelper.filterActiveTrees(TreePreferences.getRememberedTreesForUser(this, uid))
        if (userOwnedTrees.isEmpty() && userPendingTrees.isEmpty() && remembered.isEmpty() && treeId.isBlank()) {
            startActivity(
                Intent(this, CreateTreeActivity::class.java).apply {
                    putExtra(CreateTreeActivity.EXTRA_RETURN_TO_HOME, true)
                }
            )
            return
        }

        FamilyTreeSwitcherBottomSheet.show(
            activity = this,
            activeTreeId = treeId,
            onTreeSelected = { selected ->
                this.treeId = selected.tree.id
                updateTreeTitlePill(selected.tree)
                applyHeroRoleAccess(selected.roleLabel)
                loadStatsForTree(selected.tree.id)
                refreshQuestHudUi()
            },
            onTreeRenamed = { renamedId, newName ->
                userOwnedTrees = userOwnedTrees.map { t ->
                    if (t.id == renamedId) t.copy(name = newName) else t
                }
                if (renamedId == treeId) {
                    findViewById<TextView?>(R.id.tvTreeTitle)?.text = newName
                }
            }
        )
    }

    private fun formatLivingCountForHome(persons: List<Person>): String {
        return if (com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(currentTreePrivacy, currentEffectiveRole)) {
            "Protected"
        } else {
            persons.count { it.isLiving }.toString()
        }
    }

    private fun applyPrivacyProtectionToHome(activeTreeId: String) {
        if (activeTreeId.isBlank() || activeTreeId != treeId) return
        val persons = latestLoadedPersons
        if (persons.isNotEmpty()) {
            findViewById<TextView>(R.id.tvLivingCount)?.text = formatLivingCountForHome(persons)
            renderRecentActivity(persons)
            com.example.btproject2.services.MilestoneNotificationManager.cacheTreeMembersForOfflineMilestones(
                this@HomeActivity,
                persons,
                privacy = currentTreePrivacy,
                role = currentEffectiveRole
            )
        } else {
            com.example.btproject2.services.MilestoneNotificationManager.saveViewerNotificationPolicy(
                this@HomeActivity,
                activeTreeId,
                currentTreePrivacy,
                currentEffectiveRole
            )
        }
    }

    private fun loadStatsForTree(activeTreeId: String) {
        if (activeTreeId.isEmpty()) {
            attachHomeAccessGuard("")
            showNoTreeEmptyState()
            return
        }
        attachHomeAccessGuard(activeTreeId)

        val tvMemberCount = findViewById<TextView>(R.id.tvMemberCount)
        val tvBranchCount = findViewById<TextView>(R.id.tvBranchCount)
        val tvRecentCount = findViewById<TextView>(R.id.tvRecentCount)
        val layoutHomeShimmer = findViewById<View?>(R.id.layoutHomeShimmer)

        attachHomeMomentsListener(activeTreeId)

        firestoreHelper.getPrivacySettings(
            activeTreeId,
            onSuccess = { privacy ->
                if (!isFinishing && !isDestroyed && this.treeId == activeTreeId) {
                    currentTreePrivacy = privacy
                    applyPrivacyProtectionToHome(activeTreeId)
                }
            },
            onFailure = {}
        )

        // Instant 0ms cache rendering before network query
        val cached = FirestoreHelper.getCachedPersons(activeTreeId)?.filter { it.id !in recentlyDeletedIds }
        if (!cached.isNullOrEmpty()) {
            latestLoadedPersons = cached
            layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.hideInstantly(it) }
            tvMemberCount.text = cached.size.toString()
            val cachedBranchCount = InsightsActivity.computeClanBranchCount(cached)
            tvBranchCount.text = cachedBranchCount.toString()
            findViewById<TextView?>(R.id.tvBranchDelta)?.text = "+$cachedBranchCount"
            val genCount = calculateGenerations(cached)
            findViewById<TextView?>(R.id.tvGenerationCountLarge)?.text = genCount.toString()
            findViewById<TextView?>(R.id.tvGenerationWordHero)?.text = if (genCount == 1) "Generation" else "Generations"
            findViewById<TextView?>(R.id.tvGenerationsCount)?.text = genCount.toString()
            findViewById<TextView>(R.id.tvLivingCount)?.text = formatLivingCountForHome(cached)
            val totalRecords = cached.size + cached.count { !it.fatherId.isNullOrEmpty() } + cached.count { !it.motherId.isNullOrEmpty() }
            findViewById<TextView?>(R.id.tvRecordsCount)?.text = maxOf(cached.size, totalRecords).toString()
            updateStreamHeroAndCards(cached, cachedBranchCount, maxOf(cached.size, totalRecords))
            layoutStatsHeader.visibility = View.VISIBLE
            layoutEmptyState.visibility = View.GONE
            layoutPopulatedState.visibility = View.VISIBLE
            renderRecentActivity(cached)
            com.example.btproject2.services.MilestoneNotificationManager.cacheTreeMembersForOfflineMilestones(
                this@HomeActivity,
                cached,
                privacy = currentTreePrivacy,
                role = currentEffectiveRole
            )
            checkAndShowTodayMilestoneIfEligible(cached)
        } else {
            // No cache available: display heritage shimmer skeleton placeholder (0ms)
            layoutStatsHeader.visibility = View.GONE
            layoutPopulatedState.visibility = View.GONE
            layoutEmptyState.visibility = View.GONE
            layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.startShimmer(it) }
        }

        firestoreHelper.getPersonsByTree(
            activeTreeId,
            onSuccess = { persons ->
                val activePersons = persons.filter { it.id !in recentlyDeletedIds }
                latestLoadedPersons = activePersons
                FirestoreHelper.setCachedPersons(activePersons)
                com.example.btproject2.services.MilestoneNotificationManager.cacheTreeMembersForOfflineMilestones(
                    this@HomeActivity,
                    activePersons,
                    privacy = currentTreePrivacy,
                    role = currentEffectiveRole
                )
                checkAndShowTodayMilestoneIfEligible(activePersons)
                tvMemberCount.text = activePersons.size.toString()
                
                // In Phase 2, Milestone 1 (Roots) is confirmed established
                OnboardingPreferences.setMilestoneRoots(this@HomeActivity, true)

                if (activePersons.size >= 2) {
                    OnboardingPreferences.setMilestoneTwoMembers(this@HomeActivity, true)
                } else {
                    OnboardingPreferences.setMilestoneTwoMembers(this@HomeActivity, false)
                }
                refreshQuestHudUi(activePersons.size)

                val genCount = calculateGenerations(activePersons)
                findViewById<TextView?>(R.id.tvGenerationCountLarge)?.text = genCount.toString()
                findViewById<TextView?>(R.id.tvGenerationWordHero)?.text = if (genCount == 1) "Generation" else "Generations"
                findViewById<TextView?>(R.id.tvGenerationsCount)?.text = genCount.toString()

                findViewById<TextView>(R.id.tvLivingCount)?.text = formatLivingCountForHome(activePersons)

                val totalRecords = activePersons.size + activePersons.count { !it.fatherId.isNullOrEmpty() } + activePersons.count { !it.motherId.isNullOrEmpty() }
                findViewById<TextView?>(R.id.tvRecordsCount)?.text = maxOf(activePersons.size, totalRecords).toString()
                val sevenDaysAgo = System.currentTimeMillis() - (7L * 24 * 60 * 60 * 1000L)
                val recentMembers7d = activePersons.count { it.createdAt >= sevenDaysAgo || it.updatedAt >= sevenDaysAgo }
                val recentLinks7d = activePersons.count {
                    (it.createdAt >= sevenDaysAgo || it.updatedAt >= sevenDaysAgo) &&
                        (!it.fatherId.isNullOrEmpty() || !it.motherId.isNullOrEmpty() || !it.spouseId.isNullOrEmpty())
                }
                val recentRecords7d = recentMembers7d + recentLinks7d
                val uniqueClanSurnames = InsightsActivity.computeClanBranchCount(activePersons)
                val branchBreakdown = InsightsActivity.computeClanBranchBreakdown(activePersons)

                tvBranchCount.text = uniqueClanSurnames.toString()
                (tvBranchCount.parent as? View)?.setOnClickListener {
                    if (branchBreakdown.isNotEmpty()) {
                        val lines = branchBreakdown.mapIndexed { idx, (surname, count) ->
                            "${idx + 1}. $surname — $count member${if (count == 1) "" else "s"}"
                        }.joinToString("\n")
                        com.example.btproject2.utils.KinTraceModalDialog.Builder(this@HomeActivity)
                            .setTitle("🌿 Family Branches (${branchBreakdown.size})")
                            .setMessage("Distinct family surname lineages represented in this tree:\n\n$lines")
                            .setPositiveButton("Got It") { d, _ -> d.dismiss() }
                            .show()
                    }
                }

                findViewById<TextView?>(R.id.tvRecordsDelta)?.text = "+$recentRecords7d"
                findViewById<TextView?>(R.id.tvMemberDelta)?.text = "+$recentMembers7d"
                findViewById<TextView?>(R.id.tvBranchDelta)?.text = "+$uniqueClanSurnames"
                updateStreamHeroAndCards(activePersons, uniqueClanSurnames, maxOf(activePersons.size, totalRecords))

                tvInsightsBannerSub.text = "Lineage Overview · Tap to view breakdown →"

                layoutEmptyState.visibility = View.GONE
                if (layoutHomeShimmer != null && layoutHomeShimmer.visibility == View.VISIBLE) {
                    com.example.btproject2.utils.KinTraceShimmerHelper.crossfade(layoutHomeShimmer, layoutPopulatedState, durationMs = 150)
                    layoutStatsHeader.alpha = 0f
                    layoutStatsHeader.visibility = View.VISIBLE
                    layoutStatsHeader.animate().alpha(1f).setDuration(150).start()
                } else {
                    layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.hideInstantly(it) }
                    layoutStatsHeader.visibility = View.VISIBLE
                    layoutPopulatedState.visibility = View.VISIBLE
                }

                firestoreHelper.getRecentActivities(activeTreeId, limit = 5,
                    onSuccess = { activities ->
                        if (activities.isNotEmpty()) {
                            renderActivityRecords(activities)
                        } else {
                            renderRecentActivity(activePersons)
                        }
                    },
                    onFailure = {
                        renderRecentActivity(activePersons)
                    }
                )
            },
            onFailure = {
                val fallbackCache = FirestoreHelper.getCachedPersons(activeTreeId)?.filter { it.id !in recentlyDeletedIds }
                if (!fallbackCache.isNullOrEmpty()) {
                    latestLoadedPersons = fallbackCache
                    tvMemberCount.text = fallbackCache.size.toString()
                    val fallbackBranches = InsightsActivity.computeClanBranchCount(fallbackCache)
                    tvBranchCount.text = fallbackBranches.toString()
                    findViewById<TextView?>(R.id.tvBranchDelta)?.text = "+$fallbackBranches"
                    val genCount = calculateGenerations(fallbackCache)
                    findViewById<TextView?>(R.id.tvGenerationCountLarge)?.text = genCount.toString()
                    findViewById<TextView?>(R.id.tvGenerationWordHero)?.text = if (genCount == 1) "Generation" else "Generations"
                    findViewById<TextView?>(R.id.tvGenerationsCount)?.text = genCount.toString()
                    findViewById<TextView>(R.id.tvLivingCount)?.text = formatLivingCountForHome(fallbackCache)
                    val totalRecords = fallbackCache.size + fallbackCache.count { !it.fatherId.isNullOrEmpty() } + fallbackCache.count { !it.motherId.isNullOrEmpty() }
                    findViewById<TextView?>(R.id.tvRecordsCount)?.text = maxOf(fallbackCache.size, totalRecords).toString()
                    updateStreamHeroAndCards(fallbackCache, fallbackBranches, maxOf(fallbackCache.size, totalRecords))
                    layoutEmptyState.visibility = View.GONE
                    if (layoutHomeShimmer != null && layoutHomeShimmer.visibility == View.VISIBLE) {
                        com.example.btproject2.utils.KinTraceShimmerHelper.crossfade(layoutHomeShimmer, layoutPopulatedState, durationMs = 150)
                        layoutStatsHeader.alpha = 0f
                        layoutStatsHeader.visibility = View.VISIBLE
                        layoutStatsHeader.animate().alpha(1f).setDuration(150).start()
                    } else {
                        layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.hideInstantly(it) }
                        layoutStatsHeader.visibility = View.VISIBLE
                        layoutPopulatedState.visibility = View.VISIBLE
                    }
                    renderRecentActivity(fallbackCache)
                } else {
                    layoutHomeShimmer?.let { com.example.btproject2.utils.KinTraceShimmerHelper.hideInstantly(it) }
                    layoutEmptyState.visibility = View.GONE
                    layoutStatsHeader.visibility = View.VISIBLE
                    layoutPopulatedState.visibility = View.VISIBLE
                    tvMemberCount.text = "0"
                    findViewById<TextView>(R.id.tvLivingCount)?.text = "0"
                    findViewById<TextView?>(R.id.tvGenerationCountLarge)?.text = "0"
                    findViewById<TextView?>(R.id.tvGenerationsCount)?.text = "0"
                    findViewById<TextView?>(R.id.tvRecordsCount)?.text = "0"
                    updateStreamHeroAndCards(emptyList(), 0, 0)
                }
            }
        )

        // Check unread notifications count (including system advisories) for badge
        refreshNotificationBadge()

        firestoreHelper.getTree(activeTreeId,
            onSuccess = { tree ->
                if (isFinishing || isDestroyed) return@getTree
                val uid = authHelper.getCurrentUserId().orEmpty()
                if (tree != null) {
                    updateTreeTitlePill(tree)
                    if (tree.isOwnedBy(uid)) {
                        currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.resolveEffectiveRole(
                            currentUserId = uid,
                            tree = tree,
                            member = null,
                            privacy = currentTreePrivacy
                        )
                        applyHeroRoleAccess(FirestoreHelper.resolveRoleLabel(tree, uid))
                        applyPrivacyProtectionToHome(activeTreeId)
                    } else if (uid.isNotBlank()) {
                        firestoreHelper.getUserMembership(
                            userId = uid,
                            treeId = activeTreeId,
                            onSuccess = { membership ->
                                if (!isFinishing && !isDestroyed && this.treeId == activeTreeId) {
                                    currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.resolveEffectiveRole(
                                        currentUserId = uid,
                                        tree = tree,
                                        member = membership,
                                        privacy = currentTreePrivacy
                                    )
                                    applyHeroRoleAccess(FirestoreHelper.resolveRoleLabel(tree, uid, membership?.role))
                                    applyPrivacyProtectionToHome(activeTreeId)
                                }
                            },
                            onFailure = {
                                if (!isFinishing && !isDestroyed && this.treeId == activeTreeId) {
                                    currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                                    applyHeroRoleAccess("Viewer")
                                    applyPrivacyProtectionToHome(activeTreeId)
                                }
                            }
                        )
                    } else {
                        currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                        applyHeroRoleAccess("Viewer")
                        applyPrivacyProtectionToHome(activeTreeId)
                    }
                } else {
                    findViewById<TextView>(R.id.tvTreeTitle)?.text = "Family Tree"
                }
            },
            onFailure = {}
        )

        val userId = authHelper.getCurrentUser()?.uid ?: ""
        firestoreHelper.getBranchCount(
            userId,
            onSuccess = { count -> tvBranchCount.text = count.toString() },
            onFailure = { tvBranchCount.text = "1" }
        )
    }

    private fun updateStreamHeroAndCards(
        persons: List<Person>,
        uniqueClanSurnames: Int,
        totalRecords: Int
    ) {
        val subtitleText = com.example.btproject2.utils.ArchiveVaultMetrics.formatLineageStreamSubtitle(
            memberCount = persons.size,
            surnameCount = uniqueClanSurnames
        )
        val tvStreamHeroSubtitle = findViewById<TextView?>(R.id.tvStreamHeroSubtitle)
        if (tvStreamHeroSubtitle != null) {
            val prefixEnd = subtitleText.indexOf("·").takeIf { it >= 0 }?.plus(2) ?: 0
            val spanned = android.text.SpannableString(subtitleText)
            if (prefixEnd in 1 until subtitleText.length) {
                spanned.setSpan(
                    android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    prefixEnd,
                    subtitleText.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                spanned.setSpan(
                    android.text.style.ForegroundColorSpan(ContextCompat.getColor(this, R.color.pillar_ink)),
                    prefixEnd,
                    subtitleText.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            tvStreamHeroSubtitle.text = spanned
        }

        val firstName = tvUserName.text?.toString()?.trim()?.substringBefore(" ")?.takeIf { it.isNotBlank() } ?: "Your"
        val ownerPrefix = if (firstName.equals("Your", ignoreCase = true)) "Your" else "${firstName}’s"
        findViewById<TextView?>(R.id.tvStorybookCardTitle)?.text = "$ownerPrefix Bloodline Storybook"
        findViewById<TextView?>(R.id.tvStorybookCardSub)?.text = if (persons.isEmpty()) {
            "Add relatives to trace your bloodline chapters"
        } else {
            val memberLabel = if (persons.size == 1) "family member" else "family members"
            "${persons.size} $memberLabel · 5 shared-blood chapters"
        }

        val profileLabel = if (persons.size == 1) "profile" else "profiles"
        val recordLabel = if (totalRecords == 1) "record" else "records"
        findViewById<TextView?>(R.id.tvRecordsStreamSub)?.text =
            "Browse all ${persons.size} $profileLabel & $totalRecords $recordLabel"

        val initials = com.example.btproject2.utils.ArchiveVaultMetrics.extractPreviewInitials(persons, 3)
        findViewById<TextView?>(R.id.tvMed1)?.text = initials.getOrNull(0) ?: "A"
        findViewById<TextView?>(R.id.tvMed2)?.text = initials.getOrNull(1) ?: "B"
        findViewById<TextView?>(R.id.tvMed3)?.text = initials.getOrNull(2) ?: "C"

        val cardsCol = findViewById<View?>(R.id.layoutStreamCardsColumn)
        val spine = findViewById<com.example.btproject2.ui.views.FlowingLineageSpineView?>(R.id.flowingLineageSpine)
        updateGrowFromYouCard(persons, cardsCol, spine)
        updateHomeMomentsCard()
        refreshStreamSpineAlignment(cardsCol, spine)
    }

    private fun attachHomeMomentsListener(activeTreeId: String) {
        liveMomentsListener?.remove()
        liveMomentsListener = firestoreHelper.listenToTreeMoments(
            treeId = activeTreeId,
            limit = 5,
            onUpdate = { moments ->
                runOnUiThread {
                    if (isFinishing || isDestroyed || this.treeId != activeTreeId) return@runOnUiThread
                    latestTreeMoments = moments
                    updateHomeMomentsCard()
                }
            },
            onError = {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        updateHomeMomentsCard()
                    }
                }
            }
        )
    }

    private fun updateHomeMomentsCard() {
        val cardStarter = findViewById<View?>(R.id.cardGrowFromYou)
        val cardRich = findViewById<View?>(R.id.cardMomentsRich) ?: return
        val cardCompact = findViewById<View?>(R.id.cardMomentsCompact) ?: return
        val isStarterVisible = cardStarter?.visibility == View.VISIBLE

        val mode = com.example.btproject2.utils.FamilyMomentPolicy.resolveHomeDisplayMode(
            isGrowFromYouVisible = isStarterVisible,
            momentCount = latestTreeMoments.size
        )

        if (mode == com.example.btproject2.utils.FamilyMomentPolicy.HomeMomentsDisplayMode.RICH_CARD_AT_TOP) {
            val latest = latestTreeMoments.firstOrNull() ?: return
            cardRich.visibility = View.VISIBLE
            cardCompact.visibility = View.GONE

            findViewById<TextView?>(R.id.tvHomeMomentsBadge)?.text =
                if (latestTreeMoments.size >= 5) "Latest memories" else "${latestTreeMoments.size} shared"
            val firstAuthor = latest.authorName.substringBefore(" ").ifBlank { "Family" }
            val dateSub = latest.momentDateLabel.ifBlank { "Recent" }
            findViewById<TextView?>(R.id.tvHomeMomentAuthorMeta)?.text = "$firstAuthor · $dateSub"
            findViewById<TextView?>(R.id.tvHomeMomentCaption)?.text =
                latest.caption.ifBlank { "Shared a ${latest.occasion} family photo" }
            findViewById<TextView?>(R.id.tvHomeMomentOccasion)?.text = latest.occasion
            val photoCnt = latest.photos.size
            val tagCnt = latest.taggedPersonIds.size
            findViewById<TextView?>(R.id.tvHomeMomentCounts)?.text = buildString {
                append("$photoCnt photo${if (photoCnt == 1) "" else "s"}")
                if (tagCnt > 0) append(" · $tagCnt tagged")
            }

            val ivThumb = findViewById<android.widget.ImageView?>(R.id.ivHomeMomentThumb)
            val firstPhoto = latest.photos.firstOrNull()
            if (ivThumb != null && firstPhoto != null) {
                val cachedBmp = com.example.btproject2.utils.MomentPhotoStorageHelper.getMemoryCachedBitmap(firstPhoto)
                if (cachedBmp != null) {
                    ivThumb.setImageBitmap(cachedBmp)
                } else {
                    val photoId = firstPhoto.id
                    ivThumb.tag = photoId
                    momentsThumbExecutor.execute {
                        val bmp = com.example.btproject2.utils.MomentPhotoStorageHelper.loadBitmap(applicationContext, firstPhoto)
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed && ivThumb.tag == photoId && bmp != null) {
                                ivThumb.setImageBitmap(bmp)
                            }
                        }
                    }
                }
            }
        } else {
            cardRich.visibility = View.GONE
            cardCompact.visibility = View.VISIBLE
            findViewById<TextView?>(R.id.tvHomeMomentsCompactSub)?.text = if (latestTreeMoments.isNotEmpty()) {
                "${latestTreeMoments.size} family memor${if (latestTreeMoments.size == 1) "y" else "ies"} shared · Tap to open"
            } else {
                "Share your first reunion or family photo"
            }
        }

        val cardsCol = findViewById<View?>(R.id.layoutStreamCardsColumn)
        val spine = findViewById<com.example.btproject2.ui.views.FlowingLineageSpineView?>(R.id.flowingLineageSpine)
        refreshStreamSpineAlignment(cardsCol, spine)
    }

    private fun refreshStreamSpineAlignment(
        cardsCol: View?,
        spine: com.example.btproject2.ui.views.FlowingLineageSpineView?
    ) {
        if (cardsCol == null || spine == null) return
        cardsCol.post {
            val h = cardsCol.height.toFloat()
            if (h > 0f) {
                val density = resources.displayMetrics.density
                val offset = 22f * density
                val positions = mutableListOf<Float>()
                listOf(
                    R.id.cardGrowFromYou,
                    R.id.cardMomentsRich,
                    R.id.cardStorybookStream,
                    R.id.cardMomentsCompact,
                    R.id.cardRecords,
                    R.id.cardLearnStream,
                    R.id.cardRecentStream
                ).forEach { id ->
                    findViewById<View?>(id)?.let { v ->
                        if (v.visibility == View.VISIBLE) {
                            positions.add((v.top + offset) / h)
                        }
                    }
                }
                if (positions.isNotEmpty()) {
                    spine.setNodePositionsFraction(positions.toFloatArray())
                }
            }
        }
    }

    private fun playEmptyWelcomeEntrance() {
        findViewById<com.example.btproject2.ui.views.WelcomeSproutView?>(R.id.welcomeSproutView)?.apply {
            refreshThemeColors()
            replayEntrance()
        }
        findViewById<View?>(R.id.layoutEmptyStateNormalBody)?.apply {
            alpha = 1f
            scaleX = 1f
            scaleY = 1f
            translationY = 0f
        }
        val density = resources.displayMetrics.density
        findViewById<View?>(R.id.cardEmptyStateInner)?.apply {
            alpha = 0f
            translationY = 16f * density
            animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(360L)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                .start()
        }
        findViewById<View?>(R.id.btnEmptyJoinKinClash)?.apply {
            alpha = 0f
            translationY = 18f * density
            animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(110L)
                .setDuration(360L)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                .start()
        }
    }

    private fun handleLockedEmptyNavTap(
        tab: com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.NavTab,
        tappedView: View
    ) {
        val density = resources.displayMetrics.density
        val delta = 5f * density
        tappedView.animate().cancel()
        android.animation.ObjectAnimator.ofFloat(
            tappedView,
            View.TRANSLATION_X,
            0f, -delta, delta, -delta * 0.5f, 0f
        ).apply {
            duration = 320L
            start()
        }

        val cta = findViewById<View?>(R.id.btnEmptyCreateTree)
        if (cta != null && cta.isShown) {
            val sx = android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.035f, 1f)
            val sy = android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.035f, 1f)
            android.animation.ObjectAnimator.ofPropertyValuesHolder(cta, sx, sy).apply {
                duration = 420L
                repeatCount = 1
                start()
            }
        }

        val label = when (tab) {
            com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.NavTab.TREE -> "Interactive Tree"
            com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.NavTab.TRACE -> "Trace"
            com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.NavTab.MANAGE -> "Manage"
            else -> "this tab"
        }
        KinTraceAlert.show(this, "Plant or join a family tree first to unlock $label & your Main Dashboard.")
    }

    private fun updateGrowFromYouCard(
        persons: List<Person>,
        cardsCol: View?,
        spine: com.example.btproject2.ui.views.FlowingLineageSpineView?
    ) {
        val cardStarter = findViewById<View?>(R.id.cardGrowFromYou) ?: return
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        val activeTree = treeId

        if (activeTree.isBlank() ||
            !OnboardingPreferences.isTreeStarterGuideEligible(this, activeTree, currentUserId) ||
            OnboardingPreferences.isStarterGuideDismissedForever(this, activeTree, currentUserId) ||
            OnboardingPreferences.isStarterGuideCompleted(this, activeTree, currentUserId)
        ) {
            cardStarter.visibility = View.GONE
            return
        }

        val savedSelfId = OnboardingPreferences.getStarterGuideSelfPersonId(this, activeTree, currentUserId)
        val selfPerson = persons.firstOrNull { savedSelfId.isNotBlank() && it.id == savedSelfId }
            ?: persons.firstOrNull { currentUserId.isNotBlank() && it.createdBy == currentUserId }
            ?: persons.firstOrNull()

        if (selfPerson == null) {
            cardStarter.visibility = View.GONE
            return
        }

        val progress = com.example.btproject2.utils.OnboardingIdentityHelper.computeGrowFromYouState(
            selfPerson = selfPerson,
            allMembers = persons
        )

        if (progress.isAllComplete) {
            OnboardingPreferences.setStarterGuideCompleted(this, activeTree, true, currentUserId)
            collapseStarterCardSmoothly(cardStarter, cardsCol, spine)
            showStarterCompletedCongratsDialog(activeTree)
            return
        }

        cardStarter.visibility = View.VISIBLE
        findViewById<TextView?>(R.id.tvGrowFromYouKicker)?.text =
            "GROW FROM YOU · ${progress.completedCount} OF 3 DONE"

        val accentColor = ContextCompat.getColor(this, R.color.pillar_accent)
        val sageColor = ContextCompat.getColor(this, R.color.pillar_sage)
        val ink3Color = ContextCompat.getColor(this, R.color.pillar_ink_3)

        fun styleStarterPill(
            containerId: Int,
            iconId: Int,
            subId: Int,
            done: Boolean,
            defaultIcon: String,
            defaultSub: String,
            doneSub: String,
            onClickWhenPending: () -> Unit,
            alreadyDoneMsg: String
        ) {
            val container = findViewById<View?>(containerId) ?: return
            val tvIcon = findViewById<TextView?>(iconId)
            val tvSub = findViewById<TextView?>(subId)
            container.setBackgroundResource(
                if (done) R.drawable.bg_pillar_starter_pill_done else R.drawable.bg_pillar_starter_pill
            )
            tvIcon?.text = if (done) "✓" else defaultIcon
            tvIcon?.setTextColor(if (done) sageColor else accentColor)
            tvSub?.text = if (done) doneSub else defaultSub
            tvSub?.setTextColor(if (done) sageColor else ink3Color)
            container.setOnClickListener {
                if (done) {
                    KinTraceAlert.show(this, alreadyDoneMsg)
                } else {
                    onClickWhenPending()
                }
            }
        }

        val selfDisplay = selfPerson.standardDisplayName.ifBlank {
            tvUserName.text?.toString()?.trim().orEmpty().ifBlank { "You" }
        }

        styleStarterPill(
            containerId = R.id.btnGrowAddParent,
            iconId = R.id.tvGrowParentIcon,
            subId = R.id.tvGrowParentSub,
            done = progress.hasParent,
            defaultIcon = "↑",
            defaultSub = "Mom / Dad",
            doneSub = "Added!",
            alreadyDoneMsg = "Parent already connected! Tap Spouse or Child, or use + Add Member for another.",
            onClickWhenPending = {
                val intent = Intent(this, AddMemberActivity::class.java).apply {
                    putExtra("TREE_ID", activeTree)
                    putExtra("presetChildId", selfPerson.id)
                    putExtra("STARTER_LINK_ROLE", "Parent")
                    putExtra("STARTER_LINK_TARGET_NAME", selfDisplay)
                }
                startActivity(intent)
            }
        )

        styleStarterPill(
            containerId = R.id.btnGrowAddSpouse,
            iconId = R.id.tvGrowSpouseIcon,
            subId = R.id.tvGrowSpouseSub,
            done = progress.hasSpouse,
            defaultIcon = "↔",
            defaultSub = "Wife / Hubby",
            doneSub = "Added!",
            alreadyDoneMsg = "Spouse already connected! Tap Parent or Child next.",
            onClickWhenPending = {
                val oppositeGender = if (selfPerson.gender.equals("Male", ignoreCase = true)) "Female" else "Male"
                val intent = Intent(this, AddMemberActivity::class.java).apply {
                    putExtra("TREE_ID", activeTree)
                    putExtra("presetSpouseId", selfPerson.id)
                    putExtra("presetGender", oppositeGender)
                    putExtra("STARTER_LINK_ROLE", "Spouse")
                    putExtra("STARTER_LINK_TARGET_NAME", selfDisplay)
                }
                startActivity(intent)
            }
        )

        styleStarterPill(
            containerId = R.id.btnGrowAddChild,
            iconId = R.id.tvGrowChildIcon,
            subId = R.id.tvGrowChildSub,
            done = progress.hasChild,
            defaultIcon = "↓",
            defaultSub = "Son / Daughter",
            doneSub = "Added!",
            alreadyDoneMsg = "Child already connected! Tap remaining step or use + Add Member for more children.",
            onClickWhenPending = {
                val intent = Intent(this, AddMemberActivity::class.java).apply {
                    putExtra("TREE_ID", activeTree)
                    putExtra("presetParentId", selfPerson.id)
                    putExtra(
                        com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.EXTRA_CHILD_MODE,
                        com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
                    )
                    putExtra("STARTER_LINK_ROLE", "Child")
                    putExtra("STARTER_LINK_TARGET_NAME", selfDisplay)
                }
                startActivity(intent)
            }
        )

        findViewById<View?>(R.id.btnDismissGrowFromYou)?.setOnClickListener {
            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                .setTitle("Hide Quick Starter Guide?")
                .setMessage(
                    "Are you sure you want to close Grow From You? It will disappear permanently for this family tree, " +
                        "and you will need to add or connect relatives manually using + Add Member or while editing a profile."
                )
                .setPositiveButton("Keep Starter Guide") { dialog, _ ->
                    dialog.dismiss()
                }
                .setNegativeButton("Yes, Hide Forever") { dialog, _ ->
                    dialog.dismiss()
                    OnboardingPreferences.setStarterGuideDismissedForever(
                        this@HomeActivity,
                        activeTree,
                        true,
                        currentUserId
                    )
                    collapseStarterCardSmoothly(cardStarter, cardsCol, spine)
                    KinTraceAlert.show(this@HomeActivity, "Starter guide hidden permanently. Use + Add Member anytime!")
                }
                .show()
        }
    }

    private fun collapseStarterCardSmoothly(
        cardStarter: View,
        cardsCol: View?,
        spine: com.example.btproject2.ui.views.FlowingLineageSpineView?
    ) {
        if (cardStarter.visibility != View.VISIBLE) return
        cardStarter.animate()
            .alpha(0f)
            .scaleX(0.96f)
            .scaleY(0.96f)
            .setDuration(240L)
            .withEndAction {
                cardStarter.visibility = View.GONE
                cardStarter.alpha = 1f
                cardStarter.scaleX = 1f
                cardStarter.scaleY = 1f
                updateHomeMomentsCard()
                refreshStreamSpineAlignment(cardsCol, spine)
            }
            .start()
    }

    private fun showStarterCompletedCongratsDialog(activeTree: String) {
        window.decorView.post {
            if (isFinishing || isDestroyed) return@post
            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                .setTitle("🎉 Basic Family Complete!")
                .setMessage(
                    "Congratulations! You’ve connected your Parent, Spouse, and Child around you. " +
                        "You can now freely use + Add Member, Interactive Tree, Bloodline Storybook, " +
                        "and all other KinTrace tools to keep growing your family!"
                )
                .setPositiveButton("View My Family Tree") { dialog, _ ->
                    dialog.dismiss()
                    val intent = Intent(this, TreeHubActivity::class.java).apply {
                        putExtra("TREE_ID", activeTree)
                    }
                    startActivity(intent)
                }
                .setNegativeButton("Stay on Main Dashboard") { dialog, _ ->
                    dialog.dismiss()
                }
                .show()
        }
    }

    private fun calculateGenerations(persons: List<Person>): Int {
        if (persons.isEmpty()) return 0
        return com.example.btproject2.engine.GenerationHierarchyEngine
            .computeGenerations1Based(persons)
            .values.maxOrNull() ?: 1
    }

    private fun renderActivityRecords(activities: List<ActivityRecord>) {
        containerRecentItems.removeAllViews()
        if (activities.isEmpty()) {
            tvNoRecentActivity.visibility = View.VISIBLE
            return
        }

        tvNoRecentActivity.visibility = View.GONE
        val now = System.currentTimeMillis()
        val displayActivities = activities.take(2)

        for ((index, activity) in displayActivities.withIndex()) {
            val itemView = layoutInflater.inflate(R.layout.item_stream_recent_activity, containerRecentItems, false)
            val tvIcon = itemView.findViewById<TextView>(R.id.tvRecentIcon)
            val tvTitle = itemView.findViewById<TextView>(R.id.tvRecentTitle)
            val tvSubtitle = itemView.findViewById<TextView>(R.id.tvRecentSubtitle)
            val tvRecentGenBadge = itemView.findViewById<TextView?>(R.id.tvRecentGenBadge)
            val tvRecentTime = itemView.findViewById<TextView?>(R.id.tvRecentTime)
            val divider = itemView.findViewById<View?>(R.id.viewStreamRecentDivider)
            divider?.visibility = if (index == displayActivities.lastIndex) View.GONE else View.VISIBLE

            when (activity.type.uppercase()) {
                "MEMBER_ADDED", "CREATE" -> {
                    tvIcon.text = "➕"
                    tvRecentGenBadge?.text = "Added"
                }
                "MEMBER_UPDATED", "UPDATE" -> {
                    tvIcon.text = "✏️"
                    tvRecentGenBadge?.text = "Edited"
                }
                "MEMBER_DELETED", "DELETE" -> {
                    tvIcon.text = "🗑️"
                    tvRecentGenBadge?.text = "Deleted"
                }
                "RELATIONSHIP_LINKED", "LINK" -> {
                    tvIcon.text = "🔗"
                    tvRecentGenBadge?.text = "Linked"
                }
                "TRACE_PERFORMED", "TRACE" -> {
                    tvIcon.text = "🧬"
                    tvRecentGenBadge?.text = "Traced"
                }
                "BRANCH_MERGED", "MERGE" -> {
                    tvIcon.text = "🌿"
                    tvRecentGenBadge?.text = "Merged"
                }
                "DOCUMENT_ATTACHED", "DOCUMENT" -> {
                    tvIcon.text = "📎"
                    tvRecentGenBadge?.text = "Document"
                }
                "PHOTO_UPDATED", "PHOTO" -> {
                    tvIcon.text = "📷"
                    tvRecentGenBadge?.text = "Photo"
                }
                else -> {
                    tvIcon.text = "📜"
                    tvRecentGenBadge?.text = "Activity"
                }
            }

            tvTitle.text = activity.description
            tvSubtitle.text = activity.userName.ifEmpty { "Family Tree" }

            val diffMs = now - activity.timestamp
            val diffMinutes = diffMs / (1000 * 60)
            val diffHours = diffMs / (1000 * 60 * 60)
            val diffDays = diffHours / 24
            val timeText = when {
                diffMinutes < 1 -> "Just now"
                diffMinutes < 60 -> "${diffMinutes}m ago"
                diffHours < 24 -> "${diffHours}h ago"
                diffDays < 7 -> "${diffDays}d ago"
                else -> "${diffDays}d ago"
            }
            tvRecentTime?.text = timeText

            val actType = activity.type.uppercase()
            if (actType in listOf("DELETE", "MEMBER_DELETED")) {
                itemView.setOnClickListener {
                    if (com.example.btproject2.models.DemoAccountRepository.isAdminEmail(authHelper.getCurrentUser()?.email)) {
                        val intent = Intent(this, AdminPortalActivity::class.java).apply {
                            putExtra("OPEN_TAB", 3)
                            putExtra("HIGHLIGHT_MEMBER_ID", activity.targetId)
                            putExtra("TREE_ID", activity.treeId)
                        }
                        startActivity(intent)
                    } else {
                        handleDeletedMemberRestorationRequest(activity)
                    }
                }
            } else if (actType in listOf("MERGE_COLLISION_BLOCKED", "COLLISION", "MERGE_COLLISION")) {
                itemView.setOnClickListener {
                    if (com.example.btproject2.models.DemoAccountRepository.isAdminEmail(authHelper.getCurrentUser()?.email)) {
                        val intent = Intent(this, AdminPortalActivity::class.java).apply {
                            putExtra("OPEN_TAB", 3)
                            putExtra("HIGHLIGHT_COLLISION_ID", activity.targetId)
                        }
                        startActivity(intent)
                    } else {
                        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                            .setTitle("Merge Collision Notice")
                            .setMessage("${activity.description}\n\nMerge collision dockets are reviewed by the System Administrator.")
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            } else if (actType == "TRACE" && activity.targetId.contains("|")) {
                itemView.setOnClickListener {
                    val parts = activity.targetId.split("|")
                    val pA = parts.getOrNull(0)?.trim().orEmpty()
                    val pB = parts.getOrNull(1)?.trim().orEmpty()
                    val intent = Intent(this, TraceActivity::class.java).apply {
                        putExtra("personAId", pA)
                        putExtra("personBId", pB)
                        putExtra("preselectedPersonA", pA)
                        putExtra("preselectedPersonB", pB)
                        putExtra("TREE_ID", treeId)
                        putExtra("treeId", treeId)
                    }
                    startActivity(intent)
                }
            } else if (actType == "CLAN_MERGED") {
                itemView.setOnClickListener {
                    val intent = Intent(this, MergeBranchesActivity::class.java).apply {
                        putExtra("TREE_ID", treeId)
                    }
                    startActivity(intent)
                }
            } else if (activity.targetId.isNotEmpty()) {
                itemView.setOnClickListener {
                    val intent = Intent(this, MemberDetailActivity::class.java).apply {
                        putExtra("personId", activity.targetId)
                        putExtra("TREE_ID", treeId)
                    }
                    memberDetailLauncher.launch(intent)
                }
            }

            containerRecentItems.addView(itemView)
        }
    }

    private fun handleDeletedMemberRestorationRequest(activity: ActivityRecord) {
        val targetId = activity.targetId.ifBlank { return }
        firestoreHelper.getArchivedMember(
            recordId = targetId,
            onSuccess = { archivedRecord ->
                runOnUiThread {
                    if (archivedRecord == null) {
                        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                            .setTitle("Archived Record Notice")
                            .setMessage("${activity.description}\n\nThis archived backup is no longer available.")
                            .setPositiveButton("OK", null)
                            .show()
                    } else if (archivedRecord.isRestored) {
                        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                            .setTitle("Member Already Restored")
                            .setMessage("This family member has already been restored back to your family tree.")
                            .setPositiveButton("Great", null)
                            .show()
                    } else {
                        val memberName = "${archivedRecord.person.firstName} ${archivedRecord.person.lastName}".trim().ifBlank { "this member" }
                        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                            .setTitle("Restore Deleted Member")
                            .setMessage("${activity.description}\n\nWas $memberName deleted by mistake? You can restore this member and reconnect their family links immediately.")
                            .setPositiveButton("↩ Restore Member") { _, _ ->
                                firestoreHelper.restoreArchivedMember(
                                    recordId = targetId,
                                    onSuccess = {
                                        runOnUiThread {
                                            com.example.btproject2.utils.KinTraceAlert.show(
                                                this,
                                                "$memberName and their family links have been restored!"
                                            )
                                            resolveAndLoadTree()
                                        }
                                    },
                                    onFailure = { ex ->
                                        runOnUiThread {
                                            com.example.btproject2.utils.KinTraceAlert.show(
                                                this,
                                                "Could not restore member: ${ex.message}"
                                            )
                                        }
                                    }
                                )
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
            },
            onFailure = {
                runOnUiThread {
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                        .setTitle("Restore Unavailable")
                        .setMessage("${activity.description}\n\nCould not load the archived backup right now. Please try again.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        )
    }

    private fun renderRecentActivity(persons: List<Person>) {
        containerRecentItems.removeAllViews()
        val recentPersons = persons.sortedByDescending { it.createdAt }.take(2)

        if (recentPersons.isEmpty()) {
            tvNoRecentActivity.visibility = View.VISIBLE
            return
        }

        tvNoRecentActivity.visibility = View.GONE
        val now = System.currentTimeMillis()

        val personMap = persons.associateBy { it.id }
        val memo = mutableMapOf<String, Int>()

        fun getPersonGen(personId: String?, visited: MutableSet<String>): Int {
            if (personId.isNullOrEmpty() || personId !in personMap || personId in visited) return 1
            memo[personId]?.let { return it }
            visited.add(personId)
            val p = personMap[personId] ?: return 1
            val fGen = getPersonGen(p.fatherId, visited)
            val mGen = getPersonGen(p.motherId, visited)
            visited.remove(personId)
            val g = if (p.fatherId.isNullOrEmpty() && p.motherId.isNullOrEmpty()) 1 else 1 + maxOf(fGen, mGen)
            memo[personId] = g
            return g
        }

        for ((index, person) in recentPersons.withIndex()) {
            val itemView = layoutInflater.inflate(R.layout.item_stream_recent_activity, containerRecentItems, false)
            val tvIcon = itemView.findViewById<TextView>(R.id.tvRecentIcon)
            val tvTitle = itemView.findViewById<TextView>(R.id.tvRecentTitle)
            val tvSubtitle = itemView.findViewById<TextView>(R.id.tvRecentSubtitle)
            val tvRecentGenBadge = itemView.findViewById<TextView?>(R.id.tvRecentGenBadge)
            val tvRecentTime = itemView.findViewById<TextView?>(R.id.tvRecentTime)
            itemView.findViewById<View?>(R.id.viewStreamRecentDivider)?.visibility =
                if (index == recentPersons.lastIndex) View.GONE else View.VISIBLE

            val fnInitial = person.firstName.firstOrNull()?.uppercase() ?: ""
            val lnInitial = person.lastName.firstOrNull()?.uppercase() ?: ""
            tvIcon.text = (fnInitial + lnInitial).ifEmpty { "FM" }

            val fullName = "${person.firstName} ${person.lastName}".trim().ifEmpty { "Family Member" }
            val gen = getPersonGen(person.id, mutableSetOf())
            tvTitle.text = "$fullName · Gen $gen"

            val isFemale = person.gender.equals("Female", ignoreCase = true)
            val branchSide = if (isFemale) "Maternal" else "Paternal"
            val statusDesc = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayVitalStatusLabel(
                person,
                currentTreePrivacy,
                currentEffectiveRole
            )
            tvSubtitle.text = "$statusDesc · $branchSide lineage"

            tvRecentGenBadge?.text = "G$gen"

            val diffMs = now - person.createdAt
            val diffHours = diffMs / (1000 * 60 * 60)
            val diffDays = diffHours / 24
            val timeText = when {
                diffHours < 1 -> "Just now"
                diffHours < 24 -> "${diffHours}h ago"
                diffDays < 7 -> "${diffDays}d ago"
                else -> "${diffDays}d ago"
            }
            tvRecentTime?.text = timeText

            itemView.setOnClickListener {
                val intent = Intent(this, MemberDetailActivity::class.java).apply {
                    putExtra("personId", person.id)
                    if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
                }
                memberDetailLauncher.launch(intent)
            }

            containerRecentItems.addView(itemView)
        }
    }

    private fun showAccountProfileDialog() {
        val currentUser = authHelper.getCurrentUser()
        if (currentUser?.email.equals("admin@kintrace.ph", ignoreCase = true)) {
            val adminSheet = com.example.btproject2.ui.dialogs.SuperAdminProfileBottomSheet.newInstance()
            adminSheet.onProfileUpdated = { newName ->
                tvUserName.text = newName
                tvProfileInitial.text = newName.firstOrNull()?.uppercase() ?: "A"
            }
            adminSheet.show(supportFragmentManager, com.example.btproject2.ui.dialogs.SuperAdminProfileBottomSheet.TAG)
            return
        }

        val sheet = ClanProfileBottomSheet.newInstance(treeId)
        sheet.onProfileUpdated = { newName ->
            tvUserName.text = newName
            tvProfileInitial.text = newName.first().uppercase()
        }
        sheet.onPhotoUpdated = { photoBase64 ->
            loadUserAvatarPhoto(photoBase64)
        }
        sheet.onQuestResetRequested = {
            refreshQuestHudUi()
        }
        sheet.onRequestChangePassword = {
            showChangePasswordDialog()
        }
        sheet.show(supportFragmentManager, ClanProfileBottomSheet.TAG)
    }

    private fun loadUserAvatarPhoto(directBase64: String? = null) {
        val currentUser = authHelper.getCurrentUser() ?: return
        val ivPhoto = ivHomeProfilePhoto ?: findViewById<ImageView>(R.id.ivHomeProfilePhoto) ?: return

        if (directBase64 != null) {
            if (directBase64.isNotBlank()) {
                val circularBmp = DocumentHelper.getCachedCircularAvatar(directBase64, 34)
                if (circularBmp != null) {
                    ivPhoto.setImageBitmap(circularBmp)
                    ivPhoto.visibility = View.VISIBLE
                    tvProfileInitial.visibility = View.GONE
                    return
                }
            } else {
                // Photo was explicitly removed
                ivPhoto.setImageBitmap(null)
                ivPhoto.visibility = View.GONE
                tvProfileInitial.visibility = View.VISIBLE
                return
            }
        }

        firestoreHelper.getUserProfile(
            userId = currentUser.uid,
            onSuccess = { profile ->
                if (!isFinishing && !isDestroyed) {
                    val resolvedGreeting = com.example.btproject2.utils.OnboardingIdentityHelper.resolveFriendlyGreetingName(
                        profile = profile,
                        authDisplayName = currentUser.displayName,
                        authEmail = currentUser.email
                    )
                    tvUserName.text = resolvedGreeting
                    tvProfileInitial.text = resolvedGreeting.firstOrNull()?.uppercase() ?: "F"
                    val ownerFirst = resolvedGreeting.substringBefore(" ").takeIf { it.isNotBlank() } ?: "Your"
                    val ownerPrefix = if (ownerFirst.equals("Your", ignoreCase = true)) "Your" else "${ownerFirst}’s"
                    findViewById<TextView?>(R.id.tvStorybookCardTitle)?.text = "$ownerPrefix Bloodline Storybook"

                    if (profile != null && profile.photoBase64.isNotBlank()) {
                        val circularBmp = DocumentHelper.getCachedCircularAvatar(
                            profile.photoBase64,
                            34
                        )
                        if (circularBmp != null) {
                            ivPhoto.setImageBitmap(circularBmp)
                            ivPhoto.visibility = View.VISIBLE
                            tvProfileInitial.visibility = View.GONE
                        } else {
                            ivPhoto.visibility = View.GONE
                            tvProfileInitial.visibility = View.VISIBLE
                        }
                    } else {
                        ivPhoto.visibility = View.GONE
                        tvProfileInitial.visibility = View.VISIBLE
                    }
                }
            },
            onFailure = {
                if (!isFinishing && !isDestroyed) {
                    ivPhoto.visibility = View.GONE
                    tvProfileInitial.visibility = View.VISIBLE
                }
            }
        )
    }

    private fun showChangePasswordDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_change_password, null)
        val etCurrentPassword = view.findViewById<EditText>(R.id.etDialogCurrentPassword)
        val etNewPassword = view.findViewById<EditText>(R.id.etDialogNewPassword)
        val etConfirmPassword = view.findViewById<EditText>(R.id.etDialogConfirmPassword)
        val tvPasswordError = view.findViewById<TextView>(R.id.tvDialogPasswordError)
        val layoutStrength = view.findViewById<View?>(R.id.layoutDialogPasswordStrength)
        val tvMatchPill = view.findViewById<TextView?>(R.id.tvDialogPasswordMatchPill)

        if (layoutStrength != null) {
            com.example.btproject2.utils.PasswordStrengthMeterBinder(
                container = layoutStrength,
                etPassword = etNewPassword,
                etConfirmPassword = etConfirmPassword,
                tvMatchPill = tvMatchPill
            )
        }

        etCurrentPassword.doOnTextChanged { _, _, _, _ -> tvPasswordError.visibility = View.GONE }
        etNewPassword.doOnTextChanged { _, _, _, _ -> tvPasswordError.visibility = View.GONE }
        etConfirmPassword.doOnTextChanged { _, _, _, _ -> tvPasswordError.visibility = View.GONE }

        val dialog = com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setView(view)
            .setPositiveButton("Update Password", null)
            .setNegativeButton("Cancel", null)
            .create()

        dialog.setOnShowListener {
            val positiveBtn = dialog.findViewById<View>(R.id.btnModalPositive) ?: dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            positiveBtn.setOnClickListener {
                val currentPass = etCurrentPassword.text.toString().trim()
                val newPass = etNewPassword.text.toString().trim()
                val confirmPass = etConfirmPassword.text.toString().trim()

                val validationErr = com.example.btproject2.utils.EmailPrivacyMasker.validatePasswordChange(
                    currentPassword = currentPass,
                    newPassword = newPass,
                    confirmPassword = confirmPass
                )
                if (validationErr != null) {
                    tvPasswordError.visibility = View.VISIBLE
                    tvPasswordError.text = validationErr
                    return@setOnClickListener
                }

                tvPasswordError.visibility = View.GONE
                positiveBtn.isEnabled = false

                authHelper.reauthenticateWithPassword(
                    password = currentPass,
                    onSuccess = {
                        authHelper.updatePassword(
                            newPassword = newPass,
                            onSuccess = {
                                KinTraceAlert.show(this, "Password updated successfully!")
                                firestoreHelper.logUserPlatformTrail(
                                    actionType = "PASSWORD_CHANGED",
                                    category = "ACCOUNTS",
                                    details = "User {user} updated their account password."
                                )
                                val currentUserId = authHelper.getCurrentUserId().orEmpty()
                                if (currentUserId.isNotEmpty()) {
                                    val notif = com.example.btproject2.utils.NotificationHelper.createPasswordChangedNotification(
                                        userId = currentUserId,
                                        treeId = treeId.ifEmpty { "system" }
                                    )
                                    firestoreHelper.addNotification(notif)
                                }
                                dialog.dismiss()
                            },
                            onFailure = { err ->
                                positiveBtn.isEnabled = true
                                tvPasswordError.visibility = View.VISIBLE
                                tvPasswordError.text = err.message ?: "Failed to update password. Please try again."
                            }
                        )
                    },
                    onFailure = { err ->
                        positiveBtn.isEnabled = true
                        tvPasswordError.visibility = View.VISIBLE
                        tvPasswordError.text = com.example.btproject2.utils.EmailPrivacyMasker.friendlyReauthError(err)
                    }
                )
            }
        }

        dialog.show()
    }

    // ══════════════════════════════════════════════════════════════
    // CLAN BUILDER QUEST HUD (PHASE 2 ONBOARDING)
    // ══════════════════════════════════════════════════════════════

    private fun setupQuestHud() {
        val cardQuestHud = findViewById<View?>(R.id.cardQuestHud) ?: return
        val btnToggleCollapse = findViewById<TextView?>(R.id.btnToggleQuestCollapse)
        val btnRootsAction = findViewById<Button?>(R.id.btnQuestRootsAction)
        val btnAddMember = findViewById<Button?>(R.id.btnQuestAddMember)
        val btnOpenCanvas = findViewById<Button?>(R.id.btnQuestOpenCanvas)
        val btnShareCode = findViewById<Button?>(R.id.btnQuestShareCode)
        val btnDismiss = findViewById<Button?>(R.id.btnDismissQuest)

        btnToggleCollapse?.setOnClickListener {
            val currentState = OnboardingPreferences.getOnboardingState(this)
            val newCollapsed = !currentState.isQuestCollapsed
            OnboardingPreferences.setQuestCollapsed(this, newCollapsed)
            refreshQuestHudUi()
        }

        btnRootsAction?.setOnClickListener {
            if (userOwnedTrees.isEmpty() && treeId.isEmpty()) {
                startActivity(Intent(this, CreateTreeActivity::class.java))
            } else {
                OnboardingPreferences.setMilestoneRoots(this, true)
                refreshQuestHudUi()
            }
        }

        btnAddMember?.setOnClickListener {
            if (treeId.isEmpty()) {
                KinTraceAlert.show(this, "Create or join a family tree first to add relatives.")
                startActivity(Intent(this, CreateTreeActivity::class.java))
            } else {
                val intent = Intent(this, AddMemberActivity::class.java).apply {
                    putExtra("TREE_ID", treeId)
                }
                startActivity(intent)
            }
        }

        btnOpenCanvas?.setOnClickListener {
            if (treeId.isEmpty() && userOwnedTrees.isEmpty()) {
                KinTraceAlert.show(this, "Create or join a family tree first to inspect the canvas.")
                startActivity(Intent(this, CreateTreeActivity::class.java))
            } else {
                OnboardingPreferences.setMilestoneCanvasInspected(this, true)
                val currentUserId = authHelper.getCurrentUserId().orEmpty()
                if (currentUserId.isNotEmpty()) {
                    firestoreHelper.saveOnboardingState(
                        currentUserId,
                        OnboardingPreferences.getOnboardingState(this)
                    )
                }
                refreshQuestHudUi()
                val intent = Intent(this, FamilyTreeActivity::class.java).apply {
                    if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
                }
                startActivity(intent)
            }
        }

        btnShareCode?.setOnClickListener {
            shareOrCopyTreeInviteCode()
        }

        btnDismiss?.setOnClickListener {
            OnboardingPreferences.setQuestDismissed(this, true)
            val currentUserId = authHelper.getCurrentUserId().orEmpty()
            if (currentUserId.isNotEmpty()) {
                firestoreHelper.saveOnboardingState(
                    currentUserId,
                    OnboardingPreferences.getOnboardingState(this)
                )
            }
            cardQuestHud.visibility = View.GONE
            KinTraceAlert.show(this, "Clan Quest completed and archived!")
        }

        refreshQuestHudUi()
    }

    private fun refreshQuestHudUi(memberCount: Int? = null) {
        val cardQuestHud = findViewById<View?>(R.id.cardQuestHud) ?: return
        // Legacy Clan Builder Quest HUD is retired in favor of KinAcademy & Quick Start Tour
        cardQuestHud.visibility = View.GONE
        return

        val state = OnboardingPreferences.getOnboardingState(this)

        val hasTree = userOwnedTrees.isNotEmpty() || treeId.isNotEmpty()
        if (hasTree && !state.questRootsCompleted) {
            state.questRootsCompleted = true
            OnboardingPreferences.setMilestoneRoots(this, true)
        } else if (!hasTree && state.questRootsCompleted) {
            state.questRootsCompleted = false
            OnboardingPreferences.setMilestoneRoots(this, false)
        }

        if (memberCount != null) {
            if (memberCount >= 2 && !state.questTwoMembersCompleted) {
                state.questTwoMembersCompleted = true
                OnboardingPreferences.setMilestoneTwoMembers(this, true)
            } else if (memberCount < 2 && state.questTwoMembersCompleted) {
                state.questTwoMembersCompleted = false
                OnboardingPreferences.setMilestoneTwoMembers(this, false)
            }
        }

        val percent = state.getProgressPercentage()

        val tvPercent = findViewById<TextView?>(R.id.tvQuestPercent)
        val progressBar = findViewById<ProgressBar?>(R.id.progressQuestBar)
        val layoutBody = findViewById<View?>(R.id.layoutQuestBody)
        val btnToggleCollapse = findViewById<TextView?>(R.id.btnToggleQuestCollapse)
        val layoutCelebration = findViewById<View?>(R.id.layoutQuestCelebration)

        tvPercent?.text = "$percent%"
        progressBar?.progress = percent

        if (state.isQuestCollapsed) {
            layoutBody?.visibility = View.GONE
            btnToggleCollapse?.text = "▲ Show"
        } else {
            layoutBody?.visibility = View.VISIBLE
            btnToggleCollapse?.text = "▼ Hide"
        }

        // Milestone 1: Roots
        val tvM1Check = findViewById<TextView?>(R.id.tvMilestone1Check)
        val btnM1Action = findViewById<Button?>(R.id.btnQuestRootsAction)
        if (state.questRootsCompleted) {
            tvM1Check?.text = "✓"
            tvM1Check?.setTextColor(ContextCompat.getColor(this, R.color.primary))
            btnM1Action?.visibility = View.GONE
        } else {
            tvM1Check?.text = "○"
            tvM1Check?.setTextColor(ContextCompat.getColor(this, R.color.text_hint))
            btnM1Action?.visibility = View.VISIBLE
        }

        // Milestone 2: 2 Relatives
        val tvM2Check = findViewById<TextView?>(R.id.tvMilestone2Check)
        val tvM2Title = findViewById<TextView?>(R.id.tvMilestone2Title)
        val btnM2Action = findViewById<Button?>(R.id.btnQuestAddMember)
        val count = memberCount ?: if (state.questTwoMembersCompleted) 2 else 0
        if (state.questTwoMembersCompleted) {
            tvM2Check?.text = "✓"
            tvM2Check?.setTextColor(ContextCompat.getColor(this, R.color.primary))
            tvM2Title?.text = "2. Add 2 Immediate Relatives (2/2)"
            btnM2Action?.visibility = View.GONE
        } else {
            tvM2Check?.text = "○"
            tvM2Check?.setTextColor(ContextCompat.getColor(this, R.color.text_hint))
            tvM2Title?.text = "2. Add 2 Immediate Relatives ($count/2)"
            btnM2Action?.visibility = View.VISIBLE
        }

        // Milestone 3: Canvas
        val tvM3Check = findViewById<TextView?>(R.id.tvMilestone3Check)
        val btnM3Action = findViewById<Button?>(R.id.btnQuestOpenCanvas)
        if (state.questCanvasInspected) {
            tvM3Check?.text = "✓"
            tvM3Check?.setTextColor(ContextCompat.getColor(this, R.color.primary))
            btnM3Action?.visibility = View.GONE
        } else {
            tvM3Check?.text = "○"
            tvM3Check?.setTextColor(ContextCompat.getColor(this, R.color.text_hint))
            btnM3Action?.visibility = View.VISIBLE
        }

        // Milestone 4: Share Code
        val tvM4Check = findViewById<TextView?>(R.id.tvMilestone4Check)
        val btnM4Action = findViewById<Button?>(R.id.btnQuestShareCode)
        if (state.questCodeShared) {
            tvM4Check?.text = "✓"
            tvM4Check?.setTextColor(ContextCompat.getColor(this, R.color.primary))
            btnM4Action?.visibility = View.GONE
        } else {
            tvM4Check?.text = "○"
            tvM4Check?.setTextColor(ContextCompat.getColor(this, R.color.text_hint))
            btnM4Action?.visibility = View.VISIBLE
        }

        // 100% Celebration Banner
        if (state.isAllCompleted()) {
            layoutCelebration?.visibility = View.VISIBLE
        } else {
            layoutCelebration?.visibility = View.GONE
        }
    }

    private fun shareOrCopyTreeInviteCode() {
        if (!currentEffectiveRole.isOwnerOrCoOwner) {
            KinTraceAlert.show(this, "Only the Tree Owner or Co-Owner can view or share the clan invite code.")
            return
        }
        val currentTree = userOwnedTrees.firstOrNull { it.id == treeId }
            ?: userOwnedTrees.firstOrNull()
        val code = currentTree?.inviteCode.orEmpty()
        if (code.isNotEmpty()) {
            val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val clip = android.content.ClipData.newPlainText("Clan Invite Code", code)
            clipboard.setPrimaryClip(clip)

            OnboardingPreferences.setMilestoneCodeShared(this, true)
            val currentUserId = authHelper.getCurrentUserId().orEmpty()
            if (currentUserId.isNotEmpty()) {
                firestoreHelper.saveOnboardingState(
                    currentUserId,
                    OnboardingPreferences.getOnboardingState(this)
                )
            }
            refreshQuestHudUi()

            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                .setTitle("Clan Invite Code: $code")
                .setMessage("Your 6-character clan code has been copied to your clipboard!\n\nShare this code with family members so they can join your tree.")
                .setPositiveButton("Share via App...") { _, _ ->
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Join our KinTrace family tree")
                        putExtra(Intent.EXTRA_TEXT, "Join our family tree on KinTrace using our clan invite code: $code")
                    }
                    startActivity(Intent.createChooser(shareIntent, "Share Clan Code"))
                }
                .setNegativeButton("Done", null)
                .show()
        } else {
            KinTraceAlert.show(this, "Create or select a family tree first to share its invite code.")
        }
    }

    private fun updateMaintenanceBannerUi(announcement: com.example.btproject2.models.SystemAnnouncement?) {
        val banner = findViewById<View?>(R.id.cardMaintenanceBanner) ?: return
        val badge = findViewById<TextView?>(R.id.tvNoticeSeverityBadge)
        val headline = findViewById<TextView?>(R.id.tvNoticeHeadline)
        val body = findViewById<TextView?>(R.id.tvNoticeBody)
        val btnDismiss = findViewById<View?>(R.id.btnDismissNoticeBanner)

        val isDismissed = announcement != null && com.example.btproject2.utils.AnnouncementPreferences.isDismissed(
            this,
            announcement.id,
            announcement.createdAt
        )
        val isExpired = announcement?.isExpired ?: false

        if (announcement == null || !announcement.isActive || isExpired || isDismissed || isBannerDismissedSession) {
            banner.visibility = View.GONE
            return
        }

        headline?.text = announcement.title
        body?.text = announcement.message

        when {
            announcement.isLockdown -> {
                badge?.text = "⛔ CRITICAL LOCKDOWN"
                badge?.setTextColor(ContextCompat.getColor(this, R.color.danger))
            }
            announcement.isWarning -> {
                badge?.text = "⚠️ SYSTEM ADVISORY"
                badge?.setTextColor(ContextCompat.getColor(this, R.color.warning))
            }
            else -> {
                badge?.text = "ℹ️ SYSTEM NOTICE"
                badge?.setTextColor(ContextCompat.getColor(this, R.color.info))
            }
        }

        btnDismiss?.setOnClickListener {
            isBannerDismissedSession = true
            com.example.btproject2.utils.AnnouncementPreferences.setDismissed(
                this,
                announcement.id,
                announcement.createdAt
            )
            banner.visibility = View.GONE
            KinTraceAlert.show(this, "Advisory dismissed. View anytime in Notifications (🔔)")
        }

        banner.visibility = View.VISIBLE
    }

    private fun refreshNotificationBadge() {
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        val ann = currentAnnouncement
        val hasUnreadAdvisory = ann != null && ann.isActive && !ann.isExpired &&
            !com.example.btproject2.utils.AnnouncementPreferences.isAdvisoryReadInNotifications(this, ann.id, ann.createdAt)

        val targetTreeId = treeId.ifEmpty { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this) }
        if (targetTreeId.isEmpty()) {
            viewNotifBadge.visibility = if (hasUnreadAdvisory) View.VISIBLE else View.GONE
            return
        }

        firestoreHelper.getUnreadNotificationCount(targetTreeId, currentUserId,
            onSuccess = { count ->
                viewNotifBadge.visibility = if (count > 0 || hasUnreadAdvisory) View.VISIBLE else View.GONE
            },
            onFailure = {
                viewNotifBadge.visibility = if (hasUnreadAdvisory) View.VISIBLE else View.GONE
            }
        )
    }
}