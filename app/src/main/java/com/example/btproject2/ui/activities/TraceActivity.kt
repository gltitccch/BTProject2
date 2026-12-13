package com.example.btproject2.ui.activities

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.education.EducationalContentRepository
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.ChildLinkingEligibilityEngine
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.GenerationExplorerState
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine.TraceDirection
import com.example.btproject2.engine.RelationshipExplainer
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.sync.ActiveTreeAccessGuard
import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.SyncEventListener
import com.example.btproject2.sync.TreeSyncEvent
import com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet
import com.example.btproject2.ui.navigation.FloatingNavigationCoordinator
import com.example.btproject2.ui.views.GenerationBloodlineCanvasView
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.GenderMedallionPalette
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceSpotlightManager
import com.example.btproject2.utils.NetworkStateMonitor
import com.example.btproject2.utils.TreePreferences
import com.example.btproject2.utils.TreePrivacyPolicyEngine
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Trace Bloodline — Generation-by-Generation Biological Bloodline Explorer (Direction 1).
 *
 * Implements 1-to-1 parity with approved Prototype v6:
 * - Screen 1 (Guided Start): Calm 1-person picker, conditional Descendants ↓ | Ascendants ↑
 *   direction switcher, generation preview tiles, primary Trace CTA, and Civil Code scale card.
 * - Screen 2 (Live Animated Map): Tree-parity GenerationBloodlineCanvasView with cumulative
 *   Civil Code Arts. 963-966 lighting (Parents & Full Siblings lit in All mode, 0% in-laws hidden),
 *   tap-to-isolate dimming, working Camera Following (All + Single Target + Replay),
 *   live 0.5x / 1x / 2x speed selector, smart Filter-Pill 2-column Member & Focus pickers
 *   (zero Quick Picks), and upgraded "How They Are Connected" Story Sheet with full Tree & PDF handoffs.
 */
class TraceActivity : AppCompatActivity(), SyncEventListener {

    override val subscriberKey: String
        get() = "TraceActivity_$treeId"

    override val screenType: AffectedScreen
        get() = AffectedScreen.RELATIONSHIP_PATH

    override val interestedTreeId: String?
        get() = treeId.ifBlank { null }

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()
    private val bloodlineTracer = BloodlineTracer()
    private val accessGuard = ActiveTreeAccessGuard()
    private val buildExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var treeId: String = ""
    private var familyMembers: List<Person> = emptyList()
    private var explorerState: GenerationExplorerState? = null
    private var isMapScreenOpen: Boolean = false
    private var launchedWithPreselection: Boolean = false
    private var openedStorybookDirectly: Boolean = false
    private var hasAppliedInitialIntent: Boolean = false

    // User-selected explorer parameters (preserved across live Firestore syncs)
    private var selectedAnchorId: String = ""
    private var selectedDirection: TraceDirection? = null
    private var selectedGenDepth: Int? = null
    private var focusedTargetId: String? = null // null == "ALL"

    // Privacy & Viewer state
    private var isViewer: Boolean = true
    private var effectiveRole: TreePrivacyPolicyEngine.EffectiveTreeRole =
        TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
    private var treePrivacy: PrivacySettings = PrivacySettings()
    private var lastLoggedTracePairKey: String = ""
    private val lastPlatformTraceLogMs = HashMap<String, Long>()
    private var pendingNonBioDeepLinkTrace: com.example.btproject2.models.TraceResult? = null

    // Playback scrubber user-drag guard & live-sync resume guard
    private var isScrubbingSeekBar: Boolean = false
    private var hasStoppedSinceStart: Boolean = false

    // Views — Screen 1 (Start)
    private lateinit var screenStart: View
    private lateinit var screenMap: View
    private lateinit var layoutEmptyOrLoading: View
    private lateinit var progressTraceLoading: ProgressBar
    private lateinit var tvEmptyTitle: TextView
    private lateinit var tvEmptySub: TextView
    private lateinit var layoutStartForm: View
    private lateinit var btnBack: TextView
    private lateinit var tvStartMedallion: TextView
    private lateinit var ivStartMedallionPhoto: ImageView
    private lateinit var tvStartMemberName: TextView
    private lateinit var tvStartMemberMeta: TextView
    private lateinit var tvStartDirLbl: TextView
    private lateinit var layoutStartDirSeg: View
    private lateinit var btnStartDirDown: TextView
    private lateinit var btnStartDirUp: TextView
    private lateinit var tvStartGenLbl: TextView
    private lateinit var layoutStartGenGrid: LinearLayout
    private lateinit var btnTraceCta: TextView

    // Views — Screen 2 (Live Animated Map)
    private lateinit var btnMapBack: View
    private lateinit var tvMapAnchorAv: TextView
    private lateinit var tvMapAnchorName: TextView
    private lateinit var layoutMapDirRow: View
    private lateinit var btnMapDirDown: TextView
    private lateinit var btnMapDirUp: TextView
    private lateinit var layoutMapGenBar: LinearLayout
    private lateinit var tvFocusVal: TextView
    private lateinit var tvNarrStep: TextView
    private lateinit var tvNarrTag: TextView
    private lateinit var tvNarrTitle: TextView
    private lateinit var tvNarrBody: TextView
    private lateinit var bloodlineCanvas: GenerationBloodlineCanvasView
    private lateinit var btnCamFollow: View
    private lateinit var tvCamFollow: TextView
    private lateinit var viewCamDot: View
    private lateinit var layoutPlaybackBar: View
    private lateinit var btnPlayPause: TextView
    private lateinit var seekPlayback: SeekBar
    private lateinit var btnSpeed05: TextView
    private lateinit var btnSpeed10: TextView
    private lateinit var btnSpeed20: TextView
    private lateinit var btnSkipAnim: TextView
    private lateinit var tvDockTitle: TextView
    private lateinit var tvDockSub: TextView
    private lateinit var btnHowConnected: TextView
    private lateinit var btnDockTraceFromTarget: TextView
    private lateinit var layoutDockBadges: LinearLayout
    private lateinit var layoutTraceBacktrackBar: View
    private lateinit var btnTraceBackPrev: TextView
    private lateinit var btnTraceBackStart: TextView
    private lateinit var layoutBrokenLinkStrip: LinearLayout
    private lateinit var tvBrokenLinkStripText: TextView

    // Pure in-memory navigation history for instant double-tap / dock node switching (read-only viewing QoL)
    private val anchorHistory = com.example.btproject2.engine.TraceAnchorHistoryStack()

    private val networkListener: (NetworkStateMonitor.NetworkState) -> Unit = { netState ->
        FloatingNavigationCoordinator.updateNetworkState(this, netState) {
            loadFamilyTree(forceRefresh = true)
        }
    }

    private data class ScaleInfo(val title: String, val badge: String, val copy: String)

    private val scaleCards = listOf(
        ScaleInfo(
            title = "2nd Gen (Parents & Full Siblings)",
            badge = "1st–2nd Deg · 50%",
            copy = "Parents pass 50% biological blood to each child; full siblings share both parents (2nd Civil Degree, 50% blood)."
        ),
        ScaleInfo(
            title = "3rd Gen (Grandparents, Aunts/Uncles & 1st Cousins)",
            badge = "2nd–4th Deg",
            copy = "Under Civil Code Art. 966, climbing to your Grandparents unlocks Aunts, Uncles (3rd Degree, 25%) and First Cousins (4th Degree, 12.5%)."
        ),
        ScaleInfo(
            title = "4th Gen (Great-Grandparents & 2nd Cousins)",
            badge = "3rd–6th Deg",
            copy = "Climbing to Great-Grandparents unlocks Great-Aunts & Great-Uncles (4th Degree, 12.5%), 1st Cousins Once Removed (5th Degree, 6.25%), and 2nd Cousins (6th Degree, 3.125%)."
        ),
        ScaleInfo(
            title = "0% Blood In-Laws (Auto-Hidden)",
            badge = "Affinity · Excluded",
            copy = "Spouses of aunts, uncles, or cousins share 0% biological blood with you, so KinTrace automatically hides them from your bloodline map."
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_trace)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)

        launchedWithPreselection = hasIncomingPreselection(intent)

        bindViews()
        setupNavigationAndCallbacks()
        setupDegreeScaleCard()
        setupCanvasCallbacks()
        setupStartAndMapListeners()
        loadTreeRoleAndPrivacy()
        loadFamilyTree(forceRefresh = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val incomingTree = intent.getStringExtra("TREE_ID") ?: intent.getStringExtra("treeId")
        if (!incomingTree.isNullOrBlank() && incomingTree != treeId) {
            treeId = incomingTree
            hasAppliedInitialIntent = false
            loadTreeRoleAndPrivacy()
            loadFamilyTree(forceRefresh = true)
            return
        }
        if (hasIncomingPreselection(intent) || intent.getBooleanExtra("OPEN_STORYBOOK", false)) {
            launchedWithPreselection = hasIncomingPreselection(intent)
            openedStorybookDirectly = intent.getBooleanExtra("OPEN_STORYBOOK", false)
            btnBack.visibility = if (launchedWithPreselection) View.VISIBLE else View.GONE
            hasAppliedInitialIntent = false
            if (familyMembers.isNotEmpty()) {
                applyInitialIntentSelection(familyMembers)
            }
        }
    }

    private fun hasIncomingPreselection(inIntent: Intent?): Boolean {
        if (inIntent == null) return false
        return !inIntent.getStringExtra("preselectedPersonA").isNullOrBlank() ||
            !inIntent.getStringExtra("personAId").isNullOrBlank() ||
            !inIntent.getStringExtra("preselectedPersonB").isNullOrBlank() ||
            !inIntent.getStringExtra("personBId").isNullOrBlank()
    }

    private fun bindViews() {
        screenStart = findViewById(R.id.screenStart)
        screenMap = findViewById(R.id.screenMap)
        layoutEmptyOrLoading = findViewById(R.id.layoutEmptyOrLoading)
        progressTraceLoading = findViewById(R.id.progressTraceLoading)
        tvEmptyTitle = findViewById(R.id.tvEmptyTitle)
        tvEmptySub = findViewById(R.id.tvEmptySub)
        layoutStartForm = findViewById(R.id.layoutStartForm)

        btnBack = findViewById(R.id.btnBack)
        btnBack.visibility = if (launchedWithPreselection) View.VISIBLE else View.GONE

        tvStartMedallion = findViewById(R.id.tvStartMedallion)
        ivStartMedallionPhoto = findViewById(R.id.ivStartMedallionPhoto)
        tvStartMemberName = findViewById(R.id.tvStartMemberName)
        tvStartMemberMeta = findViewById(R.id.tvStartMemberMeta)
        tvStartDirLbl = findViewById(R.id.tvStartDirLbl)
        layoutStartDirSeg = findViewById(R.id.layoutStartDirSeg)
        btnStartDirDown = findViewById(R.id.btnModeCompare)
        btnStartDirUp = findViewById(R.id.btnModeRadar)
        tvStartGenLbl = findViewById(R.id.tvStartGenLbl)
        layoutStartGenGrid = findViewById(R.id.layoutStartGenGrid)
        btnTraceCta = findViewById(R.id.btnTrace)

        btnMapBack = findViewById(R.id.btnMapBack)
        tvMapAnchorAv = findViewById(R.id.tvMapAnchorAv)
        tvMapAnchorName = findViewById(R.id.tvMapAnchorName)
        layoutMapDirRow = findViewById(R.id.layoutMapDirRow)
        btnMapDirDown = findViewById(R.id.btnMapDirDown)
        btnMapDirUp = findViewById(R.id.btnMapDirUp)
        layoutMapGenBar = findViewById(R.id.layoutMapGenBar)
        tvFocusVal = findViewById(R.id.tvFocusVal)
        tvNarrStep = findViewById(R.id.tvNarrStep)
        tvNarrTag = findViewById(R.id.tvNarrTag)
        tvNarrTitle = findViewById(R.id.tvNarrTitle)
        tvNarrBody = findViewById(R.id.tvNarrBody)
        bloodlineCanvas = findViewById(R.id.generationBloodlineCanvas)
        btnCamFollow = findViewById(R.id.btnCamFollow)
        tvCamFollow = findViewById(R.id.tvCamFollow)
        viewCamDot = findViewById(R.id.viewCamDot)
        layoutPlaybackBar = findViewById(R.id.layoutPlaybackBar)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        seekPlayback = findViewById(R.id.seekPlayback)
        btnSpeed05 = findViewById(R.id.btnSpeed05)
        btnSpeed10 = findViewById(R.id.btnSpeed10)
        btnSpeed20 = findViewById(R.id.btnSpeed20)
        btnSkipAnim = findViewById(R.id.btnSkipAnim)
        tvDockTitle = findViewById(R.id.tvDockTitle)
        tvDockSub = findViewById(R.id.tvDockSub)
        btnHowConnected = findViewById(R.id.btnHowConnected)
        btnDockTraceFromTarget = findViewById(R.id.btnDockTraceFromTarget)
        layoutDockBadges = findViewById(R.id.layoutDockBadges)
        layoutTraceBacktrackBar = findViewById(R.id.layoutTraceBacktrackBar)
        btnTraceBackPrev = findViewById(R.id.btnTraceBackPrev)
        btnTraceBackStart = findViewById(R.id.btnTraceBackStart)
        layoutBrokenLinkStrip = findViewById(R.id.layoutBrokenLinkStrip)
        tvBrokenLinkStripText = findViewById(R.id.tvBrokenLinkStripText)

        AdaptiveLayoutHelper.applySerifHeading(
            findViewById(R.id.tvTraceHeaderTitle),
            findViewById(R.id.tvTraceDegreeScaleTitle)
        )
    }

    private fun setupNavigationAndCallbacks() {
        btnBack.setOnClickListener {
            if (isMapScreenOpen && !openedStorybookDirectly) showStartScreen() else finish()
        }
        btnMapBack.setOnClickListener {
            if (openedStorybookDirectly) finish() else showStartScreen()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isMapScreenOpen && !openedStorybookDirectly) {
                    showStartScreen()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        findViewById<View>(R.id.btnQuickAssistTrace)?.setOnClickListener {
            KinTraceQuickAssistBottomSheet.newInstance(
                EducationalContentRepository.QuickAssistContext.TRACE
            ).show(supportFragmentManager, "QuickAssistTrace")
        }

        FloatingNavigationCoordinator.setup(
            activity = this,
            activeTab = FloatingNavigationCoordinator.NavTab.TRACE,
            treeIdProvider = { treeId },
            onProfileClicked = {
                startActivity(Intent(this, HomeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                })
            }
        )
    }

    private fun setupDegreeScaleCard() {
        val pills = listOf(
            Triple(R.id.scalePill0, R.id.tvScalePct0, R.id.tvScaleLbl0),
            Triple(R.id.scalePill1, R.id.tvScalePct1, R.id.tvScaleLbl1),
            Triple(R.id.scalePill2, R.id.tvScalePct2, R.id.tvScaleLbl2),
            Triple(R.id.scalePill3, R.id.tvScalePct3, R.id.tvScaleLbl3)
        )
        val tvTitle = findViewById<TextView>(R.id.tvTraceDegreeScaleTitle)
        val tvBadge = findViewById<TextView>(R.id.tvScaleBadge)
        val tvCopy = findViewById<TextView>(R.id.tvScaleCopy)

        fun selectScale(idx: Int) {
            val info = scaleCards[idx]
            tvTitle.text = info.title
            tvBadge.text = info.badge
            tvCopy.text = info.copy
            val accCol = ContextCompat.getColor(this, R.color.pillar_accent)
            val inkCol = ContextCompat.getColor(this, R.color.pillar_ink)
            val ink2Col = ContextCompat.getColor(this, R.color.pillar_ink_2)
            pills.forEachIndexed { i, (boxId, pctId, lblId) ->
                val isAct = (i == idx)
                findViewById<View>(boxId).setBackgroundResource(
                    if (isAct) R.drawable.bg_trace_v6_tile_active else R.drawable.bg_trace_v6_tile
                )
                findViewById<TextView>(pctId).setTextColor(if (isAct) accCol else inkCol)
                findViewById<TextView>(lblId).setTextColor(if (isAct) accCol else ink2Col)
            }
        }

        pills.forEachIndexed { idx, (boxId, _, _) ->
            findViewById<View>(boxId).setOnClickListener { selectScale(idx) }
        }
        selectScale(1) // Default to 3rd Gen (Grandparents, Aunts/Uncles & 1st Cousins)
    }

    private fun setupCanvasCallbacks() {
        bloodlineCanvas.onNodeTapped = { tappedNode ->
            val st = explorerState
            if (st != null) {
                when {
                    tappedNode.isAnchor -> {
                        if (focusedTargetId != null) {
                            focusedTargetId = null
                            rebuildExplorerState(restartAnimation = true)
                        }
                    }
                    tappedNode.isCoParentSpouse -> {
                        val spName = displayName(tappedNode.person)
                        KinTraceAlert.show(
                            this,
                            "$spName is ${st.anchor.firstName}'s married spouse (0% biological blood). Double-tap to trace ${tappedNode.person.firstName}'s bloodline."
                        )
                    }
                    else -> {
                        focusedTargetId = tappedNode.person.id
                        rebuildExplorerState(restartAnimation = true)
                    }
                }
            }
        }

        bloodlineCanvas.onNodeDoubleTapped = { tappedNode ->
            if (!tappedNode.isAnchor) {
                switchTraceAnchorFromCanvas(
                    targetPerson = tappedNode.person,
                    pushHistory = true,
                    isSpouseCrossover = tappedNode.isCoParentSpouse
                )
            }
        }

        bloodlineCanvas.onCameraFollowChanged = { isFollowing ->
            syncCameraFollowHud(isFollowing)
        }

        bloodlineCanvas.onAnimationProgressChanged = { progress, currStage, totalStages, isPlaying ->
            if (!isScrubbingSeekBar) {
                seekPlayback.progress = (progress * 1000f).toInt().coerceIn(0, 1000)
            }
            btnPlayPause.text = when {
                isPlaying -> "Pause"
                progress >= 0.995f -> "Replay"
                else -> "Resume"
            }
            updateLiveNarration(progress, currStage, totalStages)
        }
    }

    private fun setupStartAndMapListeners() {
        findViewById<View>(R.id.cardSelectPersonA).setOnClickListener { openMemberPickerSheet() }
        findViewById<View>(R.id.btnMapAnchorPill).setOnClickListener { openMemberPickerSheet() }
        findViewById<View>(R.id.btnFocusMenu).setOnClickListener { openFocusPickerSheet() }
        findViewById<View>(R.id.cardExplainDock).setOnClickListener { openExplainBottomSheet() }
        btnTraceBackPrev.setOnClickListener {
            val prevId = anchorHistory.popPrevious() ?: return@setOnClickListener
            val prevPerson = familyMembers.firstOrNull { it.id == prevId }
            if (prevPerson != null) {
                switchTraceAnchorFromCanvas(prevPerson, pushHistory = false)
            } else {
                renderBacktrackBar()
            }
        }
        btnTraceBackStart.setOnClickListener {
            val startId = anchorHistory.jumpToStart() ?: return@setOnClickListener
            val startPerson = familyMembers.firstOrNull { it.id == startId }
            if (startPerson != null) {
                switchTraceAnchorFromCanvas(startPerson, pushHistory = false)
            } else {
                renderBacktrackBar()
            }
        }

        btnStartDirDown.setOnClickListener { switchDirection(TraceDirection.DESCENDANTS, inMap = false) }
        btnStartDirUp.setOnClickListener { switchDirection(TraceDirection.ASCENDANTS, inMap = false) }
        btnMapDirDown.setOnClickListener { switchDirection(TraceDirection.DESCENDANTS, inMap = true) }
        btnMapDirUp.setOnClickListener { switchDirection(TraceDirection.ASCENDANTS, inMap = true) }

        btnTraceCta.setOnClickListener {
            if (explorerState == null) return@setOnClickListener
            showMapScreen(restartAnimation = true)
        }

        // Top map tools: Tree highlight handoff & Official Report / PDF handoff
        findViewById<View>(R.id.btnMapTree).setOnClickListener { openViewOnFullTree() }
        findViewById<View>(R.id.btnMapReport).setOnClickListener {
            val st = explorerState ?: return@setOnClickListener
            if (st.focusedTargetId != null) {
                openOfficialPdfReport(st.anchor.id, st.focusedTargetId)
            } else {
                openExplainBottomSheet()
            }
        }

        // Canvas HUD: Camera Following toggle & Zoom controls
        findViewById<com.example.btproject2.ui.views.AlwaysVisibleLegendBarView>(R.id.alwaysVisibleTraceLegendBar)?.onOpenFullLegend = {
            com.example.btproject2.ui.dialogs.TreeLegendBottomSheetHelper.show(this)
        }
        btnCamFollow.setOnClickListener {
            bloodlineCanvas.toggleCameraFollowing()
            syncCameraFollowHud(bloodlineCanvas.isCameraFollowing())
        }
        findViewById<View>(R.id.btnZoomOut).setOnClickListener { bloodlineCanvas.zoomBy(1.22f) }
        findViewById<View>(R.id.btnZoomFit).setOnClickListener { bloodlineCanvas.fitEntireTree() }
        findViewById<View>(R.id.btnZoomIn).setOnClickListener { bloodlineCanvas.zoomBy(0.82f) }

        // Playback Bar: Pause/Replay, Scrubber, 0.5x | 1x | 2x Speed, Skip
        btnPlayPause.setOnClickListener { bloodlineCanvas.togglePlayPause() }
        btnSkipAnim.setOnClickListener { bloodlineCanvas.skipToEnd() }
        btnSpeed05.setOnClickListener { setPlaybackSpeedUi(0.5f) }
        btnSpeed10.setOnClickListener { setPlaybackSpeedUi(1.0f) }
        btnSpeed20.setOnClickListener { setPlaybackSpeedUi(2.0f) }

        seekPlayback.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    bloodlineCanvas.scrubTo(progress / 1000f)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isScrubbingSeekBar = true
            }
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isScrubbingSeekBar = false
            }
        })
    }

    private fun setPlaybackSpeedUi(speed: Float) {
        bloodlineCanvas.setPlaySpeed(speed)
        val acc = ContextCompat.getColor(this, R.color.pillar_accent)
        val ink2 = ContextCompat.getColor(this, R.color.pillar_ink_2)
        listOf(btnSpeed05 to 0.5f, btnSpeed10 to 1.0f, btnSpeed20 to 2.0f).forEach { (btn, v) ->
            val act = kotlin.math.abs(speed - v) < 0.05f
            btn.setBackgroundResource(if (act) R.drawable.bg_trace_v6_speed_active else 0)
            btn.setTextColor(if (act) acc else ink2)
        }
        val lbl = if (speed == 0.5f) "0.5x" else if (speed == 2.0f) "2x" else "1x"
        KinTraceAlert.show(this, "Playback speed: $lbl")
    }

    private fun syncCameraFollowHud(isFollowing: Boolean) {
        btnCamFollow.setBackgroundResource(
            if (isFollowing) R.drawable.bg_trace_v6_hud_pill_active else R.drawable.bg_trace_v6_hud_pill
        )
        tvCamFollow.text = if (isFollowing) "Camera Following" else "Free Pan / Zoom"
        tvCamFollow.setTextColor(
            ContextCompat.getColor(this, if (isFollowing) R.color.pillar_accent else R.color.pillar_ink_2)
        )
        viewCamDot.alpha = if (isFollowing) 1f else 0.35f
    }

    private fun switchDirection(newDir: TraceDirection, inMap: Boolean) {
        if (selectedDirection == newDir) return
        selectedDirection = newDir
        selectedGenDepth = null // Default to max depth for the newly chosen direction
        focusedTargetId = null
        rebuildExplorerState(restartAnimation = inMap)
    }

    // ==================== LIFECYCLE, LIVE SYNC & DATA LOADING ====================

    override fun onStart() {
        super.onStart()
        NetworkStateMonitor.startMonitoring(this)
        NetworkStateMonitor.addListener(networkListener)
        if (treeId.isNotBlank()) {
            CentralTreeSynchronizer.getInstance().startRealtimeListener(treeId)
        }
        CentralTreeSynchronizer.getInstance().registerListener(this)
        val effectiveTreeId = treeId.ifBlank { TreePreferences.getActiveTreeId(this) }
        accessGuard.attach(this, effectiveTreeId) { recreate() }
    }

    override fun onStop() {
        hasStoppedSinceStart = true
        accessGuard.detach()
        CentralTreeSynchronizer.getInstance().unregisterListener(this)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        FloatingNavigationCoordinator.updateGuideCrestVisibility(this)
        bloodlineCanvas.refreshThemeColors()
        syncWithLatestActiveTreeAndCache()
        if (!isMapScreenOpen && familyMembers.isNotEmpty()) {
            KinTraceSpotlightManager.showTutorialIfNotSeen(
                this,
                KinTraceSpotlightManager.TutorialFeatureKey.TRACE_BLOODLINE,
                treeId = treeId
            )
        }
    }

    private fun computeMembersSyncSignature(members: List<Person>): String {
        if (members.isEmpty()) return ""
        return members.sortedBy { it.id }.joinToString(";") { p ->
            "${p.id}|${p.firstName}|${p.lastName}|${p.fatherId.orEmpty()}|${p.motherId.orEmpty()}|" +
                "${p.spouseId.orEmpty()}|${p.fatherRelationshipType}|${p.motherRelationshipType}|" +
                "${p.isVerifiedConsanguineousBirth}|${p.formerSpouseIds.joinToString(",")}|${p.birthDate}"
        }
    }

    private fun syncWithLatestActiveTreeAndCache() {
        val activePrefTreeId = TreePreferences.getActiveTreeId(this)
        if (!launchedWithPreselection && activePrefTreeId.isNotBlank() && activePrefTreeId != treeId) {
            treeId = activePrefTreeId
            hasAppliedInitialIntent = false
            selectedAnchorId = ""
            selectedDirection = null
            selectedGenDepth = null
            focusedTargetId = null
            anchorHistory.clear()
            CentralTreeSynchronizer.getInstance().startRealtimeListener(treeId)
            accessGuard.detach()
            accessGuard.attach(this, treeId) { recreate() }
            loadTreeRoleAndPrivacy()
            loadFamilyTree(forceRefresh = true)
            return
        }

        if (treeId.isBlank()) return
        val cached = FirestoreHelper.getCachedPersons(treeId)
        val currentSig = computeMembersSyncSignature(familyMembers)
        if (!cached.isNullOrEmpty() && computeMembersSyncSignature(cached) != currentSig) {
            onFamilyMembersLoaded(cached, isRealtimeUpdate = true)
        }
        if (hasStoppedSinceStart) {
            hasStoppedSinceStart = false
            firestoreHelper.loadEntireTree(
                treeId = treeId,
                onSuccess = { personMap ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        val freshList = personMap.values.toList()
                        if (computeMembersSyncSignature(freshList) != computeMembersSyncSignature(familyMembers)) {
                            onFamilyMembersLoaded(freshList, isRealtimeUpdate = true)
                        }
                    }
                },
                onFailure = {}
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        buildExecutor.shutdownNow()
        NetworkStateMonitor.removeListener(networkListener)
    }

    override fun onSyncEvent(event: TreeSyncEvent) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val cached = FirestoreHelper.getCachedPersons(treeId) ?: return@runOnUiThread
            onFamilyMembersLoaded(cached, isRealtimeUpdate = true)
        }
    }

    private fun loadTreeRoleAndPrivacy() {
        if (treeId.isBlank()) return
        val uid = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.getPrivacySettings(treeId,
            onSuccess = { settings ->
                treePrivacy = settings
                runOnUiThread { refreshPrivacyAcrossUi() }
            },
            onFailure = {}
        )
        firestoreHelper.getTree(treeId,
            onSuccess = { tree ->
                if (tree == null) {
                    effectiveRole = TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                    isViewer = true
                    runOnUiThread { refreshPrivacyAcrossUi() }
                } else {
                    firestoreHelper.getUserMembership(uid, treeId,
                        onSuccess = { member ->
                            effectiveRole = TreePrivacyPolicyEngine.resolveEffectiveRole(
                                currentUserId = uid,
                                tree = tree,
                                member = member,
                                privacy = treePrivacy,
                                networkFailed = false
                            )
                            isViewer = !effectiveRole.hasEditRights
                            runOnUiThread { refreshPrivacyAcrossUi() }
                        },
                        onFailure = {
                            effectiveRole = TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                            isViewer = true
                            runOnUiThread { refreshPrivacyAcrossUi() }
                        }
                    )
                }
            },
            onFailure = {
                effectiveRole = TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                isViewer = true
                runOnUiThread { refreshPrivacyAcrossUi() }
            }
        )
    }

    private fun refreshPrivacyAcrossUi() {
        if (isFinishing || isDestroyed) return
        val hiddenIds = familyMembers
            .filter { TreePrivacyPolicyEngine.shouldHideIdentity(it, treePrivacy, effectiveRole) }
            .map { it.id }
            .toSet()
        bloodlineCanvas.setPrivacyHiddenIds(hiddenIds)
        explorerState?.let { st ->
            renderStartScreen(st)
            if (isMapScreenOpen) {
                renderBottomDock(st)
                tvMapAnchorName.text = displayName(st.anchor)
            }
        }
    }

    private fun loadFamilyTree(forceRefresh: Boolean) {
        if (treeId.isBlank()) {
            showEmptyState("No Active Family Tree", "Create or join a family tree first to trace biological bloodlines.")
            return
        }

        val cached = FirestoreHelper.getCachedPersons(treeId)
        if (!forceRefresh && !cached.isNullOrEmpty()) {
            onFamilyMembersLoaded(cached, isRealtimeUpdate = false)
        } else {
            showLoadingState()
        }

        firestoreHelper.loadEntireTree(
            treeId = treeId,
            onSuccess = { personMap ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    onFamilyMembersLoaded(personMap.values.toList(), isRealtimeUpdate = false)
                }
            },
            onFailure = { err ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (familyMembers.isEmpty()) {
                        showEmptyState("Could Not Load Tree", err.message ?: "Check your connection and try again.")
                    }
                }
            }
        )
    }

    private fun showLoadingState() {
        layoutEmptyOrLoading.visibility = View.VISIBLE
        progressTraceLoading.visibility = View.VISIBLE
        tvEmptyTitle.text = "Loading Family Tree..."
        tvEmptySub.text = "Preparing generation hierarchy and biological connections."
        layoutStartForm.visibility = View.GONE
    }

    private fun showEmptyState(title: String, sub: String) {
        layoutEmptyOrLoading.visibility = View.VISIBLE
        progressTraceLoading.visibility = View.GONE
        tvEmptyTitle.text = title
        tvEmptySub.text = sub
        layoutStartForm.visibility = View.GONE
        if (isMapScreenOpen) showStartScreen()
    }

    private fun onFamilyMembersLoaded(members: List<Person>, isRealtimeUpdate: Boolean) {
        familyMembers = members
        if (members.isEmpty()) {
            showEmptyState(
                "No Family Members Yet",
                "Add family members in your Interactive Tree to start tracing biological bloodlines across generations."
            )
            return
        }

        layoutEmptyOrLoading.visibility = View.GONE
        layoutStartForm.visibility = View.VISIBLE

        if (!hasAppliedInitialIntent) {
            applyInitialIntentSelection(members)
            return
        }

        // Preserve current Anchor if still in tree; otherwise fall back cleanly to eldest founder
        if (members.none { it.id.equals(selectedAnchorId, ignoreCase = true) }) {
            selectedAnchorId = pickDefaultAnchorId(members)
            selectedDirection = null
            selectedGenDepth = null
            focusedTargetId = null
            if (isRealtimeUpdate) {
                KinTraceAlert.show(this, "That family member was removed from the tree.")
            }
        }
        rebuildExplorerState(restartAnimation = !isRealtimeUpdate && isMapScreenOpen)
    }

    private fun pickDefaultAnchorId(members: List<Person>): String {
        val genById = com.example.btproject2.engine.GenerationHierarchyEngine.computeGenerations1Based(members)
        val snapshot = com.example.btproject2.engine.BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(
            members.associateBy { it.id }
        )
        return members.sortedWith(
            compareBy<Person>(
                { genById[it.id] ?: Int.MAX_VALUE },
                { -(snapshot.bioChildrenByParentId[it.id]?.size ?: 0) },
                { it.firstName.lowercase(Locale.ROOT) }
            )
        ).first().id
    }

    private fun applyInitialIntentSelection(members: List<Person>) {
        hasAppliedInitialIntent = true
        val preA = intent.getStringExtra("preselectedPersonA") ?: intent.getStringExtra("personAId")
        val preB = intent.getStringExtra("preselectedPersonB") ?: intent.getStringExtra("personBId")
        val openMapDirectly = intent.getBooleanExtra("OPEN_STORYBOOK", false)

        val resolvedA = preA?.let { id -> members.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }?.id }
        val resolvedB = preB?.let { id -> members.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }?.id }

        selectedAnchorId = resolvedA ?: pickDefaultAnchorId(members)
        selectedDirection = null
        selectedGenDepth = null
        focusedTargetId = null

        if (resolvedA != null && resolvedB != null && !resolvedA.equals(resolvedB, ignoreCase = true)) {
            // Pair deep-link (e.g., from Home recent trace activity):
            val map = members.associateBy { it.id }
            val tr = bloodlineTracer.trace(resolvedA, resolvedB, map)
            if (tr.isBiologicalBloodRelated) {
                selectedDirection = if (tr.distanceA == 0) TraceDirection.DESCENDANTS else TraceDirection.ASCENDANTS
                selectedGenDepth = maxOf(2, if (tr.distanceA == 0) tr.distanceB + 1 else tr.distanceA + 1)
                focusedTargetId = resolvedB
                isMapScreenOpen = true
            } else {
                // Non-biological pair (Spouse, In-Law, Adoptive, Unrelated): show clear explanation sheet instead of silently dropping B!
                pendingNonBioDeepLinkTrace = tr
            }
        } else if (openMapDirectly) {
            intent.removeExtra("OPEN_STORYBOOK")
            openedStorybookDirectly = true
            isMapScreenOpen = true
        }

        rebuildExplorerState(restartAnimation = isMapScreenOpen)
    }

    private fun rebuildExplorerState(restartAnimation: Boolean) {
        val membersSnapshot = familyMembers
        if (membersSnapshot.isEmpty()) return
        val anchorIdSnapshot = selectedAnchorId.ifBlank { pickDefaultAnchorId(membersSnapshot) }
        val dirSnapshot = selectedDirection
        val depthSnapshot = selectedGenDepth
        val targetSnapshot = focusedTargetId

        buildExecutor.execute {
            val built = GenerationBloodlineExplorerEngine.buildState(
                persons = membersSnapshot,
                anchorId = anchorIdSnapshot,
                requestedDirection = dirSnapshot,
                requestedGenDepth = depthSnapshot,
                requestedFocusTargetId = targetSnapshot,
                tracer = bloodlineTracer
            )
            mainHandler.post {
                if (isFinishing || isDestroyed || built == null) return@post
                explorerState = built
                selectedAnchorId = built.anchor.id
                selectedDirection = built.direction
                selectedGenDepth = built.selectedGenDepth
                focusedTargetId = built.focusedTargetId

                renderStartScreen(built)
                refreshPrivacyAcrossUi()
                if (isMapScreenOpen) {
                    screenStart.visibility = View.GONE
                    screenMap.visibility = View.VISIBLE
                    renderMapScreen(built, restartAnimation)
                    logSinglePairTraceIfNeeded(built)
                } else {
                    screenStart.visibility = View.VISIBLE
                    screenMap.visibility = View.GONE
                }
                pendingNonBioDeepLinkTrace?.let { nonBio ->
                    pendingNonBioDeepLinkTrace = null
                    openNonBiologicalDeepLinkSheet(nonBio)
                }
            }
        }
    }

    private fun logSinglePairTraceIfNeeded(st: GenerationExplorerState) {
        val tr = st.focusedTraceResult ?: return
        val sm = st.focusedSummary ?: return
        if (treeId.isBlank()) return
        val pairKey = "${tr.personA.id}|${tr.personB.id}"
        if (pairKey == lastLoggedTracePairKey) return
        lastLoggedTracePairKey = pairKey

        val currentUid = authHelper.getCurrentUserId().orEmpty()
        val currentName = authHelper.getCurrentUser()?.displayName?.ifBlank { "Family Member" } ?: "Family Member"
        val nameA = "${tr.personA.firstName} ${tr.personA.lastName}".trim()
        val nameB = "${tr.personB.firstName} ${tr.personB.lastName}".trim()
        firestoreHelper.logActivity(
            treeId = treeId,
            userId = currentUid,
            userName = currentName,
            type = "TRACE",
            description = "Traced $nameA and $nameB: ${sm.shortRoleOfTarget} (${sm.percentageLabel}, ${sm.degreeLabel})",
            targetId = pairKey,
            targetName = "$nameA & $nameB"
        )
    }

    private fun showStartScreen() {
        isMapScreenOpen = false
        screenMap.visibility = View.GONE
        screenStart.visibility = View.VISIBLE
        anchorHistory.clear()
        explorerState?.let { renderStartScreen(it) }
    }

    /**
     * Instant QoL anchor switch triggered by double-tapping any circle on the bloodline canvas,
     * tapping "Trace [Name] ->" on the bottom dock, or tapping the Backtrack trail.
     *
     * Reuses the exact same engine rebuild pipeline as the top anchor dropdown so all biological
     * percentages, Civil Code Art. 966 degrees, guardrails, and conditional direction visibility
     * stay 100% untouched.
     */
    private fun switchTraceAnchorFromCanvas(
        targetPerson: Person,
        pushHistory: Boolean,
        isSpouseCrossover: Boolean = false
    ) {
        if (targetPerson.id.isBlank() || targetPerson.id == selectedAnchorId) return
        if (pushHistory && selectedAnchorId.isNotBlank()) {
            anchorHistory.push(previousAnchorId = selectedAnchorId, nextAnchorId = targetPerson.id)
        }
        selectedAnchorId = targetPerson.id
        selectedDirection = null
        selectedGenDepth = null
        focusedTargetId = null
        rebuildExplorerState(restartAnimation = isMapScreenOpen)
        bloodlineCanvas.post {
            if (!isFinishing && !isDestroyed) {
                bloodlineCanvas.triggerSwitchRippleAtNode(targetPerson.id)
            }
        }
        val targetName = displayName(targetPerson)
        val toastText = if (isSpouseCrossover) {
            "Crossed over to $targetName's biological bloodline"
        } else {
            "Now tracing $targetName's bloodline"
        }
        KinTraceAlert.show(this, toastText)
    }

    private fun renderBacktrackBar() {
        anchorHistory.pruneMissing(familyMembers.map { it.id }.toSet())
        val prevId = anchorHistory.peekPrevious()
        val prevPerson = prevId?.let { id -> familyMembers.firstOrNull { it.id == id } }
        if (prevPerson == null) {
            layoutTraceBacktrackBar.visibility = View.GONE
            return
        }
        layoutTraceBacktrackBar.visibility = View.VISIBLE
        btnTraceBackPrev.text = "↩ Back to ${firstNameProtected(prevPerson)}"

        val startId = anchorHistory.peekStart()
        val startPerson = if (anchorHistory.size >= 2 && startId != null && startId != prevId) {
            familyMembers.firstOrNull { it.id == startId }
        } else null
        if (startPerson != null) {
            btnTraceBackStart.visibility = View.VISIBLE
            btnTraceBackStart.text = "Start: ${firstNameProtected(startPerson)}"
        } else {
            btnTraceBackStart.visibility = View.GONE
        }
    }

    private fun showMapScreen(restartAnimation: Boolean) {
        isMapScreenOpen = true
        screenStart.visibility = View.GONE
        screenMap.visibility = View.VISIBLE
        explorerState?.let {
            renderMapScreen(it, restartAnimation)
            logPlatformBloodlineTrace(it)
        }
    }

    /**
     * RA 10173 metadata-only platform log for Super Admin System Activity Log.
     * Runs silently in the background with a 30s per-mode dedupe so users never wait
     * while avoiding duplicate Firestore writes on rapid Replay / direction toggles.
     */
    private fun logPlatformBloodlineTrace(st: GenerationExplorerState) {
        val isPair = !st.focusedTargetId.isNullOrBlank()
        val modeKey = if (isPair) "PAIR" else st.direction.name
        val now = System.currentTimeMillis()
        val last = lastPlatformTraceLogMs[modeKey] ?: 0L
        if (now - last < 30_000L) return
        lastPlatformTraceLogMs[modeKey] = now

        val details = if (isPair) {
            val pathCount = st.focusedTraceResult?.allBloodlineRoutes?.size?.coerceAtLeast(1) ?: 1
            val deg = st.focusedTraceResult?.degreeOfConsanguinity ?: 0
            val degPart = if (deg > 0) " • degree $deg" else ""
            "User {user} ran a Pair Bloodline Trace ($pathCount path(s)$degPart)."
        } else {
            val dirLabel = if (st.direction == TraceDirection.DESCENDANTS) "Descendants" else "Ascendants"
            val genCount = st.visibleTreeGens.size.coerceAtLeast(1)
            val reached = (st.allBloodIds.size - 1).coerceAtLeast(0)
            "User {user} ran Bloodline Tracing ($dirLabel • $genCount gen(s) • $reached relative(s) mapped)."
        }

        firestoreHelper.logUserPlatformTrail(
            actionType = "BLOODLINE_TRACE_RUN",
            category = "TRACING",
            details = details
        )
    }

    // ==================== RENDER SCREEN 1: GUIDED START ====================

    private fun renderStartScreen(st: GenerationExplorerState) {
        val anchor = st.anchor
        bindMedallionCircle(tvStartMedallion, ivStartMedallionPhoto, anchor, sizeDp = 46, strokeDp = 2f)
        tvStartMemberName.text = displayName(anchor)

        val metaParts = ArrayList<String>()
        if (anchor.gender.isNotBlank()) metaParts.add(anchor.gender)
        metaParts.add("Gen ${st.anchorTreeGen}")
        if (st.availability.totalDescendantsCount > 0) {
            metaParts.add("${st.availability.totalDescendantsCount} Descendants")
        }
        if (st.availability.totalDirectAncestorsCount > 0) {
            metaParts.add("${st.availability.totalDirectAncestorsCount} Direct Ancestors")
        }
        tvStartMemberMeta.text = metaParts.joinToString(" · ")

        // Conditional Direction Switcher (Only shown when member has BOTH Descendants & Ascendants!)
        val hasBoth = st.availability.hasBothDirections
        tvStartDirLbl.visibility = if (hasBoth) View.VISIBLE else View.GONE
        layoutStartDirSeg.visibility = if (hasBoth) View.VISIBLE else View.GONE
        if (hasBoth) {
            val isDown = st.direction == TraceDirection.DESCENDANTS
            val fgAct = ContextCompat.getColor(this, R.color.pillar_accent_fg)
            val ink2 = ContextCompat.getColor(this, R.color.pillar_ink_2)
            btnStartDirDown.setBackgroundResource(if (isDown) R.drawable.bg_trace_v6_seg_active else 0)
            btnStartDirDown.setTextColor(if (isDown) fgAct else ink2)
            btnStartDirUp.setBackgroundResource(if (!isDown) R.drawable.bg_trace_v6_seg_active else 0)
            btnStartDirUp.setTextColor(if (!isDown) fgAct else ink2)
        }

        // Generation Preview Tiles
        val stepNum = if (hasBoth) "3" else "2"
        val dirWord = if (st.direction == TraceDirection.DESCENDANTS) "Descendants" else "Ascendants"
        tvStartGenLbl.text = "$stepNum. GENERATION TO VIEW ($dirWord)".uppercase(Locale.ROOT)

        layoutStartGenGrid.removeAllViews()
        val dp = resources.displayMetrics.density
        if (st.availableGenOptions.isEmpty()) {
            val soloNote = TextView(this).apply {
                text = "Add biological parents or children for ${anchor.firstName} to explore generations."
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
                setBackgroundResource(R.drawable.bg_trace_v6_tile)
                setPadding((12 * dp).toInt(), (11 * dp).toInt(), (12 * dp).toInt(), (11 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            layoutStartGenGrid.addView(soloNote)
        } else {
            val useWeight = st.availableGenOptions.size <= 3
            var activeTileView: View? = null
            st.availableGenOptions.forEachIndexed { idx, opt ->
                val isAct = opt.depth == st.selectedGenDepth
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setBackgroundResource(if (isAct) R.drawable.bg_trace_v6_tile_active else R.drawable.bg_trace_v6_tile)
                    setPadding((10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(
                        if (useWeight) 0 else (112 * dp).toInt(),
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        if (useWeight) 1f else 0f
                    ).apply {
                        if (idx < st.availableGenOptions.lastIndex) marginEnd = (7 * dp).toInt()
                    }
                    setOnClickListener {
                        selectedGenDepth = opt.depth
                        focusedTargetId = null
                        rebuildExplorerState(restartAnimation = false)
                    }
                }
                val tvT = TextView(this).apply {
                    text = opt.title
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@TraceActivity, if (isAct) R.color.pillar_accent else R.color.pillar_ink))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                val tvS = TextView(this).apply {
                    text = opt.subtitle
                    textSize = 10.2f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = (2 * dp).toInt() }
                }
                tile.addView(tvT)
                tile.addView(tvS)
                layoutStartGenGrid.addView(tile)
                if (isAct) activeTileView = tile
            }
            val startScroll = findViewById<android.widget.HorizontalScrollView>(R.id.scrollStartGenTiles)
            activeTileView?.let { activeView ->
                startScroll.post {
                    val targetX = (activeView.left - (startScroll.width - activeView.width) / 2).coerceAtLeast(0)
                    startScroll.smoothScrollTo(targetX, 0)
                }
            }
        }
    }

    // ==================== RENDER SCREEN 2: LIVE ANIMATED MAP ====================

    private fun renderMapScreen(st: GenerationExplorerState, restartAnimation: Boolean) {
        val anchor = st.anchor
        bindMedallionCircle(tvMapAnchorAv, null, anchor, sizeDp = 25, strokeDp = 1.6f)
        tvMapAnchorName.text = displayName(anchor)

        // Conditional Direction Switcher
        val hasBoth = st.availability.hasBothDirections
        layoutMapDirRow.visibility = if (hasBoth) View.VISIBLE else View.GONE
        if (hasBoth) {
            val isDown = st.direction == TraceDirection.DESCENDANTS
            val accCol = ContextCompat.getColor(this, R.color.pillar_accent)
            val ink2 = ContextCompat.getColor(this, R.color.pillar_ink_2)
            btnMapDirDown.setBackgroundResource(if (isDown) R.drawable.bg_trace_v6_pill_soft else R.drawable.bg_trace_v6_hud_pill)
            btnMapDirDown.setTextColor(if (isDown) accCol else ink2)
            btnMapDirUp.setBackgroundResource(if (!isDown) R.drawable.bg_trace_v6_pill_soft else R.drawable.bg_trace_v6_hud_pill)
            btnMapDirUp.setTextColor(if (!isDown) accCol else ink2)
        }

        // Generation Switcher Bar (2nd Gen | 3rd Gen | 4th Gen...)
        layoutMapGenBar.removeAllViews()
        val dp = resources.displayMetrics.density
        val genScroll = findViewById<android.widget.HorizontalScrollView>(R.id.scrollMapGenBar)
        if (st.availableGenOptions.isEmpty()) {
            genScroll.visibility = View.GONE
        } else {
            genScroll.visibility = View.VISIBLE
            val useWeight = st.availableGenOptions.size <= 4
            var activeSegView: View? = null
            st.availableGenOptions.forEachIndexed { idx, opt ->
                val isAct = opt.depth == st.selectedGenDepth
                val segBtn = TextView(this).apply {
                    text = opt.title
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    setTypeface(null, Typeface.BOLD)
                    setBackgroundResource(if (isAct) R.drawable.bg_trace_v6_seg_active else 0)
                    setTextColor(
                        ContextCompat.getColor(
                            this@TraceActivity,
                            if (isAct) R.color.pillar_accent_fg else R.color.pillar_ink_2
                        )
                    )
                    setPadding((12 * dp).toInt(), 0, (12 * dp).toInt(), 0)
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(
                        if (useWeight) 0 else LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        if (useWeight) 1f else 0f
                    ).apply {
                        if (idx < st.availableGenOptions.lastIndex) marginEnd = (3 * dp).toInt()
                    }
                    setOnClickListener {
                        if (selectedGenDepth != opt.depth || focusedTargetId != null) {
                            selectedGenDepth = opt.depth
                            focusedTargetId = null
                            rebuildExplorerState(restartAnimation = true)
                        }
                    }
                }
                layoutMapGenBar.addView(segBtn)
                if (isAct) activeSegView = segBtn
            }
            activeSegView?.let { activeView ->
                genScroll.post {
                    val targetX = (activeView.left - (genScroll.width - activeView.width) / 2).coerceAtLeast(0)
                    genScroll.smoothScrollTo(targetX, 0)
                }
            }
        }

        // Focus Bar text
        val genOrd = RelationshipExplainer.formatOrdinal(st.selectedGenDepth)
        val unitWord = if (st.direction == TraceDirection.DESCENDANTS) "descendants" else "blood relatives"
        val focusedNode = st.focusedTargetId?.let { st.nodesById[it] }
        tvFocusVal.text = if (focusedNode == null) {
            if (st.allBloodIds.isEmpty()) "No biological relatives recorded yet"
            else "All up to $genOrd Gen (${st.allBloodIds.size} $unitWord)"
        } else {
            "${anchor.firstName} → ${displayName(focusedNode.person)}"
        }

        // Amber Broken Links Strip (1-tap repair via LinkIntegrityShieldDialogs -> Tree Check & Fix)
        if (st.brokenLinkWarnings.isNotEmpty()) {
            val count = st.brokenLinkWarnings.size
            layoutBrokenLinkStrip.visibility = View.VISIBLE
            tvBrokenLinkStripText.text = "$count broken family ${if (count == 1) "link" else "links"} detected · Tap to fix"
            layoutBrokenLinkStrip.setOnClickListener {
                com.example.btproject2.ui.dialogs.LinkIntegrityShieldDialogs.showBrokenLinksRepairSheet(
                    activity = this,
                    warnings = st.brokenLinkWarnings,
                    treeId = treeId
                )
            }
        } else {
            layoutBrokenLinkStrip.visibility = View.GONE
            layoutBrokenLinkStrip.setOnClickListener(null)
        }

        // Render Backtrack Trail Bar & Dock Card
        renderBacktrackBar()
        renderBottomDock(st)

        // Show / Hide Playback Bar
        layoutPlaybackBar.visibility = if (st.animatedEdges.isNotEmpty()) View.VISIBLE else View.GONE
        syncCameraFollowHud(bloodlineCanvas.isCameraFollowing())

        // Feed Canvas & Trigger Smooth Animated Wave / Camera Follow
        bloodlineCanvas.setExplorerState(st, restartAnimation = restartAnimation)
        updateLiveNarration(bloodlineCanvas.getAnimationProgress(), 0, maxOf(1, st.animatedEdges.maxOfOrNull { it.totalStages } ?: 1))
    }

    private fun renderBottomDock(st: GenerationExplorerState) {
        layoutDockBadges.removeAllViews()
        val genOrd = RelationshipExplainer.formatOrdinal(st.selectedGenDepth)
        val summary = st.focusedSummary
        val focusedPerson = st.focusedTargetId?.let { st.nodesById[it]?.person }

        if (summary == null || focusedPerson == null) {
            btnHowConnected.visibility = View.VISIBLE
            btnDockTraceFromTarget.visibility = View.GONE
            btnDockTraceFromTarget.setOnClickListener(null)
            val groups = st.focusItems.map { it.summary.roleGroup }.distinct().take(4).joinToString(", ")
            tvDockTitle.text = "${firstNameProtected(st.anchor)} · All up to $genOrd Gen (${st.allBloodIds.size})"
            tvDockSub.text = when {
                st.allBloodIds.isEmpty() -> "Add parents or children in your tree to trace biological bloodlines."
                st.secondGenHint != null -> st.secondGenHint
                else -> "Showing ${st.allBloodIds.size} biological relatives: $groups."
            }
            addDockChip("${st.allBloodIds.size} Blood Relatives", isSage = false, isWarn = false)
            addDockChip("Civil Code Art. 966", isSage = true, isWarn = false)
            if (st.allBloodIds.isNotEmpty()) {
                addDockChip("Double-tap circle to switch", isSage = false, isWarn = false, isMuted = true)
            }
        } else {
            btnHowConnected.visibility = View.GONE
            btnDockTraceFromTarget.visibility = View.VISIBLE
            btnDockTraceFromTarget.text = "Trace ${firstNameProtected(focusedPerson)} →"
            btnDockTraceFromTarget.setOnClickListener {
                switchTraceAnchorFromCanvas(focusedPerson, pushHistory = true)
            }
            tvDockTitle.text = "${firstNameProtected(st.anchor)} → ${firstNameProtected(focusedPerson)} (${summary.shortRoleOfTarget})"
            tvDockSub.text = summary.twoWayRole
            val focusedNodeBadge = st.nodesById[focusedPerson.id]?.prohibitedBadgeText
            val hasFourthChip = !focusedNodeBadge.isNullOrEmpty()
            addDockChip(
                "${summary.percentageLabel} Blood",
                isSage = false,
                isWarn = false
            )
            addDockChip(summary.degreeLabel, isSage = true, isWarn = false)
            if (hasFourthChip) {
                addDockChip(focusedNodeBadge!!, isSage = false, isWarn = true)
            }
            addDockChip(
                when {
                    summary.isMarriageProhibited && hasFourthChip -> "Marriage Void"
                    summary.isMarriageProhibited -> "Marriage Prohibited"
                    else -> "Marriage Allowed"
                },
                isSage = !summary.isMarriageProhibited,
                isWarn = summary.isMarriageProhibited
            )
            addDockChip("How Connected ›", isSage = false, isWarn = false) {
                openExplainBottomSheet()
            }
        }
    }

    private fun addDockChip(
        text: String,
        isSage: Boolean,
        isWarn: Boolean,
        isMuted: Boolean = false,
        onClick: (() -> Unit)? = null
    ) {
        val dp = resources.displayMetrics.density
        val bgCol = when {
            isWarn -> ContextCompat.getColor(this, R.color.danger_bg)
            isMuted -> ContextCompat.getColor(this, R.color.pillar_surface_2)
            isSage -> ContextCompat.getColor(this, R.color.pillar_sage_soft)
            else -> ContextCompat.getColor(this, R.color.pillar_accent_soft)
        }
        val fgCol = when {
            isWarn -> ContextCompat.getColor(this, R.color.danger)
            isMuted -> ContextCompat.getColor(this, R.color.pillar_ink_2)
            isSage -> ContextCompat.getColor(this, R.color.pillar_sage)
            else -> ContextCompat.getColor(this, R.color.pillar_accent)
        }
        val pill = TextView(this).apply {
            this.text = text
            textSize = 9.8f
            maxLines = 1
            setTypeface(null, Typeface.BOLD)
            setTextColor(fgCol)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(bgCol)
            }
            setPadding((8 * dp).toInt(), (3 * dp).toInt(), (8 * dp).toInt(), (3 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (5 * dp).toInt() }
            if (onClick != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
        }
        layoutDockBadges.addView(pill)
    }

    private fun updateLiveNarration(progress: Float, currStage: Int, totalStages: Int) {
        val st = explorerState ?: return
        val genOrd = RelationshipExplainer.formatOrdinal(st.selectedGenDepth)
        val spd = bloodlineCanvas.getPlaySpeed()
        val spdTag = if (spd == 0.5f) "0.5X" else if (spd == 2.0f) "2X" else "1X"
        val summary = st.focusedSummary
        val focusedTrace = st.focusedTraceResult

        if (summary == null || focusedTrace == null) {
            if (st.allBloodIds.isEmpty()) {
                tvNarrStep.text = "GENERATION TRACE"
                tvNarrTag.text = "READY"
                tvNarrTitle.text = displayName(st.anchor)
                tvNarrBody.text = "No biological parents or descendants are linked to ${st.anchor.firstName} yet."
                return
            }
            val isDone = progress >= 0.98f
            val stepNum = minOf(totalStages + 1, if (isDone) totalStages + 1 else currStage + 2)
            tvNarrStep.text = "STEP $stepNum OF ${totalStages + 1} · UP TO ${genOrd.uppercase(Locale.ROOT)} GEN"
            tvNarrTag.text = if (isDone) "${st.allBloodIds.size} BLOOD RELATIVES FOUND" else "TRACING · $spdTag"
            tvNarrTitle.text = "${displayName(st.anchor)} → All up to $genOrd Gen (${st.allBloodIds.size})"
            tvNarrBody.text = when {
                isDone && st.secondGenHint != null -> st.secondGenHint
                isDone -> "All ${st.allBloodIds.size} biological relatives up to $genOrd Gen are highlighted. Pick one in Focus or tap any circle to isolate a single path."
                else -> "Tracing all biological bloodlines outward from ${firstNameProtected(st.anchor)} up to $genOrd Gen (0% in-law spouses hidden)."
            }
        } else {
            val steps = summary.steps
            val isDone = progress >= 0.98f
            val idxNode = minOf(steps.lastIndex.coerceAtLeast(0), if (isDone) steps.lastIndex else currStage + 1)
            val currStep = steps.getOrNull(idxNode)
            val prevStep = steps.getOrNull((idxNode - 1).coerceAtLeast(0))
            val currGen = currStep?.person?.id?.let { st.treeGenById[it] } ?: st.anchorTreeGen

            tvNarrStep.text = "STEP ${idxNode + 1} OF ${steps.size} · GEN $currGen"
            val goingUp = currStep != null && prevStep != null &&
                (prevStep.person.fatherId == currStep.person.id || prevStep.person.motherId == currStep.person.id)
            tvNarrTag.text = if (isDone) {
                "${summary.percentageLabel} · ${summary.degreeLabel.uppercase(Locale.ROOT)}"
            } else {
                if (goingUp) "ASCENDING ↑ · $spdTag" else "DESCENDING ↓ · $spdTag"
            }

            if (isDone) {
                tvNarrTitle.text = "${st.anchor.firstName} → ${focusedTrace.personB.firstName} (${summary.shortRoleOfTarget})"
                tvNarrBody.text = "${summary.twoWayRole}. All other blood relatives remain visible dimmed."
            } else if (currStep != null && prevStep != null) {
                val peakNames = focusedTrace.commonAncestors.joinToString(" & ") { it.firstName }
                val atDualPeak = currStep.isPeakAncestor && focusedTrace.commonAncestors.size >= 2
                tvNarrTitle.text = if (atDualPeak) "${prevStep.person.firstName} → $peakNames"
                else "${prevStep.person.firstName} → ${currStep.person.firstName}"
                tvNarrBody.text = when {
                    atDualPeak -> "Ascending from ${prevStep.person.firstName} to shared ancestors $peakNames (Civil Code Art. 966)."
                    goingUp -> "Ascending from ${prevStep.person.firstName} to biological parent ${displayName(currStep.person)} (Civil Code Art. 966)."
                    else -> "Descending from ${prevStep.person.firstName} into ${displayName(currStep.person)}."
                }
            }
        }
    }

    // ==================== SMART PICKER 1: MEMBER PICKER (ZERO QUICK PICKS!) ====================

    private fun openMemberPickerSheet() {
        if (familyMembers.isEmpty()) return
        val dialog = BottomSheetDialog(this, com.google.android.material.R.style.Theme_Design_BottomSheetDialog)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_trace_member_picker, null)
        dialog.setContentView(view)
        styleTransparentSheetContainer(dialog)

        val etSearch = view.findViewById<EditText>(R.id.etMemberSearch)
        val filterStrip = view.findViewById<LinearLayout>(R.id.layoutMemberFilterStrip)
        val listContainer = view.findViewById<LinearLayout>(R.id.layoutMemberSheetList)
        view.findViewById<View>(R.id.btnMemberSheetDone).setOnClickListener { dialog.dismiss() }

        var genFilter: Int? = null // null == ALL
        val genById = com.example.btproject2.engine.GenerationHierarchyEngine.computeGenerations1Based(familyMembers)
        val allGens = genById.values.distinct().sorted()

        fun render() {
            val query = etSearch.text?.toString().orEmpty()
            // Compute matching counts per generation for filter strip
            val baseGroups = GenerationBloodlineExplorerEngine.buildMemberPickerGroups(familyMembers, query, null)
            val totalMatches = baseGroups.sumOf { it.members.size }
            val countByGen = HashMap<Int, Int>()
            baseGroups.forEach { g -> countByGen[g.treeGen] = (countByGen[g.treeGen] ?: 0) + g.members.size }

            filterStrip.removeAllViews()
            addFilterChip(filterStrip, "All ($totalMatches)", genFilter == null) {
                genFilter = null; render()
            }
            for (g in allGens) {
                val c = countByGen[g] ?: 0
                addFilterChip(filterStrip, "Gen $g ($c)", genFilter == g) {
                    genFilter = g; render()
                }
            }

            val groups = GenerationBloodlineExplorerEngine.buildMemberPickerGroups(familyMembers, query, genFilter)
            listContainer.removeAllViews()
            if (groups.isEmpty()) {
                listContainer.addView(buildEmptySheetHint("No family members match \"$query\"."))
                return
            }

            for (grp in groups) {
                listContainer.addView(buildGroupHeader(grp.title, grp.genTag))
                listContainer.addView(buildTwoColumnPersonCards(grp.members, selectedId = selectedAnchorId) { picked ->
                    selectedAnchorId = picked.id
                    selectedDirection = null
                    selectedGenDepth = null
                    focusedTargetId = null
                    anchorHistory.clear()
                    dialog.dismiss()
                    rebuildExplorerState(restartAnimation = isMapScreenOpen)
                    KinTraceAlert.show(this, "Selected ${displayName(picked)}")
                })
            }
        }

        etSearch.addTextChangedListener(simpleTextWatcher { render() })
        render()
        dialog.show()
    }

    // ==================== SMART PICKER 2: FOCUS RELATIVE PICKER (ZERO QUICK PICKS!) ====================

    private fun openFocusPickerSheet() {
        val st = explorerState ?: return
        val dialog = BottomSheetDialog(this, com.google.android.material.R.style.Theme_Design_BottomSheetDialog)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_trace_focus_picker, null)
        dialog.setContentView(view)
        styleTransparentSheetContainer(dialog)

        val genOrd = RelationshipExplainer.formatOrdinal(st.selectedGenDepth)
        view.findViewById<TextView>(R.id.tvFocusSheetTitle).text = "Highlight Relative (Up to $genOrd Gen)"
        view.findViewById<TextView>(R.id.tvFocusSheetSub).text =
            "${st.focusItems.size} biological relatives visible · Choose All or pick one to isolate"
        view.findViewById<View>(R.id.btnFocusSheetClose).setOnClickListener { dialog.dismiss() }

        val etSearch = view.findViewById<EditText>(R.id.etFocusSearch)
        val filterStrip = view.findViewById<LinearLayout>(R.id.layoutFocusFilterStrip)
        val listContainer = view.findViewById<LinearLayout>(R.id.layoutFocusSheetList)

        var roleGroupFilter: String? = null // null == ALL
        val allRoleGroups = st.focusItems.map { it.summary.roleGroup }.distinct()

        fun render() {
            val query = etSearch.text?.toString().orEmpty()
            filterStrip.removeAllViews()
            if (allRoleGroups.size >= 2) {
                addFilterChip(filterStrip, "All (${st.focusItems.size})", roleGroupFilter == null) {
                    roleGroupFilter = null; render()
                }
                for (rg in allRoleGroups) {
                    val c = st.focusItems.count { it.summary.roleGroup.equals(rg, ignoreCase = true) }
                    addFilterChip(filterStrip, "$rg ($c)", roleGroupFilter.equals(rg, ignoreCase = true)) {
                        roleGroupFilter = rg; render()
                    }
                }
            }

            listContainer.removeAllViews()

            // "All up to Xth Gen" Banner at top when search is empty
            if (query.isBlank()) {
                listContainer.addView(buildAllGenBanner(st) {
                    focusedTargetId = null
                    dialog.dismiss()
                    rebuildExplorerState(restartAnimation = true)
                })
            }

            val groups = GenerationBloodlineExplorerEngine.buildFocusPickerGroups(st, query, roleGroupFilter)
            if (groups.isEmpty()) {
                listContainer.addView(buildEmptySheetHint("No biological relatives match your filter."))
                return
            }

            for (grp in groups) {
                listContainer.addView(buildGroupHeader(grp.title, grp.degreeTag))
                listContainer.addView(buildTwoColumnFocusCards(grp.items, focusedTargetId) { item ->
                    focusedTargetId = item.person.id
                    dialog.dismiss()
                    rebuildExplorerState(restartAnimation = true)
                })
            }
        }

        etSearch.addTextChangedListener(simpleTextWatcher { render() })
        render()
        dialog.show()
    }

    // ==================== UPGRADED "HOW THEY ARE CONNECTED" SHEET ====================

    private fun openExplainBottomSheet() {
        val st = explorerState ?: return
        val dialog = BottomSheetDialog(this, com.google.android.material.R.style.Theme_Design_BottomSheetDialog)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_trace_explain, null)
        dialog.setContentView(view)
        styleTransparentSheetContainer(dialog)

        view.findViewById<View>(R.id.btnExplainClose).setOnClickListener { dialog.dismiss() }
        val body = view.findViewById<LinearLayout>(R.id.layoutExplainBody)
        val dp = resources.displayMetrics.density

        val summary = st.focusedSummary
        val trace = st.focusedTraceResult

        if (summary == null || trace == null) {
            // ALL-GENERATION OVERVIEW SHEET
            val genOrd = RelationshipExplainer.formatOrdinal(st.selectedGenDepth)
            body.addView(
                buildMetrics3Row(
                    Triple("${st.allBloodIds.size}", "Blood Relatives", true),
                    Triple("+${st.newlyUnlockedIds.size}", "New in $genOrd Gen", false),
                    Triple("0", "In-Laws Shown", false)
                )
            )
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_trace_v6_card_15)
                setPadding((13 * dp).toInt(), (13 * dp).toInt(), (13 * dp).toInt(), (13 * dp).toInt())
            }
            val dirWord = if (st.direction == TraceDirection.DESCENDANTS) "Descendants" else "Ascendants"
            card.addView(makeKicker("FULL BIOLOGICAL BLOODLINE UP TO ${genOrd.uppercase(Locale.ROOT)} GEN ($dirWord)"))
            card.addView(makeTwoWayHeading("${displayName(st.anchor)} → All ${st.allBloodIds.size} Biological Relatives"))
            card.addView(
                makeStoryParagraph(
                    st.secondGenHint
                        ?: "Every biological blood relative connected up to $genOrd Gen is highlighted together while 0% in-law spouses stay hidden. Tap any row below to isolate their exact bloodline path and check Philippine marriage rules."
                )
            )

            for (item in st.focusItems) {
                card.addView(
                    buildChainStepRow(
                        person = item.person,
                        subtitle = "${item.summary.shortRoleOfTarget} · ${item.summary.degreeLabel}",
                        rightBadge = item.summary.percentageLabel
                    ) {
                        focusedTargetId = item.person.id
                        dialog.dismiss()
                        rebuildExplorerState(restartAnimation = true)
                    }
                )
            }
            body.addView(card)
        } else {
            // SINGLE-TARGET NATURAL STORY + STEP CHAIN + LEGAL BOX + TREE & PDF ACTIONS
            body.addView(
                buildMetrics3Row(
                    Triple(summary.percentageLabel, "Shared Blood", true),
                    Triple("${trace.confidenceScore}%", "Confidence", false),
                    Triple(summary.routesLabel, summary.degreeLabel, false)
                )
            )

            val storyCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_trace_v6_card_15)
                setPadding((13 * dp).toInt(), (13 * dp).toInt(), (13 * dp).toInt(), (13 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (10 * dp).toInt() }
            }
            storyCard.addView(makeKicker("HOW THEY ARE CONNECTED"))
            storyCard.addView(makeTwoWayHeading(summary.twoWayRole))
            storyCard.addView(makeStoryParagraph(summary.plainStory))
            for (step in summary.steps) {
                storyCard.addView(
                    buildChainStepRow(
                        person = step.person,
                        subtitle = step.roleDescription,
                        rightBadge = step.badgeText
                    ) {
                        openMemberProfile(step.person.id)
                    }
                )
            }
            body.addView(storyCard)

            // Philippine Marriage Law Box
            val lawBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 14 * dp
                    setColor(
                        ContextCompat.getColor(
                            this@TraceActivity,
                            if (summary.isMarriageProhibited) R.color.danger_bg else R.color.pillar_sage_soft
                        )
                    )
                    setStroke(
                        (1 * dp).toInt(),
                        ContextCompat.getColor(
                            this@TraceActivity,
                            if (summary.isMarriageProhibited) R.color.danger else R.color.pillar_sage
                        )
                    )
                }
                setPadding((13 * dp).toInt(), (11 * dp).toInt(), (13 * dp).toInt(), (11 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (12 * dp).toInt() }
            }
            lawBox.addView(makeKicker("WHAT THIS MEANS"))
            lawBox.addView(TextView(this).apply {
                text = summary.lawTitle
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(
                    ContextCompat.getColor(
                        this@TraceActivity,
                        if (summary.isMarriageProhibited) R.color.danger else R.color.pillar_sage
                    )
                )
            })
            lawBox.addView(TextView(this).apply {
                text = summary.lawDescription
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (3 * dp).toInt() }
            })
            lawBox.addView(TextView(this).apply {
                text = summary.lawReference
                textSize = 10.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_3))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (5 * dp).toInt() }
            })
            body.addView(lawBox)

            // Secondary Legal / Civil Roles (e.g., Adoptive / Step / Affinity Art. 38 overrides!)
            if (trace.secondaryRelationships.isNotEmpty()) {
                val secCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_trace_v6_card_15)
                    setPadding((13 * dp).toInt(), (11 * dp).toInt(), (13 * dp).toInt(), (11 * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (10 * dp).toInt() }
                }
                secCard.addView(makeKicker("ADDITIONAL LEGAL / CIVIL ROLES"))
                for (sec in trace.secondaryRelationships) {
                    secCard.addView(TextView(this).apply {
                        text = "${sec.relationshipLabel} (${sec.legalArticle})"
                        textSize = 12.2f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(
                            ContextCompat.getColor(
                                this@TraceActivity,
                                if (sec.isMarriageProhibited) R.color.danger else R.color.pillar_accent
                            )
                        )
                    })
                    if (sec.explanation.isNotBlank()) {
                        secCard.addView(TextView(this).apply {
                            text = sec.explanation
                            textSize = 11.5f
                            setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = (2 * dp).toInt(); bottomMargin = (6 * dp).toInt() }
                        })
                    }
                }
                body.addView(secCard)
            }

            // Tree Completeness, Compound Roles & Verified Biological Notes
            val consangNode = (listOf(trace.personA, trace.personB) + trace.inspectedNodes.map { it.person })
                .firstOrNull { it.isVerifiedConsanguineousBirth }
            val extraNotes = ArrayList<String>()
            if (trace.compoundRoles.isNotEmpty()) {
                extraNotes.add("Combined Family Paths: ${trace.compoundRoles.joinToString(" + ")}")
            }
            if (trace.confidenceScore < 100 && trace.confidenceSummary.isNotBlank()) {
                extraNotes.add("Tree Confidence (${trace.confidenceScore}%): ${trace.confidenceSummary}")
            }
            trace.missingParentHints.take(3).forEach { extraNotes.add("• $it") }
            if (consangNode != null) {
                val badge = com.example.btproject2.engine.FamilyLinkValidator.resolveProhibitedBirthBadgeLabel(
                    child = consangNode,
                    personMap = familyMembers.associateBy { it.id }
                ) ?: "PEDIGREE COLLAPSE"
                val detail = if (badge == "PEDIGREE COLLAPSE") {
                    "Pedigree Collapse (${displayName(consangNode)}): Both biological parents already share close blood, so their bloodlines overlap (connected by double solid red lines without marriage). Marriage between them remains void under Philippine Family Code Arts. 37–38."
                } else {
                    val note = consangNode.consanguineousParentageNote.ifBlank {
                        "Biological parent-child link documented without a marriage link."
                    }
                    "Non-Marital · Art. 38 (${displayName(consangNode)}): $note"
                }
                extraNotes.add(detail)
            }
            if (extraNotes.isNotEmpty()) {
                val noteCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_trace_v6_track)
                    setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (12 * dp).toInt() }
                }
                noteCard.addView(makeKicker("TREE COMPLETENESS & VERIFICATION NOTES"))
                noteCard.addView(TextView(this).apply {
                    text = extraNotes.joinToString("\n")
                    textSize = 11.5f
                    setLineSpacing(2f * dp, 1f)
                    setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
                })
                body.addView(noteCard)
            }

            // Bottom Actions: View on Full Tree & PDF Certificate
            val actionRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val btnTree = TextView(this).apply {
                text = "View on Full Tree"
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink))
                setBackgroundResource(R.drawable.bg_trace_v6_tile)
                layoutParams = LinearLayout.LayoutParams(0, (44 * dp).toInt(), 1f).apply {
                    marginEnd = (8 * dp).toInt()
                }
                setOnClickListener {
                    dialog.dismiss()
                    openViewOnFullTree()
                }
            }
            val btnPdf = TextView(this).apply {
                text = "PDF Certificate"
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_accent_fg))
                setBackgroundResource(R.drawable.bg_trace_v6_cta_primary)
                layoutParams = LinearLayout.LayoutParams(0, (44 * dp).toInt(), 1f)
                setOnClickListener {
                    dialog.dismiss()
                    openOfficialPdfReport(trace.personA.id, trace.personB.id)
                }
            }
            actionRow.addView(btnTree)
            actionRow.addView(btnPdf)
            body.addView(actionRow)
        }

        dialog.show()
    }

    // ==================== GLOBAL HANDOFFS (INTERACTIVE TREE, REPORT, PROFILE) ====================

    private fun openViewOnFullTree() {
        val st = explorerState ?: return
        val r = st.focusedTraceResult
        val treeIntent = Intent(this, InteractiveTreeActivity::class.java).apply {
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
            if (r != null && r.isRelated) {
                val pathIds = ArrayList<String>()
                r.pathFromA.forEach { if (!pathIds.contains(it.id)) pathIds.add(it.id) }
                r.commonAncestors.forEach { if (!pathIds.contains(it.id)) pathIds.add(it.id) }
                r.commonAncestor?.id?.let { if (!pathIds.contains(it)) pathIds.add(it) }
                r.pathFromB.forEach { if (!pathIds.contains(it.id)) pathIds.add(it.id) }

                val mrcaIds = ArrayList<String>()
                r.commonAncestors.forEach { if (!mrcaIds.contains(it.id)) mrcaIds.add(it.id) }
                r.commonAncestor?.id?.let { if (!mrcaIds.contains(it)) mrcaIds.add(it) }

                putExtra("highlightPersonAId", r.personA.id)
                putExtra("highlightPersonBId", r.personB.id)
                putStringArrayListExtra("highlightPathIds", pathIds)
                putStringArrayListExtra("highlightMrcaIds", mrcaIds)
                putExtra("viewMode", "TRACE_HIGHLIGHT")
            } else {
                putExtra("HIGHLIGHT_MEMBER_ID", st.anchor.id)
            }
        }
        startActivity(treeIntent)
    }

    private fun openOfficialPdfReport(personAId: String, personBId: String) {
        firestoreHelper.logUserPlatformTrail(
            actionType = "BLOODLINE_CERT_EXPORTED",
            category = "EXPORTS",
            details = "User {user} opened a Bloodline Relationship Certificate report (metadata only)."
        )
        startActivity(Intent(this, RelationshipReportActivity::class.java).apply {
            putExtra("personAId", personAId)
            putExtra("personBId", personBId)
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
        })
    }

    private fun openMemberProfile(personId: String) {
        startActivity(Intent(this, MemberDetailActivity::class.java).apply {
            putExtra("PERSON_ID", personId)
            putExtra("personId", personId)
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
        })
    }

    // ==================== REUSABLE SHEET COMPONENT BUILDERS ====================

    private fun styleTransparentSheetContainer(dialog: BottomSheetDialog) {
        dialog.setOnShowListener {
            val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            sheet?.setBackgroundColor(Color.TRANSPARENT)
            sheet?.let {
                BottomSheetBehavior.from(it).apply {
                    state = BottomSheetBehavior.STATE_EXPANDED
                    skipCollapsed = true
                }
            }
        }
    }

    private fun addFilterChip(container: LinearLayout, label: String, active: Boolean, onClick: () -> Unit) {
        val dp = resources.displayMetrics.density
        val chip = TextView(this).apply {
            text = label
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setBackgroundResource(if (active) R.drawable.bg_trace_v6_pill_soft else R.drawable.bg_trace_v6_pill_neutral)
            setTextColor(ContextCompat.getColor(this@TraceActivity, if (active) R.color.pillar_accent else R.color.pillar_ink_2))
            setPadding((11 * dp).toInt(), (6 * dp).toInt(), (11 * dp).toInt(), (6 * dp).toInt())
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (6 * dp).toInt() }
            setOnClickListener { onClick() }
        }
        container.addView(chip)
    }

    private fun buildGroupHeader(title: String, tag: String): View {
        val dp = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (6 * dp).toInt()
                bottomMargin = (6 * dp).toInt()
            }
            addView(TextView(this@TraceActivity).apply {
                text = title.uppercase(Locale.ROOT)
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
                letterSpacing = 0.06f
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_3))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (tag.isNotBlank()) {
                addView(TextView(this@TraceActivity).apply {
                    text = tag
                    textSize = 9.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
                    setBackgroundResource(R.drawable.bg_trace_v6_pill_neutral)
                    setPadding((7 * dp).toInt(), (2 * dp).toInt(), (7 * dp).toInt(), (2 * dp).toInt())
                })
            }
        }
    }

    private fun buildTwoColumnPersonCards(
        members: List<Person>,
        selectedId: String?,
        onPick: (Person) -> Unit
    ): View {
        val dp = resources.displayMetrics.density
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * dp).toInt() }
        }
        for (i in members.indices step 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (7 * dp).toInt() }
            }
            val left = members[i]
            val right = members.getOrNull(i + 1)
            row.addView(buildMiniMemberCard(left, displaySub = left.gender.ifBlank { "Member" }, isSelected = left.id == selectedId, hasRightSibling = true) { onPick(left) })
            if (right != null) {
                row.addView(buildMiniMemberCard(right, displaySub = right.gender.ifBlank { "Member" }, isSelected = right.id == selectedId, hasRightSibling = false) { onPick(right) })
            } else {
                row.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                })
            }
            wrapper.addView(row)
        }
        return wrapper
    }

    private fun buildTwoColumnFocusCards(
        items: List<GenerationBloodlineExplorerEngine.GenerationFocusItem>,
        selectedId: String?,
        onPick: (GenerationBloodlineExplorerEngine.GenerationFocusItem) -> Unit
    ): View {
        val dp = resources.displayMetrics.density
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * dp).toInt() }
        }
        for (i in items.indices step 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (7 * dp).toInt() }
            }
            val left = items[i]
            val right = items.getOrNull(i + 1)
            row.addView(
                buildMiniMemberCard(
                    person = left.person,
                    displaySub = "${left.summary.shortRoleOfTarget} · ${left.summary.percentageLabel}",
                    isSelected = left.person.id == selectedId,
                    hasRightSibling = true
                ) { onPick(left) }
            )
            if (right != null) {
                row.addView(
                    buildMiniMemberCard(
                        person = right.person,
                        displaySub = "${right.summary.shortRoleOfTarget} · ${right.summary.percentageLabel}",
                        isSelected = right.person.id == selectedId,
                        hasRightSibling = false
                    ) { onPick(right) }
                )
            } else {
                row.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                })
            }
            wrapper.addView(row)
        }
        return wrapper
    }

    private fun buildMiniMemberCard(
        person: Person,
        displaySub: String,
        isSelected: Boolean,
        hasRightSibling: Boolean,
        onClick: () -> Unit
    ): View {
        val dp = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(if (isSelected) R.drawable.bg_trace_v6_tile_active else R.drawable.bg_trace_v6_tile)
            setPadding((9 * dp).toInt(), (9 * dp).toInt(), (9 * dp).toInt(), (9 * dp).toInt())
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (hasRightSibling) marginEnd = (7 * dp).toInt()
            }
            val av = TextView(this@TraceActivity).apply {
                gravity = Gravity.CENTER
                textSize = 10.5f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams((32 * dp).toInt(), (32 * dp).toInt()).apply {
                    marginEnd = (8 * dp).toInt()
                }
            }
            bindMedallionCircle(av, null, person, sizeDp = 32, strokeDp = 1.6f)
            addView(av)

            val col = LinearLayout(this@TraceActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this@TraceActivity).apply {
                text = displayName(person)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink))
            })
            col.addView(TextView(this@TraceActivity).apply {
                text = displaySub
                textSize = 10.2f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
            })
            addView(col)
            setOnClickListener { onClick() }
        }
    }

    private fun buildAllGenBanner(st: GenerationExplorerState, onClick: () -> Unit): View {
        val dp = resources.displayMetrics.density
        val genOrd = RelationshipExplainer.formatOrdinal(st.selectedGenDepth)
        val isSelected = st.focusedTargetId == null
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(if (isSelected) R.drawable.bg_trace_v6_tile_active else R.drawable.bg_trace_v6_tile)
            setPadding((11 * dp).toInt(), (10 * dp).toInt(), (11 * dp).toInt(), (10 * dp).toInt())
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * dp).toInt() }

            val badge = TextView(this@TraceActivity).apply {
                text = "All"
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_accent))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_accent_soft))
                    setStroke((1.5f * dp).toInt(), ContextCompat.getColor(this@TraceActivity, R.color.pillar_accent))
                }
                layoutParams = LinearLayout.LayoutParams((34 * dp).toInt(), (34 * dp).toInt()).apply {
                    marginEnd = (10 * dp).toInt()
                }
            }
            addView(badge)

            val col = LinearLayout(this@TraceActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this@TraceActivity).apply {
                text = "All up to $genOrd Gen (${st.focusItems.size})"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink))
            })
            col.addView(TextView(this@TraceActivity).apply {
                text = "Trace all ${st.focusItems.size} biological blood relatives together"
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
            })
            addView(col)
            setOnClickListener { onClick() }
        }
    }

    private fun buildMetrics3Row(
        m1: Triple<String, String, Boolean>,
        m2: Triple<String, String, Boolean>,
        m3: Triple<String, String, Boolean>
    ): View {
        val dp = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * dp).toInt() }

            listOf(m1, m2, m3).forEachIndexed { idx, (big, sub, isAcc) ->
                val box = LinearLayout(this@TraceActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.bg_trace_v6_tile)
                    setPadding((6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < 2) marginEnd = (7 * dp).toInt()
                    }
                    addView(TextView(this@TraceActivity).apply {
                        text = big
                        textSize = 14.5f
                        setTypeface(null, Typeface.BOLD)
                        maxLines = 1
                        setTextColor(
                            ContextCompat.getColor(
                                this@TraceActivity,
                                if (isAcc) R.color.pillar_accent else R.color.pillar_ink
                            )
                        )
                    })
                    addView(TextView(this@TraceActivity).apply {
                        text = sub.uppercase(Locale.ROOT)
                        textSize = 9f
                        setTypeface(null, Typeface.BOLD)
                        maxLines = 1
                        setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_3))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = (2 * dp).toInt() }
                    })
                }
                addView(box)
            }
        }
    }

    private fun buildChainStepRow(
        person: Person,
        subtitle: String,
        rightBadge: String,
        onClick: () -> Unit
    ): View {
        val dp = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_trace_v6_track)
            setPadding((9 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (6 * dp).toInt() }

            val dot = TextView(this@TraceActivity).apply {
                gravity = Gravity.CENTER
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams((28 * dp).toInt(), (28 * dp).toInt()).apply {
                    marginEnd = (9 * dp).toInt()
                }
            }
            bindMedallionCircle(dot, null, person, sizeDp = 28, strokeDp = 1.5f)
            addView(dot)

            val col = LinearLayout(this@TraceActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this@TraceActivity).apply {
                text = displayName(person)
                textSize = 12.2f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink))
            })
            col.addView(TextView(this@TraceActivity).apply {
                text = subtitle
                textSize = 10.6f
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
            })
            addView(col)

            addView(TextView(this@TraceActivity).apply {
                text = rightBadge
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_accent))
                setPadding((6 * dp).toInt(), 0, 0, 0)
            })
            setOnClickListener { onClick() }
        }
    }

    private fun makeKicker(text: String): TextView {
        val dp = resources.displayMetrics.density
        return TextView(this).apply {
            this.text = text
            textSize = 9.5f
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.08f
            setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_accent))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (4 * dp).toInt() }
        }
    }

    private fun makeTwoWayHeading(text: String): TextView {
        val dp = resources.displayMetrics.density
        return TextView(this).apply {
            this.text = text
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (5 * dp).toInt() }
        }
    }

    private fun makeStoryParagraph(text: String): TextView {
        val dp = resources.displayMetrics.density
        return TextView(this).apply {
            this.text = text
            textSize = 12.2f
            setLineSpacing(2f * dp, 1f)
            setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * dp).toInt() }
        }
    }

    private fun buildEmptySheetHint(msg: String): TextView {
        val dp = resources.displayMetrics.density
        return TextView(this).apply {
            text = msg
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_ink_2))
            setPadding((12 * dp).toInt(), (24 * dp).toInt(), (12 * dp).toInt(), (24 * dp).toInt())
        }
    }

    private fun bindMedallionCircle(
        tv: TextView,
        ivPhoto: ImageView?,
        person: Person,
        sizeDp: Int,
        strokeDp: Float
    ) {
        val initials = buildTwoLetterInitials(person)
        tv.text = initials
        GenderMedallionPalette.bindAvatarMedallion(
            context = this,
            textView = tv,
            photoView = ivPhoto,
            person = person,
            initialsFallback = initials,
            sizeDp = sizeDp,
            strokeDp = strokeDp
        )
        if (ivPhoto != null && person.photoBase64.isNotBlank()) {
            val bmp = DocumentHelper.getCachedCircularAvatar(person.photoBase64, (sizeDp * resources.displayMetrics.density).toInt().coerceAtLeast(64))
            if (bmp != null) {
                ivPhoto.setImageBitmap(bmp)
                ivPhoto.visibility = View.VISIBLE
            } else {
                ivPhoto.visibility = View.GONE
            }
        } else {
            ivPhoto?.visibility = View.GONE
        }
    }

    private fun buildTwoLetterInitials(p: Person): String {
        val f = p.firstName.trim().firstOrNull()?.uppercaseChar()
        val l = p.lastName.trim().firstOrNull()?.uppercaseChar()
        return when {
            f != null && l != null -> "$f$l"
            f != null -> "$f"
            l != null -> "$l"
            else -> "?"
        }
    }

    private fun openNonBiologicalDeepLinkSheet(trace: com.example.btproject2.models.TraceResult) {
        val summary = RelationshipExplainer.buildNaturalSummary(trace)
        val dialog = BottomSheetDialog(this, com.google.android.material.R.style.Theme_Design_BottomSheetDialog)
        val view = layoutInflater.inflate(R.layout.bottom_sheet_trace_explain, null)
        dialog.setContentView(view)
        styleTransparentSheetContainer(dialog)

        view.findViewById<View>(R.id.btnExplainClose).setOnClickListener { dialog.dismiss() }
        val body = view.findViewById<LinearLayout>(R.id.layoutExplainBody)
        val dp = resources.displayMetrics.density

        body.addView(
            buildMetrics3Row(
                Triple("0%", "Shared Blood", true),
                Triple("${trace.confidenceScore}%", "Confidence", false),
                Triple(summary.degreeLabel, summary.routesLabel, false)
            )
        )
        val storyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_trace_v6_card_15)
            setPadding((13 * dp).toInt(), (13 * dp).toInt(), (13 * dp).toInt(), (13 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * dp).toInt() }
        }
        storyCard.addView(makeKicker("NON-BIOLOGICAL CONNECTION (0% SHARED BLOOD)"))
        storyCard.addView(makeTwoWayHeading(summary.twoWayRole))
        storyCard.addView(makeStoryParagraph(summary.plainStory))
        body.addView(storyCard)

        val btnPdf = TextView(this).apply {
            text = "Open Official Report / PDF"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.pillar_accent_fg))
            setBackgroundResource(R.drawable.bg_trace_v6_cta_primary)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (46 * dp).toInt())
            setOnClickListener {
                dialog.dismiss()
                openOfficialPdfReport(trace.personA.id, trace.personB.id)
            }
        }
        body.addView(btnPdf)
        dialog.show()
    }

    private fun displayName(p: Person): String {
        if (TreePrivacyPolicyEngine.shouldHideIdentity(p, treePrivacy, effectiveRole)) {
            return "Private Member"
        }
        return listOf(p.firstName.trim(), p.lastName.trim(), p.suffix.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .ifEmpty { "Member" }
    }

    private fun firstNameProtected(p: Person): String {
        if (TreePrivacyPolicyEngine.shouldHideIdentity(p, treePrivacy, effectiveRole)) {
            return "Private Member"
        }
        return p.firstName.trim().ifEmpty { "Member" }
    }

    private fun simpleTextWatcher(onChange: () -> Unit): TextWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { onChange() }
        override fun afterTextChanged(s: Editable?) {}
    }

    companion object {
        /**
         * Preserved helper used by existing unit tests (`ComplexBloodlineAndQuoraScenariosTest`).
         */
        fun resolveInitialSpinnerIndices(
            persons: List<Person>,
            preselectedAId: String?,
            preselectedBId: String?
        ): Pair<Int, Int> {
            if (persons.isEmpty()) return -1 to -1

            val explicitA = if (!preselectedAId.isNullOrBlank()) {
                persons.indexOfFirst { it.id.equals(preselectedAId.trim(), ignoreCase = true) }
            } else -1

            val explicitB = if (!preselectedBId.isNullOrBlank()) {
                persons.indexOfFirst { it.id.equals(preselectedBId.trim(), ignoreCase = true) }
            } else -1

            val finalA = when {
                explicitA >= 0 -> explicitA
                explicitB == 0 && persons.size > 1 -> 1
                else -> 0
            }

            val finalB = when {
                explicitB >= 0 -> explicitB
                persons.size > 1 -> persons.indices.firstOrNull { it != finalA } ?: 0
                else -> 0
            }

            return finalA to finalB
        }

        /**
         * Preserved helper used by existing unit tests (`Category5ThemeAndNavigationTest`,
         * `ChildLinkingAndMiddleNameTest`).
         */
        fun filterTraceMembers(
            members: List<Person>,
            query: String,
            filter: String = "ALL"
        ): List<Person> {
            val trimmed = query.trim().lowercase(Locale.ROOT)
            return members.filter { person ->
                val matchesFilter = when (filter.uppercase(Locale.ROOT)) {
                    "LIVING" -> person.isLiving
                    "DECEASED" -> !person.isLiving
                    "MALE" -> person.gender.equals("Male", ignoreCase = true)
                    "FEMALE" -> person.gender.equals("Female", ignoreCase = true)
                    else -> true
                }
                if (!matchesFilter) return@filter false

                if (trimmed.isEmpty()) return@filter true
                ChildLinkingEligibilityEngine.matchesSearchQuery(person, query)
            }
        }
    }
}
