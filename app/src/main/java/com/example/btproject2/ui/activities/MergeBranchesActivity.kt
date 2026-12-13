package com.example.btproject2.ui.activities

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import androidx.core.content.res.ResourcesCompat
import android.widget.AdapterView
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDialog
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.view.ViewGroup
import com.example.btproject2.R
import com.example.btproject2.education.EducationalContentRepository
import com.example.btproject2.engine.ClanBridgeMatcher
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.MarriageValidationEngine
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.engine.MergeBridgeValidator
import com.example.btproject2.engine.MergeSimulationEngine
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.ClanMergeRequest
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.MergeCollisionRecord
import com.example.btproject2.models.MergeRollbackSnapshot
import com.example.btproject2.models.Person
import com.example.btproject2.service.FamilyRelationshipService
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.MergedClanAutoSyncCoordinator
import com.example.btproject2.sync.SyncChangeType
import com.example.btproject2.sync.SyncEventListener
import com.example.btproject2.sync.TreeSyncEvent
import com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet
import com.example.btproject2.ui.dialogs.LinkIntegrityShieldDialogs
import com.example.btproject2.ui.views.ClanUnionCelebrationView
import com.example.btproject2.ui.views.LiveFieldGuardView
import com.example.btproject2.utils.BotanicalRoleFlashManager
import com.example.btproject2.utils.BotanicalRolePolicy
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.KinTraceSpotlightManager
import com.example.btproject2.utils.LiveGuardMotionHelper
import com.example.btproject2.utils.NotificationHelper
import com.example.btproject2.utils.TreePreferences
import com.example.btproject2.utils.setDarkAdapter
import com.google.firebase.firestore.ListenerRegistration
import java.util.UUID

/**
 * Merged Clan Space ("Heritage Folio"):
 * Displays one active Combined Clan Workspace at a time with full-screen sub-views,
 * live automatic cloud syncing, in-place family hub growth, duplicate guards, and native animations.
 */
class MergeBranchesActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_APPROVED_MERGE_REQUEST_ID = "EXTRA_APPROVED_MERGE_REQUEST_ID"
        const val EXTRA_DISSOLVED_CLAN_NAME = "EXTRA_DISSOLVED_CLAN_NAME"
        const val EXTRA_OPEN_REQUESTS_TAB = "EXTRA_OPEN_REQUESTS_TAB"
        const val EXTRA_OPEN_ENTER_CODE = "EXTRA_OPEN_ENTER_CODE"
    }

    private enum class SubMode {
        REQUESTS,
        SWITCHER,
        SHARE_CODE,
        FLOATING_BRANCHES,
        CONNECTED_FAMILIES,
        MANAGE
    }

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()
    private val mergeSimulationEngine = MergeSimulationEngine()
    private val autoSyncCoordinator = MergedClanAutoSyncCoordinator.getInstance()

    private var activeTreeId = ""
    private var activeClanId = ""
    private var isViewerOnly = false
    private var myActiveMergeCode = ""

    private var allPersonalTrees: List<FamilyTree> = emptyList()
    private var allClanTrees: List<FamilyTree> = emptyList()
    private var currentTreePersons: List<Person> = emptyList()
    private var floatingClusters: List<ClanBridgeMatcher.FloatingBranchCluster> = emptyList()
    private var pendingIncomingRequests: List<ClanMergeRequest> = emptyList()
    private var pendingSentRequests: List<ClanMergeRequest> = emptyList()
    private var activeRollbackSnapshot: MergeRollbackSnapshot? = null

    private var currentSubMode: SubMode? = null
    private var subRequestTab = 0 // 0 = Incoming, 1 = Sent
    private var isLoadingClanTrees = false
    private var pendingIntentActionDispatched = false

    private var pendingRequestsRegistration: ListenerRegistration? = null
    private var sentRequestsRegistration: ListenerRegistration? = null

    private var onMergeBridgeMemberResult: ((createdOrUpdatedPersonId: String?) -> Unit)? = null
    private val mergeBridgeMemberLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val returnedId = result.data?.getStringExtra(AddMemberActivity.EXTRA_CREATED_PERSON_ID)
                    ?: result.data?.getStringExtra("updatedPersonId")
                onMergeBridgeMemberResult?.invoke(returnedId)
            }
        }

    // Workspace Views
    private lateinit var layoutMainWorkspace: View
    private lateinit var scrollMainWorkspace: View
    private var hasCompletedInitialClanLoad = false
    private lateinit var tvSubtitle: TextView
    private lateinit var tvMergeRoleBadge: TextView
    private lateinit var layoutViewerBanner: View
    private lateinit var progressBarMerge: ProgressBar
    private lateinit var cardSynthesizeClanHero: View
    private lateinit var layoutEmptyClanState: View
    private lateinit var emptyRingEmblem: ClanUnionCelebrationView
    private lateinit var tvEmptyHeadline: TextView
    private lateinit var btnEmptyCombine: TextView
    private lateinit var btnEmptyShareCode: TextView
    private lateinit var cardActiveCrestFolio: View
    private lateinit var viewCrestShimmer: View
    private lateinit var tvClanSwitcherLabel: TextView
    private lateinit var viewLivePulseRing: View
    private lateinit var viewLiveDot: View
    private lateinit var tvLiveSyncLabel: TextView
    private lateinit var tvActiveClanName: TextView
    private lateinit var tvActiveClanMembers: TextView
    private lateinit var tvActiveClanFamilyCount: TextView
    private lateinit var tvSyncDeltaPop: TextView
    private lateinit var layoutFamilyMonograms: LinearLayout
    private lateinit var tvActiveBridgeSummary: TextView
    private lateinit var layoutOpenActionDock: View
    private lateinit var tvToolsSectionLabel: TextView
    private lateinit var cardWorkspaceTools: View
    private lateinit var cardMyMergeCode: View
    private lateinit var btnOpenSynthesizeClanTree: View
    private lateinit var btnOpenConnectBranches: View
    private lateinit var tvRequestsRowSub: TextView
    private lateinit var tvRequestsCountDot: TextView
    private lateinit var tvFloatingBranchSub: TextView
    private lateinit var dividerBeforeManage: View
    private lateinit var rowManageClan: View
    private lateinit var tvManageRowSub: TextView

    // Full-Screen Sub-View Layer
    private lateinit var layoutFullSubScreen: View
    private lateinit var tvSubTitle: TextView
    private lateinit var layoutSubUnderlineTabs: View
    private lateinit var tvSubTab1: TextView
    private lateinit var tvSubTab2: TextView
    private lateinit var indicatorSubTab1: View
    private lateinit var indicatorSubTab2: View
    private lateinit var layoutSubSearchBox: View
    private lateinit var etSubSearch: EditText
    private lateinit var subScreenBodyContainer: LinearLayout
    private var switcherSearchWatcher: TextWatcher? = null
    private var tileViews = mutableListOf<TextView>()

    // Celebration Overlay
    private lateinit var layoutCelebrationOverlay: View
    private lateinit var celebrationRingsView: ClanUnionCelebrationView
    private lateinit var tvCelebrateTitle: TextView
    private lateinit var tvCelebrateSub: TextView

    private val mainHandler = Handler(Looper.getMainLooper())
    private val clanRefreshRunnable = Runnable { loadClanTrees() }
    private var livePulseAnimator: AnimatorSet? = null
    private val sharedAxisInterpolator = PathInterpolator(0.2f, 0.85f, 0.25f, 1f)
    private val smoothOutInterpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val springInterpolator = PathInterpolator(0.34f, 1.56f, 0.64f, 1f)

    private val mergeSyncListener = object : SyncEventListener {
        override val subscriberKey: String = "MergeBranchesActivity@${System.identityHashCode(this)}"
        override val interestedTreeId: String? = null
        override fun onSyncEvent(event: TreeSyncEvent) {
            if (event.changeType == SyncChangeType.TREE_DELETED ||
                event.changeType == SyncChangeType.TREE_CREATED ||
                event.changeType == SyncChangeType.MEMBER_ADDED ||
                event.changeType == SyncChangeType.PROFILE_EDITED ||
                event.changeType == SyncChangeType.CLAN_MERGE_REQUEST_UPDATED
            ) {
                runOnUiThread {
                    mainHandler.removeCallbacks(clanRefreshRunnable)
                    mainHandler.postDelayed(clanRefreshRunnable, 280L)
                }
            }
        }
    }

    private val autoSyncListener = object : MergedClanAutoSyncCoordinator.AutoSyncStatusListener {
        override fun onClanAutoSyncStatus(status: MergedClanAutoSyncCoordinator.AutoSyncStatus) {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val activeClan = resolveActiveClan()
                if (activeClan == null || activeClan.id != status.clanTreeId) return@runOnUiThread

                when (status.phase) {
                    MergedClanAutoSyncCoordinator.SyncPhase.SYNCING -> {
                        startLiveSyncWhisper("Auto-syncing...")
                    }
                    MergedClanAutoSyncCoordinator.SyncPhase.SYNCED -> {
                        stopLiveSyncWhisper("Live")
                        loadClanTrees(onLoaded = {
                            if (status.memberDelta > 0) {
                                playCrestSyncSweep(status.memberDelta, status.sourceHint)
                            }
                        })
                    }
                    MergedClanAutoSyncCoordinator.SyncPhase.ERROR -> {
                        stopLiveSyncWhisper("Live")
                    }
                    MergedClanAutoSyncCoordinator.SyncPhase.IDLE -> Unit
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_merge_branches)

        activeTreeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)

        autoSyncCoordinator.attachToSynchronizer(CentralTreeSynchronizer.getInstance())
        applySafeEdgeInsets(findViewById(R.id.rootMergedClanSpace))
        bindViews()
        setupListeners()
        setupBackHandler()

        checkRoleAndLoadData()
        refreshMergeRollbackBanner()
        dispatchPendingLaunchIntentAction(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingIntentActionDispatched = false
        dispatchPendingLaunchIntentAction(intent)
    }

    private fun dispatchPendingLaunchIntentAction(launchIntent: Intent?) {
        if (launchIntent == null || pendingIntentActionDispatched) return
        val dissolvedClanName = launchIntent.getStringExtra(EXTRA_DISSOLVED_CLAN_NAME).orEmpty().trim()
        if (dissolvedClanName.isNotBlank()) {
            pendingIntentActionDispatched = true
            launchIntent.removeExtra(EXTRA_DISSOLVED_CLAN_NAME)
            activeClanId = ""
            activeRollbackSnapshot = null
            closeSubScreen()
            loadClanTrees()
            KinTraceAlert.show(this, "$dissolvedClanName was removed. Both original personal trees remain 100% safe.")
            return
        }
        val approvedReqId = launchIntent.getStringExtra(EXTRA_APPROVED_MERGE_REQUEST_ID).orEmpty().trim()
        val openRequestsTab = launchIntent.getIntExtra(EXTRA_OPEN_REQUESTS_TAB, -1)
        val openEnterCode = launchIntent.getBooleanExtra(EXTRA_OPEN_ENTER_CODE, false)

        when {
            approvedReqId.isNotBlank() -> {
                pendingIntentActionDispatched = true
                launchIntent.removeExtra(EXTRA_APPROVED_MERGE_REQUEST_ID)
                mainHandler.post { launchApprovedRequestDirectlyToStep2(approvedReqId) }
            }
            openRequestsTab in 0..1 -> {
                pendingIntentActionDispatched = true
                launchIntent.removeExtra(EXTRA_OPEN_REQUESTS_TAB)
                subRequestTab = openRequestsTab
                mainHandler.post { openSubScreen(SubMode.REQUESTS) }
            }
            openEnterCode -> {
                pendingIntentActionDispatched = true
                launchIntent.removeExtra(EXTRA_OPEN_ENTER_CODE)
                mainHandler.post {
                    if (isViewerOnly) showViewerGuard("Combine Family Trees")
                    else showCombineWizard(appendTargetClan = null, startOnShareCodeTab = true)
                }
            }
        }
    }

    private fun launchApprovedRequestDirectlyToStep2(
        requestId: String,
        preloadedReq: ClanMergeRequest? = null
    ) {
        fun resolveTreesAndOpen(req: ClanMergeRequest) {
            if (!req.canUnlockSynthesis()) {
                val msg = when {
                    req.status == ClanMergeRequest.STATUS_COMPLETED -> "This approved request has already been united."
                    req.isExpired() -> "This approval expired. Please send a fresh request."
                    else -> "This merge request is not ready for Step 2 yet."
                }
                KinTraceAlert.show(this, msg)
                subRequestTab = 1
                openSubScreen(SubMode.REQUESTS)
                return
            }
            progressBarMerge.visibility = View.VISIBLE
            firestoreHelper.getTree(
                treeId = req.requesterTreeId,
                onSuccess = { treeA ->
                    firestoreHelper.getTree(
                        treeId = req.targetTreeId,
                        onSuccess = { treeB ->
                            runOnUiThread {
                                progressBarMerge.visibility = View.GONE
                                if (isFinishing || isDestroyed) return@runOnUiThread
                                if (treeA == null || treeB == null) {
                                    KinTraceAlert.show(this, "One of the family trees for this approval is no longer available.")
                                    return@runOnUiThread
                                }
                                if (currentSubMode == SubMode.REQUESTS) closeSubScreen()
                                showCombineWizard(
                                    appendTargetClan = if (treeA.isMergedClan()) treeA else null,
                                    startOnShareCodeTab = true,
                                    preloadedApprovedRequest = req,
                                    preloadedTreeA = treeA,
                                    preloadedTreeB = treeB
                                )
                            }
                        },
                        onFailure = { err ->
                            runOnUiThread {
                                progressBarMerge.visibility = View.GONE
                                KinTraceAlert.show(this, "Could not load partner tree: ${err.message}")
                            }
                        }
                    )
                },
                onFailure = { err ->
                    runOnUiThread {
                        progressBarMerge.visibility = View.GONE
                        KinTraceAlert.show(this, "Could not load your tree: ${err.message}")
                    }
                }
            )
        }

        if (preloadedReq != null) {
            resolveTreesAndOpen(preloadedReq)
        } else {
            progressBarMerge.visibility = View.VISIBLE
            firestoreHelper.getClanMergeRequestById(
                requestId = requestId,
                onSuccess = { fetched ->
                    runOnUiThread {
                        progressBarMerge.visibility = View.GONE
                        if (fetched == null) {
                            KinTraceAlert.show(this, "Merge approval was not found. Opening Sent requests.")
                            subRequestTab = 1
                            openSubScreen(SubMode.REQUESTS)
                        } else {
                            resolveTreesAndOpen(fetched)
                        }
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        progressBarMerge.visibility = View.GONE
                        KinTraceAlert.show(this, "Could not open approved request: ${err.message}")
                    }
                }
            )
        }
    }

    override fun onStart() {
        super.onStart()
        CentralTreeSynchronizer.getInstance().registerListener(mergeSyncListener)
        autoSyncCoordinator.addStatusListener(autoSyncListener)
        startListeningMergeRequests()
    }

    override fun onResume() {
        super.onResume()
        loadClanTrees()
        refreshMergeRollbackBanner()
        KinTraceSpotlightManager.showTutorialIfNotSeen(
            this,
            KinTraceSpotlightManager.TutorialFeatureKey.MERGE_CLAN_SPACE,
            treeId = activeTreeId
        )
    }

    override fun onStop() {
        super.onStop()
        CentralTreeSynchronizer.getInstance().unregisterListener(mergeSyncListener)
        autoSyncCoordinator.removeStatusListener(autoSyncListener)
        pendingRequestsRegistration?.remove()
        pendingRequestsRegistration = null
        sentRequestsRegistration?.remove()
        sentRequestsRegistration = null
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        livePulseAnimator?.cancel()
        pendingRequestsRegistration?.remove()
        sentRequestsRegistration?.remove()
    }

    private fun bindViews() {
        layoutMainWorkspace = findViewById(R.id.layoutMainWorkspace)
        scrollMainWorkspace = findViewById(R.id.scrollMainWorkspace)
        tvSubtitle = findViewById(R.id.tvSubtitle)
        tvMergeRoleBadge = findViewById(R.id.tvMergeRoleBadge)
        layoutViewerBanner = findViewById(R.id.layoutViewerBanner)
        progressBarMerge = findViewById(R.id.progressBarMerge)
        cardSynthesizeClanHero = findViewById(R.id.cardSynthesizeClanHero)
        layoutEmptyClanState = findViewById(R.id.layoutEmptyClanState)
        emptyRingEmblem = findViewById(R.id.emptyRingEmblem)
        tvEmptyHeadline = findViewById(R.id.tvEmptyHeadline)
        btnEmptyCombine = findViewById(R.id.btnEmptyCombine)
        btnEmptyShareCode = findViewById(R.id.btnEmptyShareCode)
        cardActiveCrestFolio = findViewById(R.id.cardActiveCrestFolio)
        viewCrestShimmer = findViewById(R.id.viewCrestShimmer)
        tvClanSwitcherLabel = findViewById(R.id.tvClanSwitcherLabel)
        viewLivePulseRing = findViewById(R.id.viewLivePulseRing)
        viewLiveDot = findViewById(R.id.viewLiveDot)
        tvLiveSyncLabel = findViewById(R.id.tvLiveSyncLabel)
        tvActiveClanName = findViewById(R.id.tvActiveClanName)
        tvActiveClanMembers = findViewById(R.id.tvActiveClanMembers)
        tvActiveClanFamilyCount = findViewById(R.id.tvActiveClanFamilyCount)
        tvSyncDeltaPop = findViewById(R.id.tvSyncDeltaPop)
        layoutFamilyMonograms = findViewById(R.id.layoutFamilyMonograms)
        tvActiveBridgeSummary = findViewById(R.id.tvActiveBridgeSummary)
        layoutOpenActionDock = findViewById(R.id.layoutOpenActionDock)
        tvToolsSectionLabel = findViewById(R.id.tvToolsSectionLabel)
        cardWorkspaceTools = findViewById(R.id.cardWorkspaceTools)
        cardMyMergeCode = findViewById(R.id.cardMyMergeCode)
        btnOpenSynthesizeClanTree = findViewById(R.id.btnOpenSynthesizeClanTree)
        btnOpenConnectBranches = findViewById(R.id.btnOpenConnectBranches)
        tvRequestsRowSub = findViewById(R.id.tvRequestsRowSub)
        tvRequestsCountDot = findViewById(R.id.tvRequestsCountDot)
        tvFloatingBranchSub = findViewById(R.id.tvFloatingBranchSub)
        dividerBeforeManage = findViewById(R.id.dividerBeforeManage)
        rowManageClan = findViewById(R.id.rowManageClan)
        tvManageRowSub = findViewById(R.id.tvManageRowSub)

        layoutFullSubScreen = findViewById(R.id.layoutFullSubScreen)
        tvSubTitle = findViewById(R.id.tvSubTitle)
        layoutSubUnderlineTabs = findViewById(R.id.layoutSubUnderlineTabs)
        tvSubTab1 = findViewById(R.id.tvSubTab1)
        tvSubTab2 = findViewById(R.id.tvSubTab2)
        indicatorSubTab1 = findViewById(R.id.indicatorSubTab1)
        indicatorSubTab2 = findViewById(R.id.indicatorSubTab2)
        layoutSubSearchBox = findViewById(R.id.layoutSubSearchBox)
        etSubSearch = findViewById(R.id.etSubSearch)
        subScreenBodyContainer = findViewById(R.id.subScreenBodyContainer)

        layoutCelebrationOverlay = findViewById(R.id.layoutCelebrationOverlay)
        celebrationRingsView = findViewById(R.id.celebrationRingsView)
        tvCelebrateTitle = findViewById(R.id.tvCelebrateTitle)
        tvCelebrateSub = findViewById(R.id.tvCelebrateSub)

        // Force authentic Editorial Serif typography (overrides global Theme Inter font)
        val editorialSerifBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        tvEmptyHeadline.typeface = editorialSerifBold
        tvActiveClanName.typeface = editorialSerifBold
        tvCelebrateTitle.typeface = editorialSerifBold

        // Hardware clip for Crest card watermark + shimmer & warm sepia shadows
        cardActiveCrestFolio.clipToOutline = true
        applyWarmShadow(cardActiveCrestFolio, accentShadow = true)
        applyWarmShadow(btnEmptyCombine, accentShadow = true)
        applyWarmShadow(btnOpenSynthesizeClanTree, accentShadow = true)
        applyWarmShadow(btnEmptyShareCode, accentShadow = false)
        applyWarmShadow(cardWorkspaceTools, accentShadow = false)
        applyWarmShadow(layoutSubSearchBox, accentShadow = false)
        applyWarmShadow(findViewById(R.id.tileDockFan), accentShadow = false)
        applyWarmShadow(findViewById(R.id.tileDockTrace), accentShadow = false)
        applyWarmShadow(findViewById(R.id.tileDockAdd), accentShadow = false)
        applyWarmShadow(findViewById(R.id.tileDockCode), accentShadow = false)
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    layoutCelebrationOverlay.visibility == View.VISIBLE -> {
                        layoutCelebrationOverlay.visibility = View.GONE
                    }
                    currentSubMode != null -> {
                        closeSubScreen()
                    }
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        val btnQuickAssist = findViewById<View>(R.id.btnQuickAssistMerge)
        btnQuickAssist.setOnClickListener {
            KinTraceQuickAssistBottomSheet.newInstance(
                EducationalContentRepository.QuickAssistContext.MERGE_BRANCHES
            ).show(supportFragmentManager, "QuickAssistMerge")
        }
        btnQuickAssist.setOnLongClickListener {
            KinTraceModalDialog.Builder(this)
                .setTitle("Add Floating Test Family")
                .setMessage("Add a 4-member floating family into the active tree so you can test reconnecting branches manually?")
                .setPositiveButton("Add to Tree") { _, _ ->
                    firestoreHelper.addFloating4MemberFamilyToTree(
                        treeId = activeTreeId,
                        onSuccess = {
                            runOnUiThread {
                                KinTraceAlert.show(this, "4-member floating group added to your active tree.")
                                checkRoleAndLoadData()
                            }
                        },
                        onFailure = { err ->
                            runOnUiThread { KinTraceAlert.show(this, "Could not add floating group: ${err.message}") }
                        }
                    )
                }
                .setNegativeButton("Cancel", null)
                .show()
            true
        }

        val openShareCode = View.OnClickListener { openSubScreen(SubMode.SHARE_CODE) }
        cardMyMergeCode.setOnClickListener(openShareCode)
        findViewById<View>(R.id.btnEmptyShareCode).setOnClickListener(openShareCode)
        findViewById<View>(R.id.btnDockShareCode).setOnClickListener(openShareCode)

        val openNewCombineWizard = View.OnClickListener {
            if (isViewerOnly) showViewerGuard("Combine Family Trees")
            else showCombineWizard(appendTargetClan = null)
        }
        findViewById<View>(R.id.btnEmptyCombine).setOnClickListener(openNewCombineWizard)
        btnOpenSynthesizeClanTree.setOnClickListener(openNewCombineWizard)

        findViewById<View>(R.id.btnClanSwitcherPill).setOnClickListener { openSubScreen(SubMode.SWITCHER) }
        findViewById<View>(R.id.layoutFamilyMonogramsRow).setOnClickListener { openSubScreen(SubMode.CONNECTED_FAMILIES) }

        findViewById<View>(R.id.btnOpenActiveTree).setOnClickListener {
            val clan = resolveActiveClan() ?: return@setOnClickListener
            launchInteractiveClanCanvas(clan.id)
        }
        findViewById<View>(R.id.btnDockFanChart).setOnClickListener {
            val clan = resolveActiveClan() ?: return@setOnClickListener
            val intent = Intent(this, FamilyTreeActivity::class.java).apply {
                putExtra("TREE_ID", clan.id)
                putExtra("treeId", clan.id)
                putExtra("OPEN_TAB", "FAN_CHART")
            }
            startActivity(intent)
        }
        findViewById<View>(R.id.btnDockTrace).setOnClickListener {
            val clan = resolveActiveClan() ?: return@setOnClickListener
            val intent = Intent(this, TraceActivity::class.java).apply {
                putExtra("TREE_ID", clan.id)
                putExtra("treeId", clan.id)
            }
            startActivity(intent)
        }
        findViewById<View>(R.id.btnDockAddFamily).setOnClickListener {
            if (isViewerOnly) {
                showViewerGuard("Add Family to Hub")
            } else {
                val clan = resolveActiveClan() ?: return@setOnClickListener
                showCombineWizard(appendTargetClan = clan)
            }
        }

        findViewById<View>(R.id.rowMergeRequests).setOnClickListener { openSubScreen(SubMode.REQUESTS) }
        btnOpenConnectBranches.setOnClickListener { openSubScreen(SubMode.FLOATING_BRANCHES) }
        rowManageClan.setOnClickListener { openSubScreen(SubMode.MANAGE) }

        findViewById<View>(R.id.btnSubBack).setOnClickListener { closeSubScreen() }
        findViewById<View>(R.id.tabSub1).setOnClickListener {
            subRequestTab = 0
            updateSubUnderlineTabs()
            renderSubScreenBody()
        }
        findViewById<View>(R.id.tabSub2).setOnClickListener {
            subRequestTab = 1
            updateSubUnderlineTabs()
            renderSubScreenBody()
        }

        // Tactile spring press feedback matching prototype micro-bounce
        attachSpringPress(findViewById(R.id.btnBack), 0.90f)
        attachSpringPress(findViewById(R.id.btnSubBack), 0.90f)
        attachSpringPress(cardMyMergeCode, 0.90f)
        attachSpringPress(btnEmptyCombine, 0.97f)
        attachSpringPress(btnEmptyShareCode, 0.97f)
        attachSpringPress(findViewById(R.id.btnClanSwitcherPill), 0.95f)
        attachSpringPress(findViewById(R.id.btnOpenActiveTree), 0.97f)
        attachSpringPress(findViewById(R.id.btnDockFanChart), 0.92f)
        attachSpringPress(findViewById(R.id.btnDockTrace), 0.92f)
        attachSpringPress(findViewById(R.id.btnDockAddFamily), 0.92f)
        attachSpringPress(findViewById(R.id.btnDockShareCode), 0.92f)
        attachSpringPress(btnOpenSynthesizeClanTree, 0.93f)
    }

    private var currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER

    private fun showViewerGuard(featureTitle: String) {
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        if (currentEffectiveRole.hasEditRights && !currentEffectiveRole.isOwnerOrCoOwner) {
            KinTraceModalDialog.Builder(this)
                .setTitle("Owner or Co-Owner Only")
                .setMessage("Editors can add and update family profiles, while $featureTitle is reserved for the Tree Owner or Co-Owner to protect clan structure.")
                .setPositiveButton("Got It", null)
                .show()
            return
        }
        firestoreHelper.addNotification(
            NotificationHelper.createPermissionRestrictedNotification(
                treeId = activeTreeId,
                userId = currentUserId,
                actionAttempted = featureTitle,
                currentRole = "Viewer"
            )
        )
        BotanicalRoleFlashManager.showRestrictedActionFlash(
            activity = this,
            rawRole = "Viewer",
            isTreeOwner = false,
            featureTitle = featureTitle,
            requiredTier = BotanicalRolePolicy.BotanicalTier.BRANCH_EDITOR,
            treeId = activeTreeId
        )
    }

    private fun launchInteractiveClanCanvas(clanTreeId: String) {
        val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
            putExtra("TREE_ID", clanTreeId)
            putExtra("treeId", clanTreeId)
            putExtra("IS_CLAN_SPACE", true)
        }
        startActivity(intent)
    }

    // =========================================================================
    // DATA LOADING & ROLE CHECK
    // =========================================================================

    private fun checkRoleAndLoadData() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (activeTreeId.isNotEmpty()) {
            firestoreHelper.getTree(
                treeId = activeTreeId,
                onSuccess = { tree ->
                    firestoreHelper.getPrivacySettings(
                        activeTreeId,
                        onSuccess = { privacy ->
                            if (tree == null) {
                                currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.REVOKED
                                setViewerState(true, "Restricted")
                                loadPersonalTreesAndMembers()
                            } else if (tree.isOwnedBy(uid)) {
                                currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.resolveEffectiveRole(uid, tree, null, privacy)
                                val label = if (currentEffectiveRole == com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.CO_OWNER) "Co-Owner" else "Owner"
                                setViewerState(false, label)
                                loadPersonalTreesAndMembers()
                            } else {
                                firestoreHelper.getUserMembership(
                                    userId = uid,
                                    treeId = activeTreeId,
                                    onSuccess = { member ->
                                        val effective = com.example.btproject2.utils.TreePrivacyPolicyEngine.resolveEffectiveRole(uid, tree, member, privacy)
                                        currentEffectiveRole = effective
                                        val caps = com.example.btproject2.utils.TreePrivacyPolicyEngine.capabilitiesFor(effective, privacy)
                                        val roleLabel = when (effective) {
                                            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.OWNER -> "Owner"
                                            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.CO_OWNER -> "Co-Owner"
                                            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.BACKUP_STEWARD,
                                            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR -> "Editor (Owner Only)"
                                            else -> "Viewer"
                                        }
                                        setViewerState(!caps.canMergeBranches, roleLabel)
                                        loadPersonalTreesAndMembers()
                                    },
                                    onFailure = {
                                        currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.REVOKED
                                        setViewerState(true, "Viewer")
                                        loadPersonalTreesAndMembers()
                                    }
                                )
                            }
                        },
                        onFailure = {
                            currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.REVOKED
                            setViewerState(true, "Viewer")
                            loadPersonalTreesAndMembers()
                        }
                    )
                },
                onFailure = {
                    currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.REVOKED
                    setViewerState(true, "Viewer")
                    loadPersonalTreesAndMembers()
                }
            )
        } else {
            currentEffectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.OWNER
            setViewerState(false, "Owner")
            loadPersonalTreesAndMembers()
        }
    }

    private fun setViewerState(viewerOnly: Boolean, roleLabel: String) {
        isViewerOnly = viewerOnly
        tvMergeRoleBadge.text = if (viewerOnly) "$roleLabel Mode" else roleLabel
        layoutViewerBanner.visibility = if (viewerOnly) View.VISIBLE else View.GONE
        btnOpenSynthesizeClanTree.visibility =
            if (!viewerOnly && allClanTrees.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun loadPersonalTreesAndMembers() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.getUserTrees(
            userId = uid,
            includeMergedClan = false,
            onSuccess = { trees -> allPersonalTrees = trees },
            onFailure = {}
        )
        if (activeTreeId.isNotEmpty()) {
            firestoreHelper.getPersonsByTree(
                treeId = activeTreeId,
                onSuccess = { persons ->
                    currentTreePersons = persons
                    floatingClusters = ClanBridgeMatcher.findFloatingClusters(persons)
                    runOnUiThread { updateFloatingBranchSummaryRow() }
                },
                onFailure = {}
            )
        } else {
            floatingClusters = emptyList()
            updateFloatingBranchSummaryRow()
        }
        loadActiveTreeMergeCode()
    }

    private fun updateFloatingBranchSummaryRow() {
        val count = floatingClusters.size
        tvFloatingBranchSub.text = when {
            activeTreeId.isBlank() -> "Select a personal tree on Home first"
            count == 0 -> "All members inside active tree are connected"
            count == 1 -> "1 floating group (${floatingClusters.first().summaryTitle})"
            else -> "$count floating groups found in active tree"
        }
        if (currentSubMode == SubMode.FLOATING_BRANCHES) {
            renderSubScreenBody()
        }
    }

    private fun loadActiveTreeMergeCode() {
        if (activeTreeId.isBlank()) return
        val uid = authHelper.getCurrentUserId().orEmpty()
        val uName = authHelper.getCurrentUser()?.displayName ?: "Owner"
        val treeName = TreePreferences.getActiveTreeName(this).ifBlank { "Family Tree" }
        firestoreHelper.getOrCreateTreeMergeInviteCode(
            treeId = activeTreeId,
            treeName = treeName,
            ownerId = uid,
            ownerName = uName,
            onSuccess = { code ->
                myActiveMergeCode = code
                runOnUiThread {
                    updateEmptyShareCodeButtonLabel()
                    if (currentSubMode == SubMode.SHARE_CODE) renderSubScreenBody()
                }
            },
            onFailure = {}
        )
    }

    private fun refreshMergeRollbackBanner() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.fetchLatestActiveMergeSnapshot(
            ownerId = uid,
            onSuccess = { snapshot ->
                runOnUiThread {
                    activeRollbackSnapshot = snapshot?.takeIf { !it.rolledBack }
                    updateManageRowSummary()
                    if (currentSubMode == SubMode.MANAGE) renderSubScreenBody()
                }
            }
        )
    }

    private fun startListeningMergeRequests() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isBlank()) return

        pendingRequestsRegistration?.remove()
        pendingRequestsRegistration = firestoreHelper.listenToPendingClanMergeRequests(uid) { incoming ->
            runOnUiThread {
                pendingIncomingRequests = incoming
                updateRequestsRowSummary()
                if (currentSubMode == SubMode.REQUESTS) {
                    updateSubUnderlineTabs()
                    renderSubScreenBody()
                }
            }
        }

        sentRequestsRegistration?.remove()
        sentRequestsRegistration = firestoreHelper.listenToSentClanMergeRequests(uid) { sent ->
            runOnUiThread {
                pendingSentRequests = sent
                updateRequestsRowSummary()
                if (currentSubMode == SubMode.REQUESTS) {
                    updateSubUnderlineTabs()
                    renderSubScreenBody()
                }
            }
        }
    }

    private fun updateRequestsRowSummary() {
        val approvedReady = pendingSentRequests.count { it.canUnlockSynthesis() }
        val total = pendingIncomingRequests.size + pendingSentRequests.size
        tvRequestsRowSub.text = when {
            total == 0 -> "No incoming or sent invitations"
            approvedReady > 0 && pendingIncomingRequests.isNotEmpty() ->
                "$approvedReady ready to unite · ${pendingIncomingRequests.size} incoming"
            approvedReady > 0 ->
                "$approvedReady approved & ready to unite (tap to continue)"
            else ->
                "${pendingIncomingRequests.size} incoming · ${pendingSentRequests.size} sent"
        }
        if (total > 0) {
            tvRequestsCountDot.text = total.toString()
            tvRequestsCountDot.visibility = View.VISIBLE
        } else {
            tvRequestsCountDot.visibility = View.GONE
        }
    }

    private fun revealWorkspaceAfterInitialLoad() {
        if (hasCompletedInitialClanLoad && scrollMainWorkspace.visibility == View.VISIBLE) return
        hasCompletedInitialClanLoad = true
        if (scrollMainWorkspace.visibility != View.VISIBLE) {
            if (animatorsEnabled()) {
                scrollMainWorkspace.alpha = 0f
                scrollMainWorkspace.visibility = View.VISIBLE
                scrollMainWorkspace.animate()
                    .alpha(1f)
                    .setDuration(180L)
                    .setInterpolator(smoothOutInterpolator)
                    .start()
            } else {
                scrollMainWorkspace.alpha = 1f
                scrollMainWorkspace.visibility = View.VISIBLE
            }
        }
    }

    private fun loadClanTrees(onLoaded: (() -> Unit)? = null) {
        if (isLoadingClanTrees) {
            onLoaded?.invoke()
            return
        }
        isLoadingClanTrees = true
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (!hasCompletedInitialClanLoad || allClanTrees.isEmpty()) {
            progressBarMerge.visibility = View.VISIBLE
        }

        firestoreHelper.getMergedClanTrees(
            userId = uid,
            onSuccess = { clanTrees ->
                isLoadingClanTrees = false
                progressBarMerge.visibility = View.GONE
                val distinct = clanTrees.distinctBy { it.id }
                allClanTrees = distinct
                if (distinct.none { it.id == activeClanId }) {
                    activeClanId = distinct.firstOrNull()?.id.orEmpty()
                }
                bindActiveWorkspaceUi(animateCounter = false)
                revealWorkspaceAfterInitialLoad()
                autoSyncCoordinator.refreshStaleClansFromCloud(distinct, firestoreHelper)
                onLoaded?.invoke()
            },
            onFailure = {
                isLoadingClanTrees = false
                progressBarMerge.visibility = View.GONE
                bindActiveWorkspaceUi(animateCounter = false)
                revealWorkspaceAfterInitialLoad()
                onLoaded?.invoke()
            }
        )
    }

    private fun resolveActiveClan(): FamilyTree? {
        if (allClanTrees.isEmpty()) return null
        return allClanTrees.firstOrNull { it.id == activeClanId } ?: allClanTrees.first()
    }

    private var hasPlayedEmptyEmblem = false

    private fun updateEmptyShareCodeButtonLabel() {
        btnEmptyShareCode.text = if (myActiveMergeCode.isNotBlank()) {
            "Share My Code · $myActiveMergeCode"
        } else {
            "Share My Code"
        }
    }

    private fun bindActiveWorkspaceUi(animateCounter: Boolean) {
        val activeClan = resolveActiveClan()
        if (activeClan == null) {
            tvSubtitle.text = "Originals stay untouched"
            tvToolsSectionLabel.text = "Workspace tools"
            updateEmptyShareCodeButtonLabel()
            val wasHidden = layoutEmptyClanState.visibility != View.VISIBLE
            layoutEmptyClanState.visibility = View.VISIBLE
            cardActiveCrestFolio.visibility = View.GONE
            layoutOpenActionDock.visibility = View.GONE
            btnOpenSynthesizeClanTree.visibility = View.GONE
            val showManage = activeRollbackSnapshot != null
            dividerBeforeManage.visibility = if (showManage) View.VISIBLE else View.GONE
            rowManageClan.visibility = if (showManage) View.VISIBLE else View.GONE
            if (wasHidden || !hasPlayedEmptyEmblem) {
                hasPlayedEmptyEmblem = true
                emptyRingEmblem.playEmptyEmbrace()
            }
            updateManageRowSummary()
            return
        }

        hasPlayedEmptyEmblem = false
        val idx = allClanTrees.indexOfFirst { it.id == activeClan.id }.coerceAtLeast(0)
        val famNames = deriveFamilyLabels(activeClan)

        tvSubtitle.text = "${allClanTrees.size} combined clans · Auto-synced"
        tvToolsSectionLabel.text = "Clan activity & care"
        layoutEmptyClanState.visibility = View.GONE
        cardActiveCrestFolio.visibility = View.VISIBLE
        layoutOpenActionDock.visibility = View.VISIBLE
        btnOpenSynthesizeClanTree.visibility = if (isViewerOnly) View.GONE else View.VISIBLE
        dividerBeforeManage.visibility = View.VISIBLE
        rowManageClan.visibility = View.VISIBLE

        tvClanSwitcherLabel.text = "Clan ${idx + 1} of ${allClanTrees.size}"
        tvActiveClanName.text = activeClan.name
        tvActiveClanFamilyCount.text = "· ${famNames.size} families"
        tvActiveBridgeSummary.text = stripLeadingEmojis(activeClan.bridgeDescription).ifBlank { "Connected family hub" }

        renderMonogramStack(famNames)
        if (animateCounter) {
            rollMemberCounter(tvActiveClanMembers, maxOf(0, activeClan.memberCount - 35), activeClan.memberCount)
            playFolioRevealAnimation()
        } else {
            tvActiveClanMembers.text = "${activeClan.memberCount} members"
        }
        updateManageRowSummary()
    }

    private fun updateManageRowSummary() {
        val clan = resolveActiveClan()
        val syncStamp = when {
            clan != null && clan.lastSyncedAt > 0L -> formatRelativeTime(clan.lastSyncedAt, "Synced")
            else -> "Live auto-sync ready"
        }
        tvManageRowSub.text = if (activeRollbackSnapshot != null) {
            "$syncStamp · Undo ready · Remove"
        } else {
            "$syncStamp · Remove clan"
        }
    }

    private fun renderMonogramStack(familyNames: List<String>) {
        layoutFamilyMonograms.removeAllViews()
        val shown = familyNames.take(4)
        val extra = (familyNames.size - shown.size).coerceAtLeast(0)
        val sizePx = dp(32)
        val overlapPx = dp(-8)

        shown.forEachIndexed { idx, fam ->
            val tv = createMonogramCircle(
                label = fam.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "F",
                sizePx = sizePx,
                leftMarginPx = if (idx == 0) 0 else overlapPx
            )
            layoutFamilyMonograms.addView(tv)
        }
        if (extra > 0) {
            layoutFamilyMonograms.addView(createMonogramCircle("+$extra", sizePx, overlapPx))
        }
    }

    private fun createMonogramCircle(label: String, sizePx: Int, leftMarginPx: Int): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_crest_ink))
            gravity = Gravity.CENTER
            background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_crest_monogram)
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                setMargins(leftMarginPx, 0, 0, 0)
            }
        }
    }

    private fun deriveFamilyLabels(clan: FamilyTree): List<String> {
        val explicit = clan.effectiveSourceNames()
        if (explicit.isNotEmpty()) return explicit
        val parsed = clan.name
            .replace("Master Clan Tree", "", ignoreCase = true)
            .replace("Clan Tree", "", ignoreCase = true)
            .replace("Clan", "", ignoreCase = true)
            .split("-", "–", "&", "+")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        return if (parsed.isNotEmpty()) parsed.distinct() else listOf("Branch A", "Branch B")
    }

    // =========================================================================
    // NATIVE ANIMATIONS (Respecting ValueAnimator.areAnimatorsEnabled())
    // =========================================================================

    private fun animatorsEnabled(): Boolean {
        return try {
            ValueAnimator.areAnimatorsEnabled()
        } catch (_: Throwable) {
            true
        }
    }

    private fun playFolioRevealAnimation() {
        if (!animatorsEnabled()) return
        cardActiveCrestFolio.animate().cancel()
        cardActiveCrestFolio.alpha = 0f
        cardActiveCrestFolio.translationY = dp(10).toFloat()
        cardActiveCrestFolio.scaleX = 0.97f
        cardActiveCrestFolio.scaleY = 0.97f
        cardActiveCrestFolio.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(340L)
            .setInterpolator(sharedAxisInterpolator)
            .start()
    }

    private fun rollMemberCounter(target: TextView, from: Int, to: Int) {
        if (!animatorsEnabled() || from >= to) {
            target.text = "$to members"
            return
        }
        ValueAnimator.ofInt(from, to).apply {
            duration = 420L
            interpolator = smoothOutInterpolator
            addUpdateListener { anim ->
                target.text = "${anim.animatedValue} members"
            }
            start()
        }
    }

    private fun startLiveSyncWhisper(label: String) {
        tvLiveSyncLabel.text = label
        tvLiveSyncLabel.setTextColor(ContextCompat.getColor(this, R.color.folio_crest_ink))
        if (!animatorsEnabled()) return
        livePulseAnimator?.cancel()
        val scaleX = ObjectAnimator.ofFloat(viewLivePulseRing, View.SCALE_X, 0.5f, 2.4f).apply {
            repeatCount = ValueAnimator.INFINITE
        }
        val scaleY = ObjectAnimator.ofFloat(viewLivePulseRing, View.SCALE_Y, 0.5f, 2.4f).apply {
            repeatCount = ValueAnimator.INFINITE
        }
        val alpha = ObjectAnimator.ofFloat(viewLivePulseRing, View.ALPHA, 0.95f, 0f).apply {
            repeatCount = ValueAnimator.INFINITE
        }
        livePulseAnimator = AnimatorSet().apply {
            duration = 800L
            interpolator = DecelerateInterpolator()
            playTogether(scaleX, scaleY, alpha)
            start()
        }
    }

    private fun stopLiveSyncWhisper(label: String) {
        livePulseAnimator?.cancel()
        livePulseAnimator = null
        viewLivePulseRing.alpha = 0f
        viewLivePulseRing.scaleX = 1f
        viewLivePulseRing.scaleY = 1f
        tvLiveSyncLabel.setTextColor(ContextCompat.getColor(this, R.color.folio_crest_sub))
        tvLiveSyncLabel.text = label
    }

    private fun playCrestSyncSweep(memberDelta: Int, sourceHint: String) {
        if (memberDelta > 0) {
            tvSyncDeltaPop.text = "+$memberDelta"
            tvSyncDeltaPop.visibility = View.VISIBLE
            tvSyncDeltaPop.alpha = 0f
            tvSyncDeltaPop.translationY = dp(6).toFloat()
            tvSyncDeltaPop.scaleX = 0.8f
            tvSyncDeltaPop.scaleY = 0.8f
            tvSyncDeltaPop.animate()
                .alpha(1f)
                .translationY(-dp(2).toFloat())
                .scaleX(1.06f)
                .scaleY(1.06f)
                .setDuration(260L)
                .setInterpolator(smoothOutInterpolator)
                .withEndAction {
                    tvSyncDeltaPop.animate()
                        .translationY(-dp(12).toFloat())
                        .alpha(0f)
                        .scaleX(0.95f)
                        .scaleY(0.95f)
                        .setStartDelay(650L)
                        .setDuration(380L)
                        .withEndAction { tvSyncDeltaPop.visibility = View.GONE }
                        .start()
                }
                .start()
        }
        if (animatorsEnabled()) {
            val width = cardActiveCrestFolio.width.toFloat().coerceAtLeast(320f)
            viewCrestShimmer.animate().cancel()
            viewCrestShimmer.alpha = 1f
            viewCrestShimmer.translationX = -width * 0.55f
            viewCrestShimmer.animate()
                .translationX(width * 1.3f)
                .setDuration(950L)
                .setInterpolator(smoothOutInterpolator)
                .withEndAction { viewCrestShimmer.alpha = 0f }
                .start()

            // Pop a monogram avatar briefly to echo the synced family
            if (layoutFamilyMonograms.childCount > 0) {
                val targetIdx = if (layoutFamilyMonograms.childCount > 1) 1 else 0
                val avatar = layoutFamilyMonograms.getChildAt(targetIdx)
                avatar?.animate()
                    ?.scaleX(1.24f)
                    ?.scaleY(1.24f)
                    ?.setDuration(240L)
                    ?.setInterpolator(springInterpolator)
                    ?.withEndAction {
                        avatar.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(280L)
                            .setInterpolator(smoothOutInterpolator)
                            .start()
                    }
                    ?.start()
            }
        }
        KinTraceAlert.sync(
            this,
            "Auto-Synced Live",
            if (sourceHint.isNotBlank()) "Updated $sourceHint (+$memberDelta)." else "Combined clan refreshed automatically."
        )
    }

    private fun triggerCelebrationOverlay(title: String, subtitle: String, leftLabel: String, rightLabel: String) {
        tvCelebrateTitle.text = title
        tvCelebrateSub.text = subtitle
        layoutCelebrationOverlay.visibility = View.VISIBLE
        layoutCelebrationOverlay.alpha = 1f
        celebrationRingsView.playUniteBurst(leftLabel, rightLabel)
        mainHandler.postDelayed({
            if (!isFinishing && !isDestroyed && layoutCelebrationOverlay.visibility == View.VISIBLE) {
                if (animatorsEnabled()) {
                    layoutCelebrationOverlay.animate()
                        .alpha(0f)
                        .setDuration(260L)
                        .withEndAction {
                            layoutCelebrationOverlay.visibility = View.GONE
                            layoutCelebrationOverlay.alpha = 1f
                        }
                        .start()
                } else {
                    layoutCelebrationOverlay.visibility = View.GONE
                }
            }
        }, 1700L)
    }

    // =========================================================================
    // FULL-SCREEN SUB-VIEWS (SHARED-AXIS DEPTH SLIDE)
    // =========================================================================

    private fun openSubScreen(mode: SubMode) {
        currentSubMode = mode
        switcherSearchWatcher?.let { etSubSearch.removeTextChangedListener(it) }
        switcherSearchWatcher = null

        tvSubTitle.text = when (mode) {
            SubMode.REQUESTS -> "Merge Requests"
            SubMode.SWITCHER -> "All Combined Clans (${allClanTrees.size})"
            SubMode.SHARE_CODE -> "Your Share Code"
            SubMode.FLOATING_BRANCHES -> "Floating Branches"
            SubMode.CONNECTED_FAMILIES -> "Connected Families"
            SubMode.MANAGE -> "Manage & Sync History"
        }

        layoutSubUnderlineTabs.visibility = if (mode == SubMode.REQUESTS) View.VISIBLE else View.GONE
        layoutSubSearchBox.visibility = if (mode == SubMode.SWITCHER) View.VISIBLE else View.GONE
        if (mode == SubMode.REQUESTS) updateSubUnderlineTabs()
        if (mode == SubMode.SWITCHER) {
            etSubSearch.setText("")
            val watcher = object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    if (currentSubMode == SubMode.SWITCHER) renderSubScreenBody()
                }
                override fun afterTextChanged(s: Editable?) {}
            }
            switcherSearchWatcher = watcher
            etSubSearch.addTextChangedListener(watcher)
        }

        renderSubScreenBody()

        if (layoutFullSubScreen.visibility != View.VISIBLE) {
            layoutFullSubScreen.visibility = View.VISIBLE
            if (animatorsEnabled()) {
                layoutFullSubScreen.animate().cancel()
                layoutMainWorkspace.animate().cancel()
                layoutFullSubScreen.translationX = resources.displayMetrics.widthPixels.toFloat()
                layoutFullSubScreen.animate()
                    .translationX(0f)
                    .setDuration(300L)
                    .setInterpolator(sharedAxisInterpolator)
                    .start()
                layoutMainWorkspace.animate()
                    .translationX(-dp(18).toFloat())
                    .scaleX(0.965f)
                    .scaleY(0.965f)
                    .alpha(0.45f)
                    .setDuration(300L)
                    .setInterpolator(sharedAxisInterpolator)
                    .start()
            }
        }
    }

    private fun closeSubScreen() {
        currentSubMode = null
        if (!animatorsEnabled()) {
            layoutFullSubScreen.visibility = View.GONE
            layoutMainWorkspace.translationX = 0f
            layoutMainWorkspace.scaleX = 1f
            layoutMainWorkspace.scaleY = 1f
            layoutMainWorkspace.alpha = 1f
            return
        }
        val screenW = resources.displayMetrics.widthPixels.toFloat()
        layoutFullSubScreen.animate().cancel()
        layoutMainWorkspace.animate().cancel()
        layoutFullSubScreen.animate()
            .translationX(screenW)
            .setDuration(280L)
            .setInterpolator(sharedAxisInterpolator)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    layoutFullSubScreen.animate().setListener(null)
                    layoutFullSubScreen.visibility = View.GONE
                    layoutFullSubScreen.translationX = 0f
                }
            })
            .start()
        layoutMainWorkspace.animate()
            .translationX(0f)
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(280L)
            .setInterpolator(sharedAxisInterpolator)
            .start()
    }

    private fun updateSubUnderlineTabs() {
        tvSubTab1.text = "Incoming (${pendingIncomingRequests.size})"
        tvSubTab2.text = "Sent (${pendingSentRequests.size})"
        val activeColor = ContextCompat.getColor(this, R.color.folio_accent)
        val idleColor = ContextCompat.getColor(this, R.color.folio_ink_secondary)
        tvSubTab1.setTextColor(if (subRequestTab == 0) activeColor else idleColor)
        tvSubTab2.setTextColor(if (subRequestTab == 1) activeColor else idleColor)
        indicatorSubTab1.visibility = if (subRequestTab == 0) View.VISIBLE else View.INVISIBLE
        indicatorSubTab2.visibility = if (subRequestTab == 1) View.VISIBLE else View.INVISIBLE
    }

    private fun renderSubScreenBody() {
        subScreenBodyContainer.removeAllViews()
        when (currentSubMode) {
            SubMode.REQUESTS -> renderRequestsSubScreen()
            SubMode.SWITCHER -> renderSwitcherSubScreen()
            SubMode.SHARE_CODE -> renderShareCodeSubScreen()
            SubMode.FLOATING_BRANCHES -> renderFloatingBranchesSubScreen()
            SubMode.CONNECTED_FAMILIES -> renderConnectedFamiliesSubScreen()
            SubMode.MANAGE -> renderManageSubScreen()
            null -> Unit
        }
    }

    private fun renderRequestsSubScreen() {
        if (subRequestTab == 0) {
            if (pendingIncomingRequests.isEmpty()) {
                subScreenBodyContainer.addView(
                    createSurfaceCard(
                        "No incoming merge requests",
                        "When a relative uses your 6-character Share Code to connect trees, their request appears here for your approval."
                    )
                )
                return
            }
            for (req in pendingIncomingRequests) {
                val card = createSurfaceCard(
                    title = req.requesterTreeName.ifBlank { "Family Tree" },
                    subtitle = "From ${req.requesterOwnerName.ifBlank { "Owner" }} · Wants to connect with ${req.targetTreeName.ifBlank { "your tree" }}"
                )
                val btnRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(10) }
                }
                val btnApprove = createActionButton("Approve", primary = true) {
                    respondToIncomingRequest(req, approve = true)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) }
                }
                val btnDecline = createActionButton("Decline", primary = false) {
                    respondToIncomingRequest(req, approve = false)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
                }
                btnRow.addView(btnApprove)
                btnRow.addView(btnDecline)
                card.addView(btnRow)
                subScreenBodyContainer.addView(card)
            }
        } else {
            if (pendingSentRequests.isEmpty()) {
                subScreenBodyContainer.addView(
                    createSurfaceCard(
                        "No sent merge requests",
                        "Requests you send using a relative's 6-character Share Code will appear here — including approved invitations ready for Step 2 and declined requests you can resend."
                    )
                )
                return
            }
            for (req in pendingSentRequests) {
                val isApproved = req.canUnlockSynthesis()
                val isDeclined = req.status == ClanMergeRequest.STATUS_REJECTED
                val targetName = req.targetTreeName.ifBlank { "External Family Tree" }
                val ownerName = req.targetOwnerName.ifBlank { "the tree owner" }

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = ContextCompat.getDrawable(
                        this@MergeBranchesActivity,
                        when {
                            isApproved -> R.drawable.bg_merge_card_approved
                            isDeclined -> R.drawable.bg_merge_card_declined
                            else -> R.drawable.bg_folio_surface
                        }
                    )
                    elevation = dp(4).toFloat()
                    setPadding(dp(16), dp(14), dp(16), dp(14))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(12) }
                    if (isApproved) {
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            launchApprovedRequestDirectlyToStep2(req.id, preloadedReq = req)
                        }
                    }
                }
                applyWarmShadow(card, accentShadow = false)

                // Top meta row: status pill + Code
                val metaRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                }
                val statusPill = TextView(this).apply {
                    text = when {
                        isApproved -> "✓ APPROVED · READY"
                        isDeclined -> "✕ DECLINED"
                        else -> "⏳ PENDING"
                    }
                    textSize = 9.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(
                        ContextCompat.getColor(
                            this@MergeBranchesActivity,
                            when {
                                isApproved -> R.color.folio_ok_ink
                                isDeclined -> R.color.folio_danger
                                else -> R.color.folio_warn_ink
                            }
                        )
                    )
                    background = ContextCompat.getDrawable(
                        this@MergeBranchesActivity,
                        when {
                            isApproved -> R.drawable.bg_merge_pill_ok
                            isDeclined -> R.drawable.bg_merge_pill_danger
                            else -> R.drawable.bg_merge_pill_warn
                        }
                    )
                    setPadding(dp(9), dp(3), dp(9), dp(3))
                }
                val tvCode = TextView(this).apply {
                    text = if (req.code.isNotBlank()) "Code ${req.code}" else ""
                    textSize = 10.5f
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_muted))
                    gravity = Gravity.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                metaRow.addView(statusPill)
                metaRow.addView(tvCode)
                card.addView(metaRow)

                card.addView(TextView(this).apply {
                    text = targetName
                    textSize = 15f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
                })
                card.addView(TextView(this).apply {
                    text = when {
                        isApproved -> "$ownerName approved your request! No need to re-type the code — continue right where you left off."
                        isDeclined -> "The owner declined this invitation. You can resend the request or enter another Share Code."
                        else -> "Waiting for $ownerName to review your ${req.requesterTreeName} invitation."
                    }
                    textSize = 12f
                    setLineSpacing(dp(3).toFloat(), 1f)
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_secondary))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(4) }
                })

                when {
                    isApproved -> {
                        val btnContinue = createActionButton("Set Bridge & Unite ▸", primary = true) {
                            launchApprovedRequestDirectlyToStep2(req.id, preloadedReq = req)
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                dp(42)
                            ).apply { topMargin = dp(10) }
                        }
                        card.addView(btnContinue)
                    }
                    isDeclined -> {
                        val btnRow = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(10) }
                        }
                        val btnResend = createActionButton("Send Request Again", primary = true) {
                            firestoreHelper.resendDeclinedClanMergeRequest(
                                previousRequest = req,
                                onSuccess = {
                                    runOnUiThread {
                                        KinTraceAlert.mergeUpdate(
                                            context = this,
                                            title = "Request Sent Again",
                                            message = "A fresh merge request was sent to $targetName. You will be notified as soon as they respond."
                                        )
                                    }
                                },
                                onCodeRotatedFallback = { reason ->
                                    runOnUiThread {
                                        KinTraceAlert.warning(this, "New Share Code Needed", reason)
                                        closeSubScreen()
                                        showCombineWizard(appendTargetClan = null, startOnShareCodeTab = true)
                                    }
                                },
                                onFailure = { err ->
                                    runOnUiThread { KinTraceAlert.show(this, "Could not resend: ${err.message}") }
                                }
                            )
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) }
                        }
                        val btnTryCode = createActionButton("Try Another Code", primary = false) {
                            closeSubScreen()
                            if (isViewerOnly) showViewerGuard("Combine Family Trees")
                            else showCombineWizard(appendTargetClan = null, startOnShareCodeTab = true)
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
                        }
                        btnRow.addView(btnResend)
                        btnRow.addView(btnTryCode)
                        card.addView(btnRow)
                    }
                    else -> {
                        val btnCancel = createActionButton("Cancel Invitation", primary = false) {
                            firestoreHelper.updateClanMergeRequestStatus(
                                requestId = req.id,
                                newStatus = ClanMergeRequest.STATUS_CANCELLED,
                                onSuccess = {
                                    runOnUiThread {
                                        KinTraceAlert.show(this, "Merge invitation cancelled.")
                                    }
                                },
                                onFailure = { err ->
                                    runOnUiThread { KinTraceAlert.show(this, "Could not cancel: ${err.message}") }
                                }
                            )
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                dp(40)
                            ).apply { topMargin = dp(10) }
                        }
                        card.addView(btnCancel)
                    }
                }
                subScreenBodyContainer.addView(card)
            }
        }
    }

    private fun respondToIncomingRequest(request: ClanMergeRequest, approve: Boolean) {
        val nextStatus = if (approve) ClanMergeRequest.STATUS_APPROVED else ClanMergeRequest.STATUS_REJECTED
        firestoreHelper.updateClanMergeRequestStatus(
            requestId = request.id,
            newStatus = nextStatus,
            onSuccess = {
                runOnUiThread {
                    if (approve) {
                        closeSubScreen()
                        triggerCelebrationOverlay(
                            title = "Request Approved",
                            subtitle = "${request.requesterTreeName} can now connect with ${request.targetTreeName}.",
                            leftLabel = request.targetTreeName.split(" ").firstOrNull() ?: "Yours",
                            rightLabel = request.requesterTreeName.split(" ").firstOrNull() ?: "Partner"
                        )
                    } else {
                        KinTraceAlert.show(this, "Merge request declined.")
                    }
                }
            },
            onFailure = { err ->
                runOnUiThread { KinTraceAlert.show(this, "Update failed: ${err.message}") }
            }
        )
    }

    private fun renderSwitcherSubScreen() {
        val q = etSubSearch.text.toString().trim().lowercase()
        val matches = allClanTrees.filter { clan ->
            q.isEmpty() || clan.name.lowercase().contains(q) ||
                deriveFamilyLabels(clan).any { it.lowercase().contains(q) }
        }
        if (matches.isEmpty()) {
            subScreenBodyContainer.addView(
                createSurfaceCard("No matching combined clans", "Try a different family name or create a new combination.")
            )
            return
        }

        val groupBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_folio_surface)
            elevation = dp(5).toFloat()
        }
        applyWarmShadow(groupBox, accentShadow = false)

        val activeId = resolveActiveClan()?.id
        matches.forEachIndexed { idx, clan ->
            val fams = deriveFamilyLabels(clan)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    activeClanId = clan.id
                    closeSubScreen()
                    bindActiveWorkspaceUi(animateCounter = true)
                    KinTraceAlert.show(this@MergeBranchesActivity, "Switched to ${clan.name}")
                }
            }
            val mono = TextView(this).apply {
                text = clan.name.firstOrNull()?.uppercaseChar()?.toString() ?: "C"
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_accent))
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_folio_tonal_chip)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(13)
                }
            }
            col.addView(TextView(this).apply {
                text = clan.name
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
            })
            val syncText = if (clan.lastSyncedAt > 0L) formatRelativeTime(clan.lastSyncedAt, "Synced") else "Ready"
            col.addView(TextView(this).apply {
                text = "${clan.memberCount} members · ${fams.size} families · $syncText"
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_secondary))
            })

            row.addView(mono)
            row.addView(col)
            if (clan.id == activeId) {
                row.addView(TextView(this).apply {
                    text = "Active"
                    textSize = 10.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_accent_ink))
                    background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_folio_fab)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                })
            }
            groupBox.addView(row)
            if (idx < matches.lastIndex) groupBox.addView(createHairlineDivider())
        }
        subScreenBodyContainer.addView(groupBox)
    }

    private fun renderShareCodeSubScreen() {
        val codeToShow = myActiveMergeCode.ifBlank { "......" }.padEnd(6, '.').take(6)
        val treeLabel = TreePreferences.getActiveTreeName(this).ifBlank { "your personal tree" }
        val jetBrainsMono = ResourcesCompat.getFont(this, R.font.font_mono_jetbrains) ?: Typeface.MONOSPACE

        val ticketCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_folio_surface)
            elevation = dp(5).toFloat()
            clipChildren = false
            clipToPadding = false
            setPadding(dp(20), dp(24), dp(20), dp(22))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        applyWarmShadow(ticketCard, accentShadow = false)

        ticketCard.addView(TextView(this).apply {
            text = "Give this 6-character code to a relative or in-law so they can request to combine with $treeLabel."
            textSize = 12.5f
            setLineSpacing(dp(3).toFloat(), 1f)
            gravity = Gravity.CENTER
            maxWidth = dp(276)
            setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_secondary))
        })

        tileViews.clear()
        val tileRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(18)
                bottomMargin = dp(18)
            }
        }
        codeToShow.forEachIndexed { idx, ch ->
            val tile = TextView(this).apply {
                text = ch.toString()
                textSize = 22f
                typeface = Typeface.create(jetBrainsMono, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_accent))
                background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_code_ceramic_tile)
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(54)).apply {
                    if (idx > 0) marginStart = dp(7)
                }
            }
            tileViews.add(tile)
            tileRow.addView(tile)
        }
        ticketCard.addView(tileRow)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        lateinit var copyButton: TextView
        copyButton = createActionButton("Copy Code", primary = true) {
            if (myActiveMergeCode.isBlank()) {
                KinTraceAlert.show(this, "Preparing your Share Code, please wait.")
            } else {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("KinTrace Share Code", myActiveMergeCode))
                playShareCodeWave()
                copyButton.text = "Copied"
                mainHandler.postDelayed({
                    if (!isFinishing && !isDestroyed && copyButton.isAttachedToWindow) {
                        copyButton.text = "Copy Code"
                    }
                }, 1300L)
                KinTraceAlert.clipboard(this, "Share Code Copied", "$myActiveMergeCode is ready to paste to relatives.")
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(10) }
        }
        btnRow.addView(copyButton)
        btnRow.addView(createActionButton("New Code", primary = false) {
            confirmRegenerateMergeCode()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
        })
        ticketCard.addView(btnRow)
        subScreenBodyContainer.addView(ticketCard)

        subScreenBodyContainer.addView(
            createSurfaceCard(
                "Your original tree stays private",
                "Nothing is ever merged without your approval first. Once connected, edits sync automatically into your Combined Clan."
            )
        )
    }

    private fun playShareCodeWave(singleTile: TextView? = null) {
        if (!animatorsEnabled()) return
        val targets = if (singleTile != null) listOf(singleTile) else tileViews.toList()
        val accentInk = ContextCompat.getColor(this, R.color.folio_accent_ink)
        val accentColor = ContextCompat.getColor(this, R.color.folio_accent)

        targets.forEachIndexed { idx, tile ->
            tile.animate().cancel()
            mainHandler.postDelayed({
                if (isFinishing || isDestroyed || !tile.isAttachedToWindow) return@postDelayed
                tile.background = ContextCompat.getDrawable(this, R.drawable.bg_code_ceramic_tile_active)
                tile.setTextColor(accentInk)
                tile.animate()
                    .translationY(-dp(9).toFloat())
                    .scaleX(1.1f)
                    .scaleY(1.1f)
                    .setDuration(190L)
                    .setInterpolator(springInterpolator)
                    .withEndAction {
                        tile.background = ContextCompat.getDrawable(this, R.drawable.bg_code_ceramic_tile)
                        tile.setTextColor(accentColor)
                        tile.animate()
                            .translationY(0f)
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(230L)
                            .setInterpolator(smoothOutInterpolator)
                            .start()
                    }
                    .start()
            }, idx * 48L)
        }
    }

    private fun playShareCodeScramble(finalCode: String) {
        val normalized = finalCode.padEnd(6, '.').take(6)
        if (!animatorsEnabled() || tileViews.size < 6) {
            if (currentSubMode == SubMode.SHARE_CODE) renderSubScreenBody()
            return
        }
        val charset = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        tileViews.forEachIndexed { idx, tile ->
            val maxTicks = 5 + idx * 2
            var tick = 0
            val runner = object : Runnable {
                override fun run() {
                    if (isFinishing || isDestroyed || !tile.isAttachedToWindow) return
                    tick++
                    if (tick < maxTicks) {
                        tile.text = charset[(Math.random() * charset.length).toInt()].toString()
                        mainHandler.postDelayed(this, 36L)
                    } else {
                        tile.text = normalized[idx].toString()
                        playShareCodeWave(singleTile = tile)
                    }
                }
            }
            mainHandler.post(runner)
        }
    }

    private fun confirmRegenerateMergeCode() {
        if (isViewerOnly) {
            showViewerGuard("Regenerate Share Code")
            return
        }
        KinTraceModalDialog.Builder(this)
            .setTitle("Generate a New Share Code?")
            .setMessage("Your old Share Code ($myActiveMergeCode) will stop working. Relatives wanting to connect will use the new code.")
            .setPositiveButton("Generate New") { _, _ ->
                val uid = authHelper.getCurrentUserId().orEmpty()
                val uName = authHelper.getCurrentUser()?.displayName ?: "Owner"
                val tName = TreePreferences.getActiveTreeName(this).ifBlank { "Family Tree" }
                firestoreHelper.regenerateTreeMergeInviteCode(
                    treeId = activeTreeId,
                    treeName = tName,
                    ownerId = uid,
                    ownerName = uName,
                    onSuccess = { newCode ->
                        runOnUiThread {
                            myActiveMergeCode = newCode
                            updateEmptyShareCodeButtonLabel()
                            if (currentSubMode == SubMode.SHARE_CODE) {
                                playShareCodeScramble(newCode)
                            }
                            KinTraceAlert.clipboard(this, "New Share Code Ready", "Your updated code is $newCode.")
                        }
                    },
                    onFailure = {
                        runOnUiThread { KinTraceAlert.show(this, "Could not generate a new Share Code.") }
                    }
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderFloatingBranchesSubScreen() {
        if (activeTreeId.isBlank()) {
            subScreenBodyContainer.addView(
                createSurfaceCard("No active personal tree", "Select a personal family tree from Home to scan for floating branches.")
            )
            return
        }
        if (floatingClusters.isEmpty()) {
            subScreenBodyContainer.addView(
                createSurfaceCard(
                    "All relatives connected",
                    "Every member recorded inside your active personal tree is already connected to your main branch."
                )
            )
            if (currentTreePersons.size >= 2) {
                val btnManual = createActionButton("Link Any Two Members Manually", primary = false) {
                    if (isViewerOnly) showViewerGuard("Connect Disconnected Branches")
                    else showConnectBranchesDialog(preselectedAnchor = null)
                }
                subScreenBodyContainer.addView(btnManual)
            }
            return
        }

        subScreenBodyContainer.addView(
            createSurfaceCard(
                "${floatingClusters.size} Floating Group(s) Found",
                "These relatives inside your personal tree aren't attached to your main family branch yet. Tap a group to reconnect it."
            )
        )

        for (cluster in floatingClusters) {
            val card = createSurfaceCard(
                title = cluster.summaryTitle,
                subtitle = "${cluster.members.size} member(s) separated from your main tree."
            )
            val btnConnect = createActionButton("Connect to Main Tree", primary = true) {
                if (isViewerOnly) showViewerGuard("Connect Disconnected Branches")
                else showConnectBranchesDialog(preselectedAnchor = cluster.anchorPerson)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(42)
                ).apply { topMargin = dp(10) }
            }
            card.addView(btnConnect)
            subScreenBodyContainer.addView(card)
        }
    }

    private fun renderConnectedFamiliesSubScreen() {
        val clan = resolveActiveClan() ?: return
        val famNames = deriveFamilyLabels(clan)
        val groupBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_folio_surface)
            elevation = dp(5).toFloat()
        }
        applyWarmShadow(groupBox, accentShadow = false)
        famNames.forEachIndexed { idx, fam ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            row.addView(TextView(this).apply {
                text = fam.firstOrNull()?.uppercaseChar()?.toString() ?: "F"
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_accent))
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_folio_tonal_chip)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            })
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(13)
                }
            }
            col.addView(TextView(this).apply {
                text = if (fam.contains("Family", ignoreCase = true)) fam else "$fam Family"
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
            })
            col.addView(TextView(this).apply {
                text = "Live Auto-Sync enabled"
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_secondary))
            })
            row.addView(col)
            groupBox.addView(row)
            if (idx < famNames.lastIndex) groupBox.addView(createHairlineDivider())
        }
        subScreenBodyContainer.addView(groupBox)
    }

    private fun renderManageSubScreen() {
        val clan = resolveActiveClan()
        if (clan != null) {
            val statusSub = buildString {
                if (clan.lastSyncedAt > 0L) append(formatRelativeTime(clan.lastSyncedAt, "Last auto-synced"))
                else append("Live Auto-Sync is active")
                append(". Any change in a connected personal tree updates this clan automatically while originals stay protected.")
            }
            subScreenBodyContainer.addView(createSurfaceCard(clan.name, statusSub))

            if (clan.bridgeHistory.isNotEmpty()) {
                val cleanHistory = clan.bridgeHistory.joinToString("\n") { stripLeadingEmojis(it) }
                subScreenBodyContainer.addView(createSurfaceCard("Connected Bridges", cleanHistory))
            }
        }

        activeRollbackSnapshot?.let { snapshot ->
            val card = createSurfaceCard(
                title = snapshot.titleSummary.ifBlank { "Recent Merge Snapshot Ready" },
                subtitle = "1-tap Undo safely restores the previous state without touching your original personal trees."
            )
            val btnUndo = createActionButton("Undo Last Merge", primary = false) {
                if (isViewerOnly) showViewerGuard("Undo Merge")
                else confirmAndExecuteMergeRollback(snapshot)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(42)
                ).apply { topMargin = dp(10) }
            }
            card.addView(btnUndo)
            subScreenBodyContainer.addView(card)
        }

        if (clan != null) {
            val btnDelete = TextView(this).apply {
                text = "Remove Combined Clan"
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_danger))
                background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_folio_button_danger_soft)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(44)
                ).apply { topMargin = dp(6) }
                setOnClickListener {
                    if (isViewerOnly) showViewerGuard("Remove Combined Clan")
                    else confirmDeleteClanTree(clan)
                }
            }
            subScreenBodyContainer.addView(btnDelete)
        }
    }

    private fun confirmAndExecuteMergeRollback(snapshot: MergeRollbackSnapshot) {
        val summary = when (snapshot.snapshotType) {
            MergeRollbackSnapshot.TYPE_CLAN_APPEND ->
                "Restore '${snapshot.synthesizedMasterTreeName}' back to before '${snapshot.sourceTree2Name}' was added? Original personal trees stay 100% untouched."
            MergeRollbackSnapshot.TYPE_CLAN_SYNTHESIS ->
                "Remove '${snapshot.synthesizedMasterTreeName}' and dismantle this combined copy? Your original source trees stay 100% untouched."
            else ->
                "Restore both family members back to their previous relationship links (${snapshot.bridgeDescription})?"
        }

        KinTraceModalDialog.Builder(this)
            .setTitle("Undo Last Merge?")
            .setMessage(summary)
            .setPositiveButton("Restore State") { _, _ ->
                firestoreHelper.executeMergeRollback(
                    snapshot = snapshot,
                    context = this,
                    onSuccess = {
                        runOnUiThread {
                            activeRollbackSnapshot = null
                            closeSubScreen()
                            KinTraceAlert.restore(this, "Restored Safely", "Pre-merge state restored across all screens.")
                            loadClanTrees()
                            loadPersonalTreesAndMembers()
                        }
                    },
                    onFailure = { err ->
                        runOnUiThread { KinTraceAlert.show(this, "Could not undo: ${err.message}") }
                    }
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDeleteClanTree(clan: FamilyTree) {
        KinTraceModalDialog.Builder(this)
            .setTitle("Remove Combined Clan?")
            .setMessage("Remove '${clan.name}' from Merged Clan Space? Both original personal trees remain 100% safe and untouched.")
            .setPositiveButton("Remove Clan") { _, _ ->
                progressBarMerge.visibility = View.VISIBLE
                firestoreHelper.deleteTree(
                    treeId = clan.id,
                    context = this,
                    onSuccess = {
                        runOnUiThread {
                            progressBarMerge.visibility = View.GONE
                            if (activeClanId == clan.id) activeClanId = ""
                            if (activeRollbackSnapshot?.synthesizedMasterTreeId == clan.id) {
                                activeRollbackSnapshot = null
                            }
                            closeSubScreen()
                            KinTraceAlert.show(this, "Removed ${clan.name} — original trees untouched.")
                            loadClanTrees()
                        }
                    },
                    onFailure = { err ->
                        runOnUiThread {
                            progressBarMerge.visibility = View.GONE
                            KinTraceAlert.show(this, "Failed to remove clan: ${err.message}")
                        }
                    }
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // =========================================================================
    // FULL-SCREEN 3-STEP COMBINE / + ADD FAMILY WIZARD
    // =========================================================================

    private fun showCombineWizard(
        appendTargetClan: FamilyTree?,
        startOnShareCodeTab: Boolean = false,
        preloadedApprovedRequest: ClanMergeRequest? = null,
        preloadedTreeA: FamilyTree? = null,
        preloadedTreeB: FamilyTree? = null
    ) {
        val isAppendMode = appendTargetClan != null
        val startedAtStep2FromApproval = preloadedApprovedRequest != null && preloadedTreeA != null && preloadedTreeB != null
        val wizardDialog = AppCompatDialog(this, R.style.Theme_BTProject2)
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_synthesize_clan_tree, null)
        wizardDialog.setContentView(view)
        wizardDialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        applySafeEdgeInsets(view)

        val tvTitle = view.findViewById<TextView>(R.id.tvWizardTitle)
        val tvSub = view.findViewById<TextView>(R.id.tvWizardSubtitle)
        val stepPills = listOf(
            view.findViewById<TextView>(R.id.tvWizStep1Pill),
            view.findViewById<TextView>(R.id.tvWizStep2Pill),
            view.findViewById<TextView>(R.id.tvWizStep3Pill)
        )
        val stepContainers = listOf(
            view.findViewById<View>(R.id.layoutStep1PickFamily),
            view.findViewById<View>(R.id.layoutStep2Bridge),
            view.findViewById<View>(R.id.layoutStep3Confirm)
        )
        val btnWizardBack = view.findViewById<TextView>(R.id.btnWizardBack)
        val btnWizardNext = view.findViewById<TextView>(R.id.btnWizardNext)

        val cardSourceAPicker = view.findViewById<View>(R.id.cardSourceAPicker)
        val spinnerSourceTreeA = view.findViewById<Spinner>(R.id.spinnerSourceTreeA)
        val tabSourceMine = view.findViewById<View>(R.id.tabSourceMine)
        val tabSourceCode = view.findViewById<View>(R.id.tabSourceCode)
        val tvTabSourceMine = view.findViewById<TextView>(R.id.tvTabSourceMine)
        val tvTabSourceCode = view.findViewById<TextView>(R.id.tvTabSourceCode)
        val indicatorSourceMine = view.findViewById<View>(R.id.indicatorSourceMine)
        val indicatorSourceCode = view.findViewById<View>(R.id.indicatorSourceCode)
        val layoutSourceMinePanel = view.findViewById<View>(R.id.layoutSourceMinePanel)
        val layoutSourceCodePanel = view.findViewById<View>(R.id.layoutSourceCodePanel)
        val personalSourceCardsContainer = view.findViewById<LinearLayout>(R.id.personalSourceCardsContainer)
        val tvSourceMineHint = view.findViewById<TextView>(R.id.tvSourceMineHint)

        val layoutDuplicateGuardCard = view.findViewById<View>(R.id.layoutDuplicateGuardCard)
        val tvDuplicateGuardMsg = view.findViewById<TextView>(R.id.tvDuplicateGuardMsg)
        val btnOpenExistingDuplicate = view.findViewById<View>(R.id.btnOpenExistingDuplicate)

        val etInviteCode = view.findViewById<EditText>(R.id.etTree2InviteCode)
        val btnLookupInviteCode = view.findViewById<TextView>(R.id.btnLookupInviteCode)
        val tvInviteCodeResult = view.findViewById<TextView>(R.id.tvInviteCodeResult)
        val layoutMergeRequestApproval = view.findViewById<View>(R.id.layoutMergeRequestApproval)
        val tvMergeRequestStatus = view.findViewById<TextView>(R.id.tvMergeRequestStatus)
        val btnSendMergeRequest = view.findViewById<TextView>(R.id.btnSendMergeRequest)
        val btnCancelMergeRequest = view.findViewById<TextView>(R.id.btnCancelMergeRequest)

        val cardAutoSharedRelativeBanner = view.findViewById<View>(R.id.cardAutoSharedRelativeBanner)
        val tvAutoSharedBadge = view.findViewById<TextView>(R.id.tvAutoSharedBadge)
        val tvAutoSharedTitle = view.findViewById<TextView>(R.id.tvAutoSharedTitle)
        val tvAutoSharedSubtitle = view.findViewById<TextView>(R.id.tvAutoSharedSubtitle)
        val btnApplyAutoSharedBridge = view.findViewById<TextView>(R.id.btnApplyAutoSharedBridge)
        val layoutSmartMatchSuggestions = view.findViewById<LinearLayout>(R.id.layoutSmartMatchSuggestions)
        val rgBridgeMode = view.findViewById<RadioGroup>(R.id.rgBridgeMode)
        val rbBridgeSpouse = view.findViewById<RadioButton>(R.id.rbBridgeSpouse)
        val rbBridgeParentChild = view.findViewById<RadioButton>(R.id.rbBridgeParentChild)
        val rbBridgeSharedAncestor = view.findViewById<RadioButton>(R.id.rbBridgeSharedAncestor)
        val layoutParentKindToggle = view.findViewById<View>(R.id.layoutParentKindToggle)
        val btnParentKindBio = view.findViewById<TextView>(R.id.btnParentKindBio)
        val btnParentKindAdoptive = view.findViewById<TextView>(R.id.btnParentKindAdoptive)
        val btnSwapParentDirection = view.findViewById<TextView>(R.id.btnSwapParentDirection)
        val tvLabelAnchorA = view.findViewById<TextView>(R.id.tvLabelAnchorA)
        val tvAnchorAEligibleBadge = view.findViewById<TextView>(R.id.tvAnchorAEligibleBadge)
        val tvSelectedAnchorA = view.findViewById<TextView>(R.id.tvSelectedAnchorA)
        val tvChangeAnchorA = view.findViewById<TextView>(R.id.tvChangeAnchorA)
        val tvLabelAnchorB = view.findViewById<TextView>(R.id.tvLabelAnchorB)
        val tvAnchorBEligibleBadge = view.findViewById<TextView>(R.id.tvAnchorBEligibleBadge)
        val tvSelectedAnchorB = view.findViewById<TextView>(R.id.tvSelectedAnchorB)
        val tvChangeAnchorB = view.findViewById<TextView>(R.id.tvChangeAnchorB)
        val cardPickAnchorA = view.findViewById<View>(R.id.cardPickAnchorA)
        val cardPickAnchorB = view.findViewById<View>(R.id.cardPickAnchorB)
        val layoutSpouseMatchCard = view.findViewById<LinearLayout>(R.id.layoutSpouseMatchCard)
        val tvSpouseMatchTitle = view.findViewById<TextView>(R.id.tvSpouseMatchTitle)
        val tvSpouseMatchBadge = view.findViewById<TextView>(R.id.tvSpouseMatchBadge)
        val tvSpouseMatchSummary = view.findViewById<TextView>(R.id.tvSpouseMatchSummary)
        val layoutSpouseDiffRows = view.findViewById<LinearLayout>(R.id.layoutSpouseDiffRows)
        val layoutSpouseMatchActions = view.findViewById<LinearLayout>(R.id.layoutSpouseMatchActions)
        val btnSpouseEditCopy = view.findViewById<TextView>(R.id.btnSpouseEditCopy)
        val btnSpouseCreateAction = view.findViewById<TextView>(R.id.btnSpouseCreateAction)
        val layoutSharedRelativeMatchCard = view.findViewById<LinearLayout>(R.id.layoutSharedRelativeMatchCard)
        val tvSharedMatchTitle = view.findViewById<TextView>(R.id.tvSharedMatchTitle)
        val tvSharedMatchBadge = view.findViewById<TextView>(R.id.tvSharedMatchBadge)
        val tvSharedMatchSummary = view.findViewById<TextView>(R.id.tvSharedMatchSummary)
        val layoutSharedDiffRows = view.findViewById<LinearLayout>(R.id.layoutSharedDiffRows)
        val layoutSharedPrimaryToggle = view.findViewById<View>(R.id.layoutSharedPrimaryToggle)
        val btnSharedPrimaryA = view.findViewById<TextView>(R.id.btnSharedPrimaryA)
        val btnSharedPrimaryB = view.findViewById<TextView>(R.id.btnSharedPrimaryB)
        val cbSharedReviewConfirm = view.findViewById<CheckBox>(R.id.cbSharedReviewConfirm)
        val tvSharedFoldHeader = view.findViewById<TextView>(R.id.tvSharedFoldHeader)
        val layoutSharedFoldRows = view.findViewById<LinearLayout>(R.id.layoutSharedFoldRows)
        val tvStep2GuideBanner = view.findViewById<TextView>(R.id.tvStep2GuideBanner)
        val guardClanSynthesis = view.findViewById<LiveFieldGuardView>(R.id.guardClanSynthesis)

        val cardMasterNameBox = view.findViewById<View>(R.id.cardMasterNameBox)
        val etMasterTreeName = view.findViewById<EditText>(R.id.etMasterTreeName)
        val tvPreviewVerifiedPill = view.findViewById<TextView>(R.id.tvPreviewVerifiedPill)
        val layoutPreviewStandard = view.findViewById<View>(R.id.layoutPreviewStandard)
        val tvPreviewRoleA = view.findViewById<TextView>(R.id.tvPreviewRoleA)
        val tvPreviewNodeA = view.findViewById<TextView>(R.id.tvPreviewNodeA)
        val tvPreviewTreeA = view.findViewById<TextView>(R.id.tvPreviewTreeA)
        val tvPreviewBridgeBadge = view.findViewById<TextView>(R.id.tvPreviewBridgeBadge)
        val tvPreviewRoleB = view.findViewById<TextView>(R.id.tvPreviewRoleB)
        val tvPreviewNodeB = view.findViewById<TextView>(R.id.tvPreviewNodeB)
        val tvPreviewTreeB = view.findViewById<TextView>(R.id.tvPreviewTreeB)
        val layoutPreviewCoParents = view.findViewById<View>(R.id.layoutPreviewCoParents)
        val tvCoParentLeftRole = view.findViewById<TextView>(R.id.tvCoParentLeftRole)
        val tvCoParentLeftName = view.findViewById<TextView>(R.id.tvCoParentLeftName)
        val tvCoParentLeftTree = view.findViewById<TextView>(R.id.tvCoParentLeftTree)
        val tvCoParentMiddleBadge = view.findViewById<TextView>(R.id.tvCoParentMiddleBadge)
        val tvCoParentRightRole = view.findViewById<TextView>(R.id.tvCoParentRightRole)
        val tvCoParentRightName = view.findViewById<TextView>(R.id.tvCoParentRightName)
        val tvCoParentRightTree = view.findViewById<TextView>(R.id.tvCoParentRightTree)
        val tvCoParentChildName = view.findViewById<TextView>(R.id.tvCoParentChildName)
        val tvCoParentChildTree = view.findViewById<TextView>(R.id.tvCoParentChildTree)
        val layoutSharedPreviewResultCard = view.findViewById<View>(R.id.layoutSharedPreviewResultCard)
        val tvSharedPreviewResultName = view.findViewById<TextView>(R.id.tvSharedPreviewResultName)
        val tvSharedPreviewResultMeta = view.findViewById<TextView>(R.id.tvSharedPreviewResultMeta)
        val layoutSharedPreviewFoldRows = view.findViewById<LinearLayout>(R.id.layoutSharedPreviewFoldRows)
        val tvPreviewCounts = view.findViewById<TextView>(R.id.tvPreviewCounts)
        val tvPreviewExtraNote = view.findViewById<TextView>(R.id.tvPreviewExtraNote)
        val progressBarSynthesis = view.findViewById<ProgressBar>(R.id.progressBarSynthesis)

        tvTitle.text = if (isAppendMode) "Add Family to Hub" else "Combine Family Trees"
        tvSub.text = when {
            startedAtStep2FromApproval -> "Approved (No Expiry) · ${preloadedTreeA!!.name} ↔ ${preloadedTreeB!!.name}"
            isAppendMode -> "Growing ${appendTargetClan!!.name}"
            else -> "Originals stay 100% untouched"
        }
        cardMasterNameBox.visibility = if (isAppendMode) View.GONE else View.VISIBLE

        val bridgeValidator = MergeBridgeValidator(MarriageValidationEngine(minimumSpouseAge = 18))
        val wizardComputeExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
        val wizardComputeGen = java.util.concurrent.atomic.AtomicInteger(0)
        var latestPartA = MergeBridgeValidator.BridgeCandidatePartition(emptyList(), emptyList(), emptyList())
        var latestPartB = MergeBridgeValidator.BridgeCandidatePartition(emptyList(), emptyList(), emptyList())
        var latestPartGen = -1
        var latestSuggestionsKey = ""
        var cachedSuggestions: List<ClanBridgeMatcher.BridgeSuggestion> = emptyList()
        var latestAutoSharedKey = ""
        var cachedAutoSharedBridge: ClanBridgeMatcher.SharedRelativeBridgeRecommendation? = null
        val step3PreviewGen = java.util.concurrent.atomic.AtomicInteger(0)

        var step = if (startedAtStep2FromApproval) 1 else 0
        var sourceTreeA: FamilyTree? = preloadedTreeA ?: appendTargetClan ?: allPersonalTrees.firstOrNull()
        var sourceTreeB: FamilyTree? = preloadedTreeB
        var useShareCodeTab = startOnShareCodeTab || startedAtStep2FromApproval || (!isAppendMode && allPersonalTrees.size <= 1)
        var verifiedExternalTree: FamilyTree? = preloadedTreeB
        var activePendingRequestId: String? = null
        var activeApprovedRequestId: String? = preloadedApprovedRequest?.id
        var requestRegistration: ListenerRegistration? = null
        var duplicateBlockingClan: FamilyTree? = null
        var personsA: List<Person> = emptyList()
        var personsB: List<Person> = emptyList()
        var selectedAnchorA: Person? = null
        var selectedAnchorB: Person? = null
        var parentIsTreeB = false
        var parentIsAdoptive = false
        var pedigreeCollapseConfirmed = false
        var sharedRelativePreferTreeB = false
        var sharedRelativeReviewConfirmed = false
        var marriagePrimaryIsSideB = false
        var activeSpouseResolution: MergeBridgeValidator.RecordedSpouseResolution? = null
        var suppressModeReset = false
        var nameEditedManually = false

        etMasterTreeName.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (etMasterTreeName.hasFocus()) nameEditedManually = true
            }
        })

        fun currentBridgeMode(): MergeBridgeValidator.BridgeMode = when {
            rbBridgeParentChild.isChecked -> MergeBridgeValidator.BridgeMode.PARENT_CHILD
            rbBridgeSharedAncestor.isChecked -> MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR
            else -> MergeBridgeValidator.BridgeMode.SPOUSAL_UNION
        }

        fun updateDefaultName() {
            if (isAppendMode || nameEditedManually) return
            val stripSuffix = Regex("\\b(Family|Clan)\\b", RegexOption.IGNORE_CASE)
            val nameA = sourceTreeA?.name?.replace(stripSuffix, "")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            val nameB = sourceTreeB?.name?.replace(stripSuffix, "")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            if (nameA.isNotEmpty() && nameB.isNotEmpty() && sourceTreeA?.id != sourceTreeB?.id) {
                etMasterTreeName.setText("$nameA – $nameB Clan")
            }
        }

        fun refreshDuplicateGuard() {
            val idA = sourceTreeA?.id.orEmpty()
            val idB = sourceTreeB?.id.orEmpty()
            duplicateBlockingClan = if (isAppendMode) {
                if (appendTargetClan!!.effectiveSourceTreeIds().contains(idB)) appendTargetClan else null
            } else {
                ClanBridgeMatcher.findDuplicateMergedClan(idA, idB, allClanTrees)
            }
            val dup = duplicateBlockingClan
            if (dup != null) {
                layoutDuplicateGuardCard.visibility = View.VISIBLE
                tvDuplicateGuardMsg.text = "${sourceTreeB?.name ?: "This family"} is already combined inside '${dup.name}'."
                btnOpenExistingDuplicate.setOnClickListener {
                    activeClanId = dup.id
                    wizardDialog.dismiss()
                    bindActiveWorkspaceUi(animateCounter = true)
                }
            } else {
                layoutDuplicateGuardCard.visibility = View.GONE
            }
        }

        fun syncStepFooter() {
            stepPills[0].text = when {
                startedAtStep2FromApproval || (step > 0 && activeApprovedRequestId != null) -> "✓ 1. Approved"
                step > 0 -> "✓ 1. Pick Family"
                else -> "1. Pick Family"
            }
            stepPills[1].text = if (step > 1) "✓ 2. Set Bridge" else "2. Set Bridge"
            stepPills[2].text = "3. Confirm"

            stepPills.forEachIndexed { i, tv ->
                tv.setBackgroundResource(
                    when {
                        i == step -> R.drawable.bg_folio_button_primary
                        i < step -> R.drawable.bg_folio_button_accent_soft
                        else -> R.drawable.bg_folio_tonal_chip
                    }
                )
                tv.setTextColor(
                    ContextCompat.getColor(
                        this,
                        when {
                            i == step -> R.color.folio_accent_ink
                            i < step -> R.color.folio_accent
                            else -> R.color.folio_ink_secondary
                        }
                    )
                )
            }
            stepContainers.forEachIndexed { i, container ->
                container.visibility = if (i == step) View.VISIBLE else View.GONE
            }

            when (step) {
                0 -> {
                    btnWizardBack.text = "Cancel"
                    val hasValidCode = !useShareCodeTab || (verifiedExternalTree != null && activeApprovedRequestId != null)
                    val readyStep1 = sourceTreeA != null && sourceTreeB != null &&
                        sourceTreeA!!.id != sourceTreeB!!.id &&
                        duplicateBlockingClan == null &&
                        hasValidCode
                    btnWizardNext.text = "Next: Set Bridge"
                    btnWizardNext.alpha = if (readyStep1) 1f else 0.45f
                    btnWizardNext.isEnabled = readyStep1
                }
                1 -> {
                    btnWizardBack.text = if (startedAtStep2FromApproval) "Close" else "Back"
                    btnWizardNext.text = "Next: Confirm"
                    val isSafe = validateSelectedBridge(
                        mode = currentBridgeMode(),
                        anchorA = selectedAnchorA,
                        anchorB = selectedAnchorB,
                        personsA = personsA,
                        personsB = personsB,
                        parentIsTreeB = parentIsTreeB,
                        isAdoptiveParent = parentIsAdoptive,
                        allowPedigreeCollapseConfirmed = pedigreeCollapseConfirmed,
                        allowSharedRelativeReviewConfirmed = sharedRelativeReviewConfirmed,
                        preferTreeBPrimary = sharedRelativePreferTreeB,
                        guard = guardClanSynthesis
                    )
                    btnWizardNext.alpha = if (isSafe) 1f else 0.45f
                    btnWizardNext.isEnabled = isSafe
                }
                2 -> {
                    btnWizardBack.text = "Back"
                    btnWizardNext.text = if (isAppendMode) "Add Family to Hub" else "Unite Family Trees"
                    btnWizardNext.alpha = 1f
                    btnWizardNext.isEnabled = true
                }
            }
        }

        fun updateStep2GuideBanner(modeNow: MergeBridgeValidator.BridgeMode) {
            val a = selectedAnchorA
            val b = selectedAnchorB
            if (a == null || b == null) {
                tvStep2GuideBanner.visibility = View.VISIBLE
                tvStep2GuideBanner.setBackgroundResource(R.drawable.bg_folio_tonal_chip)
                tvStep2GuideBanner.setTextColor(ContextCompat.getColor(this, R.color.folio_ink_secondary))
                tvStep2GuideBanner.text = "Pickers automatically filter out ineligible relatives for this bridge type. Tap 'Why were X hidden?' inside any picker to see reasons."
                return
            }

            val combined = LinkedHashMap<String, Person>()
            personsA.forEach { if (it.id.isNotBlank()) combined[it.id.trim()] = it }
            personsB.forEach { if (it.id.isNotBlank()) combined[it.id.trim()] = it }

            val res = when (modeNow) {
                MergeBridgeValidator.BridgeMode.SPOUSAL_UNION -> bridgeValidator.validateSpousalUnion(a, b, combined)
                MergeBridgeValidator.BridgeMode.PARENT_CHILD -> {
                    val p = if (parentIsTreeB) b else a
                    val c = if (parentIsTreeB) a else b
                    bridgeValidator.validateParentChildLink(
                        proposedParent = p,
                        proposedChild = c,
                        combinedMap = combined,
                        isAdoptiveParent = parentIsAdoptive,
                        allowPedigreeCollapseConfirmed = pedigreeCollapseConfirmed
                    )
                }
                MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR -> bridgeValidator.validateSharedAncestor(
                    personA = a,
                    personB = b,
                    combinedMap = combined,
                    allowProfileReviewConfirmed = sharedRelativeReviewConfirmed,
                    preferTreeBPrimary = sharedRelativePreferTreeB
                )
                MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE -> bridgeValidator.validateSiblingBridge(a, b, combined)
            }

            if (!res.isAllowed) {
                // LiveFieldGuardView handles blocking messages
                tvStep2GuideBanner.visibility = View.GONE
                return
            }

            if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR) {
                // Inline Same Relative Verification Card already explains match / diffs cleanly
                tvStep2GuideBanner.visibility = View.GONE
                return
            }

            tvStep2GuideBanner.visibility = View.VISIBLE
            when {
                modeNow == MergeBridgeValidator.BridgeMode.PARENT_CHILD && pedigreeCollapseConfirmed -> {
                    tvStep2GuideBanner.setBackgroundResource(R.drawable.bg_merge_guard_danger)
                    tvStep2GuideBanner.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
                    tvStep2GuideBanner.text = "Pedigree Collapse (Policy 1 Confirmed): Child will be tagged Legally Unacceptable (PEDIGREE COLLAPSE) with double solid red lines (══) and no marriage link."
                }
                modeNow == MergeBridgeValidator.BridgeMode.PARENT_CHILD && parentIsAdoptive -> {
                    tvStep2GuideBanner.setBackgroundResource(R.drawable.bg_merge_guard_teal)
                    tvStep2GuideBanner.setTextColor(ContextCompat.getColor(this, R.color.folio_teal_ink))
                    tvStep2GuideBanner.text = "Legal Adoption Bridge: Connects with a dashed adoptive line while keeping any recorded biological parents 100% untouched."
                }
                modeNow == MergeBridgeValidator.BridgeMode.PARENT_CHILD -> {
                    val p = if (parentIsTreeB) b else a
                    val c = if (parentIsTreeB) a else b
                    val isParentFemale = p.gender.equals("Female", ignoreCase = true)
                    val otherBioId = if (isParentFemale) c.effectiveBiologicalFatherId() else c.effectiveBiologicalMotherId()
                    val otherBio = otherBioId?.let { oid -> combined.values.firstOrNull { FamilyLinkValidator.isSameId(it.id, oid) } }
                    if (otherBio != null && !p.hasSpouseId(otherBio.id) && !otherBio.hasSpouseId(p.id)) {
                        tvStep2GuideBanner.setBackgroundResource(R.drawable.bg_merge_guard_teal)
                        tvStep2GuideBanner.setTextColor(ContextCompat.getColor(this, R.color.folio_teal_ink))
                        tvStep2GuideBanner.text = "Unmarried Co-Parent Bridge: ${p.firstName} and ${otherBio.firstName} appear side-by-side above ${c.firstName} with no marriage line, and each family tree stays cleanly foldable."
                    } else {
                        tvStep2GuideBanner.setBackgroundResource(R.drawable.bg_merge_guard_ok)
                        tvStep2GuideBanner.setTextColor(ContextCompat.getColor(this, R.color.folio_ok_ink))
                        tvStep2GuideBanner.text = "✓ Valid Eligible Connection: Ready to preview and unite both family trees."
                    }
                }
                else -> {
                    tvStep2GuideBanner.setBackgroundResource(R.drawable.bg_merge_guard_ok)
                    tvStep2GuideBanner.setTextColor(ContextCompat.getColor(this, R.color.folio_ok_ink))
                    tvStep2GuideBanner.text = "✓ Valid Eligible Connection: Ready to preview and unite both family trees."
                }
            }
        }

        fun updateParentKindToggleStyles() {
            val activeTextColor = ContextCompat.getColor(this, R.color.folio_accent)
            val idleTextColor = ContextCompat.getColor(this, R.color.folio_ink_secondary)
            if (!parentIsAdoptive) {
                btnParentKindBio.setBackgroundResource(R.drawable.bg_merge_segment_active)
                btnParentKindBio.elevation = dp(2).toFloat()
                btnParentKindBio.setTextColor(activeTextColor)
                btnParentKindAdoptive.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                btnParentKindAdoptive.elevation = 0f
                btnParentKindAdoptive.setTextColor(idleTextColor)
            } else {
                btnParentKindAdoptive.setBackgroundResource(R.drawable.bg_merge_segment_active)
                btnParentKindAdoptive.elevation = dp(2).toFloat()
                btnParentKindAdoptive.setTextColor(activeTextColor)
                btnParentKindBio.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                btnParentKindBio.elevation = 0f
                btnParentKindBio.setTextColor(idleTextColor)
            }
        }

        fun populateStep2MatchAndPickers() {
            val aName = sourceTreeA?.name ?: "Starting Tree"
            val bName = sourceTreeB?.name ?: "Connecting Family"
            val modeNow = currentBridgeMode()

            val roleA = when (modeNow) {
                MergeBridgeValidator.BridgeMode.PARENT_CHILD ->
                    if (parentIsTreeB) "Child" else if (parentIsAdoptive) "Adoptive Parent" else "Bio Parent"
                else -> "Member"
            }
            val roleB = when (modeNow) {
                MergeBridgeValidator.BridgeMode.PARENT_CHILD ->
                    if (parentIsTreeB) (if (parentIsAdoptive) "Adoptive Parent" else "Bio Parent") else "Child"
                else -> "Member"
            }
            tvLabelAnchorA.text = "$roleA · $aName"
            tvLabelAnchorB.text = "$roleB · $bName"

            val a = selectedAnchorA
            val b = selectedAnchorB
            tvSelectedAnchorA.text = a?.let { formatMemberLine(it) } ?: "Tap to pick an eligible relative"
            tvSelectedAnchorB.text = b?.let { formatMemberLine(it) } ?: "Tap to pick an eligible match"
            tvChangeAnchorA.text = if (a != null) "Change" else "Pick ▸"
            tvChangeAnchorB.text = if (b != null) "Change" else "Pick ▸"

            // MARRIAGE UNION ONLY: render auto-locked spouse styling + profile Match / Mismatch verification card
            cardPickAnchorA.setBackgroundResource(R.drawable.bg_folio_surface)
            cardPickAnchorB.setBackgroundResource(R.drawable.bg_folio_surface)
            val spouseRes = if (modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION) activeSpouseResolution else null
            if (spouseRes != null) {
                val ownTree = if (marriagePrimaryIsSideB) sourceTreeB else sourceTreeA
                val oppTree = if (marriagePrimaryIsSideB) sourceTreeA else sourceTreeB
                val ownTreeName = ownTree?.name ?: "your family tree"
                val oppTreeName = oppTree?.name ?: "connecting family"
                val lockedIsB = !marriagePrimaryIsSideB
                val canEditOwn = ownTree != null && ownTree.treeType != FamilyTree.TREE_TYPE_MERGED_CLAN && run {
                    val uid = authHelper.getCurrentUserId().orEmpty()
                    uid.isNotBlank() && (ownTree.ownerId.isBlank() || ownTree.ownerId == uid ||
                        allPersonalTrees.any { it.id == ownTree.id && (it.ownerId.isBlank() || it.ownerId == uid) })
                }

                layoutSpouseMatchCard.visibility = View.VISIBLE
                layoutSpouseDiffRows.removeAllViews()
                layoutSpouseDiffRows.visibility = View.GONE
                layoutSpouseMatchActions.visibility = View.GONE
                btnSpouseEditCopy.visibility = View.GONE
                btnSpouseCreateAction.visibility = View.GONE

                when (spouseRes.status) {
                    MergeBridgeValidator.SpouseMatchStatus.MATCHED_EXACT -> {
                        if (lockedIsB) {
                            cardPickAnchorB.setBackgroundResource(R.drawable.bg_merge_card_selected)
                            tvChangeAnchorB.text = "Locked"
                        } else {
                            cardPickAnchorA.setBackgroundResource(R.drawable.bg_merge_card_selected)
                            tvChangeAnchorA.text = "Locked"
                        }
                        layoutSpouseMatchCard.setBackgroundResource(R.drawable.bg_merge_guard_ok)
                        tvSpouseMatchTitle.text = "✓ Spouse Profiles Match"
                        tvSpouseMatchTitle.setTextColor(ContextCompat.getColor(this, R.color.folio_ok_ink))
                        tvSpouseMatchBadge.text = "VERIFIED"
                        tvSpouseMatchBadge.setBackgroundResource(R.drawable.bg_merge_pill_ok)
                        tvSpouseMatchBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_ok_ink))
                        val recName = spouseRes.recordedSpouseInOwnTree?.let { "${it.firstName} ${it.lastName}".trim() } ?: "Recorded spouse"
                        val matchedName = spouseRes.matchedOppositePerson?.let { "${it.firstName} ${it.lastName}".trim() } ?: "Matched spouse"
                        tvSpouseMatchSummary.text = "$recName in $ownTreeName matches $matchedName in $oppTreeName. Opposite picker is locked (all others restricted) and both records will unite cleanly into one person."
                    }
                    MergeBridgeValidator.SpouseMatchStatus.MATCHED_WITH_MISMATCH -> {
                        if (lockedIsB) {
                            cardPickAnchorB.setBackgroundResource(R.drawable.bg_merge_card_selected)
                            tvChangeAnchorB.text = "Locked"
                        } else {
                            cardPickAnchorA.setBackgroundResource(R.drawable.bg_merge_card_selected)
                            tvChangeAnchorA.text = "Locked"
                        }
                        layoutSpouseMatchCard.setBackgroundResource(R.drawable.bg_merge_card_review)
                        tvSpouseMatchTitle.text = "⚠ Small Profile Mismatch Warning"
                        tvSpouseMatchTitle.setTextColor(ContextCompat.getColor(this, R.color.folio_warn_ink))
                        val n = spouseRes.mismatches.size
                        tvSpouseMatchBadge.text = "$n ${if (n == 1) "DIFF" else "DIFFS"}"
                        tvSpouseMatchBadge.setBackgroundResource(R.drawable.bg_merge_pill_warn)
                        tvSpouseMatchBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_warn_ink))
                        tvSpouseMatchSummary.text = "Your recorded spouse in $ownTreeName has details that differ from $oppTreeName. Please verify it is the same person or update the record:"
                        layoutSpouseDiffRows.visibility = View.VISIBLE
                        for (diff in spouseRes.mismatches) {
                            val row = LinearLayout(this).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setBackgroundResource(R.drawable.bg_folio_tonal_chip)
                                setPadding(dp(10), dp(6), dp(10), dp(6))
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply { topMargin = dp(4) }
                            }
                            row.addView(TextView(this).apply {
                                text = diff.fieldLabel
                                textSize = 11f
                                setTypeface(typeface, Typeface.BOLD)
                                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
                                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
                            })
                            row.addView(TextView(this).apply {
                                text = "${diff.recordedValue}  vs  ${diff.oppositeValue}"
                                textSize = 11f
                                gravity = Gravity.END
                                setTypeface(typeface, Typeface.BOLD)
                                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_warn_ink))
                                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
                            })
                            layoutSpouseDiffRows.addView(row)
                        }
                        if (canEditOwn && spouseRes.recordedSpouseInOwnTree != null) {
                            layoutSpouseMatchActions.visibility = View.VISIBLE
                            btnSpouseEditCopy.visibility = View.VISIBLE
                            btnSpouseEditCopy.text = "Edit Spouse in $ownTreeName"
                        }
                    }
                    MergeBridgeValidator.SpouseMatchStatus.NO_RECORDED_SPOUSE -> {
                        layoutSpouseMatchCard.setBackgroundResource(R.drawable.bg_merge_card_review)
                        tvSpouseMatchTitle.text = "No Recorded Spouse Yet"
                        tvSpouseMatchTitle.setTextColor(ContextCompat.getColor(this, R.color.folio_warn_ink))
                        tvSpouseMatchBadge.text = "REQUIRED"
                        tvSpouseMatchBadge.setBackgroundResource(R.drawable.bg_merge_pill_warn)
                        tvSpouseMatchBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_warn_ink))
                        tvSpouseMatchSummary.text = "${spouseRes.anchorPerson.firstName} ${spouseRes.anchorPerson.lastName} needs a recorded spouse in $ownTreeName for Marriage Union. Your bridge link stays open with no expiration."
                        if (canEditOwn) {
                            layoutSpouseMatchActions.visibility = View.VISIBLE
                            btnSpouseCreateAction.visibility = View.VISIBLE
                        }
                    }
                    MergeBridgeValidator.SpouseMatchStatus.RECORDED_SPOUSE_NOT_IN_OTHER -> {
                        layoutSpouseMatchCard.setBackgroundResource(R.drawable.bg_merge_guard_danger)
                        tvSpouseMatchTitle.text = "⚠ Profile Does Not Match"
                        tvSpouseMatchTitle.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
                        tvSpouseMatchBadge.text = "NO MATCH"
                        tvSpouseMatchBadge.setBackgroundResource(R.drawable.bg_merge_pill_danger)
                        tvSpouseMatchBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
                        tvSpouseMatchSummary.text = spouseRes.summary
                        if (canEditOwn && spouseRes.recordedSpouseInOwnTree != null) {
                            layoutSpouseMatchActions.visibility = View.VISIBLE
                            btnSpouseEditCopy.visibility = View.VISIBLE
                            btnSpouseEditCopy.text = "Edit Recorded Spouse"
                        }
                    }
                }
            } else {
                layoutSpouseMatchCard.visibility = View.GONE
            }

            // SAME RELATIVE ONLY (Direction 1): Inline Verification, Primary Tree Choice, Review Confirmation & Auto-Folded Preview
            if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && a != null && b != null) {
                val combined = LinkedHashMap<String, Person>()
                personsA.forEach { if (it.id.isNotBlank()) combined[it.id.trim()] = it }
                personsB.forEach { if (it.id.isNotBlank()) combined[it.id.trim()] = it }

                val rawVal = bridgeValidator.validateSharedAncestor(
                    personA = a,
                    personB = b,
                    combinedMap = combined,
                    allowProfileReviewConfirmed = false,
                    preferTreeBPrimary = sharedRelativePreferTreeB
                )
                val chosenVal = bridgeValidator.validateSharedAncestor(
                    personA = a,
                    personB = b,
                    combinedMap = combined,
                    allowProfileReviewConfirmed = sharedRelativeReviewConfirmed,
                    preferTreeBPrimary = sharedRelativePreferTreeB
                )

                if (!rawVal.isAllowed && !rawVal.requiresProfileReviewConfirmation) {
                    layoutSharedRelativeMatchCard.visibility = View.GONE
                } else {
                    val needsConfirm = rawVal.requiresProfileReviewConfirmation
                    val diffs = bridgeValidator.computeSharedRelativeProfileDiffs(a, b, combined)
                    val isWarn = needsConfirm || diffs.isNotEmpty()
                    layoutSharedRelativeMatchCard.visibility = View.VISIBLE
                    layoutSharedRelativeMatchCard.setBackgroundResource(
                        if (isWarn) R.drawable.bg_merge_card_review else R.drawable.bg_merge_guard_ok
                    )
                    tvSharedMatchTitle.text = when {
                        needsConfirm -> "⚠ Slight Profile Differences — Confirm Same Person"
                        diffs.isNotEmpty() -> "✓ Same Person Verified · Minor Differences"
                        else -> "✓ Profiles Match Exactly"
                    }
                    tvSharedMatchTitle.setTextColor(
                        ContextCompat.getColor(this, if (isWarn) R.color.folio_warn_ink else R.color.folio_ok_ink)
                    )
                    tvSharedMatchBadge.text = when {
                        needsConfirm -> "CHECK & PICK"
                        diffs.isNotEmpty() -> "${diffs.size} ${if (diffs.size == 1) "DIFF" else "DIFFS"}"
                        else -> "VERIFIED"
                    }
                    tvSharedMatchBadge.setBackgroundResource(
                        if (isWarn) R.drawable.bg_merge_pill_warn else R.drawable.bg_merge_pill_ok
                    )
                    tvSharedMatchBadge.setTextColor(
                        ContextCompat.getColor(this, if (isWarn) R.color.folio_warn_ink else R.color.folio_ok_ink)
                    )
                    tvSharedMatchSummary.text = when {
                        !chosenVal.isAllowed && sharedRelativeReviewConfirmed ->
                            "Note: The currently selected primary tree's birth year conflicts with a 12-year biological parent/child rule. Switch to the other tree below."
                        needsConfirm ->
                            "Allowed because name, gender, and 12-year biological rules pass. Pick which tree has the accurate details below:"
                        diffs.isNotEmpty() ->
                            "Both records pass every check. Blank fields auto-fill from the other tree; choose which tree is primary:"
                        else ->
                            "Both records match cleanly and will combine into one person with zero duplicates."
                    }

                    layoutSharedDiffRows.removeAllViews()
                    if (diffs.isNotEmpty()) {
                        layoutSharedDiffRows.visibility = View.VISIBLE
                        for (diff in diffs) {
                            val row = LinearLayout(this).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setBackgroundResource(R.drawable.bg_folio_tonal_chip)
                                setPadding(dp(10), dp(6), dp(10), dp(6))
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply { topMargin = dp(4) }
                            }
                            row.addView(TextView(this).apply {
                                text = diff.fieldLabel
                                textSize = 11f
                                setTypeface(typeface, Typeface.BOLD)
                                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
                                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.85f)
                            })
                            row.addView(TextView(this).apply {
                                text = "${diff.recordedValue}  vs  ${diff.oppositeValue}"
                                textSize = 11f
                                gravity = Gravity.END
                                setTypeface(typeface, Typeface.BOLD)
                                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_warn_ink))
                                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.35f)
                            })
                            layoutSharedDiffRows.addView(row)
                        }
                    } else {
                        layoutSharedDiffRows.visibility = View.GONE
                    }

                    if (diffs.isNotEmpty()) {
                        layoutSharedPrimaryToggle.visibility = View.VISIBLE
                        val actCol = ContextCompat.getColor(this, R.color.folio_accent)
                        val idleCol = ContextCompat.getColor(this, R.color.folio_ink_secondary)
                        btnSharedPrimaryA.text = "Keep Tree A Details"
                        btnSharedPrimaryB.text = "Keep Tree B Details"
                        if (!sharedRelativePreferTreeB) {
                            btnSharedPrimaryA.setBackgroundResource(R.drawable.bg_merge_segment_active)
                            btnSharedPrimaryA.elevation = dp(2).toFloat()
                            btnSharedPrimaryA.setTextColor(actCol)
                            btnSharedPrimaryB.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            btnSharedPrimaryB.elevation = 0f
                            btnSharedPrimaryB.setTextColor(idleCol)
                        } else {
                            btnSharedPrimaryB.setBackgroundResource(R.drawable.bg_merge_segment_active)
                            btnSharedPrimaryB.elevation = dp(2).toFloat()
                            btnSharedPrimaryB.setTextColor(actCol)
                            btnSharedPrimaryA.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            btnSharedPrimaryA.elevation = 0f
                            btnSharedPrimaryA.setTextColor(idleCol)
                        }
                    } else {
                        layoutSharedPrimaryToggle.visibility = View.GONE
                    }

                    if (needsConfirm) {
                        cbSharedReviewConfirm.visibility = View.VISIBLE
                        cbSharedReviewConfirm.setOnCheckedChangeListener(null)
                        cbSharedReviewConfirm.isChecked = sharedRelativeReviewConfirmed
                        val chosenLabel = if (sharedRelativePreferTreeB) "Tree B" else "Tree A"
                        cbSharedReviewConfirm.text = "I confirm ${a.firstName} ${a.lastName} & ${b.firstName} ${b.lastName} are the same person (use $chosenLabel details)."
                        cbSharedReviewConfirm.setOnCheckedChangeListener { _, isChecked ->
                            sharedRelativeReviewConfirmed = isChecked
                            syncStepFooter()
                        }
                    } else {
                        cbSharedReviewConfirm.visibility = View.GONE
                        cbSharedReviewConfirm.setOnCheckedChangeListener(null)
                    }

                    // Preview overlapping relatives that will auto-fold around this anchor (0 ghosts!)
                    val foldItems = mutableListOf<Pair<String, String>>()
                    val spA = a.spouseId?.takeIf { it.isNotBlank() }?.let { sid -> personsA.find { FamilyLinkValidator.isSameId(it.id, sid) } }
                    val spB = b.spouseId?.takeIf { it.isNotBlank() }?.let { sid -> personsB.find { FamilyLinkValidator.isSameId(it.id, sid) } }
                    if (spA != null && spB != null && bridgeValidator.areSamePersonForFamilyFolding(spA, spB, combined)) {
                        foldItems.add("Matching Spouse" to "${spA.firstName} ${spA.lastName}".trim() + " + ${spB.firstName} ${spB.lastName}".trim() + " → 1")
                    }
                    val faA = a.effectiveBiologicalFatherId()?.let { fid -> personsA.find { FamilyLinkValidator.isSameId(it.id, fid) } }
                    val faB = b.effectiveBiologicalFatherId()?.let { fid -> personsB.find { FamilyLinkValidator.isSameId(it.id, fid) } }
                    if (faA != null && faB != null && bridgeValidator.areSamePersonForFamilyFolding(faA, faB, combined)) {
                        foldItems.add("Matching Father" to "${faA.firstName} ${faA.lastName}".trim() + " + ${faB.firstName} ${faB.lastName}".trim() + " → 1")
                    }
                    val moA = a.effectiveBiologicalMotherId()?.let { mid -> personsA.find { FamilyLinkValidator.isSameId(it.id, mid) } }
                    val moB = b.effectiveBiologicalMotherId()?.let { mid -> personsB.find { FamilyLinkValidator.isSameId(it.id, mid) } }
                    if (moA != null && moB != null && bridgeValidator.areSamePersonForFamilyFolding(moA, moB, combined)) {
                        foldItems.add("Matching Mother" to "${moA.firstName} ${moA.lastName}".trim() + " + ${moB.firstName} ${moB.lastName}".trim() + " → 1")
                    }
                    val kidsA = personsA.filter { FamilyLinkValidator.isSameId(it.fatherId, a.id) || FamilyLinkValidator.isSameId(it.motherId, a.id) }
                    val kidsB = personsB.filter { FamilyLinkValidator.isSameId(it.fatherId, b.id) || FamilyLinkValidator.isSameId(it.motherId, b.id) }
                    val claimedKb = mutableSetOf<String>()
                    for (ca in kidsA) {
                        val cb = kidsB.firstOrNull { it.id !in claimedKb && bridgeValidator.areSamePersonForFamilyFolding(ca, it, combined) }
                        if (cb != null) {
                            claimedKb.add(cb.id)
                            foldItems.add("Shared Child" to "${ca.firstName} ${ca.lastName}".trim() + " + ${cb.firstName} ${cb.lastName}".trim() + " → 1")
                        }
                    }

                    layoutSharedFoldRows.removeAllViews()
                    if (foldItems.isNotEmpty()) {
                        tvSharedFoldHeader.visibility = View.VISIBLE
                        tvSharedFoldHeader.text = "Also Auto-Combining (${foldItems.size} overlapping ${if (foldItems.size == 1) "relative" else "relatives"} — 0 ghosts):"
                        layoutSharedFoldRows.visibility = View.VISIBLE
                        for ((roleLbl, desc) in foldItems) {
                            val fRow = LinearLayout(this).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                setBackgroundResource(R.drawable.bg_folio_surface)
                                setPadding(dp(10), dp(6), dp(10), dp(6))
                                layoutParams = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply { topMargin = dp(4) }
                            }
                            fRow.addView(TextView(this).apply {
                                text = roleLbl
                                textSize = 10.5f
                                setTypeface(typeface, Typeface.BOLD)
                                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
                                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
                            })
                            fRow.addView(TextView(this).apply {
                                text = desc
                                textSize = 10.5f
                                gravity = Gravity.END
                                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_secondary))
                                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
                            })
                            layoutSharedFoldRows.addView(fRow)
                        }
                    } else {
                        tvSharedFoldHeader.visibility = View.GONE
                        layoutSharedFoldRows.visibility = View.GONE
                    }
                }
            } else {
                layoutSharedRelativeMatchCard.visibility = View.GONE
            }

            if (modeNow == MergeBridgeValidator.BridgeMode.PARENT_CHILD) {
                layoutParentKindToggle.visibility = View.VISIBLE
                updateParentKindToggleStyles()
                btnSwapParentDirection.visibility = View.VISIBLE
                btnSwapParentDirection.text = if (parentIsTreeB) {
                    "Parent in $bName → Child in $aName (Tap to swap)"
                } else {
                    "Parent in $aName → Child in $bName (Tap to swap)"
                }
            } else {
                layoutParentKindToggle.visibility = View.GONE
                btnSwapParentDirection.visibility = View.GONE
            }

            updateStep2GuideBanner(modeNow)

            // Offload 3-tier partitioning & Smart Match suggestion scan off the UI thread (zero ANR even for 200+ members)
            val snapA = personsA
            val snapB = personsB
            val snapSelA = selectedAnchorA
            val snapSelB = selectedAnchorB
            val snapParentIsTreeB = parentIsTreeB
            val snapAdoptive = parentIsAdoptive
            val snapPrimaryIsB = marriagePrimaryIsSideB
            val gen = wizardComputeGen.incrementAndGet()
            val sugKey = "${sourceTreeA?.id}:${snapA.size}|${sourceTreeB?.id}:${snapB.size}"

            if (snapA.isEmpty() && snapB.isEmpty()) {
                tvAnchorAEligibleBadge.text = "0 of 0 eligible"
                tvAnchorBEligibleBadge.text = "0 of 0 eligible"
                cardAutoSharedRelativeBanner.visibility = View.GONE
                layoutSmartMatchSuggestions.visibility = View.GONE
                return
            }

            wizardComputeExecutor.execute {
                // CRITICAL FIX: In SHARED_ANCESTOR mode, Side A always scans ALL of Tree B so tapping "Change" never traps you on an old pick!
                val otherForPartA = when {
                    modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION && !snapPrimaryIsB -> null
                    modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR -> null
                    else -> snapSelB
                }
                val otherForPartB = if (modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION && snapPrimaryIsB) null else snapSelA
                val partA = bridgeValidator.partitionBridgeCandidates(
                    sideMembers = snapA,
                    oppositeMembers = snapB,
                    isSideA = true,
                    mode = modeNow,
                    parentIsTreeB = snapParentIsTreeB,
                    isAdoptiveParent = snapAdoptive,
                    otherSelected = otherForPartA
                )
                val partB = bridgeValidator.partitionBridgeCandidates(
                    sideMembers = snapB,
                    oppositeMembers = snapA,
                    isSideA = false,
                    mode = modeNow,
                    parentIsTreeB = snapParentIsTreeB,
                    isAdoptiveParent = snapAdoptive,
                    otherSelected = otherForPartB
                )
                val autoSharedRec = if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && snapA.isNotEmpty() && snapB.isNotEmpty()) {
                    if (latestAutoSharedKey == sugKey) cachedAutoSharedBridge
                    else {
                        val rec = ClanBridgeMatcher.findBestSharedRelativeBridge(snapA, snapB, bridgeValidator)
                        latestAutoSharedKey = sugKey
                        cachedAutoSharedBridge = rec
                        rec
                    }
                } else null
                val suggestions = if (modeNow != MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && snapA.isNotEmpty() && snapB.isNotEmpty()) {
                    if (latestSuggestionsKey == sugKey) cachedSuggestions
                    else {
                        val computed = ClanBridgeMatcher.findTopSuggestions(snapA, snapB, maxResults = 2)
                        latestSuggestionsKey = sugKey
                        cachedSuggestions = computed
                        computed
                    }
                } else emptyList()

                runOnUiThread {
                    if (isFinishing || isDestroyed || !wizardDialog.isShowing || gen != wizardComputeGen.get()) return@runOnUiThread
                    latestPartA = partA
                    latestPartB = partB
                    latestPartGen = gen
                    val isMarriageLockedB = modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION &&
                        !marriagePrimaryIsSideB &&
                        (activeSpouseResolution?.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_EXACT ||
                            activeSpouseResolution?.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_WITH_MISMATCH)
                    val isMarriageLockedA = modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION &&
                        marriagePrimaryIsSideB &&
                        (activeSpouseResolution?.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_EXACT ||
                            activeSpouseResolution?.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_WITH_MISMATCH)
                    if (isMarriageLockedA) {
                        tvAnchorAEligibleBadge.text = "AUTO-LOCKED · ${partA.excluded.size} RESTRICTED"
                        tvAnchorAEligibleBadge.setBackgroundResource(R.drawable.bg_merge_pill_copper)
                        tvAnchorAEligibleBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_accent))
                    } else if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && partA.selectableCount == 0) {
                        tvAnchorAEligibleBadge.text = "0 of ${partA.totalCount} eligible"
                        tvAnchorAEligibleBadge.setBackgroundResource(R.drawable.bg_merge_pill_warn)
                        tvAnchorAEligibleBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_warn_ink))
                    } else if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && partA.eligible.isEmpty() && partA.review.isNotEmpty()) {
                        tvAnchorAEligibleBadge.text = "${partA.selectableCount} of ${partA.totalCount} (check)"
                        tvAnchorAEligibleBadge.setBackgroundResource(R.drawable.bg_merge_pill_warn)
                        tvAnchorAEligibleBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_warn_ink))
                    } else {
                        tvAnchorAEligibleBadge.text = "${partA.selectableCount} of ${partA.totalCount} eligible"
                        tvAnchorAEligibleBadge.setBackgroundResource(R.drawable.bg_merge_pill_ok)
                        tvAnchorAEligibleBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_ok_ink))
                    }
                    if (isMarriageLockedB) {
                        tvAnchorBEligibleBadge.text = "AUTO-LOCKED · ${partB.excluded.size} RESTRICTED"
                        tvAnchorBEligibleBadge.setBackgroundResource(R.drawable.bg_merge_pill_copper)
                        tvAnchorBEligibleBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_accent))
                    } else if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && partB.selectableCount == 0) {
                        tvAnchorBEligibleBadge.text = "0 of ${partB.totalCount} eligible"
                        tvAnchorBEligibleBadge.setBackgroundResource(R.drawable.bg_merge_pill_warn)
                        tvAnchorBEligibleBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_warn_ink))
                    } else if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && partB.eligible.isEmpty() && partB.review.isNotEmpty()) {
                        tvAnchorBEligibleBadge.text = "${partB.selectableCount} of ${partB.totalCount} (check)"
                        tvAnchorBEligibleBadge.setBackgroundResource(R.drawable.bg_merge_pill_warn)
                        tvAnchorBEligibleBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_warn_ink))
                    } else {
                        tvAnchorBEligibleBadge.text = "${partB.selectableCount} of ${partB.totalCount} eligible"
                        tvAnchorBEligibleBadge.setBackgroundResource(R.drawable.bg_merge_pill_teal)
                        tvAnchorBEligibleBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_teal_ink))
                    }

                    // Render Direction 1 Auto-Detected Shared Relative Bridge Banner!
                    if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && autoSharedRec != null) {
                        cardAutoSharedRelativeBanner.visibility = View.VISIBLE
                        val recName = "${autoSharedRec.personA.firstName} ${autoSharedRec.personA.lastName}".trim()
                        val alreadyApplied = selectedAnchorA != null && selectedAnchorB != null &&
                            FamilyLinkValidator.isSameId(selectedAnchorA!!.id, autoSharedRec.personA.id) &&
                            FamilyLinkValidator.isSameId(selectedAnchorB!!.id, autoSharedRec.personB.id)
                        tvAutoSharedBadge.text = if (autoSharedRec.requiresProfileReview) "CHECK DETAILS" else "EXACT MATCH"
                        tvAutoSharedBadge.setBackgroundResource(
                            if (autoSharedRec.requiresProfileReview) R.drawable.bg_merge_pill_warn else R.drawable.bg_merge_pill_ok
                        )
                        tvAutoSharedBadge.setTextColor(
                            ContextCompat.getColor(this, if (autoSharedRec.requiresProfileReview) R.color.folio_warn_ink else R.color.folio_ok_ink)
                        )
                        tvAutoSharedTitle.text = "$recName appears in both trees"
                        val foldSuffix = if (autoSharedRec.estimatedExtraFoldedCount > 0) {
                            val n = autoSharedRec.estimatedExtraFoldedCount
                            " — plus folds $n overlapping ${if (n == 1) "relative" else "relatives"} cleanly."
                        } else "."
                        tvAutoSharedSubtitle.text = "Unites ${autoSharedRec.branchALabel} (Tree A) & ${autoSharedRec.branchBLabel} (Tree B)$foldSuffix"
                        if (alreadyApplied) {
                            btnApplyAutoSharedBridge.text = "✓ Active Bridge: $recName"
                            btnApplyAutoSharedBridge.setBackgroundResource(R.drawable.bg_merge_guard_ok)
                            btnApplyAutoSharedBridge.setTextColor(ContextCompat.getColor(this, R.color.folio_ok_ink))
                        } else {
                            btnApplyAutoSharedBridge.text = "Use $recName as Bridge →"
                            btnApplyAutoSharedBridge.setBackgroundResource(R.drawable.bg_folio_button_primary)
                            btnApplyAutoSharedBridge.setTextColor(ContextCompat.getColor(this, R.color.folio_accent_ink))
                        }
                        btnApplyAutoSharedBridge.setOnClickListener {
                            selectedAnchorA = autoSharedRec.personA
                            selectedAnchorB = autoSharedRec.personB
                            sharedRelativeReviewConfirmed = false
                            sharedRelativePreferTreeB = false
                            populateStep2MatchAndPickers()
                            syncStepFooter()
                        }
                    } else {
                        cardAutoSharedRelativeBanner.visibility = View.GONE
                    }

                    // When 0 matches exist in Same Relative mode, show helpful cousin/parent-child guidance in banner!
                    if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && selectedAnchorA == null && selectedAnchorB == null) {
                        tvStep2GuideBanner.visibility = View.VISIBLE
                        if (partA.selectableCount == 0) {
                            tvStep2GuideBanner.setBackgroundResource(R.drawable.bg_merge_card_review)
                            tvStep2GuideBanner.setTextColor(ContextCompat.getColor(this, R.color.folio_warn_ink))
                            tvStep2GuideBanner.text = "No shared relative found in both trees yet. To connect extended relatives like cousins, ensure at least one common parent or grandparent is recorded in both trees — or use Parent & Child."
                        } else {
                            tvStep2GuideBanner.setBackgroundResource(R.drawable.bg_folio_tonal_chip)
                            tvStep2GuideBanner.setTextColor(ContextCompat.getColor(this, R.color.folio_ink_secondary))
                            tvStep2GuideBanner.text = "Pick a relative from Tree A — if a unique match exists in Tree B, KinTrace auto-fills Side B. Tap 'Why were X hidden?' inside any picker to inspect rules."
                        }
                    }

                    layoutSmartMatchSuggestions.removeAllViews()
                    if (suggestions.isNotEmpty()) {
                        layoutSmartMatchSuggestions.visibility = View.VISIBLE
                        layoutSmartMatchSuggestions.addView(TextView(this).apply {
                            text = "Smart Match Suggestions"
                            textSize = 12f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_accent))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(6) }
                        })
                        for (sug in suggestions) {
                            val sugCard = createSurfaceCard(sug.reason, "Tap to apply this bridge automatically")
                            sugCard.setOnClickListener {
                                suppressModeReset = true
                                parentIsAdoptive = false
                                pedigreeCollapseConfirmed = false
                                parentIsTreeB = sug.parentIsTreeB
                                when (sug.mode) {
                                    MergeBridgeValidator.BridgeMode.SPOUSAL_UNION -> rbBridgeSpouse.isChecked = true
                                    MergeBridgeValidator.BridgeMode.PARENT_CHILD -> rbBridgeParentChild.isChecked = true
                                    MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR -> rbBridgeSharedAncestor.isChecked = true
                                    MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE -> rbBridgeSharedAncestor.isChecked = true
                                }
                                if (sug.mode == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION) {
                                    marriagePrimaryIsSideB = false
                                    val res = bridgeValidator.resolveRecordedSpouseForMarriageUnion(
                                        anchor = sug.personA,
                                        ownTreeMembers = personsA,
                                        oppositeTreeMembers = personsB
                                    )
                                    activeSpouseResolution = res
                                    selectedAnchorA = sug.personA
                                    selectedAnchorB = if (res.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_EXACT ||
                                        res.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_WITH_MISMATCH
                                    ) {
                                        res.matchedOppositePerson
                                    } else {
                                        null
                                    }
                                } else {
                                    activeSpouseResolution = null
                                    marriagePrimaryIsSideB = false
                                    selectedAnchorA = sug.personA
                                    selectedAnchorB = sug.personB
                                }
                                suppressModeReset = false
                                populateStep2MatchAndPickers()
                                syncStepFooter()
                            }
                            layoutSmartMatchSuggestions.addView(sugCard)
                        }
                    } else {
                        layoutSmartMatchSuggestions.visibility = View.GONE
                    }
                }
            }
        }

        fun loadMembersForWizard() {
            val idA = sourceTreeA?.id.orEmpty()
            val idB = sourceTreeB?.id.orEmpty()
            if (idA.isNotBlank()) {
                firestoreHelper.getPersonsByTree(idA, onSuccess = { list ->
                    personsA = FirestoreHelper.planTreeDeduplication(list).cleanedMembers
                        .sortedBy { "${it.firstName} ${it.lastName}".lowercase() }
                    if (selectedAnchorA != null && personsA.none { it.id == selectedAnchorA?.id }) {
                        selectedAnchorA = null
                        pedigreeCollapseConfirmed = false
                    }
                    runOnUiThread {
                        if (step == 1) {
                            populateStep2MatchAndPickers()
                            syncStepFooter()
                        }
                    }
                }, onFailure = {})
            }
            if (idB.isNotBlank()) {
                firestoreHelper.getPersonsByTree(idB, onSuccess = { list ->
                    personsB = FirestoreHelper.planTreeDeduplication(list).cleanedMembers
                        .sortedBy { "${it.firstName} ${it.lastName}".lowercase() }
                    if (selectedAnchorB != null && personsB.none { it.id == selectedAnchorB?.id }) {
                        selectedAnchorB = null
                        pedigreeCollapseConfirmed = false
                    }
                    runOnUiThread {
                        if (step == 1) {
                            populateStep2MatchAndPickers()
                            syncStepFooter()
                        }
                    }
                }, onFailure = {})
            }
        }

        fun clearSelectionsForRuleChange() {
            selectedAnchorA = null
            selectedAnchorB = null
            pedigreeCollapseConfirmed = false
            sharedRelativePreferTreeB = false
            sharedRelativeReviewConfirmed = false
            marriagePrimaryIsSideB = false
            activeSpouseResolution = null
            populateStep2MatchAndPickers()
            syncStepFooter()
        }

        fun canCurrentUserEditTree(tree: FamilyTree?): Boolean {
            if (tree == null || tree.treeType == FamilyTree.TREE_TYPE_MERGED_CLAN) return false
            val uid = authHelper.getCurrentUserId().orEmpty()
            if (uid.isBlank()) return false
            return tree.ownerId.isBlank() ||
                tree.ownerId == uid ||
                allPersonalTrees.any { it.id == tree.id && (it.ownerId.isBlank() || it.ownerId == uid) }
        }

        fun reEvaluateMarriageAfterMemberReturn(anchorId: String, anchorIsSideB: Boolean) {
            val idA = sourceTreeA?.id.orEmpty()
            val idB = sourceTreeB?.id.orEmpty()
            var loadedA = idA.isBlank()
            var loadedB = idB.isBlank()

            fun finishReloadCheck() {
                if (!loadedA || !loadedB) return
                runOnUiThread {
                    if (isFinishing || isDestroyed || !wizardDialog.isShowing) return@runOnUiThread
                    val ownList = if (anchorIsSideB) personsB else personsA
                    val oppList = if (anchorIsSideB) personsA else personsB
                    val refreshedAnchor = ownList.firstOrNull { FamilyLinkValidator.isSameId(it.id, anchorId) }
                    if (refreshedAnchor == null) {
                        populateStep2MatchAndPickers()
                        syncStepFooter()
                        return@runOnUiThread
                    }
                    marriagePrimaryIsSideB = anchorIsSideB
                    val res = bridgeValidator.resolveRecordedSpouseForMarriageUnion(
                        anchor = refreshedAnchor,
                        ownTreeMembers = ownList,
                        oppositeTreeMembers = oppList
                    )
                    activeSpouseResolution = res
                    if (!anchorIsSideB) {
                        selectedAnchorA = refreshedAnchor
                        selectedAnchorB = if (res.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_EXACT ||
                            res.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_WITH_MISMATCH
                        ) {
                            res.matchedOppositePerson
                        } else {
                            null
                        }
                    } else {
                        selectedAnchorB = refreshedAnchor
                        selectedAnchorA = if (res.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_EXACT ||
                            res.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_WITH_MISMATCH
                        ) {
                            res.matchedOppositePerson
                        } else {
                            null
                        }
                    }
                    populateStep2MatchAndPickers()
                    syncStepFooter()
                    when (res.status) {
                        MergeBridgeValidator.SpouseMatchStatus.MATCHED_EXACT ->
                            KinTraceAlert.show(
                                this,
                                "Spouse created and matched with ${res.matchedOppositePerson?.firstName ?: "connecting tree"}!"
                            )
                        MergeBridgeValidator.SpouseMatchStatus.MATCHED_WITH_MISMATCH ->
                            KinTraceAlert.show(
                                this,
                                "Spouse matched, but ${res.mismatches.size} profile detail(s) differ. Please review the warning."
                            )
                        MergeBridgeValidator.SpouseMatchStatus.RECORDED_SPOUSE_NOT_IN_OTHER ->
                            KinTraceAlert.show(
                                this,
                                "Created spouse did not match anyone in the connecting tree. Tap 'Edit Recorded Spouse' to fix details."
                            )
                        MergeBridgeValidator.SpouseMatchStatus.NO_RECORDED_SPOUSE -> Unit
                    }
                }
            }

            if (idA.isNotBlank()) {
                firestoreHelper.getPersonsByTree(
                    idA,
                    onSuccess = { list ->
                        personsA = FirestoreHelper.planTreeDeduplication(list).cleanedMembers
                            .sortedBy { "${it.firstName} ${it.lastName}".lowercase() }
                        loadedA = true
                        finishReloadCheck()
                    },
                    onFailure = {
                        loadedA = true
                        finishReloadCheck()
                    }
                )
            }
            if (idB.isNotBlank()) {
                firestoreHelper.getPersonsByTree(
                    idB,
                    onSuccess = { list ->
                        personsB = FirestoreHelper.planTreeDeduplication(list).cleanedMembers
                            .sortedBy { "${it.firstName} ${it.lastName}".lowercase() }
                        loadedB = true
                        finishReloadCheck()
                    },
                    onFailure = {
                        loadedB = true
                        finishReloadCheck()
                    }
                )
            }
        }

        fun launchCreateSpouseFromBridge(anchor: Person, anchorIsSideB: Boolean) {
            val anchorTree = if (anchorIsSideB) sourceTreeB else sourceTreeA
            val oppositeTree = if (anchorIsSideB) sourceTreeA else sourceTreeB
            if (anchorTree == null || !canCurrentUserEditTree(anchorTree)) {
                KinTraceAlert.show(this, "You can only create a spouse inside a family tree you own.")
                return
            }
            onMergeBridgeMemberResult = { _ ->
                reEvaluateMarriageAfterMemberReturn(anchor.id, anchorIsSideB)
            }
            val intent = Intent(this, AddMemberActivity::class.java).apply {
                putExtra("TREE_ID", anchorTree.id)
                putExtra("treeId", anchorTree.id)
                putExtra("presetSpouseId", anchor.id)
                putExtra(AddMemberActivity.EXTRA_FROM_MERGE_BRIDGE, true)
                putExtra(AddMemberActivity.EXTRA_MERGE_BRIDGE_TARGET_TREE_NAME, oppositeTree?.name.orEmpty())
            }
            mergeBridgeMemberLauncher.launch(intent)
        }

        fun launchEditRecordedSpouseFromBridge(spouseCopy: Person, anchor: Person, anchorIsSideB: Boolean) {
            val anchorTree = if (anchorIsSideB) sourceTreeB else sourceTreeA
            if (anchorTree == null || !canCurrentUserEditTree(anchorTree)) {
                KinTraceAlert.show(this, "Only the tree owner can edit this spouse record.")
                return
            }
            onMergeBridgeMemberResult = { _ ->
                reEvaluateMarriageAfterMemberReturn(anchor.id, anchorIsSideB)
            }
            val intent = Intent(this, EditMemberActivity::class.java).apply {
                putExtra("personId", spouseCopy.id)
                putExtra("PERSON_ID", spouseCopy.id)
                putExtra("TREE_ID", anchorTree.id)
                putExtra("treeId", anchorTree.id)
            }
            mergeBridgeMemberLauncher.launch(intent)
        }

        fun showNoRecordedSpousePopup(anchor: Person, anchorIsSideB: Boolean) {
            val anchorTree = if (anchorIsSideB) sourceTreeB else sourceTreeA
            val otherTree = if (anchorIsSideB) sourceTreeA else sourceTreeB
            val anchorName = "${anchor.firstName} ${anchor.lastName}".trim()
            val treeName = anchorTree?.name ?: "this family tree"
            if (canCurrentUserEditTree(anchorTree)) {
                KinTraceModalDialog.Builder(this)
                    .setTitle("No Recorded Spouse Yet")
                    .setMessage(
                        "$anchorName does not have a recorded spouse inside $treeName yet.\n\n" +
                            "For Marriage Union, please create and link a spouse first. The new spouse will appear right away on the interactive family tree, and this bridge link stays open with no expiration."
                    )
                    .setPositiveButton("Create Spouse") { d, _ ->
                        d.dismiss()
                        launchCreateSpouseFromBridge(anchor, anchorIsSideB)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            } else {
                KinTraceModalDialog.Builder(this)
                    .setTitle("No Recorded Spouse Yet")
                    .setMessage(
                        "$anchorName does not have a recorded spouse in $treeName yet, and that tree belongs to another owner.\n\n" +
                            "Please pick your member in ${otherTree?.name ?: "your family tree"} first to create and link their spouse inside your own tree. Your bridge link stays open with no expiration."
                    )
                    .setPositiveButton("Understood", null)
                    .show()
            }
        }

        fun applyMarriageAnchorSelection(chosen: Person, isSideB: Boolean, showPopupIfMissing: Boolean) {
            marriagePrimaryIsSideB = isSideB
            val ownList = if (isSideB) personsB else personsA
            val oppList = if (isSideB) personsA else personsB
            val res = bridgeValidator.resolveRecordedSpouseForMarriageUnion(
                anchor = chosen,
                ownTreeMembers = ownList,
                oppositeTreeMembers = oppList
            )
            activeSpouseResolution = res
            val matched = if (res.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_EXACT ||
                res.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_WITH_MISMATCH
            ) {
                res.matchedOppositePerson
            } else {
                null
            }
            if (!isSideB) {
                selectedAnchorA = chosen
                selectedAnchorB = matched
            } else {
                selectedAnchorB = chosen
                selectedAnchorA = matched
            }
            pedigreeCollapseConfirmed = false
            populateStep2MatchAndPickers()
            syncStepFooter()
            if (res.status == MergeBridgeValidator.SpouseMatchStatus.NO_RECORDED_SPOUSE && showPopupIfMissing) {
                showNoRecordedSpousePopup(chosen, isSideB)
            }
        }

        btnSpouseCreateAction.setOnClickListener {
            val res = activeSpouseResolution ?: return@setOnClickListener
            launchCreateSpouseFromBridge(res.anchorPerson, marriagePrimaryIsSideB)
        }
        btnSpouseEditCopy.setOnClickListener {
            val res = activeSpouseResolution ?: return@setOnClickListener
            val copy = res.recordedSpouseInOwnTree ?: return@setOnClickListener
            launchEditRecordedSpouseFromBridge(copy, res.anchorPerson, marriagePrimaryIsSideB)
        }

        fun renderPersonalSourceCards() {
            personalSourceCardsContainer.removeAllViews()
            val excludeIds = if (isAppendMode) {
                appendTargetClan!!.effectiveSourceTreeIds().toSet()
            } else {
                setOfNotNull(sourceTreeA?.id)
            }
            val eligible = allPersonalTrees.filter { it.id !in excludeIds }
            if (eligible.isEmpty()) {
                tvSourceMineHint.text = if (isAppendMode) {
                    "All your personal trees are already inside this hub. Use Relative's Code above to invite an in-law or cousin's tree."
                } else {
                    "You only own one personal tree right now. Switch to Relative's Code above to connect with a spouse or cousin."
                }
                return
            }
            tvSourceMineHint.text = "Pick another family tree stored under your account."
            for (tree in eligible) {
                val isSelected = sourceTreeB?.id == tree.id
                val row = createSurfaceCard(
                    title = tree.name,
                    subtitle = "${tree.memberCount} recorded members"
                )
                if (isSelected) {
                    row.background = ContextCompat.getDrawable(this, R.drawable.bg_folio_button_accent_soft)
                }
                row.setOnClickListener {
                    sourceTreeB = tree
                    selectedAnchorB = null
                    pedigreeCollapseConfirmed = false
                    updateDefaultName()
                    refreshDuplicateGuard()
                    renderPersonalSourceCards()
                    loadMembersForWizard()
                    syncStepFooter()
                }
                personalSourceCardsContainer.addView(row)
            }
        }

        fun switchWizardSourceTab(toCodeTab: Boolean) {
            useShareCodeTab = toCodeTab
            val activeColor = ContextCompat.getColor(this, R.color.folio_accent)
            val idleColor = ContextCompat.getColor(this, R.color.folio_ink_secondary)
            tvTabSourceMine.setTextColor(if (!toCodeTab) activeColor else idleColor)
            tvTabSourceCode.setTextColor(if (toCodeTab) activeColor else idleColor)
            indicatorSourceMine.visibility = if (!toCodeTab) View.VISIBLE else View.INVISIBLE
            indicatorSourceCode.visibility = if (toCodeTab) View.VISIBLE else View.INVISIBLE
            layoutSourceMinePanel.visibility = if (!toCodeTab) View.VISIBLE else View.GONE
            layoutSourceCodePanel.visibility = if (toCodeTab) View.VISIBLE else View.GONE
            if (!toCodeTab) {
                if (sourceTreeB?.id == verifiedExternalTree?.id) sourceTreeB = null
                renderPersonalSourceCards()
            } else {
                sourceTreeB = verifiedExternalTree
            }
            refreshDuplicateGuard()
            syncStepFooter()
        }

        fun applyRequestState(req: ClanMergeRequest?) {
            val target = verifiedExternalTree
            layoutMergeRequestApproval.visibility = View.VISIBLE
            when {
                req == null || req.isExpired() || req.status == ClanMergeRequest.STATUS_REJECTED || req.status == ClanMergeRequest.STATUS_CANCELLED -> {
                    activeApprovedRequestId = null
                    activePendingRequestId = null
                    tvMergeRequestStatus.text = when {
                        req?.status == ClanMergeRequest.STATUS_REJECTED -> "Previous request was declined by the tree owner."
                        req?.isExpired() == true -> "Previous approval expired. Send a fresh request."
                        else -> "Owner approval is required before connecting '${target?.name ?: "this tree"}'."
                    }
                    btnSendMergeRequest.visibility = View.VISIBLE
                    btnCancelMergeRequest.visibility = View.GONE
                }
                req.status == ClanMergeRequest.STATUS_PENDING -> {
                    activeApprovedRequestId = null
                    activePendingRequestId = req.id
                    tvMergeRequestStatus.text = "Request sent — waiting for ${target?.ownerName?.ifBlank { "the tree owner" } ?: "the tree owner"} to approve."
                    btnSendMergeRequest.visibility = View.GONE
                    btnCancelMergeRequest.visibility = View.VISIBLE
                }
                req.canUnlockSynthesis() -> {
                    activeApprovedRequestId = req.id
                    activePendingRequestId = null
                    sourceTreeB = target
                    tvMergeRequestStatus.text = "Approved by owner! Tap Next to choose how you connect."
                    btnSendMergeRequest.visibility = View.GONE
                    btnCancelMergeRequest.visibility = View.GONE
                    updateDefaultName()
                    loadMembersForWizard()
                }
                req.status == ClanMergeRequest.STATUS_COMPLETED -> {
                    activeApprovedRequestId = null
                    activePendingRequestId = null
                    tvMergeRequestStatus.text = "This approval code has already been used."
                    btnSendMergeRequest.visibility = View.GONE
                    btnCancelMergeRequest.visibility = View.GONE
                }
            }
            syncStepFooter()
        }

        fun populateStep3Preview() {
            val a = selectedAnchorA ?: return
            val b = selectedAnchorB ?: return
            val treeAName = sourceTreeA?.name ?: "Tree A"
            val treeBName = sourceTreeB?.name ?: "Tree B"
            val modeNow = currentBridgeMode()

            tvPreviewExtraNote.visibility = View.GONE
            layoutSharedPreviewResultCard.visibility = View.GONE
            layoutSharedPreviewFoldRows.removeAllViews()
            layoutSharedPreviewFoldRows.visibility = View.GONE

            if (modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION ||
                modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR ||
                modeNow == MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE
            ) {
                layoutPreviewStandard.visibility = View.VISIBLE
                layoutPreviewCoParents.visibility = View.GONE
                tvPreviewRoleA.visibility = View.GONE
                tvPreviewRoleB.visibility = View.GONE

                tvPreviewVerifiedPill.text = "✓ ELIGIBLE BRIDGE VERIFIED"
                tvPreviewVerifiedPill.setBackgroundResource(R.drawable.bg_merge_pill_ok)
                tvPreviewVerifiedPill.setTextColor(ContextCompat.getColor(this, R.color.folio_ok_ink))

                tvPreviewNodeA.text = "${a.firstName} ${a.lastName}".trim()
                tvPreviewTreeA.text = treeAName
                tvPreviewNodeB.text = "${b.firstName} ${b.lastName}".trim()
                tvPreviewTreeB.text = treeBName
                tvPreviewBridgeBadge.text = when (modeNow) {
                    MergeBridgeValidator.BridgeMode.SPOUSAL_UNION -> "MARRIED (HUSBAND & WIFE)"
                    MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR -> "SAME RELATIVE (COMBINED INTO ONE)"
                    else -> "SIBLINGS"
                }
            } else {
                // PARENT & CHILD
                val proposedParent = if (parentIsTreeB) b else a
                val proposedChild = if (parentIsTreeB) a else b
                val parentTreeName = if (parentIsTreeB) treeBName else treeAName
                val childTreeName = if (parentIsTreeB) treeAName else treeBName
                val childTreePool = if (parentIsTreeB) personsA else personsB
                val isParentFemale = proposedParent.gender.equals("Female", ignoreCase = true)
                val pRoleWord = if (isParentFemale) "Mother" else "Father"

                val otherBioId = if (isParentFemale) {
                    proposedChild.effectiveBiologicalFatherId()
                } else {
                    proposedChild.effectiveBiologicalMotherId()
                }
                val otherBioParent = if (!parentIsAdoptive && !otherBioId.isNullOrBlank()) {
                    childTreePool.firstOrNull { FamilyLinkValidator.isSameId(it.id, otherBioId) }
                } else null

                if (!parentIsAdoptive && otherBioParent != null &&
                    !proposedParent.hasSpouseId(otherBioParent.id) &&
                    !otherBioParent.hasSpouseId(proposedParent.id)
                ) {
                    // Side-by-Side Co-Parent Preview (exact 1-to-1 match with prototype & live tree canvas!)
                    layoutPreviewStandard.visibility = View.GONE
                    layoutPreviewCoParents.visibility = View.VISIBLE

                    if (pedigreeCollapseConfirmed) {
                        tvPreviewVerifiedPill.text = "⚠ POLICY 1 VERIFIED"
                        tvPreviewVerifiedPill.setBackgroundResource(R.drawable.bg_merge_pill_danger)
                        tvPreviewVerifiedPill.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
                        tvCoParentMiddleBadge.text = "══ PEDIGREE COLLAPSE"
                        tvCoParentMiddleBadge.setBackgroundResource(R.drawable.bg_merge_pill_danger)
                        tvCoParentMiddleBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
                        tvPreviewExtraNote.visibility = View.VISIBLE
                        tvPreviewExtraNote.setBackgroundResource(R.drawable.bg_merge_guard_danger)
                        tvPreviewExtraNote.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
                        tvPreviewExtraNote.text = "Pedigree Collapse (Policy 1 Confirmed): Both biological parents connect above ${proposedChild.firstName} with double solid red lines (══) and no marriage link."
                    } else {
                        tvPreviewVerifiedPill.text = "✓ ELIGIBLE BRIDGE VERIFIED"
                        tvPreviewVerifiedPill.setBackgroundResource(R.drawable.bg_merge_pill_ok)
                        tvPreviewVerifiedPill.setTextColor(ContextCompat.getColor(this, R.color.folio_ok_ink))
                        tvCoParentMiddleBadge.text = "UNMARRIED"
                        tvCoParentMiddleBadge.setBackgroundResource(R.drawable.bg_merge_pill_copper)
                        tvCoParentMiddleBadge.setTextColor(ContextCompat.getColor(this, R.color.folio_accent))
                        tvPreviewExtraNote.visibility = View.VISIBLE
                        tvPreviewExtraNote.setBackgroundResource(R.drawable.bg_merge_guard_teal)
                        tvPreviewExtraNote.setTextColor(ContextCompat.getColor(this, R.color.folio_teal_ink))
                        tvPreviewExtraNote.text = "Unmarried Co-Parents: ${otherBioParent.firstName} and ${proposedParent.firstName} appear side-by-side above ${proposedChild.firstName} with no marriage line, and both family trees stay separate & foldable."
                    }

                    tvCoParentLeftRole.text = if (isParentFemale) "BIOLOGICAL FATHER" else "BIOLOGICAL MOTHER"
                    tvCoParentLeftName.text = "${otherBioParent.firstName} ${otherBioParent.lastName}".trim()
                    tvCoParentLeftTree.text = childTreeName

                    tvCoParentRightRole.text = "BIOLOGICAL ${pRoleWord.uppercase()}"
                    tvCoParentRightName.text = "${proposedParent.firstName} ${proposedParent.lastName}".trim()
                    tvCoParentRightTree.text = parentTreeName

                    tvCoParentChildName.text = "${proposedChild.firstName} ${proposedChild.lastName}".trim()
                    tvCoParentChildTree.text = childTreeName
                } else {
                    // Vertical Parent-on-Top -> Child-Below Preview
                    layoutPreviewStandard.visibility = View.VISIBLE
                    layoutPreviewCoParents.visibility = View.GONE
                    tvPreviewRoleA.visibility = View.VISIBLE
                    tvPreviewRoleB.visibility = View.VISIBLE

                    tvPreviewVerifiedPill.text = "✓ ELIGIBLE BRIDGE VERIFIED"
                    tvPreviewVerifiedPill.setBackgroundResource(R.drawable.bg_merge_pill_ok)
                    tvPreviewVerifiedPill.setTextColor(ContextCompat.getColor(this, R.color.folio_ok_ink))

                    tvPreviewRoleA.text = if (parentIsAdoptive) "ADOPTIVE ${pRoleWord.uppercase()}" else "BIOLOGICAL ${pRoleWord.uppercase()}"
                    tvPreviewNodeA.text = "${proposedParent.firstName} ${proposedParent.lastName}".trim()
                    tvPreviewTreeA.text = parentTreeName

                    tvPreviewBridgeBadge.text = if (parentIsAdoptive) {
                        "ADOPTIVE ${pRoleWord.uppercase()} → CHILD (DASHED LINE)"
                    } else {
                        "BIOLOGICAL ${pRoleWord.uppercase()} → CHILD"
                    }

                    tvPreviewRoleB.text = if (parentIsAdoptive) "ADOPTED CHILD" else "BIOLOGICAL CHILD"
                    tvPreviewNodeB.text = "${proposedChild.firstName} ${proposedChild.lastName}".trim()
                    tvPreviewTreeB.text = childTreeName

                    if (parentIsAdoptive) {
                        tvPreviewExtraNote.visibility = View.VISIBLE
                        tvPreviewExtraNote.setBackgroundResource(R.drawable.bg_merge_guard_teal)
                        tvPreviewExtraNote.setTextColor(ContextCompat.getColor(this, R.color.folio_teal_ink))
                        tvPreviewExtraNote.text = "Legal Adoption Bridge: Connects with a dashed adoptive line while keeping any recorded biological parents 100% untouched."
                    }
                }
            }

            if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR) {
                val rawSum = personsA.size + personsB.size
                tvPreviewCounts.text = "Simulating exact combined member count..."
                val snapA = personsA
                val snapB = personsB
                val srcAId = sourceTreeA?.id.orEmpty()
                val srcBId = sourceTreeB?.id.orEmpty()
                val prefB = sharedRelativePreferTreeB
                val allowRev = sharedRelativeReviewConfirmed
                val pGen = step3PreviewGen.incrementAndGet()
                wizardComputeExecutor.execute {
                    val sim = mergeSimulationEngine.simulate(
                        tree1Members = snapA,
                        tree2Members = snapB,
                        config = MergeSimulationEngine.BridgeConfig(
                            mode = MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR,
                            personAId = a.id,
                            personBId = b.id,
                            sourceTreeAId = srcAId,
                            sourceTreeBId = srcBId,
                            preferTreeBPrimary = prefB,
                            allowSharedRelativeReviewConfirmed = allowRev
                        )
                    )
                    runOnUiThread {
                        if (isFinishing || isDestroyed || !wizardDialog.isShowing || pGen != step3PreviewGen.get()) return@runOnUiThread
                        if (sim.isSafe) {
                            val keeperId = sim.createdBridgeRecord?.mergedPersonAId.orEmpty()
                            val mergedAnchor = sim.simulatedMembers.firstOrNull { FamilyLinkValidator.isSameId(it.id, keeperId) } ?: a
                            val foldedCount = sim.foldedRelatives.size.coerceAtLeast(1)
                            tvPreviewVerifiedPill.text = "✓ LIVE SIMULATION VERIFIED · 0 GHOSTS"
                            layoutSharedPreviewResultCard.visibility = View.VISIBLE
                            tvSharedPreviewResultName.text = listOf(mergedAnchor.firstName, mergedAnchor.middleName, mergedAnchor.lastName, mergedAnchor.suffix)
                                .map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
                            val vitalStr = if (!mergedAnchor.isLiving || mergedAnchor.deathDate.isNotBlank()) {
                                "Deceased${mergedAnchor.deathDate.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""}"
                            } else "Living"
                            val metaLines = mutableListOf(
                                "Status: $vitalStr · Born: ${mergedAnchor.birthDate.ifBlank { "—" }} · Place: ${mergedAnchor.birthPlace.ifBlank { "—" }}"
                            )
                            if (mergedAnchor.biography.isNotBlank()) {
                                metaLines.add("Bio: ${mergedAnchor.biography}")
                            }
                            tvSharedPreviewResultMeta.text = metaLines.joinToString("\n")

                            layoutSharedPreviewFoldRows.removeAllViews()
                            if (sim.foldedRelatives.isNotEmpty()) {
                                layoutSharedPreviewFoldRows.visibility = View.VISIBLE
                                for (fr in sim.foldedRelatives) {
                                    val row = LinearLayout(this).apply {
                                        orientation = LinearLayout.HORIZONTAL
                                        gravity = Gravity.CENTER_VERTICAL
                                        setBackgroundResource(R.drawable.bg_folio_surface)
                                        setPadding(dp(9), dp(5), dp(9), dp(5))
                                        layoutParams = LinearLayout.LayoutParams(
                                            LinearLayout.LayoutParams.MATCH_PARENT,
                                            LinearLayout.LayoutParams.WRAP_CONTENT
                                        ).apply { topMargin = dp(4) }
                                    }
                                    row.addView(TextView(this).apply {
                                        text = fr.roleLabel
                                        textSize = 10.5f
                                        setTypeface(typeface, Typeface.BOLD)
                                        setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
                                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
                                    })
                                    row.addView(TextView(this).apply {
                                        text = "${fr.nameA} + ${fr.nameB} → 1"
                                        textSize = 10.5f
                                        gravity = Gravity.END
                                        setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_secondary))
                                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
                                    })
                                    layoutSharedPreviewFoldRows.addView(row)
                                }
                            }
                            tvPreviewCounts.text = "$rawSum raw records → $foldedCount overlapping ${if (foldedCount == 1) "record" else "records"} folded cleanly → ${sim.simulatedMembers.size} unique members. Originals stay 100% untouched."
                        } else {
                            tvPreviewCounts.text = sim.blockReason ?: "Could not verify merge preview."
                        }
                    }
                }
            } else {
                val estTotal = personsA.size + personsB.size
                tvPreviewCounts.text = "~$estTotal members combined · Both original personal trees stay 100% untouched."
            }
        }

        // Source Tree A Picker (when user owns 2+ personal trees and not growing an existing hub or jumping from approval)
        if (!isAppendMode && !startedAtStep2FromApproval && allPersonalTrees.size >= 2) {
            cardSourceAPicker.visibility = View.VISIBLE
            val labels = allPersonalTrees.map { "${it.name} (${it.memberCount})" }
            spinnerSourceTreeA.setDarkAdapter(this, labels)
            val preIdx = allPersonalTrees.indexOfFirst { it.id == activeTreeId }.coerceAtLeast(0)
            spinnerSourceTreeA.setSelection(preIdx)
            sourceTreeA = allPersonalTrees[preIdx]
            spinnerSourceTreeA.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    sourceTreeA = allPersonalTrees.getOrNull(position)
                    selectedAnchorA = null
                    pedigreeCollapseConfirmed = false
                    if (sourceTreeB?.id == sourceTreeA?.id) sourceTreeB = null
                    updateDefaultName()
                    refreshDuplicateGuard()
                    renderPersonalSourceCards()
                    loadMembersForWizard()
                    syncStepFooter()
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }

        tabSourceMine.setOnClickListener { switchWizardSourceTab(false) }
        tabSourceCode.setOnClickListener { switchWizardSourceTab(true) }

        btnLookupInviteCode.setOnClickListener {
            val code = etInviteCode.text.toString().trim().uppercase()
            if (code.length != 6) {
                tvInviteCodeResult.visibility = View.VISIBLE
                tvInviteCodeResult.text = "Please enter the full 6-character Share Code."
                return@setOnClickListener
            }
            if (code == myActiveMergeCode) {
                tvInviteCodeResult.visibility = View.VISIBLE
                tvInviteCodeResult.text = "That is your own Share Code. Enter a relative's Share Code instead."
                return@setOnClickListener
            }
            btnLookupInviteCode.isEnabled = false
            tvInviteCodeResult.visibility = View.VISIBLE
            tvInviteCodeResult.text = "Looking up family tree..."

            firestoreHelper.findTreeByMergeInviteCode(
                code = code,
                onSuccess = { tree ->
                    runOnUiThread {
                        btnLookupInviteCode.isEnabled = true
                        if (tree == null || tree.id == sourceTreeA?.id) {
                            verifiedExternalTree = null
                            layoutMergeRequestApproval.visibility = View.GONE
                            tvInviteCodeResult.text = if (tree == null) "No family tree found for code $code." else "This matches your starting tree."
                            syncStepFooter()
                            return@runOnUiThread
                        }
                        verifiedExternalTree = tree
                        sourceTreeB = tree
                        tvInviteCodeResult.text = "Found: ${tree.name} (${tree.memberCount} members)"
                        refreshDuplicateGuard()
                        val uid = authHelper.getCurrentUserId().orEmpty()
                        val reqSourceId = sourceTreeA?.id.orEmpty()
                        firestoreHelper.findActiveClanMergeRequest(
                            requesterOwnerId = uid,
                            requesterTreeId = reqSourceId,
                            targetTreeId = tree.id,
                            onSuccess = { activeReq ->
                                runOnUiThread {
                                    if (activeReq != null) {
                                        requestRegistration?.remove()
                                        requestRegistration = firestoreHelper.listenToClanMergeRequest(activeReq.id) { liveReq ->
                                            runOnUiThread { if (liveReq != null) applyRequestState(liveReq) }
                                        }
                                    }
                                    applyRequestState(activeReq)
                                }
                            },
                            onFailure = { runOnUiThread { applyRequestState(null) } }
                        )
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        btnLookupInviteCode.isEnabled = true
                        tvInviteCodeResult.text = "Lookup failed: ${err.message}"
                    }
                }
            )
        }

        btnSendMergeRequest.setOnClickListener {
            val target = verifiedExternalTree ?: return@setOnClickListener
            val baseTree = sourceTreeA ?: return@setOnClickListener
            val uid = authHelper.getCurrentUserId().orEmpty()
            val uName = authHelper.getCurrentUser()?.displayName ?: "Owner"
            val req = ClanMergeRequest(
                code = etInviteCode.text.toString().trim().uppercase(),
                requesterTreeId = baseTree.id,
                requesterTreeName = baseTree.name,
                requesterOwnerId = uid,
                requesterOwnerName = uName,
                targetTreeId = target.id,
                targetTreeName = target.name,
                targetOwnerId = target.ownerId,
                targetOwnerName = target.ownerName
            )
            btnSendMergeRequest.isEnabled = false
            firestoreHelper.createClanMergeRequest(
                request = req,
                onSuccess = { created ->
                    runOnUiThread {
                        btnSendMergeRequest.isEnabled = true
                        KinTraceAlert.show(this, "Approval request sent to ${target.ownerName.ifBlank { "tree owner" }}.")
                        requestRegistration?.remove()
                        requestRegistration = firestoreHelper.listenToClanMergeRequest(created.id) { liveReq ->
                            runOnUiThread { if (liveReq != null) applyRequestState(liveReq) }
                        }
                        applyRequestState(created)
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        btnSendMergeRequest.isEnabled = true
                        KinTraceAlert.show(this, "Could not send request: ${err.message}")
                    }
                }
            )
        }

        btnCancelMergeRequest.setOnClickListener {
            val reqId = activePendingRequestId ?: return@setOnClickListener
            firestoreHelper.updateClanMergeRequestStatus(
                requestId = reqId,
                newStatus = ClanMergeRequest.STATUS_CANCELLED,
                onSuccess = { runOnUiThread { applyRequestState(null) } },
                onFailure = {}
            )
        }

        rgBridgeMode.setOnCheckedChangeListener { _, _ ->
            if (suppressModeReset) return@setOnCheckedChangeListener
            clearSelectionsForRuleChange()
        }
        btnParentKindBio.setOnClickListener {
            if (parentIsAdoptive) {
                parentIsAdoptive = false
                clearSelectionsForRuleChange()
            }
        }
        btnParentKindAdoptive.setOnClickListener {
            if (!parentIsAdoptive) {
                parentIsAdoptive = true
                clearSelectionsForRuleChange()
            }
        }
        btnSwapParentDirection.setOnClickListener {
            parentIsTreeB = !parentIsTreeB
            clearSelectionsForRuleChange()
        }
        btnSharedPrimaryA.setOnClickListener {
            if (sharedRelativePreferTreeB) {
                sharedRelativePreferTreeB = false
                populateStep2MatchAndPickers()
                syncStepFooter()
            }
        }
        btnSharedPrimaryB.setOnClickListener {
            if (!sharedRelativePreferTreeB) {
                sharedRelativePreferTreeB = true
                populateStep2MatchAndPickers()
                syncStepFooter()
            }
        }
        cardPickAnchorA.setOnClickListener {
            val modeNow = currentBridgeMode()
            val isLockedSideA = modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION &&
                marriagePrimaryIsSideB &&
                activeSpouseResolution != null &&
                (activeSpouseResolution!!.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_EXACT ||
                    activeSpouseResolution!!.status == MergeBridgeValidator.SpouseMatchStatus.MATCHED_WITH_MISMATCH)
            val allMembersMap = (personsA + personsB).filter { it.id.isNotBlank() }.associateBy { it.id.trim() }

            if (isLockedSideA) {
                val res = activeSpouseResolution!!
                val lockedPart = bridgeValidator.partitionLockedOppositeForRecordedSpouse(personsA, res)
                val anchorName = "${res.anchorPerson.firstName} ${res.anchorPerson.lastName}".trim()
                val matchedName = res.matchedOppositePerson?.let { "${it.firstName} ${it.lastName}".trim() } ?: "their spouse"
                showSmartFilteredMemberPicker(
                    treeName = sourceTreeA?.name ?: "Starting Tree",
                    partition = lockedPart,
                    currentlySelectedId = selectedAnchorA?.id,
                    allMembersMap = allMembersMap,
                    autoExpandExcluded = true,
                    emptyEligibleTitle = "No other relatives available (Spouse Locked)",
                    emptyEligibleSubtitle = "$anchorName already has $matchedName recorded as their spouse. All other relatives are restricted to prevent bigamy."
                ) { _, _ -> }
                return@setOnClickListener
            }

            // In Marriage Union AND Same Relative modes, allow picking/changing Side A freely (pass otherSelected = null so Change never traps!)
            val effectiveOtherForA = if (modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION || modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR) null else selectedAnchorB
            val partA = if (effectiveOtherForA == null && modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && latestPartGen == wizardComputeGen.get() && latestPartA.totalCount == personsA.size) {
                latestPartA
            } else if (effectiveOtherForA == selectedAnchorB && latestPartGen == wizardComputeGen.get() && latestPartA.totalCount == personsA.size) {
                latestPartA
            } else {
                bridgeValidator.partitionBridgeCandidates(
                    sideMembers = personsA,
                    oppositeMembers = personsB,
                    isSideA = true,
                    mode = modeNow,
                    parentIsTreeB = parentIsTreeB,
                    isAdoptiveParent = parentIsAdoptive,
                    otherSelected = effectiveOtherForA
                )
            }
            val emptyTitleA = if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR) "No matching relatives found" else "No eligible relatives found"
            val emptySubA = if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR) {
                "No person in ${sourceTreeA?.name ?: "this tree"} matches the other tree yet. To connect extended relatives like cousins, ensure a shared parent or grandparent is recorded in both trees — or use Parent & Child."
            } else {
                "Try switching between Biological / Adoptive, tapping Swap direction, or choosing a different bridge type."
            }
            showSmartFilteredMemberPicker(
                treeName = sourceTreeA?.name ?: "Starting Tree",
                partition = partA,
                currentlySelectedId = selectedAnchorA?.id,
                allMembersMap = allMembersMap,
                autoExpandExcluded = modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && partA.selectableCount == 0,
                emptyEligibleTitle = emptyTitleA,
                emptyEligibleSubtitle = emptySubA
            ) { chosen, confirmedPolicy1 ->
                if (modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION) {
                    applyMarriageAnchorSelection(chosen, isSideB = false, showPopupIfMissing = true)
                } else if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR) {
                    selectedAnchorA = chosen
                    pedigreeCollapseConfirmed = false
                    sharedRelativeReviewConfirmed = false
                    sharedRelativePreferTreeB = false
                    // Auto-fill Side B if exactly 1 clean or checkable match exists in Tree B!
                    val comb = LinkedHashMap<String, Person>()
                    personsA.forEach { if (it.id.isNotBlank()) comb[it.id.trim()] = it }
                    personsB.forEach { if (it.id.isNotBlank()) comb[it.id.trim()] = it }
                    val matchesB = personsB.filter { bCand ->
                        val r = bridgeValidator.validateSharedAncestor(chosen, bCand, comb)
                        r.isAllowed || r.requiresProfileReviewConfirmation
                    }
                    selectedAnchorB = if (matchesB.size == 1) matchesB.first() else null
                    populateStep2MatchAndPickers()
                    syncStepFooter()
                } else {
                    selectedAnchorA = chosen
                    pedigreeCollapseConfirmed = confirmedPolicy1
                    populateStep2MatchAndPickers()
                    syncStepFooter()
                }
            }
        }
        cardPickAnchorB.setOnClickListener {
            val modeNow = currentBridgeMode()
            val allMembersMap = (personsA + personsB).filter { it.id.isNotBlank() }.associateBy { it.id.trim() }

            if (modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION && !marriagePrimaryIsSideB && selectedAnchorA != null) {
                val res = activeSpouseResolution ?: bridgeValidator.resolveRecordedSpouseForMarriageUnion(
                    anchor = selectedAnchorA!!,
                    ownTreeMembers = personsA,
                    oppositeTreeMembers = personsB
                )
                activeSpouseResolution = res
                if (res.status == MergeBridgeValidator.SpouseMatchStatus.NO_RECORDED_SPOUSE) {
                    showNoRecordedSpousePopup(selectedAnchorA!!, anchorIsSideB = false)
                    return@setOnClickListener
                }
                val lockedPart = bridgeValidator.partitionLockedOppositeForRecordedSpouse(personsB, res)
                val anchorName = "${res.anchorPerson.firstName} ${res.anchorPerson.lastName}".trim()
                val matchedName = res.matchedOppositePerson?.let { "${it.firstName} ${it.lastName}".trim() }
                    ?: res.recordedSpouseInOwnTree?.let { "${it.firstName} ${it.lastName}".trim() }
                    ?: "their recorded spouse"
                showSmartFilteredMemberPicker(
                    treeName = sourceTreeB?.name ?: "Connecting Family",
                    partition = lockedPart,
                    currentlySelectedId = selectedAnchorB?.id,
                    allMembersMap = allMembersMap,
                    autoExpandExcluded = true,
                    emptyEligibleTitle = if (res.matchedOppositePerson != null) {
                        "No other relatives available (Spouse Locked)"
                    } else {
                        "No matching spouse found in ${sourceTreeB?.name ?: "this tree"}"
                    },
                    emptyEligibleSubtitle = if (res.matchedOppositePerson != null) {
                        "$anchorName already has $matchedName recorded as their spouse. All other relatives are restricted to prevent bigamy."
                    } else {
                        res.summary
                    }
                ) { _, _ -> }
                return@setOnClickListener
            }

            val effectiveOtherForB = if (modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION) null else selectedAnchorA
            val partB = if (effectiveOtherForB == selectedAnchorA && latestPartGen == wizardComputeGen.get() && latestPartB.totalCount == personsB.size) {
                latestPartB
            } else {
                bridgeValidator.partitionBridgeCandidates(
                    sideMembers = personsB,
                    oppositeMembers = personsA,
                    isSideA = false,
                    mode = modeNow,
                    parentIsTreeB = parentIsTreeB,
                    isAdoptiveParent = parentIsAdoptive,
                    otherSelected = effectiveOtherForB
                )
            }
            val emptyTitleB = if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR) "No matching relatives found" else "No eligible relatives found"
            val emptySubB = if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR) {
                "No person in ${sourceTreeB?.name ?: "this tree"} matches the other tree yet. To connect extended relatives like cousins, ensure a shared parent or grandparent is recorded in both trees — or use Parent & Child."
            } else {
                "Try switching between Biological / Adoptive, tapping Swap direction, or choosing a different bridge type."
            }
            showSmartFilteredMemberPicker(
                treeName = sourceTreeB?.name ?: "Connecting Family",
                partition = partB,
                currentlySelectedId = selectedAnchorB?.id,
                allMembersMap = allMembersMap,
                autoExpandExcluded = modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && partB.selectableCount == 0,
                emptyEligibleTitle = emptyTitleB,
                emptyEligibleSubtitle = emptySubB
            ) { chosen, confirmedPolicy1 ->
                if (modeNow == MergeBridgeValidator.BridgeMode.SPOUSAL_UNION) {
                    applyMarriageAnchorSelection(chosen, isSideB = true, showPopupIfMissing = true)
                } else {
                    selectedAnchorB = chosen
                    pedigreeCollapseConfirmed = confirmedPolicy1
                    if (modeNow == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR) {
                        sharedRelativeReviewConfirmed = false
                        sharedRelativePreferTreeB = false
                    }
                    populateStep2MatchAndPickers()
                    syncStepFooter()
                }
            }
        }

        view.findViewById<View>(R.id.btnWizardClose).setOnClickListener { wizardDialog.dismiss() }
        btnWizardBack.setOnClickListener {
            when {
                step == 0 -> wizardDialog.dismiss()
                step == 1 && startedAtStep2FromApproval -> wizardDialog.dismiss()
                else -> {
                    step--
                    if (step == 1) populateStep2MatchAndPickers()
                    syncStepFooter()
                }
            }
        }

        btnWizardNext.setOnClickListener {
            when (step) {
                0 -> {
                    step = 1
                    loadMembersForWizard()
                    populateStep2MatchAndPickers()
                    syncStepFooter()
                }
                1 -> {
                    step = 2
                    populateStep3Preview()
                    syncStepFooter()
                }
                2 -> {
                    val anchor1 = selectedAnchorA ?: return@setOnClickListener
                    val anchor2 = selectedAnchorB ?: return@setOnClickListener
                    val srcA = sourceTreeA ?: return@setOnClickListener
                    val srcB = sourceTreeB ?: return@setOnClickListener
                    val uid = authHelper.getCurrentUserId().orEmpty()
                    val uName = authHelper.getCurrentUser()?.displayName ?: "Owner"
                    val mode = currentBridgeMode()

                    progressBarSynthesis.visibility = View.VISIBLE
                    btnWizardNext.isEnabled = false
                    btnWizardBack.isEnabled = false

                    if (isAppendMode) {
                        firestoreHelper.appendFamilyToClanTree(
                            existingClan = appendTargetClan!!,
                            newSourceTree = srcB,
                            newSourceMembers = personsB,
                            bridgeMode = mode,
                            existingAnchorId = anchor1.id,
                            newAnchorId = anchor2.id,
                            parentIsNewTree = parentIsTreeB,
                            isAdoptiveParent = parentIsAdoptive,
                            allowPedigreeCollapseConfirmed = pedigreeCollapseConfirmed,
                            preferTreeBPrimary = sharedRelativePreferTreeB,
                            allowSharedRelativeReviewConfirmed = sharedRelativeReviewConfirmed,
                            currentUserId = uid,
                            onSuccess = { updatedClan ->
                                activeApprovedRequestId?.let {
                                    firestoreHelper.updateClanMergeRequestStatus(it, ClanMergeRequest.STATUS_COMPLETED, masterTreeId = updatedClan.id)
                                }
                                wizardDialog.dismiss()
                                activeClanId = updatedClan.id
                                refreshMergeRollbackBanner()
                                loadClanTrees {
                                    triggerCelebrationOverlay(
                                        title = "Family Added",
                                        subtitle = "${srcB.name} is now live inside ${updatedClan.name} with auto-sync.",
                                        leftLabel = "Hub",
                                        rightLabel = srcB.name.split(" ").firstOrNull() ?: "Added"
                                    )
                                }
                            },
                            onFailure = { err ->
                                progressBarSynthesis.visibility = View.GONE
                                btnWizardNext.isEnabled = true
                                btnWizardBack.isEnabled = true
                                KinTraceAlert.show(this, err.message ?: "Could not add family.")
                            }
                        )
                    } else {
                        val clanName = etMasterTreeName.text.toString().trim().ifBlank { "${srcA.name} – ${srcB.name}" }
                        val masterId = UUID.randomUUID().toString()
                        val cfg = MergeSimulationEngine.BridgeConfig(
                            mode = mode,
                            personAId = anchor1.id,
                            personBId = anchor2.id,
                            masterTreeId = masterId,
                            currentUserId = uid,
                            parentIsTreeB = parentIsTreeB,
                            isAdoptiveParent = parentIsAdoptive,
                            allowPedigreeCollapseConfirmed = pedigreeCollapseConfirmed,
                            sourceTreeAId = srcA.id,
                            sourceTreeBId = srcB.id,
                            preferTreeBPrimary = sharedRelativePreferTreeB,
                            allowSharedRelativeReviewConfirmed = sharedRelativeReviewConfirmed
                        )
                        Thread {
                            val sim = mergeSimulationEngine.simulate(personsA, personsB, cfg)
                            runOnUiThread {
                                if (!sim.isSafe) {
                                    progressBarSynthesis.visibility = View.GONE
                                    btnWizardNext.isEnabled = true
                                    btnWizardBack.isEnabled = true
                                    firestoreHelper.saveMergeCollision(
                                        MergeCollisionRecord(
                                            sourceTree1Id = srcA.id,
                                            sourceTree1Name = srcA.name,
                                            sourceTree2Id = srcB.id,
                                            sourceTree2Name = srcB.name,
                                            personAId = anchor1.id,
                                            personAName = "${anchor1.firstName} ${anchor1.lastName}".trim(),
                                            personBId = anchor2.id,
                                            personBName = "${anchor2.firstName} ${anchor2.lastName}".trim(),
                                            conflictType = "LINEAGE_COLLISION",
                                            conflictSummary = sim.blockReason.orEmpty(),
                                            conflictDetails = sim.blockReason.orEmpty(),
                                            escalatedBy = uName
                                        )
                                    )
                                    KinTraceAlert.warning(this, "Connection Blocked", sim.blockReason.orEmpty())
                                    return@runOnUiThread
                                }

                                val nowTs = System.currentTimeMillis()
                                val coOwners = listOf(srcA.ownerId, srcB.ownerId, uid).filter { it.isNotBlank() }.distinct()
                                val partnerId = listOf(srcB.ownerId, srcA.ownerId).firstOrNull { it.isNotBlank() && it != uid }
                                val partnerName = if (partnerId == srcB.ownerId) srcB.ownerName else srcA.ownerName
                                val cleanDesc = stripLeadingEmojis(sim.bridgeDescription)

                                val masterTree = FamilyTree(
                                    id = masterId,
                                    name = clanName,
                                    ownerId = uid,
                                    ownerName = uName,
                                    memberCount = sim.simulatedMembers.size,
                                    memberQuota = maxOf(srcA.effectiveQuota + srcB.effectiveQuota, sim.simulatedMembers.size + 50, 250),
                                    createdAt = nowTs,
                                    treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
                                    bridgeDescription = cleanDesc,
                                    sourceTree1Id = srcA.id,
                                    sourceTree2Id = srcB.id,
                                    coOwnerIds = coOwners,
                                    connectedSourceTreeIds = listOf(srcA.id, srcB.id).distinct(),
                                    connectedSourceNames = listOf(srcA.name, srcB.name).distinct(),
                                    bridgeMode = mode.name,
                                    bridgePersonAId = anchor1.id,
                                    bridgePersonBId = anchor2.id,
                                    bridgeParentIsTreeB = parentIsTreeB,
                                    bridgeParentIsAdoptive = parentIsAdoptive,
                                    bridgeAllowPedigreeCollapse = pedigreeCollapseConfirmed,
                                    bridgePreferTreeBPrimary = sharedRelativePreferTreeB,
                                    bridgeAllowSharedRelativeReview = sharedRelativeReviewConfirmed,
                                    bridgeHistory = listOfNotNull(cleanDesc.takeIf { it.isNotBlank() }),
                                    originalBridges = listOfNotNull(sim.createdBridgeRecord),
                                    updatedAt = nowTs,
                                    lastSyncedAt = nowTs
                                )

                                firestoreHelper.saveMasterTreeAndMembers(
                                    masterTree = masterTree,
                                    members = sim.simulatedMembers,
                                    partnerTreeOwnerId = partnerId,
                                    partnerTreeOwnerName = partnerName,
                                    onSuccess = { savedTree ->
                                        activeApprovedRequestId?.let {
                                            firestoreHelper.updateClanMergeRequestStatus(it, ClanMergeRequest.STATUS_COMPLETED, masterTreeId = savedTree.id)
                                        }
                                        firestoreHelper.saveMergeRollbackSnapshot(
                                            MergeRollbackSnapshot(
                                                ownerId = uid,
                                                snapshotType = MergeRollbackSnapshot.TYPE_CLAN_SYNTHESIS,
                                                titleSummary = "Combined ${savedTree.name}",
                                                synthesizedMasterTreeId = savedTree.id,
                                                synthesizedMasterTreeName = savedTree.name,
                                                sourceTree1Id = srcA.id,
                                                sourceTree1Name = srcA.name,
                                                sourceTree2Id = srcB.id,
                                                sourceTree2Name = srcB.name,
                                                combinedMemberCount = savedTree.memberCount,
                                                bridgeDescription = cleanDesc
                                            )
                                        )
                                        wizardDialog.dismiss()
                                        activeClanId = savedTree.id
                                        refreshMergeRollbackBanner()
                                        loadClanTrees {
                                            triggerCelebrationOverlay(
                                                title = "Families United",
                                                subtitle = "${savedTree.name} is ready with ${savedTree.memberCount} members and live auto-sync.",
                                                leftLabel = srcA.name.split(" ").firstOrNull() ?: "Tree A",
                                                rightLabel = srcB.name.split(" ").firstOrNull() ?: "Tree B"
                                            )
                                        }
                                    },
                                    onFailure = { err ->
                                        progressBarSynthesis.visibility = View.GONE
                                        btnWizardNext.isEnabled = true
                                        btnWizardBack.isEnabled = true
                                        KinTraceAlert.show(this, "Could not save combined clan: ${err.message}")
                                    }
                                )
                            }
                        }.start()
                    }
                }
            }
        }

        wizardDialog.setOnDismissListener {
            onMergeBridgeMemberResult = null
            requestRegistration?.remove()
            requestRegistration = null
            wizardComputeGen.incrementAndGet()
            wizardComputeExecutor.shutdownNow()
        }

        updateDefaultName()
        if (startedAtStep2FromApproval) {
            loadMembersForWizard()
            populateStep2MatchAndPickers()
            syncStepFooter()
        } else {
            switchWizardSourceTab(useShareCodeTab)
            loadMembersForWizard()
        }
        wizardDialog.show()
    }

    private fun validateSelectedBridge(
        mode: MergeBridgeValidator.BridgeMode,
        anchorA: Person?,
        anchorB: Person?,
        personsA: List<Person>,
        personsB: List<Person>,
        parentIsTreeB: Boolean,
        isAdoptiveParent: Boolean = false,
        allowPedigreeCollapseConfirmed: Boolean = false,
        allowSharedRelativeReviewConfirmed: Boolean = false,
        preferTreeBPrimary: Boolean = false,
        guard: LiveFieldGuardView
    ): Boolean {
        if (anchorA == null || anchorB == null) {
            guard.clearQuietly(null)
            return false
        }
        val combined = LinkedHashMap<String, Person>()
        personsA.forEach { if (it.id.isNotBlank()) combined[it.id.trim()] = it }
        personsB.forEach { if (it.id.isNotBlank()) combined[it.id.trim()] = it }

        val validator = MergeBridgeValidator(MarriageValidationEngine(minimumSpouseAge = 18))
        val res = when (mode) {
            MergeBridgeValidator.BridgeMode.SPOUSAL_UNION -> validator.validateSpousalUnion(anchorA, anchorB, combined)
            MergeBridgeValidator.BridgeMode.PARENT_CHILD -> {
                val p = if (parentIsTreeB) anchorB else anchorA
                val c = if (parentIsTreeB) anchorA else anchorB
                validator.validateParentChildLink(
                    proposedParent = p,
                    proposedChild = c,
                    combinedMap = combined,
                    isAdoptiveParent = isAdoptiveParent,
                    allowPedigreeCollapseConfirmed = allowPedigreeCollapseConfirmed
                )
            }
            MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR -> validator.validateSharedAncestor(
                personA = anchorA,
                personB = anchorB,
                combinedMap = combined,
                allowProfileReviewConfirmed = allowSharedRelativeReviewConfirmed,
                preferTreeBPrimary = preferTreeBPrimary
            )
            MergeBridgeValidator.BridgeMode.SIBLING_LINEAGE -> validator.validateSiblingBridge(anchorA, anchorB, combined)
        }
        return if (!res.isAllowed) {
            if (mode == MergeBridgeValidator.BridgeMode.SHARED_ANCESTOR && res.requiresProfileReviewConfirmation) {
                // Inline warm-amber Same Relative card handles confirmation cleanly without duplicate red error box
                guard.clearQuietly(null)
                return false
            }
            guard.showIssue(
                MemberFormLiveValidator.FieldValidationIssue(
                    fieldKey = "clanAnchor",
                    stepIndex = 2,
                    severity = MemberFormLiveValidator.GuardSeverity.BLOCKING,
                    title = if (res.requiresPedigreeCollapseConfirmation) "Policy 1 Confirmation Required" else "Connection Blocked",
                    badge = if (res.requiresPedigreeCollapseConfirmation) "Pedigree Collapse" else "Rule",
                    message = stripLeadingEmojis(res.reason)
                )
            )
            false
        } else {
            guard.clearQuietly(null)
            true
        }
    }

    // =========================================================================
    // SMART 3-TIER FILTERED MEMBER PICKER (ELIGIBLE · POLICY 1 · WHY HIDDEN?)
    // =========================================================================

    private fun showSmartFilteredMemberPicker(
        treeName: String,
        partition: MergeBridgeValidator.BridgeCandidatePartition,
        currentlySelectedId: String?,
        allMembersMap: Map<String, Person>,
        autoExpandExcluded: Boolean = false,
        emptyEligibleTitle: String = "No eligible relatives found",
        emptyEligibleSubtitle: String = "Try switching between Biological / Adoptive, tapping Swap direction, or choosing a different bridge type.",
        onChosen: (Person, Boolean) -> Unit
    ) {
        if (partition.totalCount == 0) {
            KinTraceAlert.show(this, "No members found in $treeName yet.")
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_bg))
        }

        // Subtitle summary matching prototype: "X selectable · Y hidden by rules"
        root.addView(TextView(this).apply {
            text = "${partition.selectableCount} selectable · ${partition.excluded.size} hidden by rules"
            textSize = 11.5f
            setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_secondary))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

        val etSearch = EditText(this).apply {
            hint = "Search eligible relatives..."
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
            setHintTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_muted))
            background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_folio_tonal_chip)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isSingleLine = true
        }
        root.addView(etSearch)

        val listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(4))
        }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(360)
            )
            addView(listLayout)
        }
        root.addView(scroll)

        val pickerDialog = KinTraceModalDialog.Builder(this)
            .setTitle("Eligible from $treeName")
            .setView(root)
            .setNegativeButton("Close", null)
            .create()

        var showExcludedDrawer = autoExpandExcluded

        fun buildMemberSubtitle(p: Person): String {
            val parts = mutableListOf<String>()
            if (p.gender.isNotBlank()) parts.add(p.gender)
            val status = p.maritalStatus.ifBlank { "Single" }
            val spouseName = p.spouseId?.trim()?.takeIf { it.isNotBlank() }?.let { sid ->
                allMembersMap[sid]?.let { sp -> "${sp.firstName} ${sp.lastName}".trim() }
            }
            val statusStr = if (!spouseName.isNullOrBlank() && status.equals("Married", ignoreCase = true)) {
                "$status ($spouseName)"
            } else status
            parts.add(statusStr)
            val dYear = if (!p.isLiving) FamilyLinkValidator.extractYear(p.deathDate) else null
            parts.add(if (p.isLiving) "Living" else if (dYear != null) "Deceased ($dYear)" else "Deceased")
            return parts.joinToString(" · ")
        }

        fun matchesQuery(p: Person, q: String): Boolean {
            if (q.isEmpty()) return true
            return "${p.firstName} ${p.middleName} ${p.lastName} ${p.birthDate} ${p.maritalStatus}".lowercase().contains(q)
        }

        fun populateFiltered(query: String) {
            listLayout.removeAllViews()
            val q = query.trim().lowercase()
            val elHits = partition.eligible.filter { matchesQuery(it.person, q) }.take(80)
            val rvHits = partition.review.filter { matchesQuery(it.person, q) }.take(40)
            val exHits = partition.excluded.filter { matchesQuery(it.person, q) }.take(80)

            // Tier 1: Eligible rows
            for (ev in elHits) {
                val p = ev.person
                val isSelected = !currentlySelectedId.isNullOrBlank() && FamilyLinkValidator.isSameId(currentlySelectedId, p.id)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = ContextCompat.getDrawable(
                        this@MergeBranchesActivity,
                        if (isSelected) R.drawable.bg_merge_card_selected else R.drawable.bg_merge_picker_row
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(7) }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        pickerDialog.dismiss()
                        onChosen(p, false)
                    }
                }
                val leftCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(8)
                    }
                }
                leftCol.addView(TextView(this).apply {
                    text = formatMemberLine(p)
                    textSize = 13f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
                })
                leftCol.addView(TextView(this).apply {
                    text = buildMemberSubtitle(p)
                    textSize = 10.5f
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_secondary))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(2) }
                })
                val badgeChip = TextView(this).apply {
                    text = ev.badge.ifBlank { "Eligible" }
                    textSize = 9.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ok_ink))
                    background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_merge_pill_ok)
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    maxLines = 2
                }
                row.addView(leftCol)
                row.addView(badgeChip)
                listLayout.addView(row)
            }

            // Tier 2: Warm Amber Review rows (either Same Relative Slight-Difference Check OR Policy 1 Pedigree Collapse)
            for (ev in rvHits) {
                val p = ev.person
                val isProfileCheck = ev.tier == MergeBridgeValidator.CandidateTier.PROFILE_REVIEW
                val isSelected = !currentlySelectedId.isNullOrBlank() && FamilyLinkValidator.isSameId(currentlySelectedId, p.id)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = ContextCompat.getDrawable(
                        this@MergeBranchesActivity,
                        if (isSelected) R.drawable.bg_merge_card_selected else R.drawable.bg_merge_card_review
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(7) }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        pickerDialog.dismiss()
                        if (isProfileCheck) {
                            onChosen(p, false)
                        } else {
                            showPedigreeCollapseConfirmDialog(
                                promptText = ev.reviewPrompt.ifBlank {
                                    "These biological parents are closely related. Under Philippine Family Law (Articles 37 & 38), marriage is strictly prohibited and will NOT be created.\n\nIf a real biological child was born from this union, KinTrace will record the child so bloodline percentages stay accurate — tagged as PEDIGREE COLLAPSE with double solid red lines (══)."
                                }
                            ) {
                                onChosen(p, true)
                            }
                        }
                    }
                }
                val leftCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(8)
                    }
                }
                leftCol.addView(TextView(this).apply {
                    text = formatMemberLine(p)
                    textSize = 13f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
                })
                leftCol.addView(TextView(this).apply {
                    text = if (isProfileCheck) {
                        ev.reason.ifBlank { "Slight profile difference — check & confirm on Step 2" }
                    } else {
                        "Requires Policy 1 confirmation (No marriage)"
                    }
                    textSize = 10.5f
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_warn_ink))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(2) }
                })
                val warnChip = TextView(this).apply {
                    text = if (isProfileCheck) {
                        ev.badge.ifBlank { "Check Details" }
                    } else {
                        ev.badge.ifBlank { "⚠ Close Relative (Pedigree Collapse)" }
                    }
                    textSize = 9.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(
                        ContextCompat.getColor(
                            this@MergeBranchesActivity,
                            if (isProfileCheck) R.color.folio_warn_ink else R.color.folio_danger
                        )
                    )
                    background = ContextCompat.getDrawable(
                        this@MergeBranchesActivity,
                        if (isProfileCheck) R.drawable.bg_merge_pill_warn else R.drawable.bg_merge_pill_danger
                    )
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    maxLines = 2
                }
                row.addView(leftCol)
                row.addView(warnChip)
                listLayout.addView(row)
            }

            if (elHits.isEmpty() && rvHits.isEmpty()) {
                val emptyCard = createSurfaceCard(
                    emptyEligibleTitle,
                    emptyEligibleSubtitle
                )
                listLayout.addView(emptyCard)
            }

            // Tier 3: Collapsible "Why were X relatives hidden?" / "Restricted Members" Drawer
            if (exHits.isNotEmpty()) {
                val toggleRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_merge_excluded_toggle)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6); bottomMargin = dp(6) }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        showExcludedDrawer = !showExcludedDrawer
                        populateFiltered(etSearch.text?.toString().orEmpty())
                    }
                }
                toggleRow.addView(TextView(this).apply {
                    val countWord = if (exHits.size == 1) "relative" else "relatives"
                    text = if (autoExpandExcluded && elHits.isEmpty() && rvHits.isEmpty()) {
                        "Restricted Members (${exHits.size})"
                    } else {
                        "Why were ${exHits.size} $countWord hidden?"
                    }
                    textSize = 11.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_secondary))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                toggleRow.addView(TextView(this).apply {
                    text = if (showExcludedDrawer) "Hide ▲" else "Show ▼"
                    textSize = 11.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_accent))
                })
                listLayout.addView(toggleRow)

                if (showExcludedDrawer) {
                    for (ev in exHits) {
                        val p = ev.person
                        val blockedCard = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            alpha = 0.75f
                            setPadding(dp(11), dp(9), dp(11), dp(9))
                            background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_merge_card_blocked)
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(6) }
                        }
                        blockedCard.addView(TextView(this).apply {
                            text = formatMemberLine(p)
                            textSize = 12.5f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
                        })
                        blockedCard.addView(TextView(this).apply {
                            text = ev.reason.ifBlank { "Ineligible for this bridge type" }
                            textSize = 10f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_danger))
                            background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_merge_reason_chip)
                            setPadding(dp(8), dp(3), dp(8), dp(3))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(4) }
                        })
                        listLayout.addView(blockedCard)
                    }
                }
            }
        }

        populateFiltered("")
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                populateFiltered(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        pickerDialog.show()
    }

    private fun showPedigreeCollapseConfirmDialog(
        promptText: String,
        onConfirmed: () -> Unit
    ) {
        KinTraceModalDialog.Builder(this)
            .setKicker("POLICY 1 · LEGALLY UNACCEPTABLE UNION")
            .setTitle("Close Family Parents Detected")
            .setMessage(promptText)
            .setDanger(true)
            .setPositiveButton("Confirm Real Biological Child (No Marriage)") { _, _ ->
                onConfirmed()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // =========================================================================
    // INTRA-TREE BRANCH CONNECTOR (PRE-FILLED WITH DETECTED FLOATING ANCHOR)
    // =========================================================================

    private fun showConnectBranchesDialog(preselectedAnchor: Person?) {
        if (currentTreePersons.size < 2) {
            KinTraceAlert.show(this, "At least 2 members are required to connect internal branches.")
            return
        }

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_connect_branches, null)
        val dialog = KinTraceModalDialog.Builder(this).setView(dialogView).create()

        val spinnerA = dialogView.findViewById<Spinner>(R.id.spinnerBranchMemberA)
        val spinnerB = dialogView.findViewById<Spinner>(R.id.spinnerBranchMemberB)
        val spinnerConn = dialogView.findViewById<Spinner>(R.id.spinnerConnectionType)
        val layoutCycleWarning = dialogView.findViewById<LinearLayout>(R.id.layoutCycleWarning)
        val guardBranch = dialogView.findViewById<LiveFieldGuardView?>(R.id.guardBranchConnection)
        val btnConfirm = dialogView.findViewById<Button>(R.id.btnConfirmConnect)
        val btnCancel = dialogView.findViewById<Button>(R.id.btnCancelConnect)

        layoutCycleWarning.visibility = View.GONE
        var wasConnectBlocked = false
        var hasEvaluatedOnce = false

        val names = currentTreePersons.map { formatMemberLine(it) }
        spinnerA.setDarkAdapter(this, names)
        spinnerB.setDarkAdapter(this, names)

        val anchorIdx = preselectedAnchor?.let { anchor ->
            currentTreePersons.indexOfFirst { FamilyLinkValidator.isSameId(it.id, anchor.id) }
        }?.takeIf { it >= 0 } ?: 0
        spinnerA.setSelection(anchorIdx)

        val otherIdx = if (anchorIdx == 0 && currentTreePersons.size > 1) 1 else 0
        spinnerB.setSelection(otherIdx)

        val connOptions = listOf(
            "Spouse (Marital Union)",
            "Member A is Father of Member B",
            "Member A is Mother of Member B",
            "Member A is Child of Member B"
        )
        spinnerConn.setDarkAdapter(this, connOptions)

        fun showBlocked(
            title: String,
            message: String,
            targetView: View,
            forcePulse: Boolean
        ): Boolean {
            layoutCycleWarning.visibility = View.GONE
            guardBranch?.showIssue(
                MemberFormLiveValidator.FieldValidationIssue(
                    fieldKey = "branchConnection",
                    stepIndex = 1,
                    severity = MemberFormLiveValidator.GuardSeverity.BLOCKING,
                    title = title,
                    badge = "Blocked",
                    message = message
                ),
                targetFieldView = targetView,
                forcePulse = forcePulse
            )
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                button = btnConfirm,
                isBlocked = true,
                normalLabel = "Establish Connection",
                blockedLabel = "Resolve Conflict",
                wasBlockedBefore = wasConnectBlocked
            )
            wasConnectBlocked = true
            hasEvaluatedOnce = true
            return false
        }

        fun validateConnection(forcePulse: Boolean = false): Boolean {
            val idxA = spinnerA.selectedItemPosition
            val idxB = spinnerB.selectedItemPosition
            val connPos = spinnerConn.selectedItemPosition
            if (idxA < 0 || idxB < 0 || idxA == idxB) {
                return showBlocked("Select Two Different Members", "Pick two separate members to link.", spinnerB, forcePulse)
            }
            val pA = currentTreePersons[idxA]
            val pB = currentTreePersons[idxB]
            val treeMap = currentTreePersons.associateBy { it.id }
            val centralService = FamilyRelationshipService()

            when (connPos) {
                0 -> {
                    val sRes = centralService.checkProposedRelationship(
                        FamilyRelationshipService.ProposedRelationshipType.SPOUSE,
                        pA.id, pB.id, treeMap
                    )
                    if (!sRes.isAllowed) return showBlocked("Prohibited Spouse Link", sRes.reason, spinnerConn, forcePulse)
                    val sCheck = FamilyLinkValidator.validateSpouse(pA, pB, currentTreePersons)
                    if (!sCheck.isValid) return showBlocked("Prohibited Spouse Link", sCheck.errors.firstOrNull()?.message ?: "Invalid link", spinnerConn, forcePulse)
                }
                1 -> {
                    if (pA.gender.equals("Female", ignoreCase = true)) {
                        return showBlocked("Gender Mismatch", "${pA.firstName} is listed as Female.", spinnerA, forcePulse)
                    }
                    val fRes = centralService.checkProposedRelationship(
                        FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT,
                        pB.id, pA.id, treeMap, FamilyRelationshipService.ParentRole.FATHER
                    )
                    if (!fRes.isAllowed) return showBlocked("Invalid Parent Link", fRes.reason, spinnerConn, forcePulse)
                    val check = FamilyLinkValidator.validateParentChild(pA, pB, "father", currentTreePersons)
                    if (!check.isValid) return showBlocked("Invalid Parent Link", check.errors.firstOrNull()?.message ?: "Invalid link", spinnerConn, forcePulse)
                }
                2 -> {
                    if (pA.gender.equals("Male", ignoreCase = true)) {
                        return showBlocked("Gender Mismatch", "${pA.firstName} is listed as Male.", spinnerA, forcePulse)
                    }
                    val mRes = centralService.checkProposedRelationship(
                        FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT,
                        pB.id, pA.id, treeMap, FamilyRelationshipService.ParentRole.MOTHER
                    )
                    if (!mRes.isAllowed) return showBlocked("Invalid Parent Link", mRes.reason, spinnerConn, forcePulse)
                    val check = FamilyLinkValidator.validateParentChild(pA, pB, "mother", currentTreePersons)
                    if (!check.isValid) return showBlocked("Invalid Parent Link", check.errors.firstOrNull()?.message ?: "Invalid link", spinnerConn, forcePulse)
                }
                3 -> {
                    val isFemaleB = pB.gender.equals("Female", ignoreCase = true)
                    val isMaleB = pB.gender.equals("Male", ignoreCase = true)
                    if (!isFemaleB && !isMaleB) {
                        return showBlocked("Parent Gender Required", "Set ${pB.firstName}'s gender first.", spinnerB, forcePulse)
                    }
                    val roleStr = if (isFemaleB) "mother" else "father"
                    val roleEnum = if (isFemaleB) FamilyRelationshipService.ParentRole.MOTHER else FamilyRelationshipService.ParentRole.FATHER
                    val cRes = centralService.checkProposedRelationship(
                        FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT,
                        pA.id, pB.id, treeMap, roleEnum
                    )
                    if (!cRes.isAllowed) return showBlocked("Invalid Child Link", cRes.reason, spinnerConn, forcePulse)
                    val check = FamilyLinkValidator.validateParentChild(pB, pA, roleStr, currentTreePersons)
                    if (!check.isValid) return showBlocked("Invalid Child Link", check.errors.firstOrNull()?.message ?: "Invalid link", spinnerConn, forcePulse)
                }
            }

            layoutCycleWarning.visibility = View.GONE
            LiveGuardMotionHelper.restoreFieldBackground(spinnerA)
            LiveGuardMotionHelper.restoreFieldBackground(spinnerB)
            if (hasEvaluatedOnce && wasConnectBlocked) {
                guardBranch?.showVerifiedAndCollapse("Connection Feasible", "Branches can link safely.", spinnerConn)
            } else {
                guardBranch?.clearQuietly(spinnerConn)
            }
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                btnConfirm, false, "Establish Connection", "Resolve Conflict", wasConnectBlocked
            )
            wasConnectBlocked = false
            hasEvaluatedOnce = true
            return true
        }

        val listener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                validateConnection()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        spinnerA.onItemSelectedListener = listener
        spinnerB.onItemSelectedListener = listener
        spinnerConn.onItemSelectedListener = listener
        validateConnection()

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnConfirm.setOnClickListener {
            if (!validateConnection(forcePulse = true)) return@setOnClickListener
            val pA = currentTreePersons[spinnerA.selectedItemPosition]
            val pB = currentTreePersons[spinnerB.selectedItemPosition]
            val connPos = spinnerConn.selectedItemPosition
            btnConfirm.isEnabled = false
            btnConfirm.text = "Connecting..."

            val uid = authHelper.getCurrentUserId().orEmpty()
            val connDesc = "${pA.firstName} ${pA.lastName} <-> ${pB.firstName} ${pB.lastName}"
            val intraSnapshot = MergeRollbackSnapshot(
                ownerId = uid,
                snapshotType = MergeRollbackSnapshot.TYPE_INTRA_BRANCH,
                titleSummary = "Connected $connDesc",
                bridgeDescription = connDesc,
                intraTreeId = activeTreeId,
                previousPersonA = pA.copy(),
                previousPersonB = pB.copy()
            )
            val onMutationFailure: (Exception) -> Unit = { err ->
                dialog.dismiss()
                if (err is FirestoreHelper.ConcurrentLinkConflictException) {
                    LinkIntegrityShieldDialogs.showConcurrentConflictSheet(this, err.message.orEmpty()) {
                        loadPersonalTreesAndMembers()
                    }
                } else {
                    KinTraceAlert.show(this, err.message ?: "Could not save branch connection.")
                }
            }
            val onMutationSuccess: () -> Unit = {
                firestoreHelper.saveMergeRollbackSnapshot(intraSnapshot, onSuccess = { refreshMergeRollbackBanner() })
                dialog.dismiss()
                loadPersonalTreesAndMembers()
                closeSubScreen()
                triggerCelebrationOverlay(
                    title = "Branch Reconnected",
                    subtitle = "$connDesc is now linked into your family tree.",
                    leftLabel = pA.firstName,
                    rightLabel = pB.firstName
                )
            }

            when (connPos) {
                0 -> firestoreHelper.updateSpouse(pA.id, pB.id, "Married", onSuccess = onMutationSuccess, onFailure = onMutationFailure)
                1 -> {
                    val updatedB = pB.copy(fatherId = pA.id, fatherRelationshipType = "Biological")
                    firestoreHelper.updatePerson(updatedB, {
                        CentralTreeSynchronizer.getInstance().notifyParentChildChanged(updatedB, pA, "father")
                        onMutationSuccess()
                    }, onMutationFailure)
                }
                2 -> {
                    val updatedB = pB.copy(motherId = pA.id, motherRelationshipType = "Biological")
                    firestoreHelper.updatePerson(updatedB, {
                        CentralTreeSynchronizer.getInstance().notifyParentChildChanged(updatedB, pA, "mother")
                        onMutationSuccess()
                    }, onMutationFailure)
                }
                else -> {
                    val updatedA = if (pB.gender.equals("Female", ignoreCase = true)) {
                        pA.copy(motherId = pB.id, motherRelationshipType = "Biological")
                    } else {
                        pA.copy(fatherId = pB.id, fatherRelationshipType = "Biological")
                    }
                    firestoreHelper.updatePerson(updatedA, {
                        CentralTreeSynchronizer.getInstance().notifyParentChildChanged(updatedA, pB, "parent")
                        onMutationSuccess()
                    }, onMutationFailure)
                }
            }
        }
        dialog.show()
    }

    // =========================================================================
    // SMALL REUSABLE VIEW HELPERS
    // =========================================================================

    private fun createSurfaceCard(title: String, subtitle: String): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MergeBranchesActivity, R.drawable.bg_folio_surface)
            elevation = dp(5).toFloat()
            setPadding(dp(18), dp(16), dp(18), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        applyWarmShadow(card, accentShadow = false)
        card.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink))
        })
        if (subtitle.isNotBlank()) {
            card.addView(TextView(this).apply {
                text = subtitle
                textSize = 12.5f
                setLineSpacing(dp(3).toFloat(), 1f)
                setTextColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_ink_secondary))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(5) }
            })
        }
        return card
    }

    private fun createActionButton(label: String, primary: Boolean, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(
                ContextCompat.getColor(
                    this@MergeBranchesActivity,
                    if (primary) R.color.folio_accent_ink else R.color.folio_ink
                )
            )
            background = ContextCompat.getDrawable(
                this@MergeBranchesActivity,
                if (primary) R.drawable.bg_folio_button_primary else R.drawable.bg_folio_button_tonal
            )
            setPadding(dp(12), dp(8), dp(12), dp(8))
            isClickable = true
            isFocusable = true
            attachSpringPress(this, 0.96f)
            setOnClickListener { onClick() }
        }
    }

    private fun applyWarmShadow(view: View?, accentShadow: Boolean) {
        if (view == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val spotRes = if (accentShadow) R.color.folio_shadow_accent else R.color.folio_shadow_spot
        view.outlineSpotShadowColor = ContextCompat.getColor(this, spotRes)
        view.outlineAmbientShadowColor = ContextCompat.getColor(this, R.color.folio_shadow_ambient)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachSpringPress(view: View?, pressedScale: Float = 0.96f) {
        if (view == null) return
        view.setOnTouchListener { v, event ->
            if (!animatorsEnabled()) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(pressedScale)
                        .scaleY(pressedScale)
                        .setDuration(90L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(OvershootInterpolator(1.3f))
                        .start()
                }
            }
            false
        }
    }

    private fun createHairlineDivider(): View {
        return View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@MergeBranchesActivity, R.color.folio_divider))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                1
            ).apply {
                marginStart = dp(64)
                marginEnd = dp(16)
            }
        }
    }

    private fun formatMemberLine(person: Person): String {
        val fullName = "${person.firstName} ${person.lastName}".trim().ifBlank { "Unnamed Member" }
        val year = FamilyLinkValidator.extractYear(person.birthDate)
        return if (year != null) "$fullName (b. $year)" else fullName
    }

    private fun formatRelativeTime(timestampMs: Long, prefix: String): String {
        val diffMins = ((System.currentTimeMillis() - timestampMs) / 60_000L).coerceAtLeast(0L)
        return when {
            diffMins < 1L -> "$prefix just now"
            diffMins < 60L -> "$prefix ${diffMins}m ago"
            diffMins < 1440L -> "$prefix ${diffMins / 60L}h ago"
            else -> "$prefix ${diffMins / 1440L}d ago"
        }
    }

    private fun stripLeadingEmojis(raw: String): String {
        return raw.trim()
            .replace(Regex("""^[\p{So}\p{Cn}\uFE0F\u200D\s]+"""), "")
            .trim()
    }

    private fun applySafeEdgeInsets(targetView: View?) {
        targetView ?: return
        ViewCompat.setOnApplyWindowInsetsListener(targetView) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(targetView)
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
