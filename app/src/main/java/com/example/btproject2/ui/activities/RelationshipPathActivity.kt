package com.example.btproject2.ui.activities

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.engine.BloodlineFlowGraphBuilder
import com.example.btproject2.engine.BloodlineStateEngine
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.FlowGraphModel
import com.example.btproject2.engine.FlowNode
import com.example.btproject2.engine.FlowNodeRole
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.CustomTreeLayout
import com.example.btproject2.models.Person
import com.example.btproject2.models.TraceResult
import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.SyncChangeType
import com.example.btproject2.sync.SyncEventListener
import com.example.btproject2.sync.TreeSyncEvent
import com.example.btproject2.ui.views.BloodlineFlowCanvasView
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.ThemePreferences
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import kotlin.math.roundToInt

class RelationshipPathActivity : AppCompatActivity(), SyncEventListener {

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = com.example.btproject2.firebase.AuthHelper()
    private val bloodlineTracer = BloodlineTracer()
    private var isViewer: Boolean = true
    private var currentUserRoleLabel: String = "Viewer"

    private var personAId: String = ""
    private var personBId: String = ""
    private var treeId: String = ""
    private var lastTraceResult: TraceResult? = null
    private var currentFlowModel: FlowGraphModel? = null
    private var latestPersonMap: Map<String, Person> = emptyMap()
    private var latestCustomLayout: CustomTreeLayout? = null

    // Toggle states for Floating Heritage Control Capsule
    private var showNearbyNodes = true
    private var softHapticEnabled = true
    private val speedCycle = floatArrayOf(0.75f, 1.0f, 1.5f)
    private var speedIndex = 1
    private var lastAppliedStageForDots = -1
    private var isSummaryExpanded = false

    // Bound views
    private lateinit var layoutRootContent: ViewGroup
    private lateinit var btnBack: ImageButton
    private lateinit var btnQuickAssistPath: ImageButton
    private lateinit var dividerTreeReport: View
    private lateinit var dividerReportHelp: View
    private lateinit var tvSubtitle: TextView
    private lateinit var tvFlowStageChip: TextView
    private lateinit var layoutLiveSyncBanner: LinearLayout
    private lateinit var tvLiveSyncBanner: TextView
    private lateinit var layoutHeroSummary: View
    private lateinit var layoutBrokenLinkStrip: LinearLayout
    private lateinit var tvBrokenLinkStripText: TextView
    private lateinit var layoutSummaryTrigger: LinearLayout
    private lateinit var layoutSummaryDrawerBody: LinearLayout
    private lateinit var ivSummaryChevron: ImageView
    private lateinit var viewStatusDot: View
    private lateinit var tvConsanguinityBadge: TextView
    private lateinit var tvRelationshipHeading: TextView
    private lateinit var tvLiveBloodCounter: TextView
    private lateinit var tvSharedAncestorSummary: TextView
    private lateinit var btnHighlightOnTreeHeader: ImageButton
    private lateinit var btnViewReport: ImageButton
    private lateinit var flowCanvas: BloodlineFlowCanvasView
    private lateinit var tvCanvasModeBadge: TextView
    private lateinit var btnFlowFit: ImageButton
    private lateinit var pathContainer: LinearLayout
    private lateinit var layoutControlCapsule: LinearLayout
    private lateinit var layoutScrubberTrack: FrameLayout
    private lateinit var viewLiquidTrackFill: View
    private lateinit var layoutStepDots: LinearLayout
    private lateinit var btnToggleNeighbors: ImageButton
    private lateinit var btnToggleSpeed: TextView
    private lateinit var btnFlowPrev: ImageButton
    private lateinit var btnFlowPlayPause: ImageButton
    private lateinit var btnFlowNext: ImageButton
    private lateinit var btnToggleHaptic: ImageButton
    private lateinit var btnFlowReplay: ImageButton
    private lateinit var btnCameraFollowToggle: LinearLayout
    private lateinit var viewCameraDot: View
    private lateinit var tvCameraFollowLabel: TextView
    private lateinit var btnZoomOut: TextView
    private lateinit var btnFlowFitText: TextView
    private lateinit var btnZoomIn: TextView
    private lateinit var btnJumpStart: TextView
    private lateinit var btnJumpRoot: TextView
    private lateinit var btnJumpTarget: TextView
    private lateinit var tvCurrentGenBadge: TextView
    private lateinit var btnPlayText: TextView
    private lateinit var seekBarFlowTimeline: SeekBar
    private lateinit var btnFlowSkip: TextView
    private lateinit var viewPathMaleDot: View
    private lateinit var viewPathFemaleDot: View
    private lateinit var viewStoryAccentBar: View

    private val stepDotViews = mutableListOf<View>()
    private var isUserDraggingSeekBar = false

    override val subscriberKey: String
        get() = "RelationshipPathActivity_${personAId}_${personBId}"

    override val screenType: AffectedScreen
        get() = AffectedScreen.RELATIONSHIP_PATH

    override val interestedTreeId: String?
        get() = treeId.ifBlank { null }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_relationship_path)

        bindViews()

        personAId = intent.getStringExtra("personAId") ?: run { finish(); return }
        personBId = intent.getStringExtra("personBId") ?: run { finish(); return }
        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)

        btnBack.setOnClickListener { finish() }
        btnQuickAssistPath.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.newInstance(
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.RELATIONSHIP_PATH
            ).show(supportFragmentManager, "QuickAssistPath")
        }
        layoutSummaryTrigger.setOnClickListener { toggleSummaryDrawer() }

        setupCanvasAndCapsuleListeners()
        loadUserRole()
        loadInitialTreeAndRender()
    }

    private fun loadUserRole() {
        if (treeId.isBlank()) return
        val uid = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.getTree(treeId,
            onSuccess = { tree ->
                if (tree == null) {
                    isViewer = true
                    currentUserRoleLabel = "Viewer"
                    return@getTree
                }
                firestoreHelper.getUserMembership(uid, treeId,
                    onSuccess = { member ->
                        val effective = com.example.btproject2.utils.TreePrivacyPolicyEngine.resolveEffectiveRole(
                            currentUserId = uid,
                            tree = tree,
                            member = member,
                            privacy = null
                        )
                        isViewer = !effective.hasEditRights
                        currentUserRoleLabel = when (effective) {
                            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.OWNER -> "Owner"
                            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.CO_OWNER -> "Co-Owner"
                            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.BACKUP_STEWARD,
                            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR -> "Editor"
                            else -> "Viewer"
                        }
                    },
                    onFailure = {
                        val effective = com.example.btproject2.utils.TreePrivacyPolicyEngine.resolveEffectiveRole(
                            currentUserId = uid,
                            tree = tree,
                            member = null,
                            privacy = null,
                            networkFailed = true
                        )
                        isViewer = !effective.hasEditRights
                        currentUserRoleLabel = if (effective.isOwnerOrCoOwner) "Owner" else "Viewer"
                    }
                )
            },
            onFailure = {
                isViewer = true
                currentUserRoleLabel = "Viewer"
            }
        )
    }

    override fun onStart() {
        super.onStart()
        flowCanvas.updateThemeColors()
        applyActionButtonsTheme()
        if (treeId.isNotBlank()) {
            CentralTreeSynchronizer.getInstance().startRealtimeListener(treeId)
        }
        CentralTreeSynchronizer.getInstance().registerListener(this)
        // Re-check cache silently in case a user edited a relative and returned from MemberDetail / EditMember
        val cached = FirestoreHelper.getCachedPersons(treeId)
        if (!cached.isNullOrEmpty() && currentFlowModel != null) {
            latestPersonMap = cached.associateBy { it.id }
            latestCustomLayout = FirestoreHelper.getCachedCustomLayout(treeId) ?: latestCustomLayout
            reEvaluateAndUpdateModel(isFromLiveSync = false, syncNote = null)
        }
    }

    override fun onStop() {
        flowCanvas.pause()
        CentralTreeSynchronizer.getInstance().unregisterListener(this)
        super.onStop()
    }

    private fun bindViews() {
        layoutRootContent = findViewById(R.id.layoutRootContent)
        btnBack = findViewById(R.id.btnBack)
        btnQuickAssistPath = findViewById(R.id.btnQuickAssistPath)
        dividerTreeReport = findViewById(R.id.dividerTreeReport)
        dividerReportHelp = findViewById(R.id.dividerReportHelp)
        tvSubtitle = findViewById(R.id.tvPathSubtitle)
        tvFlowStageChip = findViewById(R.id.tvFlowStageChip)
        layoutLiveSyncBanner = findViewById(R.id.layoutLiveSyncBanner)
        tvLiveSyncBanner = findViewById(R.id.tvLiveSyncBanner)
        layoutHeroSummary = findViewById(R.id.layoutHeroSummary)
        layoutBrokenLinkStrip = findViewById(R.id.layoutBrokenLinkStrip)
        tvBrokenLinkStripText = findViewById(R.id.tvBrokenLinkStripText)
        layoutSummaryTrigger = findViewById(R.id.layoutSummaryTrigger)
        layoutSummaryDrawerBody = findViewById(R.id.layoutSummaryDrawerBody)
        ivSummaryChevron = findViewById(R.id.ivSummaryChevron)
        viewStatusDot = findViewById(R.id.viewStatusDot)
        tvConsanguinityBadge = findViewById(R.id.tvConsanguinityBadge)
        tvRelationshipHeading = findViewById(R.id.tvRelationshipHeading)
        tvLiveBloodCounter = findViewById(R.id.tvLiveBloodCounter)
        tvSharedAncestorSummary = findViewById(R.id.tvSharedAncestorSummary)
        btnHighlightOnTreeHeader = findViewById(R.id.btnHighlightOnTreeHeader)
        btnViewReport = findViewById(R.id.btnViewReport)
        flowCanvas = findViewById(R.id.bloodlineFlowCanvas)
        tvCanvasModeBadge = findViewById(R.id.tvCanvasModeBadge)
        btnFlowFit = findViewById(R.id.btnFlowFit)
        pathContainer = findViewById(R.id.pathContainer)
        layoutControlCapsule = findViewById(R.id.layoutControlCapsule)
        layoutScrubberTrack = findViewById(R.id.layoutScrubberTrack)
        viewLiquidTrackFill = findViewById(R.id.viewLiquidTrackFill)
        layoutStepDots = findViewById(R.id.layoutStepDots)
        btnToggleNeighbors = findViewById(R.id.btnToggleNeighbors)
        btnToggleSpeed = findViewById(R.id.btnToggleSpeed)
        btnFlowPrev = findViewById(R.id.btnFlowPrev)
        btnFlowPlayPause = findViewById(R.id.btnFlowPlayPause)
        btnFlowNext = findViewById(R.id.btnFlowNext)
        btnToggleHaptic = findViewById(R.id.btnToggleHaptic)
        btnFlowReplay = findViewById(R.id.btnFlowReplay)
        btnCameraFollowToggle = findViewById(R.id.btnCameraFollowToggle)
        viewCameraDot = findViewById(R.id.viewCameraDot)
        tvCameraFollowLabel = findViewById(R.id.tvCameraFollowLabel)
        btnZoomOut = findViewById(R.id.btnZoomOut)
        btnFlowFitText = findViewById(R.id.btnFlowFitText)
        btnZoomIn = findViewById(R.id.btnZoomIn)
        btnJumpStart = findViewById(R.id.btnJumpStart)
        btnJumpRoot = findViewById(R.id.btnJumpRoot)
        btnJumpTarget = findViewById(R.id.btnJumpTarget)
        tvCurrentGenBadge = findViewById(R.id.tvCurrentGenBadge)
        btnPlayText = findViewById(R.id.btnPlayText)
        seekBarFlowTimeline = findViewById(R.id.seekBarFlowTimeline)
        btnFlowSkip = findViewById(R.id.btnFlowSkip)
        viewPathMaleDot = findViewById(R.id.viewPathMaleDot)
        viewPathFemaleDot = findViewById(R.id.viewPathFemaleDot)
        viewStoryAccentBar = findViewById(R.id.viewStoryAccentBar)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupCanvasAndCapsuleListeners() {
        flowCanvas.onPlaybackStateChanged = { stageIdx, isPlaying, fraction ->
            updateLiveStageHud(stageIdx, isPlaying, fraction)
        }
        flowCanvas.onCameraFollowChanged = { isFollowing ->
            updateCameraFollowHud(isFollowing)
        }
        flowCanvas.onNodeTapped = { node ->
            showNodeInspectorSheet(node)
        }

        btnFlowFit.setOnClickListener { flowCanvas.fitToScreen() }
        btnFlowFitText.setOnClickListener { flowCanvas.fitToScreen() }
        btnZoomIn.setOnClickListener { flowCanvas.zoomIn() }
        btnZoomOut.setOnClickListener { flowCanvas.zoomOut() }
        btnCameraFollowToggle.setOnClickListener {
            flowCanvas.setCameraFollowing(!flowCanvas.isCameraFollowing())
        }
        btnFlowPlayPause.setOnClickListener { flowCanvas.togglePlay() }
        btnPlayText.setOnClickListener { flowCanvas.togglePlay() }
        btnFlowPrev.setOnClickListener { flowCanvas.prevStage() }
        btnFlowNext.setOnClickListener { flowCanvas.nextStage() }
        btnFlowReplay.setOnClickListener { flowCanvas.replay() }
        btnJumpStart.setOnClickListener { flowCanvas.jumpToStage(0) }
        btnJumpRoot.setOnClickListener { flowCanvas.jumpToSharedRoot() }
        btnJumpTarget.setOnClickListener { flowCanvas.skipToEnd() }
        btnFlowSkip.setOnClickListener { flowCanvas.skipToEnd() }

        seekBarFlowTimeline.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    flowCanvas.scrubToFraction(progress / 1000f)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserDraggingSeekBar = true
            }
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserDraggingSeekBar = false
            }
        })

        btnToggleNeighbors.setOnClickListener {
            showNearbyNodes = !showNearbyNodes
            flowCanvas.setShowContextNodes(showNearbyNodes)
            updateToggleButtonAppearance()
            com.example.btproject2.utils.KinTraceAlert.show(
                this,
                if (showNearbyNodes) "Nearby family shown" else "Nearby family hidden"
            )
        }

        btnToggleHaptic.setOnClickListener {
            softHapticEnabled = !softHapticEnabled
            flowCanvas.setSoftHapticEnabled(softHapticEnabled)
            updateToggleButtonAppearance()
            com.example.btproject2.utils.KinTraceAlert.show(
                this,
                if (softHapticEnabled) "Soft water-drop tap ON" else "Soft water-drop tap OFF"
            )
        }

        btnToggleSpeed.setOnClickListener {
            speedIndex = (speedIndex + 1) % speedCycle.size
            val newSpeed = speedCycle[speedIndex]
            flowCanvas.setSpeedMultiplier(newSpeed)
            btnToggleSpeed.text = when (newSpeed) {
                0.75f -> "0.75x"
                1.5f -> "1.5x"
                else -> "1x"
            }
            updateToggleButtonAppearance()
        }

        layoutScrubberTrack.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val frac = (event.x / v.width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    flowCanvas.scrubToFraction(frac)
                    true
                }
                else -> false
            }
        }

        btnViewReport.setOnClickListener {
            val result = lastTraceResult ?: return@setOnClickListener
            val intent = Intent(this, RelationshipReportActivity::class.java).apply {
                putExtra("personAId", result.personA.id)
                putExtra("personBId", result.personB.id)
                putExtra("treeId", treeId)
            }
            startActivity(intent)
        }

        btnHighlightOnTreeHeader.setOnClickListener {
            openHighlightOnInteractiveTree()
        }

        updateToggleButtonAppearance()
    }

    private fun loadInitialTreeAndRender() {
        latestCustomLayout = FirestoreHelper.getCachedCustomLayout(treeId)
        val cached = FirestoreHelper.getCachedPersons(treeId)
        val cachedMap = cached?.associateBy { it.id }

        if (cachedMap != null && cachedMap.containsKey(personAId) && cachedMap.containsKey(personBId)) {
            latestPersonMap = cachedMap
            val result = bloodlineTracer.trace(personAId, personBId, cachedMap)
            renderTraceResult(result, cachedMap, latestCustomLayout)
        } else {
            firestoreHelper.loadEntireTree(
                treeId = treeId,
                onSuccess = { personMap ->
                    latestPersonMap = personMap
                    if (personMap.containsKey(personAId) && personMap.containsKey(personBId)) {
                        val result = bloodlineTracer.trace(personAId, personBId, personMap)
                        renderTraceResult(result, personMap, latestCustomLayout)
                    }
                },
                onFailure = {
                    com.example.btproject2.utils.KinTraceAlert.show(this, "Could not load family tree records.")
                }
            )
        }

        if (treeId.isNotBlank()) {
            firestoreHelper.getCustomTreeLayout(
                treeId = treeId,
                onSuccess = { layout ->
                    if (layout != null) {
                        latestCustomLayout = layout
                        if (latestPersonMap.containsKey(personAId) && latestPersonMap.containsKey(personBId)) {
                            reEvaluateAndUpdateModel(isFromLiveSync = false, syncNote = null)
                        }
                    }
                }
            )
        }
    }

    private fun toggleSummaryDrawer() {
        isSummaryExpanded = !isSummaryExpanded
        TransitionManager.beginDelayedTransition(
            layoutRootContent,
            AutoTransition().apply { duration = 200L }
        )
        layoutSummaryDrawerBody.visibility = if (isSummaryExpanded) View.VISIBLE else View.GONE
        ivSummaryChevron.animate()
            .rotation(if (isSummaryExpanded) 180f else 0f)
            .setDuration(200L)
            .start()
    }

    private fun renderTraceResult(
        result: TraceResult,
        personMap: Map<String, Person>,
        customLayout: CustomTreeLayout?
    ) {
        lastTraceResult = result
        val model = BloodlineFlowGraphBuilder.build(result, personMap, customLayout)
        currentFlowModel = model

        tvSubtitle.text = "${result.personA.firstName} ↔ ${result.personB.firstName}"
        layoutHeroSummary.visibility = View.VISIBLE
        if (result.brokenLinkWarnings.isNotEmpty()) {
            layoutBrokenLinkStrip.visibility = View.VISIBLE
            tvBrokenLinkStripText.text = "Some family links need a quick fix (${result.brokenLinkWarnings.size}) · Tap to repair"
            layoutBrokenLinkStrip.setOnClickListener {
                com.example.btproject2.ui.dialogs.LinkIntegrityShieldDialogs.showBrokenLinksRepairSheet(
                    activity = this,
                    warnings = result.brokenLinkWarnings,
                    treeId = treeId
                )
            }
        } else {
            layoutBrokenLinkStrip.visibility = View.GONE
            layoutBrokenLinkStrip.setOnClickListener(null)
        }
        pathContainer.visibility = View.GONE
        flowCanvas.visibility = View.VISIBLE

        val genSpan = model.generationBands.size
        tvCanvasModeBadge.text = if (genSpan >= 5) {
            "Living River · $genSpan Generations (Drag scrollbar)"
        } else {
            "Living River · Tap any person"
        }

        val ordSuffix = getOrdinalSuffix(result.degreeOfConsanguinity)
        val subtypeSuffix = if (result.bloodlineSubtype.isNotBlank()) " · ${result.bloodlineSubtype.uppercase()}" else ""
        val warningBadge = if (model.hasConsanguineousWarning) " · VERIFIED BIOLOGICAL (NOT MARRIED)" else ""

        tvConsanguinityBadge.text = if (!result.isBiologicalBloodRelated) {
            "${result.relationshipCategory.uppercase()}$subtypeSuffix$warningBadge"
        } else {
            "${result.degreeOfConsanguinity}$ordSuffix DEGREE · ${result.confidenceScore}% CONF.$subtypeSuffix$warningBadge"
        }

        tvRelationshipHeading.text = when {
            result.bloodlineSubtype.isBlank() || result.relationshipCategory != "Collateral" -> result.relationshipType
            result.bloodlineSubtype.startsWith(result.relationshipType, ignoreCase = true) -> result.bloodlineSubtype
            result.relationshipType.contains(result.bloodlineSubtype, ignoreCase = true) -> result.relationshipType
            else -> "${result.relationshipType} (${result.bloodlineSubtype})"
        }

        val showTree = result.isRelated && !model.isDisconnectedBranch
        val showReport = result.isRelated
        btnHighlightOnTreeHeader.visibility = if (showTree) View.VISIBLE else View.GONE
        btnViewReport.visibility = if (showReport) View.VISIBLE else View.GONE
        dividerTreeReport.visibility = if (showTree && showReport) View.VISIBLE else View.GONE
        dividerReportHelp.visibility = if (showTree || showReport) View.VISIBLE else View.GONE
        layoutControlCapsule.visibility = if (model.stages.size > 1) View.VISIBLE else View.GONE

        applyActionButtonsTheme()
        buildStepDots(model.stages.size)

        flowCanvas.setShowContextNodes(showNearbyNodes)
        flowCanvas.setSoftHapticEnabled(softHapticEnabled)
        flowCanvas.setSpeedMultiplier(speedCycle[speedIndex])
        flowCanvas.setGraph(model, startAtStage = 0, autoPlay = model.stages.size > 1)
    }

    private fun buildStepDots(count: Int) {
        layoutStepDots.removeAllViews()
        stepDotViews.clear()
        lastAppliedStageForDots = -1
        if (count <= 1) return

        val dotSize = (10 * resources.displayMetrics.density).roundToInt()
        for (i in 0 until count) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dotSize, dotSize)
                isClickable = true
                isFocusable = true
                setOnClickListener { flowCanvas.jumpToStage(i) }
            }
            stepDotViews.add(dot)
            layoutStepDots.addView(dot)
            if (i < count - 1) {
                val spacer = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                }
                layoutStepDots.addView(spacer)
            }
        }
    }

    private fun updateLiveStageHud(stageIdx: Int, isPlaying: Boolean, timelineFraction: Float) {
        val m = currentFlowModel ?: return
        val safeIdx = stageIdx.coerceIn(0, maxOf(0, m.stages.lastIndex))
        val stage = m.stages.getOrNull(safeIdx) ?: return

        val cleanStepLabel = stage.shortLabel.replace(" (0%)", "").trim()
        val focusGen = stage.focusNodeIds.lastOrNull()
            ?.let { id -> (m.primaryNodes + m.contextNodes).firstOrNull { it.id == id }?.generationNumber }
            ?: 1
        tvFlowStageChip.text = if (m.stages.size > 1) {
            "STEP $safeIdx OF ${m.stages.lastIndex} · GEN $focusGen"
        } else {
            cleanStepLabel.uppercase()
        }
        tvCurrentGenBadge.text = "Gen $focusGen"

        // Calm Story Headline + Plain-English Subtitle (Prototype State 3 Ribbon)
        val mainTargetNode = stage.focusNodeIds.lastOrNull()
            ?.let { id -> m.primaryNodes.firstOrNull { it.id == id } }
        val isRootStage = safeIdx == m.rootStageIndex &&
            safeIdx > 0 &&
            safeIdx < m.stages.lastIndex &&
            mainTargetNode?.role == FlowNodeRole.PEAK_ANCESTOR
        tvRelationshipHeading.text = when {
            safeIdx == 0 -> "Start at ${mainTargetNode?.fullName ?: m.traceResult.personA.firstName}"
            safeIdx == m.stages.lastIndex -> "${m.headlineTitle} (${mainTargetNode?.shortName ?: m.traceResult.personB.firstName})"
            isRootStage && mainTargetNode != null -> {
                val spouseUnion = m.coupleUnions.firstOrNull { it.leftNodeId == mainTargetNode.id || it.rightNodeId == mainTargetNode.id }
                val partnerId = if (spouseUnion?.leftNodeId == mainTargetNode.id) spouseUnion?.rightNodeId else spouseUnion?.leftNodeId
                val partnerName = partnerId?.let { pid -> (m.primaryNodes + m.contextNodes).firstOrNull { it.id == pid }?.shortName }
                if (!partnerName.isNullOrBlank()) "Shared Root: ${mainTargetNode.shortName} & $partnerName" else "Shared Root: ${mainTargetNode.shortName}"
            }
            mainTargetNode != null -> "${mainTargetNode.shortName}: ${mainTargetNode.kinshipToA.replace(Regex("^\\d+°\\s*"), "")}"
            else -> cleanStepLabel
        }
        tvSharedAncestorSummary.text = stage.narrationText
        tvLiveBloodCounter.text = when {
            isRootStage -> "SHARED ROOT"
            stage.bloodBadgeText == "Start" -> "START"
            else -> stage.bloodBadgeText.uppercase()
        }

        val toneColor = when (stage.badgeTone) {
            "warn" -> ContextCompat.getColor(this, R.color.danger)
            else -> ContextCompat.getColor(this, R.color.trace_accent)
        }
        tvLiveBloodCounter.setTextColor(toneColor)
        viewStoryAccentBar.setBackgroundColor(toneColor)

        if (!isUserDraggingSeekBar) {
            val targetProgress = (timelineFraction.coerceIn(0f, 1f) * 1000f).roundToInt()
            if (seekBarFlowTimeline.progress != targetProgress) {
                seekBarFlowTimeline.progress = targetProgress
            }
        }

        // Sync Play/Pause/Replay button label & orb icon
        val atEnd = !isPlaying && timelineFraction >= 0.99f
        btnPlayText.text = when {
            isPlaying -> "Pause"
            atEnd -> "Replay"
            else -> "Play"
        }

        when {
            isPlaying -> btnFlowPlayPause.setImageResource(R.drawable.ic_flow_pause)
            atEnd -> btnFlowPlayPause.setImageResource(R.drawable.ic_flow_replay)
            else -> btnFlowPlayPause.setImageResource(R.drawable.ic_flow_play)
        }
        val orbIconTint = ContextCompat.getColor(this, R.color.btn_gold_text)
        btnFlowPlayPause.imageTintList = ColorStateList.valueOf(orbIconTint)
    }

    private fun updateToggleButtonAppearance() {
        val goldTint = ContextCompat.getColor(this, R.color.gold_accent)
        val mutedTint = ContextCompat.getColor(this, R.color.text_secondary)

        btnToggleNeighbors.setBackgroundResource(
            if (showNearbyNodes) R.drawable.bg_flow_icon_active else android.R.color.transparent
        )
        btnToggleNeighbors.imageTintList = ColorStateList.valueOf(if (showNearbyNodes) goldTint else mutedTint)

        btnToggleHaptic.setBackgroundResource(
            if (softHapticEnabled) R.drawable.bg_flow_icon_active else android.R.color.transparent
        )
        btnToggleHaptic.imageTintList = ColorStateList.valueOf(if (softHapticEnabled) goldTint else mutedTint)

        val boosted = speedCycle[speedIndex] != 1.0f
        btnToggleSpeed.setTextColor(if (boosted) goldTint else mutedTint)
    }

    private fun showNodeInspectorSheet(node: FlowNode) {
        val dialog = BottomSheetDialog(this)
        val pad = (18 * resources.displayMetrics.density).roundToInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(this@RelationshipPathActivity, R.color.forest_card))
            setPadding(pad, pad, pad, pad + (8 * resources.displayMetrics.density).roundToInt())
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val medSize = (42 * resources.displayMetrics.density).roundToInt()
        val isF = node.gender.equals("Female", ignoreCase = true)
        val isM = node.gender.equals("Male", ignoreCase = true)
        val medRing = ContextCompat.getColor(
            this,
            when { isF -> R.color.trace_female_ring; isM -> R.color.trace_male_ring; else -> R.color.gold_accent }
        )
        val medFill = ContextCompat.getColor(
            this,
            when { isF -> R.color.trace_female_fill; isM -> R.color.trace_male_fill; else -> R.color.trace_accent_soft }
        )
        val medInk = ContextCompat.getColor(
            this,
            when { isF -> R.color.trace_female_ink; isM -> R.color.trace_male_ink; else -> R.color.trace_accent_deep }
        )
        val medallionTv = TextView(this).apply {
            text = node.initials
            textSize = 13f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(medInk)
            layoutParams = LinearLayout.LayoutParams(medSize, medSize).apply {
                marginEnd = (12 * resources.displayMetrics.density).roundToInt()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(medFill)
                setStroke((2f * resources.displayMetrics.density).roundToInt().coerceAtLeast(1), medRing)
            }
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val nameTv = TextView(this).apply {
            text = node.fullName
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(ContextCompat.getColor(this@RelationshipPathActivity, R.color.text_primary))
        }
        val subTv = TextView(this).apply {
            text = "GEN ${node.generationNumber} · ${node.kinshipToA} · ${node.shareLabel}"
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(ContextCompat.getColor(this@RelationshipPathActivity, R.color.gold_accent))
        }
        titleCol.addView(nameTv)
        titleCol.addView(subTv)
        headerRow.addView(medallionTv)
        headerRow.addView(titleCol)
        root.addView(headerRow)

        if (node.isVerifiedConsanguineousBirth) {
            val warnBanner = TextView(this).apply {
                text = "Verified Biological · Not Married"
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@RelationshipPathActivity, R.color.danger))
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.topMargin = (10 * resources.displayMetrics.density).roundToInt()
                layoutParams = lp
            }
            root.addView(warnBanner)
        }

        val evidenceTitle = TextView(this).apply {
            text = "Why KinTrace Checked This Person"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@RelationshipPathActivity, R.color.text_secondary))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = (12 * resources.displayMetrics.density).roundToInt()
            layoutParams = lp
        }
        root.addView(evidenceTitle)

        val evidenceBody = TextView(this).apply {
            text = "${node.evidenceText}\nSide: ${node.lineageSide}"
            textSize = 13.5f
            setLineSpacing(0f, 1.3f)
            setTextColor(ContextCompat.getColor(this@RelationshipPathActivity, R.color.text_primary))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = (4 * resources.displayMetrics.density).roundToInt()
            layoutParams = lp
        }
        root.addView(evidenceBody)

        // Action CTA button: Add Missing Parent (ghost slot) OR View Full Profile (real person)
        val ctaTargetId = if (node.isMissingParentGhost) node.missingSlotForPersonId else node.person?.id
        if (!ctaTargetId.isNullOrBlank()) {
            val btnAction = MaterialButton(this).apply {
                text = if (node.isMissingParentGhost) {
                    val slotWord = if (node.missingSlotRole == "mother") "Mother" else "Father"
                    "Add Missing $slotWord →"
                } else {
                    "View Full Profile →"
                }
                isAllCaps = false
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this@RelationshipPathActivity, R.color.gold_accent))
                setTextColor(ContextCompat.getColor(this@RelationshipPathActivity, R.color.btn_gold_text))
                cornerRadius = (16 * resources.displayMetrics.density).roundToInt()
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.topMargin = (16 * resources.displayMetrics.density).roundToInt()
                layoutParams = lp
                setOnClickListener {
                    dialog.dismiss()
                    if (node.isMissingParentGhost && isViewer) {
                        com.example.btproject2.ui.dialogs.ActionRestrictedDialog.newInstance(
                            treeId = treeId,
                            treeName = "",
                            actionAttempted = "Add Missing Parent Link",
                            currentRole = currentUserRoleLabel,
                            requiredRole = "Editor"
                        ).show(supportFragmentManager, com.example.btproject2.ui.dialogs.ActionRestrictedDialog.TAG)
                        return@setOnClickListener
                    }
                    val destClass = if (node.isMissingParentGhost) {
                        EditMemberActivity::class.java
                    } else {
                        MemberDetailActivity::class.java
                    }
                    val navIntent = Intent(this@RelationshipPathActivity, destClass).apply {
                        putExtra("personId", ctaTargetId)
                        putExtra("TREE_ID", treeId)
                        putExtra("treeId", treeId)
                    }
                    startActivity(navIntent)
                }
            }
            root.addView(btnAction)
        }

        dialog.setContentView(root)
        dialog.show()
    }

    private fun openHighlightOnInteractiveTree() {
        val result = lastTraceResult ?: return
        val model = currentFlowModel
        val pathIds = LinkedHashSet<String>()
        result.pathFromA.forEach { pathIds.add(it.id) }
        result.commonAncestors.forEach { pathIds.add(it.id) }
        result.commonAncestor?.id?.let { pathIds.add(it) }
        result.pathFromB.forEach { pathIds.add(it.id) }
        result.allBloodlineRoutes.forEach { r ->
            r.pathFromA.forEach { pathIds.add(it.id) }
            r.pathFromB.forEach { pathIds.add(it.id) }
            pathIds.add(r.peakAncestor.id)
        }
        // Also include every recovered primary node (e.g., BOTH Clara & Walter on a marriage bridge sub-leg)
        model?.primaryNodes?.forEach { n -> pathIds.add(n.id) }

        val mrcaIdList = ArrayList<String>()
        result.commonAncestors.forEach { mrcaIdList.add(it.id) }
        result.commonAncestor?.id?.let { if (!mrcaIdList.contains(it)) mrcaIdList.add(it) }

        val isAffinity = result.relationshipCategory.contains("Affinity", ignoreCase = true) ||
            result.relationshipCategory.contains("Spousal", ignoreCase = true)

        val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
            putExtra("highlightPersonAId", result.personA.id)
            putExtra("highlightPersonBId", result.personB.id)
            putExtra("mrcaId", result.commonAncestor?.id)
            putStringArrayListExtra("mrcaIds", mrcaIdList)
            putExtra("isAffinityTrace", isAffinity)
            putStringArrayListExtra("highlightPathIds", ArrayList(pathIds))
            putExtra("viewMode", "TRACE_HIGHLIGHT")
            putExtra("TREE_ID", treeId)
        }
        startActivity(intent)
    }

    override fun onSyncEvent(event: TreeSyncEvent) {
        if (event.changeType == SyncChangeType.TREE_DELETED && event.treeId == treeId) {
            runOnUiThread {
                flowCanvas.pause()
                layoutLiveSyncBanner.visibility = View.VISIBLE
                tvLiveSyncBanner.text = "Notice: This family tree was removed."
            }
            return
        }

        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (event.changeType == SyncChangeType.TREE_LAYOUT_CHANGED) {
                latestCustomLayout = FirestoreHelper.getCachedCustomLayout(treeId)
                reEvaluateAndUpdateModel(isFromLiveSync = true, syncNote = "Tree layout order updated")
                return@runOnUiThread
            }

            if (event.changeType == SyncChangeType.MEMBER_DELETED &&
                (event.deletedPersonId == personAId || event.deletedPersonId == personBId)
            ) {
                flowCanvas.pause()
                com.example.btproject2.utils.KinTraceAlert.show(this, "A traced family member was just removed from this tree.")
                finish()
                return@runOnUiThread
            }

            val cached = FirestoreHelper.getCachedPersons(treeId).orEmpty()
            val updatedMap = cached.associateBy { it.id }
            if (!updatedMap.containsKey(personAId) || !updatedMap.containsKey(personBId)) {
                flowCanvas.pause()
                com.example.btproject2.utils.KinTraceAlert.show(this, "A traced family member was just removed from this tree.")
                finish()
                return@runOnUiThread
            }
            latestPersonMap = updatedMap
            val note = when (event.changeType) {
                SyncChangeType.MEMBER_ADDED -> {
                    val nm = event.primaryPerson?.let { "${it.firstName} ${it.lastName}".trim() } ?: "a new relative"
                    "Live Update · Added $nm — bloodline updated"
                }
                else -> "Live Update · Family records synced"
            }
            reEvaluateAndUpdateModel(isFromLiveSync = true, syncNote = note)
        }
    }

    private fun reEvaluateAndUpdateModel(isFromLiveSync: Boolean, syncNote: String?) {
        val map = latestPersonMap
        if (!map.containsKey(personAId) || !map.containsKey(personBId)) return
        val newResult = bloodlineTracer.trace(personAId, personBId, map)
        val newModel = BloodlineFlowGraphBuilder.build(newResult, map, latestCustomLayout)
        val oldSig = currentFlowModel?.signature
        if (oldSig != null && oldSig == newModel.signature) {
            // Unrelated change far away in the tree — keep animation calm without interrupting!
            return
        }
        if (isFromLiveSync && !syncNote.isNullOrBlank()) {
            layoutLiveSyncBanner.visibility = View.VISIBLE
            tvLiveSyncBanner.text = syncNote
        }
        renderTraceResult(newResult, map, latestCustomLayout)
    }

    private fun updateCameraFollowHud(isFollowing: Boolean) {
        val activeCol = ContextCompat.getColor(this, R.color.trace_accent)
        val idleCol = ContextCompat.getColor(this, R.color.trace_ink_2)
        val surfaceCol = ContextCompat.getColor(this, R.color.trace_surface)
        val idleBorder = ContextCompat.getColor(this, R.color.trace_border)
        val col = if (isFollowing) activeCol else idleCol
        val strokePx = (1f * resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
        tvCameraFollowLabel.text = if (isFollowing) "Camera Following" else "Free Pan"
        tvCameraFollowLabel.setTextColor(col)
        btnCameraFollowToggle.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 99f * resources.displayMetrics.density
            setColor(surfaceCol)
            setStroke(strokePx, if (isFollowing) activeCol else idleBorder)
        }
        viewCameraDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(col)
        }
    }

    private fun applyActionButtonsTheme() {
        val textPrimary = ContextCompat.getColor(this, R.color.trace_ink)
        val textSecondary = ContextCompat.getColor(this, R.color.trace_ink_2)
        val accentTint = ContextCompat.getColor(this, R.color.trace_accent)
        val dangerTint = ContextCompat.getColor(this, R.color.danger)

        btnBack.imageTintList = ColorStateList.valueOf(textPrimary)
        btnHighlightOnTreeHeader.imageTintList = ColorStateList.valueOf(accentTint)
        btnViewReport.imageTintList = ColorStateList.valueOf(accentTint)
        btnQuickAssistPath.imageTintList = ColorStateList.valueOf(accentTint)
        ivSummaryChevron.imageTintList = ColorStateList.valueOf(textSecondary)

        viewPathMaleDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(this@RelationshipPathActivity, R.color.trace_male_ring))
        }
        viewPathFemaleDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(this@RelationshipPathActivity, R.color.trace_female_ring))
        }
        updateCameraFollowHud(flowCanvas.isCameraFollowing())

        val dotColor = if (currentFlowModel?.hasConsanguineousWarning == true) dangerTint else accentTint
        val dotDrawable = (viewStatusDot.background as? GradientDrawable) ?: GradientDrawable().apply {
            shape = GradientDrawable.OVAL
        }
        dotDrawable.setColor(dotColor)
        viewStatusDot.background = dotDrawable
    }

    private fun getOrdinalSuffix(number: Int): String {
        return when {
            number % 100 in 11..13 -> "TH"
            number % 10 == 1 -> "ST"
            number % 10 == 2 -> "ND"
            number % 10 == 3 -> "RD"
            else -> "TH"
        }
    }
}
