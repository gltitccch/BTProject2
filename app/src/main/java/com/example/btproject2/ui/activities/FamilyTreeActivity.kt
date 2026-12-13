package com.example.btproject2.ui.activities

import android.animation.ValueAnimator
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.FanChartLayoutEngine
import com.example.btproject2.engine.FanChartLayoutEngine.FanColorLens
import com.example.btproject2.engine.FanChartLayoutEngine.FanMode
import com.example.btproject2.engine.FanChartLayoutEngine.FanShape
import com.example.btproject2.engine.FanChartLayoutEngine.FanSlice
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.Person
import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.PedigreeFanChartSyncCoordinator
import com.example.btproject2.ui.adapters.TreeMemberAdapter
import com.example.btproject2.ui.dialogs.ActionRestrictedDialog
import com.example.btproject2.ui.views.FanChartView
import com.example.btproject2.utils.AddChildBiologicalParentDialogHelper
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.TreePreferences
import kotlin.math.roundToInt

class FamilyTreeActivity : AppCompatActivity() {

    private val firestoreHelper = FirestoreHelper()
    private var treeId = ""
    private var currentTreeName = "Family Tree"
    private val recentlyDeletedIds = mutableSetOf<String>()

    private lateinit var rvTree: RecyclerView
    private lateinit var webViewFan: View
    private lateinit var fanChartView: FanChartView
    private lateinit var btnPedigree: TextView
    private lateinit var btnFanChart: TextView
    private lateinit var btnInteractiveTree: TextView
    private lateinit var tvMemberCount: TextView
    private lateinit var treeAdapter: TreeMemberAdapter

    // Living Lineage Atlas controls
    private lateinit var etFanSearch: EditText
    private lateinit var btnClearFanSearch: TextView
    private lateinit var btnFanRootPicker: TextView
    private lateinit var chipFan180: TextView
    private lateinit var chipFan250: TextView
    private lateinit var chipFan360: TextView
    private lateinit var chipLensGen: TextView
    private lateinit var chipLensBranch: TextView
    private lateinit var chipLensVital: TextView
    private lateinit var chipLensBio: TextView
    private lateinit var tvFanStatusPill: TextView
    private lateinit var cardFanSearchResults: LinearLayout
    private lateinit var containerFanSearchResults: LinearLayout
    private lateinit var layoutFanZoomHud: LinearLayout
    private lateinit var btnFanZoomIn: TextView
    private lateinit var tvFanZoomPct: TextView
    private lateinit var btnFanZoomOut: TextView
    private lateinit var btnFanZoomReset: TextView
    private lateinit var cardFanAction: LinearLayout
    private lateinit var tvFanActionInitials: TextView
    private lateinit var tvFanActionName: TextView
    private lateinit var tvFanActionMeta: TextView
    private lateinit var btnFanActionClose: TextView
    private lateinit var btnFanActionProfile: TextView
    private lateinit var btnFanActionAdd: TextView
    private lateinit var btnFanActionFocus: TextView
    private lateinit var btnFanActionTrace: TextView
    private lateinit var btnFanActionTree: TextView
    private lateinit var layoutFanLegend: LinearLayout
    private var floatingMagneticTreeLegend: com.example.btproject2.ui.views.FloatingMagneticLegendRailView? = null

    private var allPersons: List<Person> = emptyList()
    private var latestGenMap: Map<String, Int> = emptyMap()
    private var selectedFanPersonId: String? = null
    private var pendingFocusMemberId: String? = null
    private var treePrivacy: com.example.btproject2.models.PrivacySettings = com.example.btproject2.models.PrivacySettings()
    private var effectiveRole: com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole =
        com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
    private var isViewer = true
    fun isViewerUser(): Boolean = isViewer

    internal val syncCoordinator by lazy {
        PedigreeFanChartSyncCoordinator(
            treeId = treeId,
            listenerKey = "FamilyTreeActivity@${System.identityHashCode(this)}",
            screenType = AffectedScreen.PEDIGREE_VIEW,
            allPersonsList = allPersons,
            onTreeUpdated = { updatedList, _ ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    allPersons = com.example.btproject2.engine.TreeValidationIntegrityGuard
                        .sanitizeForTreePlotting(updatedList)
                    tvMemberCount.text = "${allPersons.size} members"

                    val layoutManager = rvTree.layoutManager as? LinearLayoutManager
                    val scrollState = layoutManager?.onSaveInstanceState()

                    Thread {
                        val genMap = computeGenerationMap(allPersons)
                        val items = buildGenerationItems(allPersons, genMap)
                        val focal = findDefaultFocalPerson(allPersons)
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            treeAdapter.submitItems(items, allPersons, focal)
                            scrollState?.let { layoutManager?.onRestoreInstanceState(it) }

                            if (webViewFan.visibility == View.VISIBLE) {
                                renderFanChart(allPersons, genMap)
                            }
                        }
                    }.start()
                }
            },
            onMemberDeleted = { deletedId ->
                recentlyDeletedIds.add(deletedId)
            }
        )
    }

    private val memberDetailLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val deletedId = result.data?.getStringExtra("deletedPersonId")
            if (!deletedId.isNullOrEmpty()) {
                recentlyDeletedIds.add(deletedId)
                if (selectedFanPersonId == deletedId) {
                    dismissFanActionCard()
                }
                allPersons = allPersons.filter { it.id != deletedId }
                syncCoordinator.allPersonsList = allPersons
                tvMemberCount.text = "${allPersons.size} members"
                val items = buildGenerationItems(allPersons)
                val focal = findDefaultFocalPerson(allPersons)
                treeAdapter.submitItems(items, allPersons, focal)
                if (webViewFan.visibility == View.VISIBLE) {
                    renderFanChart(allPersons)
                }
            }
        }
    }

    private val networkListener: (com.example.btproject2.utils.NetworkStateMonitor.NetworkState) -> Unit = { state ->
        com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.updateNetworkState(this, state) {
            loadTree()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_family_tree)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)
        currentTreeName = TreePreferences.getActiveTreeName(this).ifBlank { "Family Tree" }
        pendingFocusMemberId = intent.getStringExtra("FOCUS_MEMBER_ID")?.takeIf { it.isNotBlank() }

        val btnBack = findViewById<TextView>(R.id.btnBack)
        tvMemberCount = findViewById(R.id.tvMemberCount)
        btnPedigree = findViewById(R.id.btnPedigree)
        btnFanChart = findViewById(R.id.btnFanChart)
        btnInteractiveTree = findViewById(R.id.btnInteractiveTree)
        rvTree = findViewById(R.id.rvTree)
        webViewFan = findViewById(R.id.webViewFan)

        bindFanAtlasViews()
        setupFanAtlasInteractions()

        btnBack.setOnClickListener { finish() }

        // ── Floating Heritage Island Bottom Navigation Coordinator ──
        com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.setup(
            activity = this,
            activeTab = com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.NavTab.TREE,
            treeIdProvider = { treeId },
            onProfileClicked = {
                val intent = Intent(this, HomeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                }
                startActivity(intent)
            }
        )

        val tvTreeRoleBadge = findViewById<TextView>(R.id.tvTreeRoleBadge)
        val layoutViewerBanner = findViewById<View>(R.id.layoutViewerBanner)
        val authHelper = com.example.btproject2.firebase.AuthHelper()
        val currentUserId = authHelper.getCurrentUserId() ?: ""

        fun applyRoleAndPrivacyToUi() {
            val isOwnerRole = effectiveRole.isOwnerOrCoOwner
            val isEditorRole = effectiveRole.hasEditRights && !isOwnerRole
            isViewer = !effectiveRole.hasEditRights
            when {
                isOwnerRole -> {
                    tvTreeRoleBadge.text = "★ Owner • Full access"
                    layoutViewerBanner.visibility = View.GONE
                }
                isEditorRole -> {
                    tvTreeRoleBadge.text = "✎ Editor - Edit access"
                    layoutViewerBanner.visibility = View.GONE
                }
                else -> {
                    tvTreeRoleBadge.text = "Viewer • Read-only access"
                    layoutViewerBanner.visibility = View.VISIBLE
                }
            }
            if (::treeAdapter.isInitialized) {
                treeAdapter.privacySettings = treePrivacy
                treeAdapter.effectiveRole = effectiveRole
                treeAdapter.notifyDataSetChanged()
            }
            if (::fanChartView.isInitialized) {
                fanChartView.isViewerPrivacyMode = isViewer
                fanChartView.hideDeceasedStatus = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, effectiveRole)
                fanChartView.hideBirthDates = isViewer && (treePrivacy.hideBirthDates || treePrivacy.protectLivingRelatives)
                fanChartView.invalidate()
            }
            if (::chipLensVital.isInitialized) {
                chipLensVital.visibility = if (com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, effectiveRole)) {
                    View.GONE
                } else {
                    View.VISIBLE
                }
            }
            applyViewerStateToFanAction()
        }

        applyRoleAndPrivacyToUi()

        firestoreHelper.getPrivacySettings(treeId,
            onSuccess = { privacy ->
                treePrivacy = privacy
                applyRoleAndPrivacyToUi()
            },
            onFailure = {}
        )

        firestoreHelper.getTree(treeId,
            onSuccess = { tree ->
                if (tree != null && tree.name.isNotBlank()) {
                    currentTreeName = tree.name
                }
                if (tree == null) {
                    effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                    applyRoleAndPrivacyToUi()
                } else {
                    firestoreHelper.getUserMembership(currentUserId, treeId,
                        onSuccess = { member ->
                            effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.resolveEffectiveRole(
                                currentUserId = currentUserId,
                                tree = tree,
                                member = member,
                                privacy = treePrivacy,
                                networkFailed = false
                            )
                            applyRoleAndPrivacyToUi()
                        },
                        onFailure = {
                            effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                            applyRoleAndPrivacyToUi()
                        }
                    )
                }
            },
            onFailure = {
                effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                applyRoleAndPrivacyToUi()
            }
        )

        // RecyclerView setup
        treeAdapter = TreeMemberAdapter { person ->
            val intent = Intent(this, MemberDetailActivity::class.java).apply {
                putExtra("personId", person.id)
                putExtra("TREE_ID", treeId)
                putExtra("isViewer", isViewer)
            }
            memberDetailLauncher.launch(intent)
        }
        rvTree.layoutManager = LinearLayoutManager(this)
        rvTree.adapter = treeAdapter

        val btnTreeLegend = findViewById<TextView>(R.id.btnTreeLegend)
        btnTreeLegend?.setOnClickListener { showTreeLegendDialog() }
        floatingMagneticTreeLegend = findViewById<com.example.btproject2.ui.views.FloatingMagneticLegendRailView>(R.id.floatingMagneticTreeLegend)?.apply {
            setSafeInsets(topDp = 8, bottomDp = 16, zoomBottomDp = 16)
            onOpenClassicGuide = { showTreeLegendDialog() }
        }

        val btnQuickAssistTree = findViewById<TextView>(R.id.btnQuickAssistTree)
        btnQuickAssistTree?.setOnClickListener {
            val ctx = if (webViewFan.visibility == View.VISIBLE) {
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.FAN_CHART
            } else {
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.PEDIGREE_FAN_CHART
            }
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.newInstance(ctx)
                .show(supportFragmentManager, "QuickAssistFamilyTree")
        }

        val btnExportTree = findViewById<TextView>(R.id.btnExportTree)
        btnExportTree?.setOnClickListener {
            val intent = Intent(this, ExportTreeActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
                if (webViewFan.visibility == View.VISIBLE) {
                    putExtra("PREFER_FAN_EXPORT", true)
                }
            }
            startActivity(intent)
        }

        val btnTreeToolsMenu = findViewById<TextView>(R.id.btnTreeToolsMenu)
        btnTreeToolsMenu?.setOnClickListener { anchorView ->
            com.example.btproject2.ui.dialogs.TreeToolsPopoverHelper.show(
                context = this,
                anchor = anchorView,
                showConnect = !isViewer,
                showAudit = true,
                showOrganize = false,
                onConnect = {
                    val activeTreeId = treeId.ifBlank { TreePreferences.getActiveTreeId(this@FamilyTreeActivity) }
                    val intent = Intent(this, MergeBranchesActivity::class.java).apply {
                        putExtra("TREE_ID", activeTreeId)
                        putExtra("treeId", activeTreeId)
                    }
                    startActivity(intent)
                },
                onAudit = {
                    val activeTreeId = treeId.ifBlank { TreePreferences.getActiveTreeId(this@FamilyTreeActivity) }
                    val intent = Intent(this, TreeAuditActivity::class.java).apply {
                        putExtra("TREE_ID", activeTreeId)
                        putExtra("treeId", activeTreeId)
                    }
                    startActivity(intent)
                },
                onExport = { btnExportTree?.performClick() },
                onLegend = { btnTreeLegend?.performClick() }
            )
        }

        // Tab buttons
        btnPedigree.setOnClickListener { switchTab(pedigree = true) }
        btnFanChart.setOnClickListener { switchTab(pedigree = false) }
        btnInteractiveTree.setOnClickListener {
            com.example.btproject2.utils.KinTraceSpotlightManager.dismissActiveOverlay()
            com.example.btproject2.utils.KinTraceSpotlightManager.cancelPendingTutorials()
            val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
                putExtra("TREE_ID", treeId)
                putExtra("viewMode", "MAIN")
                selectedFanPersonId?.takeIf { it.isNotBlank() }?.let {
                    putExtra("FOCUS_MEMBER_ID", it)
                }
            }
            startActivity(intent)
        }

        val openFanOnLaunch = intent.getStringExtra("OPEN_TAB").equals("FAN_CHART", ignoreCase = true)
        switchTab(pedigree = !openFanOnLaunch)

        loadTree()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newTreeId = intent.getStringExtra("TREE_ID") ?: intent.getStringExtra("treeId")
        val focusId = intent.getStringExtra("FOCUS_MEMBER_ID")?.takeIf { it.isNotBlank() }
        if (!newTreeId.isNullOrBlank() && newTreeId != treeId) {
            treeId = newTreeId
            selectedFanPersonId = null
            pendingFocusMemberId = focusId
            loadTree()
        } else if (focusId != null) {
            pendingFocusMemberId = focusId
        }
        if (intent.getStringExtra("OPEN_TAB").equals("FAN_CHART", ignoreCase = true)) {
            switchTab(pedigree = false)
            if (focusId != null && allPersons.any { it.id == focusId }) {
                applyPendingFanFocus(focusId)
            }
        }
    }

    private val accessGuard = com.example.btproject2.sync.ActiveTreeAccessGuard()

    override fun onStart() {
        super.onStart()
        syncCoordinator.register()
        com.example.btproject2.utils.NetworkStateMonitor.startMonitoring(this)
        com.example.btproject2.utils.NetworkStateMonitor.addListener(networkListener)
        val effectiveTreeId = treeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this) }
        accessGuard.attach(this, effectiveTreeId) { loadTree() }
    }

    override fun onStop() {
        accessGuard.detach()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (::fanChartView.isInitialized) {
            fanChartView.updateThemeColors()
            updateFanLegend()
        }
        floatingMagneticTreeLegend?.refreshTheme()
        loadTree()

        if (webViewFan.visibility == View.VISIBLE) {
            com.example.btproject2.utils.KinTraceSpotlightManager.cancelPendingTutorials(
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.FAMILY_TREE_PEDIGREE
            )
            com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialIfNotSeen(
                this,
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.FAN_CHART,
                treeId = treeId
            )
        } else {
            com.example.btproject2.utils.KinTraceSpotlightManager.cancelPendingTutorials(
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.FAN_CHART
            )
            com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialIfNotSeen(
                this,
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.FAMILY_TREE_PEDIGREE,
                treeId = treeId
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        syncCoordinator.unregister()
        com.example.btproject2.utils.NetworkStateMonitor.removeListener(networkListener)
    }

    private fun switchTab(pedigree: Boolean) {
        val activeColor = ContextCompat.getColor(this, R.color.btn_gold_text)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)

        fun styleSegment(tv: TextView, isActive: Boolean) {
            tv.setBackgroundResource(if (isActive) R.drawable.bg_segmented_item_active else android.R.color.transparent)
            val color = if (isActive) activeColor else inactiveColor
            tv.setTextColor(color)
            TextViewCompat.setCompoundDrawableTintList(
                tv,
                ColorStateList.valueOf(color)
            )
        }

        com.example.btproject2.utils.KinTraceSpotlightManager.dismissActiveOverlay()
        com.example.btproject2.utils.KinTraceSpotlightManager.cancelPendingTutorials()

        if (pedigree) {
            com.example.btproject2.utils.KinTraceSpotlightManager.cancelPendingTutorials(
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.FAN_CHART
            )
            styleSegment(btnPedigree, true)
            styleSegment(btnFanChart, false)
            styleSegment(btnInteractiveTree, false)
            rvTree.visibility = View.VISIBLE
            webViewFan.visibility = View.GONE
            floatingMagneticTreeLegend?.visibility = View.VISIBLE
            com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialIfNotSeen(
                this,
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.FAMILY_TREE_PEDIGREE,
                treeId = treeId
            )
        } else {
            com.example.btproject2.utils.KinTraceSpotlightManager.cancelPendingTutorials(
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.FAMILY_TREE_PEDIGREE
            )
            styleSegment(btnPedigree, false)
            styleSegment(btnFanChart, true)
            styleSegment(btnInteractiveTree, false)
            rvTree.visibility = View.GONE
            webViewFan.visibility = View.VISIBLE
            floatingMagneticTreeLegend?.visibility = View.GONE
            com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialIfNotSeen(
                this,
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.FAN_CHART,
                treeId = treeId
            )
            if (allPersons.isNotEmpty()) {
                Thread {
                    val genMap = computeGenerationMap(allPersons)
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            renderFanChart(allPersons, genMap)
                        }
                    }
                }.start()
            }
        }
    }

    private fun showTreeLegendDialog() {
        com.example.btproject2.ui.dialogs.TreeLegendBottomSheetHelper.show(this)
    }

    private fun findDefaultFocalPerson(persons: List<Person>): Person? {
        if (persons.isEmpty()) return null
        val currentUser = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Throwable) { null }
        val uName = (currentUser?.displayName ?: "").lowercase().trim()

        if (uName.isNotEmpty()) {
            val userMatch = persons.find {
                val fName = "${it.firstName} ${it.lastName}".lowercase()
                fName.contains(uName) || uName.contains(it.firstName.lowercase())
            }
            if (userMatch != null) return userMatch
        }

        return TreeMemberAdapter.resolveDefaultFocal(persons)
    }

    private fun loadTree() {
        val cached = FirestoreHelper.getCachedPersons(treeId)
        if (!cached.isNullOrEmpty() && allPersons.isEmpty()) {
            val activePersons = com.example.btproject2.engine.TreeValidationIntegrityGuard
                .sanitizeForTreePlotting(FirestoreHelper.sanitizeTreeRecords(cached))
                .filter { it.id !in recentlyDeletedIds }
            allPersons = activePersons
            syncCoordinator.allPersonsList = activePersons
            tvMemberCount.text = "${activePersons.size} members"
            Thread {
                val genMap = computeGenerationMap(activePersons)
                val items = buildGenerationItems(activePersons, genMap)
                val focal = findDefaultFocalPerson(activePersons)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    treeAdapter.submitItems(items, activePersons, focal)
                    if (webViewFan.visibility == View.VISIBLE) {
                        renderFanChart(activePersons, genMap)
                    }
                }
            }.start()
        }

        firestoreHelper.getPersonsByTree(treeId,
            onSuccess = { persons ->
                val activePersons = com.example.btproject2.engine.TreeValidationIntegrityGuard
                    .sanitizeForTreePlotting(FirestoreHelper.sanitizeTreeRecords(persons))
                    .filter { it.id !in recentlyDeletedIds }
                allPersons = activePersons
                syncCoordinator.allPersonsList = activePersons
                tvMemberCount.text = "${activePersons.size} members"
                Thread {
                    val genMap = computeGenerationMap(activePersons)
                    val items = buildGenerationItems(activePersons, genMap)
                    val focal = findDefaultFocalPerson(activePersons)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        treeAdapter.submitItems(items, activePersons, focal)
                        if (webViewFan.visibility == View.VISIBLE) {
                            renderFanChart(activePersons, genMap)
                        }
                    }
                }.start()
            },
            onFailure = {
                val fallbackCache = FirestoreHelper.getCachedPersons(treeId)
                if (!fallbackCache.isNullOrEmpty()) {
                    val activePersons = com.example.btproject2.engine.TreeValidationIntegrityGuard
                        .sanitizeForTreePlotting(FirestoreHelper.sanitizeTreeRecords(fallbackCache))
                        .filter { it.id !in recentlyDeletedIds }
                    allPersons = activePersons
                    syncCoordinator.allPersonsList = activePersons
                    tvMemberCount.text = "${activePersons.size} members"
                    Thread {
                        val genMap = computeGenerationMap(activePersons)
                        val items = buildGenerationItems(activePersons, genMap)
                        val focal = findDefaultFocalPerson(activePersons)
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            treeAdapter.submitItems(items, activePersons, focal)
                            if (webViewFan.visibility == View.VISIBLE) {
                                renderFanChart(activePersons, genMap)
                            }
                        }
                    }.start()
                } else {
                    tvMemberCount.text = "Failed to load"
                }
            }
        )
    }

    companion object {
        /**
         * Authoritative generation calculation:
         * 1. Roots (no known parents in tree) = generation 1.
         * 2. Iterative topological pass: gen(child) = max(gen(father), gen(mother)) + 1
         * 3. Spouse alignment: Spouses who married descendants without parents in tree align with their spouse's generation.
         * 4. Fallback for unresolved persons: maxGen + 1.
         */
        fun computeGenerationMap(persons: List<Person>): Map<String, Int> {
            return com.example.btproject2.engine.GenerationHierarchyEngine.computeGenerations1Based(persons)
        }
    }

    /**
     * BFS from roots to assign generation numbers, then build flat item list
     * interleaved with HEADER items for generation labels.
     */
    fun buildGenerationItems(
        persons: List<Person>,
        generationMap: Map<String, Int> = computeGenerationMap(persons)
    ): List<TreeMemberAdapter.TreeItem> {
        if (persons.isEmpty()) return emptyList()

        // Within each generation, sort by birthdate (oldest first), then by name
        val grouped = persons.groupBy { generationMap[it.id] ?: 1 }
        val items = mutableListOf<TreeMemberAdapter.TreeItem>()
        grouped.keys.sorted().forEach { gen ->
            val list = grouped[gen].orEmpty()
            items.add(TreeMemberAdapter.TreeItem.Header(gen, list.size))
            list
                .sortedWith(compareBy({ it.birthDate.ifEmpty { "9999" } }, { it.firstName }))
                .forEach { items.add(TreeMemberAdapter.TreeItem.Member(it)) }
        }
        return items
    }

    // ─────────────────────────────────────────────────────────────────────
    // LIVING LINEAGE ATLAS (Native Interactive Fan Chart)
    // ─────────────────────────────────────────────────────────────────────

    private fun bindFanAtlasViews() {
        fanChartView = findViewById(R.id.fanChartView)
        etFanSearch = findViewById(R.id.etFanSearch)
        btnClearFanSearch = findViewById(R.id.btnClearFanSearch)
        btnFanRootPicker = findViewById(R.id.btnFanRootPicker)
        chipFan180 = findViewById(R.id.chipFan180)
        chipFan250 = findViewById(R.id.chipFan250)
        chipFan360 = findViewById(R.id.chipFan360)
        chipLensGen = findViewById(R.id.chipLensGen)
        chipLensBranch = findViewById(R.id.chipLensBranch)
        chipLensVital = findViewById(R.id.chipLensVital)
        chipLensBio = findViewById(R.id.chipLensBio)
        tvFanStatusPill = findViewById(R.id.tvFanStatusPill)
        cardFanSearchResults = findViewById(R.id.cardFanSearchResults)
        containerFanSearchResults = findViewById(R.id.containerFanSearchResults)
        layoutFanZoomHud = findViewById(R.id.layoutFanZoomHud)
        btnFanZoomIn = findViewById(R.id.btnFanZoomIn)
        tvFanZoomPct = findViewById(R.id.tvFanZoomPct)
        btnFanZoomOut = findViewById(R.id.btnFanZoomOut)
        btnFanZoomReset = findViewById(R.id.btnFanZoomReset)
        cardFanAction = findViewById(R.id.cardFanAction)
        tvFanActionInitials = findViewById(R.id.tvFanActionInitials)
        tvFanActionName = findViewById(R.id.tvFanActionName)
        tvFanActionMeta = findViewById(R.id.tvFanActionMeta)
        btnFanActionClose = findViewById(R.id.btnFanActionClose)
        btnFanActionProfile = findViewById(R.id.btnFanActionProfile)
        btnFanActionAdd = findViewById(R.id.btnFanActionAdd)
        btnFanActionFocus = findViewById(R.id.btnFanActionFocus)
        btnFanActionTrace = findViewById(R.id.btnFanActionTrace)
        btnFanActionTree = findViewById(R.id.btnFanActionTree)
        layoutFanLegend = findViewById(R.id.layoutFanLegend)
    }

    private fun setupFanAtlasInteractions() {
        fanChartView.onPersonTapped = { person, slice ->
            cardFanSearchResults.visibility = View.GONE
            hideSoftKeyboard()
            selectFanPerson(person, slice = slice, glideToSlice = false)
        }
        fanChartView.onEmptyTapped = {
            cardFanSearchResults.visibility = View.GONE
            hideSoftKeyboard()
            if (selectedFanPersonId != null) {
                dismissFanActionCard()
            }
        }
        fanChartView.onZoomChanged = { scale ->
            tvFanZoomPct.text = "${(scale * 100f).roundToInt()}%"
        }
        fanChartView.onLayoutComputed = {
            updateFanStatusPill()
            updateFanLegend()
        }

        // Shape switcher pills (300ms paper-fan unfold)
        chipFan180.setOnClickListener { applyFanShape(FanShape.HALF_180) }
        chipFan250.setOnClickListener { applyFanShape(FanShape.HORSESHOE_250) }
        chipFan360.setOnClickListener { applyFanShape(FanShape.FULL_WHEEL_360) }

        // Heritage color lens pills
        chipLensGen.setOnClickListener { applyFanLens(FanColorLens.GENERATION) }
        chipLensBranch.setOnClickListener { applyFanLens(FanColorLens.FAMILY_BRANCH) }
        chipLensVital.setOnClickListener { applyFanLens(FanColorLens.VITAL_STATUS) }
        chipLensBio.setOnClickListener { applyFanLens(FanColorLens.BLOODLINE) }

        // Perspective picker ("All Clan ▾")
        btnFanRootPicker.setOnClickListener {
            cardFanSearchResults.visibility = View.GONE
            hideSoftKeyboard()
            showFanRootPickerDialog()
        }

        // Zoom HUD buttons
        btnFanZoomIn.setOnClickListener { fanChartView.stepZoom(1.28f) }
        btnFanZoomOut.setOnClickListener { fanChartView.stepZoom(0.78f) }
        btnFanZoomReset.setOnClickListener { fanChartView.resetCamera(animate = true) }

        // Live search bar
        etFanSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString().orEmpty()
                btnClearFanSearch.visibility = if (q.isNotBlank()) View.VISIBLE else View.GONE
                populateFanSearchResults(q)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        etFanSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val first = FanChartLayoutEngine.findSearchMatches(
                    etFanSearch.text?.toString().orEmpty(),
                    allPersons,
                    latestGenMap,
                    limit = 1
                ).firstOrNull()
                if (first != null) {
                    jumpToFanSearchResult(first)
                }
                true
            } else false
        }
        btnClearFanSearch.setOnClickListener {
            etFanSearch.setText("")
            cardFanSearchResults.visibility = View.GONE
            hideSoftKeyboard()
        }

        // Action card buttons
        btnFanActionClose.setOnClickListener { dismissFanActionCard() }
        btnFanActionProfile.setOnClickListener {
            val person = selectedFanPersonId?.let { id -> allPersons.find { it.id == id } } ?: return@setOnClickListener
            val intent = Intent(this, MemberDetailActivity::class.java).apply {
                putExtra("personId", person.id)
                putExtra("TREE_ID", treeId)
                putExtra("isViewer", isViewer)
            }
            memberDetailLauncher.launch(intent)
        }
        btnFanActionAdd.setOnClickListener {
            val person = selectedFanPersonId?.let { id -> allPersons.find { it.id == id } } ?: return@setOnClickListener
            if (isViewer) {
                ActionRestrictedDialog.newInstance(
                    treeId = treeId,
                    treeName = currentTreeName,
                    actionAttempted = "Add Relative"
                ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
            } else {
                showFanQuickAddChoices(person)
            }
        }
        btnFanActionFocus.setOnClickListener {
            val person = selectedFanPersonId?.let { id -> allPersons.find { it.id == id } } ?: return@setOnClickListener
            showFanQuickFocusChoices(person)
        }
        btnFanActionTrace.setOnClickListener {
            val person = selectedFanPersonId?.let { id -> allPersons.find { it.id == id } } ?: return@setOnClickListener
            val intent = Intent(this, TraceActivity::class.java).apply {
                putExtra("TREE_ID", treeId)
                putExtra("treeId", treeId)
                putExtra("preselectedPersonA", person.id)
                putExtra("promptSelectPersonB", true)
            }
            startActivity(intent)
        }
        btnFanActionTree.setOnClickListener {
            val person = selectedFanPersonId?.let { id -> allPersons.find { it.id == id } } ?: return@setOnClickListener
            val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
                putExtra("TREE_ID", treeId)
                putExtra("viewMode", "MAIN")
                putExtra("FOCUS_MEMBER_ID", person.id)
            }
            startActivity(intent)
        }

        styleFanChipGroup()
        applyViewerStateToFanAction()
    }

    private fun renderFanChart(
        persons: List<Person>,
        genMap: Map<String, Int> = computeGenerationMap(persons)
    ) {
        val safePersons = com.example.btproject2.engine.TreeValidationIntegrityGuard.sanitizeForTreePlotting(persons)
        val effectiveGenMap = if (safePersons == persons) genMap else computeGenerationMap(safePersons)
        latestGenMap = effectiveGenMap
        fanChartView.setTreeData(safePersons, effectiveGenMap, preserveCamera = true)

        val focusTarget = pendingFocusMemberId?.takeIf { id -> persons.any { it.id == id } }
        if (focusTarget != null) {
            pendingFocusMemberId = null
            applyPendingFanFocus(focusTarget)
        } else if (selectedFanPersonId != null) {
            val current = persons.find { it.id == selectedFanPersonId }
            if (current != null) {
                updateFanActionCardContent(current, null)
            } else {
                dismissFanActionCard()
            }
        }

        updateFanStatusPill()
        updateFanLegend()
    }

    private fun applyPendingFanFocus(focusId: String) {
        val target = allPersons.find { it.id == focusId } ?: return
        fanChartView.post {
            if (!isFinishing && !isDestroyed) {
                selectFanPerson(target, slice = null, glideToSlice = true)
            }
        }
    }

    private fun applyFanShape(shape: FanShape) {
        fanChartView.setFanShape(shape, animate = true)
        styleFanChipGroup()
        updateFanStatusPill()
    }

    private fun applyFanLens(lens: FanColorLens) {
        fanChartView.setColorLens(lens)
        styleFanChipGroup()
        updateFanLegend()
    }

    private fun styleFanChipGroup() {
        val activeBg = R.drawable.badge_pill_gold
        val inactiveBg = R.drawable.badge_pill_dark
        val activeInk = ContextCompat.getColor(this, R.color.btn_gold_text)
        val inactiveInk = ContextCompat.getColor(this, R.color.text_secondary)

        fun applyChip(tv: TextView, selected: Boolean) {
            tv.setBackgroundResource(if (selected) activeBg else inactiveBg)
            tv.setTextColor(if (selected) activeInk else inactiveInk)
        }

        val shape = fanChartView.getCurrentShape()
        applyChip(chipFan180, shape == FanShape.HALF_180)
        applyChip(chipFan250, shape == FanShape.HORSESHOE_250)
        applyChip(chipFan360, shape == FanShape.FULL_WHEEL_360)

        val lens = fanChartView.getCurrentLens()
        applyChip(chipLensGen, lens == FanColorLens.GENERATION)
        applyChip(chipLensBranch, lens == FanColorLens.FAMILY_BRANCH)
        applyChip(chipLensVital, lens == FanColorLens.VITAL_STATUS)
        applyChip(chipLensBio, lens == FanColorLens.BLOODLINE)
    }

    private fun applyViewerStateToFanAction() {
        if (!::btnFanActionAdd.isInitialized) return
        btnFanActionAdd.alpha = if (isViewer) 0.65f else 1f
    }

    private fun populateFanSearchResults(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || allPersons.isEmpty()) {
            cardFanSearchResults.visibility = View.GONE
            return
        }
        val matches = FanChartLayoutEngine.findSearchMatches(
            query = trimmed,
            persons = allPersons,
            genMap = latestGenMap,
            limit = 6,
            privacy = treePrivacy,
            role = effectiveRole
        )
        containerFanSearchResults.removeAllViews()

        val density = resources.displayMetrics.density
        val textPrimary = ContextCompat.getColor(this, R.color.text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.text_secondary)
        val dividerColor = ContextCompat.getColor(this, R.color.forest_card_border)

        if (matches.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "No matching relative found"
                textSize = 11.5f
                setTextColor(textSecondary)
                setPadding((12 * density).roundToInt(), (10 * density).roundToInt(), (12 * density).roundToInt(), (10 * density).roundToInt())
            }
            containerFanSearchResults.addView(emptyTv)
        } else {
            matches.forEachIndexed { idx, p ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isClickable = true
                    isFocusable = true
                    setPadding((10 * density).roundToInt(), (8 * density).roundToInt(), (10 * density).roundToInt(), (8 * density).roundToInt())
                    setOnClickListener { jumpToFanSearchResult(p) }
                }
                val nameTv = TextView(this).apply {
                    text = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayNameFor(p, treePrivacy, effectiveRole)
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(textPrimary)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val gen = latestGenMap[p.id] ?: 1
                val hideBirth = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(p, treePrivacy, effectiveRole)
                val hideVital = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, effectiveRole)
                val yrs = if (hideBirth || hideVital) "" else FanChartLayoutEngine.formatYearsLabel(p)
                val metaTv = TextView(this).apply {
                    text = if (yrs.isNotBlank()) "Gen $gen · $yrs" else "Gen $gen"
                    textSize = 10.5f
                    setTextColor(textSecondary)
                }
                row.addView(nameTv)
                row.addView(metaTv)
                containerFanSearchResults.addView(row)

                if (idx < matches.lastIndex) {
                    val divider = View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                        setBackgroundColor(dividerColor)
                    }
                    containerFanSearchResults.addView(divider)
                }
            }
        }
        cardFanSearchResults.visibility = View.VISIBLE
    }

    private fun jumpToFanSearchResult(person: Person) {
        etFanSearch.setText("")
        cardFanSearchResults.visibility = View.GONE
        hideSoftKeyboard()
        selectFanPerson(person, slice = null, glideToSlice = true)
    }

    private fun selectFanPerson(person: Person, slice: FanSlice?, glideToSlice: Boolean) {
        selectedFanPersonId = person.id
        fanChartView.setSelectedPerson(person.id, glideToSlice = glideToSlice)
        updateFanActionCardContent(person, slice)
        showFanActionCard()
        updateFanStatusPill()
    }

    private fun updateFanActionCardContent(person: Person, slice: FanSlice?) {
        val initials = if (com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideIdentity(person, treePrivacy, effectiveRole)) "PR" else person.avatarMonogram
        val fullName = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayNameFor(person, treePrivacy, effectiveRole)
        val hideVital = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, effectiveRole)
        val hideBirth = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(person, treePrivacy, effectiveRole)
        val memorialSuffix = if (!person.isLiving && !hideVital) " †" else ""
        val gen = slice?.generationNumber ?: latestGenMap[person.id] ?: 1
        val years = if (hideBirth || hideVital) "" else FanChartLayoutEngine.formatYearsLabel(person)
        val kidCount = allPersons.count { it.fatherId == person.id || it.motherId == person.id }
        val kidsText = if (kidCount == 1) "1 child" else "$kidCount children"
        val role = slice?.roleLabel?.takeIf { it.isNotBlank() && !it.startsWith("Gen ") }

        tvFanActionInitials.text = initials
        tvFanActionName.text = "$fullName$memorialSuffix"
        tvFanActionMeta.text = listOfNotNull(
            "Gen $gen",
            years.takeIf { it.isNotBlank() },
            kidsText,
            role
        ).joinToString(" · ")
    }

    private fun showFanActionCard() {
        val animEnabled = try { ValueAnimator.areAnimatorsEnabled() } catch (_: Throwable) { true }
        val density = resources.displayMetrics.density
        if (cardFanAction.visibility != View.VISIBLE) {
            cardFanAction.visibility = View.VISIBLE
            if (animEnabled) {
                cardFanAction.alpha = 0f
                cardFanAction.translationY = 22f * density
                cardFanAction.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(180L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            } else {
                cardFanAction.alpha = 1f
                cardFanAction.translationY = 0f
            }
        }
        cardFanAction.post { adjustFanZoomHudMargin(raised = true) }
    }

    private fun dismissFanActionCard() {
        selectedFanPersonId = null
        fanChartView.setSelectedPerson(null, glideToSlice = false)
        cardFanAction.visibility = View.GONE
        adjustFanZoomHudMargin(raised = false)
        updateFanStatusPill()
    }

    private fun adjustFanZoomHudMargin(raised: Boolean) {
        if (!::layoutFanZoomHud.isInitialized) return
        val lp = layoutFanZoomHud.layoutParams as? FrameLayout.LayoutParams ?: return
        val density = resources.displayMetrics.density
        val targetBottom = if (raised && cardFanAction.visibility == View.VISIBLE) {
            cardFanAction.height.coerceAtLeast((92 * density).roundToInt()) + (14 * density).roundToInt()
        } else {
            (10 * density).roundToInt()
        }
        if (lp.bottomMargin != targetBottom) {
            lp.bottomMargin = targetBottom
            layoutFanZoomHud.layoutParams = lp
        }
    }

    private fun updateFanStatusPill() {
        if (!::tvFanStatusPill.isInitialized) return
        val sel = selectedFanPersonId?.let { id -> allPersons.find { it.id == id } }
        val layout = fanChartView.getCurrentLayout()
        tvFanStatusPill.text = when {
            sel != null -> "Bloodline Spotlight · ${sel.firstName}"
            fanChartView.getCurrentMode() == FanMode.ANCESTOR_WHEEL -> {
                val root = fanChartView.getCurrentFocalPersonId()?.let { id -> allPersons.find { it.id == id } }
                "Ancestors · ${root?.firstName ?: "Member"} (${layout?.ringCount ?: 0} rings)"
            }
            fanChartView.getCurrentMode() == FanMode.BRANCH_DESCENDANTS -> {
                val root = fanChartView.getCurrentFocalPersonId()?.let { id -> allPersons.find { it.id == id } }
                "Branch · ${root?.firstName ?: "Member"} (${(layout?.totalDisplayed ?: 0) + 1})"
            }
            else -> "Proportional · ${fanChartView.getCurrentShape().label} · Tap any slice"
        }
    }

    private fun updateFanLegend() {
        if (!::layoutFanLegend.isInitialized || !::fanChartView.isInitialized) return
        layoutFanLegend.removeAllViews()
        val entries = fanChartView.getLegendEntries()
        val density = resources.displayMetrics.density
        val textSec = ContextCompat.getColor(this, R.color.text_secondary)
        val borderCol = ContextCompat.getColor(this, R.color.forest_card_border)

        entries.forEach { (label, fillColor) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, (12 * density).roundToInt(), 0)
            }
            val swatch = View(this).apply {
                val size = (9 * density).roundToInt()
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = (5 * density).roundToInt()
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 2.5f * density
                    setColor(fillColor)
                    setStroke((1 * density).roundToInt(), borderCol)
                }
            }
            val lbl = TextView(this).apply {
                text = label
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(textSec)
            }
            item.addView(swatch)
            item.addView(lbl)
            layoutFanLegend.addView(item)
        }
    }

    private fun showFanQuickFocusChoices(person: Person) {
        val name = person.standardDisplayName.ifBlank { person.firstName }
        val kidCount = allPersons.count { it.fatherId == person.id || it.motherId == person.id }
        val hasParents = !person.fatherId.isNullOrBlank() || !person.motherId.isNullOrBlank()
        val options = mutableListOf<Pair<String, () -> Unit>>()

        options.add(
            (if (hasParents) "Ancestor Wheel (Up to 6 Gens)" else "Ancestor Wheel (No recorded parents yet)") to {
                fanChartView.setFanMode(FanMode.ANCESTOR_WHEEL, person.id, animateCameraReset = true)
                btnFanRootPicker.text = "Ancestors: ${person.firstName} ▾"
                updateFanStatusPill()
                updateFanLegend()
            }
        )
        options.add(
            "Descendant Branch ($kidCount direct children)" to {
                if (kidCount == 0) {
                    KinTraceAlert.show(this, "${person.firstName} has no descendants yet — tap + Relative to add one")
                } else {
                    fanChartView.setFanMode(FanMode.BRANCH_DESCENDANTS, person.id, animateCameraReset = true)
                    btnFanRootPicker.text = "Branch: ${person.firstName} ▾"
                    updateFanStatusPill()
                    updateFanLegend()
                }
            }
        )
        if (fanChartView.getCurrentMode() != FanMode.ALL_CLAN) {
            options.add(
                "Return to All Clan Overview" to {
                    fanChartView.setFanMode(FanMode.ALL_CLAN, null, animateCameraReset = true)
                    btnFanRootPicker.text = "All Clan ▾"
                    updateFanStatusPill()
                    updateFanLegend()
                }
            )
        }

        val labels = options.map { it.first }.toTypedArray()
        KinTraceModalDialog.Builder(this)
            .setTitle("Center Fan Chart on $name")
            .setItems(labels) { _, which -> options[which].second.invoke() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showFanQuickAddChoices(person: Person) {
        val name = person.standardDisplayName.ifBlank { person.firstName }
        val choices = arrayOf("Add Child", "Add Spouse", "Add Parent")
        KinTraceModalDialog.Builder(this)
            .setTitle("Add Relative for $name")
            .setItems(choices) { _, which ->
                when (which) {
                    0 -> promptFanAddChild(person)
                    1 -> promptFanAddSpouse(person)
                    2 -> promptFanAddParent(person)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun promptFanAddChild(parent: Person) {
        AddChildBiologicalParentDialogHelper.showAddChildConnectionDialog(
            context = this,
            parent = parent,
            allMembers = allPersons,
            treeId = treeId,
            onAdoptExistingRelative = { adopter ->
                AddChildBiologicalParentDialogHelper.openAdoptExistingRelativeSheet(
                    activity = this,
                    adopter = adopter,
                    allMembers = allPersons,
                    treeId = treeId,
                    firestoreHelper = firestoreHelper
                ) { loadTree() }
            }
        )
    }

    private fun promptFanAddSpouse(person: Person) {
        val personName = "${person.firstName} ${person.lastName}".trim()
        val existingSpouse = allPersons.find { FamilyLinkValidator.isSameId(it.id, person.spouseId) }
            ?: allPersons.find { FamilyLinkValidator.isSameId(it.spouseId, person.id) }

        if (existingSpouse != null && existingSpouse.isLiving && person.maritalStatus.equals("Married", ignoreCase = true)) {
            val spouseName = "${existingSpouse.firstName} ${existingSpouse.lastName}".trim()
            KinTraceModalDialog.Builder(this)
                .setTitle("Active Spouse Already Linked")
                .setMessage(
                    "$personName already has an active spouse relationship with $spouseName.\n\n" +
                        "Under Philippine law (Family Code Articles 35(4) and 40), bigamous or polygamous marriages are void from the beginning."
                )
                .setPositiveButton("View Spouse") { _, _ ->
                    val intent = Intent(this, MemberDetailActivity::class.java).apply {
                        putExtra("personId", existingSpouse.id)
                        putExtra("TREE_ID", treeId)
                        putExtra("isViewer", isViewer)
                    }
                    memberDetailLauncher.launch(intent)
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        val intent = Intent(this, AddMemberActivity::class.java).apply {
            putExtra("presetSpouseId", person.id)
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
        }
        startActivity(intent)
    }

    private fun promptFanAddParent(child: Person) {
        val existing = FamilyLinkValidator.getExistingParentsInfo(child, allPersons)
        val childName = child.standardDisplayName.ifBlank { "${child.firstName} ${child.lastName}".trim() }
        if (existing.hasTwoParents) {
            KinTraceModalDialog.Builder(this)
                .setTitle("Both Parents Recorded")
                .setMessage("$childName already has both parents recorded (${existing.fatherName} and ${existing.motherName}).")
                .setPositiveButton("Understood", null)
                .show()
            return
        }

        val slotOptions = mutableListOf<Pair<String, String>>()
        if (existing.father == null) slotOptions.add("Add Father" to "Male")
        if (existing.mother == null) slotOptions.add("Add Mother" to "Female")

        if (slotOptions.size == 1) {
            val intent = Intent(this, AddMemberActivity::class.java).apply {
                putExtra("TREE_ID", treeId)
                putExtra("treeId", treeId)
                putExtra("presetChildId", child.id)
                putExtra("presetGender", slotOptions[0].second)
            }
            startActivity(intent)
        } else {
            val labels = slotOptions.map { it.first }.toTypedArray()
            KinTraceModalDialog.Builder(this)
                .setTitle("Add Parent for $childName")
                .setItems(labels) { _, which ->
                    val intent = Intent(this, AddMemberActivity::class.java).apply {
                        putExtra("TREE_ID", treeId)
                        putExtra("treeId", treeId)
                        putExtra("presetChildId", child.id)
                        putExtra("presetGender", slotOptions[which].second)
                    }
                    startActivity(intent)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun showFanRootPickerDialog() {
        val density = resources.displayMetrics.density
        val pad = (16 * density).roundToInt()
        val textPrimary = ContextCompat.getColor(this, R.color.text_primary)
        val textSec = ContextCompat.getColor(this, R.color.text_secondary)
        val goldCol = ContextCompat.getColor(this, R.color.gold_accent)
        val borderCol = ContextCompat.getColor(this, R.color.forest_card_border)

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * density).roundToInt(), pad, pad)
        }

        var activeFilterTab = 0 // 0 = All Perspectives, 1 = Branches, 2 = Ancestor Wheels

        val searchBox = EditText(this).apply {
            hint = "Filter branch or member name..."
            textSize = 13f
            setTextColor(textPrimary)
            setHintTextColor(textSec)
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@FamilyTreeActivity, R.color.login_input_bg))
                cornerRadius = 10f * density
                setStroke((1 * density).roundToInt(), borderCol)
            }
            setPadding((12 * density).roundToInt(), (9 * density).roundToInt(), (12 * density).roundToInt(), (9 * density).roundToInt())
            isSingleLine = true
        }
        rootLayout.addView(searchBox)

        val tabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (10 * density).roundToInt(), 0, (8 * density).roundToInt())
        }
        val tabAll = TextView(this)
        val tabBranches = TextView(this)
        val tabAncestors = TextView(this)
        val tabPairs = listOf(tabAll to "All Clan & Top", tabBranches to "Branches", tabAncestors to "Ancestors")

        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (290 * density).roundToInt())
            addView(listContainer)
        }

        var dialogRef: androidx.appcompat.app.AlertDialog? = null

        fun refreshDialogList() {
            tabPairs.forEachIndexed { idx, (tv, title) ->
                val isSel = activeFilterTab == idx
                tv.text = title
                tv.textSize = 11.5f
                tv.typeface = Typeface.DEFAULT_BOLD
                tv.gravity = Gravity.CENTER
                tv.setPadding((10 * density).roundToInt(), (6 * density).roundToInt(), (10 * density).roundToInt(), (6 * density).roundToInt())
                tv.setBackgroundResource(if (isSel) R.drawable.badge_pill_gold else R.drawable.badge_pill_dark)
                tv.setTextColor(
                    ContextCompat.getColor(
                        this,
                        if (isSel) R.color.btn_gold_text else R.color.text_secondary
                    )
                )
            }

            listContainer.removeAllViews()
            val q = searchBox.text?.toString()?.trim()?.lowercase().orEmpty()

            fun addOptionRow(title: String, subtitle: String, highlighted: Boolean, onPick: () -> Unit) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding((10 * density).roundToInt(), (9 * density).roundToInt(), (10 * density).roundToInt(), (9 * density).roundToInt())
                    isClickable = true
                    isFocusable = true
                    if (highlighted) {
                        setBackgroundResource(R.drawable.bg_forest_card_highlight_gold)
                    }
                    setOnClickListener {
                        onPick()
                        dialogRef?.dismiss()
                    }
                }
                val t = TextView(this).apply {
                    text = title
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(if (highlighted) goldCol else textPrimary)
                }
                val s = TextView(this).apply {
                    text = subtitle
                    textSize = 11f
                    setTextColor(textSec)
                }
                row.addView(t)
                row.addView(s)
                listContainer.addView(row)
                listContainer.addView(
                    View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                        setBackgroundColor(borderCol)
                    }
                )
            }

            if (activeFilterTab == 0 && (q.isEmpty() || "all clan".contains(q))) {
                addOptionRow(
                    title = "All Clan Overview",
                    subtitle = "${allPersons.size} members · Full proportional clan tree",
                    highlighted = fanChartView.getCurrentMode() == FanMode.ALL_CLAN
                ) {
                    fanChartView.setFanMode(FanMode.ALL_CLAN, null, animateCameraReset = true)
                    btnFanRootPicker.text = "All Clan ▾"
                    updateFanStatusPill()
                    updateFanLegend()
                }
            }

            if (activeFilterTab == 0 || activeFilterTab == 1) {
                val branches = allPersons
                    .filter { p -> allPersons.any { ch -> ch.fatherId == p.id || ch.motherId == p.id } }
                    .filter { p -> q.isEmpty() || "${p.firstName} ${p.lastName}".lowercase().contains(q) }
                    .sortedWith(compareBy<Person> { latestGenMap[it.id] ?: 1 }.thenBy { it.firstName })
                branches.forEach { head ->
                    val kids = allPersons.count { it.fatherId == head.id || it.motherId == head.id }
                    val isActive = fanChartView.getCurrentMode() == FanMode.BRANCH_DESCENDANTS &&
                        fanChartView.getCurrentFocalPersonId() == head.id
                    addOptionRow(
                        title = "Family of ${head.standardDisplayName.ifBlank { head.firstName }}",
                        subtitle = "Branch View · Gen ${latestGenMap[head.id] ?: 1} · $kids direct children",
                        highlighted = isActive
                    ) {
                        fanChartView.setFanMode(FanMode.BRANCH_DESCENDANTS, head.id, animateCameraReset = true)
                        btnFanRootPicker.text = "Branch: ${head.firstName} ▾"
                        updateFanStatusPill()
                        updateFanLegend()
                    }
                }
            }

            if (activeFilterTab == 0 || activeFilterTab == 2) {
                val ancCandidates = allPersons
                    .filter { p -> !p.fatherId.isNullOrBlank() || !p.motherId.isNullOrBlank() }
                    .filter { p -> q.isEmpty() || "${p.firstName} ${p.lastName}".lowercase().contains(q) }
                    .sortedWith(compareByDescending<Person> { latestGenMap[it.id] ?: 1 }.thenBy { it.firstName })
                ancCandidates.forEach { member ->
                    val isActive = fanChartView.getCurrentMode() == FanMode.ANCESTOR_WHEEL &&
                        fanChartView.getCurrentFocalPersonId() == member.id
                    addOptionRow(
                        title = "Ancestors of ${member.standardDisplayName.ifBlank { member.firstName }}",
                        subtitle = "Ancestor Wheel (Up to 6 Gens) · Gen ${latestGenMap[member.id] ?: 1}",
                        highlighted = isActive
                    ) {
                        fanChartView.setFanMode(FanMode.ANCESTOR_WHEEL, member.id, animateCameraReset = true)
                        btnFanRootPicker.text = "Ancestors: ${member.firstName} ▾"
                        updateFanStatusPill()
                        updateFanLegend()
                    }
                }
            }
        }

        tabPairs.forEachIndexed { idx, (tv, _) ->
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            if (idx > 0) lp.marginStart = (6 * density).roundToInt()
            tv.layoutParams = lp
            tv.setOnClickListener {
                activeFilterTab = idx
                refreshDialogList()
            }
            tabsRow.addView(tv)
        }
        rootLayout.addView(tabsRow)
        rootLayout.addView(scroll)

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refreshDialogList() }
            override fun afterTextChanged(s: Editable?) {}
        })

        refreshDialogList()

        dialogRef = KinTraceModalDialog.Builder(this)
            .setTitle("Center Fan Chart On")
            .setView(rootLayout)
            .setNegativeButton("Close", null)
            .show()
    }

    private fun hideSoftKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        currentFocus?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
        etFanSearch.clearFocus()
    }
}
