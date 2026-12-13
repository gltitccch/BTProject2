package com.example.btproject2.ui.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.AdminAuditLog
import com.example.btproject2.models.ArchivedMemberRecord
import com.example.btproject2.models.MergeCollisionRecord
import com.example.btproject2.models.Person
import com.example.btproject2.models.SystemAnnouncement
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
    private lateinit var tabTelemetryBtn: TextView
    private lateinit var tabBroadcasterBtn: TextView
    private lateinit var tabQuotaBtn: TextView
    private lateinit var tabOpsBtn: TextView

    // Tab Containers
    private lateinit var layoutTelemetryContent: LinearLayout
    private lateinit var layoutBroadcasterContent: LinearLayout
    private lateinit var layoutQuotaContent: LinearLayout
    private lateinit var layoutOpsContent: LinearLayout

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

    // Audit Trail Container & Filters
    private lateinit var layoutAuditList: LinearLayout
    private var trailScopeFilter: String = "ALL"     // "ALL", "USER", "ADMIN"
    private var trailCategoryFilter: String = "ALL"  // "ALL", "ACCOUNTS", "MEMBERS", "EXPORTS", "TRACING"
    private var trailTimeMode: Int = 0               // 0 = All Time, 1 = Today, 2 = 7 Days
    private var trailSearchQuery: String = ""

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

        val openTab = intent.getIntExtra("OPEN_TAB", -1)
        if (openTab >= 0) {
            switchTab(openTab)
        }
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
        tabTelemetryBtn = findViewById(R.id.tabTelemetryBtn)
        tabBroadcasterBtn = findViewById(R.id.tabBroadcasterBtn)
        tabQuotaBtn = findViewById(R.id.tabQuotaBtn)
        tabOpsBtn = findViewById(R.id.tabOpsBtn)

        // Containers
        layoutTelemetryContent = findViewById(R.id.layoutTelemetryContent)
        layoutBroadcasterContent = findViewById(R.id.layoutBroadcasterContent)
        layoutQuotaContent = findViewById(R.id.layoutQuotaContent)
        layoutOpsContent = findViewById(R.id.layoutOpsContent)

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

        // Audit Trail + Filter Wiring
        layoutAuditList = findViewById(R.id.layoutAuditList)
        setupAuditTrailControls()
    }

    private fun setupNavigationTabs() {
        tabTelemetryBtn.setOnClickListener { switchTab(0) }
        tabBroadcasterBtn.setOnClickListener { switchTab(1) }
        tabQuotaBtn.setOnClickListener { switchTab(2) }
        tabOpsBtn.setOnClickListener { switchTab(3) }
    }

    private fun switchTab(tabIndex: Int) {
        val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_active)
        val inactiveBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_inactive)
        val activeColor = ContextCompat.getColor(this, R.color.white)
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
        auditLogs.add(0, log)
        firestoreHelper.logAdminAuditAction(log)
        renderAuditLogs()
    }

    private fun seedInitialAuditLogs() {
        val now = System.currentTimeMillis()
        val fallbackLogs = listOf(
            AdminAuditLog(
                id = "AUDIT_${now - 100000}",
                actionType = "CITADEL_SESSION_INIT",
                targetId = "citadel_hub",
                details = "Admin session authenticated for Super Admin (${authHelper.getCurrentUser()?.email ?: "admin@kintrace.ph"})",
                checkHash = generateSha256Badge("CITADEL_SESSION_INIT", "citadel_hub", now - 100000),
                timestamp = now - 100000
            )
        )
        if (auditLogs.isEmpty()) {
            auditLogs.addAll(fallbackLogs)
        }
        firestoreHelper.fetchAdminAuditLogs(limit = 150, onSuccess = { cloudLogs ->
            runOnUiThread {
                if (cloudLogs.isNotEmpty()) {
                    val existingIds = cloudLogs.map { it.id }.toSet()
                    val localUnsynced = auditLogs.filter { it.id !in existingIds && !it.id.startsWith("AUDIT_${now - 100000}") }
                    auditLogs.clear()
                    auditLogs.addAll((localUnsynced + cloudLogs).sortedByDescending { it.timestamp })
                    renderAuditLogs()
                }
            }
        })
    }

    private fun setupAuditTrailControls() {
        val tabAll = findViewById<TextView>(R.id.tabTrailAll)
        val tabUser = findViewById<TextView>(R.id.tabTrailUser)
        val tabAdmin = findViewById<TextView>(R.id.tabTrailAdmin)
        val chipAll = findViewById<TextView>(R.id.chipTrailCatAll)
        val chipAcc = findViewById<TextView>(R.id.chipTrailCatAccounts)
        val chipMembers = findViewById<TextView>(R.id.chipTrailCatNodes)
        val chipExp = findViewById<TextView>(R.id.chipTrailCatExports)
        val chipTracing = findViewById<TextView>(R.id.chipTrailCatTracing)
        val chipTime = findViewById<TextView>(R.id.chipTrailTimeToggle)
        val btnExport = findViewById<TextView>(R.id.btnExportTrailCsv)
        val etSearch = findViewById<EditText>(R.id.etSearchAuditTrail)

        fun refreshFilterStyles() {
            val activeBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_active)
            val inactiveChipBg = ContextCompat.getDrawable(this, R.drawable.bg_admin_tab_inactive)
            val white = ContextCompat.getColor(this, R.color.white)
            val muted = ContextCompat.getColor(this, R.color.text_secondary)

            listOf(tabAll to "ALL", tabUser to "USER", tabAdmin to "ADMIN").forEach { (tv, key) ->
                val on = trailScopeFilter == key
                tv?.background = if (on) activeBg else null
                tv?.setTextColor(if (on) white else muted)
            }
            listOf(
                chipAll to "ALL",
                chipAcc to "ACCOUNTS",
                chipMembers to "MEMBERS",
                chipExp to "EXPORTS",
                chipTracing to "TRACING"
            ).forEach { (tv, key) ->
                val on = trailCategoryFilter == key
                tv?.background = if (on) activeBg else inactiveChipBg
                tv?.setTextColor(if (on) white else muted)
            }
            chipTime?.text = when (trailTimeMode) {
                1 -> "🕒 Today"
                2 -> "🕒 7 Days"
                else -> "🕒 All Time"
            }
        }

        tabAll?.setOnClickListener { trailScopeFilter = "ALL"; refreshFilterStyles(); renderAuditLogs() }
        tabUser?.setOnClickListener { trailScopeFilter = "USER"; refreshFilterStyles(); renderAuditLogs() }
        tabAdmin?.setOnClickListener { trailScopeFilter = "ADMIN"; refreshFilterStyles(); renderAuditLogs() }

        chipAll?.setOnClickListener { trailCategoryFilter = "ALL"; refreshFilterStyles(); renderAuditLogs() }
        chipAcc?.setOnClickListener { trailCategoryFilter = "ACCOUNTS"; refreshFilterStyles(); renderAuditLogs() }
        chipMembers?.setOnClickListener { trailCategoryFilter = "MEMBERS"; refreshFilterStyles(); renderAuditLogs() }
        chipExp?.setOnClickListener { trailCategoryFilter = "EXPORTS"; refreshFilterStyles(); renderAuditLogs() }
        chipTracing?.setOnClickListener { trailCategoryFilter = "TRACING"; refreshFilterStyles(); renderAuditLogs() }

        chipTime?.setOnClickListener {
            trailTimeMode = (trailTimeMode + 1) % 3
            refreshFilterStyles()
            renderAuditLogs()
        }

        etSearch?.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                trailSearchQuery = s?.toString()?.trim().orEmpty()
                renderAuditLogs()
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        btnExport?.setOnClickListener {
            val filtered = getFilteredAuditLogs()
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
            val csv = buildString {
                appendLine("Timestamp,ActorType,Category,ActionType,MaskedActor,Details,SHA256")
                for (log in filtered) {
                    val safeDetails = log.details.replace("\"", "'").replace("\n", " ")
                    appendLine("\"${fmt.format(Date(log.timestamp))}\",\"${log.actorType}\",\"${log.category}\",\"${log.actionType}\",\"${log.adminEmail}\",\"$safeDetails\",\"${log.checkHash}\"")
                }
            }
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_SUBJECT, "KinTrace RA 10173 System Activity Log (${filtered.size} entries)")
                putExtra(Intent.EXTRA_TEXT, csv)
            }
            startActivity(Intent.createChooser(share, "Export RA 10173 System Activity Log"))
        }

        refreshFilterStyles()
    }

    private fun getFilteredAuditLogs(): List<AdminAuditLog> {
        val now = System.currentTimeMillis()
        val cutoff = when (trailTimeMode) {
            1 -> now - 24L * 60 * 60 * 1000L
            2 -> now - 7L * 24L * 60 * 60 * 1000L
            else -> 0L
        }
        val q = trailSearchQuery.lowercase()
        return auditLogs.filter { log ->
            val effectiveActor = if (log.actorType.equals("USER", ignoreCase = true) || log.id.startsWith("USER_")) "USER" else "ADMIN"
            if (trailScopeFilter != "ALL" && effectiveActor != trailScopeFilter) return@filter false
            if (trailCategoryFilter != "ALL") {
                val catMatches = if (trailCategoryFilter == "MEMBERS") {
                    log.category.equals("MEMBERS", ignoreCase = true) || log.category.equals("NODES", ignoreCase = true)
                } else {
                    log.category.equals(trailCategoryFilter, ignoreCase = true)
                }
                if (!catMatches) return@filter false
            }
            if (cutoff > 0L && log.timestamp < cutoff) return@filter false
            if (q.isNotBlank() && !("${log.actionType} ${log.details} ${log.adminEmail}".lowercase().contains(q))) return@filter false
            true
        }
    }

    private fun renderAuditLogs() {
        layoutAuditList.removeAllViews()
        val dateTimeFormat = SimpleDateFormat("MMM dd, yyyy · hh:mm:ss a", Locale.getDefault())
        val filtered = getFilteredAuditLogs()

        if (filtered.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "No matching activity log entries."
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_secondary))
                setPadding(16, 24, 16, 24)
                gravity = android.view.Gravity.CENTER
            }
            layoutAuditList.addView(emptyTv)
            return
        }

        for (log in filtered.take(20)) {
            val isUserEvent = log.actorType.equals("USER", ignoreCase = true) || log.id.startsWith("USER_")
            val itemLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = ContextCompat.getDrawable(this@AdminPortalActivity, R.drawable.bg_admin_code_box)
                setPadding(24, 20, 24, 20)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 0, 0, 14)
                }
            }

            val headerLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }

            val tagPrefix = if (isUserEvent) "👤 USER" else "🛡️ ADMIN"
            val tvTitle = TextView(this).apply {
                text = "$tagPrefix • ${log.actionType}"
                textSize = 10.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvHash = TextView(this).apply {
                text = log.checkHash
                textSize = 8.5f
                setTypeface(android.graphics.Typeface.MONOSPACE)
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.primary))
            }

            headerLayout.addView(tvTitle)
            headerLayout.addView(tvHash)

            val tvDetails = TextView(this).apply {
                text = log.details
                textSize = 10.5f
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_secondary))
                setPadding(0, 6, 0, 0)
            }

            val tvMeta = TextView(this).apply {
                text = dateTimeFormat.format(Date(log.timestamp))
                textSize = 9.5f
                setTextColor(ContextCompat.getColor(this@AdminPortalActivity, R.color.text_secondary))
                setPadding(0, 4, 0, 0)
            }

            itemLayout.addView(headerLayout)
            itemLayout.addView(tvDetails)
            itemLayout.addView(tvMeta)
            layoutAuditList.addView(itemLayout)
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
