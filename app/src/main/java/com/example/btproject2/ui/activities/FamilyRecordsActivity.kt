package com.example.btproject2.ui.activities

import android.animation.ObjectAnimator
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.example.btproject2.education.EducationalContentRepository
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.engine.KinshipTitleHelper
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.sync.RecordsSyncCoordinator
import com.example.btproject2.ui.adapters.ArchiveDocumentAdapter
import com.example.btproject2.ui.adapters.ArchiveGapAdapter
import com.example.btproject2.ui.adapters.ArchiveVoiceAdapter
import com.example.btproject2.ui.adapters.ClanChronicleAdapter
import com.example.btproject2.ui.adapters.MemberAdapter
import com.example.btproject2.ui.adapters.SimpleMemberPickAdapter
import com.example.btproject2.ui.adapters.UpcomingMilestoneAdapter
import com.example.btproject2.ui.dialogs.ActionRestrictedDialog
import com.example.btproject2.ui.dialogs.HeritageMilestoneDialog
import com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet
import com.example.btproject2.ui.navigation.FloatingNavigationCoordinator
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.AddChildBiologicalParentDialogHelper
import com.example.btproject2.utils.AudioTimeCapsuleEngine
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.FamilyRecordsArchiveEngine
import com.example.btproject2.utils.FamilyRecordsArchiveEngine.ArchivedDocumentItem
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.KinTraceSpotlightManager
import com.example.btproject2.utils.NetworkStateMonitor
import com.example.btproject2.utils.OnboardingPreferences
import com.example.btproject2.utils.TreePreferences
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class FamilyRecordsActivity : AppCompatActivity() {

    enum class ArchiveTab(val index: Int) {
        PEOPLE(0),
        CHRONICLE(1),
        DOCS(2),
        VOICES(3),
        GAPS(4)
    }

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()
    private var treeId = ""
    private var allMembers = listOf<Person>()
    private val recentlyDeletedIds = mutableSetOf<String>()
    private var isOwner: Boolean = false
    private var isViewer: Boolean = true
    private var effectiveRole: com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole =
        com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
    private var currentTreeName: String = "Family Tree"
    private var treePrivacy: PrivacySettings = PrivacySettings()

    private var activeTab: ArchiveTab = ArchiveTab.PEOPLE
    private var activeFilterMode: String = "ALL" // ALL, LIVING, DECEASED, MISSING_PARENTS, HAS_DOCS
    private var activeSortMode: String = "AZ" // AZ, OLDEST, YOUNGEST
    private var activeEraFilter: String = "ALL"
    private var activeDocCategory: String = "ALL"
    private var isFirstLaunch = true
    private var pendingAttachPersonId: String? = null
    private val psaScanner by lazy { com.example.btproject2.ui.dialogs.PsaBirthCertScannerController(this) }

    private lateinit var adapter: MemberAdapter
    private lateinit var upcomingAdapter: UpcomingMilestoneAdapter
    private lateinit var chronicleAdapter: ClanChronicleAdapter
    private lateinit var docsAdapter: ArchiveDocumentAdapter
    private lateinit var voicesAdapter: ArchiveVoiceAdapter
    private lateinit var gapsAdapter: ArchiveGapAdapter

    private lateinit var tvMemberCount: TextView
    private lateinit var tvRecordsHeading: TextView
    private lateinit var btnReadinessPill: TextView
    private lateinit var layoutAnnivRibbon: View
    private lateinit var tvAnnivMonth: TextView
    private lateinit var tvAnnivDay: TextView
    private lateinit var tvAnnivKicker: TextView
    private lateinit var tvAnnivTitle: TextView

    private lateinit var etSearch: EditText
    private lateinit var btnClearSearch: View
    private lateinit var layoutRecordsRail: ViewGroup
    private lateinit var viewRecordsRailThumb: View
    private lateinit var tabSpecs: List<Triple<ArchiveTab, ImageView, TextView>>
    private lateinit var tvGapsBadge: TextView

    private lateinit var scrollFilterChips: View
    private lateinit var layoutDynamicChips: LinearLayout
    private lateinit var layoutTabStage: ViewGroup

    private lateinit var rvMembers: RecyclerView
    private lateinit var layoutChronicleContainer: View
    private lateinit var tvUpcomingShelfHeader: TextView
    private lateinit var rvUpcoming: RecyclerView
    private lateinit var rvChronicle: RecyclerView
    private lateinit var rvDocs: RecyclerView
    private lateinit var rvVoices: RecyclerView
    private lateinit var layoutGapsContainer: View
    private lateinit var tvGapsReadinessPct: TextView
    private lateinit var viewReadinessFill: View
    private lateinit var tvGapsSummaryStats: TextView
    private lateinit var rvGaps: RecyclerView

    private lateinit var progressBar: ProgressBar
    private lateinit var layoutEmptyRecords: View
    private lateinit var ivEmptyIcon: ImageView
    private lateinit var tvEmptyTitle: TextView
    private lateinit var tvEmptySubtitle: TextView
    private lateinit var btnEmptyAddMember: TextView

    private lateinit var layoutStickyCta: View
    private lateinit var btnStickyCta: View
    private lateinit var tvStickyCtaText: TextView

    private var cachedChronicleEntries: List<FamilyRecordsArchiveEngine.ChronicleEntry> = emptyList()
    private var cachedUpcomingItems: List<FamilyRecordsArchiveEngine.UpcomingMilestoneItem> = emptyList()
    private var cachedGapsSummary = FamilyRecordsArchiveEngine.ArchiveGapsSummary(
        emptyList(), emptyList(), emptyList(), 0, 0
    )
    private var cachedGenMap: Map<String, Int> = emptyMap()
    private var cachedFocalSelf: Person? = null
    private var cachedKinshipTitles: Map<String, String> = emptyMap()
    private var lastAppliedRolePrivacySig: String = ""
    private var lastComputedDataSig: String = ""
    private var currentFamilyTree: com.example.btproject2.models.FamilyTree? = null
    private val archiveExecutor = Executors.newSingleThreadExecutor()
    private val archiveComputeSeq = AtomicInteger(0)

    internal val syncCoordinator by lazy {
        RecordsSyncCoordinator(
            treeId = treeId,
            listenerKey = "FamilyRecordsActivity@${System.identityHashCode(this)}",
            allMembersList = allMembers,
            onListUpdated = { updatedList, _ ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    allMembers = updatedList
                    refreshArchiveDataAndViews()
                }
            },
            onMemberDeleted = { deletedId ->
                recentlyDeletedIds.add(deletedId)
            }
        )
    }

    private val networkListener: (NetworkStateMonitor.NetworkState) -> Unit = { state ->
        FloatingNavigationCoordinator.updateNetworkState(this, state) {
            loadMembers()
        }
    }

    private val accessGuard = com.example.btproject2.sync.ActiveTreeAccessGuard()

    override fun onStart() {
        super.onStart()
        syncCoordinator.register()
        NetworkStateMonitor.startMonitoring(this)
        NetworkStateMonitor.addListener(networkListener)
        val effectiveTreeId = treeId.ifBlank { TreePreferences.getActiveTreeId(this) }
        accessGuard.attach(this, effectiveTreeId) { recreate() }
    }

    override fun onStop() {
        accessGuard.detach()
        super.onStop()
    }

    override fun onPause() {
        super.onPause()
        if (AudioTimeCapsuleEngine.isCurrentlyPlaying) {
            AudioTimeCapsuleEngine.stopAudio()
            if (::voicesAdapter.isInitialized) voicesAdapter.clearActivePlaybackUi()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        archiveExecutor.shutdownNow()
        AudioTimeCapsuleEngine.stopAudio()
        syncCoordinator.unregister()
        NetworkStateMonitor.removeListener(networkListener)
    }

    private val memberDetailLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val deletedId = result.data?.getStringExtra("deletedPersonId")
            if (!deletedId.isNullOrEmpty()) {
                recentlyDeletedIds.add(deletedId)
                allMembers = allMembers.filter { it.id != deletedId }
                syncCoordinator.allMembersList = allMembers
                refreshArchiveDataAndViews()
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
                        loadMembers(showLoading = false)
                    }
                )
            } else {
                loadMembers(showLoading = false)
            }
        }
    }

    private val editMemberLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            loadMembers(showLoading = false)
        }
    }

    private val addMemberLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            loadMembers(showLoading = false)
        }
    }

    private val pickProofDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val targetId = pendingAttachPersonId
        pendingAttachPersonId = null
        if (uri == null || targetId.isNullOrBlank()) return@registerForActivityResult
        attachDocumentToPerson(targetId, uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_family_records)

        val passedTreeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)
        if (!passedTreeId.isNullOrEmpty()) {
            treeId = passedTreeId
        }
        currentTreeName = TreePreferences.getActiveTreeName(this).ifBlank { "Family Tree" }

        bindViews()
        // Eagerly register PSA offline scanner launchers before lifecycle reaches STARTED
        psaScanner.hashCode()
        setupAdapters()
        setupListeners()

        val initialFilter = intent.getStringExtra("INITIAL_FILTER")?.uppercase().orEmpty()
        val initialTabExtra = intent.getStringExtra("INITIAL_TAB")?.uppercase().orEmpty()
        if (initialFilter == "MISSING_PARENTS") {
            activeFilterMode = "MISSING_PARENTS"
            activeTab = ArchiveTab.GAPS
        } else if (initialFilter in listOf("ALL", "LIVING", "DECEASED", "HAS_DOCS")) {
            activeFilterMode = initialFilter
        }
        if (initialTabExtra in ArchiveTab.entries.map { it.name }) {
            activeTab = ArchiveTab.valueOf(initialTabExtra)
        }

        val initialSort = intent.getStringExtra("INITIAL_SORT")?.uppercase().orEmpty()
        if (initialSort in listOf("AZ", "OLDEST", "YOUNGEST")) {
            activeSortMode = initialSort
        }

        loadTreeRoleAndPrivacy()

        val cached = FirestoreHelper.getCachedPersons(treeId)
        if (!cached.isNullOrEmpty()) {
            val active = cached.filter { it.id !in recentlyDeletedIds }
            allMembers = active.sortedBy { "${it.firstName} ${it.lastName}" }
            syncCoordinator.allMembersList = allMembers
            progressBar.visibility = View.GONE
        } else {
            progressBar.visibility = View.VISIBLE
        }

        layoutRecordsRail.post { positionRailThumb(activeTab, animate = false) }
        updateTabUiState()
        refreshArchiveDataAndViews()
        loadMembers(showLoading = allMembers.isEmpty())
    }

    override fun onResume() {
        super.onResume()
        loadTreeRoleAndPrivacy()
        com.example.btproject2.utils.MemberDeleteUndoHelper.consumePendingUndoIfAny(
            activity = this,
            firestoreHelper = firestoreHelper,
            onRestored = { restored ->
                recentlyDeletedIds.remove(restored.id)
                loadMembers(showLoading = false)
            }
        )
        KinTraceSpotlightManager.showTutorialIfNotSeen(
            this,
            KinTraceSpotlightManager.TutorialFeatureKey.FAMILY_RECORDS,
            treeId = treeId
        )
        if (isFirstLaunch) {
            isFirstLaunch = false
            return
        }
        loadMembers(showLoading = false)
    }

    private fun bindViews() {
        tvMemberCount = findViewById(R.id.tvMemberCount)
        tvRecordsHeading = findViewById(R.id.tvRecordsHeading)
        AdaptiveLayoutHelper.applySerifHeading(tvRecordsHeading)
        btnReadinessPill = findViewById(R.id.btnReadinessPill)

        layoutAnnivRibbon = findViewById(R.id.layoutAnnivRibbon)
        tvAnnivMonth = findViewById(R.id.tvAnnivMonth)
        tvAnnivDay = findViewById(R.id.tvAnnivDay)
        tvAnnivKicker = findViewById(R.id.tvAnnivKicker)
        tvAnnivTitle = findViewById(R.id.tvAnnivTitle)

        etSearch = findViewById(R.id.etSearch)
        btnClearSearch = findViewById(R.id.btnClearSearch)
        layoutRecordsRail = findViewById(R.id.layoutRecordsRail)
        viewRecordsRailThumb = findViewById(R.id.viewRecordsRailThumb)
        tvGapsBadge = findViewById(R.id.tvGapsBadge)
        tabSpecs = listOf(
            Triple(ArchiveTab.PEOPLE, findViewById(R.id.ivTabPeople), findViewById(R.id.tvTabPeople)),
            Triple(ArchiveTab.CHRONICLE, findViewById(R.id.ivTabChronicle), findViewById(R.id.tvTabChronicle)),
            Triple(ArchiveTab.DOCS, findViewById(R.id.ivTabDocs), findViewById(R.id.tvTabDocs)),
            Triple(ArchiveTab.VOICES, findViewById(R.id.ivTabVoices), findViewById(R.id.tvTabVoices)),
            Triple(ArchiveTab.GAPS, findViewById(R.id.ivTabGaps), findViewById(R.id.tvTabGaps))
        )

        scrollFilterChips = findViewById(R.id.scrollFilterChips)
        layoutDynamicChips = findViewById(R.id.layoutDynamicChips)
        layoutTabStage = findViewById(R.id.layoutTabStage)

        rvMembers = findViewById(R.id.rvMembers)
        layoutChronicleContainer = findViewById(R.id.layoutChronicleContainer)
        tvUpcomingShelfHeader = findViewById(R.id.tvUpcomingShelfHeader)
        rvUpcoming = findViewById(R.id.rvUpcoming)
        rvChronicle = findViewById(R.id.rvChronicle)
        rvDocs = findViewById(R.id.rvDocs)
        rvVoices = findViewById(R.id.rvVoices)
        layoutGapsContainer = findViewById(R.id.layoutGapsContainer)
        tvGapsReadinessPct = findViewById(R.id.tvGapsReadinessPct)
        viewReadinessFill = findViewById(R.id.viewReadinessFill)
        tvGapsSummaryStats = findViewById(R.id.tvGapsSummaryStats)
        rvGaps = findViewById(R.id.rvGaps)

        progressBar = findViewById(R.id.progressBar)
        layoutEmptyRecords = findViewById(R.id.layoutEmptyRecords)
        ivEmptyIcon = findViewById(R.id.ivEmptyIcon)
        tvEmptyTitle = findViewById(R.id.tvEmptyTitle)
        tvEmptySubtitle = findViewById(R.id.tvEmptySubtitle)
        btnEmptyAddMember = findViewById(R.id.btnEmptyAddMember)

        layoutStickyCta = findViewById(R.id.layoutStickyCta)
        btnStickyCta = findViewById(R.id.btnStickyCta)
        tvStickyCtaText = findViewById(R.id.tvStickyCtaText)
    }

    private fun setupAdapters() {
        adapter = MemberAdapter(
            members = emptyList(),
            isViewer = isViewer,
            treePrivacy = treePrivacy,
            onItemClick = { person -> openPersonQuickActionsSheet(person) },
            onEditClick = { person -> launchEditMember(person) },
            onDeleteClick = { person -> confirmDeletePerson(person) },
            onAddChildClick = { person -> launchAddChild(person) },
            onMoreClick = { person -> openPersonQuickActionsSheet(person) }
        )
        rvMembers.layoutManager = LinearLayoutManager(this)
        rvMembers.setItemViewCacheSize(25)
        rvMembers.adapter = adapter

        upcomingAdapter = UpcomingMilestoneAdapter(emptyList()) { item ->
            val targetPerson = allMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, item.milestone.personId) }
            if (item.milestone.daysUntil == 0) {
                HeritageMilestoneDialog.show(this, item.milestone, treeId)
            } else if (targetPerson != null) {
                openPersonQuickActionsSheet(targetPerson)
            }
        }
        rvUpcoming.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvUpcoming.adapter = upcomingAdapter

        chronicleAdapter = ClanChronicleAdapter { entry ->
            val targetPerson = allMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, entry.primaryPersonId) }
            if (targetPerson != null) openPersonQuickActionsSheet(targetPerson)
        }
        rvChronicle.layoutManager = LinearLayoutManager(this)
        rvChronicle.adapter = chronicleAdapter

        docsAdapter = ArchiveDocumentAdapter(emptyList()) { item ->
            openDocumentLightboxSheet(item)
        }
        rvDocs.layoutManager = GridLayoutManager(this, 2)
        rvDocs.adapter = docsAdapter

        voicesAdapter = ArchiveVoiceAdapter(emptyList()) { speaker ->
            openPersonDetail(speaker)
        }
        rvVoices.layoutManager = LinearLayoutManager(this)
        rvVoices.adapter = voicesAdapter

        gapsAdapter = ArchiveGapAdapter { person, kind ->
            if (isViewer) {
                showViewerRestricted("Update Archive Record")
                return@ArchiveGapAdapter
            }
            when (kind) {
                ArchiveGapAdapter.GapBucketKind.MISSING_PARENTS,
                ArchiveGapAdapter.GapBucketKind.MISSING_DATES -> launchEditMember(person)
                ArchiveGapAdapter.GapBucketKind.MISSING_DOCS -> startDocumentPickerFor(person.id)
            }
        }
        rvGaps.layoutManager = LinearLayoutManager(this)
        rvGaps.adapter = gapsAdapter
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnRecentlyDeletedMembers)?.setOnClickListener {
            val caps = com.example.btproject2.utils.TreePrivacyPolicyEngine.capabilitiesFor(effectiveRole, treePrivacy)
            if (!caps.canDeleteRelative) {
                KinTraceAlert.warning(
                    this,
                    "Owner Permission Required",
                    "Only Tree Owners and authorized Editors can restore deleted members."
                )
                return@setOnClickListener
            }
            com.example.btproject2.utils.MemberDeleteUndoHelper.showRecentlyDeletedMembersSheet(
                activity = this,
                treeId = treeId,
                firestoreHelper = firestoreHelper,
                onRestored = { restored ->
                    recentlyDeletedIds.remove(restored.id)
                    loadMembers(showLoading = false)
                }
            )
        }
        findViewById<View>(R.id.btnQuickAssistRecords)?.setOnClickListener {
            KinTraceQuickAssistBottomSheet.show(this, EducationalContentRepository.QuickAssistContext.RECORDS)
        }
        btnReadinessPill.setOnClickListener { selectTab(ArchiveTab.GAPS) }
        layoutAnnivRibbon.setOnClickListener { selectTab(ArchiveTab.CHRONICLE) }

        findViewById<View>(R.id.tabPeople).setOnClickListener { selectTab(ArchiveTab.PEOPLE) }
        findViewById<View>(R.id.tabChronicle).setOnClickListener { selectTab(ArchiveTab.CHRONICLE) }
        findViewById<View>(R.id.tabDocs).setOnClickListener { selectTab(ArchiveTab.DOCS) }
        findViewById<View>(R.id.tabVoices).setOnClickListener { selectTab(ArchiveTab.VOICES) }
        findViewById<View>(R.id.tabGaps).setOnClickListener { selectTab(ArchiveTab.GAPS) }

        btnClearSearch.setOnClickListener {
            etSearch.setText("")
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                btnClearSearch.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                applyActiveTabFilter(s?.toString().orEmpty())
            }
        })

        btnEmptyAddMember.setOnClickListener {
            handleContextualPrimaryCta()
        }
        btnStickyCta.setOnClickListener {
            handleContextualPrimaryCta()
        }
    }

    private fun selectTab(tab: ArchiveTab) {
        if (activeTab == tab) return
        if (activeTab == ArchiveTab.VOICES && AudioTimeCapsuleEngine.isCurrentlyPlaying) {
            AudioTimeCapsuleEngine.stopAudio()
            voicesAdapter.clearActivePlaybackUi()
        }
        activeTab = tab
        positionRailThumb(tab, animate = true)
        TransitionManager.beginDelayedTransition(layoutTabStage, AutoTransition().apply { duration = 180L })
        updateTabUiState()
        rebuildDynamicChips()
        applyActiveTabFilter(etSearch.text?.toString().orEmpty())
    }

    private fun positionRailThumb(tab: ArchiveTab, animate: Boolean) {
        val innerW = layoutRecordsRail.width - layoutRecordsRail.paddingStart - layoutRecordsRail.paddingEnd
        if (innerW <= 0) return
        val tabW = innerW / ArchiveTab.entries.size.toFloat()
        val lp = viewRecordsRailThumb.layoutParams
        if (lp.width != tabW.toInt()) {
            lp.width = tabW.toInt()
            viewRecordsRailThumb.layoutParams = lp
        }
        val targetX = tab.index * tabW
        if (animate) {
            ObjectAnimator.ofFloat(viewRecordsRailThumb, "translationX", targetX).apply {
                duration = 240L
                interpolator = DecelerateInterpolator()
                start()
            }
        } else {
            viewRecordsRailThumb.translationX = targetX
        }
    }

    private fun updateTabUiState() {
        val activeColor = ContextCompat.getColor(this, R.color.pillar_accent)
        val idleColor = ContextCompat.getColor(this, R.color.pillar_ink_3)

        tabSpecs.forEach { (tab, icon, label) ->
            val selected = (tab == activeTab)
            val color = if (selected) activeColor else idleColor
            icon.setColorFilter(color)
            label.setTextColor(color)
        }

        tvStickyCtaText.text = when (activeTab) {
            ArchiveTab.PEOPLE -> "Add Family Member"
            ArchiveTab.CHRONICLE -> "Add Milestone or Relative"
            ArchiveTab.DOCS -> "Attach Certificate or ID"
            ArchiveTab.VOICES -> "Record Elder Voice Story"
            ArchiveTab.GAPS -> "Review Next Incomplete Record"
        }
        layoutStickyCta.visibility = if (isViewer) View.GONE else View.VISIBLE
    }

    private fun handleContextualPrimaryCta() {
        if (isViewer) {
            showViewerRestricted("Add or Update Archive Records")
            return
        }
        when (activeTab) {
            ArchiveTab.PEOPLE, ArchiveTab.CHRONICLE -> launchAddMember()
            ArchiveTab.DOCS -> openPickMemberSheet(
                title = "Attach Certificate or ID",
                subtitle = "Choose which family member owns this scan.",
                livingOnly = false
            ) { picked ->
                startDocumentPickerFor(picked.id)
            }
            ArchiveTab.VOICES -> openPickMemberSheet(
                title = "Record Elder Voice Story",
                subtitle = "Choose a living relative to record a 60-second memory.",
                livingOnly = true
            ) { picked ->
                openPersonDetail(picked)
            }
            ArchiveTab.GAPS -> {
                val target = cachedGapsSummary.missingParents.firstOrNull()
                    ?: cachedGapsSummary.missingDatesOrConflicts.firstOrNull()
                    ?: cachedGapsSummary.missingProofDocs.firstOrNull()
                if (target != null) {
                    launchEditMember(target)
                } else {
                    KinTraceAlert.show(this, "Every record looks complete!")
                }
            }
        }
    }

    private fun loadTreeRoleAndPrivacy() {
        if (treeId.isBlank()) {
            effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
            isOwner = false
            isViewer = true
            applyRoleGating()
            return
        }
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.getPrivacySettings(treeId,
            onSuccess = { settings ->
                treePrivacy = settings
                applyRoleGating()
            },
            onFailure = {}
        )
        firestoreHelper.getTree(treeId,
            onSuccess = { tree ->
                currentFamilyTree = tree
                currentTreeName = tree?.name?.ifBlank { currentTreeName } ?: currentTreeName
                if (tree == null) {
                    effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                    isOwner = false
                    isViewer = true
                    applyRoleGating()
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
                            isOwner = effectiveRole.isOwnerOrCoOwner
                            isViewer = !effectiveRole.hasEditRights
                            applyRoleGating()
                        },
                        onFailure = {
                            effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                            isOwner = false
                            isViewer = true
                            applyRoleGating()
                        }
                    )
                }
            },
            onFailure = {
                effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                isOwner = false
                isViewer = true
                applyRoleGating()
            }
        )
    }

    private fun applyRoleGating() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            btnEmptyAddMember.visibility = if (isViewer) View.GONE else View.VISIBLE
            layoutStickyCta.visibility = if (isViewer) View.GONE else View.VISIBLE
            adapter.isViewer = isViewer
            adapter.treePrivacy = treePrivacy
            val visibleCount = allMembers.count { it.id !in recentlyDeletedIds }
            tvMemberCount.text = "$currentTreeName · $visibleCount"
            val sig = "$isOwner|$isViewer|$currentTreeName|$treePrivacy"
            if (sig != lastAppliedRolePrivacySig) {
                lastAppliedRolePrivacySig = sig
                refreshArchiveDataAndViews()
            }
        }
    }

    private fun refreshArchiveDataAndViews() {
        val visibleMembers = allMembers.filter { it.id !in recentlyDeletedIds }
        val hideLivingDates = isViewer && (treePrivacy.hideBirthDates || treePrivacy.protectLivingRelatives)
        val hideDeceasedStatus = isViewer && treePrivacy.hideDeceasedStatus

        tvMemberCount.text = "$currentTreeName · ${visibleMembers.size}"

        val savedSelfId = OnboardingPreferences.getStarterGuideSelfPersonId(this, treeId, authHelper.getCurrentUserId())
        val userName = authHelper.getCurrentUser()?.displayName
        val seq = archiveComputeSeq.incrementAndGet()
        lastComputedDataSig = "${visibleMembers.size}|${visibleMembers.hashCode()}|$hideLivingDates|$hideDeceasedStatus|$savedSelfId|$userName"

        if (visibleMembers.isEmpty()) {
            cachedGapsSummary = FamilyRecordsArchiveEngine.ArchiveGapsSummary(emptyList(), emptyList(), emptyList(), 0, 0)
            cachedUpcomingItems = emptyList()
            cachedChronicleEntries = emptyList()
            cachedGenMap = emptyMap()
            cachedFocalSelf = null
            cachedKinshipTitles = emptyMap()
            applyComputedArchiveToUi()
            return
        }

        archiveExecutor.execute {
            val gaps = FamilyRecordsArchiveEngine.computeArchiveGaps(visibleMembers)
            val upcoming = FamilyRecordsArchiveEngine.buildUpcomingFeed(
                persons = visibleMembers,
                withinDays = 60,
                hideLivingDates = hideLivingDates,
                hideDeceasedStatus = hideDeceasedStatus
            )
            val chronicle = FamilyRecordsArchiveEngine.buildClanChronicle(
                persons = visibleMembers,
                hideLivingDates = hideLivingDates,
                hideDeceasedStatus = hideDeceasedStatus
            )
            val genMap = GenerationHierarchyEngine.computeGenerations1Based(visibleMembers)
            val focalSelf = FamilyRecordsArchiveEngine.resolveFocalSelfPerson(visibleMembers, savedSelfId, userName)
            val kinshipMap = if (focalSelf != null) {
                KinshipTitleHelper.resolveAllTitles(visibleMembers, focalSelf)
            } else {
                emptyMap()
            }

            runOnUiThread {
                if (isFinishing || isDestroyed || seq != archiveComputeSeq.get()) return@runOnUiThread
                cachedGapsSummary = gaps
                cachedUpcomingItems = upcoming
                cachedChronicleEntries = chronicle
                cachedGenMap = genMap
                cachedFocalSelf = focalSelf
                cachedKinshipTitles = kinshipMap
                applyComputedArchiveToUi()
            }
        }
    }

    private fun applyComputedArchiveToUi() {
        btnReadinessPill.text = "${cachedGapsSummary.readinessPercent}% Ready ›"
        if (cachedGapsSummary.totalActionCount > 0) {
            tvGapsBadge.text = cachedGapsSummary.totalActionCount.toString()
            tvGapsBadge.visibility = View.VISIBLE
        } else {
            tvGapsBadge.visibility = View.GONE
        }

        // Update Top Upcoming Anniversary Ribbon
        val topUpcoming = cachedUpcomingItems.firstOrNull()
        if (topUpcoming != null) {
            tvAnnivMonth.text = topUpcoming.monthShort
            tvAnnivDay.text = topUpcoming.dayOfMonth
            tvAnnivKicker.text = "${topUpcoming.kindLabel.uppercase(Locale.US)} · TAP FOR CHRONICLE"
            tvAnnivTitle.text = topUpcoming.milestone.personName
            layoutAnnivRibbon.visibility = View.VISIBLE
        } else {
            layoutAnnivRibbon.visibility = View.GONE
        }

        updateTabUiState()
        rebuildDynamicChips()
        applyActiveTabFilter(etSearch.text?.toString().orEmpty())
    }

    private fun rebuildDynamicChips() {
        layoutDynamicChips.removeAllViews()
        val visibleMembers = allMembers.filter { it.id !in recentlyDeletedIds }

        when (activeTab) {
            ArchiveTab.PEOPLE -> {
                scrollFilterChips.visibility = View.VISIBLE
                val validIds = visibleMembers.mapNotNull { it.id.trim().takeIf(String::isNotEmpty)?.lowercase() }.toSet()
                val hideVital = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, effectiveRole)
                val hideBirth = com.example.btproject2.utils.TreePrivacyPolicyEngine.isPrivacyRedactedForRole(effectiveRole) &&
                    (treePrivacy.hideBirthDates || treePrivacy.protectLivingRelatives)
                if (hideVital && (activeFilterMode == "LIVING" || activeFilterMode == "DECEASED")) {
                    activeFilterMode = "ALL"
                }
                if (hideBirth && (activeSortMode == "OLDEST" || activeSortMode == "YOUNGEST")) {
                    activeSortMode = "AZ"
                }

                val livingCount = visibleMembers.count { it.isLiving }
                val memCount = visibleMembers.count { !it.isLiving }
                val docsCount = visibleMembers.count { p ->
                    p.documents.isNotEmpty() && !com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideDocuments(p, treePrivacy, effectiveRole)
                }
                val missParentsCount = visibleMembers.count { isMissingParents(it, validIds) }

                val filterSpecs = buildList {
                    add("ALL" to "All (${visibleMembers.size})")
                    if (!hideVital) {
                        add("LIVING" to "Living ($livingCount)")
                        add("DECEASED" to "Memorial ($memCount)")
                    }
                    add("HAS_DOCS" to "Has Docs ($docsCount)")
                    add("MISSING_PARENTS" to "No Parents ($missParentsCount)")
                }
                for ((mode, label) in filterSpecs) {
                    addFilterChip(label, activeFilterMode == mode) {
                        activeFilterMode = mode
                        rebuildDynamicChips()
                        applyActiveTabFilter(etSearch.text?.toString().orEmpty())
                    }
                }

                // Divider between filter & sort
                val div = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(2, 34).apply {
                        marginStart = 4
                        marginEnd = 12
                    }
                    setBackgroundColor(ContextCompat.getColor(this@FamilyRecordsActivity, R.color.pillar_border))
                }
                layoutDynamicChips.addView(div)

                val sortSpecs = buildList {
                    add("AZ" to "A–Z")
                    if (!hideBirth) {
                        add("OLDEST" to "Oldest")
                        add("YOUNGEST" to "Youngest")
                    }
                }
                for ((sMode, sLabel) in sortSpecs) {
                    addFilterChip(sLabel, activeSortMode == sMode) {
                        activeSortMode = sMode
                        rebuildDynamicChips()
                        applyActiveTabFilter(etSearch.text?.toString().orEmpty())
                    }
                }
            }

            ArchiveTab.CHRONICLE -> {
                scrollFilterChips.visibility = View.VISIBLE
                val eras = listOf("ALL") + cachedChronicleEntries.map { it.decadeLabel }.distinct()
                for (era in eras) {
                    val label = if (era == "ALL") "All Eras" else era
                    addFilterChip(label, activeEraFilter == era) {
                        activeEraFilter = era
                        rebuildDynamicChips()
                        applyActiveTabFilter(etSearch.text?.toString().orEmpty())
                    }
                }
            }

            ArchiveTab.DOCS -> {
                scrollFilterChips.visibility = View.VISIBLE
                val docCount = visibleMembers.sumOf { it.documents.size }
                val cats = listOf(
                    "ALL" to "All Docs ($docCount)",
                    "Birth Certificate" to "Birth Cert",
                    "Marriage Certificate" to "Marriage Cert",
                    "Government ID" to "Gov ID",
                    "Other" to "Other"
                )
                for ((cat, label) in cats) {
                    addFilterChip(label, activeDocCategory == cat) {
                        activeDocCategory = cat
                        rebuildDynamicChips()
                        applyActiveTabFilter(etSearch.text?.toString().orEmpty())
                    }
                }
            }

            ArchiveTab.VOICES, ArchiveTab.GAPS -> {
                scrollFilterChips.visibility = View.GONE
            }
        }
    }

    private fun addFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
        val chip = TextView(this).apply {
            text = label
            textSize = 11.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(
                ContextCompat.getColor(
                    this@FamilyRecordsActivity,
                    if (selected) R.color.pillar_accent else R.color.pillar_ink_2
                )
            )
            setBackgroundResource(if (selected) R.drawable.bg_export_chip_on else R.drawable.bg_export_chip_off)
            setPadding(28, 12, 28, 12)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = 10 }
            setOnClickListener { onClick() }
        }
        layoutDynamicChips.addView(chip)
    }

    private fun applyActiveTabFilter(rawQuery: String) {
        val visibleMembers = allMembers.filter { it.id !in recentlyDeletedIds }
        val q = rawQuery.trim()
        val savedSelfId = OnboardingPreferences.getStarterGuideSelfPersonId(this, treeId, authHelper.getCurrentUserId())
        val userName = authHelper.getCurrentUser()?.displayName
        val focalSelf = cachedFocalSelf ?: FamilyRecordsArchiveEngine.resolveFocalSelfPerson(visibleMembers, savedSelfId, userName)
        val genMap = when {
            cachedGenMap.isNotEmpty() || visibleMembers.isEmpty() -> cachedGenMap
            else -> GenerationHierarchyEngine.computeGenerations1Based(visibleMembers)
        }
        val kinshipMap = if (cachedGenMap.isNotEmpty() || visibleMembers.isEmpty()) cachedKinshipTitles else null

        // Hide all tab panes first
        rvMembers.visibility = View.GONE
        layoutChronicleContainer.visibility = View.GONE
        rvDocs.visibility = View.GONE
        rvVoices.visibility = View.GONE
        layoutGapsContainer.visibility = View.GONE
        layoutEmptyRecords.visibility = View.GONE

        when (activeTab) {
            ArchiveTab.PEOPLE -> {
                val baseFiltered = if (activeFilterMode == "HAS_DOCS") {
                    filterMembers(visibleMembers, "ALL", q, treePrivacy, effectiveRole).filter { p ->
                        p.documents.isNotEmpty() && !com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideDocuments(p, treePrivacy, effectiveRole)
                    }.let { sortMembers(it, activeSortMode) }
                } else {
                    filterAndSortMembers(visibleMembers, activeFilterMode, q, activeSortMode, treePrivacy, effectiveRole)
                }
                adapter.updateList(
                    newMembers = baseFiltered,
                    all = visibleMembers,
                    focal = focalSelf,
                    viewerMode = isViewer,
                    privacy = treePrivacy,
                    precomputedGenMap = genMap,
                    precomputedKinshipTitles = kinshipMap
                )
                if (baseFiltered.isEmpty()) {
                    showEmptyState(
                        iconRes = R.drawable.ic_rec_people,
                        title = "No Family Members Match",
                        subtitle = if (q.isNotEmpty()) "No relatives match \"$rawQuery\"." else "Add a member or try a different filter.",
                        ctaLabel = "Add Family Member"
                    )
                } else {
                    rvMembers.visibility = View.VISIBLE
                }
            }

            ArchiveTab.CHRONICLE -> {
                val ql = q.lowercase(Locale.US)
                val filteredTimeline = cachedChronicleEntries.filter { entry ->
                    val eraOk = activeEraFilter == "ALL" || entry.decadeLabel == activeEraFilter
                    val qOk = ql.isEmpty() ||
                        entry.title.lowercase(Locale.US).contains(ql) ||
                        entry.detail.lowercase(Locale.US).contains(ql) ||
                        entry.year.contains(ql) ||
                        entry.type.label.lowercase(Locale.US).contains(ql)
                    eraOk && qOk
                }

                if (cachedUpcomingItems.isNotEmpty() && q.isEmpty() && activeEraFilter == "ALL") {
                    tvUpcomingShelfHeader.visibility = View.VISIBLE
                    rvUpcoming.visibility = View.VISIBLE
                    upcomingAdapter.submit(cachedUpcomingItems)
                } else {
                    tvUpcomingShelfHeader.visibility = View.GONE
                    rvUpcoming.visibility = View.GONE
                }

                chronicleAdapter.submitEntries(filteredTimeline)
                if (filteredTimeline.isEmpty() && cachedUpcomingItems.isEmpty()) {
                    showEmptyState(
                        iconRes = R.drawable.ic_rec_chronicle,
                        title = "No Chronicle Events Yet",
                        subtitle = "Birth dates, marriages, and memorial dates will build your clan's decade timeline here.",
                        ctaLabel = "Add Milestone or Relative"
                    )
                } else {
                    layoutChronicleContainer.visibility = View.VISIBLE
                }
            }

            ArchiveTab.DOCS -> {
                val redactedMembers = visibleMembers.map {
                    com.example.btproject2.utils.TreePrivacyPolicyEngine.redactPersonForRole(it, treePrivacy, effectiveRole)
                }
                val docItems = FamilyRecordsArchiveEngine.flattenDocuments(
                    persons = redactedMembers,
                    genMap = genMap,
                    categoryFilter = activeDocCategory,
                    rawQuery = q
                )
                docsAdapter.submit(docItems)
                if (docItems.isEmpty()) {
                    showEmptyState(
                        iconRes = R.drawable.ic_rec_docs,
                        title = "No Certificates Uploaded Yet",
                        subtitle = "Attach PSA birth certificates, marriage contracts, or IDs to keep proof organized across the whole tree.",
                        ctaLabel = "Attach Certificate or ID"
                    )
                } else {
                    rvDocs.visibility = View.VISIBLE
                }
            }

            ArchiveTab.VOICES -> {
                val voiceItems = FamilyRecordsArchiveEngine.flattenVoiceCapsules(
                    persons = visibleMembers,
                    genMap = genMap,
                    rawQuery = q
                )
                voicesAdapter.submit(voiceItems)
                if (voiceItems.isEmpty()) {
                    showEmptyState(
                        iconRes = R.drawable.ic_rec_voices,
                        title = "No Voice Stories Recorded Yet",
                        subtitle = "Record 60-second oral history clips with elders so future generations can hear their voices here.",
                        ctaLabel = "Record Elder Voice Story"
                    )
                } else {
                    rvVoices.visibility = View.VISIBLE
                }
            }

            ArchiveTab.GAPS -> {
                val gapsSummary = if (q.isEmpty()) {
                    cachedGapsSummary
                } else {
                    val ql = q.lowercase(Locale.US)
                    cachedGapsSummary.copy(
                        missingParents = cachedGapsSummary.missingParents.filter {
                            "${it.firstName} ${it.lastName}".lowercase(Locale.US).contains(ql)
                        },
                        missingDatesOrConflicts = cachedGapsSummary.missingDatesOrConflicts.filter {
                            "${it.firstName} ${it.lastName}".lowercase(Locale.US).contains(ql)
                        },
                        missingProofDocs = cachedGapsSummary.missingProofDocs.filter {
                            "${it.firstName} ${it.lastName}".lowercase(Locale.US).contains(ql)
                        }
                    )
                }

                tvGapsReadinessPct.text = "${gapsSummary.readinessPercent}% Ready"
                val docTotal = visibleMembers.sumOf { it.documents.size }
                val voiceTotal = visibleMembers.sumOf { it.voiceCapsules.size }
                tvGapsSummaryStats.text = "${visibleMembers.size} People · $docTotal Docs · $voiceTotal Voices · ${gapsSummary.totalActionCount} Priority Gaps"

                // Scale progress bar fill cleanly on next layout pass
                (viewReadinessFill.parent as? View)?.post {
                    val parentW = (viewReadinessFill.parent as View).width
                    if (parentW > 0) {
                        val lp = viewReadinessFill.layoutParams
                        lp.width = ((parentW * gapsSummary.readinessPercent) / 100f).toInt().coerceAtLeast(16)
                        viewReadinessFill.layoutParams = lp
                    }
                }

                gapsAdapter.submit(gapsSummary, isViewer)
                layoutGapsContainer.visibility = View.VISIBLE
            }
        }
    }

    private fun showEmptyState(iconRes: Int, title: String, subtitle: String, ctaLabel: String) {
        ivEmptyIcon.setImageResource(iconRes)
        tvEmptyTitle.text = title
        tvEmptySubtitle.text = subtitle
        btnEmptyAddMember.text = ctaLabel
        btnEmptyAddMember.visibility = if (isViewer) View.GONE else View.VISIBLE
        layoutEmptyRecords.visibility = View.VISIBLE
    }

    /* ── Quick Actions, Document Lightbox & Member Picker Sheets ────────── */

    private fun openPersonQuickActionsSheet(person: Person) {
        val visibleMembers = allMembers.filter { it.id !in recentlyDeletedIds }
        val genMap = GenerationHierarchyEngine.computeGenerations1Based(visibleMembers)
        val gen = GenerationHierarchyEngine.getGeneration(genMap, person.id) ?: 1
        val shouldHideBirth = isViewer && treePrivacy.hideBirthDates
        val shouldHideDeceased = isViewer && treePrivacy.hideDeceasedStatus

        val sheetDialog = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_record_quick_actions, null)

        val displayName = person.standardDisplayName.ifBlank { "${person.firstName} ${person.lastName}".trim() }
        val byId = visibleMembers.associateBy { it.id }
        val fatherName = person.fatherId?.let { byId[it]?.firstName }
        val motherName = person.motherId?.let { byId[it]?.firstName }
        val parentsSummary = listOfNotNull(fatherName, motherName).joinToString(" & ").ifBlank { "Unlinked" }
        val spouseName = person.spouseId?.let { byId[it]?.standardDisplayName } ?: person.maritalStatus.ifBlank { "Single" }
        val lifeSummary = when {
            !person.isLiving && !shouldHideDeceased -> if (shouldHideBirth) "Memorial" else "Memorial · ${person.deathDate.ifBlank { "Ancestor" }}"
            else -> "Living"
        }

        view.findViewById<TextView>(R.id.tvSheetAvatar).text = person.avatarMonogram
        view.findViewById<TextView>(R.id.tvSheetName).text = displayName
        view.findViewById<TextView>(R.id.tvSheetSub).text = "Generation $gen · $lifeSummary"
        view.findViewById<TextView>(R.id.tvSheetParents).text = "Parents: $parentsSummary"
        view.findViewById<TextView>(R.id.tvSheetSpouse).text = "Spouse: $spouseName"
        view.findViewById<TextView>(R.id.tvSheetDocs).text = "Docs: ${person.documents.size} archived"
        view.findViewById<TextView>(R.id.tvSheetVoices).text = "Voices: ${person.voiceCapsules.size} recorded"

        view.findViewById<View>(R.id.btnSheetOpenProfile).setOnClickListener {
            sheetDialog.dismiss()
            openPersonDetail(person)
        }
        view.findViewById<View>(R.id.btnSheetLocateOnTree).setOnClickListener {
            sheetDialog.dismiss()
            val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
                putExtra("TREE_ID", treeId)
                putExtra("treeId", treeId)
                putExtra("FOCUS_MEMBER_ID", person.id)
            }
            startActivity(intent)
        }

        val editorBox = view.findViewById<View>(R.id.layoutSheetEditorActions)
        editorBox.visibility = if (isViewer) View.GONE else View.VISIBLE
        if (!isViewer) {
            view.findViewById<View>(R.id.btnSheetEditRecord).setOnClickListener {
                sheetDialog.dismiss()
                launchEditMember(person)
            }
            view.findViewById<View>(R.id.btnSheetVerifyBirthCert)?.setOnClickListener {
                sheetDialog.dismiss()
                launchPsaVerificationForMember(person)
            }
            view.findViewById<View>(R.id.btnSheetAttachDoc).setOnClickListener {
                sheetDialog.dismiss()
                startDocumentPickerFor(person.id)
            }
            view.findViewById<View>(R.id.btnSheetAddChild).setOnClickListener {
                sheetDialog.dismiss()
                launchAddChild(person)
            }
            view.findViewById<View>(R.id.btnSheetDeleteMember).setOnClickListener {
                sheetDialog.dismiss()
                confirmDeletePerson(person)
            }
        }

        sheetDialog.setContentView(view)
        sheetDialog.show()
    }

    private fun launchPsaVerificationForMember(person: Person) {
        psaScanner.open(
            com.example.btproject2.ui.dialogs.PsaBirthCertScannerController.ScanRequest(
                personIdForStorage = person.id,
                treeFirstName = person.firstName,
                treeLastName = person.lastName,
                treeSex = person.gender,
                treeBirthDate = person.birthDate,
                allowRegularFileOption = true,
                onAttachRegularFile = { startDocumentPickerFor(person.id) },
                onCompleted = { result ->
                    if (!result.verificationStatus.startsWith("VERIFIED")) return@ScanRequest
                    firestoreHelper.updateBirthCertVerification(
                        personId = person.id,
                        verificationStatus = result.verificationStatus,
                        registryNo = result.parsed.registryNumber,
                        spellingNote = result.spellingNote,
                        photoStored = result.keepPhotoCopy,
                        adoptedFirstName = result.adoptedFirstName,
                        adoptedLastName = result.adoptedLastName,
                        optionalDocument = result.attachedDocument,
                        onSuccess = {
                            loadMembers(showLoading = false)
                            val msg = if (result.keepPhotoCopy) {
                                "${person.firstName}'s birth record is verified and copy archived."
                            } else {
                                "${person.firstName}'s birth record is verified offline (no photo stored)."
                            }
                            KinTraceAlert.show(this, msg)
                        },
                        onFailure = { err ->
                            KinTraceAlert.warning(
                                this,
                                "Verification Not Saved",
                                err.localizedMessage ?: "Please try again."
                            )
                        }
                    )
                }
            )
        )
    }

    private fun openDocumentLightboxSheet(item: ArchivedDocumentItem) {
        val doc = item.document
        val ownerName = item.person.standardDisplayName.ifBlank {
            "${item.person.firstName} ${item.person.lastName}".trim()
        }

        val sheetDialog = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_doc_lightbox, null)

        val isSage = doc.category.contains("Marriage", ignoreCase = true) ||
            doc.category.contains("Government", ignoreCase = true)
        val tintColor = ContextCompat.getColor(this, if (isSage) R.color.pillar_sage else R.color.pillar_accent)

        view.findViewById<View>(R.id.viewLightboxSpine).setBackgroundColor(tintColor)
        val tvCat = view.findViewById<TextView>(R.id.tvLightboxCategory)
        tvCat.text = doc.category.ifBlank { "ARCHIVE DOCUMENT" }.uppercase(Locale.US)
        tvCat.setTextColor(tintColor)

        view.findViewById<TextView>(R.id.tvLightboxBadge).text =
            "ARCHIVED SCAN · ${doc.fileType.ifBlank { "FILE" }.uppercase(Locale.US)}"
        view.findViewById<TextView>(R.id.tvLightboxTitle).text = doc.name.ifBlank { "Untitled Document" }
        val sizeStr = doc.fileSize.ifBlank { "Saved" }
        view.findViewById<TextView>(R.id.tvLightboxSub).text = "Linked to $ownerName (Gen ${item.generation}) · $sizeStr"

        view.findViewById<View>(R.id.btnLightboxOpenScan).setOnClickListener {
            sheetDialog.dismiss()
            DocumentHelper.openDocument(this, doc)
        }
        view.findViewById<View>(R.id.btnLightboxOpenPerson).setOnClickListener {
            sheetDialog.dismiss()
            openPersonDetail(item.person)
        }

        sheetDialog.setContentView(view)
        sheetDialog.show()
    }

    private fun openPickMemberSheet(
        title: String,
        subtitle: String,
        livingOnly: Boolean,
        onPicked: (Person) -> Unit
    ) {
        val pool = allMembers.filter { it.id !in recentlyDeletedIds }
            .filter { !livingOnly || it.isLiving }
            .sortedBy { "${it.firstName} ${it.lastName}" }

        if (pool.isEmpty()) {
            KinTraceAlert.show(this, "No eligible family members available.")
            return
        }

        val sheetDialog = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_pick_archive_member, null)
        view.findViewById<TextView>(R.id.tvPickMemberTitle).text = title
        view.findViewById<TextView>(R.id.tvPickMemberSub).text = subtitle

        val rv = view.findViewById<RecyclerView>(R.id.rvPickMembers)
        rv.layoutManager = LinearLayoutManager(this)
        val pickAdapter = SimpleMemberPickAdapter(pool) { chosen ->
            sheetDialog.dismiss()
            onPicked(chosen)
        }
        rv.adapter = pickAdapter

        val etFilter = view.findViewById<EditText>(R.id.etPickMemberSearch)
        etFilter.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
                val filtered = if (q.isEmpty()) pool else pool.filter {
                    "${it.firstName} ${it.lastName} ${it.standardDisplayName}".lowercase(Locale.US).contains(q)
                }
                pickAdapter.submit(filtered)
            }
        })

        sheetDialog.setContentView(view)
        sheetDialog.show()
    }

    /* ── Activity Navigation & Firestore Mutations ──────────────────────── */

    private fun openPersonDetail(person: Person) {
        val intent = Intent(this, MemberDetailActivity::class.java).apply {
            putExtra("personId", person.id)
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
            putExtra("isViewer", isViewer)
        }
        memberDetailLauncher.launch(intent)
    }

    private fun launchAddMember() {
        val intent = Intent(this, AddMemberActivity::class.java).apply {
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
        }
        addMemberLauncher.launch(intent)
    }

    private fun launchEditMember(person: Person) {
        if (isViewer) {
            showViewerRestricted("Edit Member Record")
            return
        }
        val intent = Intent(this, EditMemberActivity::class.java).apply {
            putExtra("personId", person.id)
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
            putExtra("isViewer", isViewer)
        }
        editMemberLauncher.launch(intent)
    }

    private fun launchAddChild(person: Person) {
        if (isViewer) {
            showViewerRestricted("Add Child Connection")
            return
        }
        AddChildBiologicalParentDialogHelper.showAddChildConnectionDialog(
            context = this,
            parent = person,
            allMembers = allMembers,
            treeId = treeId,
            launcher = addMemberLauncher,
            onAdoptExistingRelative = { adopter ->
                AddChildBiologicalParentDialogHelper.openAdoptExistingRelativeSheet(
                    activity = this,
                    adopter = adopter,
                    allMembers = allMembers,
                    treeId = treeId,
                    firestoreHelper = firestoreHelper
                ) { loadMembers(showLoading = false) }
            }
        )
    }

    private fun startDocumentPickerFor(personId: String) {
        if (isViewer) {
            showViewerRestricted("Attach Proof Document")
            return
        }
        pendingAttachPersonId = personId
        pickProofDocumentLauncher.launch(arrayOf("application/pdf", "image/*"))
    }

    private fun attachDocumentToPerson(personId: String, uri: Uri) {
        val appCtx = applicationContext
        progressBar.visibility = View.VISIBLE
        Thread {
            val savedDoc = DocumentHelper.saveDocumentToInternal(appCtx, uri, personId)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (savedDoc == null) {
                    progressBar.visibility = View.GONE
                    KinTraceAlert.warning(this, "Upload Failed", "Could not read the selected file.")
                    return@runOnUiThread
                }
                firestoreHelper.attachDocument(
                    personId = personId,
                    document = savedDoc,
                    onSuccess = {
                        progressBar.visibility = View.GONE
                        KinTraceAlert.show(this, "Attached ${savedDoc.name} to archive")
                        loadMembers(showLoading = false)
                    },
                    onFailure = { err ->
                        progressBar.visibility = View.GONE
                        KinTraceAlert.warning(this, "Save Failed", err.message ?: "Unable to attach document.")
                    }
                )
            }
        }.start()
    }

    private fun showViewerRestricted(actionAttempted: String) {
        ActionRestrictedDialog.newInstance(
            treeId = treeId,
            treeName = currentTreeName,
            actionAttempted = actionAttempted
        ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
    }

    private fun loadMembers(showLoading: Boolean = allMembers.isEmpty()) {
        val cached = FirestoreHelper.getCachedPersons(treeId)?.filter { it.id !in recentlyDeletedIds }
        if (!cached.isNullOrEmpty() && allMembers.isEmpty()) {
            allMembers = cached.sortedBy { "${it.firstName} ${it.lastName}" }
            syncCoordinator.allMembersList = allMembers
            refreshArchiveDataAndViews()
        }

        if (showLoading && allMembers.isEmpty()) {
            progressBar.visibility = View.VISIBLE
        }
        firestoreHelper.getPersonsByTree(treeId,
            onSuccess = { persons ->
                progressBar.visibility = View.GONE
                val active = persons.filter { it.id !in recentlyDeletedIds }
                    .sortedBy { "${it.firstName} ${it.lastName}" }
                if (active != allMembers || lastComputedDataSig.isEmpty()) {
                    allMembers = active
                    syncCoordinator.allMembersList = allMembers
                    refreshArchiveDataAndViews()
                }
            },
            onFailure = {
                progressBar.visibility = View.GONE
                val fallbackCache = FirestoreHelper.getCachedPersons(treeId)?.filter { it.id !in recentlyDeletedIds }
                if (!fallbackCache.isNullOrEmpty()) {
                    allMembers = fallbackCache.sortedBy { "${it.firstName} ${it.lastName}" }
                    syncCoordinator.allMembersList = allMembers
                    refreshArchiveDataAndViews()
                } else if (allMembers.isEmpty()) {
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Offline Archive")
                        .setMessage("Unable to reach cloud servers. Connect to the internet to fetch latest records.")
                        .setPositiveButton("OK") { d, _ -> d.dismiss() }
                        .show()
                }
            }
        )
    }

    private fun confirmDeletePerson(person: Person) {
        val caps = com.example.btproject2.utils.TreePrivacyPolicyEngine.capabilitiesFor(effectiveRole, treePrivacy)
        if (!caps.canDeleteRelative) {
            KinTraceAlert.warning(
                this,
                "Owner Permission Required",
                if (treePrivacy.isTreeLocked) "This family tree is currently locked by its owner." else "Deleting relatives is restricted to the Tree Owner in Privacy & Access."
            )
            return
        }
        val bridgeBreakDelete = com.example.btproject2.engine.MasterClanBridgeGuard.checkDeleteMember(
            tree = currentFamilyTree,
            currentMembers = allMembers,
            targetPersonId = person.id
        )
        if (bridgeBreakDelete != null) {
            com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                activity = this,
                result = bridgeBreakDelete,
                firestoreHelper = firestoreHelper
            )
            return
        }
        val fullName = "${person.firstName} ${person.lastName}".trim().ifEmpty { "this member" }
        KinTraceModalDialog.Builder(this)
            .setTitle("⚠️ Delete Member")
            .setMessage("Are you sure you want to delete $fullName from the family tree?\n\n⚠️ A 10-second Undo bar will appear immediately in case of an accidental delete, and you can also restore them anytime from Recently Deleted.")
            .setPositiveButton("Delete") { _, _ ->
                val deletedId = person.id
                recentlyDeletedIds.add(deletedId)
                allMembers = allMembers.filter { it.id != deletedId }
                syncCoordinator.allMembersList = allMembers
                refreshArchiveDataAndViews()

                firestoreHelper.deletePerson(
                    deletedId,
                    onSuccess = {
                        val uid = authHelper.getCurrentUserId().orEmpty()
                        val actor = authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() } ?: "Member"
                        firestoreHelper.logSecurityEvent(
                            treeId = treeId,
                            actorUid = uid,
                            actorName = actor,
                            action = "Relative Record Deleted",
                            detail = "$actor deleted $fullName from $currentTreeName.",
                            severity = "warn"
                        )
                        firestoreHelper.getTree(
                            treeId,
                            onSuccess = { tree ->
                                val recipients = linkedSetOf<String>().apply {
                                    tree?.ownerId?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    tree?.coOwnerIds?.filter { it.isNotBlank() }?.forEach { add(it) }
                                }
                                recipients.forEach { ownerUid ->
                                    firestoreHelper.addNotification(
                                        treeId = treeId,
                                        userId = ownerUid,
                                        title = "Member Record Deleted",
                                        message = "$actor deleted $fullName from $currentTreeName.",
                                        type = "RECORDS",
                                        targetId = deletedId
                                    )
                                }
                            },
                            onFailure = {}
                        )
                        com.example.btproject2.utils.MemberDeleteUndoHelper.showUndoDeleteBar(
                            activity = this,
                            personId = deletedId,
                            personName = fullName,
                            firestoreHelper = firestoreHelper,
                            onRestored = {
                                recentlyDeletedIds.remove(deletedId)
                                loadMembers(showLoading = false)
                            }
                        )
                    },
                    onFailure = { err ->
                        KinTraceAlert.show(this, "Failed to delete: ${err.message}")
                        recentlyDeletedIds.remove(deletedId)
                        loadMembers()
                    }
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    companion object {
        fun isMissingParents(person: Person, validMemberIdsLower: Set<String>? = null): Boolean {
            val fId = person.fatherId?.trim()?.lowercase().orEmpty()
            val mId = person.motherId?.trim()?.lowercase().orEmpty()
            val hasValidFather = fId.isNotEmpty() && (validMemberIdsLower.isNullOrEmpty() || validMemberIdsLower.contains(fId))
            val hasValidMother = mId.isNotEmpty() && (validMemberIdsLower.isNullOrEmpty() || validMemberIdsLower.contains(mId))
            return !hasValidFather && !hasValidMother
        }

        fun countMissingParents(members: List<Person>): Int {
            if (members.isEmpty()) return 0
            val validIds = members.mapNotNull { it.id.trim().takeIf(String::isNotEmpty)?.lowercase() }.toSet()
            return members.count { isMissingParents(it, validIds) }
        }

        fun filterMembers(
            members: List<Person>,
            filterMode: String,
            rawQuery: String,
            privacy: PrivacySettings? = null,
            role: com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole =
                com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.OWNER
        ): List<Person> {
            val validIds = members.mapNotNull { it.id.trim().takeIf(String::isNotEmpty)?.lowercase() }.toSet()
            val hideVital = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(privacy, role)
            val modeFiltered = when (filterMode.uppercase()) {
                "LIVING" -> if (hideVital) members else members.filter { it.isLiving }
                "DECEASED" -> if (hideVital) members else members.filter { !it.isLiving }
                "MISSING_PARENTS" -> members.filter { isMissingParents(it, validIds) }
                else -> members
            }
            val query = rawQuery.lowercase().trim()
            if (query.isEmpty()) return modeFiltered
            return modeFiltered.filter { person ->
                if (privacy != null && com.example.btproject2.utils.TreePrivacyPolicyEngine.isPrivacyRedactedForRole(role)) {
                    com.example.btproject2.utils.TreePrivacyPolicyEngine.matchesSafeSearchQuery(person, query, privacy, role)
                } else {
                    val formalName = person.formalFullName.lowercase()
                    val standardName = person.standardDisplayName.lowercase()
                    val midName = person.middleName.lowercase()
                    val midInit = person.middleInitial.lowercase()
                    val suffixStr = person.suffix.lowercase()
                    val name = "${person.firstName} ${person.lastName}".lowercase()
                    val reverseName = "${person.lastName} ${person.firstName}".lowercase()
                    val statusStr = if (person.isLiving) "living" else "deceased"
                    val birthDate = person.birthDate.lowercase()
                    val birthPlace = person.birthPlace.lowercase()
                    formalName.contains(query) ||
                        standardName.contains(query) ||
                        midName.contains(query) ||
                        midInit.contains(query) ||
                        suffixStr.contains(query) ||
                        name.contains(query) ||
                        reverseName.contains(query) ||
                        statusStr.contains(query) ||
                        birthDate.contains(query) ||
                        birthPlace.contains(query)
                }
            }
        }

        fun sortMembers(members: List<Person>, sortMode: String): List<Person> {
            val nameSelector = { it: Person ->
                if (it.standardDisplayName.isNotBlank()) it.standardDisplayName.lowercase() else "${it.firstName} ${it.lastName}".lowercase()
            }
            return when (sortMode.uppercase()) {
                "OLDEST" -> {
                    val (withYear, withoutYear) = members.partition {
                        FamilyLinkValidator.extractYear(it.birthDate) != null
                    }
                    withYear.sortedWith(
                        compareBy<Person> {
                            FamilyLinkValidator.extractYear(it.birthDate) ?: Int.MAX_VALUE
                        }.thenBy(nameSelector)
                    ) + withoutYear.sortedBy(nameSelector)
                }
                "YOUNGEST" -> {
                    val (withYear, withoutYear) = members.partition {
                        FamilyLinkValidator.extractYear(it.birthDate) != null
                    }
                    withYear.sortedWith(
                        compareByDescending<Person> {
                            FamilyLinkValidator.extractYear(it.birthDate) ?: Int.MIN_VALUE
                        }.thenBy(nameSelector)
                    ) + withoutYear.sortedBy(nameSelector)
                }
                else -> members.sortedBy(nameSelector)
            }
        }

        fun filterAndSortMembers(
            members: List<Person>,
            filterMode: String,
            rawQuery: String,
            sortMode: String = "AZ",
            privacy: PrivacySettings? = null,
            role: com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole =
                com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.OWNER
        ): List<Person> {
            return sortMembers(filterMembers(members, filterMode, rawQuery, privacy, role), sortMode)
        }
    }
}
