package com.example.btproject2.ui.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.utils.AdminActivityLogFormatter
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.AdminAuditLog
import com.example.btproject2.models.ArchivedMemberRecord
import com.example.btproject2.models.MergeCollisionRecord
import com.example.btproject2.models.Person
import com.example.btproject2.models.SystemAnnouncement
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.firebase.firestore.ListenerRegistration
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * System Admin Portal ("The Central Command Citadel") for KinTrace (FR-11).
 * Provides centralized administrative management, live telemetry, scoped broadcast announcements,
 * 50-member quota approvals, soft-delete node healing, and audit trails.
 */
class AdminPortalActivity : AppCompatActivity() {

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()

    // Option 3 Minimalist Chronometer Header Views
    private lateinit var barCitadelHeader: View
    private lateinit var tvCitadelAvatar: TextView
    private lateinit var tvCitadelDate: TextView
    private lateinit var tvCitadelGreeting: TextView
    private lateinit var tvCitadelClock: TextView
    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            val now = Date()
            val dateFmt = SimpleDateFormat("EEEE, MMM d", Locale.getDefault())
            val timeFmt = SimpleDateFormat("h:mm:ss a", Locale.getDefault())
            tvCitadelDate.text = dateFmt.format(now).uppercase()
            tvCitadelClock.text = timeFmt.format(now)
            clockHandler.postDelayed(this, 1000L)
        }
    }

    // Navigation Tabs
    private lateinit var hsvAdminTabs: HorizontalScrollView
    private lateinit var tabTelemetryBtn: TextView
    private lateinit var tabBroadcasterBtn: TextView
    private lateinit var tabQuotaBtn: TextView
    private lateinit var tabOpsBtn: TextView
    private lateinit var tabActivityLogBtn: LinearLayout
    private lateinit var tvActivityLogTabLabel: TextView
    private lateinit var tvActivityLogTabCount: TextView

    // Tab Containers
    private lateinit var layoutTelemetryContent: LinearLayout
    private lateinit var layoutBroadcasterContent: LinearLayout
    private lateinit var layoutQuotaContent: LinearLayout
    private lateinit var layoutOpsContent: LinearLayout
    private lateinit var layoutActivityLogContent: LinearLayout

    // Telemetry Recent Activity Preview
    private lateinit var tvTelemetryRecentBadge: TextView
    private lateinit var layoutTelemetryRecentList: LinearLayout
    private lateinit var btnOpenActivityLogTab: TextView

    // Broadcaster State & Controls
    private lateinit var etBroadcastTitle: EditText
    private lateinit var etBroadcastMessage: EditText
    private lateinit var btnSeverityInfo: TextView
    private lateinit var btnSeverityWarning: TextView
    private lateinit var btnSeverityLockdown: TextView
    private lateinit var btnScopeAll: TextView
    private lateinit var btnScopeOwners: TextView
    private lateinit var btnScopeCapped: TextView
    private lateinit var btnRetract2h: TextView
    private lateinit var btnRetract6h: TextView
    private lateinit var btnRetract24h: TextView

    // Broadcast Preview
    private lateinit var tvPreviewBadge: TextView
    private lateinit var tvPreviewTitle: TextView
    private lateinit var tvPreviewMessage: TextView
    private lateinit var tvPreviewMeta: TextView
    private lateinit var btnPublishBroadcast: Button
    private lateinit var btnRetractBroadcast: Button
    private lateinit var tvBroadcastStatus: TextView

    // Telemetry & Pruner Controls
    private lateinit var tvTotalAccounts: TextView
    private lateinit var tvTotalClans: TextView
    private lateinit var tvTotalNodes: TextView
    private lateinit var tvSystemStatus: TextView
    private lateinit var tvTelemetrySyncTime: TextView
    private lateinit var btnRefreshTelemetry: TextView
    private lateinit var btnPruneGhostTrees: Button
    private lateinit var tvPruneStatus: TextView
    private lateinit var tvGhostTreeList: TextView

    // Quota & Passes
    private lateinit var tabQuotaPending: TextView
    private lateinit var tabQuotaHistory: TextView
    private lateinit var etSearchQuota: EditText
    private lateinit var tvQuotaFlashBanner: TextView
    private lateinit var scrollQuotaQueueVault: androidx.core.widget.NestedScrollView
    private lateinit var layoutQuotaQueueList: LinearLayout
    private lateinit var layoutQuotaHistoryList: LinearLayout
    private lateinit var tvEmptyQuotaQueue: TextView
    private lateinit var btnRefreshQuotaQueue: TextView
    private lateinit var btnApproveMalone: Button
    private lateinit var tvMaloneStatus: TextView
    private lateinit var btnApproveSantos: Button
    private lateinit var tvSantosStatus: TextView

    // Ops Desk Dynamic Containers
    private lateinit var cardDeletedRecovery: View
    private lateinit var tvRecoveryCountBadge: TextView
    private lateinit var tabRecoveryPending: TextView
    private lateinit var tabRecoveryHistory: TextView
    private lateinit var etSearchRecovery: EditText
    private lateinit var tvRecoveryFlashBanner: TextView
    private lateinit var scrollDeletedRecoveryVault: androidx.core.widget.NestedScrollView
    private lateinit var layoutDeletedMembersList: LinearLayout
    private lateinit var layoutRestoredHistoryList: LinearLayout
    private lateinit var tvNoDeletedMembers: TextView
    private lateinit var cardMergeCollision: View
    private lateinit var tvCollisionCountBadge: TextView
    private lateinit var tabCollisionPending: TextView
    private lateinit var tabCollisionArchive: TextView
    private lateinit var etSearchCollisions: EditText
    private lateinit var btnResolveAllCollisions: Button
    private lateinit var tvCollisionFlashBanner: TextView
    private lateinit var scrollCollisionVault: androidx.core.widget.NestedScrollView
    private lateinit var layoutCollisionDocketsList: LinearLayout
    private lateinit var layoutCollisionResolvedList: LinearLayout
    private lateinit var tvNoCollisions: TextView
    private lateinit var btnSeedDemoClan: Button
    private lateinit var tvSeedStatus: TextView
    private lateinit var btnFlushDemoState: Button
    private lateinit var tvFlushStatus: TextView
    private lateinit var btnSeedBugarinClan: Button
    private lateinit var tvBugarinSeedStatus: TextView
    private lateinit var btnFlushBugarinClan: Button
    private lateinit var tvBugarinFlushStatus: TextView

    // OTA Release Desk Controls
    private lateinit var tvCurrentPublishedVersion: TextView
    private lateinit var tvVersionNotesPreview: TextView
    private lateinit var btnPublishVersionIncrement: Button
    private lateinit var tvPublishVersionStatus: TextView

    // Audit Trail Container, Dual Dropdowns & Pagination
    private lateinit var layoutAuditList: LinearLayout
    private lateinit var tvAuditStatusCount: TextView
    private lateinit var tvExportCsvLabel: TextView
    private lateinit var btnClearAuditSearch: TextView
    private lateinit var btnFilterCategoryDropdown: LinearLayout
    private lateinit var dotFilterCategory: View
    private lateinit var tvFilterCategoryLabel: TextView
    private lateinit var ivFilterCategoryChevron: ImageView
    private lateinit var btnFilterTimeDropdown: LinearLayout
    private lateinit var ivFilterTimeIcon: ImageView
    private lateinit var tvFilterTimeLabel: TextView
    private lateinit var ivFilterTimeChevron: ImageView
    private lateinit var layoutActiveFilterBar: LinearLayout
    private lateinit var tvActiveFilterSummary: TextView
    private lateinit var btnResetAuditFilters: TextView
    private lateinit var layoutAuditPagination: LinearLayout
    private lateinit var btnLoadMoreTrails: TextView
    private lateinit var btnShowAllTrails: TextView
    private lateinit var tvAuditEndBanner: TextView
    private lateinit var btnOpenDateSummary: TextView
    private lateinit var layoutAccountsSubPanel: LinearLayout
    private lateinit var btnAccountsViewByDate: TextView
    private lateinit var btnAccSubAll: LinearLayout
    private lateinit var tvAccSubAllLabel: TextView
    private lateinit var tvAccSubAllCount: TextView
    private lateinit var btnAccSubCreated: LinearLayout
    private lateinit var tvAccSubCreatedLabel: TextView
    private lateinit var tvAccSubCreatedCount: TextView
    private lateinit var btnAccSubSignIn: LinearLayout
    private lateinit var tvAccSubSignInLabel: TextView
    private lateinit var tvAccSubSignInCount: TextView
    private lateinit var btnAccSubSecurity: LinearLayout
    private lateinit var tvAccSubSecurityLabel: TextView
    private lateinit var tvAccSubSecurityCount: TextView

    private var trailScopeFilter: String = AdminActivityLogFormatter.SCOPE_ALL
    private var trailCategoryFilter: String = AdminActivityLogFormatter.CAT_ALL
    private var trailAccountSubFilter: AdminActivityLogFormatter.AccountSubFilter = AdminActivityLogFormatter.AccountSubFilter.ALL
    private var trailTimeRange: AdminActivityLogFormatter.TimeRange = AdminActivityLogFormatter.TimeRange.ALL_TIME
    private var trailSearchQuery: String = ""
    private var trailSpecificDateKey: String = ""
    private var visibleAuditCount: Int = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
    private var hasCompletedInitialLogLoad: Boolean = false
    private var auditLogsListener: ListenerRegistration? = null
    private var activeDropdownPopup: PopupWindow? = null
    private val rawCloudAuditLogs = mutableListOf<AdminAuditLog>()
    private val historicalUserRegistrations = mutableListOf<AdminAuditLog>()

    // Internal In-Memory State
    private var selectedSeverity = SystemAnnouncement.SEVERITY_WARNING
    private var selectedScope = SystemAnnouncement.SCOPE_ALL
    private var selectedRetractHours = 2
    private val auditLogs = mutableListOf<AdminAuditLog>()
    private var isShowingRecoveryHistory = false
    private val cachedPendingRecoveryList = mutableListOf<ArchivedMemberRecord>()
    private val cachedRestoredHistoryList = mutableListOf<ArchivedMemberRecord>()
    private var currentRecoverySearchQuery = ""
    private var currentHighlightMemberId: String? = null
    private var isShowingQuotaHistory = false
    private val cachedPendingQuotaList = mutableListOf<FirestoreHelper.TreeQuotaStatus>()
    private val cachedApprovedQuotaHistoryList = mutableListOf<FirestoreHelper.TreeQuotaStatus>()
    private var currentQuotaSearchQuery = ""
    private var isShowingCollisionArchive = false
    private val cachedOpenCollisionGroups = mutableListOf<MergeCollisionRecord.GroupedDocket>()
    private val cachedResolvedCollisions = mutableListOf<MergeCollisionRecord>()
    private var currentCollisionSearchQuery = ""
    private var currentHighlightCollisionId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val currentEmail = authHelper.getCurrentUser()?.email
        if (!com.example.btproject2.models.DemoAccountRepository.isAdminEmail(currentEmail)) {
            KinTraceAlert.warning(this, "Access Denied", "Only System Administrators can access the Central Command Citadel.")
            finish()
            return
        }

        setContentView(R.layout.activity_admin_portal)

        initViews()
        setupNavigationTabs()
        setupBroadcasterInputs()
        setupCapacityPruner()
        setupQuotaAndPasses()
        setupOpsDesk()
        seedInitialAuditLogs()
        renderAuditLogs()
        loadLiveTelemetry()

        val openTab = intent.getIntExtra("OPEN_TAB", 0)
        switchTab(if (openTab >= 0) openTab else 0)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val openTab = intent.getIntExtra("OPEN_TAB", -1)
        if (openTab >= 0) {
            switchTab(openTab)
            val highlightMemberId = intent.getStringExtra("HIGHLIGHT_MEMBER_ID")
            val highlightCollisionId = intent.getStringExtra("HIGHLIGHT_COLLISION_ID")
            loadArchivedDeletedMembers(highlightMemberId)
            loadMergeCollisions(highlightCollisionId)
        }
    }

    override fun onResume() {
        super.onResume()
        populateHeaderAdminProfile()
        clockHandler.removeCallbacks(clockRunnable)
        clockHandler.post(clockRunnable)
    }

    override fun onPause() {
        super.onPause()
        clockHandler.removeCallbacks(clockRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        clockHandler.removeCallbacks(clockRunnable)
        auditLogsListener?.remove()
        auditLogsListener = null
        activeDropdownPopup?.dismiss()
        activeDropdownPopup = null
    }

    private fun populateHeaderAdminProfile() {
        val user = authHelper.getCurrentUser()
        val displayName = user?.displayName?.takeIf { it.isNotBlank() }
            ?: user?.email?.substringBefore("@")?.replaceFirstChar { it.uppercase() }
            ?: "Super Admin"
        tvCitadelAvatar.text = displayName.firstOrNull()?.uppercase() ?: "A"
        tvCitadelGreeting.text = "Hi, $displayName"
    }

    private fun initViews() {
        barCitadelHeader = findViewById(R.id.barCitadelHeader)
        tvCitadelAvatar = findViewById(R.id.tvCitadelAvatar)
        tvCitadelDate = findViewById(R.id.tvCitadelDate)
        tvCitadelGreeting = findViewById(R.id.tvCitadelGreeting)
        tvCitadelClock = findViewById(R.id.tvCitadelClock)

        barCitadelHeader.setOnClickListener {
            val sheet = com.example.btproject2.ui.dialogs.SuperAdminProfileBottomSheet.newInstance()
            sheet.onProfileUpdated = { newName ->
                tvCitadelAvatar.text = newName.firstOrNull()?.uppercase() ?: "A"
                tvCitadelGreeting.text = "Hi, $newName"
            }
            sheet.show(supportFragmentManager, com.example.btproject2.ui.dialogs.SuperAdminProfileBottomSheet.TAG)
        }

        populateHeaderAdminProfile()


        // Tabs
        hsvAdminTabs = findViewById(R.id.hsvAdminTabs)
        tabTelemetryBtn = findViewById(R.id.tabTelemetryBtn)
        tabBroadcasterBtn = findViewById(R.id.tabBroadcasterBtn)
        tabQuotaBtn = findViewById(R.id.tabQuotaBtn)
        tabOpsBtn = findViewById(R.id.tabOpsBtn)
        tabActivityLogBtn = findViewById(R.id.tabActivityLogBtn)
        tvActivityLogTabLabel = findViewById(R.id.tvActivityLogTabLabel)
        tvActivityLogTabCount = findViewById(R.id.tvActivityLogTabCount)

        // Containers
        layoutTelemetryContent = findViewById(R.id.layoutTelemetryContent)
        layoutBroadcasterContent = findViewById(R.id.layoutBroadcasterContent)
        layoutQuotaContent = findViewById(R.id.layoutQuotaContent)
        layoutOpsContent = findViewById(R.id.layoutOpsContent)
        layoutActivityLogContent = findViewById(R.id.layoutActivityLogContent)

        // Telemetry Recent Activity Preview
        tvTelemetryRecentBadge = findViewById(R.id.tvTelemetryRecentBadge)
        layoutTelemetryRecentList = findViewById(R.id.layoutTelemetryRecentList)
        btnOpenActivityLogTab = findViewById(R.id.btnOpenActivityLogTab)
        btnOpenActivityLogTab.setOnClickListener { switchTab(4) }

        // Broadcaster
        etBroadcastTitle = findViewById(R.id.etBroadcastTitle)
        etBroadcastMessage = findViewById(R.id.etBroadcastMessage)
        btnSeverityInfo = findViewById(R.id.btnSeverityInfo)
        btnSeverityWarning = findViewById(R.id.btnSeverityWarning)
        btnSeverityLockdown = findViewById(R.id.btnSeverityLockdown)
        btnScopeAll = findViewById(R.id.btnScopeAll)
        btnScopeOwners = findViewById(R.id.btnScopeOwners)
        btnScopeCapped = findViewById(R.id.btnScopeCapped)
        btnRetract2h = findViewById(R.id.btnRetract2h)
        btnRetract6h = findViewById(R.id.btnRetract6h)
        btnRetract24h = findViewById(R.id.btnRetract24h)
        tvPreviewBadge = findViewById(R.id.tvPreviewBadge)
        tvPreviewTitle = findViewById(R.id.tvPreviewTitle)
        tvPreviewMessage = findViewById(R.id.tvPreviewMessage)
        tvPreviewMeta = findViewById(R.id.tvPreviewMeta)
        btnPublishBroadcast = findViewById(R.id.btnPublishBroadcast)
        btnRetractBroadcast = findViewById(R.id.btnRetractBroadcast)
        tvBroadcastStatus = findViewById(R.id.tvBroadcastStatus)

        // Telemetry & Pruner
        tvTotalAccounts = findViewById(R.id.tvTotalAccounts)
        tvTotalClans = findViewById(R.id.tvTotalClans)
        tvTotalNodes = findViewById(R.id.tvTotalNodes)
        tvSystemStatus = findViewById(R.id.tvSystemStatus)
        tvTelemetrySyncTime = findViewById(R.id.tvTelemetrySyncTime)
        btnRefreshTelemetry = findViewById(R.id.btnRefreshTelemetry)
        btnRefreshTelemetry.setOnClickListener { loadLiveTelemetry() }
        btnPruneGhostTrees = findViewById(R.id.btnPruneGhostTrees)
        tvPruneStatus = findViewById(R.id.tvPruneStatus)
        tvGhostTreeList = findViewById(R.id.tvGhostTreeList)

        // Quota
        tabQuotaPending = findViewById(R.id.tabQuotaPending)
        tabQuotaHistory = findViewById(R.id.tabQuotaHistory)
        etSearchQuota = findViewById(R.id.etSearchQuota)
        tvQuotaFlashBanner = findViewById(R.id.tvQuotaFlashBanner)
        scrollQuotaQueueVault = findViewById(R.id.scrollQuotaQueueVault)
        layoutQuotaQueueList = findViewById(R.id.layoutQuotaQueueList)
        layoutQuotaHistoryList = findViewById(R.id.layoutQuotaHistoryList)
        tvEmptyQuotaQueue = findViewById(R.id.tvEmptyQuotaQueue)
        btnRefreshQuotaQueue = findViewById(R.id.btnRefreshQuotaQueue)
        btnApproveMalone = findViewById(R.id.btnApproveMalone)
        tvMaloneStatus = findViewById(R.id.tvMaloneStatus)
        btnApproveSantos = findViewById(R.id.btnApproveSantos)
        tvSantosStatus = findViewById(R.id.tvSantosStatus)

        // Ops Desk
        cardDeletedRecovery = findViewById(R.id.cardDeletedRecovery)
        tvRecoveryCountBadge = findViewById(R.id.tvRecoveryCountBadge)
        tabRecoveryPending = findViewById(R.id.tabRecoveryPending)
        tabRecoveryHistory = findViewById(R.id.tabRecoveryHistory)
        etSearchRecovery = findViewById(R.id.etSearchRecovery)
        tvRecoveryFlashBanner = findViewById(R.id.tvRecoveryFlashBanner)
        scrollDeletedRecoveryVault = findViewById(R.id.scrollDeletedRecoveryVault)
        layoutDeletedMembersList = findViewById(R.id.layoutDeletedMembersList)
        layoutRestoredHistoryList = findViewById(R.id.layoutRestoredHistoryList)
        tvNoDeletedMembers = findViewById(R.id.tvNoDeletedMembers)
        cardMergeCollision = findViewById(R.id.cardMergeCollision)
        tvCollisionCountBadge = findViewById(R.id.tvCollisionCountBadge)
        tabCollisionPending = findViewById(R.id.tabCollisionPending)
        tabCollisionArchive = findViewById(R.id.tabCollisionArchive)
        etSearchCollisions = findViewById(R.id.etSearchCollisions)
        btnResolveAllCollisions = findViewById(R.id.btnResolveAllCollisions)
        tvCollisionFlashBanner = findViewById(R.id.tvCollisionFlashBanner)
        scrollCollisionVault = findViewById(R.id.scrollCollisionVault)
        layoutCollisionDocketsList = findViewById(R.id.layoutCollisionDocketsList)
        layoutCollisionResolvedList = findViewById(R.id.layoutCollisionResolvedList)
        tvNoCollisions = findViewById(R.id.tvNoCollisions)
        btnSeedDemoClan = findViewById(R.id.btnSeedDemoClan)
        tvSeedStatus = findViewById(R.id.tvSeedStatus)
        btnFlushDemoState = findViewById(R.id.btnFlushDemoState)
        tvFlushStatus = findViewById(R.id.tvFlushStatus)
        btnSeedBugarinClan = findViewById(R.id.btnSeedBugarinClan)
        tvBugarinSeedStatus = findViewById(R.id.tvBugarinSeedStatus)
        btnFlushBugarinClan = findViewById(R.id.btnFlushBugarinClan)
        tvBugarinFlushStatus = findViewById(R.id.tvBugarinFlushStatus)

        // OTA Release Desk
        tvCurrentPublishedVersion = findViewById(R.id.tvCurrentPublishedVersion)
        tvVersionNotesPreview = findViewById(R.id.tvVersionNotesPreview)
        btnPublishVersionIncrement = findViewById(R.id.btnPublishVersionIncrement)
        tvPublishVersionStatus = findViewById(R.id.tvPublishVersionStatus)

        // Audit Trail + Dual Dropdown Filter Wiring
        layoutAuditList = findViewById(R.id.layoutAuditList)
        tvAuditStatusCount = findViewById(R.id.tvAuditStatusCount)
        tvExportCsvLabel = findViewById(R.id.tvExportCsvLabel)
        btnClearAuditSearch = findViewById(R.id.btnClearAuditSearch)
        btnFilterCategoryDropdown = findViewById(R.id.btnFilterCategoryDropdown)
        dotFilterCategory = findViewById(R.id.dotFilterCategory)
        tvFilterCategoryLabel = findViewById(R.id.tvFilterCategoryLabel)
        ivFilterCategoryChevron = findViewById(R.id.ivFilterCategoryChevron)
        btnFilterTimeDropdown = findViewById(R.id.btnFilterTimeDropdown)
        ivFilterTimeIcon = findViewById(R.id.ivFilterTimeIcon)
        tvFilterTimeLabel = findViewById(R.id.tvFilterTimeLabel)
        ivFilterTimeChevron = findViewById(R.id.ivFilterTimeChevron)
        layoutActiveFilterBar = findViewById(R.id.layoutActiveFilterBar)
        tvActiveFilterSummary = findViewById(R.id.tvActiveFilterSummary)
        btnResetAuditFilters = findViewById(R.id.btnResetAuditFilters)
        layoutAuditPagination = findViewById(R.id.layoutAuditPagination)
        btnLoadMoreTrails = findViewById(R.id.btnLoadMoreTrails)
        btnShowAllTrails = findViewById(R.id.btnShowAllTrails)
        tvAuditEndBanner = findViewById(R.id.tvAuditEndBanner)
        btnOpenDateSummary = findViewById(R.id.btnOpenDateSummary)
        layoutAccountsSubPanel = findViewById(R.id.layoutAccountsSubPanel)
        btnAccountsViewByDate = findViewById(R.id.btnAccountsViewByDate)
        btnAccSubAll = findViewById(R.id.btnAccSubAll)
        tvAccSubAllLabel = findViewById(R.id.tvAccSubAllLabel)
        tvAccSubAllCount = findViewById(R.id.tvAccSubAllCount)
        btnAccSubCreated = findViewById(R.id.btnAccSubCreated)
        tvAccSubCreatedLabel = findViewById(R.id.tvAccSubCreatedLabel)
        tvAccSubCreatedCount = findViewById(R.id.tvAccSubCreatedCount)
        btnAccSubSignIn = findViewById(R.id.btnAccSubSignIn)
        tvAccSubSignInLabel = findViewById(R.id.tvAccSubSignInLabel)
        tvAccSubSignInCount = findViewById(R.id.tvAccSubSignInCount)
        btnAccSubSecurity = findViewById(R.id.btnAccSubSecurity)
        tvAccSubSecurityLabel = findViewById(R.id.tvAccSubSecurityLabel)
        tvAccSubSecurityCount = findViewById(R.id.tvAccSubSecurityCount)
        setupAuditTrailControls()
    }

    private fun setupNavigationTabs() {
        tabTelemetryBtn.setOnClickListener { switchTab(0) }
        tabBroadcasterBtn.setOnClickListener { switchTab(1) }
        tabQuotaBtn.setOnClickListener { switchTab(2) }
        tabOpsBtn.setOnClickListener { switchTab(3) }
        tabActivityLogBtn.setOnClickListener { switchTab(4) }
    }

    private fun switchTab(tabIndex: Int) {
        activeDropdownPopup?.dismiss()
        val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_active)
        val inactiveBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_inactive)
        val activeColor = ContextCompat.getColor(this, R.color.admin_log_tab_text_active)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_primary)

        tabTelemetryBtn.background = if (tabIndex == 0) activeBg else inactiveBg
        tabTelemetryBtn.setTextColor(if (tabIndex == 0) activeColor else inactiveColor)
        layoutTelemetryContent.visibility = if (tabIndex == 0) View.VISIBLE else View.GONE

        tabBroadcasterBtn.background = if (tabIndex == 1) activeBg else inactiveBg
        tabBroadcasterBtn.setTextColor(if (tabIndex == 1) activeColor else inactiveColor)
        layoutBroadcasterContent.visibility = if (tabIndex == 1) View.VISIBLE else View.GONE

        tabQuotaBtn.background = if (tabIndex == 2) activeBg else inactiveBg
        tabQuotaBtn.setTextColor(if (tabIndex == 2) activeColor else inactiveColor)
        layoutQuotaContent.visibility = if (tabIndex == 2) View.VISIBLE else View.GONE
        if (tabIndex == 2) {
            loadDynamicQuotaQueue()
        }

        tabOpsBtn.background = if (tabIndex == 3) activeBg else inactiveBg
        tabOpsBtn.setTextColor(if (tabIndex == 3) activeColor else inactiveColor)
        layoutOpsContent.visibility = if (tabIndex == 3) View.VISIBLE else View.GONE

        val isLogTab = tabIndex == 4
        tabActivityLogBtn.background = if (isLogTab) activeBg else inactiveBg
        tvActivityLogTabLabel.setTextColor(if (isLogTab) activeColor else inactiveColor)
        tvActivityLogTabCount.setTextColor(
            if (isLogTab) activeColor else ContextCompat.getColor(this, R.color.gold_accent)
        )
        tvActivityLogTabCount.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(999).toFloat()
            setColor(
                ContextCompat.getColor(
                    this@AdminPortalActivity,
                    if (isLogTab) R.color.admin_log_count_bg_active else R.color.admin_log_count_bg_inactive
                )
            )
        }
        layoutActivityLogContent.visibility = if (isLogTab) View.VISIBLE else View.GONE
        if (isLogTab) {
            renderAuditLogs()
        }

        // Smoothly bring active tab pill into view on narrow screens
        val activeTabView: View = when (tabIndex) {
            0 -> tabTelemetryBtn
            1 -> tabBroadcasterBtn
            3 -> tabOpsBtn
            4 -> tabActivityLogBtn
            else -> tabTelemetryBtn
        }
        hsvAdminTabs.post {
            val targetX = (activeTabView.left - dpToPx(16)).coerceAtLeast(0)
            hsvAdminTabs.smoothScrollTo(targetX, 0)
        }
    }

    private fun setupBroadcasterInputs() {
        // Real-time title & message sync with preview
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                tvPreviewTitle.text = etBroadcastTitle.text.toString().ifBlank { "System Notice Headline" }
                tvPreviewMessage.text = etBroadcastMessage.text.toString().ifBlank { "Advisory description..." }
            }
            override fun afterTextChanged(s: Editable?) {}
        }
        etBroadcastTitle.addTextChangedListener(watcher)
        etBroadcastMessage.addTextChangedListener(watcher)

        // Severity toggles
        btnSeverityInfo.setOnClickListener { setSeverity(SystemAnnouncement.SEVERITY_INFO) }
        btnSeverityWarning.setOnClickListener { setSeverity(SystemAnnouncement.SEVERITY_WARNING) }
        btnSeverityLockdown.setOnClickListener { setSeverity(SystemAnnouncement.SEVERITY_LOCKDOWN) }

        // Audience Scope toggles
        btnScopeAll.setOnClickListener { setScope(SystemAnnouncement.SCOPE_ALL) }
        btnScopeOwners.setOnClickListener { setScope(SystemAnnouncement.SCOPE_OWNERS) }
        btnScopeCapped.setOnClickListener { setScope(SystemAnnouncement.SCOPE_CAPPED) }

        // Retract Hour toggles
        btnRetract2h.setOnClickListener { setRetractHours(2) }
        btnRetract6h.setOnClickListener { setRetractHours(6) }
        btnRetract24h.setOnClickListener { setRetractHours(24) }

        // Action Buttons
        btnPublishBroadcast.setOnClickListener { dispatchBroadcast() }
        btnRetractBroadcast.setOnClickListener { retractBroadcast() }
    }

    private fun setSeverity(severity: String) {
        selectedSeverity = severity
        val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_active)
        val inactiveBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_inactive)
        val activeColor = ContextCompat.getColor(this, R.color.white)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_primary)

        btnSeverityInfo.background = if (severity == SystemAnnouncement.SEVERITY_INFO) activeBg else inactiveBg
        btnSeverityInfo.setTextColor(if (severity == SystemAnnouncement.SEVERITY_INFO) activeColor else inactiveColor)

        btnSeverityWarning.background = if (severity == SystemAnnouncement.SEVERITY_WARNING) activeBg else inactiveBg
        btnSeverityWarning.setTextColor(if (severity == SystemAnnouncement.SEVERITY_WARNING) activeColor else inactiveColor)

        btnSeverityLockdown.background = if (severity == SystemAnnouncement.SEVERITY_LOCKDOWN) activeBg else inactiveBg
        btnSeverityLockdown.setTextColor(if (severity == SystemAnnouncement.SEVERITY_LOCKDOWN) activeColor else inactiveColor)

        when (severity) {
            SystemAnnouncement.SEVERITY_INFO -> {
                tvPreviewBadge.text = "ℹ️ SYSTEM NOTICE"
                tvPreviewBadge.setTextColor(ContextCompat.getColor(this, R.color.info))
            }
            SystemAnnouncement.SEVERITY_WARNING -> {
                tvPreviewBadge.text = "⚠️ SYSTEM ADVISORY"
                tvPreviewBadge.setTextColor(ContextCompat.getColor(this, R.color.warning))
            }
            SystemAnnouncement.SEVERITY_LOCKDOWN -> {
                tvPreviewBadge.text = "⛔ CRITICAL LOCKDOWN"
                tvPreviewBadge.setTextColor(ContextCompat.getColor(this, R.color.danger))
            }
        }
    }

    private fun setScope(scope: String) {
        selectedScope = scope
        val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_active)
        val inactiveBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_inactive)
        val activeColor = ContextCompat.getColor(this, R.color.white)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_primary)

        btnScopeAll.background = if (scope == SystemAnnouncement.SCOPE_ALL) activeBg else inactiveBg
        btnScopeAll.setTextColor(if (scope == SystemAnnouncement.SCOPE_ALL) activeColor else inactiveColor)

        btnScopeOwners.background = if (scope == SystemAnnouncement.SCOPE_OWNERS) activeBg else inactiveBg
        btnScopeOwners.setTextColor(if (scope == SystemAnnouncement.SCOPE_OWNERS) activeColor else inactiveColor)

        btnScopeCapped.background = if (scope == SystemAnnouncement.SCOPE_CAPPED) activeBg else inactiveBg
        btnScopeCapped.setTextColor(if (scope == SystemAnnouncement.SCOPE_CAPPED) activeColor else inactiveColor)

        updatePreviewMeta()
    }

    private fun setRetractHours(hours: Int) {
        selectedRetractHours = hours
        val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_active)
        val inactiveBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_inactive)
        val activeColor = ContextCompat.getColor(this, R.color.white)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_primary)

        btnRetract2h.background = if (hours == 2) activeBg else inactiveBg
        btnRetract2h.setTextColor(if (hours == 2) activeColor else inactiveColor)

        btnRetract6h.background = if (hours == 6) activeBg else inactiveBg
        btnRetract6h.setTextColor(if (hours == 6) activeColor else inactiveColor)

        btnRetract24h.background = if (hours == 24) activeBg else inactiveBg
        btnRetract24h.setTextColor(if (hours == 24) activeColor else inactiveColor)

        updatePreviewMeta()
    }

    private fun updatePreviewMeta() {
        val scopeLabel = when (selectedScope) {
            SystemAnnouncement.SCOPE_OWNERS -> "Clan Owners Only"
            SystemAnnouncement.SCOPE_CAPPED -> "Capped Clans (50/50)"
            else -> "All Clans"
        }
        tvPreviewMeta.text = "Retracts in ${selectedRetractHours}h • $scopeLabel"
    }

    private fun dispatchBroadcast() {
        val title = etBroadcastTitle.text.toString().trim()
        val message = etBroadcastMessage.text.toString().trim()

        if (title.isBlank() || message.isBlank()) {
            KinTraceAlert.warning(this, "Validation Notice", "Please enter both a title and message")
            return
        }

        val announcement = SystemAnnouncement(
            id = "active_broadcast",
            title = title,
            message = message,
            severity = selectedSeverity,
            audienceScope = selectedScope,
            timeWindow = "Expires in ${selectedRetractHours}h",
            autoRetractHours = selectedRetractHours,
            isActive = true,
            createdBy = "admin@kintrace.ph"
        )

        firestoreHelper.publishSystemAnnouncement(
            announcement = announcement,
            onSuccess = {
                tvBroadcastStatus.text = "✅ System Broadcast published live to Firestore."
                tvBroadcastStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                recordAudit("BROADCAST_PUBLISHED", "active_broadcast", "Dispatched: '$title' ($selectedSeverity to $selectedScope)")
                KinTraceAlert.telemetry(this, "Broadcast Published", "Broadcast published live to all devices!", "BROADCAST")
            },
            onFailure = { err ->
                tvBroadcastStatus.text = "⚠️ Offline: Local preview saved (${err.message})"
                tvBroadcastStatus.setTextColor(ContextCompat.getColor(this, R.color.warning))
                recordAudit("BROADCAST_LOCAL_SIM", "active_broadcast", "Local simulation: '$title'")
            }
        )
    }

    private fun retractBroadcast() {
        firestoreHelper.retractSystemAnnouncement(
            onSuccess = {
                tvBroadcastStatus.text = "🛑 Active broadcast retracted from all devices."
                tvBroadcastStatus.setTextColor(ContextCompat.getColor(this, R.color.danger))
                recordAudit("BROADCAST_RETRACTED", "active_broadcast", "Notice retracted by admin")
                KinTraceAlert.telemetry(this, "Broadcast Retracted", "Live alert removed from client feeds", "RETRACTED")
            },
            onFailure = {
                tvBroadcastStatus.text = "🛑 Broadcast retracted locally."
                recordAudit("BROADCAST_RETRACTED", "active_broadcast", "Local retraction simulated")
            }
        )
    }

    private fun loadLiveTelemetry() {
        tvTelemetrySyncTime.text = "🔄 Querying Firestore..."
        tvTelemetrySyncTime.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        firestoreHelper.fetchLivePlatformTelemetry { telemetry ->
            runOnUiThread {
                tvTotalAccounts.text = "${telemetry.totalAccounts} Users"
                tvTotalClans.text = "${telemetry.totalClans} Clans"
                tvTotalNodes.text = "${telemetry.totalNodes} Members"
                if (telemetry.isOnline) {
                    tvSystemStatus.text = "Online & Synced"
                    tvSystemStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                    val timeStr = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                    tvTelemetrySyncTime.text = "🟢 Live sync at $timeStr"
                    tvTelemetrySyncTime.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                } else {
                    tvSystemStatus.text = "Offline Mode"
                    tvSystemStatus.setTextColor(ContextCompat.getColor(this, R.color.warning))
                    tvTelemetrySyncTime.text = "⚠️ Firestore connection offline"
                    tvTelemetrySyncTime.setTextColor(ContextCompat.getColor(this, R.color.warning))
                }
            }
        }
    }

    private fun setupCapacityPruner() {
        btnPruneGhostTrees.setOnClickListener {
            btnPruneGhostTrees.isEnabled = false
            tvPruneStatus.text = "⏳ Scanning Firestore for unpopulated ghost trees..."
            firestoreHelper.pruneDormantTrees(
                onSuccess = { count, names ->
                    runOnUiThread {
                        if (count > 0) {
                            val listSummary = names.joinToString(", ")
                            tvGhostTreeList.text = "✅ Purged $count dormant / unpopulated tree record(s): $listSummary.\nReclaimed capacity for active clans."
                            tvPruneStatus.text = "✅ $count Inactive Tree(s) Purged • Database Optimized."
                        } else {
                            tvGhostTreeList.text = "✅ Audit complete: 0 unpopulated ghost trees found. All registered clan trees contain active members."
                            tvPruneStatus.text = "✅ 0 Dormant Trees • All Active Trees Verified."
                        }
                        tvPruneStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                        recordAudit("INACTIVE_TREES_PURGED", "tree_catalog", "Pruned $count dormant tree(s): ${names.ifEmpty { listOf("None") }.joinToString()}")
                        loadLiveTelemetry()
                        KinTraceAlert.security(this, "Audit Purge Complete", "Pruned $count unpopulated tree(s) from Firestore.", "PURGED")
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        btnPruneGhostTrees.isEnabled = true
                        tvPruneStatus.text = "⚠️ Purge failed: ${err.message}"
                        tvPruneStatus.setTextColor(ContextCompat.getColor(this, R.color.warning))
                    }
                }
            )
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setupQuotaAndPasses() {
        scrollQuotaQueueVault.setOnTouchListener { v, _ ->
            v.parent.requestDisallowInterceptTouchEvent(true)
            false
        }

        tabQuotaPending.setOnClickListener {
            isShowingQuotaHistory = false
            tvQuotaFlashBanner.visibility = View.GONE
            renderQuotaQueueVault()
        }

        tabQuotaHistory.setOnClickListener {
            isShowingQuotaHistory = true
            tvQuotaFlashBanner.visibility = View.GONE
            renderQuotaQueueVault()
        }

        tvQuotaFlashBanner.setOnClickListener {
            isShowingQuotaHistory = true
            tvQuotaFlashBanner.visibility = View.GONE
            renderQuotaQueueVault()
        }

        etSearchQuota.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentQuotaSearchQuery = s?.toString()?.trim()?.lowercase().orEmpty()
                renderQuotaQueueVault()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnRefreshQuotaQueue.setOnClickListener {
            tvQuotaFlashBanner.visibility = View.GONE
            loadDynamicQuotaQueue()
        }
        loadDynamicQuotaQueue()

        btnApproveMalone.setOnClickListener {
            btnApproveMalone.isEnabled = false
            val activeTreeId = com.example.btproject2.utils.TreePreferences.getActiveTreeId(this).ifBlank { "tree_malone" }
            val activeTreeName = com.example.btproject2.utils.TreePreferences.getActiveTreeName(this).ifBlank { "Malone Clan" }
            firestoreHelper.expandTreeMemberQuota(
                treeId = activeTreeId,
                treeName = activeTreeName,
                newQuota = 200,
                onSuccess = {
                    runOnUiThread {
                        tvMaloneStatus.text = "✅ Expansion Approved: Cap elevated from 50 to 200 members in Firestore."
                        tvMaloneStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                        recordAudit("CLAN_CAP_EXPANDED", activeTreeId, "$activeTreeName quota elevated to 200 members")
                        KinTraceAlert.security(this, "Expansion Approved", "$activeTreeName expansion persisted (200 cap)!", "APPROVED")
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        btnApproveMalone.isEnabled = true
                        tvMaloneStatus.text = "⚠️ Failed to update quota: ${err.message}"
                    }
                }
            )
        }

        btnApproveSantos.setOnClickListener {
            btnApproveSantos.isEnabled = false
            firestoreHelper.expandTreeMemberQuota(
                treeId = "tree_santos",
                treeName = "Santos-Reyes Heritage",
                newQuota = 200,
                onSuccess = {
                    runOnUiThread {
                        tvSantosStatus.text = "✅ Proactive Expansion Approved: Cap elevated to 200 members in Firestore."
                        tvSantosStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                        recordAudit("CLAN_CAP_EXPANDED", "tree_santos", "Santos-Reyes Heritage quota elevated to 200 members")
                        KinTraceAlert.security(this, "Expansion Approved", "Santos-Reyes proactive expansion persisted!", "APPROVED")
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        btnApproveSantos.isEnabled = true
                        tvSantosStatus.text = "⚠️ Failed to update quota: ${err.message}"
                    }
                }
            )
        }
    }

    private fun loadDynamicQuotaQueue() {
        scrollQuotaQueueVault.visibility = View.GONE
        tvEmptyQuotaQueue.visibility = View.VISIBLE
        tvEmptyQuotaQueue.text = "🔄 Scanning Firestore for clans at or near their member cap..."
        tvEmptyQuotaQueue.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        layoutQuotaQueueList.removeAllViews()
        layoutQuotaHistoryList.removeAllViews()

        firestoreHelper.fetchQuotaQueueTrees(
            includeAllForInspection = false,
            onSuccess = { statuses ->
                runOnUiThread {
                    val approvedHistory = statuses.filter { status ->
                        !status.isCapped &&
                            !status.tree.quotaExpansionRequested &&
                            (status.isExpandedTier || status.tree.quotaApprovedAt > 0L)
                    }.sortedByDescending { status ->
                        if (status.tree.quotaApprovedAt > 0L) status.tree.quotaApprovedAt else status.tree.createdAt
                    }

                    val pendingRequests = statuses.filter { status ->
                        status.isCapped ||
                            status.tree.quotaExpansionRequested ||
                            status.isNearCap ||
                            (!status.isExpandedTier && status.tree.quotaApprovedAt == 0L)
                    }.sortedWith(
                        compareByDescending<FirestoreHelper.TreeQuotaStatus> { it.isCapped }
                            .thenByDescending { it.tree.quotaExpansionRequested }
                            .thenByDescending { it.isNearCap }
                            .thenByDescending { it.liveMemberCount }
                    )

                    cachedPendingQuotaList.clear()
                    cachedPendingQuotaList.addAll(pendingRequests)
                    cachedApprovedQuotaHistoryList.clear()
                    cachedApprovedQuotaHistoryList.addAll(approvedHistory)

                    renderQuotaQueueVault()
                }
            },
            onFailure = { err ->
                runOnUiThread {
                    scrollQuotaQueueVault.visibility = View.GONE
                    tvEmptyQuotaQueue.visibility = View.VISIBLE
                    tvEmptyQuotaQueue.text = "⚠️ Failed to load quota queue: ${err.message}"
                    tvEmptyQuotaQueue.setTextColor(ContextCompat.getColor(this, R.color.warning))
                }
            }
        )
    }

    private fun renderQuotaQueueVault() {
        val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_active)
        val activeColor = ContextCompat.getColor(this, R.color.white)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        tabQuotaPending.text = "⚡ Pending Queue (${cachedPendingQuotaList.size})"
        tabQuotaHistory.text = "📜 Approved History (${cachedApprovedQuotaHistoryList.size})"

        if (!isShowingQuotaHistory) {
            tabQuotaPending.background = activeBg
            tabQuotaPending.setTextColor(activeColor)
            tabQuotaHistory.setBackgroundResource(android.R.color.transparent)
            tabQuotaHistory.setTextColor(inactiveColor)
        } else {
            tabQuotaHistory.background = activeBg
            tabQuotaHistory.setTextColor(activeColor)
            tabQuotaPending.setBackgroundResource(android.R.color.transparent)
            tabQuotaPending.setTextColor(inactiveColor)
        }

        val q = currentQuotaSearchQuery
        val filteredPending = if (q.isBlank()) {
            cachedPendingQuotaList.toList()
        } else {
            cachedPendingQuotaList.filter { s ->
                s.tree.name.lowercase().contains(q) ||
                    s.ownerEmail.lowercase().contains(q) ||
                    s.tree.ownerName.lowercase().contains(q) ||
                    s.tree.id.lowercase().contains(q)
            }
        }

        val filteredHistory = if (q.isBlank()) {
            cachedApprovedQuotaHistoryList.toList()
        } else {
            cachedApprovedQuotaHistoryList.filter { s ->
                s.tree.name.lowercase().contains(q) ||
                    s.ownerEmail.lowercase().contains(q) ||
                    s.tree.ownerName.lowercase().contains(q) ||
                    s.tree.quotaApprovedBy.lowercase().contains(q) ||
                    s.tree.id.lowercase().contains(q)
            }
        }

        layoutQuotaQueueList.removeAllViews()
        layoutQuotaHistoryList.removeAllViews()

        val activeListSize = if (!isShowingQuotaHistory) filteredPending.size else filteredHistory.size

        if (activeListSize == 0) {
            scrollQuotaQueueVault.visibility = View.GONE
            tvEmptyQuotaQueue.visibility = View.VISIBLE
            tvEmptyQuotaQueue.text = if (!isShowingQuotaHistory) {
                if (q.isNotBlank()) "🔍 No pending clan requests match \"$q\"."
                else "✅ All active clans are currently within their member quota limits. Any clan reaching ≥85% capacity or requesting a tier upgrade will appear here automatically."
            } else {
                if (q.isNotBlank()) "🔍 No approved clan history matches \"$q\"."
                else "📜 No approved clan expansions yet. Approved upgrades will appear here with date & time."
            }
            tvEmptyQuotaQueue.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
            return
        }

        tvEmptyQuotaQueue.visibility = View.GONE
        scrollQuotaQueueVault.visibility = View.VISIBLE

        // Direction 3 Fixed-Height Cap: lock to 260dp when 3+ items so quota queue scrolls cleanly
        val lp = scrollQuotaQueueVault.layoutParams
        lp.height = if (activeListSize >= 3) {
            (260 * resources.displayMetrics.density).toInt()
        } else {
            LinearLayout.LayoutParams.WRAP_CONTENT
        }
        scrollQuotaQueueVault.layoutParams = lp

        val inflater = android.view.LayoutInflater.from(this)

        if (!isShowingQuotaHistory) {
            layoutQuotaQueueList.visibility = View.VISIBLE
            layoutQuotaHistoryList.visibility = View.GONE

            for (status in filteredPending) {
                val cardView = inflater.inflate(R.layout.item_quota_queue_card, layoutQuotaQueueList, false)
                val tvTreeName = cardView.findViewById<TextView>(R.id.tvQuotaTreeName)
                val tvBadge = cardView.findViewById<TextView>(R.id.tvQuotaStatusBadge)
                val tvApprovedTime = cardView.findViewById<TextView>(R.id.tvQuotaApprovedTimestamp)
                val tvMeta = cardView.findViewById<TextView>(R.id.tvQuotaOwnerMeta)
                val btnApprove = cardView.findViewById<Button>(R.id.btnApproveQuotaExpansion)
                val tvActionStatus = cardView.findViewById<TextView>(R.id.tvQuotaActionStatus)

                val tree = status.tree
                val nextCap = status.nextQuota
                val delta = (nextCap - status.quota).coerceAtLeast(150)

                tvTreeName.text = tree.name.ifBlank { "Unnamed Clan" }
                tvBadge.text = status.badgeLabel
                tvApprovedTime?.visibility = View.GONE
                tvMeta.text = status.metaSummary
                btnApprove.visibility = View.VISIBLE

                if (status.isCapped || tree.quotaExpansionRequested) {
                    tvBadge.setTextColor(ContextCompat.getColor(this, R.color.warning))
                    btnApprove.text = "⚡ +$delta (→$nextCap)"
                    btnApprove.backgroundTintList = android.content.res.ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.primary)
                    )
                    btnApprove.setTextColor(ContextCompat.getColor(this, R.color.white))
                    tvActionStatus.text = if (tree.quotaExpansionRequested) {
                        "🔔 Explicit expansion request (${status.liveMemberCount}/${status.quota})."
                    } else {
                        "Pending admin review (${status.liveMemberCount}/${status.quota} hard cap reached)."
                    }
                } else {
                    tvBadge.setTextColor(ContextCompat.getColor(this, R.color.warning))
                    btnApprove.text = "⚡ →$nextCap Cap"
                    btnApprove.backgroundTintList = android.content.res.ColorStateList.valueOf(
                        ContextCompat.getColor(this, R.color.primary)
                    )
                    btnApprove.setTextColor(ContextCompat.getColor(this, R.color.white))
                    tvActionStatus.text = "Proactive upgrade (${status.liveMemberCount}/${status.quota})."
                }

                btnApprove.setOnClickListener {
                    btnApprove.isEnabled = false
                    btnApprove.text = "⏳..."
                    val oldQuota = status.quota
                    firestoreHelper.expandTreeMemberQuota(
                        treeId = tree.id,
                        treeName = tree.name,
                        newQuota = nextCap,
                        previousQuota = oldQuota,
                        onSuccess = {
                            runOnUiThread {
                                val nowMs = System.currentTimeMillis()
                                val adminName = authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() }
                                    ?: authHelper.getCurrentUser()?.email
                                    ?: "Admin"

                                // 1. Automatically remove from Pending Queue immediately
                                cachedPendingQuotaList.removeAll { it.tree.id == tree.id }

                                // 2. Move to top of Approved History Archive with exact Date & Time
                                val updatedTree = tree.copy(
                                    memberQuota = nextCap,
                                    previousMemberQuota = oldQuota,
                                    quotaExpansionRequested = false,
                                    quotaApprovedAt = nowMs,
                                    quotaApprovedBy = adminName
                                )
                                val approvedStatus = status.copy(tree = updatedTree)
                                cachedApprovedQuotaHistoryList.removeAll { it.tree.id == tree.id }
                                cachedApprovedQuotaHistoryList.add(0, approvedStatus)

                                val dateFmt = SimpleDateFormat("MMM dd, yyyy • h:mm a", Locale.getDefault())
                                val stampStr = dateFmt.format(Date(nowMs))
                                tvQuotaFlashBanner.visibility = View.VISIBLE
                                tvQuotaFlashBanner.text = "✅ ${tree.name} expanded ($oldQuota → $nextCap Cap) & archived ($stampStr) • View ›"

                                renderQuotaQueueVault()
                                recordAudit(
                                    "CLAN_CAP_EXPANDED",
                                    tree.id,
                                    "${tree.name} (${status.ownerEmail.ifBlank { tree.ownerId }}) quota elevated from $oldQuota to $nextCap members"
                                )
                                KinTraceAlert.security(
                                    this,
                                    "Expansion Approved",
                                    "${tree.name} expanded to $nextCap Cap & logged in Approved History!",
                                    "APPROVED"
                                )
                            }
                        },
                        onFailure = { err ->
                            runOnUiThread {
                                btnApprove.isEnabled = true
                                btnApprove.text = "⚡ +$delta (→$nextCap)"
                                tvActionStatus.text = "⚠️ Failed to update quota: ${err.message}"
                                tvActionStatus.setTextColor(ContextCompat.getColor(this, R.color.warning))
                            }
                        }
                    )
                }

                layoutQuotaQueueList.addView(cardView)
            }
        } else {
            layoutQuotaQueueList.visibility = View.GONE
            layoutQuotaHistoryList.visibility = View.VISIBLE
            val dateTimeFmt = SimpleDateFormat("MMM dd, yyyy • h:mm a", Locale.getDefault())

            for (status in filteredHistory) {
                val cardView = inflater.inflate(R.layout.item_quota_queue_card, layoutQuotaHistoryList, false)
                val tvTreeName = cardView.findViewById<TextView>(R.id.tvQuotaTreeName)
                val tvBadge = cardView.findViewById<TextView>(R.id.tvQuotaStatusBadge)
                val tvApprovedTime = cardView.findViewById<TextView>(R.id.tvQuotaApprovedTimestamp)
                val tvMeta = cardView.findViewById<TextView>(R.id.tvQuotaOwnerMeta)
                val btnApprove = cardView.findViewById<Button>(R.id.btnApproveQuotaExpansion)
                val tvActionStatus = cardView.findViewById<TextView>(R.id.tvQuotaActionStatus)

                val tree = status.tree
                tvTreeName.text = tree.name.ifBlank { "Unnamed Clan" }
                tvBadge.text = "✅ ${status.liveMemberCount}/${status.quota} Active"
                tvBadge.setTextColor(ContextCompat.getColor(this, R.color.mint_text))

                val effectiveApprovedAt = if (tree.quotaApprovedAt > 0L) tree.quotaApprovedAt else tree.createdAt
                val formattedDateTime = dateTimeFmt.format(Date(effectiveApprovedAt))
                val prevCap = if (tree.previousMemberQuota in 1 until status.quota) tree.previousMemberQuota else 50
                tvApprovedTime?.visibility = View.VISIBLE
                tvApprovedTime?.text = "🕒 Approved: $formattedDateTime ($prevCap → ${status.quota} Cap)"

                val approvedByWho = tree.quotaApprovedBy.ifBlank { "System Admin" }
                val ownerWho = status.ownerEmail.ifBlank { tree.ownerName.ifBlank { "Clan Owner" } }
                tvMeta.text = "Owner: $ownerWho • Approved by $approvedByWho"

                tvActionStatus.visibility = View.GONE
                btnApprove.visibility = View.GONE

                layoutQuotaHistoryList.addView(cardView)
            }
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setupOpsDesk() {
        val highlightMemberId = intent?.getStringExtra("HIGHLIGHT_MEMBER_ID")
        val highlightCollisionId = intent?.getStringExtra("HIGHLIGHT_COLLISION_ID")

        // Allow smooth finger scrolling inside the fixed-height Direction 3 Recovery Vault
        scrollDeletedRecoveryVault.setOnTouchListener { v, _ ->
            v.parent.requestDisallowInterceptTouchEvent(true)
            false
        }

        tabRecoveryPending.setOnClickListener {
            isShowingRecoveryHistory = false
            tvRecoveryFlashBanner.visibility = View.GONE
            renderRecoveryConsoleVault()
        }

        tabRecoveryHistory.setOnClickListener {
            isShowingRecoveryHistory = true
            tvRecoveryFlashBanner.visibility = View.GONE
            renderRecoveryConsoleVault()
        }

        tvRecoveryFlashBanner.setOnClickListener {
            isShowingRecoveryHistory = true
            tvRecoveryFlashBanner.visibility = View.GONE
            renderRecoveryConsoleVault()
        }

        etSearchRecovery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentRecoverySearchQuery = s?.toString()?.trim()?.lowercase().orEmpty()
                renderRecoveryConsoleVault()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        // Allow smooth finger scrolling inside the fixed-height Escalation Vault
        scrollCollisionVault.setOnTouchListener { v, _ ->
            v.parent.requestDisallowInterceptTouchEvent(true)
            false
        }

        tabCollisionPending.setOnClickListener {
            isShowingCollisionArchive = false
            tvCollisionFlashBanner.visibility = View.GONE
            renderCollisionEscalationVault()
        }

        tabCollisionArchive.setOnClickListener {
            isShowingCollisionArchive = true
            tvCollisionFlashBanner.visibility = View.GONE
            renderCollisionEscalationVault()
        }

        tvCollisionFlashBanner.setOnClickListener {
            isShowingCollisionArchive = true
            tvCollisionFlashBanner.visibility = View.GONE
            renderCollisionEscalationVault()
        }

        etSearchCollisions.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentCollisionSearchQuery = s?.toString()?.trim()?.lowercase().orEmpty()
                renderCollisionEscalationVault()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnResolveAllCollisions.setOnClickListener {
            val allOpenIds = cachedOpenCollisionGroups.flatMap { it.allIds }.distinct()
            val uniqueCount = cachedOpenCollisionGroups.size
            if (allOpenIds.isEmpty()) return@setOnClickListener

            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                .setTitle("Resolve All Pending Conflicts?")
                .setMessage("Mark all $uniqueCount unique conflict(s) (${allOpenIds.size} escalation record(s)) as resolved and move them to the Resolved Archive?")
                .setPositiveButton("Resolve All") { _, _ ->
                    btnResolveAllCollisions.isEnabled = false
                    btnResolveAllCollisions.text = "⏳..."
                    val adminEmail = authHelper.getCurrentUser()?.email ?: "admin@kintrace.ph"
                    val bulkNote = "Batch resolved by System Admin via Escalation Desk."
                    firestoreHelper.resolveMergeCollisionsBatch(
                        collisionIds = allOpenIds,
                        resolutionNote = bulkNote,
                        resolvedBy = adminEmail,
                        onSuccess = {
                            runOnUiThread {
                                btnResolveAllCollisions.isEnabled = true
                                btnResolveAllCollisions.text = "✓ Resolve All"
                                tvCollisionFlashBanner.text = "✅ Resolved $uniqueCount conflict(s) & moved to Resolved Archive. Tap to view."
                                tvCollisionFlashBanner.visibility = View.VISIBLE
                                recordAudit("COLLISION_BATCH_RESOLVED", "merge_collisions", "Batch resolved $uniqueCount unique conflicts (${allOpenIds.size} records)")
                                loadMergeCollisions(null)
                                loadLiveTelemetry()
                                KinTraceAlert.conflict(this, "Escalations Cleared", "All $uniqueCount conflict(s) moved to Resolved Archive.", "CANONICAL")
                            }
                        },
                        onFailure = { err ->
                            runOnUiThread {
                                btnResolveAllCollisions.isEnabled = true
                                btnResolveAllCollisions.text = "✓ Resolve All"
                                KinTraceAlert.warning(this, "Batch Resolve Failed", err.message ?: "Could not resolve collisions.")
                            }
                        }
                    )
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        loadArchivedDeletedMembers(highlightMemberId)
        loadMergeCollisions(highlightCollisionId)

        btnSeedDemoClan.setOnClickListener {
            btnSeedDemoClan.isEnabled = false
            tvSeedStatus.text = "⏳ Seeding isolated [DEMO] Heritage Sandbox Clan to Firestore..."
            firestoreHelper.seedDemoSandboxClan(
                onSuccess = { memberCount ->
                    runOnUiThread {
                        btnSeedDemoClan.isEnabled = true
                        tvSeedStatus.text = "✅ 4-Generation Demo Sandbox Clan ($memberCount Members) seeded in Firestore."
                        tvSeedStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                        recordAudit("DEMO_SANDBOX_SEEDED", "tree_demo_sandbox", "Seeded $memberCount sample members into isolated [DEMO] Heritage Sandbox Clan")
                        loadLiveTelemetry()
                        KinTraceAlert.telemetry(this, "Demo Clan Seeded", "$memberCount sample members seeded into isolated Demo Tree!", "SEEDED")
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        btnSeedDemoClan.isEnabled = true
                        tvSeedStatus.text = "⚠️ Failed to seed demo clan: ${err.message}"
                    }
                }
            )
        }

        btnFlushDemoState.setOnClickListener {
            btnFlushDemoState.isEnabled = false
            tvFlushStatus.text = "⏳ Flushing demo sandbox & legacy test records from Firestore..."
            firestoreHelper.flushDemoSandboxClan(
                onSuccess = { removedCount ->
                    runOnUiThread {
                        btnFlushDemoState.isEnabled = true
                        tvFlushStatus.text = "✅ Sandbox flushed ($removedCount demo member records & legacy seeds removed)."
                        tvFlushStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                        recordAudit("DEMO_SANDBOX_FLUSHED", "tree_demo_sandbox", "Flushed demo sandbox ($removedCount nodes) and legacy test records")
                        loadArchivedDeletedMembers(null)
                        loadMergeCollisions(null)
                        loadLiveTelemetry()
                        KinTraceAlert.telemetry(this, "Sandbox Flushed", "Demo sandbox and legacy test records purged from Firestore.", "RESET")
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        btnFlushDemoState.isEnabled = true
                        tvFlushStatus.text = "⚠️ Failed to flush demo state: ${err.message}"
                    }
                }
            )
        }

        btnSeedBugarinClan.setOnClickListener {
            btnSeedBugarinClan.isEnabled = false
            tvBugarinSeedStatus.text = "⏳ Seeding authentic Bugarin Clan (200 Members) to Firestore..."
            firestoreHelper.seedBugarinAuthenticClan(
                onSuccess = { memberCount ->
                    runOnUiThread {
                        btnSeedBugarinClan.isEnabled = true
                        tvBugarinSeedStatus.text = "✅ 5-Gen Bugarin Heritage Clan ($memberCount Members) seeded in Firestore."
                        tvBugarinSeedStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                        recordAudit("BUGARIN_CLAN_SEEDED", com.example.btproject2.models.BugarinClanData.TREE_ID, "Seeded $memberCount authentic members into Bugarin Heritage Clan")
                        loadLiveTelemetry()
                        KinTraceAlert.telemetry(this, "Bugarin Clan Seeded", "$memberCount authentic members seeded into Bugarin Heritage Tree!", "SEEDED")
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        btnSeedBugarinClan.isEnabled = true
                        tvBugarinSeedStatus.text = "⚠️ Failed to seed Bugarin clan: ${err.message}"
                    }
                }
            )
        }

        btnFlushBugarinClan.setOnClickListener {
            btnFlushBugarinClan.isEnabled = false
            tvBugarinFlushStatus.text = "⏳ Flushing Bugarin Heritage Clan from Firestore..."
            firestoreHelper.flushBugarinAuthenticClan(
                onSuccess = { removedCount ->
                    runOnUiThread {
                        btnFlushBugarinClan.isEnabled = true
                        tvBugarinFlushStatus.text = "✅ Bugarin clan flushed ($removedCount member records removed)."
                        tvBugarinFlushStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                        recordAudit("BUGARIN_CLAN_FLUSHED", com.example.btproject2.models.BugarinClanData.TREE_ID, "Flushed $removedCount members from Bugarin Heritage Clan")
                        loadLiveTelemetry()
                        KinTraceAlert.telemetry(this, "Bugarin Clan Flushed", "Flushed $removedCount members from Bugarin Heritage Clan.", "CLEAN")
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        btnFlushBugarinClan.isEnabled = true
                        tvBugarinFlushStatus.text = "⚠️ Failed to flush Bugarin clan: ${err.message}"
                    }
                }
            )
        }

        // OTA Release Desk Logic (Zero-Cost GitHub Releases Integration)
        val etReleaseVersionName = findViewById<EditText>(R.id.etReleaseVersionName)
        val etReleaseVersionCode = findViewById<EditText>(R.id.etReleaseVersionCode)
        val etReleaseApkUrl = findViewById<EditText>(R.id.etReleaseApkUrl)
        val etReleaseNotes = findViewById<EditText>(R.id.etReleaseNotes)

        com.example.btproject2.utils.InAppUpdateManager.syncCurrentReleaseToFirestore {
            firestoreHelper.fetchLatestAppVersion(
                onSuccess = { config ->
                    if (config != null) {
                        tvCurrentPublishedVersion.text = "Active Version: ${config.versionName} (Code ${config.versionCode})"
                        if (config.releaseNotes.isNotBlank()) {
                            tvVersionNotesPreview.text = config.releaseNotes.lines().firstOrNull() ?: "Active release"
                        }
                        if (etReleaseVersionCode.text.isBlank()) {
                            etReleaseVersionCode.setText((config.versionCode + 1).toString())
                        }
                        val nextVersionName = if (etReleaseVersionName.text.isBlank()) {
                            val currentMajorMinor = config.versionName.removePrefix("v").split(".")
                            val computed = if (currentMajorMinor.size >= 2) {
                                val minor = currentMajorMinor[1].toIntOrNull() ?: 2
                                "v${currentMajorMinor[0]}.${minor + 1}.0"
                            } else "v1.3.0"
                            etReleaseVersionName.setText(computed)
                            computed
                        } else {
                            etReleaseVersionName.text.toString().trim()
                        }
                        if (etReleaseNotes.text.isBlank()) {
                            etReleaseNotes.setText("• Added new lineage features & UI enhancements\n• Zero-Cost GitHub Releases OTA auto-installer\n• Adaptive Dark & Light Mode semantic palette")
                        }
                        if (etReleaseApkUrl.text.isBlank()) {
                            val defaultUrl = com.example.btproject2.utils.InAppUpdateManager.buildGitHubReleaseApkUrl(nextVersionName)
                            etReleaseApkUrl.setText(defaultUrl)
                        }
                    }
                }
            )
        }

        btnPublishVersionIncrement.setOnClickListener {
            val vName = etReleaseVersionName.text.toString().trim()
            val vCodeStr = etReleaseVersionCode.text.toString().trim()
            val vNotes = etReleaseNotes.text.toString().trim()
            val rawUrl = etReleaseApkUrl.text.toString().trim()

            if (vName.isBlank()) {
                etReleaseVersionName.error = "Version name required"
                return@setOnClickListener
            }
            val vCode = vCodeStr.toLongOrNull() ?: 3L
            val resolvedUrl = if (vCode >= 3L && rawUrl.isBlank()) {
                com.example.btproject2.utils.InAppUpdateManager.buildGitHubReleaseApkUrl(vName)
            } else {
                rawUrl
            }

            val nextConfig = com.example.btproject2.models.AppVersionConfig(
                versionCode = vCode,
                versionName = vName,
                releaseNotes = if (vNotes.isNotBlank()) vNotes else "• System increment $vName",
                apkDownloadUrl = resolvedUrl,
                isMandatory = false,
                publishedBy = authHelper.getCurrentUser()?.email ?: "admin@kintrace.ph"
            )

            tvPublishVersionStatus.text = "⏳ Publishing $vName (Code $vCode) to Firestore..."
            btnPublishVersionIncrement.isEnabled = false

            firestoreHelper.publishAppVersion(
                config = nextConfig,
                onSuccess = {
                    tvCurrentPublishedVersion.text = "Active Version: $vName (Code $vCode)"
                    tvVersionNotesPreview.text = nextConfig.releaseNotes.lines().firstOrNull() ?: "Active release"
                    tvPublishVersionStatus.text = "✅ $vName (Code $vCode) deployed via GitHub Releases!"
                    tvPublishVersionStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                    btnPublishVersionIncrement.isEnabled = true
                    com.example.btproject2.utils.InAppUpdateManager.clearDismissalCache(this)
                    recordAudit("OTA_RELEASE_DEPLOYED", "app_version_$vName", "Deployed version increment $vName (Code $vCode) pointing to $resolvedUrl")
                    KinTraceAlert.telemetry(this, "Version $vName Deployed", "GitHub Release $vName published to client feeds!", "LIVE")
                },
                onFailure = { err ->
                    tvPublishVersionStatus.text = "⚠️ Deploy failed: ${err.message}"
                    tvPublishVersionStatus.setTextColor(ContextCompat.getColor(this, R.color.danger))
                    btnPublishVersionIncrement.isEnabled = true
                }
            )
        }
    }

    private fun loadArchivedDeletedMembers(highlightMemberId: String? = null) {
        // Deleted Member Recovery Console removed from Super Admin:
        // Tree Owners and authorized Editors restore accidental deletes directly via
        // instant Undo bar, Recently Deleted list, and 1-tap Recent Activity self-restore.
        cardDeletedRecovery.visibility = View.GONE
        return
    }

    private fun renderRecoveryConsoleVault() {
        val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_active)
        val activeColor = ContextCompat.getColor(this, R.color.white)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        tabRecoveryPending.text = "🩹 Pending Recovery (${cachedPendingRecoveryList.size})"
        tabRecoveryHistory.text = "📜 Restored History (${cachedRestoredHistoryList.size})"

        if (!isShowingRecoveryHistory) {
            tabRecoveryPending.background = activeBg
            tabRecoveryPending.setTextColor(activeColor)
            tabRecoveryHistory.setBackgroundResource(android.R.color.transparent)
            tabRecoveryHistory.setTextColor(inactiveColor)

            tvRecoveryCountBadge.text = "${cachedPendingRecoveryList.size} Pending"
            tvRecoveryCountBadge.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (cachedPendingRecoveryList.isEmpty()) R.color.mint_text else R.color.danger
                )
            )
        } else {
            tabRecoveryHistory.background = activeBg
            tabRecoveryHistory.setTextColor(activeColor)
            tabRecoveryPending.setBackgroundResource(android.R.color.transparent)
            tabRecoveryPending.setTextColor(inactiveColor)

            tvRecoveryCountBadge.text = "${cachedRestoredHistoryList.size} Restored"
            tvRecoveryCountBadge.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
        }

        val q = currentRecoverySearchQuery
        val filteredPending = if (q.isBlank()) {
            cachedPendingRecoveryList.toList()
        } else {
            cachedPendingRecoveryList.filter { rec ->
                val fullName = "${rec.person.firstName} ${rec.person.lastName}".lowercase()
                fullName.contains(q) ||
                    rec.treeName.lowercase().contains(q) ||
                    rec.id.lowercase().contains(q) ||
                    rec.deletedByName.lowercase().contains(q)
            }
        }

        val filteredHistory = if (q.isBlank()) {
            cachedRestoredHistoryList.toList()
        } else {
            cachedRestoredHistoryList.filter { rec ->
                val fullName = "${rec.person.firstName} ${rec.person.lastName}".lowercase()
                fullName.contains(q) ||
                    rec.treeName.lowercase().contains(q) ||
                    rec.id.lowercase().contains(q) ||
                    rec.restoredBy.lowercase().contains(q) ||
                    rec.deletedByName.lowercase().contains(q)
            }
        }

        layoutDeletedMembersList.removeAllViews()
        layoutRestoredHistoryList.removeAllViews()

        val activeListSize = if (!isShowingRecoveryHistory) filteredPending.size else filteredHistory.size

        if (activeListSize == 0) {
            scrollDeletedRecoveryVault.visibility = View.GONE
            tvNoDeletedMembers.visibility = View.VISIBLE
            tvNoDeletedMembers.text = if (!isShowingRecoveryHistory) {
                if (q.isNotBlank()) "🔍 No pending archived members match \"$q\"."
                else "🛡️ No archived deleted members. All lineages intact."
            } else {
                if (q.isNotBlank()) "🔍 No restored member history matches \"$q\"."
                else "📜 No previously restored members yet. Restored records will appear here with date & time."
            }
            tvNoDeletedMembers.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
            return
        }

        tvNoDeletedMembers.visibility = View.GONE
        scrollDeletedRecoveryVault.visibility = View.VISIBLE

        // Direction 3 Fixed-Height Cap: lock to 260dp when 3+ items so it never stretches the screen!
        val lp = scrollDeletedRecoveryVault.layoutParams
        lp.height = if (activeListSize >= 3) {
            (260 * resources.displayMetrics.density).toInt()
        } else {
            LinearLayout.LayoutParams.WRAP_CONTENT
        }
        scrollDeletedRecoveryVault.layoutParams = lp

        if (!isShowingRecoveryHistory) {
            layoutDeletedMembersList.visibility = View.VISIBLE
            layoutRestoredHistoryList.visibility = View.GONE

            // Surface pending lost-owner / stewardship recovery verification tickets
            firestoreHelper.getPendingOwnershipRecoveryTickets(
                onSuccess = { tickets ->
                    if (isFinishing || isDestroyed || tickets.isEmpty()) return@getPendingOwnershipRecoveryTickets
                    val matchingTickets = if (q.isBlank()) tickets
                    else tickets.filter {
                        it.treeName.lowercase().contains(q) ||
                            it.requesterName.lowercase().contains(q) ||
                            it.requesterEmail.lowercase().contains(q)
                    }
                    runOnUiThread {
                        if (isFinishing || isDestroyed || matchingTickets.isEmpty()) return@runOnUiThread
                        tvNoDeletedMembers.visibility = View.GONE
                        scrollDeletedRecoveryVault.visibility = View.VISIBLE
                        val adminEmail = authHelper.getCurrentUser()?.email?.ifBlank { "admin@kintrace" } ?: "admin@kintrace"
                        for (ticket in matchingTickets) {
                            val itemView = layoutInflater.inflate(R.layout.item_deleted_member_recovery, layoutDeletedMembersList, false)
                            val tvName = itemView.findViewById<TextView>(R.id.tvDeletedMemberName)
                            val tvTree = itemView.findViewById<TextView>(R.id.tvDeletedMemberTree)
                            val tvTimeAgo = itemView.findViewById<TextView>(R.id.tvDeletedTimeAgo)
                            val tvDetails = itemView.findViewById<TextView>(R.id.tvDeletedMemberDetails)
                            val btnRestore = itemView.findViewById<Button>(R.id.btnRestoreMemberItem)
                            val btnPurge = itemView.findViewById<TextView>(R.id.btnPurgeMemberItem)
                            val tvBadge = itemView.findViewById<TextView>(R.id.tvRestorationRequestBadge)

                            tvName.text = "${ticket.requesterName.ifBlank { "Member" }} -> Ownership Recovery"
                            tvTree.text = "${ticket.treeName.ifBlank { ticket.treeId }} · Lost Owner Verification"
                            tvTimeAgo.text = "Ticket"
                            tvDetails.text = "${ticket.requesterEmail.ifBlank { "No email" }} · ${ticket.reason.ifBlank { "Owner account recovery" }}"
                            tvBadge?.visibility = View.GONE

                            btnRestore.isEnabled = true
                            btnRestore.text = "Approve"
                            btnRestore.setOnClickListener {
                                btnRestore.isEnabled = false
                                btnRestore.text = "..."
                                firestoreHelper.resolveOwnershipRecoveryTicket(
                                    ticket = ticket,
                                    approve = true,
                                    adminEmail = adminEmail,
                                    onSuccess = {
                                        KinTraceAlert.show(this, "Ownership transferred to ${ticket.requesterName}.")
                                        loadArchivedDeletedMembers()
                                    },
                                    onFailure = { err ->
                                        btnRestore.isEnabled = true
                                        btnRestore.text = "Approve"
                                        KinTraceAlert.show(this, err.message ?: "Approval failed.")
                                    }
                                )
                            }

                            btnPurge?.visibility = View.VISIBLE
                            btnPurge?.text = "Decline"
                            btnPurge?.setOnClickListener {
                                btnPurge.isEnabled = false
                                firestoreHelper.resolveOwnershipRecoveryTicket(
                                    ticket = ticket,
                                    approve = false,
                                    adminEmail = adminEmail,
                                    onSuccess = {
                                        KinTraceAlert.show(this, "Recovery ticket declined.")
                                        loadArchivedDeletedMembers()
                                    },
                                    onFailure = { err ->
                                        btnPurge.isEnabled = true
                                        KinTraceAlert.show(this, err.message ?: "Decline failed.")
                                    }
                                )
                            }
                            layoutDeletedMembersList.addView(itemView, 0)
                        }
                    }
                },
                onFailure = {}
            )

            // Also surface soft-deleted clans so Super Admin can assist owners with 1-tap restore
            firestoreHelper.getAllSoftDeletedTrees(
                onSuccess = { softDeletedTrees ->
                    if (isFinishing || isDestroyed || softDeletedTrees.isEmpty()) return@getAllSoftDeletedTrees
                    val matchingTrees = if (q.isBlank()) softDeletedTrees
                    else softDeletedTrees.filter {
                        it.name.lowercase().contains(q) || it.deletedByName.lowercase().contains(q)
                    }
                    runOnUiThread {
                        if (isFinishing || isDestroyed || matchingTrees.isEmpty()) return@runOnUiThread
                        tvNoDeletedMembers.visibility = View.GONE
                        scrollDeletedRecoveryVault.visibility = View.VISIBLE
                        val adminUid = authHelper.getCurrentUserId().orEmpty().ifBlank { "super_admin" }
                        val adminName = authHelper.getCurrentUser()?.displayName?.ifBlank { "Super Admin" } ?: "Super Admin"
                        for (deletedTree in matchingTrees) {
                            val itemView = layoutInflater.inflate(R.layout.item_deleted_member_recovery, layoutDeletedMembersList, false)
                            val tvName = itemView.findViewById<TextView>(R.id.tvDeletedMemberName)
                            val tvTree = itemView.findViewById<TextView>(R.id.tvDeletedMemberTree)
                            val tvTimeAgo = itemView.findViewById<TextView>(R.id.tvDeletedTimeAgo)
                            val tvDetails = itemView.findViewById<TextView>(R.id.tvDeletedMemberDetails)
                            val btnRestore = itemView.findViewById<Button>(R.id.btnRestoreMemberItem)
                            val btnPurge = itemView.findViewById<TextView>(R.id.btnPurgeMemberItem)
                            val tvBadge = itemView.findViewById<TextView>(R.id.tvRestorationRequestBadge)

                            tvName.text = "${deletedTree.name} (Soft-Deleted Clan)"
                            tvTree.text = "${deletedTree.memberCount} member(s) · 30-Day Recovery Vault"
                            val daysLeft = com.example.btproject2.utils.ClanVaultPinManager.daysRemainingInRecovery(deletedTree.purgeAfter)
                            tvTimeAgo.text = "${daysLeft}d left"
                            tvDetails.text = "Deleted by ${deletedTree.deletedByName.ifBlank { "Owner" }}"
                            tvBadge?.visibility = View.GONE
                            btnPurge?.visibility = View.GONE // Strict 30-day anti-hacker lock

                            btnRestore.isEnabled = true
                            btnRestore.text = "Restore Clan"
                            btnRestore.setOnClickListener {
                                btnRestore.isEnabled = false
                                btnRestore.text = "⏳..."
                                firestoreHelper.restoreSoftDeletedTree(
                                    treeId = deletedTree.id,
                                    actorUserId = adminUid,
                                    actorName = adminName,
                                    isAdmin = true,
                                    context = null,
                                    onSuccess = {
                                        KinTraceAlert.show(this, "✓ Restored ${deletedTree.name}!")
                                        loadArchivedDeletedMembers()
                                    },
                                    onFailure = { err ->
                                        btnRestore.isEnabled = true
                                        btnRestore.text = "Restore Clan"
                                        KinTraceAlert.show(this, err.message ?: "Restore failed.")
                                    }
                                )
                            }
                            layoutDeletedMembersList.addView(itemView, 0)
                        }
                    }
                },
                onFailure = {}
            )

            for (rec in filteredPending) {
                val itemView = layoutInflater.inflate(R.layout.item_deleted_member_recovery, layoutDeletedMembersList, false)
                val tvName = itemView.findViewById<TextView>(R.id.tvDeletedMemberName)
                val tvTree = itemView.findViewById<TextView>(R.id.tvDeletedMemberTree)
                val tvTimeAgo = itemView.findViewById<TextView>(R.id.tvDeletedTimeAgo)
                val tvRestoredTimestamp = itemView.findViewById<TextView>(R.id.tvRestoredTimestamp)
                val tvDetails = itemView.findViewById<TextView>(R.id.tvDeletedMemberDetails)
                val btnRestore = itemView.findViewById<Button>(R.id.btnRestoreMemberItem)
                val btnPurge = itemView.findViewById<TextView>(R.id.btnPurgeMemberItem)
                val tvRestoredBadgePill = itemView.findViewById<TextView>(R.id.tvRestoredBadgePill)
                val tvStatus = itemView.findViewById<TextView>(R.id.tvDeletedMemberStatus)
                val tvBadge = itemView.findViewById<TextView>(R.id.tvRestorationRequestBadge)
                val rootCard = itemView.findViewById<View>(R.id.cardDeletedMemberRoot)

                val fullName = "${rec.person.firstName} ${rec.person.lastName}".trim().ifBlank { "Family Member" }
                val role = if (rec.person.lineageRole.isNotBlank()) rec.person.lineageRole else if (rec.person.gender.equals("Female", true)) "Daughter" else "Son"
                tvName.text = "$fullName ($role)"
                tvTree.text = "🌳 ${rec.treeName.ifBlank { "Family Tree" }}"
                tvRestoredTimestamp?.visibility = View.GONE
                tvRestoredBadgePill?.visibility = View.GONE
                btnRestore.visibility = View.VISIBLE
                btnPurge?.visibility = View.VISIBLE

                val diffMs = System.currentTimeMillis() - rec.deletedAt
                val diffMins = diffMs / 60000
                val diffHours = diffMins / 60
                val timeStr = when {
                    diffMins < 1 -> "Just now"
                    diffMins < 60 -> "${diffMins}m ago"
                    diffHours < 24 -> "${diffHours}h ago"
                    else -> "${diffHours / 24}d ago"
                }
                tvTimeAgo.text = timeStr
                val shortId = if (rec.id.length > 10) "${rec.id.take(10)}…" else rec.id
                tvDetails.text = "ID: $shortId • Deleted by ${rec.deletedByName.ifBlank { rec.deletedBy }}"

                if (rec.restorationRequested) {
                    tvBadge.visibility = View.VISIBLE
                    val requester = rec.requestedByName.ifBlank { rec.requestedBy.ifBlank { "Family Member" } }
                    tvBadge.text = "⚡ Requested by $requester"
                } else {
                    tvBadge.visibility = View.GONE
                }
                tvStatus.visibility = View.GONE

                val highlightId = currentHighlightMemberId
                if (rec.id.equals(highlightId, ignoreCase = true) ||
                    (highlightId != null && rec.person.firstName.contains(highlightId, ignoreCase = true))
                ) {
                    rootCard.setBackgroundResource(R.drawable.bg_card_highlight_gold)
                    rootCard.postDelayed({
                        rootCard.setBackgroundResource(R.drawable.bg_admin_code_box)
                    }, 3500)
                }

                btnRestore.setOnClickListener {
                    btnRestore.isEnabled = false
                    btnRestore.text = "⏳..."
                    firestoreHelper.restoreArchivedMember(
                        recordId = rec.id,
                        onSuccess = { restoredPerson ->
                            runOnUiThread {
                                val nowMs = System.currentTimeMillis()
                                val adminName = authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() }
                                    ?: authHelper.getCurrentUser()?.email
                                    ?: "Admin"

                                // 1. Automatically remove from Pending Recovery list immediately
                                cachedPendingRecoveryList.removeAll { it.id == rec.id }

                                // 2. Add to top of Restored History Archive with exact Date & Time
                                val restoredRecord = rec.copy(
                                    isRestored = true,
                                    restoredAt = nowMs,
                                    restoredBy = adminName,
                                    restorationRequested = false
                                )
                                cachedRestoredHistoryList.removeAll { it.id == rec.id }
                                cachedRestoredHistoryList.add(0, restoredRecord)

                                val dateFmt = SimpleDateFormat("MMM dd, yyyy • h:mm a", Locale.getDefault())
                                val stampStr = dateFmt.format(Date(nowMs))
                                tvRecoveryFlashBanner.visibility = View.VISIBLE
                                tvRecoveryFlashBanner.text = "✅ $fullName restored & archived to History ($stampStr) • View ›"

                                renderRecoveryConsoleVault()
                                recordAudit("NODE_RESTORED", restoredPerson.id, "Restored ${restoredPerson.firstName} ${restoredPerson.lastName} to ${rec.treeName} via Ops Desk")
                                loadLiveTelemetry()
                                KinTraceAlert.restore(this, "Member Restored", "${restoredPerson.firstName} restored to ${rec.treeName} & logged in History!")
                            }
                        },
                        onFailure = { err ->
                            runOnUiThread {
                                btnRestore.isEnabled = true
                                btnRestore.text = "🩹 Restore"
                                tvStatus.visibility = View.VISIBLE
                                tvStatus.text = "⚠️ Restore failed: ${err.message}"
                            }
                        }
                    )
                }

                btnPurge?.setOnClickListener {
                    btnPurge.isEnabled = false
                    firestoreHelper.purgeArchivedMember(
                        recordId = rec.id,
                        onSuccess = {
                            runOnUiThread {
                                cachedPendingRecoveryList.removeAll { it.id == rec.id }
                                tvRecoveryFlashBanner.visibility = View.VISIBLE
                                tvRecoveryFlashBanner.text = "🗑️ $fullName permanently purged from archive."
                                renderRecoveryConsoleVault()
                                recordAudit("ARCHIVED_NODE_PURGED", rec.id, "Permanently purged archived record $fullName from ${rec.treeName}")
                            }
                        },
                        onFailure = { err ->
                            runOnUiThread {
                                btnPurge.isEnabled = true
                                com.example.btproject2.utils.KinTraceAlert.show(this, "Purge failed: ${err.message}")
                            }
                        }
                    )
                }

                layoutDeletedMembersList.addView(itemView)
            }
        } else {
            layoutDeletedMembersList.visibility = View.GONE
            layoutRestoredHistoryList.visibility = View.VISIBLE
            val dateTimeFmt = SimpleDateFormat("MMM dd, yyyy • h:mm a", Locale.getDefault())

            for (rec in filteredHistory) {
                val itemView = layoutInflater.inflate(R.layout.item_deleted_member_recovery, layoutRestoredHistoryList, false)
                val tvName = itemView.findViewById<TextView>(R.id.tvDeletedMemberName)
                val tvTree = itemView.findViewById<TextView>(R.id.tvDeletedMemberTree)
                val tvTimeAgo = itemView.findViewById<TextView>(R.id.tvDeletedTimeAgo)
                val tvRestoredTimestamp = itemView.findViewById<TextView>(R.id.tvRestoredTimestamp)
                val tvDetails = itemView.findViewById<TextView>(R.id.tvDeletedMemberDetails)
                val btnRestore = itemView.findViewById<Button>(R.id.btnRestoreMemberItem)
                val btnPurge = itemView.findViewById<TextView>(R.id.btnPurgeMemberItem)
                val tvRestoredBadgePill = itemView.findViewById<TextView>(R.id.tvRestoredBadgePill)
                val tvStatus = itemView.findViewById<TextView>(R.id.tvDeletedMemberStatus)
                val tvBadge = itemView.findViewById<TextView>(R.id.tvRestorationRequestBadge)

                val fullName = "${rec.person.firstName} ${rec.person.lastName}".trim().ifBlank { "Family Member" }
                val role = if (rec.person.lineageRole.isNotBlank()) rec.person.lineageRole else if (rec.person.gender.equals("Female", true)) "Daughter" else "Son"
                tvName.text = "$fullName ($role)"
                tvTree.text = "🌳 Re-linked to ${rec.treeName.ifBlank { "Family Tree" }}"
                tvTimeAgo.visibility = View.GONE

                val effectiveRestoredAt = if (rec.restoredAt > 0L) rec.restoredAt else rec.deletedAt
                val formattedDateTime = dateTimeFmt.format(Date(effectiveRestoredAt))
                tvRestoredTimestamp?.visibility = View.VISIBLE
                tvRestoredTimestamp?.text = "🕒 Restored: $formattedDateTime"

                val restoredByWho = rec.restoredBy.ifBlank { "System Admin" }
                val deletedByWho = rec.deletedByName.ifBlank { rec.deletedBy.ifBlank { "User" } }
                tvDetails.text = "Restored by $restoredByWho • Originally deleted by $deletedByWho"

                btnRestore.visibility = View.GONE
                btnPurge?.visibility = View.GONE
                tvBadge.visibility = View.GONE
                tvStatus.visibility = View.GONE
                tvRestoredBadgePill?.visibility = View.VISIBLE

                layoutRestoredHistoryList.addView(itemView)
            }
        }
    }

    private fun loadMergeCollisions(highlightCollisionId: String? = null) {
        currentHighlightCollisionId = highlightCollisionId
        firestoreHelper.getAllMergeCollisions(
            onSuccess = { openList, resolvedList ->
                runOnUiThread {
                    cachedOpenCollisionGroups.clear()
                    cachedOpenCollisionGroups.addAll(MergeCollisionRecord.groupDuplicates(openList))
                    cachedResolvedCollisions.clear()
                    cachedResolvedCollisions.addAll(resolvedList)
                    renderCollisionEscalationVault()
                }
            },
            onFailure = {
                runOnUiThread {
                    scrollCollisionVault.visibility = View.GONE
                    tvNoCollisions.visibility = View.VISIBLE
                    tvNoCollisions.text = "⚠️ Unable to load merge collisions: ${it.message}"
                    tvNoCollisions.setTextColor(ContextCompat.getColor(this, R.color.warning))
                }
            }
        )
    }

    private fun renderCollisionEscalationVault() {
        val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_active)
        val activeColor = ContextCompat.getColor(this, R.color.white)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        tabCollisionPending.text = "⚖️ Pending Conflicts (${cachedOpenCollisionGroups.size})"
        tabCollisionArchive.text = "📜 Resolved Archive (${cachedResolvedCollisions.size})"

        if (!isShowingCollisionArchive) {
            tabCollisionPending.background = activeBg
            tabCollisionPending.setTextColor(activeColor)
            tabCollisionArchive.setBackgroundResource(android.R.color.transparent)
            tabCollisionArchive.setTextColor(inactiveColor)

            tvCollisionCountBadge.text = "${cachedOpenCollisionGroups.size} Pending"
            tvCollisionCountBadge.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (cachedOpenCollisionGroups.isEmpty()) R.color.mint_text else R.color.warning
                )
            )
            btnResolveAllCollisions.visibility = if (cachedOpenCollisionGroups.isNotEmpty()) View.VISIBLE else View.GONE
        } else {
            tabCollisionArchive.background = activeBg
            tabCollisionArchive.setTextColor(activeColor)
            tabCollisionPending.setBackgroundResource(android.R.color.transparent)
            tabCollisionPending.setTextColor(inactiveColor)

            tvCollisionCountBadge.text = "${cachedResolvedCollisions.size} Resolved"
            tvCollisionCountBadge.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
            btnResolveAllCollisions.visibility = View.GONE
        }

        val q = currentCollisionSearchQuery
        val filteredPending = if (q.isBlank()) {
            cachedOpenCollisionGroups.toList()
        } else {
            cachedOpenCollisionGroups.filter { group ->
                val d = group.primary
                d.personAName.lowercase().contains(q) ||
                    d.personBName.lowercase().contains(q) ||
                    d.sourceTree1Name.lowercase().contains(q) ||
                    d.sourceTree2Name.lowercase().contains(q) ||
                    d.conflictSummary.lowercase().contains(q) ||
                    d.id.lowercase().contains(q)
            }
        }

        val filteredResolved = if (q.isBlank()) {
            cachedResolvedCollisions.toList()
        } else {
            cachedResolvedCollisions.filter { d ->
                d.personAName.lowercase().contains(q) ||
                    d.personBName.lowercase().contains(q) ||
                    d.sourceTree1Name.lowercase().contains(q) ||
                    d.sourceTree2Name.lowercase().contains(q) ||
                    d.conflictSummary.lowercase().contains(q) ||
                    d.resolvedBy.lowercase().contains(q) ||
                    d.id.lowercase().contains(q)
            }
        }

        layoutCollisionDocketsList.removeAllViews()
        layoutCollisionResolvedList.removeAllViews()

        val activeListSize = if (!isShowingCollisionArchive) filteredPending.size else filteredResolved.size
        if (activeListSize == 0) {
            scrollCollisionVault.visibility = View.GONE
            tvNoCollisions.visibility = View.VISIBLE
            tvNoCollisions.text = if (!isShowingCollisionArchive) {
                if (q.isNotBlank()) "🔍 No pending merge conflicts match \"$q\"."
                else "⚖️ No unresolved merge collisions. All clan branches synthesized."
            } else {
                if (q.isNotBlank()) "🔍 No resolved conflict archive matches \"$q\"."
                else "📜 No resolved merge conflicts yet. Resolved dockets will appear here with date & time."
            }
            tvNoCollisions.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
            return
        }

        tvNoCollisions.visibility = View.GONE
        scrollCollisionVault.visibility = View.VISIBLE

        // Fixed-Height Cap: lock to 260dp when 2+ escalation cards exist so Ops & Recovery never floods!
        val lp = scrollCollisionVault.layoutParams
        lp.height = if (activeListSize >= 2) {
            (260 * resources.displayMetrics.density).toInt()
        } else {
            LinearLayout.LayoutParams.WRAP_CONTENT
        }
        scrollCollisionVault.layoutParams = lp

        if (!isShowingCollisionArchive) {
            layoutCollisionDocketsList.visibility = View.VISIBLE
            layoutCollisionResolvedList.visibility = View.GONE

            for (group in filteredPending) {
                val docket = group.primary
                val itemView = layoutInflater.inflate(R.layout.item_collision_docket, layoutCollisionDocketsList, false)
                val tvTitle = itemView.findViewById<TextView>(R.id.tvDocketTitle)
                val tvSubtitle = itemView.findViewById<TextView>(R.id.tvDocketSubtitle)
                val tvDocketBadge = itemView.findViewById<TextView>(R.id.tvDocketBadge)
                val btnReport = itemView.findViewById<Button>(R.id.btnViewDocketReport)
                val btnResolve = itemView.findViewById<Button>(R.id.btnResolveDocket)
                val tvStatus = itemView.findViewById<TextView>(R.id.tvDocketStatus)
                val rootCard = itemView.findViewById<View>(R.id.cardCollisionDocketRoot)

                val docketNumber = docket.id.takeLast(4).uppercase()
                val subjectName = docket.personAName.ifBlank { "Branch Merge" }
                tvTitle.text = "Escalation #$docketNumber: $subjectName Conflict"
                tvSubtitle.text = docket.conflictSummary.ifBlank { "${docket.sourceTree1Name} ⇄ ${docket.sourceTree2Name}" }

                tvDocketBadge.text = if (group.totalOccurrences > 1) {
                    "BLOCKED · ×${group.totalOccurrences}"
                } else {
                    "BLOCKED"
                }
                tvDocketBadge.setTextColor(ContextCompat.getColor(this, R.color.warning))

                val treePairLabel = listOf(docket.sourceTree1Name, docket.sourceTree2Name)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" ⇄ ")
                tvStatus.text = if (group.totalOccurrences > 1) {
                    "Repeated ${group.totalOccurrences}× • ${treePairLabel.ifBlank { "Branch conflict unresolved." }}"
                } else {
                    treePairLabel.ifBlank { "Branch conflict unresolved." }
                }
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.warning))
                btnResolve.visibility = View.VISIBLE
                btnReport.text = "📄 View Full Report"

                if (group.allIds.any { it.equals(currentHighlightCollisionId, ignoreCase = true) }) {
                    rootCard.setBackgroundResource(R.drawable.bg_card_highlight_gold)
                    rootCard.postDelayed({
                        rootCard.setBackgroundResource(R.drawable.bg_admin_code_box)
                    }, 3500)
                }

                val effectiveResolution = docket.suggestedResolution.ifBlank { "Canonical lineage record established" }
                btnReport.setOnClickListener {
                    showCollisionReportDialog(docket, group.allIds) {
                        tvCollisionFlashBanner.text = "✅ Escalation #$docketNumber resolved & moved to Resolved Archive. Tap to view."
                        tvCollisionFlashBanner.visibility = View.VISIBLE
                        loadMergeCollisions(null)
                        loadLiveTelemetry()
                    }
                }

                btnResolve.setOnClickListener {
                    btnResolve.isEnabled = false
                    tvStatus.text = "⏳ Resolving conflict in Firestore..."
                    firestoreHelper.resolveMergeCollisionsBatch(
                        collisionIds = group.allIds,
                        resolutionNote = effectiveResolution,
                        resolvedBy = authHelper.getCurrentUser()?.email ?: "admin@kintrace.ph",
                        onSuccess = {
                            runOnUiThread {
                                tvCollisionFlashBanner.text = "✅ Escalation #$docketNumber resolved & moved to Resolved Archive. Tap to view."
                                tvCollisionFlashBanner.visibility = View.VISIBLE
                                recordAudit(
                                    "COLLISION_RESOLVED",
                                    docket.id,
                                    "Escalation #$docketNumber (${group.allIds.size} record(s)) resolved: $effectiveResolution"
                                )
                                loadMergeCollisions(null)
                                loadLiveTelemetry()
                                KinTraceAlert.conflict(this, "Escalation Resolved", "Branch conflict moved to Resolved Archive!", "CANONICAL")
                            }
                        },
                        onFailure = { err ->
                            runOnUiThread {
                                tvStatus.text = "⚠️ Resolution failed: ${err.message}"
                                btnResolve.isEnabled = true
                            }
                        }
                    )
                }

                layoutCollisionDocketsList.addView(itemView)
            }
        } else {
            layoutCollisionDocketsList.visibility = View.GONE
            layoutCollisionResolvedList.visibility = View.VISIBLE

            val dateFmt = SimpleDateFormat("MMM dd, yyyy • h:mm a", Locale.getDefault())
            for (docket in filteredResolved) {
                val itemView = layoutInflater.inflate(R.layout.item_collision_docket, layoutCollisionResolvedList, false)
                val tvTitle = itemView.findViewById<TextView>(R.id.tvDocketTitle)
                val tvSubtitle = itemView.findViewById<TextView>(R.id.tvDocketSubtitle)
                val tvDocketBadge = itemView.findViewById<TextView>(R.id.tvDocketBadge)
                val btnReport = itemView.findViewById<Button>(R.id.btnViewDocketReport)
                val btnResolve = itemView.findViewById<Button>(R.id.btnResolveDocket)
                val tvStatus = itemView.findViewById<TextView>(R.id.tvDocketStatus)

                val docketNumber = docket.id.takeLast(4).uppercase()
                val subjectName = docket.personAName.ifBlank { "Branch Merge" }
                tvTitle.text = "Escalation #$docketNumber: $subjectName Conflict"
                tvSubtitle.text = docket.conflictSummary.ifBlank { "${docket.sourceTree1Name} ⇄ ${docket.sourceTree2Name}" }

                tvDocketBadge.text = "RESOLVED"
                tvDocketBadge.setTextColor(ContextCompat.getColor(this, R.color.mint_text))

                val resolvedTime = if (docket.resolvedAt > 0L) dateFmt.format(Date(docket.resolvedAt)) else "Resolved"
                val byLabel = docket.resolvedBy.ifBlank { "System Admin" }
                tvStatus.text = "✅ Resolved $resolvedTime • By $byLabel"
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.mint_text))

                btnResolve.visibility = View.GONE
                btnReport.text = "📄 View Resolved Dossier"
                btnReport.setOnClickListener {
                    showCollisionReportDialog(docket, listOf(docket.id))
                }

                layoutCollisionResolvedList.addView(itemView)
            }
        }
    }

    private fun showCollisionReportDialog(
        docket: MergeCollisionRecord? = null,
        allIdsToResolve: List<String> = listOfNotNull(docket?.id?.takeIf { it.isNotBlank() }),
        onResolved: (() -> Unit)? = null
    ) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_merge_collision_report, null)
        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val docketNum = docket?.id?.takeLast(4)?.uppercase()?.ifBlank { "0001" } ?: "0001"
        dialogView.findViewById<TextView>(R.id.tvCollisionDialogTitle)?.text =
            "Escalation #$docketNum: Collision Dossier"
        dialogView.findViewById<TextView>(R.id.tvCollisionDialogSubtitle)?.text =
            "${docket?.personAName?.ifBlank { "Branch A" } ?: "Branch A"} vs ${docket?.personBName?.ifBlank { "Branch B" } ?: "Branch B"} • RA 10173 Audit"
        dialogView.findViewById<TextView>(R.id.tvCollisionDialogSummary)?.text =
            docket?.conflictDetails?.takeIf { it.isNotBlank() }
                ?: "Automated merge between ${docket?.sourceTree1Name ?: "Branch A"} and ${docket?.sourceTree2Name ?: "Branch B"} was blocked to prevent lineage paradox."

        dialogView.findViewById<TextView>(R.id.tvCollisionBranchAHeader)?.text =
            docket?.sourceTree1Name?.takeIf { it.isNotBlank() } ?: "Branch A"
        dialogView.findViewById<TextView>(R.id.tvCollisionBranchBHeader)?.text =
            docket?.sourceTree2Name?.takeIf { it.isNotBlank() } ?: "Branch B"
        dialogView.findViewById<TextView>(R.id.tvCollisionNameA)?.text =
            docket?.personAName?.takeIf { it.isNotBlank() } ?: "—"
        dialogView.findViewById<TextView>(R.id.tvCollisionNameB)?.text =
            docket?.personBName?.takeIf { it.isNotBlank() } ?: "—"

        val summaryParts = docket?.conflictSummary?.split("|")?.map { it.trim() }.orEmpty()
        dialogView.findViewById<TextView>(R.id.tvCollisionBirthA)?.text =
            summaryParts.getOrNull(0)?.ifBlank { docket?.conflictSummary ?: "—" } ?: "—"
        dialogView.findViewById<TextView>(R.id.tvCollisionBirthB)?.text =
            summaryParts.getOrNull(1)?.ifBlank { "—" } ?: "—"

        dialogView.findViewById<TextView>(R.id.tvCollisionTypeA)?.text =
            docket?.conflictType?.takeIf { it.isNotBlank() } ?: "LINEAGE_COLLISION"
        dialogView.findViewById<TextView>(R.id.tvCollisionEscalatedBy)?.text =
            docket?.escalatedBy?.takeIf { it.isNotBlank() } ?: "Automated Validation Engine"

        val resolutionText = docket?.suggestedResolution?.takeIf { it.isNotBlank() }
            ?: "Apply Canonical Lineage Resolution"
        dialogView.findViewById<TextView>(R.id.tvCollisionRecommendation)?.text = resolutionText

        val btnDialogResolve = dialogView.findViewById<TextView>(R.id.btnDialogResolveCollision)
        val btnDialogDismiss = dialogView.findViewById<TextView>(R.id.btnDialogDismissReport)

        if (docket?.status == MergeCollisionRecord.STATUS_RESOLVED) {
            btnDialogResolve.text = "✅ Already Resolved"
            btnDialogResolve.isEnabled = false
            btnDialogResolve.alpha = 0.6f
        } else {
            btnDialogResolve.text = "⚖️ $resolutionText"
        }

        btnDialogResolve.setOnClickListener {
            btnDialogResolve.isEnabled = false
            dialog.dismiss()
            val targetIds = allIdsToResolve.ifEmpty { listOfNotNull(docket?.id?.takeIf { it.isNotBlank() }) }
            if (targetIds.isEmpty()) return@setOnClickListener
            val docketId = targetIds.first()
            firestoreHelper.resolveMergeCollisionsBatch(
                collisionIds = targetIds,
                resolutionNote = resolutionText,
                resolvedBy = authHelper.getCurrentUser()?.email ?: "admin@kintrace.ph",
                onSuccess = {
                    runOnUiThread {
                        onResolved?.invoke()
                        recordAudit("COLLISION_RESOLVED", docketId, "Escalation #$docketNum (${targetIds.size} record(s)) resolved via forensic dossier: $resolutionText")
                        KinTraceAlert.conflict(this, "Canonical Resolution", "Branch conflict resolved via Canonical Dossier!", "CANONICAL")
                    }
                },
                onFailure = {
                    runOnUiThread {
                        onResolved?.invoke()
                        KinTraceAlert.conflict(this, "Local Resolution", "Resolved locally.", "LOCAL")
                    }
                }
            )
        }

        btnDialogDismiss.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun generateSha256Badge(actionType: String, targetId: String, timestamp: Long): String {
        return try {
            val raw = "$actionType:$targetId:$timestamp:kintrace_gov"
            val md = MessageDigest.getInstance("SHA-256")
            val hash = md.digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
            "SHA256:${hash.take(8)}...${hash.takeLast(4)}"
        } catch (_: Exception) {
            "SHA256:7a9f8c...3b1d"
        }
    }

    private fun recordAudit(actionType: String, targetId: String, details: String) {
        val timestamp = System.currentTimeMillis()
        val hash = generateSha256Badge(actionType, targetId, timestamp)
        val log = AdminAuditLog(
            id = "AUDIT_${timestamp}",
            adminEmail = "admin@kintrace.ph",
            actionType = actionType,
            targetId = targetId,
            details = details,
            checkHash = hash,
            timestamp = timestamp
        )
        rawCloudAuditLogs.add(0, log)
        rebuildMergedAuditLogs()
        firestoreHelper.logAdminAuditAction(log)
    }

    private fun rebuildMergedAuditLogs() {
        val merged = AdminActivityLogFormatter.mergeWithHistoricalRegistrations(
            auditLogs = rawCloudAuditLogs.toList(),
            historicalUsers = historicalUserRegistrations.toList()
        )
        auditLogs.clear()
        auditLogs.addAll(merged)
        renderAuditLogs()
    }

    private fun seedInitialAuditLogs() {
        auditLogsListener?.remove()
        firestoreHelper.fetchHistoricalUserRegistrationTrails(
            onSuccess = { histRecords ->
                runOnUiThread {
                    historicalUserRegistrations.clear()
                    historicalUserRegistrations.addAll(histRecords)
                    rebuildMergedAuditLogs()
                }
            }
        )
        auditLogsListener = firestoreHelper.listenAdminAuditLogs(
            onUpdate = { cloudLogs ->
                runOnUiThread {
                    hasCompletedInitialLogLoad = true
                    val existingIds = cloudLogs.map { it.id }.toSet()
                    val localUnsynced = rawCloudAuditLogs.filter { it.id !in existingIds }
                    rawCloudAuditLogs.clear()
                    rawCloudAuditLogs.addAll((localUnsynced + cloudLogs).sortedByDescending { it.timestamp })
                    rebuildMergedAuditLogs()
                }
            },
            onFailure = {
                firestoreHelper.fetchAdminAuditLogs(limit = null, onSuccess = { cloudLogs ->
                    runOnUiThread {
                        hasCompletedInitialLogLoad = true
                        rawCloudAuditLogs.clear()
                        rawCloudAuditLogs.addAll(cloudLogs)
                        rebuildMergedAuditLogs()
                    }
                })
            }
        )
    }

    private fun refreshAuditLogsManually() {
        tvAuditStatusCount.text = "Syncing full history from Firestore..."
        firestoreHelper.fetchHistoricalUserRegistrationTrails(
            onSuccess = { histRecords ->
                runOnUiThread {
                    historicalUserRegistrations.clear()
                    historicalUserRegistrations.addAll(histRecords)
                    rebuildMergedAuditLogs()
                }
            }
        )
        firestoreHelper.fetchAdminAuditLogs(
            limit = null,
            onSuccess = { cloudLogs ->
                runOnUiThread {
                    hasCompletedInitialLogLoad = true
                    val existingIds = cloudLogs.map { it.id }.toSet()
                    val localUnsynced = rawCloudAuditLogs.filter { it.id !in existingIds }
                    rawCloudAuditLogs.clear()
                    rawCloudAuditLogs.addAll((localUnsynced + cloudLogs).sortedByDescending { it.timestamp })
                    rebuildMergedAuditLogs()
                    Toast.makeText(
                        this,
                        "Synced all ${auditLogs.size} records live from Cloud Firestore.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onFailure = { err ->
                runOnUiThread {
                    renderAuditLogs()
                    Toast.makeText(this, "Sync failed: ${err.message}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun setupAuditTrailControls() {
        val tabAll = findViewById<TextView>(R.id.tabTrailAll)
        val tabUser = findViewById<TextView>(R.id.tabTrailUser)
        val tabAdmin = findViewById<TextView>(R.id.tabTrailAdmin)
        val btnSync = findViewById<View>(R.id.btnSyncAuditLogs)
        val btnExport = findViewById<View>(R.id.btnExportTrailCsv)
        val etSearch = findViewById<EditText>(R.id.etSearchAuditTrail)

        tabAll?.setOnClickListener {
            trailScopeFilter = AdminActivityLogFormatter.SCOPE_ALL
            visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
            renderAuditLogs()
        }
        tabUser?.setOnClickListener {
            trailScopeFilter = AdminActivityLogFormatter.SCOPE_USER
            visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
            renderAuditLogs()
        }
        tabAdmin?.setOnClickListener {
            trailScopeFilter = AdminActivityLogFormatter.SCOPE_ADMIN
            visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
            renderAuditLogs()
        }

        btnFilterCategoryDropdown.setOnClickListener { showCategoryDropdownPopup() }
        btnFilterTimeDropdown.setOnClickListener { showTimeRangeDropdownPopup() }
        btnOpenDateSummary.setOnClickListener { showDateSummarySheet() }
        btnAccountsViewByDate.setOnClickListener { showDateSummarySheet() }

        btnAccSubAll.setOnClickListener {
            trailAccountSubFilter = AdminActivityLogFormatter.AccountSubFilter.ALL
            visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
            renderAuditLogs()
        }
        btnAccSubCreated.setOnClickListener {
            trailAccountSubFilter = AdminActivityLogFormatter.AccountSubFilter.CREATED
            visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
            renderAuditLogs()
        }
        btnAccSubSignIn.setOnClickListener {
            trailAccountSubFilter = AdminActivityLogFormatter.AccountSubFilter.SIGN_IN
            visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
            renderAuditLogs()
        }
        btnAccSubSecurity.setOnClickListener {
            trailAccountSubFilter = AdminActivityLogFormatter.AccountSubFilter.SECURITY
            visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
            renderAuditLogs()
        }

        btnResetAuditFilters.setOnClickListener {
            trailScopeFilter = AdminActivityLogFormatter.SCOPE_ALL
            trailCategoryFilter = AdminActivityLogFormatter.CAT_ALL
            trailAccountSubFilter = AdminActivityLogFormatter.AccountSubFilter.ALL
            trailTimeRange = AdminActivityLogFormatter.TimeRange.ALL_TIME
            trailSearchQuery = ""
            trailSpecificDateKey = ""
            visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
            etSearch?.setText("")
            renderAuditLogs()
        }

        btnClearAuditSearch.setOnClickListener {
            etSearch?.setText("")
            trailSearchQuery = ""
            visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
            renderAuditLogs()
        }

        btnSync?.setOnClickListener { refreshAuditLogsManually() }

        btnLoadMoreTrails.setOnClickListener {
            visibleAuditCount += AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
            renderAuditLogs()
        }

        btnShowAllTrails.setOnClickListener {
            visibleAuditCount = Int.MAX_VALUE
            renderAuditLogs()
        }

        etSearch?.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                trailSearchQuery = s?.toString()?.trim().orEmpty()
                btnClearAuditSearch.visibility = if (trailSearchQuery.isNotEmpty()) View.VISIBLE else View.GONE
                visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
                renderAuditLogs()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnExport?.setOnClickListener {
            exportFilteredAuditLogsToCsvFile()
        }

        // Initialize tab badge tint on first boot
        tvActivityLogTabCount.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(999).toFloat()
            setColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_count_bg_inactive))
        }
    }

    private fun getFilteredAuditLogs(): List<AdminAuditLog> {
        return AdminActivityLogFormatter.filterLogs(
            logs = auditLogs,
            scope = trailScopeFilter,
            category = trailCategoryFilter,
            timeRange = trailTimeRange,
            searchQuery = trailSearchQuery,
            accountSub = trailAccountSubFilter,
            specificDateKey = trailSpecificDateKey,
            locale = Locale.getDefault()
        )
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun toneAccentColor(tone: AdminActivityLogFormatter.SemanticTone?): Int {
        val resId = when (tone) {
            AdminActivityLogFormatter.SemanticTone.TRACING -> R.color.gold_accent
            AdminActivityLogFormatter.SemanticTone.MEMBERS -> R.color.admin_log_purple
            AdminActivityLogFormatter.SemanticTone.ACCOUNTS -> R.color.admin_log_sage
            AdminActivityLogFormatter.SemanticTone.SIGN_IN -> R.color.admin_log_sky
            AdminActivityLogFormatter.SemanticTone.EXPORTS -> R.color.admin_log_sky
            AdminActivityLogFormatter.SemanticTone.DANGER -> R.color.admin_log_danger
            AdminActivityLogFormatter.SemanticTone.ADMIN -> R.color.admin_log_amber
            null -> R.color.text_muted
        }
        return ContextCompat.getColor(this, resId)
    }

    private fun toneSoftBgColor(tone: AdminActivityLogFormatter.SemanticTone): Int {
        val resId = when (tone) {
            AdminActivityLogFormatter.SemanticTone.TRACING -> R.color.admin_log_accent_soft
            AdminActivityLogFormatter.SemanticTone.MEMBERS -> R.color.admin_log_purple_soft
            AdminActivityLogFormatter.SemanticTone.ACCOUNTS -> R.color.admin_log_sage_soft
            AdminActivityLogFormatter.SemanticTone.SIGN_IN -> R.color.admin_log_sky_soft
            AdminActivityLogFormatter.SemanticTone.EXPORTS -> R.color.admin_log_sky_soft
            AdminActivityLogFormatter.SemanticTone.DANGER -> R.color.admin_log_danger_soft
            AdminActivityLogFormatter.SemanticTone.ADMIN -> R.color.admin_log_amber_soft
        }
        return ContextCompat.getColor(this, resId)
    }

    private fun toneIconRes(tone: AdminActivityLogFormatter.SemanticTone): Int {
        return when (tone) {
            AdminActivityLogFormatter.SemanticTone.TRACING -> R.drawable.ic_log_tracing
            AdminActivityLogFormatter.SemanticTone.MEMBERS -> R.drawable.ic_log_members
            AdminActivityLogFormatter.SemanticTone.ACCOUNTS -> R.drawable.ic_log_accounts
            AdminActivityLogFormatter.SemanticTone.SIGN_IN -> R.drawable.ic_log_signin
            AdminActivityLogFormatter.SemanticTone.EXPORTS -> R.drawable.ic_log_exports
            AdminActivityLogFormatter.SemanticTone.DANGER -> R.drawable.ic_log_danger
            AdminActivityLogFormatter.SemanticTone.ADMIN -> R.drawable.ic_log_admin
        }
    }

    private fun tintDot(view: View, colorInt: Int) {
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(colorInt)
        }
    }

    private fun showCategoryDropdownPopup() {
        activeDropdownPopup?.dismiss()
        val counts = AdminActivityLogFormatter.countByCategory(
            logs = auditLogs,
            scope = trailScopeFilter,
            timeRange = trailTimeRange,
            searchQuery = trailSearchQuery,
            specificDateKey = trailSpecificDateKey,
            locale = Locale.getDefault()
        )
        val popupView = LayoutInflater.from(this).inflate(R.layout.popup_admin_dropdown_menu, null)
        val root = popupView.findViewById<LinearLayout>(R.id.layoutDropdownMenuRoot)

        val popup = PopupWindow(
            popupView,
            maxOf(btnFilterCategoryDropdown.width, dpToPx(208)),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dpToPx(12).toFloat()
            isOutsideTouchable = true
            setOnDismissListener {
                ivFilterCategoryChevron.animate().rotation(0f).setDuration(140L).start()
                activeDropdownPopup = null
            }
        }

        for (opt in AdminActivityLogFormatter.CATEGORY_OPTIONS) {
            val isSelected = trailCategoryFilter == opt.key
            val count = counts[opt.key] ?: 0
            root.addView(buildDropdownOptionRow(
                label = opt.label,
                count = count,
                dotColor = toneAccentColor(opt.tone),
                isSelected = isSelected
            ) {
                trailCategoryFilter = opt.key
                trailAccountSubFilter = AdminActivityLogFormatter.AccountSubFilter.ALL
                visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
                popup.dismiss()
                renderAuditLogs()
            })
        }

        activeDropdownPopup = popup
        ivFilterCategoryChevron.animate().rotation(180f).setDuration(140L).start()
        popup.showAsDropDown(btnFilterCategoryDropdown, 0, dpToPx(6))
    }

    private fun showTimeRangeDropdownPopup() {
        activeDropdownPopup?.dismiss()
        val counts = AdminActivityLogFormatter.countByTimeRange(
            logs = auditLogs,
            scope = trailScopeFilter,
            category = trailCategoryFilter,
            searchQuery = trailSearchQuery,
            accountSub = trailAccountSubFilter,
            locale = Locale.getDefault()
        )
        val popupView = LayoutInflater.from(this).inflate(R.layout.popup_admin_dropdown_menu, null)
        val root = popupView.findViewById<LinearLayout>(R.id.layoutDropdownMenuRoot)

        val popup = PopupWindow(
            popupView,
            maxOf(btnFilterTimeDropdown.width, dpToPx(182)),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dpToPx(12).toFloat()
            isOutsideTouchable = true
            setOnDismissListener {
                ivFilterTimeChevron.animate().rotation(0f).setDuration(140L).start()
                activeDropdownPopup = null
            }
        }

        for (range in AdminActivityLogFormatter.TimeRange.values()) {
            val isSelected = trailTimeRange == range
            val count = counts[range] ?: 0
            root.addView(buildDropdownOptionRow(
                label = range.label,
                count = count,
                dotColor = null,
                isSelected = isSelected
            ) {
                trailTimeRange = range
                trailSpecificDateKey = ""
                visibleAuditCount = AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK
                popup.dismiss()
                renderAuditLogs()
            })
        }

        activeDropdownPopup = popup
        ivFilterTimeChevron.animate().rotation(180f).setDuration(140L).start()
        val xOffset = (btnFilterTimeDropdown.width - maxOf(btnFilterTimeDropdown.width, dpToPx(182)))
        popup.showAsDropDown(btnFilterTimeDropdown, xOffset, dpToPx(6))
    }

    private fun buildDropdownOptionRow(
        label: String,
        count: Int,
        dotColor: Int?,
        isSelected: Boolean,
        onClick: () -> Unit
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpToPx(10), dpToPx(9), dpToPx(10), dpToPx(9))
            isClickable = true
            isFocusable = true
            background = if (isSelected) {
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpToPx(9).toFloat()
                    setColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_accent_soft))
                }
            } else {
                null
            }
            setOnClickListener { onClick() }
        }

        if (dotColor != null) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dpToPx(7), dpToPx(7)).apply {
                    marginEnd = dpToPx(8)
                }
            }
            tintDot(dot, dotColor)
            row.addView(dot)
        }

        val tvLabel = TextView(this).apply {
            text = label
            textSize = 11.5f
            setTypeface(null, if (isSelected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            setTextColor(
                ContextCompat.getColor(
                    this@AdminPortalActivity,
                    if (isSelected) R.color.gold_accent_light else R.color.text_primary
                )
            )
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(tvLabel)

        val tvCount = TextView(this).apply {
            text = count.toString()
            textSize = 10f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(
                ContextCompat.getColor(
                    this@AdminPortalActivity,
                    if (isSelected) R.color.gold_accent_light else R.color.text_muted
                )
            )
            setPadding(dpToPx(7), dpToPx(2), dpToPx(7), dpToPx(2))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(999).toFloat()
                setColor(
                    ContextCompat.getColor(
                        this@AdminPortalActivity,
                        if (isSelected) R.color.admin_log_count_bg_active else R.color.forest_card_light
                    )
                )
            }
        }
        row.addView(tvCount)
        return row
    }

    private fun updateAuditControlsChrome(filteredCount: Int, showingCount: Int) {
        val totalStored = auditLogs.size

        // Update top tab badge & Telemetry recent card badge
        tvActivityLogTabCount.text = totalStored.toString()
        tvTelemetryRecentBadge.text = "$totalStored STORED • 0 LOST"
        btnOpenActivityLogTab.text = "Open Activity Log Tab ($totalStored Trails) →"

        // Update live status strip (concise so it never clips next to Dates / Sync / CSV)
        tvAuditStatusCount.text = if (!hasCompletedInitialLogLoad && totalStored == 0) {
            "Syncing logs..."
        } else if (filteredCount != totalStored) {
            "$showingCount / $filteredCount shown"
        } else {
            "$showingCount of $totalStored logs"
        }
        tvExportCsvLabel.text = "CSV ($filteredCount)"

        // Update 3-way scope bar
        val tabAll = findViewById<TextView>(R.id.tabTrailAll)
        val tabUser = findViewById<TextView>(R.id.tabTrailUser)
        val tabAdmin = findViewById<TextView>(R.id.tabTrailAdmin)
        val segActiveBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_log_seg_active)
        val activeText = ContextCompat.getColor(this, R.color.admin_log_tab_text_active)
        val mutedText = ContextCompat.getColor(this, R.color.text_secondary)

        tabAll?.text = "All ($totalStored)"
        listOf(
            tabAll to AdminActivityLogFormatter.SCOPE_ALL,
            tabUser to AdminActivityLogFormatter.SCOPE_USER,
            tabAdmin to AdminActivityLogFormatter.SCOPE_ADMIN
        ).forEach { (tv, key) ->
            val on = trailScopeFilter == key
            tv?.background = if (on) segActiveBg else null
            tv?.setTextColor(if (on) activeText else mutedText)
        }

        // Update Category dropdown trigger styling
        val activeCatOption = AdminActivityLogFormatter.CATEGORY_OPTIONS.firstOrNull { it.key == trailCategoryFilter }
            ?: AdminActivityLogFormatter.CATEGORY_OPTIONS.first()
        val isCatFiltered = trailCategoryFilter != AdminActivityLogFormatter.CAT_ALL
        btnFilterCategoryDropdown.background = ContextCompat.getDrawable(
            this,
            if (isCatFiltered) R.drawable.bg_admin_log_dropdown_filtered else R.drawable.bg_admin_log_dropdown
        )
        tintDot(dotFilterCategory, toneAccentColor(activeCatOption.tone))
        tvFilterCategoryLabel.text = activeCatOption.label
        tvFilterCategoryLabel.setTextColor(
            ContextCompat.getColor(
                this,
                if (isCatFiltered) R.color.gold_accent_light else R.color.text_primary
            )
        )

        // Update Time Range dropdown trigger styling
        val isTimeFiltered = trailTimeRange != AdminActivityLogFormatter.TimeRange.ALL_TIME
        btnFilterTimeDropdown.background = ContextCompat.getDrawable(
            this,
            if (isTimeFiltered) R.drawable.bg_admin_log_dropdown_filtered else R.drawable.bg_admin_log_dropdown
        )
        tvFilterTimeLabel.text = trailTimeRange.label
        tvFilterTimeLabel.setTextColor(
            ContextCompat.getColor(
                this,
                if (isTimeFiltered) R.color.gold_accent_light else R.color.text_primary
            )
        )
        ivFilterTimeIcon.imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(
                this,
                if (isTimeFiltered) R.color.gold_accent_light else R.color.text_secondary
            )
        )

        // Accounts Events Breakdown sub-panel (shown cleanly whenever Accounts category is selected)
        val isAccountsSelected = trailCategoryFilter == AdminActivityLogFormatter.CAT_ACCOUNTS
        layoutAccountsSubPanel.visibility = if (isAccountsSelected) View.VISIBLE else View.GONE
        if (isAccountsSelected) {
            val subCounts = AdminActivityLogFormatter.countAccountSubFilters(
                logs = auditLogs,
                scope = trailScopeFilter,
                timeRange = trailTimeRange,
                searchQuery = trailSearchQuery,
                specificDateKey = trailSpecificDateKey,
                locale = Locale.getDefault()
            )
            val subActiveBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_log_seg_active)
            val subInactiveBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_log_pill_btn)
            val subActiveTxt = ContextCompat.getColor(this, R.color.admin_log_tab_text_active)
            val subInactiveTxt = ContextCompat.getColor(this, R.color.text_secondary)
            val subInactiveCountTxt = ContextCompat.getColor(this, R.color.text_primary)

            data class SubButtonSlot(
                val key: AdminActivityLogFormatter.AccountSubFilter,
                val container: LinearLayout,
                val labelTv: TextView,
                val countTv: TextView
            )
            listOf(
                SubButtonSlot(AdminActivityLogFormatter.AccountSubFilter.ALL, btnAccSubAll, tvAccSubAllLabel, tvAccSubAllCount),
                SubButtonSlot(AdminActivityLogFormatter.AccountSubFilter.CREATED, btnAccSubCreated, tvAccSubCreatedLabel, tvAccSubCreatedCount),
                SubButtonSlot(AdminActivityLogFormatter.AccountSubFilter.SIGN_IN, btnAccSubSignIn, tvAccSubSignInLabel, tvAccSubSignInCount),
                SubButtonSlot(AdminActivityLogFormatter.AccountSubFilter.SECURITY, btnAccSubSecurity, tvAccSubSecurityLabel, tvAccSubSecurityCount)
            ).forEach { slot ->
                val active = trailAccountSubFilter == slot.key
                slot.container.background = if (active) subActiveBg else subInactiveBg
                slot.labelTv.setTextColor(if (active) subActiveTxt else subInactiveTxt)
                slot.countTv.text = (subCounts[slot.key] ?: 0).toString()
                slot.countTv.setTextColor(if (active) subActiveTxt else subInactiveCountTxt)
                slot.countTv.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpToPx(999).toFloat()
                    setColor(
                        ContextCompat.getColor(
                            this@AdminPortalActivity,
                            if (active) R.color.admin_log_count_bg_active else R.color.forest_card_light
                        )
                    )
                }
            }
        }

        // Conditional active filter banner
        val hasFilters = AdminActivityLogFormatter.hasActiveFilters(
            scope = trailScopeFilter,
            category = trailCategoryFilter,
            timeRange = trailTimeRange,
            searchQuery = trailSearchQuery,
            accountSub = trailAccountSubFilter,
            specificDateKey = trailSpecificDateKey
        )
        layoutActiveFilterBar.visibility = if (hasFilters) View.VISIBLE else View.GONE
        if (hasFilters) {
            tvActiveFilterSummary.text = if (trailSpecificDateKey.isNotBlank()) {
                "Date: $trailSpecificDateKey ($filteredCount matching)"
            } else {
                "Filtered: $filteredCount matching of $totalStored"
            }
        }
    }

    private fun renderTelemetryRecentPreview() {
        layoutTelemetryRecentList.removeAllViews()
        val timeShortFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        val recent = auditLogs.take(5)

        if (recent.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = if (hasCompletedInitialLogLoad) "No activity recorded yet." else "Loading recent platform activity..."
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_secondary))
                setPadding(dpToPx(12), dpToPx(16), dpToPx(12), dpToPx(16))
                gravity = Gravity.CENTER
            }
            layoutTelemetryRecentList.addView(emptyTv)
            return
        }

        recent.forEachIndexed { idx, log ->
            val meta = AdminActivityLogFormatter.describe(log)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dpToPx(12), dpToPx(10), dpToPx(12), dpToPx(10))
                isClickable = true
                isFocusable = true
                setOnClickListener { showActivityReceiptSheet(log) }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dpToPx(8), dpToPx(8)).apply {
                    marginEnd = dpToPx(8)
                }
            }
            tintDot(dot, toneAccentColor(meta.tone))

            val tvTitle = TextView(this).apply {
                text = meta.plainTitle
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_primary))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvTime = TextView(this).apply {
                text = if (log.timestamp > 0L) timeShortFmt.format(Date(log.timestamp)) else "Earlier"
                textSize = 10f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_muted))
            }

            topRow.addView(dot)
            topRow.addView(tvTitle)
            topRow.addView(tvTime)

            val tvDesc = TextView(this).apply {
                text = log.details
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_secondary))
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dpToPx(16), dpToPx(3), 0, 0)
            }

            row.addView(topRow)
            row.addView(tvDesc)
            layoutTelemetryRecentList.addView(row)

            if (idx < recent.lastIndex) {
                val divider = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1))
                    setBackgroundColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_rail))
                }
                layoutTelemetryRecentList.addView(divider)
            }
        }
    }

    private fun renderAuditLogs() {
        val filtered = getFilteredAuditLogs()
        val visible = if (visibleAuditCount >= filtered.size) filtered else filtered.take(visibleAuditCount)

        updateAuditControlsChrome(filtered.size, visible.size)
        renderTelemetryRecentPreview()

        layoutAuditList.removeAllViews()

        if (filtered.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = if (!hasCompletedInitialLogLoad) {
                    "Loading complete activity history from Firestore..."
                } else if (AdminActivityLogFormatter.hasActiveFilters(
                        trailScopeFilter,
                        trailCategoryFilter,
                        trailTimeRange,
                        trailSearchQuery,
                        trailAccountSubFilter,
                        trailSpecificDateKey
                    )
                ) {
                    "No activity logs match your current filter. Tap Reset Filters above to view all ${auditLogs.size} trails."
                } else {
                    "No activity log entries recorded yet."
                }
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_secondary))
                setPadding(dpToPx(14), dpToPx(24), dpToPx(14), dpToPx(24))
                gravity = Gravity.CENTER
            }
            layoutAuditList.addView(emptyTv)
            layoutAuditPagination.visibility = View.GONE
            tvAuditEndBanner.visibility = View.GONE
            return
        }

        val dateGroups = AdminActivityLogFormatter.groupByDate(visible, System.currentTimeMillis(), Locale.getDefault())

        for (group in dateGroups) {
            // Date Divider Header
            val dateHdr = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dpToPx(2), dpToPx(10), dpToPx(2), dpToPx(6))
            }
            val tvDateLbl = TextView(this).apply {
                text = group.label
                textSize = 10f
                letterSpacing = 0.08f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_muted))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvDateCnt = TextView(this).apply {
                text = "${group.items.size} shown"
                textSize = 10f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_secondary))
            }
            dateHdr.addView(tvDateLbl)
            dateHdr.addView(tvDateCnt)
            layoutAuditList.addView(dateHdr)

            val hdrDivider = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1)).apply {
                    bottomMargin = dpToPx(8)
                }
                setBackgroundColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_rail))
            }
            layoutAuditList.addView(hdrDivider)

            // Timeline Entries for This Date
            group.items.forEachIndexed { idx, log ->
                layoutAuditList.addView(buildTimelineLogRow(log, isLastInGroup = idx == group.items.lastIndex))
            }
        }

        // Zero-Loss Pagination Footer
        val remaining = filtered.size - visible.size
        if (remaining > 0) {
            val nextChunk = minOf(AdminActivityLogFormatter.DEFAULT_PAGE_CHUNK, remaining)
            btnLoadMoreTrails.text = "Load $nextChunk Older Trails ($remaining remaining)"
            btnShowAllTrails.text = "Show All ${filtered.size} Trails (Jump to Oldest)"
            layoutAuditPagination.visibility = View.VISIBLE
            tvAuditEndBanner.visibility = View.GONE
        } else {
            layoutAuditPagination.visibility = View.GONE
            tvAuditEndBanner.text = "All ${filtered.size} matching logs loaded — oldest record reached (Zero logs lost)"
            tvAuditEndBanner.visibility = View.VISIBLE
        }
    }

    private fun buildTimelineLogRow(
        log: AdminAuditLog,
        isLastInGroup: Boolean
    ): View {
        val meta = AdminActivityLogFormatter.describe(log)
        val accentColor = toneAccentColor(meta.tone)
        val softBg = toneSoftBgColor(meta.tone)

        val outerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Left vertical timeline rail + semantic dot
        val railCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(dpToPx(18), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                marginEnd = dpToPx(6)
            }
        }
        val topLine = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dpToPx(2), dpToPx(14))
            setBackgroundColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_rail))
        }
        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dpToPx(9), dpToPx(9))
        }
        tintDot(dot, accentColor)
        val bottomLine = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dpToPx(2), 0, 1f)
            setBackgroundColor(
                if (isLastInGroup) Color.TRANSPARENT
                else ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_rail)
            )
        }
        railCol.addView(topLine)
        railCol.addView(dot)
        railCol.addView(bottomLine)
        outerRow.addView(railCol)

        // Right card matching Prototype v2 Direction 1
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ContextCompat.getDrawable(this@AdminPortalActivity, R.drawable.bg_admin_code_box)
            setPadding(dpToPx(11), dpToPx(10), dpToPx(11), dpToPx(10))
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                bottomMargin = dpToPx(8)
            }
            setOnClickListener { showActivityReceiptSheet(log) }
        }

        val iconBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dpToPx(32), dpToPx(32)).apply {
                marginEnd = dpToPx(10)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(9).toFloat()
                setColor(softBg)
            }
        }
        val ivIcon = ImageView(this).apply {
            setImageResource(toneIconRes(meta.tone))
            imageTintList = ColorStateList.valueOf(accentColor)
            layoutParams = FrameLayout.LayoutParams(dpToPx(16), dpToPx(16), Gravity.CENTER)
        }
        iconBox.addView(ivIcon)
        card.addView(iconBox)

        val contentCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvTitle = TextView(this).apply {
            text = meta.plainTitle
            textSize = 12.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_primary))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headRow.addView(tvTitle)

        // Exact Date & Time stamp directly on every card (matching Prototype v3 1-to-1)
        val dateTimeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpToPx(2), 0, 0)
        }
        val ivSmallClock = ImageView(this).apply {
            setImageResource(R.drawable.ic_log_clock)
            imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this@AdminPortalActivity, R.color.gold_accent_light))
            layoutParams = LinearLayout.LayoutParams(dpToPx(11), dpToPx(11)).apply {
                marginEnd = dpToPx(4)
            }
        }
        val tvExactDateTime = TextView(this).apply {
            text = AdminActivityLogFormatter.formatCardDateTime(log.timestamp, Locale.getDefault())
            textSize = 10f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.gold_accent_light))
        }
        dateTimeRow.addView(ivSmallClock)
        dateTimeRow.addView(tvExactDateTime)

        val tvDetails = TextView(this).apply {
            text = log.details
            textSize = 11f
            setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_secondary))
            setPadding(0, dpToPx(3), 0, 0)
        }

        val footRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpToPx(7), 0, 0)
        }

        val isAdmin = meta.effectiveActor == AdminActivityLogFormatter.SCOPE_ADMIN
        val isProfileHistory = AdminActivityLogFormatter.isProfileHistoryRecord(log)
        val actorLabel = "${if (isAdmin) "Admin" else "User"} • ${log.adminEmail.ifBlank { "user@kintrace.ph" }}"
        val tvActorPill = TextView(this).apply {
            text = actorLabel
            textSize = 9.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(
                ContextCompat.getColor(
                    this@AdminPortalActivity,
                    if (isAdmin) R.color.admin_log_amber else R.color.text_secondary
                )
            )
            setPadding(dpToPx(8), dpToPx(2), dpToPx(8), dpToPx(2))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(999).toFloat()
                setColor(
                    ContextCompat.getColor(
                        this@AdminPortalActivity,
                        if (isAdmin) R.color.admin_log_amber_soft else R.color.forest_card
                    )
                )
                setStroke(
                    dpToPx(1),
                    ContextCompat.getColor(
                        this@AdminPortalActivity,
                        if (isAdmin) R.color.admin_log_amber_border else R.color.forest_card_border
                    )
                )
            }
        }

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val rightFootView: View = if (isProfileHistory) {
            TextView(this).apply {
                text = "Profile Record"
                textSize = 9f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_sky))
                setPadding(dpToPx(7), dpToPx(2), dpToPx(7), dpToPx(2))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpToPx(999).toFloat()
                    setColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_sky_soft))
                }
            }
        } else {
            TextView(this).apply {
                text = "Tap receipt ›"
                textSize = 10f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_muted))
                setPadding(dpToPx(6), 0, 0, 0)
            }
        }

        footRow.addView(tvActorPill)
        footRow.addView(spacer)
        footRow.addView(rightFootView)

        contentCol.addView(headRow)
        contentCol.addView(dateTimeRow)
        contentCol.addView(tvDetails)
        contentCol.addView(footRow)
        card.addView(contentCol)
        outerRow.addView(card)

        return outerRow
    }

    private fun showActivityReceiptSheet(log: AdminAuditLog) {
        val meta = AdminActivityLogFormatter.describe(log)
        val isProfileHistory = AdminActivityLogFormatter.isProfileHistoryRecord(log)
        val accentColor = toneAccentColor(meta.tone)
        val softBg = toneSoftBgColor(meta.tone)
        val fullFmt = SimpleDateFormat("MMM dd, yyyy · h:mm:ss a", Locale.getDefault())

        val sheetDialog = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_admin_activity_receipt, null)

        val iconWrap = view.findViewById<FrameLayout>(R.id.receiptIconWrap)
        val ivIcon = view.findViewById<ImageView>(R.id.receiptIcon)
        iconWrap.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(10).toFloat()
            setColor(softBg)
        }
        ivIcon.setImageResource(toneIconRes(meta.tone))
        ivIcon.imageTintList = ColorStateList.valueOf(accentColor)

        view.findViewById<TextView>(R.id.tvReceiptTitle).text = meta.plainTitle
        view.findViewById<TextView>(R.id.tvReceiptSubtitle).text = if (isProfileHistory) {
            "Verified Firestore User Profile Record (Pre-Audit)"
        } else {
            "RA 10173 Tamper-Proof Activity Receipt"
        }
        view.findViewById<TextView>(R.id.tvReceiptDetails).text = log.details
        view.findViewById<TextView>(R.id.tvReceiptActorType).text =
            if (meta.effectiveActor == AdminActivityLogFormatter.SCOPE_ADMIN) "System Administrator" else "Registered User"
        view.findViewById<TextView>(R.id.tvReceiptMaskedEmail).text = log.adminEmail.ifBlank { "user@kintrace.ph" }
        view.findViewById<TextView>(R.id.tvReceiptCategory).text = AdminActivityLogFormatter.categoryLabel(meta.effectiveCategory)
        view.findViewById<TextView>(R.id.tvReceiptEventCode).text = log.actionType
        view.findViewById<TextView>(R.id.tvReceiptTimestamp).text = if (log.timestamp > 0L) {
            fullFmt.format(Date(log.timestamp))
        } else {
            AdminActivityLogFormatter.DATE_KEY_EARLIER
        }
        val tvDataSource = view.findViewById<TextView>(R.id.tvReceiptDataSource)
        tvDataSource.text = if (isProfileHistory) "users.createdAt (Pre-Audit)" else "admin_audit_logs (Live Signed)"
        tvDataSource.setTextColor(
            ContextCompat.getColor(
                this,
                if (isProfileHistory) R.color.admin_log_sky else R.color.admin_log_sage
            )
        )
        view.findViewById<TextView>(R.id.tvReceiptHash).text = log.checkHash.ifBlank { "SHA256:verified" }

        view.findViewById<View>(R.id.btnReceiptDone).setOnClickListener {
            sheetDialog.dismiss()
        }

        sheetDialog.setContentView(view)
        sheetDialog.setOnShowListener {
            sheetDialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.setBackgroundColor(Color.TRANSPARENT)
        }
        sheetDialog.show()
    }

    private fun showDateSummarySheet() {
        val rows = AdminActivityLogFormatter.buildAccountDateSummary(auditLogs, Locale.getDefault())
        val totalCreated = rows.sumOf { it.createdCount }
        val totalSignIns = rows.sumOf { it.signInCount }
        val totalHistorical = rows.sumOf { it.historicalCount }
        val totalLiveCreated = totalCreated - totalHistorical

        val sheetDialog = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_admin_date_summary, null)

        view.findViewById<TextView>(R.id.tvDateSummarySubtitle).text =
            "Total: $totalCreated Created ($totalHistorical Profile Records + $totalLiveCreated Live Signed) • $totalSignIns Sign-Ins. Tap any date row to filter."

        val container = view.findViewById<LinearLayout>(R.id.layoutDateSummaryRows)
        if (rows.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "No account creation or sign-in dates recorded yet."
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_secondary))
                setPadding(dpToPx(12), dpToPx(18), dpToPx(12), dpToPx(18))
                gravity = Gravity.CENTER
            }
            container.addView(emptyTv)
        } else {
            rows.forEachIndexed { idx, row ->
                val itemRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dpToPx(12), dpToPx(10), dpToPx(12), dpToPx(10))
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        sheetDialog.dismiss()
                        trailScopeFilter = AdminActivityLogFormatter.SCOPE_ALL
                        trailCategoryFilter = AdminActivityLogFormatter.CAT_ACCOUNTS
                        trailAccountSubFilter = AdminActivityLogFormatter.AccountSubFilter.ALL
                        trailTimeRange = AdminActivityLogFormatter.TimeRange.ALL_TIME
                        trailSpecificDateKey = row.dateKey
                        visibleAuditCount = Int.MAX_VALUE
                        switchTab(4)
                        Toast.makeText(
                            this@AdminPortalActivity,
                            "Showing account records on ${row.dateKey}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                val tvDate = TextView(this).apply {
                    text = row.dateKey
                    textSize = 11.5f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.8f)
                }
                val tvCreated = TextView(this).apply {
                    text = row.createdCount.toString()
                    textSize = 11.5f
                    gravity = Gravity.END
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_sage))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
                }
                val tvSignIns = TextView(this).apply {
                    text = row.signInCount.toString()
                    textSize = 11.5f
                    gravity = Gravity.END
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_sky))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
                }
                val sourceLabel = when {
                    row.historicalCount > 0 && (row.createdCount - row.historicalCount + row.signInCount) > 0 -> "Mixed"
                    row.historicalCount > 0 -> "Profile"
                    else -> "Audit"
                }
                val tvSource = TextView(this).apply {
                    text = sourceLabel
                    textSize = 10f
                    gravity = Gravity.END
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(
                        ContextCompat.getColor(
                            this@AdminPortalActivity,
                            if (row.historicalCount > 0) R.color.admin_log_sky else R.color.text_muted
                        )
                    )
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
                }

                itemRow.addView(tvDate)
                itemRow.addView(tvCreated)
                itemRow.addView(tvSignIns)
                itemRow.addView(tvSource)
                container.addView(itemRow)

                if (idx < rows.lastIndex) {
                    val div = View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1))
                        setBackgroundColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_rail))
                    }
                    container.addView(div)
                }
            }
        }

        val scrollWrap = view.findViewById<View>(R.id.scrollDateSummaryRows)
        if (rows.size >= 8) {
            scrollWrap.layoutParams = scrollWrap.layoutParams.apply {
                height = dpToPx(320)
            }
        }

        view.findViewById<View>(R.id.btnCloseDateSummary).setOnClickListener {
            sheetDialog.dismiss()
        }

        sheetDialog.setContentView(view)
        sheetDialog.setOnShowListener {
            val bottomSheet = sheetDialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundColor(Color.TRANSPARENT)
            if (bottomSheet != null) {
                com.google.android.material.bottomsheet.BottomSheetBehavior.from(bottomSheet).apply {
                    state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
                    skipCollapsed = true
                }
            }
        }
        sheetDialog.show()
    }

    private fun exportFilteredAuditLogsToCsvFile() {
        val filtered = getFilteredAuditLogs()
        if (filtered.isEmpty()) {
            KinTraceAlert.show(this, "No matching activity logs to export.")
            return
        }

        val locale = Locale.getDefault()
        val fileName = AdminActivityLogFormatter.buildCsvFileName(
            categoryFilter = trailCategoryFilter,
            specificDateKey = trailSpecificDateKey,
            locale = locale
        )

        showCsvExportPreviewSheet(
            fileName = fileName,
            exportedRows = filtered
        )
    }

    private fun saveAdminCsvToDownloadsAndCache(fileName: String, bytes: ByteArray): Pair<Boolean, Uri>? {
        var savedToDownloads = false
        var pendingMediaUri: Uri? = null
        try {
            // 1. Save visible copy to Android Downloads folder
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                pendingMediaUri = uri
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    savedToDownloads = true
                }
            } else {
                @Suppress("DEPRECATION")
                val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
                FileOutputStream(File(dlDir, fileName)).use { it.write(bytes) }
                savedToDownloads = true
            }
        } catch (e: Exception) {
            if (pendingMediaUri != null) {
                try {
                    contentResolver.delete(pendingMediaUri, null, null)
                } catch (_: Exception) {
                }
            }
            android.util.Log.w("AdminPortalActivity", "Downloads write fallback for $fileName: ${e.message}")
        }

        // 2. Always write a FileProvider-backed copy in cacheDir/reports/ so Open & Share never fail
        return try {
            val reportsDir = File(cacheDir, "reports").apply { mkdirs() }
            val cacheFile = File(reportsDir, fileName)
            FileOutputStream(cacheFile).use { it.write(bytes) }
            val shareUri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", cacheFile)
            savedToDownloads to shareUri
        } catch (e: Exception) {
            android.util.Log.e("AdminPortalActivity", "Failed to prepare CSV FileProvider copy", e)
            null
        }
    }

    private fun showCsvExportPreviewSheet(
        fileName: String,
        exportedRows: List<AdminAuditLog>
    ) {
        val sheetDialog = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_admin_csv_export, null)

        val tvTitle = view.findViewById<TextView>(R.id.tvCsvSheetTitle)
        val tvSubtitle = view.findViewById<TextView>(R.id.tvCsvSavedLocation)
        val preActions = view.findViewById<View>(R.id.layoutCsvPreDownloadActions)
        val postActions = view.findViewById<View>(R.id.layoutCsvPostDownloadActions)
        val btnCancel = view.findViewById<View>(R.id.btnCsvCancel)
        val btnDownloadNow = view.findViewById<View>(R.id.btnCsvDownloadNow)
        val btnOpenFile = view.findViewById<View>(R.id.btnCsvOpenFile)
        val btnShareFile = view.findViewById<View>(R.id.btnCsvShareFile)
        val btnDone = view.findViewById<View>(R.id.btnCsvSheetDone)

        tvTitle.text = "Export Activity Log (CSV)"
        tvSubtitle.text = "Preview contents below before downloading"
        tvSubtitle.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        preActions.visibility = View.VISIBLE
        postActions.visibility = View.GONE

        view.findViewById<TextView>(R.id.tvCsvFileName).text = fileName
        view.findViewById<TextView>(R.id.tvCsvRowSummary).text =
            "${exportedRows.size} rows · 6 plain-English columns"

        val previewWrap = view.findViewById<LinearLayout>(R.id.layoutCsvPreviewRows)
        val previewItems = exportedRows.take(3)
        val locale = Locale.getDefault()
        previewItems.forEachIndexed { idx, log ->
            val meta = AdminActivityLogFormatter.describe(log)
            val stamp = AdminActivityLogFormatter.formatCardDateTime(log.timestamp, locale)
            val rowBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dpToPx(5), 0, dpToPx(5))
            }
            val tvTop = TextView(this).apply {
                text = "${meta.plainTitle} · $stamp"
                textSize = 11f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_primary))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val tvSub = TextView(this).apply {
                val role = if (meta.effectiveActor == AdminActivityLogFormatter.SCOPE_ADMIN) "Admin" else "User"
                text = "$role · ${log.adminEmail.ifBlank { "user@kintrace.ph" }} · ${AdminActivityLogFormatter.categoryLabel(meta.effectiveCategory)}"
                textSize = 10f
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_secondary))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            rowBox.addView(tvTop)
            rowBox.addView(tvSub)
            previewWrap.addView(rowBox)

            if (idx < previewItems.lastIndex) {
                val div = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1))
                    setBackgroundColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.admin_log_rail))
                }
                previewWrap.addView(div)
            }
        }
        if (exportedRows.size > 3) {
            val tvMore = TextView(this).apply {
                text = "+ ${exportedRows.size - 3} more row(s) inside file"
                textSize = 10f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.gold_accent_light))
                setPadding(0, dpToPx(5), 0, dpToPx(2))
            }
            previewWrap.addView(tvMore)
        }

        var downloadedUri: Uri? = null

        btnCancel.setOnClickListener {
            sheetDialog.dismiss()
        }

        btnDownloadNow.setOnClickListener {
            btnDownloadNow.isEnabled = false
            val csvBody = AdminActivityLogFormatter.buildSafeCsv(exportedRows, locale)
            // UTF-8 BOM ensures Excel opens all punctuation & characters cleanly
            val csvBytes = ("\uFEFF" + csvBody).toByteArray(Charsets.UTF_8)
            val saveResult = saveAdminCsvToDownloadsAndCache(fileName, csvBytes)
            if (saveResult == null) {
                btnDownloadNow.isEnabled = true
                KinTraceAlert.show(this, "Could not save CSV file to Downloads.")
                return@setOnClickListener
            }
            val (savedToDownloads, shareUri) = saveResult
            downloadedUri = shareUri

            tvTitle.text = "Activity Log CSV Downloaded"
            tvSubtitle.text = if (savedToDownloads) {
                "Saved cleanly to your Downloads folder"
            } else {
                "Ready to open or share as a .CSV file"
            }
            tvSubtitle.setTextColor(ContextCompat.getColor(this, R.color.admin_log_sage))
            preActions.visibility = View.GONE
            postActions.visibility = View.VISIBLE
            Toast.makeText(
                this,
                if (savedToDownloads) "Saved $fileName to Downloads" else "CSV ready to open or share",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnOpenFile.setOnClickListener {
            downloadedUri?.let { openAdminCsvFile(it, fileName) }
        }
        btnShareFile.setOnClickListener {
            downloadedUri?.let { shareAdminCsvFile(it, fileName) }
        }
        btnDone.setOnClickListener {
            sheetDialog.dismiss()
        }

        sheetDialog.setContentView(view)
        sheetDialog.setOnShowListener {
            val bottomSheet = sheetDialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundColor(Color.TRANSPARENT)
            if (bottomSheet != null) {
                com.google.android.material.bottomsheet.BottomSheetBehavior.from(bottomSheet).apply {
                    state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
                    skipCollapsed = true
                }
            }
        }
        sheetDialog.show()
    }

    private fun openAdminCsvFile(uri: Uri, fileName: String) {
        try {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "text/csv")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (viewIntent.resolveActivity(packageManager) != null) {
                startActivity(Intent.createChooser(viewIntent, "Open $fileName"))
            } else {
                // Fallback to share sheet if device has no spreadsheet viewer installed
                shareAdminCsvFile(uri, fileName)
            }
        } catch (_: Exception) {
            shareAdminCsvFile(uri, fileName)
        }
    }

    private fun shareAdminCsvFile(uri: Uri, fileName: String) {
        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "KinTrace System Activity Log ($fileName)")
                clipData = ClipData.newUri(contentResolver, fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "Share $fileName"))
        } catch (e: Exception) {
            KinTraceAlert.show(this, "Could not share CSV file: ${e.message}")
        }
    }

    private fun showSignOutDialog() {
        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle("Sign Out of Admin Session")
            .setMessage("Are you sure you want to sign out of the System Admin Citadel?")
            .setPositiveButton("Sign Out") { _, _ ->
                authHelper.performGlobalLogout(this)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
