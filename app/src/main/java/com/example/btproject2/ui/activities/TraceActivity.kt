package com.example.btproject2.ui.activities

import android.animation.ValueAnimator
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.example.btproject2.R
import com.example.btproject2.engine.BloodlineFlowGraphBuilder
import com.example.btproject2.engine.BloodlineStateEngine
import com.example.btproject2.engine.BloodlineStorybookBuilder
import com.example.btproject2.engine.BloodlineStorybookModel
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.engine.StorybookChapter
import com.example.btproject2.engine.StorybookMemberItem
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.Person
import com.example.btproject2.models.TraceResult
import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.SyncEventListener
import com.example.btproject2.sync.TreeSyncEvent
import com.example.btproject2.ui.views.BloodlineFlowCanvasView
import com.example.btproject2.ui.views.StorybookLiquidDiagramView
import com.example.btproject2.utils.ThemePreferences
import com.example.btproject2.utils.setDarkAdapter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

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
    private val traceExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeCancelToken: AtomicBoolean? = null
    private var activeBatchShowRunnable: Runnable? = null
    private var isRadarMode = false
    private var familyMembers = listOf<Person>()
    private var treeId = ""
    private var lastPersonAId = ""
    private var lastPersonBId = ""
    private var lastTraceResult: TraceResult? = null
    private var hasAutoTracedFromIntent = false
    private var hasAppliedPreselectionFromIntent = false
    private var hasPromptedPersonBFromIntent = false
    private var latestPersonMap: Map<String, Person> = emptyMap()
    private var isNodeInspectorExpanded = false
    private var isViewer: Boolean = true
    private var effectiveRole: com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole =
        com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
    private var treePrivacy = com.example.btproject2.models.PrivacySettings()

    // One-to-Everyone Bloodline Storybook state
    private var activeStorybookModel: BloodlineStorybookModel? = null
    private var activeStorybookFocalId: String = ""
    private var activeStorybookPageIdx: Int = 0
    private var renderedStorybookFocalId: String? = null
    private var spotlightRelativeId: String? = null
    private var expandedRelativesPageIdx: Int = -1
    private var lastTurnDirection: Int = 0 // 0 initial, +1 forward, -1 backward
    private var launchedWithPreselection: Boolean = false

    private val networkListener: (com.example.btproject2.utils.NetworkStateMonitor.NetworkState) -> Unit = { state ->
        com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.updateNetworkState(this, state) {
            val spinnerA = findViewById<android.widget.Spinner>(R.id.spinnerPersonA)
            val spinnerB = findViewById<android.widget.Spinner>(R.id.spinnerPersonB)
            if (spinnerA != null && spinnerB != null) {
                loadFamilyMembers(spinnerA, spinnerB)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("OPEN_STORYBOOK", false)) {
            intent.removeExtra("OPEN_STORYBOOK")
            findViewById<TextView?>(R.id.btnModeRadar)?.performClick()
        }
        val hasPre = !intent.getStringExtra("preselectedPersonA").isNullOrBlank() ||
            !intent.getStringExtra("personAId").isNullOrBlank() ||
            !intent.getStringExtra("preselectedPersonB").isNullOrBlank() ||
            !intent.getStringExtra("personBId").isNullOrBlank()
        if (hasPre) {
            launchedWithPreselection = true
            findViewById<View?>(R.id.btnBack)?.visibility = View.VISIBLE
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_trace)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)

        launchedWithPreselection = !intent.getStringExtra("preselectedPersonA").isNullOrBlank() ||
            !intent.getStringExtra("personAId").isNullOrBlank() ||
            !intent.getStringExtra("preselectedPersonB").isNullOrBlank() ||
            !intent.getStringExtra("personBId").isNullOrBlank()

        val btnBack = findViewById<TextView>(R.id.btnBack)
        btnBack.visibility = if (launchedWithPreselection) View.VISIBLE else View.GONE
        com.example.btproject2.utils.AdaptiveLayoutHelper.applySerifHeading(
            findViewById(R.id.tvTraceHeaderTitle),
            findViewById(R.id.tvTraceDegreeScaleTitle)
        )
        setupTraceDegreeScale()
        val spinnerA = findViewById<Spinner>(R.id.spinnerPersonA)
        val spinnerB = findViewById<Spinner>(R.id.spinnerPersonB)
        val btnTrace = findViewById<Button>(R.id.btnTrace)
        val resultContainer = findViewById<LinearLayout>(R.id.resultContainer)

        btnBack.setOnClickListener {
            val sbCont = findViewById<View?>(R.id.storybookContainer)
            if (sbCont?.visibility == View.VISIBLE || resultContainer.visibility == View.VISIBLE) {
                showPickerState()
            } else {
                finish()
            }
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val sbCont = findViewById<View?>(R.id.storybookContainer)
                if (sbCont?.visibility == View.VISIBLE || resultContainer.visibility == View.VISIBLE) {
                    showPickerState()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        setupStorybookControls()

        findViewById<BloodlineFlowCanvasView?>(R.id.tracePreviewCanvas)?.setPreviewPlateMode(true)
        findViewById<View?>(R.id.cardExpandableHierarchyPlate)?.setOnClickListener {
            openLiveRelationshipFlow()
        }
        findViewById<View?>(R.id.btnExploreMap)?.setOnClickListener {
            openLiveRelationshipFlow()
        }
        findViewById<View?>(R.id.btnSummaryEdit)?.setOnClickListener {
            showPickerState()
        }
        findViewById<View?>(R.id.btnSummarySwap)?.setOnClickListener {
            findViewById<View?>(R.id.btnSwapTracePersons)?.performClick()
        }
        findViewById<View?>(R.id.btnHeaderTree)?.setOnClickListener {
            findViewById<Button?>(R.id.btnHighlightOnTree)?.performClick()
        }
        findViewById<View?>(R.id.btnHeaderReport)?.setOnClickListener {
            findViewById<Button?>(R.id.btnViewFullReport)?.performClick()
        }
        findViewById<View?>(R.id.btnHeaderGuide)?.setOnClickListener {
            startActivity(Intent(this, RelationshipTypesActivity::class.java))
        }
        findViewById<View?>(R.id.btnToggleNodeInspector)?.setOnClickListener {
            isNodeInspectorExpanded = !isNodeInspectorExpanded
            findViewById<View?>(R.id.containerInspectedNodes)?.visibility = if (isNodeInspectorExpanded) View.VISIBLE else View.GONE
            findViewById<TextView?>(R.id.ivNodeInspectorArrow)?.text = if (isNodeInspectorExpanded) "Hide ›" else "Show ›"
        }

        val btnQuickAssistTrace = findViewById<View?>(R.id.btnQuickAssistTrace)
        btnQuickAssistTrace?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.newInstance(
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.TRACE
            ).show(supportFragmentManager, "QuickAssistTrace")
        }

        val layoutTraceGuideBanner = findViewById<View?>(R.id.layoutTraceGuideBanner)
        layoutTraceGuideBanner?.visibility = View.GONE
        findViewById<View?>(R.id.btnStartTraceTourPill)?.setOnClickListener {
            layoutTraceGuideBanner?.visibility = View.GONE
            com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialForced(
                this,
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.TRACE_BLOODLINE
            )
        }
        findViewById<View?>(R.id.btnDismissTraceGuideBanner)?.setOnClickListener {
            layoutTraceGuideBanner?.visibility = View.GONE
        }

        resultContainer.visibility = View.GONE

        // ── Floating Heritage Island Bottom Navigation Coordinator ──
        com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.setup(
            activity = this,
            activeTab = com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.NavTab.TRACE,
            treeIdProvider = { treeId },
            onProfileClicked = {
                // Return to home where account profile dialog is hosted
                val intent = Intent(this, HomeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                }
                startActivity(intent)
            }
        )

        val spinnerRadar = findViewById<Spinner>(R.id.spinnerRadarFocal)
        val btnModeCompare = findViewById<TextView>(R.id.btnModeCompare)
        val btnModeRadar = findViewById<TextView>(R.id.btnModeRadar)
        val layoutCompareMode = findViewById<LinearLayout>(R.id.layoutCompareMode)
        val layoutRadarMode = findViewById<LinearLayout>(R.id.layoutRadarMode)
        val btnRunRadar = findViewById<Button>(R.id.btnRunBloodlineRadar)
        val layoutBatchProgress = findViewById<LinearLayout>(R.id.layoutTraceBatchProgress)
        val tvBatchStatus = findViewById<TextView>(R.id.tvTraceBatchStatus)
        val progressBatch = findViewById<ProgressBar>(R.id.progressTraceBatch)
        val btnCancelBatch = findViewById<TextView>(R.id.btnCancelTraceBatch)

        val tvTraceHeaderSubtitle = findViewById<TextView>(R.id.tvTraceHeaderSubtitle)

        fun updateModeSwitchUI(radarActive: Boolean) {
            isRadarMode = radarActive
            val activeText = ContextCompat.getColor(this, R.color.btn_gold_text)
            val inactiveText = ContextCompat.getColor(this, R.color.text_secondary)
            btnModeCompare?.setBackgroundResource(if (!radarActive) R.drawable.bg_segmented_item_active else android.R.color.transparent)
            btnModeCompare?.setTextColor(if (!radarActive) activeText else inactiveText)
            btnModeRadar?.setBackgroundResource(if (radarActive) R.drawable.bg_segmented_item_active else android.R.color.transparent)
            btnModeRadar?.setTextColor(if (radarActive) activeText else inactiveText)
            tvTraceHeaderSubtitle?.text = if (radarActive) {
                "Choose one person to open their illustrated Bloodline Storybook."
            } else {
                "Select two family members to see how they are connected."
            }
            layoutCompareMode?.visibility = if (!radarActive) View.VISIBLE else View.GONE
            layoutRadarMode?.visibility = if (radarActive) View.VISIBLE else View.GONE
            if (radarActive) {
                findViewById<View?>(R.id.layoutRecentTraces)?.visibility = View.GONE
                showPickerState()
                updateRadarFocalCardViews()
                populateRadarQuickPreviews()
            } else {
                loadRecentTraceReports()
            }
        }

        btnModeCompare?.setOnClickListener { updateModeSwitchUI(false) }
        btnModeRadar?.setOnClickListener { updateModeSwitchUI(true) }

        if (intent.getBooleanExtra("OPEN_STORYBOOK", false)) {
            intent.removeExtra("OPEN_STORYBOOK")
            updateModeSwitchUI(true)
        }

        btnCancelBatch?.setOnClickListener {
            activeCancelToken?.set(true)
            activeBatchShowRunnable?.let { mainHandler.removeCallbacks(it) }
            layoutBatchProgress?.visibility = View.GONE
            com.example.btproject2.utils.KinTraceAlert.show(this, "Bloodline scan stopped")
        }

        loadFamilyMembers(spinnerA, spinnerB)

        val openSearchA = View.OnClickListener {
            showSpotlightMemberSearchSheet(isPersonA = true, spinnerA = spinnerA, spinnerB = spinnerB)
        }
        val openSearchB = View.OnClickListener {
            showSpotlightMemberSearchSheet(isPersonA = false, spinnerA = spinnerA, spinnerB = spinnerB)
        }
        val openSearchRadar = View.OnClickListener {
            showSpotlightMemberSearchSheet(
                isPersonA = true,
                spinnerA = spinnerA,
                spinnerB = spinnerB,
                customTitle = "Select a Family Member",
                onPersonSelectedOverride = { picked ->
                    val idx = familyMembers.indexOfFirst { it.id == picked.id }
                    if (idx >= 0) {
                        spinnerRadar?.setSelection(idx)
                        updateRadarFocalCardViews()
                    }
                }
            )
        }
        findViewById<View>(R.id.cardSelectPersonA)?.setOnClickListener(openSearchA)
        findViewById<View>(R.id.btnSpotlightPersonA)?.setOnClickListener(openSearchA)
        findViewById<View>(R.id.cardSelectPersonB)?.setOnClickListener(openSearchB)
        findViewById<View>(R.id.btnSpotlightPersonB)?.setOnClickListener(openSearchB)
        findViewById<View>(R.id.cardSelectRadarFocal)?.setOnClickListener(openSearchRadar)
        findViewById<View>(R.id.btnSpotlightRadarFocal)?.setOnClickListener(openSearchRadar)

        spinnerA.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_UP) {
                showSpotlightMemberSearchSheet(isPersonA = true, spinnerA = spinnerA, spinnerB = spinnerB)
            }
            true
        }
        spinnerB.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_UP) {
                showSpotlightMemberSearchSheet(isPersonA = false, spinnerA = spinnerA, spinnerB = spinnerB)
            }
            true
        }
        spinnerRadar?.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_UP) {
                openSearchRadar.onClick(spinnerRadar)
            }
            true
        }

        var swapRotationDegrees = 0f
        findViewById<View>(R.id.btnSwapTracePersons)?.setOnClickListener {
            if (familyMembers.isNotEmpty()) {
                val idxA = spinnerA.selectedItemPosition
                val idxB = spinnerB.selectedItemPosition
                if (idxA >= 0 && idxB >= 0) {
                    swapRotationDegrees += 180f
                    findViewById<View>(R.id.iconSwapTraceWrap)?.animate()
                        ?.rotation(swapRotationDegrees)
                        ?.setDuration(260L)
                        ?.start()

                    val cardA = findViewById<View>(R.id.cardSelectPersonA)
                    val cardB = findViewById<View>(R.id.cardSelectPersonB)
                    cardA?.animate()?.scaleX(0.97f)?.scaleY(0.97f)?.setDuration(110L)?.withEndAction {
                        cardA.animate().scaleX(1f).scaleY(1f).setDuration(130L).start()
                    }?.start()
                    cardB?.animate()?.scaleX(0.97f)?.scaleY(0.97f)?.setDuration(110L)?.withEndAction {
                        cardB.animate().scaleX(1f).scaleY(1f).setDuration(130L).start()
                    }?.start()

                    spinnerA.setSelection(idxB)
                    spinnerB.setSelection(idxA)
                    updatePickerSummaryViews()

                    // If a trace result is already displayed on screen and two distinct people are selected, auto-refresh perspective!
                    if (resultContainer.visibility == View.VISIBLE && idxA != idxB) {
                        btnTrace.performClick()
                    }
                }
            }
        }

        btnTrace.setOnClickListener {
            val indexA = spinnerA.selectedItemPosition
            val indexB = spinnerB.selectedItemPosition

            if (indexA < 0 || indexB < 0 || familyMembers.isEmpty()) {
                showMessage("Error", "Please select two people.")
                return@setOnClickListener
            }

            if (indexA == indexB) {
                showMessage("Error", "You selected the same person. Please choose two different family members.")
                return@setOnClickListener
            }

            val personAId = familyMembers[indexA].id
            val personBId = familyMembers[indexB].id

            fun executeTraceAsync(personMap: Map<String, Person>, isNetworkFallback: Boolean = false) {
                if (!personMap.containsKey(personAId) || !personMap.containsKey(personBId)) {
                    if (isNetworkFallback) {
                        showMessage("Error", "Selected persons could not be found in the family tree.")
                    }
                    return
                }

                activeCancelToken?.set(true)
                activeBatchShowRunnable?.let { mainHandler.removeCallbacks(it) }
                val cancelToken = AtomicBoolean(false)
                activeCancelToken = cancelToken

                val showDelayRunnable = Runnable {
                    if (!cancelToken.get() && !isFinishing && !isDestroyed) {
                        tvBatchStatus?.text = "Tracing multi-path bloodlines (${personMap.size} members)..."
                        progressBatch?.progress = 35
                        layoutBatchProgress?.visibility = View.VISIBLE
                    }
                }
                activeBatchShowRunnable = showDelayRunnable
                mainHandler.postDelayed(showDelayRunnable, 120L)

                val animStartMs = System.currentTimeMillis()
                startTraceCtaWave(btnTrace)

                traceExecutor.execute {
                    try {
                        val snap = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(personMap)
                        val result = bloodlineTracer.trace(personAId, personBId, personMap, prebuiltSnapshot = snap, cancelToken = cancelToken)
                        val elapsed = System.currentTimeMillis() - animStartMs
                        val waitMs = if (resultContainer.visibility == View.VISIBLE) 0L else (240L - elapsed).coerceAtLeast(0L)
                        mainHandler.postDelayed({
                            mainHandler.removeCallbacks(showDelayRunnable)
                            if (activeCancelToken === cancelToken) {
                                layoutBatchProgress?.visibility = View.GONE
                            }
                            resetTraceCtaWave(btnTrace)
                            if (cancelToken.get() || isFinishing || isDestroyed) return@postDelayed

                            latestPersonMap = personMap
                            displayResult(result, animateEntrance = resultContainer.visibility != View.VISIBLE)

                            val currentUserId = authHelper.getCurrentUserId() ?: ""
                            val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                            val nameA = "${result.personA.firstName} ${result.personA.lastName}"
                            val nameB = "${result.personB.firstName} ${result.personB.lastName}"
                            firestoreHelper.logActivity(
                                treeId = treeId,
                                userId = currentUserId,
                                userName = currentUserName,
                                type = "TRACE",
                                description = "Checked relationship between $nameA and $nameB: ${result.relationshipType}",
                                targetId = "$personAId|$personBId",
                                targetName = "$nameA & $nameB"
                            )
                            loadRecentTraceReports()
                        }, waitMs)
                    } catch (t: Throwable) {
                        mainHandler.post {
                            mainHandler.removeCallbacks(showDelayRunnable)
                            if (activeCancelToken === cancelToken) {
                                layoutBatchProgress?.visibility = View.GONE
                            }
                            resetTraceCtaWave(btnTrace)
                            if (!cancelToken.get() && !isFinishing && !isDestroyed) {
                                showMessage("Trace Notice", "Could not finish checking that connection: ${t.message ?: "Please refresh the tree."}")
                            }
                        }
                    }
                }
            }

            val cached = FirestoreHelper.getCachedPersons(treeId)
            val cachedMap = cached?.associateBy { it.id }
            if (cachedMap != null && cachedMap.containsKey(personAId) && cachedMap.containsKey(personBId)) {
                executeTraceAsync(cachedMap)
            } else {
                firestoreHelper.loadEntireTree(treeId,
                    onSuccess = { personMap ->
                        executeTraceAsync(personMap, isNetworkFallback = true)
                    },
                    onFailure = { error ->
                        showMessage("Error", "Failed to load family: ${error.message}")
                    }
                )
            }
        }

        btnRunRadar?.setOnClickListener {
            val focalIdx = spinnerRadar?.selectedItemPosition ?: spinnerA.selectedItemPosition
            if (focalIdx < 0 || focalIdx >= familyMembers.size) {
                showMessage("Select Person", "Please select a family member first.")
                return@setOnClickListener
            }
            val focalId = familyMembers[focalIdx].id
            launchStorybookScanForPerson(focalId, animateEntrance = true)
        }

        // View Full Official Report button (Module 6)
        findViewById<Button>(R.id.btnViewFullReport)?.setOnClickListener {
            if (lastPersonAId.isNotEmpty() && lastPersonBId.isNotEmpty()) {
                val intent = Intent(this, RelationshipReportActivity::class.java).apply {
                    putExtra("personAId", lastPersonAId)
                    putExtra("personBId", lastPersonBId)
                    putExtra("treeId", treeId)
                }
                startActivity(intent)
            }
        }

        // Trace Again button
        findViewById<Button>(R.id.btnTraceAgain).setOnClickListener {
            showPickerState()
        }

        // Explore Live Map button
        findViewById<Button>(R.id.btnViewPath).setOnClickListener {
            openLiveRelationshipFlow()
        }

        findViewById<Button>(R.id.btnHighlightOnTree)?.setOnClickListener {
            val r = lastTraceResult
            if (r != null && r.isRelated) {
                val pathIds = ArrayList<String>()
                pathIds.addAll(r.pathFromA.map { it.id })
                r.commonAncestors.forEach { pathIds.add(it.id) }
                r.commonAncestor?.id?.let { if (!pathIds.contains(it)) pathIds.add(it) }
                pathIds.addAll(r.pathFromB.map { it.id })

                val mrcaIdList = ArrayList<String>()
                r.commonAncestors.forEach { mrcaIdList.add(it.id) }
                r.commonAncestor?.id?.let { if (!mrcaIdList.contains(it)) mrcaIdList.add(it) }
                val isAffinity = r.relationshipCategory.contains("Affinity", ignoreCase = true) ||
                    r.relationshipCategory.contains("Spousal", ignoreCase = true)

                val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
                    putExtra("highlightPersonAId", r.personA.id)
                    putExtra("highlightPersonBId", r.personB.id)
                    putExtra("mrcaId", r.commonAncestor?.id)
                    putStringArrayListExtra("mrcaIds", mrcaIdList)
                    putExtra("isAffinityTrace", isAffinity)
                    putStringArrayListExtra("highlightPathIds", pathIds)
                    putExtra("viewMode", "TRACE_HIGHLIGHT")
                    putExtra("TREE_ID", treeId)
                }
                startActivity(intent)
            } else if (lastPersonAId.isNotEmpty() && lastPersonBId.isNotEmpty()) {
                val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
                    putExtra("highlightPersonAId", lastPersonAId)
                    putExtra("highlightPersonBId", lastPersonBId)
                    putExtra("viewMode", "TRACE_HIGHLIGHT")
                    putExtra("TREE_ID", treeId)
                }
                startActivity(intent)
            }
        }

        findViewById<Button>(R.id.btnLearnMore).setOnClickListener {
            startActivity(Intent(this, RelationshipTypesActivity::class.java))
        }

        applyActionButtonsTheme()
        loadTreeRoleAndPrivacy()
        loadRecentTraceReports()
    }

    private fun loadTreeRoleAndPrivacy() {
        if (treeId.isBlank()) return
        val uid = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.getPrivacySettings(treeId,
            onSuccess = { settings ->
                treePrivacy = settings
                refreshPrivacyProtectedUi()
            },
            onFailure = {}
        )
        firestoreHelper.getTree(treeId,
            onSuccess = { tree ->
                if (tree == null) {
                    effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                    isViewer = true
                    refreshPrivacyProtectedUi()
                } else {
                    firestoreHelper.getUserMembership(uid, treeId,
                        onSuccess = { member ->
                            effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.resolveEffectiveRole(
                                currentUserId = uid,
                                tree = tree,
                                member = member,
                                privacy = treePrivacy,
                                networkFailed = false
                            )
                            isViewer = !effectiveRole.hasEditRights
                            refreshPrivacyProtectedUi()
                        },
                        onFailure = {
                            effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                            isViewer = true
                            refreshPrivacyProtectedUi()
                        }
                    )
                }
            },
            onFailure = {
                effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                isViewer = true
                refreshPrivacyProtectedUi()
            }
        )
    }

    private fun refreshPrivacyProtectedUi() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            updatePickerSummaryViews()
            updateRadarFocalCardViews()
        }
    }

    private fun formatBirthYearProtected(p: Person): String {
        if (com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(p, treePrivacy, effectiveRole)) {
            return "Date Protected"
        }
        val yr = p.birthDate.takeLast(4).takeIf { it.all(Char::isDigit) && it.length == 4 }
            ?: p.birthDate.ifBlank { "Year N/A" }
        return if (yr == "Year N/A") yr else "b. $yr"
    }

    private fun formatVitalStatusProtected(p: Person): String {
        return com.example.btproject2.utils.TreePrivacyPolicyEngine.displayVitalStatusLabel(p, treePrivacy, effectiveRole)
    }

    private val accessGuard = com.example.btproject2.sync.ActiveTreeAccessGuard()

    override fun onStart() {
        super.onStart()
        com.example.btproject2.utils.NetworkStateMonitor.startMonitoring(this)
        com.example.btproject2.utils.NetworkStateMonitor.addListener(networkListener)
        if (treeId.isNotBlank()) {
            CentralTreeSynchronizer.getInstance().startRealtimeListener(treeId)
        }
        CentralTreeSynchronizer.getInstance().registerListener(this)
        val effectiveTreeId = treeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this) }
        accessGuard.attach(this, effectiveTreeId) { recreate() }
    }

    override fun onStop() {
        accessGuard.detach()
        CentralTreeSynchronizer.getInstance().unregisterListener(this)
        super.onStop()
    }

    override fun onSyncEvent(event: TreeSyncEvent) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val cached = FirestoreHelper.getCachedPersons(treeId) ?: return@runOnUiThread
            familyMembers = cached
            val names = cached.map { it.standardDisplayName }
            val spinnerA = findViewById<Spinner?>(R.id.spinnerPersonA)
            val spinnerB = findViewById<Spinner?>(R.id.spinnerPersonB)
            val spinnerRadar = findViewById<Spinner?>(R.id.spinnerRadarFocal)
            if (spinnerA != null && spinnerB != null) {
                spinnerA.setDarkAdapter(this, names)
                spinnerB.setDarkAdapter(this, names)
                spinnerRadar?.setDarkAdapter(this, names)
                applyPreselectedPersons(cached, spinnerA, spinnerB)
            }
            val map = cached.associateBy { it.id }
            latestPersonMap = map
            if (findViewById<View?>(R.id.storybookContainer)?.visibility == View.VISIBLE && activeStorybookFocalId.isNotBlank()) {
                if (map.containsKey(activeStorybookFocalId)) {
                    launchStorybookScanForPerson(activeStorybookFocalId, animateEntrance = false, preservePageIdx = activeStorybookPageIdx)
                } else {
                    activeStorybookModel = null
                    activeStorybookFocalId = ""
                    showPickerState()
                    com.example.btproject2.utils.KinTraceAlert.show(this, "That family member was just removed from the tree.")
                }
            }
            if (lastTraceResult != null) {
                if (map.containsKey(lastPersonAId) && map.containsKey(lastPersonBId)) {
                    displayResult(bloodlineTracer.trace(lastPersonAId, lastPersonBId, map), animateEntrance = false)
                } else {
                    lastTraceResult = null
                    lastPersonAId = ""
                    lastPersonBId = ""
                    showPickerState()
                    com.example.btproject2.utils.KinTraceAlert.show(this, "A traced family member was just removed from the tree.")
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        com.example.btproject2.ui.navigation.FloatingNavigationCoordinator.updateGuideCrestVisibility(this)
        loadRecentTraceReports()
        applyActionButtonsTheme()
        findViewById<BloodlineFlowCanvasView?>(R.id.tracePreviewCanvas)?.updateThemeColors()
        findViewById<StorybookLiquidDiagramView?>(R.id.storybookDiagramCanvas)?.updateThemeColors()
        updatePickerSummaryViews()
        updateRadarFocalCardViews()
        populateRadarQuickPreviews()

        if (!isRadarMode) {
            findViewById<View?>(R.id.layoutTraceGuideBanner)?.visibility = View.GONE

            com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialIfNotSeen(
                this,
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.TRACE_BLOODLINE,
                treeId = treeId
            )
        } else {
            findViewById<View?>(R.id.layoutTraceGuideBanner)?.visibility = View.GONE
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        activeCancelToken?.set(true)
        activeBatchShowRunnable?.let { mainHandler.removeCallbacks(it) }
        traceExecutor.shutdownNow()
        com.example.btproject2.utils.NetworkStateMonitor.removeListener(networkListener)
    }

    private fun openLiveRelationshipFlow() {
        if (lastPersonAId.isNotEmpty() && lastPersonBId.isNotEmpty()) {
            val intent = Intent(this, RelationshipPathActivity::class.java).apply {
                putExtra("personAId", lastPersonAId)
                putExtra("personBId", lastPersonBId)
                putExtra("treeId", treeId)
            }
            startActivity(intent)
        }
    }

    private fun startTraceCtaWave(btnTrace: Button) {
        btnTrace.text = "Tracing Lineage…"
        val wave = findViewById<View?>(R.id.viewTraceWave) ?: return
        val targetW = btnTrace.width.coerceAtLeast((resources.displayMetrics.density * 280).toInt())
        wave.visibility = View.VISIBLE
        wave.layoutParams = wave.layoutParams.apply { width = 0 }
        ValueAnimator.ofInt(0, targetW).apply {
            duration = 240L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val w = anim.animatedValue as Int
                wave.layoutParams = wave.layoutParams.apply { width = w }
                wave.requestLayout()
            }
            start()
        }
    }

    private fun resetTraceCtaWave(btnTrace: Button) {
        btnTrace.text = "Trace Bloodline  →"
        findViewById<View?>(R.id.viewTraceWave)?.let { wave ->
            wave.visibility = View.GONE
            wave.layoutParams = wave.layoutParams.apply { width = 0 }
        }
    }

    private fun showPickerState() {
        findViewById<View?>(R.id.resultContainer)?.visibility = View.GONE
        findViewById<View?>(R.id.storybookContainer)?.visibility = View.GONE
        findViewById<View?>(R.id.scrollPickerState)?.apply {
            alpha = 1f
            translationY = 0f
            visibility = View.VISIBLE
        }
        findViewById<View?>(R.id.containerFloatingNav)?.visibility = View.VISIBLE
        findViewById<TextView?>(R.id.btnBack)?.apply {
            text = "← Back"
            visibility = if (launchedWithPreselection) View.VISIBLE else View.GONE
        }
        findViewById<View?>(R.id.layoutResultToolsStrip)?.visibility = View.GONE
        findViewById<View?>(R.id.layoutStorybookToolsStrip)?.visibility = View.GONE
        findViewById<View?>(R.id.btnQuickAssistTrace)?.visibility = View.VISIBLE
        updatePickerSummaryViews()
        updateRadarFocalCardViews()
        populateRadarQuickPreviews()
    }

    private fun showSummaryState(animateEntrance: Boolean) {
        val picker = findViewById<View?>(R.id.scrollPickerState)
        val resultCont = findViewById<View?>(R.id.resultContainer) ?: return
        findViewById<View?>(R.id.storybookContainer)?.visibility = View.GONE
        findViewById<View?>(R.id.containerFloatingNav)?.visibility = View.VISIBLE
        findViewById<TextView?>(R.id.btnBack)?.apply {
            text = "← Edit Pair"
            visibility = View.VISIBLE
        }
        findViewById<View?>(R.id.layoutResultToolsStrip)?.visibility = View.VISIBLE
        findViewById<View?>(R.id.layoutStorybookToolsStrip)?.visibility = View.GONE
        findViewById<View?>(R.id.btnQuickAssistTrace)?.visibility = View.GONE

        if (animateEntrance) {
            picker?.visibility = View.GONE
            resultCont.alpha = 0f
            resultCont.translationY = 18f * resources.displayMetrics.density
            resultCont.visibility = View.VISIBLE
            resultCont.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(280L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            picker?.visibility = View.GONE
            resultCont.alpha = 1f
            resultCont.translationY = 0f
            resultCont.visibility = View.VISIBLE
        }
        findViewById<ScrollView?>(R.id.scrollSummaryResult)?.scrollTo(0, 0)
    }

    private fun styleGenderMedallion(tv: TextView?, person: Person?, strokeDp: Float = 1.8f) {
        if (tv == null) return
        com.example.btproject2.utils.GenderMedallionPalette.bindAvatarMedallion(
            context = this,
            textView = tv,
            photoView = null,
            person = person,
            initialsFallback = "?",
            sizeDp = 42,
            strokeDp = strokeDp
        )
    }

    private fun styleLegendDots() {
        val maleDot = findViewById<View?>(R.id.viewLegendMaleDot)
        val femaleDot = findViewById<View?>(R.id.viewLegendFemaleDot)
        maleDot?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(this@TraceActivity, R.color.trace_male_ring))
        }
        femaleDot?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(this@TraceActivity, R.color.trace_female_ring))
        }
    }

    private fun updatePickerSummaryViews() {
        val spinnerA = findViewById<Spinner?>(R.id.spinnerPersonA) ?: return
        val spinnerB = findViewById<Spinner?>(R.id.spinnerPersonB) ?: return
        val pA = familyMembers.getOrNull(spinnerA.selectedItemPosition)
        val pB = familyMembers.getOrNull(spinnerB.selectedItemPosition)

        styleGenderMedallion(findViewById(R.id.tvPickerAvatarA), pA, 1.8f)
        styleGenderMedallion(findViewById(R.id.tvPickerAvatarB), pB, 1.8f)

        fun formatMeta(p: Person?): String {
            if (p == null) return "Tap to choose"
            val genderStr = p.gender.ifBlank { "Member" }
            val birthPart = formatBirthYearProtected(p)
            val vital = formatVitalStatusProtected(p)
            return "$genderStr · $birthPart · $vital"
        }

        findViewById<TextView?>(R.id.tvPickerNameA)?.text = pA?.standardDisplayName ?: "Select Family Member"
        findViewById<TextView?>(R.id.tvPickerMetaA)?.text = formatMeta(pA)
        findViewById<TextView?>(R.id.tvPickerNameB)?.text = pB?.standardDisplayName ?: "Select Family Member"
        findViewById<TextView?>(R.id.tvPickerMetaB)?.text = formatMeta(pB)
        updateRadarFocalCardViews()
        populateRadarQuickPreviews()
    }

    private fun displayResult(result: TraceResult, animateEntrance: Boolean = false) {
        lastTraceResult = result
        lastPersonAId = result.personA.id
        lastPersonBId = result.personB.id
        val resultCard = findViewById<LinearLayout>(R.id.resultCard)
        val tvResultLabel = findViewById<TextView>(R.id.tvResultLabel)
        val tvType = findViewById<TextView>(R.id.tvRelationshipType)
        val tvVerifiedBioBadge = findViewById<TextView>(R.id.tvVerifiedBioBadge)
        val tvExplanation = findViewById<TextView>(R.id.tvExplanation)
        val ancestorContainer = findViewById<LinearLayout>(R.id.ancestorContainer)
        val tvAncestor = findViewById<TextView>(R.id.tvCommonAncestor)
        val tvCategory = findViewById<TextView>(R.id.tvCategory)
        val tvDegree = findViewById<TextView>(R.id.tvDegree)
        val tvSteps = findViewById<TextView>(R.id.tvSteps)
        val detailsCard = findViewById<LinearLayout>(R.id.detailsCard)

        val layoutBloodlineMetrics = findViewById<LinearLayout>(R.id.layoutBloodlineMetrics)
        val tvSharedBloodPercent = findViewById<TextView>(R.id.tvSharedBloodPercent)
        val tvConfidenceScore = findViewById<TextView>(R.id.tvConfidenceScore)
        val tvRoutesCount = findViewById<TextView>(R.id.tvRoutesCount)
        val tvRoutesSubLabel = findViewById<TextView?>(R.id.tvRoutesSubLabel)
        val tvCompoundRoles = findViewById<TextView>(R.id.tvCompoundRoles)
        val tvConfidenceHints = findViewById<TextView>(R.id.tvConfidenceHints)

        if (isRadarMode) {
            findViewById<View?>(R.id.resultContainer)?.visibility = View.GONE
            return
        }

        // Sticky Pair Bar binding
        styleGenderMedallion(findViewById(R.id.tvPairAvatarA), result.personA, 1.6f)
        styleGenderMedallion(findViewById(R.id.tvPairAvatarB), result.personB, 1.6f)
        findViewById<TextView?>(R.id.tvPairNameA)?.text = result.personA.firstName.ifBlank { result.personA.lastName }
        findViewById<TextView?>(R.id.tvPairNameB)?.text = result.personB.firstName.ifBlank { result.personB.lastName }

        // Embed Expandable Hierarchy Plate preview using single-source-of-truth FlowGraphModel
        val personMapForFlow = latestPersonMap.ifEmpty { familyMembers.associateBy { it.id } }
        val customLayout = FirestoreHelper.getCachedCustomLayout(treeId)
        val flowModel = BloodlineFlowGraphBuilder.build(result, personMapForFlow, customLayout)
        findViewById<BloodlineFlowCanvasView?>(R.id.tracePreviewCanvas)?.apply {
            setPreviewPlateMode(true)
            updateThemeColors()
            setGraph(flowModel, startAtStage = flowModel.stages.lastIndex.coerceAtLeast(0), autoPlay = false)
        }
        styleLegendDots()
        val plateCard = findViewById<View?>(R.id.cardExpandableHierarchyPlate)
        plateCard?.visibility = if (result.isRelated || flowModel.primaryNodes.isNotEmpty()) View.VISIBLE else View.GONE
        findViewById<TextView?>(R.id.tvPlateMeta)?.let { tvMeta ->
            if (flowModel.isDisconnectedBranch) {
                tvMeta.text = "Unlinked branches · tap to inspect"
            } else {
                val nCount = flowModel.primaryNodes.size
                val gCount = flowModel.generationBands.size
                val boldPart = "$nCount traced relative${if (nCount == 1) "" else "s"}"
                val tailPart = " · $gCount generation${if (gCount == 1) "" else "s"}"
                val ssb = android.text.SpannableStringBuilder(boldPart).apply {
                    setSpan(
                        android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                        0,
                        boldPart.length,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    setSpan(
                        android.text.style.ForegroundColorSpan(ContextCompat.getColor(this@TraceActivity, R.color.trace_ink)),
                        0,
                        boldPart.length,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    val tailStart = length
                    append(tailPart)
                    setSpan(
                        android.text.style.ForegroundColorSpan(ContextCompat.getColor(this@TraceActivity, R.color.trace_ink_2)),
                        tailStart,
                        length,
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                tvMeta.text = ssb
            }
        }

        showSummaryState(animateEntrance)
        applyActionButtonsTheme()
        detailsCard.visibility = View.GONE

        // Verified Biological · Not Married badge (Policy 1 transparent indicator)
        val consanguineousNode = listOf(result.personA, result.personB)
            .plus(result.inspectedNodes.map { it.person })
            .firstOrNull { it.isVerifiedConsanguineousBirth }
        if (tvVerifiedBioBadge != null) {
            if (consanguineousNode != null) {
                tvVerifiedBioBadge.visibility = View.VISIBLE
                tvVerifiedBioBadge.setOnClickListener {
                    val noteText = consanguineousNode.consanguineousParentageNote.ifBlank {
                        "Parents share a close family tie without a marriage link."
                    }
                    showMessage(
                        "Verified Biological · Not Married",
                        "${consanguineousNode.firstName} ${consanguineousNode.lastName} is documented as a verified biological child ($noteText).\n\nMarriage between closely related parents stays 100% blocked, while bloodline tracing and percentages remain accurate."
                    )
                }
            } else {
                tvVerifiedBioBadge.visibility = View.GONE
            }
        }

        val layoutBrokenLinkStrip = findViewById<LinearLayout>(R.id.layoutBrokenLinkStrip)
        val tvBrokenLinkStripText = findViewById<TextView>(R.id.tvBrokenLinkStripText)
        if (layoutBrokenLinkStrip != null) {
            if (result.brokenLinkWarnings.isNotEmpty()) {
                layoutBrokenLinkStrip.visibility = View.VISIBLE
                tvBrokenLinkStripText?.text = "Some family links need a quick fix (${result.brokenLinkWarnings.size}) · Tap to repair"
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
        }

        // Flat 3-Column Metrics Strip (Fixes "0 Routes" bug with truthful Step / Bridge metrics)
        if (layoutBloodlineMetrics != null) {
            layoutBloodlineMetrics.visibility = View.VISIBLE
            val bloodStr = if (result.isBiologicalBloodRelated && result.sharedBloodPercentage > 0.0) {
                if (result.sharedBloodPercentage < 0.01) {
                    "<0.01%"
                } else {
                    String.format(Locale.US, "%.2f%%", result.sharedBloodPercentage)
                        .replace(".00%", "%")
                        .replace(Regex("(\\.\\d)0%"), "$1%")
                }
            } else {
                "0%"
            }
            tvSharedBloodPercent?.text = bloodStr
            tvConfidenceScore?.text = "${result.confidenceScore}%"

            val isAffinity = result.relationshipCategory.contains("Affinity", ignoreCase = true) ||
                result.relationshipCategory.contains("Spousal", ignoreCase = true)
            val isDirectSpousePair = result.legalStatus == "Active Legal Marriage" ||
                result.relationshipType.contains("Spouse", ignoreCase = true)
            val edgeSteps = when {
                isDirectSpousePair -> 1
                !result.isBiologicalBloodRelated && isAffinity -> (result.distanceA + result.distanceB).coerceAtLeast(1)
                else -> flowModel.edges.size.coerceAtLeast(if (result.isRelated) 1 else 0)
            }
            val (metric3Val, metric3Sub) = when {
                !result.isRelated -> "0 Steps" to "Not Linked"
                !result.isBiologicalBloodRelated && isDirectSpousePair -> "1 Step" to if (result.legalStatus == "Active Legal Marriage") "Married Couple" else "Marriage Record"
                !result.isBiologicalBloodRelated && isAffinity -> "$edgeSteps Step${if (edgeSteps == 1) "" else "s"}" to "Marriage Bridge"
                !result.isBiologicalBloodRelated -> "$edgeSteps Step${if (edgeSteps == 1) "" else "s"}" to "Family Link"
                flowModel.generationBands.size >= 10 -> "${flowModel.generationBands.size} Gen" to "${flowModel.primaryNodes.size} Connected"
                result.allBloodlineRoutes.size >= 2 -> "${result.allBloodlineRoutes.size} Routes" to "Blood Paths"
                else -> "$edgeSteps Step${if (edgeSteps == 1) "" else "s"}" to if (result.relationshipCategory.equals("Lineal", ignoreCase = true)) "Direct Line" else "Branch Line"
            }
            tvRoutesCount?.text = metric3Val
            tvRoutesSubLabel?.text = metric3Sub

            if (result.compoundRoles.isNotEmpty()) {
                tvCompoundRoles?.visibility = View.VISIBLE
                tvCompoundRoles?.text = "Combined Family Paths: ${result.compoundRoles.joinToString("  +  ")}"
            } else {
                tvCompoundRoles?.visibility = View.GONE
            }

            val hintLines = buildList {
                if (result.confidenceScore < 100 && result.confidenceSummary.isNotBlank()) add(result.confidenceSummary)
                result.missingParentHints.take(2).forEach { add("• $it") }
                if (result.isDisconnectedBranch && result.disconnectedBranchNote.isNotBlank()) {
                    add(result.disconnectedBranchNote)
                }
            }
            if (hintLines.isNotEmpty()) {
                tvConfidenceHints?.visibility = View.VISIBLE
                tvConfidenceHints?.text = hintLines.joinToString("\n")
            } else {
                tvConfidenceHints?.visibility = View.GONE
            }
        }

        // Plain-English Verdict & Editorial Explanations ("How They Are Connected" & "What This Means")
        val legalCard = findViewById<LinearLayout>(R.id.legalCard)
        val tvLegalBadge = findViewById<TextView>(R.id.tvLegalBadge)
        val tvLegalTitle = findViewById<TextView>(R.id.tvLegalTitle)
        val tvLegalDescription = findViewById<TextView>(R.id.tvLegalDescription)
        val tvLegalArticle = findViewById<TextView>(R.id.tvLegalArticle)

        legalCard.visibility = View.VISIBLE
        val deg = result.degreeOfConsanguinity
        val ord = getOrdinalSuffix(deg)

        when {
            result.isBiologicalBloodRelated && deg in 1..4 -> {
                tvLegalBadge.text = "CLOSE BLOOD · MARRIAGE NOT ALLOWED ($deg°)"
                tvLegalTitle.text = if (result.secondaryRelationships.isNotEmpty()) {
                    "Close Blood Relatives & Legal Role (Marriage Not Allowed)"
                } else {
                    "Close Blood Relatives (${deg}$ord Degree — Marriage Not Allowed)"
                }
                tvLegalDescription.text = if (result.secondaryRelationships.isNotEmpty()) {
                    "They are close relatives (${deg}$ord degree) and also share a recorded legal family bond. Under Philippine law, marriage between them is strictly not allowed."
                } else if (result.relationshipCategory.equals("Lineal", ignoreCase = true)) {
                    "${result.personA.firstName} and ${result.personB.firstName} are connected directly up or down the same bloodline (${maxOf(result.distanceA, result.distanceB)} step(s) apart), so marriage is strictly not allowed."
                } else {
                    "${result.personA.firstName} and ${result.personB.firstName} share a close blood connection (${deg}$ord degree apart: ${result.distanceA} step(s) up to their shared ancestor and ${result.distanceB} step(s) down). Close relatives within the 4th degree cannot marry."
                }
                tvLegalArticle.text = if (result.secondaryRelationships.isNotEmpty()) {
                    "Reference: Civil Code Art. 963–966 · Family Code Art. 37 & ${result.secondaryRelationships.joinToString(", ") { it.legalArticle }}"
                } else {
                    "Reference: Civil Code Art. 963–966 · Family Code Art. 37–38"
                }
            }
            result.isBiologicalBloodRelated && deg > 4 && result.relationshipCategory.equals("Lineal", ignoreCase = true) -> {
                tvLegalBadge.text = "DIRECT BLOODLINE · MARRIAGE NOT ALLOWED ($deg°)"
                tvLegalTitle.text = "Direct Ancestors & Descendants Can Never Marry"
                tvLegalDescription.text = "Even beyond the 4th degree (${deg}$ord degree apart), Philippine law strictly prohibits marriage between direct ancestors and descendants at any degree."
                tvLegalArticle.text = "Reference: Family Code Article 37(1) · Civil Code Arts. 963–966"
            }
            result.isBiologicalBloodRelated && deg > 4 -> {
                val blockingSec = result.secondaryRelationships.filter { it.isMarriageProhibited }
                val blockingArticleTag = blockingSec.joinToString(" & ") {
                    it.legalArticle.replace("Family Code", "", ignoreCase = true).trim()
                }.ifBlank { "Civil Law" }
                tvLegalBadge.text = if (result.isMarriageProhibited && blockingSec.isNotEmpty()) {
                    "BLOCKED BY CIVIL LAW (${blockingArticleTag.uppercase(Locale.US)})"
                } else {
                    "BEYOND 4TH DEGREE ($deg°)"
                }
                tvLegalTitle.text = if (result.isMarriageProhibited && blockingSec.isNotEmpty()) {
                    "Distant Blood Relatives — Legally Blocked ($blockingArticleTag)"
                } else {
                    "Distant Blood Relatives (Outside Close-Family Limit)"
                }
                tvLegalDescription.text = if (result.isMarriageProhibited && blockingSec.isNotEmpty()) {
                    val primarySec = blockingSec.first()
                    "${result.personA.firstName} and ${result.personB.firstName} share a distant ancestor (${deg}$ord degree apart), and also hold a separate legal status: ${primarySec.explanation}"
                } else {
                    "Because ${result.personA.firstName} and ${result.personB.firstName} are $deg civil degrees apart, they are outside the 4th-degree close-family marriage limit under Philippine law."
                }
                tvLegalArticle.text = if (result.isMarriageProhibited && blockingSec.isNotEmpty()) {
                    "Reference: Civil Code Art. 963–966 · Family Code ${blockingSec.joinToString(", ") { it.legalArticle }}"
                } else {
                    "Reference: Civil Code Art. 963–966 · Beyond Close-Family Limit (${deg}$ord Degree)"
                }
            }
            result.isRelated -> {
                val isActiveMarriagePair = result.legalStatus == "Active Legal Marriage"
                if (isActiveMarriagePair) {
                    tvLegalBadge.text = "ACTIVE MARRIAGE · 0% BLOOD"
                    tvLegalTitle.text = "Already Legally Married to Each Other"
                    tvLegalDescription.text = result.legalDescription
                    tvLegalArticle.text = "Reference: Philippine Family Code (${result.legalArticle})"
                } else if (result.isMarriageProhibited) {
                    tvLegalBadge.text = "MARRIAGE NOT ALLOWED · LEGAL RULE"
                    tvLegalTitle.text = when {
                        result.relationshipType.contains("In-Law", ignoreCase = true) -> "Direct In-Laws Cannot Marry"
                        result.relationshipType.contains("Adopt", ignoreCase = true) -> "Legal Adoption Bars Marriage"
                        result.relationshipType.contains("Step", ignoreCase = true) -> "Step-Parent & Step-Child Cannot Marry"
                        else -> "Marriage Not Allowed Under Philippine Law"
                    }
                    tvLegalDescription.text = result.legalDescription
                    tvLegalArticle.text = "Reference: Philippine Family Code (${result.legalArticle})"
                } else {
                    val existingMarriageHint = if (
                        result.legalDescription.contains("currently married", ignoreCase = true) ||
                        result.legalDescription.contains("legally separated", ignoreCase = true)
                    ) {
                        " Note: Anyone who is already married or legally separated cannot marry someone else while that marriage remains active."
                    } else ""
                    tvLegalBadge.text = if (result.relationshipType.contains("Spouse", ignoreCase = true)) {
                        "PRIOR MARRIAGE RECORD · 0% BLOOD"
                    } else {
                        "FAMILY BY MARRIAGE · 0% BLOOD"
                    }
                    tvLegalTitle.text = if (result.relationshipType.contains("Spouse", ignoreCase = true)) {
                        result.relationshipType
                    } else {
                        "Family by Marriage Only (No Shared Blood)"
                    }
                    tvLegalDescription.text = "They are connected through marriage or family ties rather than birth — so close-blood marriage limits do not apply.$existingMarriageHint"
                    tvLegalArticle.text = "Reference: Philippine Family Code · ${result.legalArticle}"
                }
            }
            else -> {
                tvLegalBadge.text = if (result.isDisconnectedBranch) "UNCONNECTED BRANCH" else "UNCONNECTED (0%)"
                tvLegalTitle.text = if (result.isDisconnectedBranch) "Separate Unlinked Family Branches" else "No Family Connection Recorded Yet"
                tvLegalDescription.text = result.disconnectedBranchNote.ifBlank {
                    "No shared ancestor or marriage currently links ${result.personA.firstName} and ${result.personB.firstName} in this tree."
                }
                tvLegalArticle.text = "Reference: 0 Shared Ancestors Recorded"
            }
        }

        // Guardrail 4 (Direction 1 Dual-Ledger Hairline): Legal / Civil Role (strictly GONE for pure bloodlines)
        val layoutSecondaryLegalRoles = findViewById<LinearLayout>(R.id.layoutSecondaryLegalRoles)
        val tvSecondaryMarriageOverride = findViewById<TextView>(R.id.tvSecondaryMarriageOverride)
        val containerSecondaryLegalRows = findViewById<LinearLayout>(R.id.containerSecondaryLegalRows)
        if (layoutSecondaryLegalRoles != null && containerSecondaryLegalRows != null) {
            containerSecondaryLegalRows.removeAllViews()
            if (result.secondaryRelationships.isEmpty()) {
                layoutSecondaryLegalRoles.visibility = View.GONE
            } else {
                layoutSecondaryLegalRoles.visibility = View.VISIBLE
                val anyBlocking = result.secondaryRelationships.any { it.isMarriageProhibited } || result.isMarriageProhibited
                if (tvSecondaryMarriageOverride != null) {
                    if (anyBlocking) {
                        tvSecondaryMarriageOverride.visibility = View.VISIBLE
                        tvSecondaryMarriageOverride.text = "LEGAL BOND · MARRIAGE NOT ALLOWED"
                        tvSecondaryMarriageOverride.setTextColor(ContextCompat.getColor(this, R.color.danger))
                    } else {
                        tvSecondaryMarriageOverride.visibility = View.GONE
                    }
                }
                val density = resources.displayMetrics.density
                result.secondaryRelationships.forEachIndexed { idx, sec ->
                    if (idx > 0) {
                        val div = View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                (1 * density).toInt().coerceAtLeast(1)
                            ).apply {
                                topMargin = (8 * density).toInt()
                                bottomMargin = (8 * density).toInt()
                            }
                            setBackgroundColor(ContextCompat.getColor(this@TraceActivity, R.color.trace_border_hair))
                        }
                        containerSecondaryLegalRows.addView(div)
                    }
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        val tvTitle = TextView(this@TraceActivity).apply {
                            text = if (sec.legalArticle.isNotBlank() && sec.legalArticle != "N/A") "${sec.relationshipLabel} (${sec.legalArticle})" else sec.relationshipLabel
                            textSize = 13f
                            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                            setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.gold_accent))
                        }
                        val tvDesc = TextView(this@TraceActivity).apply {
                            text = sec.explanation
                            textSize = 12.5f
                            setLineSpacing(0f, 1.25f)
                            setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.text_secondary))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = (3 * density).toInt() }
                        }
                        addView(tvTitle)
                        addView(tvDesc)
                    }
                    containerSecondaryLegalRows.addView(row)
                }
            }
        }

        if (result.isRelated) {
            val isAffinity = result.relationshipCategory.contains("Affinity", ignoreCase = true) ||
                result.relationshipCategory.contains("Spousal", ignoreCase = true)
            tvResultLabel.text = when {
                result.isBiologicalBloodRelated && deg in 1..4 -> "CLOSE BLOOD RELATIVES · ${deg}${getOrdinalSuffix(deg).uppercase()} DEGREE"
                result.isBiologicalBloodRelated -> "BLOOD RELATIVES · ${flowModel.generationBands.size} GENERATIONS"
                isAffinity -> "FAMILY BY MARRIAGE · 0% SHARED BLOOD"
                else -> "FAMILY CONNECTION · 0% SHARED BLOOD"
            }
            tvResultLabel.setTextColor(ContextCompat.getColor(this, R.color.trace_accent))
            tvType.text = when {
                result.bloodlineSubtype.isBlank() || result.relationshipCategory != "Collateral" ->
                    result.relationshipType
                result.bloodlineSubtype.startsWith(result.relationshipType, ignoreCase = true) ->
                    result.bloodlineSubtype
                result.relationshipType.contains(result.bloodlineSubtype, ignoreCase = true) ->
                    result.relationshipType
                else ->
                    "${result.relationshipType} (${result.bloodlineSubtype})"
            }
            tvType.setTextColor(ContextCompat.getColor(this, R.color.trace_ink))
            tvExplanation.text = buildPlainEnglishConnectionSummary(result, personMapForFlow)
        } else {
            tvResultLabel.text = if (result.isDisconnectedBranch) "SEPARATE BRANCHES · 0% BLOOD" else "NO SHARED LINE FOUND"
            tvResultLabel.setTextColor(ContextCompat.getColor(this, R.color.danger))
            tvType.text = if (result.isDisconnectedBranch) "Disconnected Branches" else "Not Related"
            tvType.setTextColor(ContextCompat.getColor(this, R.color.trace_ink))
            tvExplanation.text = result.explanation
        }
        ancestorContainer.visibility = View.GONE
        findViewById<LinearLayout>(R.id.cardInlineRoutePreview)?.visibility = View.GONE

        renderInspectedNodes(result)
    }

    private fun buildPlainEnglishConnectionSummary(
        result: TraceResult,
        personMap: Map<String, Person>
    ): String {
        val nameA = result.personA.firstName.ifBlank { result.personA.standardDisplayName }
        val nameB = result.personB.firstName.ifBlank { result.personB.standardDisplayName }
        val pctStr = BloodlineStateEngine.formatPct(result.sharedBloodPercentage)
        val genSpan = (result.distanceA + result.distanceB).coerceAtLeast(1)

        if (result.isBiologicalBloodRelated) {
            val isDirectLineal = result.distanceA == 0 || result.distanceB == 0
            if (isDirectLineal) {
                val elder = if (result.distanceA > 0) result.personB else result.personA
                val younger = if (result.distanceA > 0) result.personA else result.personB
                val elderName = elder.firstName.ifBlank { elder.standardDisplayName }
                val youngerName = younger.firstName.ifBlank { younger.standardDisplayName }
                val steps = maxOf(result.distanceA, result.distanceB)
                val upPath = if (result.distanceA > 0) result.pathFromA else result.pathFromB
                val middleNames = upPath.drop(1).dropLast(1).mapNotNull {
                    it.firstName.takeIf { f -> f.isNotBlank() }
                }
                val isMale = elder.gender.equals("Male", ignoreCase = true)
                val isFemale = elder.gender.equals("Female", ignoreCase = true)
                val elderRole = when (steps) {
                    1 -> when { isMale -> "biological father"; isFemale -> "biological mother"; else -> "biological parent" }
                    2 -> when { isMale -> "biological grandfather"; isFemale -> "biological grandmother"; else -> "biological grandparent" }
                    else -> when { isMale -> "direct ancestor (grandfather line)"; isFemale -> "direct ancestor (grandmother line)"; else -> "direct biological ancestor" }
                }
                val viaClause = when {
                    middleNames.size >= 2 -> " through ${middleNames.dropLast(1).joinToString(", ")}, and ${middleNames.last()}"
                    middleNames.size == 1 -> " through ${middleNames.first()}"
                    else -> ""
                }
                val genCount = steps + 1
                return "$elderName is $youngerName's $elderRole$viaClause. They are directly connected across $genCount generation${if (genCount == 1) "" else "s"} and share $pctStr% biological blood."
            }

            if (result.distanceA == 1 && result.distanceB == 1) {
                val isHalf = result.bloodlineSubtype.contains("Half", ignoreCase = true)
                val kind = if (isHalf) "half-siblings" else "full siblings"
                val peakNames = result.commonAncestors
                    .mapNotNull { it.firstName.takeIf { f -> f.isNotBlank() } }
                    .distinct()
                val peakClause = when {
                    peakNames.size >= 2 -> "${peakNames.dropLast(1).joinToString(", ")} and ${peakNames.last()}"
                    peakNames.size == 1 -> peakNames.first()
                    else -> "the same parent"
                }
                return "$nameA and $nameB are $kind who descend from $peakClause. They are directly connected in the same generation and share $pctStr% biological blood."
            }

            if ((result.distanceA == 1 && result.distanceB == 2) || (result.distanceA == 2 && result.distanceB == 1)) {
                val elder = if (result.distanceA < result.distanceB) result.personA else result.personB
                val younger = if (result.distanceA < result.distanceB) result.personB else result.personA
                val elderName = elder.firstName.ifBlank { elder.standardDisplayName }
                val youngerName = younger.firstName.ifBlank { younger.standardDisplayName }
                val elderRole = when {
                    elder.gender.equals("Female", ignoreCase = true) -> "aunt"
                    elder.gender.equals("Male", ignoreCase = true) -> "uncle"
                    else -> "aunt/uncle"
                }
                val peakNames = result.commonAncestors
                    .mapNotNull { it.firstName.takeIf { f -> f.isNotBlank() } }
                    .distinct()
                val peakClause = when {
                    peakNames.size >= 2 -> "${peakNames.dropLast(1).joinToString(", ")} and ${peakNames.last()}"
                    peakNames.size == 1 -> peakNames.first()
                    else -> result.commonAncestor?.firstName ?: "their shared ancestors"
                }
                return "$elderName is $youngerName's $elderRole through $peakClause. Across this family line they share $pctStr% biological blood."
            }

            val peakNames = result.commonAncestors
                .mapNotNull { it.firstName.takeIf { f -> f.isNotBlank() } }
                .distinct()
            val peakName = when {
                peakNames.size >= 2 -> "${peakNames.dropLast(1).joinToString(", ")} and ${peakNames.last()}"
                peakNames.size == 1 -> peakNames.first()
                else -> result.commonAncestor?.firstName?.takeIf { it.isNotBlank() }
            }
            if (peakName != null) {
                val label = result.relationshipType.lowercase(Locale.US)
                return "$nameA and $nameB are connected as $label through their shared ancestor${if (peakNames.size >= 2) "s" else ""} $peakName. Across this family line they share $pctStr% biological blood."
            }
        }

        // Non-blood / marriage bridge fallback — rewrite cleanly without legal-degree jargon parentheses
        val clean = result.explanation
            .replace(Regex("\\s*\\([^)]*(?:Civil Degree|Lineal|Collateral)[^)]*\\)"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        if (clean.isNotBlank() && !result.isBiologicalBloodRelated && !clean.contains("biological blood", ignoreCase = true)) {
            return "$clean Because they are linked only through family ties outside biological descent, they share 0% biological blood."
        }
        return clean.ifBlank {
            "$nameA and $nameB are connected as ${result.relationshipType} across $genSpan family step${if (genSpan == 1) "" else "s"}."
        }
    }

    private fun renderInspectedNodes(result: TraceResult) {
        val layoutInspector = findViewById<LinearLayout>(R.id.layoutNodeInspector) ?: return
        val container = findViewById<LinearLayout>(R.id.containerInspectedNodes) ?: return
        container.removeAllViews()

        val nodes = result.inspectedNodes
        if (nodes.isEmpty()) {
            layoutInspector.visibility = View.GONE
            return
        }

        layoutInspector.visibility = View.VISIBLE
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val colorCard = ContextCompat.getColor(this, R.color.forest_bg)
        val colorBorder = ContextCompat.getColor(this, R.color.forest_card_border)
        val colorGold = ContextCompat.getColor(this, R.color.gold_accent)
        val colorMint = ContextCompat.getColor(this, R.color.mint_text)
        val colorPrimary = ContextCompat.getColor(this, R.color.text_primary)
        val colorSecondary = ContextCompat.getColor(this, R.color.text_secondary)

        for (ev in nodes) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 10 * density
                    setColor(colorCard)
                    setStroke(dp(1), if (ev.isPeakAncestor) colorGold else colorBorder)
                }
                isClickable = true
                isFocusable = true
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val nameTv = TextView(this).apply {
                val starPrefix = if (ev.isPeakAncestor) "★ " else ""
                val bioTag = if (ev.person.isVerifiedConsanguineousBirth) " · Bio Not Married" else ""
                text = "$starPrefix${ev.person.firstName} ${ev.person.lastName}$bioTag".trim()
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(if (ev.isPeakAncestor) colorGold else colorPrimary)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val roleTv = TextView(this).apply {
                text = ev.kinshipToPersonA
                textSize = 11f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(colorMint)
            }
            topRow.addView(nameTv)
            topRow.addView(roleTv)
            row.addView(topRow)

            val subParts = mutableListOf<String>()
            if (ev.bloodShareFromA > 0.0) {
                val pct = String.format(Locale.US, "%.2f%%", ev.bloodShareFromA)
                    .replace(".00%", "%")
                    .replace(Regex("(\\.\\d)0%"), "$1%")
                subParts.add("Blood share from Person A: $pct")
            }
            if (ev.lineageSide.isNotBlank() && !ev.lineageSide.equals("Non-Bloodline", ignoreCase = true)) {
                subParts.add(ev.lineageSide)
            }
            ev.connectedPartnerNote?.takeIf { it.isNotBlank() }?.let { subParts.add(it) }
            ev.secondaryBridgeNote?.takeIf { it.isNotBlank() }?.let { subParts.add(it) }
            ev.missingParentWarning?.takeIf { it.isNotBlank() }?.let { subParts.add("Missing Link: $it") }
            if (ev.person.isVerifiedConsanguineousBirth) {
                subParts.add("Verified Biological · Not Married")
            }

            val detailTv = TextView(this).apply {
                text = subParts.joinToString(" · ").ifEmpty { "Tap for profile & connection details" }
                textSize = 11.5f
                setTextColor(colorSecondary)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            row.addView(detailTv)

            row.setOnClickListener {
                val msg = buildString {
                    appendLine("${ev.person.firstName} ${ev.person.lastName}")
                    appendLine("Role relative to Person A: ${ev.kinshipToPersonA}")
                    if (ev.bloodShareFromA > 0.0) {
                        appendLine("Estimated shared blood along this connection: ${String.format(Locale.US, "%.2f", ev.bloodShareFromA)}%")
                    }
                    ev.connectedPartnerNote?.takeIf { it.isNotBlank() }?.let { appendLine("Partner / Spouse Note: $it") }
                    ev.secondaryBridgeNote?.takeIf { it.isNotBlank() }?.let { appendLine("Additional Bridge: $it") }
                    ev.missingParentWarning?.takeIf { it.isNotBlank() }?.let { appendLine("Tree Completeness Check: $it") }
                    if (ev.person.isVerifiedConsanguineousBirth) {
                        appendLine("Badge: Verified Biological · Not Married (${ev.person.consanguineousParentageNote})")
                    }
                }
                com.example.btproject2.utils.KinTraceModalDialog.Builder(this@TraceActivity)
                    .setTitle("Member Check: ${ev.person.firstName}")
                    .setMessage(msg.trim())
                    .setPositiveButton("View Member Profile") { _, _ ->
                        startActivity(Intent(this@TraceActivity, MemberDetailActivity::class.java).apply {
                            putExtra("personId", ev.person.id)
                            putExtra("TREE_ID", treeId)
                            putExtra("treeId", treeId)
                        })
                    }
                    .setNegativeButton("Close", null)
                    .show()
            }

            container.addView(row)
        }
    }

    // =========================================================================
    // EDITORIAL BLOODLINE STORYBOOK (ONE-TO-EVERYONE) — 1-TO-1 PROTOTYPE PARITY
    // =========================================================================

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setupStorybookControls() {
        findViewById<View?>(R.id.btnStorybookReplay)?.setOnClickListener {
            findViewById<StorybookLiquidDiagramView?>(R.id.storybookDiagramCanvas)?.replayAnimation()
        }
        findViewById<View?>(R.id.btnStorybookPrev)?.setOnClickListener {
            turnStorybookPage(-1)
        }
        findViewById<View?>(R.id.btnStorybookNext)?.setOnClickListener {
            val model = activeStorybookModel ?: return@setOnClickListener
            val chapter = model.chapters.getOrNull(activeStorybookPageIdx) ?: return@setOnClickListener
            if (chapter.isFinal) {
                openInteractiveTreeBloodlineLens(model.focalPerson.id)
            } else {
                turnStorybookPage(1)
            }
        }
        findViewById<View?>(R.id.btnStorybookHeaderTree)?.setOnClickListener {
            val focalId = activeStorybookModel?.focalPerson?.id ?: activeStorybookFocalId
            if (focalId.isNotBlank()) {
                openInteractiveTreeBloodlineLens(focalId)
            }
        }
        findViewById<View?>(R.id.btnStorybookHeaderSwitch)?.setOnClickListener {
            val spinnerA = findViewById<Spinner?>(R.id.spinnerPersonA) ?: return@setOnClickListener
            val spinnerB = findViewById<Spinner?>(R.id.spinnerPersonB) ?: return@setOnClickListener
            val spinnerRadar = findViewById<Spinner?>(R.id.spinnerRadarFocal)
            showSpotlightMemberSearchSheet(
                isPersonA = true,
                spinnerA = spinnerA,
                spinnerB = spinnerB,
                customTitle = "Switch Storybook Person",
                onPersonSelectedOverride = { picked ->
                    val idx = familyMembers.indexOfFirst { it.id == picked.id }
                    if (idx >= 0) spinnerRadar?.setSelection(idx)
                    updateRadarFocalCardViews()
                    launchStorybookScanForPerson(picked.id, animateEntrance = false)
                }
            )
        }
        findViewById<StorybookLiquidDiagramView?>(R.id.storybookDiagramCanvas)?.onNodeTapped = { personId ->
            val model = activeStorybookModel
            val item = model?.findMemberById(personId)
            if (item != null) {
                spotlightRelativeId = item.person.id
                highlightStorybookRowInPlace(item.person.id)
                showStorybookRelativeSheet(model.focalPerson, item)
            } else {
                val p = latestPersonMap[personId] ?: familyMembers.firstOrNull { it.id == personId }
                if (p != null) {
                    startActivity(Intent(this, MemberDetailActivity::class.java).apply {
                        putExtra("personId", p.id)
                        putExtra("TREE_ID", treeId)
                        putExtra("treeId", treeId)
                    })
                }
            }
        }

        // Smooth left/right swipe page turns on the editorial canvas without fighting vertical scroll
        val scroll = findViewById<ScrollView?>(R.id.scrollStorybookPage)
        var downX = 0f
        var downY = 0f
        var tracking = false
        scroll?.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                    tracking = true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (tracking) {
                        val dx = ev.x - downX
                        val dy = ev.y - downY
                        tracking = false
                        val minSwipe = 44f * resources.displayMetrics.density
                        if (kotlin.math.abs(dx) > minSwipe && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.45f) {
                            turnStorybookPage(if (dx < 0f) 1 else -1)
                            return@setOnTouchListener true
                        }
                    }
                }
                android.view.MotionEvent.ACTION_CANCEL -> tracking = false
            }
            false
        }
    }

    private fun styleStorybookLegendDots() {
        findViewById<View?>(R.id.viewStorybookMaleDot)?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(this@TraceActivity, R.color.trace_male_ring))
        }
        findViewById<View?>(R.id.viewStorybookFemaleDot)?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(this@TraceActivity, R.color.trace_female_ring))
        }
    }

    private fun updateRadarFocalCardViews() {
        val spinnerRadar = findViewById<Spinner?>(R.id.spinnerRadarFocal) ?: return
        val focal = familyMembers.getOrNull(spinnerRadar.selectedItemPosition) ?: return
        styleGenderMedallion(findViewById(R.id.tvRadarFocalAvatar), focal, 1.9f)
        findViewById<TextView?>(R.id.tvRadarFocalName)?.text = focal.standardDisplayName
        val gen1Map = if (familyMembers.isNotEmpty()) GenerationHierarchyEngine.computeGenerations1Based(familyMembers) else emptyMap()
        val totalGen = (gen1Map.values.maxOrNull() ?: 1).coerceAtLeast(1)
        val gen = GenerationHierarchyEngine.getGeneration(gen1Map, focal.id) ?: 1
        val genderStr = focal.gender.ifBlank { "Member" }
        val birthPart = formatBirthYearProtected(focal)
        findViewById<TextView?>(R.id.tvRadarFocalMeta)?.text = "$genderStr · $birthPart · Gen $gen of $totalGen"
    }

    private fun populateRadarQuickPreviews() {
        val layoutQuick = findViewById<View?>(R.id.layoutRadarQuickPreview) ?: return
        val container = findViewById<LinearLayout?>(R.id.containerRadarQuickPreview) ?: return
        container.removeAllViews()
        if (!isRadarMode || familyMembers.size < 2) {
            layoutQuick.visibility = View.GONE
            return
        }

        // Pick 2 contrasting members: richest multi-gen hub & a spouse/branch leaf when available
        val byId = familyMembers.associateBy { it.id }
        val sortedByDepth = familyMembers.sortedWith(
            compareByDescending<Person> { GenerationHierarchyEngine.computeUpwardAncestorDepth(it, byId, maxDepth = 10) }
                .thenByDescending { person -> familyMembers.count { it.fatherId == person.id || it.motherId == person.id } }
        )
        val multiGenPick = sortedByDepth.firstOrNull()
        val adaptivePick = familyMembers.firstOrNull { p ->
            p.id != multiGenPick?.id &&
                p.fatherId.isNullOrBlank() &&
                p.motherId.isNullOrBlank() &&
                familyMembers.any { ch -> ch.motherId == p.id || ch.fatherId == p.id }
        } ?: sortedByDepth.lastOrNull { it.id != multiGenPick?.id }

        val picks = listOfNotNull(multiGenPick, adaptivePick).distinctBy { it.id }
        if (picks.isEmpty()) {
            layoutQuick.visibility = View.GONE
            return
        }

        layoutQuick.visibility = View.VISIBLE
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val ink = ContextCompat.getColor(this, R.color.trace_ink)
        val ink2 = ContextCompat.getColor(this, R.color.trace_ink_2)
        val accent = ContextCompat.getColor(this, R.color.trace_accent)

        picks.forEachIndexed { idx, p ->
            val hasAnc = !p.fatherId.isNullOrBlank() || !p.motherId.isNullOrBlank()
            val childCnt = familyMembers.count { it.fatherId == p.id || it.motherId == p.id }
            val subText = if (hasAnc) {
                "Multi-generation chapters · Full tree"
            } else if (childCnt > 0) {
                "Shared-blood chapters · $childCnt biological child${if (childCnt == 1) "" else "ren"}"
            } else {
                "Tap to open Storybook"
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_trace_pair_bar)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (idx == 0) bottomMargin = dp(8) }
                isClickable = true
                isFocusable = true
            }
            val av = TextView(this).apply {
                textSize = 11f
                gravity = android.view.Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { rightMargin = dp(10) }
                styleGenderMedallion(this, p, 1.8f)
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = p.standardDisplayName
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(ink)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            col.addView(TextView(this).apply {
                text = subText
                textSize = 11f
                setTextColor(ink2)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val openTv = TextView(this).apply {
                text = "Open ›"
                textSize = 11.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(accent)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = dp(8) }
            }
            row.addView(av)
            row.addView(col)
            row.addView(openTv)
            row.setOnClickListener {
                val rIdx = familyMembers.indexOfFirst { it.id == p.id }
                if (rIdx >= 0) findViewById<Spinner?>(R.id.spinnerRadarFocal)?.setSelection(rIdx)
                updateRadarFocalCardViews()
                launchStorybookScanForPerson(p.id, animateEntrance = true)
            }
            container.addView(row)
        }
    }

    private fun startRadarCtaWave(btn: Button) {
        btn.text = "Preparing Storybook…"
        val wave = findViewById<View?>(R.id.viewRadarWave) ?: return
        val targetW = btn.width.coerceAtLeast((resources.displayMetrics.density * 280).toInt())
        wave.visibility = View.VISIBLE
        wave.layoutParams = wave.layoutParams.apply { width = 0 }
        ValueAnimator.ofInt(0, targetW).apply {
            duration = 260L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val w = anim.animatedValue as Int
                wave.layoutParams = wave.layoutParams.apply { width = w }
                wave.requestLayout()
            }
            start()
        }
    }

    private fun resetRadarCtaWave(btn: Button) {
        btn.text = "Open Bloodline Storybook  →"
        findViewById<View?>(R.id.viewRadarWave)?.let { wave ->
            wave.visibility = View.GONE
            wave.layoutParams = wave.layoutParams.apply { width = 0 }
        }
    }

    private fun launchStorybookScanForPerson(
        focalId: String,
        animateEntrance: Boolean,
        preservePageIdx: Int = 0
    ) {
        val btnRadar = findViewById<Button?>(R.id.btnRunBloodlineRadar)
        val layoutBatchProgress = findViewById<LinearLayout?>(R.id.layoutTraceBatchProgress)
        val tvBatchStatus = findViewById<TextView?>(R.id.tvTraceBatchStatus)
        val progressBatch = findViewById<ProgressBar?>(R.id.progressTraceBatch)

        fun executeAsync(personMap: Map<String, Person>) {
            if (!personMap.containsKey(focalId)) {
                showMessage("Member Not Found", "That family member was recently removed from the tree.")
                return
            }
            activeCancelToken?.set(true)
            activeBatchShowRunnable?.let { mainHandler.removeCallbacks(it) }
            val cancelToken = AtomicBoolean(false)
            activeCancelToken = cancelToken

            val showDelayRunnable = Runnable {
                if (!cancelToken.get() && !isFinishing && !isDestroyed) {
                    tvBatchStatus?.text = "Preparing Bloodline Storybook (${personMap.size} members)..."
                    progressBatch?.progress = 15
                    layoutBatchProgress?.visibility = View.VISIBLE
                }
            }
            activeBatchShowRunnable = showDelayRunnable
            mainHandler.postDelayed(showDelayRunnable, 120L)

            val animStartMs = System.currentTimeMillis()
            if (animateEntrance && btnRadar != null) startRadarCtaWave(btnRadar)

            traceExecutor.execute {
                try {
                    val snap = BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(personMap)
                    val totalCandidates = (snap.nodeById.size - 1).coerceAtLeast(1)
                    val scan = BloodlineStateEngine.scanWholeBloodlineBatched(focalId, snap, cancelToken) { batchesDone, totalBatches, nodesScanned ->
                        mainHandler.post {
                            if (!cancelToken.get() && layoutBatchProgress?.visibility == View.VISIBLE && !isFinishing && !isDestroyed) {
                                val pct = ((nodesScanned * 100) / totalCandidates).coerceIn(5, 100)
                                progressBatch?.progress = pct
                                tvBatchStatus?.text = "Batch $batchesDone of $totalBatches · Checked $nodesScanned of $totalCandidates members ($pct%)"
                            }
                        }
                    }
                    val storybook = BloodlineStorybookBuilder.build(scan, personMap)
                    val elapsed = System.currentTimeMillis() - animStartMs
                    val waitMs = if (animateEntrance) (260L - elapsed).coerceAtLeast(0L) else 0L
                    mainHandler.postDelayed({
                        mainHandler.removeCallbacks(showDelayRunnable)
                        if (activeCancelToken === cancelToken) {
                            layoutBatchProgress?.visibility = View.GONE
                        }
                        if (btnRadar != null) resetRadarCtaWave(btnRadar)
                        if (scan.wasCanceled || isFinishing || isDestroyed) return@postDelayed

                        latestPersonMap = personMap
                        showStorybookState(storybook, animateEntrance = animateEntrance, initialPageIdx = preservePageIdx)
                    }, waitMs)
                } catch (t: Throwable) {
                    mainHandler.post {
                        mainHandler.removeCallbacks(showDelayRunnable)
                        if (activeCancelToken === cancelToken) {
                            layoutBatchProgress?.visibility = View.GONE
                        }
                        if (btnRadar != null) resetRadarCtaWave(btnRadar)
                        if (!cancelToken.get() && !isFinishing && !isDestroyed) {
                            showMessage("Storybook Notice", "Could not finish building this storybook: ${t.message ?: "Please refresh the tree."}")
                        }
                    }
                }
            }
        }

        val cached = FirestoreHelper.getCachedPersons(treeId)
        val cachedMap = cached?.associateBy { it.id }
        if (cachedMap != null && cachedMap.containsKey(focalId)) {
            executeAsync(cachedMap)
        } else {
            firestoreHelper.loadEntireTree(
                treeId,
                onSuccess = { personMap -> executeAsync(personMap) },
                onFailure = { error -> showMessage("Error", "Failed to load family: ${error.message}") }
            )
        }
    }

    private fun showStorybookState(
        model: BloodlineStorybookModel,
        animateEntrance: Boolean,
        initialPageIdx: Int = 0
    ) {
        activeStorybookModel = model
        activeStorybookFocalId = model.focalPerson.id
        activeStorybookPageIdx = initialPageIdx.coerceIn(0, (model.chapters.size - 1).coerceAtLeast(0))
        spotlightRelativeId = null
        expandedRelativesPageIdx = -1
        lastTurnDirection = 0

        findViewById<View?>(R.id.scrollPickerState)?.visibility = View.GONE
        findViewById<View?>(R.id.resultContainer)?.visibility = View.GONE
        findViewById<View?>(R.id.containerFloatingNav)?.visibility = View.GONE
        findViewById<TextView?>(R.id.btnBack)?.apply {
            text = "← Change Person"
            visibility = View.VISIBLE
        }
        findViewById<View?>(R.id.layoutResultToolsStrip)?.visibility = View.GONE
        findViewById<View?>(R.id.layoutStorybookToolsStrip)?.visibility = View.VISIBLE
        findViewById<View?>(R.id.btnQuickAssistTrace)?.visibility = View.GONE

        val sbCont = findViewById<View?>(R.id.storybookContainer) ?: return
        if (animateEntrance) {
            sbCont.alpha = 0f
            sbCont.translationY = 16f * resources.displayMetrics.density
            sbCont.visibility = View.VISIBLE
            sbCont.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(280L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            sbCont.alpha = 1f
            sbCont.translationY = 0f
            sbCont.visibility = View.VISIBLE
        }

        renderedStorybookFocalId = null
        renderStorybookPage()
    }

    private fun renderStorybookTabsIfNeeded(model: BloodlineStorybookModel) {
        val bar = findViewById<LinearLayout?>(R.id.containerStorybookTabs) ?: return
        val needRebuild = renderedStorybookFocalId != model.focalPerson.id || bar.childCount != model.chapters.size
        val accentCol = ContextCompat.getColor(this, R.color.trace_accent)
        val ink3Col = ContextCompat.getColor(this, R.color.trace_ink_3)

        if (needRebuild) {
            renderedStorybookFocalId = model.focalPerson.id
            bar.removeAllViews()
            model.chapters.forEachIndexed { idx, ch ->
                val tabTv = TextView(this).apply {
                    text = ch.tabLabel
                    textSize = 11f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = android.view.Gravity.CENTER
                    maxLines = 1
                    setPadding(4, 0, 4, 0)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { goStorybookPage(idx) }
                }
                bar.addView(tabTv)
            }
        }

        for (i in 0 until bar.childCount) {
            (bar.getChildAt(i) as? TextView)?.setTextColor(if (i == activeStorybookPageIdx) accentCol else ink3Col)
        }
        bar.post { animateStorybookUnderline(animate = needRebuild.not()) }
    }

    private fun animateStorybookUnderline(animate: Boolean) {
        val bar = findViewById<LinearLayout?>(R.id.containerStorybookTabs) ?: return
        val underline = findViewById<View?>(R.id.viewStorybookTabUnderline) ?: return
        val activeView = bar.getChildAt(activeStorybookPageIdx) ?: return
        val pad = (6 * resources.displayMetrics.density).toInt()
        val targetLeft = (activeView.left + pad).toFloat()
        val targetW = (activeView.width - pad * 2).coerceAtLeast((18 * resources.displayMetrics.density).toInt())

        if (!animate || underline.width <= 0) {
            underline.translationX = targetLeft
            underline.layoutParams = underline.layoutParams.apply { width = targetW }
            underline.requestLayout()
            return
        }

        val startLeft = underline.translationX
        val startW = underline.width
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            interpolator = DecelerateInterpolator()
            addUpdateListener { va ->
                val t = va.animatedValue as Float
                underline.translationX = startLeft + (targetLeft - startLeft) * t
                underline.layoutParams = underline.layoutParams.apply {
                    width = (startW + (targetW - startW) * t).toInt()
                }
                underline.requestLayout()
            }
            start()
        }
    }

    private fun turnStorybookPage(delta: Int) {
        val model = activeStorybookModel ?: return
        val next = activeStorybookPageIdx + delta
        if (next < 0 || next >= model.chapters.size) return
        lastTurnDirection = if (delta > 0) 1 else -1
        activeStorybookPageIdx = next
        spotlightRelativeId = null
        expandedRelativesPageIdx = -1
        renderStorybookPage()
    }

    private fun goStorybookPage(index: Int) {
        val model = activeStorybookModel ?: return
        if (index !in model.chapters.indices) return
        if (index == activeStorybookPageIdx) {
            findViewById<StorybookLiquidDiagramView?>(R.id.storybookDiagramCanvas)?.replayAnimation()
            return
        }
        lastTurnDirection = if (index > activeStorybookPageIdx) 1 else -1
        activeStorybookPageIdx = index
        spotlightRelativeId = null
        expandedRelativesPageIdx = -1
        renderStorybookPage()
    }

    private fun renderStorybookPage() {
        val model = activeStorybookModel ?: return
        val total = model.chapters.size
        if (total == 0) return
        activeStorybookPageIdx = activeStorybookPageIdx.coerceIn(0, total - 1)
        val ch = model.chapters[activeStorybookPageIdx]

        renderStorybookTabsIfNeeded(model)
        styleStorybookLegendDots()
        applyActionButtonsTheme()

        findViewById<ScrollView?>(R.id.scrollStorybookPage)?.scrollTo(0, 0)
        findViewById<TextView?>(R.id.tvStorybookEyebrow)?.text = ch.eyebrow
        findViewById<TextView?>(R.id.tvStorybookPageCounter)?.text = "${activeStorybookPageIdx + 1} / $total"
        findViewById<TextView?>(R.id.tvStorybookTitle)?.text = ch.title

        // Living 60fps diagram
        findViewById<StorybookLiquidDiagramView?>(R.id.storybookDiagramCanvas)?.apply {
            updateThemeColors()
            setDiagram(ch.diagramSpec)
        }

        // Plate footer bold + normal span
        findViewById<TextView?>(R.id.tvStorybookPlateMeta)?.let { tv ->
            val ssb = android.text.SpannableStringBuilder(ch.plateMetaBold).apply {
                setSpan(
                    android.text.style.StyleSpan(Typeface.BOLD),
                    0,
                    ch.plateMetaBold.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                setSpan(
                    android.text.style.ForegroundColorSpan(ContextCompat.getColor(this@TraceActivity, R.color.trace_ink)),
                    0,
                    ch.plateMetaBold.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                append(ch.plateMetaTail)
            }
            tv.text = ssb
        }
        findViewById<TextView?>(R.id.tvStorybookPlateHint)?.text = ch.plateHint

        // Cover 3-column metrics strip
        val statsCont = findViewById<View?>(R.id.layoutStorybookCoverMetrics)
        val stats = ch.coverStats
        if (stats != null && stats.size == 3) {
            statsCont?.visibility = View.VISIBLE
            findViewById<TextView?>(R.id.tvStorybookStatVal1)?.text = stats[0].first
            findViewById<TextView?>(R.id.tvStorybookStatLbl1)?.text = stats[0].second
            findViewById<TextView?>(R.id.tvStorybookStatVal2)?.text = stats[1].first
            findViewById<TextView?>(R.id.tvStorybookStatLbl2)?.text = stats[1].second
            findViewById<TextView?>(R.id.tvStorybookStatVal3)?.text = stats[2].first
            findViewById<TextView?>(R.id.tvStorybookStatLbl3)?.text = stats[2].second
        } else {
            statsCont?.visibility = View.GONE
        }

        // Open editorial prose + left-rule heritage note
        findViewById<TextView?>(R.id.tvStorybookBody)?.text = buildHighlightedBodySpan(ch.bodyText, ch.boldHighlights)
        findViewById<TextView?>(R.id.tvStorybookNote)?.let { tvNote ->
            val full = "${ch.noteLeadBold}${ch.noteText}"
            val ssb = android.text.SpannableStringBuilder(full).apply {
                setSpan(
                    android.text.style.StyleSpan(Typeface.BOLD),
                    0,
                    ch.noteLeadBold.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                setSpan(
                    android.text.style.ForegroundColorSpan(ContextCompat.getColor(this@TraceActivity, R.color.trace_ink)),
                    0,
                    ch.noteLeadBold.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            tvNote.text = ssb
        }

        // Flat hairline relatives list
        renderStorybookRelativesList(model, ch)

        // Pinned footer buttons
        findViewById<Button?>(R.id.btnStorybookPrev)?.apply {
            isEnabled = activeStorybookPageIdx > 0
            alpha = if (isEnabled) 1f else 0.38f
        }
        findViewById<Button?>(R.id.btnStorybookNext)?.text = ch.nextButtonLabel

        // Micro-staggered directional editorial motion on page turn
        val slideOffset = when {
            lastTurnDirection > 0 -> 18f * resources.displayMetrics.density
            lastTurnDirection < 0 -> -18f * resources.displayMetrics.density
            else -> 0f
        }
        val yOffset = if (lastTurnDirection == 0) 8f * resources.displayMetrics.density else 0f
        listOf(
            R.id.layoutStorybookHeader,
            R.id.cardStorybookDiagramPlate,
            R.id.layoutStorybookProseBlock,
            R.id.layoutStorybookRelativesSection
        ).forEachIndexed { idx, vid ->
            findViewById<View?>(vid)?.apply {
                alpha = 0f
                translationX = slideOffset
                translationY = yOffset
                animate()
                    .alpha(1f)
                    .translationX(0f)
                    .translationY(0f)
                    .setStartDelay((idx * 42L))
                    .setDuration(240L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
        }
    }

    private fun buildHighlightedBodySpan(body: String, highlights: List<String>): CharSequence {
        val ssb = android.text.SpannableStringBuilder(body)
        val inkColor = ContextCompat.getColor(this, R.color.trace_ink)
        for (phrase in highlights) {
            if (phrase.isBlank()) continue
            var start = body.indexOf(phrase)
            if (start >= 0) {
                ssb.setSpan(
                    android.text.style.StyleSpan(Typeface.BOLD),
                    start,
                    start + phrase.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                ssb.setSpan(
                    android.text.style.ForegroundColorSpan(inkColor),
                    start,
                    start + phrase.length,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        return ssb
    }

    private fun renderStorybookRelativesList(model: BloodlineStorybookModel, ch: StorybookChapter) {
        val section = findViewById<View?>(R.id.layoutStorybookRelativesSection) ?: return
        val dividerAbove = findViewById<View?>(R.id.dividerStorybookAfterProse)
        val container = findViewById<LinearLayout?>(R.id.containerStorybookRelatives) ?: return
        container.removeAllViews()

        if (ch.members.isEmpty()) {
            section.visibility = View.GONE
            dividerAbove?.visibility = View.GONE
            return
        }
        section.visibility = View.VISIBLE
        dividerAbove?.visibility = View.VISIBLE

        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val ink = ContextCompat.getColor(this, R.color.trace_ink)
        val ink2 = ContextCompat.getColor(this, R.color.trace_ink_2)
        val ink3 = ContextCompat.getColor(this, R.color.trace_ink_3)
        val accentDeep = ContextCompat.getColor(this, R.color.trace_accent_deep)
        val accentSoft = ContextCompat.getColor(this, R.color.trace_accent_soft)
        val hairCol = ContextCompat.getColor(this, R.color.trace_border_subtle)

        val showAll = expandedRelativesPageIdx == activeStorybookPageIdx
        val shownList = if (showAll || ch.members.size <= 12) ch.members else ch.members.take(12)

        for (item in shownList) {
            val isSpot = spotlightRelativeId == item.person.id
            val rowWrap = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                tag = item.person.id
                if (isSpot) {
                    background = GradientDrawable().apply {
                        setColor(accentSoft)
                        cornerRadius = 9 * density
                    }
                }
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(if (isSpot) 8 else 4), dp(10), dp(if (isSpot) 8 else 4), dp(10))
                isClickable = true
                isFocusable = true
            }
            val av = TextView(this).apply {
                textSize = 10.5f
                gravity = android.view.Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { rightMargin = dp(10) }
                styleGenderMedallion(this, item.person, 1.8f)
            }
            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            infoCol.addView(TextView(this).apply {
                text = item.displayName
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(ink)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            infoCol.addView(TextView(this).apply {
                text = item.shortRoleLine
                textSize = 11f
                setTextColor(ink2)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val rightCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = dp(8) }
            }
            rightCol.addView(TextView(this).apply {
                text = item.bloodPercentText
                textSize = 12f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(if (item.bloodPercentText == "0%") ink3 else accentDeep)
                gravity = android.view.Gravity.END
            })
            rightCol.addView(TextView(this).apply {
                text = "Trace ›"
                textSize = 10f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(ink3)
                gravity = android.view.Gravity.END
            })
            row.addView(av)
            row.addView(infoCol)
            row.addView(rightCol)
            row.setOnClickListener {
                spotlightRelativeId = item.person.id
                highlightStorybookRowInPlace(item.person.id)
                findViewById<StorybookLiquidDiagramView?>(R.id.storybookDiagramCanvas)?.pulseNode(item.person.id)
                showStorybookRelativeSheet(model.focalPerson, item)
            }

            rowWrap.addView(row)
            rowWrap.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (1 * density).toInt().coerceAtLeast(1)
                )
                setBackgroundColor(hairCol)
            })
            container.addView(rowWrap)
        }

        if (!showAll && ch.members.size > 12) {
            val rem = ch.members.size - 12
            val moreTv = TextView(this).apply {
                text = "Show all ${ch.members.size} relatives (+$rem more) ›"
                textSize = 12f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(ContextCompat.getColor(this@TraceActivity, R.color.trace_accent))
                gravity = android.view.Gravity.CENTER
                setPadding(dp(8), dp(12), dp(8), dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    expandedRelativesPageIdx = activeStorybookPageIdx
                    renderStorybookRelativesList(model, ch)
                }
            }
            container.addView(moreTv)
        }
    }

    private fun highlightStorybookRowInPlace(personId: String) {
        val container = findViewById<LinearLayout?>(R.id.containerStorybookRelatives) ?: return
        val accentSoft = ContextCompat.getColor(this, R.color.trace_accent_soft)
        val density = resources.displayMetrics.density
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            val tagId = child.tag as? String ?: continue
            if (tagId == personId) {
                child.background = GradientDrawable().apply {
                    setColor(accentSoft)
                    cornerRadius = 9 * density
                }
            } else {
                child.background = null
            }
        }
    }

    private fun showStorybookRelativeSheet(focal: Person, item: StorybookMemberItem) {
        val sheetView = layoutInflater.inflate(R.layout.dialog_storybook_relative_sheet, null)
        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        dialog.setContentView(sheetView)
        (sheetView.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)

        styleGenderMedallion(sheetView.findViewById(R.id.tvSheetAvatar), item.person, 1.9f)
        val focalShort = focal.firstName.ifBlank { focal.standardDisplayName }.uppercase(Locale.US)
        val targetShort = item.person.firstName.ifBlank { item.person.lastName }.uppercase(Locale.US)
        sheetView.findViewById<TextView?>(R.id.tvSheetKicker)?.text = "$focalShort ↔ $targetShort"
        sheetView.findViewById<TextView?>(R.id.tvSheetName)?.text = item.displayName
        sheetView.findViewById<TextView?>(R.id.tvSheetMeta)?.text = "${item.shortRoleLine} · ${item.bloodPercentText} shared blood"
        sheetView.findViewById<TextView?>(R.id.tvSheetFormula)?.text = item.formulaExplanation

        // Populate wrapped horizontal step-chain tokens
        val stepChainBox = sheetView.findViewById<LinearLayout?>(R.id.layoutSheetStepChain)
        if (stepChainBox != null) {
            stepChainBox.removeAllViews()
            val density = resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density).toInt()
            val surfaceCol = ContextCompat.getColor(this, R.color.trace_surface)
            val borderCol = ContextCompat.getColor(this, R.color.trace_border)
            val inkCol = ContextCompat.getColor(this, R.color.trace_ink)
            val accentCol = ContextCompat.getColor(this, R.color.trace_accent)

            val maxRowWidth = (resources.displayMetrics.widthPixels - dp(56)).coerceAtLeast(dp(220))
            var curRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            var curRowWidth = 0
            stepChainBox.addView(curRow)

            item.stepTokens.forEachIndexed { idx, tok ->
                val isArrow = idx % 2 == 1
                val chipView = TextView(this).apply {
                    text = tok
                    textSize = 10.5f
                    typeface = Typeface.create("sans-serif-medium", if (isArrow) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (isArrow) accentCol else inkCol)
                    if (!isArrow) {
                        setPadding(dp(8), dp(4), dp(8), dp(4))
                        background = GradientDrawable().apply {
                            setColor(surfaceCol)
                            setStroke((1 * density).toInt().coerceAtLeast(1), borderCol)
                            cornerRadius = 7 * density
                        }
                    } else {
                        setPadding(dp(3), dp(2), dp(3), dp(2))
                    }
                    measure(
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                    )
                }
                val itemW = chipView.measuredWidth + dp(6)
                if (curRow.childCount > 0 && curRowWidth + itemW > maxRowWidth) {
                    curRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(5) }
                    }
                    stepChainBox.addView(curRow)
                    curRowWidth = 0
                }
                chipView.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(5) }
                curRow.addView(chipView)
                curRowWidth += itemW
            }
        }

        // Clean button styling
        val density = resources.displayMetrics.density
        val accentCol = ContextCompat.getColor(this, R.color.trace_accent)
        val accentFg = ContextCompat.getColor(this, R.color.btn_gold_text)
        val surfaceCol = ContextCompat.getColor(this, R.color.trace_surface)
        val borderCol = ContextCompat.getColor(this, R.color.trace_border)
        val inkCol = ContextCompat.getColor(this, R.color.trace_ink)

        (sheetView.findViewById<Button?>(R.id.btnSheetWatchFlow) as? MaterialButton)?.apply {
            backgroundTintList = ColorStateList.valueOf(accentCol)
            cornerRadius = (10 * density).toInt()
            setTextColor(accentFg)
            setOnClickListener {
                dialog.dismiss()
                val intent = Intent(this@TraceActivity, RelationshipPathActivity::class.java).apply {
                    putExtra("personAId", focal.id)
                    putExtra("personBId", item.person.id)
                    putExtra("treeId", treeId)
                }
                startActivity(intent)
            }
        }
        (sheetView.findViewById<Button?>(R.id.btnSheetOpenProfile) as? MaterialButton)?.apply {
            backgroundTintList = ColorStateList.valueOf(surfaceCol)
            strokeColor = ColorStateList.valueOf(borderCol)
            strokeWidth = (1f * density).toInt().coerceAtLeast(1)
            cornerRadius = (10 * density).toInt()
            setTextColor(inkCol)
            setOnClickListener {
                dialog.dismiss()
                startActivity(Intent(this@TraceActivity, MemberDetailActivity::class.java).apply {
                    putExtra("personId", item.person.id)
                    putExtra("TREE_ID", treeId)
                    putExtra("treeId", treeId)
                })
            }
        }
        dialog.show()
    }

    private fun openInteractiveTreeBloodlineLens(focalPersonId: String) {
        val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
            putExtra("FOCUS_MEMBER_ID", focalPersonId)
            putExtra("focalPedigreePersonId", focalPersonId)
            putExtra("BLOODLINE_LENS", "PURE_BLOOD")
            putExtra("viewMode", "MAIN")
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
        }
        startActivity(intent)
    }

    private fun renderRadarScan(scan: BloodlineStateEngine.WholeBloodlineScan) {
        val tvSummary = findViewById<TextView>(R.id.tvRadarSummary) ?: return
        val container = findViewById<LinearLayout>(R.id.containerRadarGroups) ?: return
        container.removeAllViews()

        val focal = scan.focalPerson
        val bioTotal = scan.allBloodRelatives.size
        val nonBioTotal = scan.nonBloodlineMembers.size
        tvSummary.visibility = View.VISIBLE
        tvSummary.text = "Scanned ${scan.totalScanned} family members for ${focal.firstName} ${focal.lastName} in ${scan.batchesCompleted} batch(es): " +
            "$bioTotal biological blood relative(s) and $nonBioTotal non-blood/marriage tie(s)."

        val groups = listOf(
            "Direct Ancestors (Lineal Up)" to scan.directAscendants,
            "Direct Descendants (Lineal Down)" to scan.directDescendants,
            "Close Blood Relatives (1°–4°)" to scan.collateralWithin4thDegree,
            "Extended Bloodline (5°+)" to scan.collateralBeyond4thDegree,
            "Non-Blood & Marriage Ties (0% Blood)" to scan.nonBloodlineMembers
        )

        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val colorCard = ContextCompat.getColor(this, R.color.forest_card)
        val colorBorder = ContextCompat.getColor(this, R.color.forest_card_border)
        val colorGold = ContextCompat.getColor(this, R.color.gold_accent)
        val colorMint = ContextCompat.getColor(this, R.color.mint_text)
        val colorPrimary = ContextCompat.getColor(this, R.color.text_primary)
        val colorSecondary = ContextCompat.getColor(this, R.color.text_secondary)

        for ((headerTitle, entries) in groups) {
            if (entries.isEmpty()) continue

            val headerTv = TextView(this).apply {
                text = "$headerTitle (${entries.size})"
                textSize = 11.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(colorGold)
                letterSpacing = 0.06f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10); bottomMargin = dp(6) }
            }
            container.addView(headerTv)

            for (entry in entries.take(50)) {
                val p = entry.person
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 10 * density
                        setColor(colorCard)
                        setStroke(dp(1), colorBorder)
                    }
                    isClickable = true
                    isFocusable = true
                }

                val leftCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val titleTv = TextView(this).apply {
                    val bioWarn = if (p.isVerifiedConsanguineousBirth) " · Bio Not Married" else ""
                    text = "${p.firstName} ${p.lastName}$bioWarn".trim()
                    textSize = 13.5f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(colorPrimary)
                }
                val metaTv = TextView(this).apply {
                    val degPart = if (entry.isBloodRelated && entry.civilDegree > 0) "${entry.civilDegree}° · " else ""
                    val sidePart = if (entry.lineageSide.isNotBlank() && entry.isBloodRelated) " · ${entry.lineageSide}" else ""
                    text = "${entry.relationshipLabel} · $degPart${entry.confidenceScore}% conf.$sidePart"
                    textSize = 11.5f
                    setTextColor(colorSecondary)
                }
                leftCol.addView(titleTv)
                leftCol.addView(metaTv)

                val pctTv = TextView(this).apply {
                    text = if (entry.isBloodRelated && entry.sharedBloodPercentage > 0.0) {
                        String.format(Locale.US, "%.1f%%", entry.sharedBloodPercentage).replace(".0%", "%")
                    } else {
                        "0%"
                    }
                    textSize = 12f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(if (entry.isBloodRelated) colorMint else colorSecondary)
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    background = ContextCompat.getDrawable(this@TraceActivity, R.drawable.badge_pill_dark)
                }

                row.addView(leftCol)
                row.addView(pctTv)

                row.setOnClickListener {
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this@TraceActivity)
                        .setTitle("${focal.firstName} ↔ ${p.firstName}")
                        .setMessage("${p.firstName} ${p.lastName} is ${entry.relationshipLabel} (${pctTv.text} shared blood).\n\nWould you like to view the full A ↔ B bloodline trace or open their profile?")
                        .setPositiveButton("Trace A ↔ B Route") { _, _ ->
                            val sA = findViewById<Spinner>(R.id.spinnerPersonA)
                            val sB = findViewById<Spinner>(R.id.spinnerPersonB)
                            val idxA = familyMembers.indexOfFirst { it.id == focal.id }
                            val idxB = familyMembers.indexOfFirst { it.id == p.id }
                            if (idxA >= 0 && idxB >= 0 && idxA != idxB) {
                                sA?.setSelection(idxA)
                                sB?.setSelection(idxB)
                                findViewById<View>(R.id.btnModeCompare)?.performClick()
                                findViewById<Button>(R.id.btnTrace)?.performClick()
                            }
                        }
                        .setNegativeButton("Open Profile") { _, _ ->
                            startActivity(Intent(this@TraceActivity, MemberDetailActivity::class.java).apply {
                                putExtra("personId", p.id)
                                putExtra("TREE_ID", treeId)
                                putExtra("treeId", treeId)
                            })
                        }
                        .show()
                }
                container.addView(row)
            }
        }
    }

    private fun getOrdinalSuffix(number: Int): String {
        return when {
            number % 100 in 11..13 -> "th"
            number % 10 == 1 -> "st"
            number % 10 == 2 -> "nd"
            number % 10 == 3 -> "rd"
            else -> "th"
        }
    }

    private fun applyPreselectedPersons(persons: List<Person>, spinnerA: Spinner, spinnerB: Spinner) {
        if (persons.isEmpty()) return

        val preselectedA = intent.getStringExtra("preselectedPersonA")
            ?: intent.getStringExtra("personAId")
        val preselectedB = intent.getStringExtra("preselectedPersonB")
            ?: intent.getStringExtra("personBId")
        val promptSelectPersonB = intent.getBooleanExtra("promptSelectPersonB", false)

        // Preserve any existing user-chosen IDs if network refresh arrives after initial selection
        if (hasAppliedPreselectionFromIntent) {
            val currentAId = lastPersonAId.ifEmpty { persons.getOrNull(spinnerA.selectedItemPosition)?.id.orEmpty() }
            val currentBId = lastPersonBId.ifEmpty { persons.getOrNull(spinnerB.selectedItemPosition)?.id.orEmpty() }
            val restoredIdxA = persons.indexOfFirst { it.id == currentAId }
            val restoredIdxB = persons.indexOfFirst { it.id == currentBId }
            if (restoredIdxA >= 0) spinnerA.setSelection(restoredIdxA)
            if (restoredIdxB >= 0) spinnerB.setSelection(restoredIdxB)
            return
        }

        val (idxA, idxB) = resolveInitialSpinnerIndices(persons, preselectedA, preselectedB)
        hasAppliedPreselectionFromIntent = true

        if (idxA >= 0) {
            spinnerA.setSelection(idxA)
            lastPersonAId = persons[idxA].id
            findViewById<Spinner>(R.id.spinnerRadarFocal)?.setSelection(idxA)
        }
        if (idxB >= 0) {
            spinnerB.setSelection(idxB)
            lastPersonBId = persons[idxB].id
        }
        updatePickerSummaryViews()

        if (!hasAutoTracedFromIntent && !preselectedA.isNullOrEmpty() && !preselectedB.isNullOrEmpty() && idxA >= 0 && idxB >= 0 && idxA != idxB) {
            hasAutoTracedFromIntent = true
            spinnerA.post {
                findViewById<Button>(R.id.btnTrace)?.performClick()
            }
        } else if (promptSelectPersonB && !hasPromptedPersonBFromIntent && idxA >= 0 && persons.size > 1) {
            hasPromptedPersonBFromIntent = true
            spinnerB.post {
                if (!isFinishing && !isDestroyed) {
                    showSpotlightMemberSearchSheet(isPersonA = false, spinnerA = spinnerA, spinnerB = spinnerB, autoTraceOnSelect = true)
                }
            }
        }
    }

    private fun loadFamilyMembers(spinnerA: Spinner, spinnerB: Spinner) {
        val spinnerRadar = findViewById<Spinner>(R.id.spinnerRadarFocal)
        val cached = FirestoreHelper.getCachedPersons(treeId)
        if (!cached.isNullOrEmpty()) {
            familyMembers = cached
            latestPersonMap = cached.associateBy { it.id }
            val names = cached.map { it.standardDisplayName }
            spinnerA.setDarkAdapter(this, names)
            spinnerB.setDarkAdapter(this, names)
            spinnerRadar?.setDarkAdapter(this, names)
            applyPreselectedPersons(cached, spinnerA, spinnerB)
        }

        firestoreHelper.getPersonsByTree(treeId,
            onSuccess = { persons ->
                familyMembers = persons
                latestPersonMap = persons.associateBy { it.id }
                val names = persons.map { it.standardDisplayName }
                spinnerA.setDarkAdapter(this, names)
                spinnerB.setDarkAdapter(this, names)
                spinnerRadar?.setDarkAdapter(this, names)
                applyPreselectedPersons(persons, spinnerA, spinnerB)
            },
            onFailure = {
                if (cached.isNullOrEmpty()) {
                    showMessage("Error", "Failed to load family members.")
                }
            }
        )
    }

    private fun showMessage(title: String, message: String) {
        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK") { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun loadRecentTraceReports() {
        val layoutRecent = findViewById<LinearLayout>(R.id.layoutRecentTraces) ?: return
        val containerRecent = findViewById<LinearLayout>(R.id.containerRecentTraces) ?: return

        firestoreHelper.getRecentActivities(
            treeId = treeId,
            limit = 10,
            onSuccess = { activities ->
                val traceActivities = activities.filter { it.type == "TRACE" }
                if (traceActivities.isEmpty()) {
                    layoutRecent.visibility = View.GONE
                    return@getRecentActivities
                }
                layoutRecent.visibility = View.VISIBLE
                containerRecent.removeAllViews()

                val inflater = LayoutInflater.from(this)
                for (activity in traceActivities) {
                    val itemView = inflater.inflate(R.layout.item_recent_trace, containerRecent, false)
                    val tvTitle = itemView.findViewById<TextView>(R.id.tvRecentTraceTitle)
                    val tvDesc = itemView.findViewById<TextView>(R.id.tvRecentTraceDesc)
                    val tvTime = itemView.findViewById<TextView>(R.id.tvRecentTraceTime)

                    tvTitle.text = if (activity.targetName.isNotEmpty()) activity.targetName else "Genealogical Trace"
                    tvDesc.text = activity.description
                    tvTime.text = formatRelativeTime(activity.timestamp)

                    val parts = activity.targetId.split("|")
                    if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) {
                        itemView.setOnClickListener {
                            val intent = Intent(this, RelationshipReportActivity::class.java).apply {
                                putExtra("personAId", parts[0])
                                putExtra("personBId", parts[1])
                                putExtra("treeId", treeId)
                            }
                            startActivity(intent)
                        }
                    }

                    containerRecent.addView(itemView)
                }
            },
            onFailure = {
                layoutRecent.visibility = View.GONE
            }
        )
    }

    private fun formatRelativeTime(timestamp: Long): String {
        if (timestamp <= 0L) return "Recently"
        val diff = System.currentTimeMillis() - timestamp
        val minutes = diff / (60 * 1000)
        val hours = diff / (60 * 60 * 1000)
        val days = diff / (24 * 60 * 60 * 1000)
        return when {
            minutes < 1 -> "Just now"
            minutes < 60 -> "${minutes}m ago"
            hours < 24 -> "${hours}h ago"
            days < 7 -> "${days}d ago"
            else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestamp))
        }
    }

    private fun applyActionButtonsTheme() {
        val density = resources.displayMetrics.density
        val accentCol = ContextCompat.getColor(this, R.color.trace_accent)
        val accentFg = ContextCompat.getColor(this, R.color.btn_gold_text)
        val surfaceCol = ContextCompat.getColor(this, R.color.trace_surface)
        val borderCol = ContextCompat.getColor(this, R.color.trace_border)
        val primaryTextCol = ContextCompat.getColor(this, R.color.trace_ink)

        // 1. Trace Bloodline Button
        (findViewById<Button>(R.id.btnTrace) as? MaterialButton)?.let { mb ->
            mb.backgroundTintList = ColorStateList.valueOf(accentCol)
            mb.strokeWidth = 0
            mb.cornerRadius = (12 * density).toInt()
            mb.setTextColor(accentFg)
        }

        // 2. Official Report Primary CTA Button
        (findViewById<Button>(R.id.btnViewFullReport) as? MaterialButton)?.let { mb ->
            mb.backgroundTintList = ColorStateList.valueOf(accentCol)
            mb.strokeWidth = 0
            mb.cornerRadius = (10 * density).toInt()
            mb.setTextColor(accentFg)
        }

        // 3. On Tree Clean Outlined CTA Button (Matches Prototype Exactly)
        (findViewById<Button>(R.id.btnHighlightOnTree) as? MaterialButton)?.let { mb ->
            mb.backgroundTintList = ColorStateList.valueOf(surfaceCol)
            mb.strokeColor = ColorStateList.valueOf(borderCol)
            mb.strokeWidth = (1f * density).toInt().coerceAtLeast(1)
            mb.cornerRadius = (10 * density).toInt()
            mb.setTextColor(primaryTextCol)
        }

        // 4. Open Bloodline Storybook Button
        (findViewById<Button>(R.id.btnRunBloodlineRadar) as? MaterialButton)?.let { mb ->
            mb.backgroundTintList = ColorStateList.valueOf(accentCol)
            mb.strokeWidth = 0
            mb.cornerRadius = (12 * density).toInt()
            mb.setTextColor(accentFg)
        }

        // 5. Storybook Prev / Next Footer Buttons
        (findViewById<Button>(R.id.btnStorybookPrev) as? MaterialButton)?.let { mb ->
            mb.backgroundTintList = ColorStateList.valueOf(surfaceCol)
            mb.strokeColor = ColorStateList.valueOf(borderCol)
            mb.strokeWidth = (1f * density).toInt().coerceAtLeast(1)
            mb.cornerRadius = (10 * density).toInt()
            mb.setTextColor(primaryTextCol)
        }
        (findViewById<Button>(R.id.btnStorybookNext) as? MaterialButton)?.let { mb ->
            mb.backgroundTintList = ColorStateList.valueOf(accentCol)
            mb.strokeWidth = 0
            mb.cornerRadius = (10 * density).toInt()
            mb.setTextColor(accentFg)
        }
        styleLegendDots()
        styleStorybookLegendDots()
    }

    private fun showSpotlightMemberSearchSheet(
        isPersonA: Boolean,
        spinnerA: Spinner,
        spinnerB: Spinner,
        autoTraceOnSelect: Boolean = false,
        customTitle: String? = null,
        onPersonSelectedOverride: ((Person) -> Unit)? = null
    ) {
        if (familyMembers.isEmpty()) {
            showMessage("No Members", "Family members are still loading or the tree is empty.")
            return
        }

        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val colorBg = ContextCompat.getColor(this, R.color.forest_bg)
        val colorCard = ContextCompat.getColor(this, R.color.forest_card)
        val colorBorder = ContextCompat.getColor(this, R.color.forest_card_border)
        val colorTextPrimary = ContextCompat.getColor(this, R.color.text_primary)
        val colorTextSecondary = ContextCompat.getColor(this, R.color.text_secondary)
        val colorTextHint = ContextCompat.getColor(this, R.color.text_hint)
        val colorAccent = ContextCompat.getColor(this, R.color.gold_accent)
        val colorPillBg = ContextCompat.getColor(this, R.color.primary_light)
        val colorPillStroke = ContextCompat.getColor(this, R.color.primary_light_stroke)
        val colorActivePillText = ContextCompat.getColor(this, R.color.btn_gold_text)

        val dialog = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(22))
            val bgDrawable = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    24 * density, 24 * density,
                    24 * density, 24 * density,
                    0f, 0f, 0f, 0f
                )
                setColor(colorBg)
                setStroke(dp(1), colorBorder)
            }
            background = bgDrawable
        }

        // Drag handle
        val handle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(12)
            }
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 4 * density
                setColor(colorBorder)
            }
        }
        root.addView(handle)

        // Header Row
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val personAName = familyMembers.getOrNull(spinnerA.selectedItemPosition)?.firstName?.takeIf { it.isNotBlank() }
        val tvSheetTitle = TextView(this).apply {
            text = when {
                !customTitle.isNullOrBlank() -> customTitle
                isPersonA -> "Select First Person (Person A)"
                autoTraceOnSelect && personAName != null -> "Trace Bloodline With $personAName — Select Person B"
                else -> "Select Second Person (Person B)"
            }
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(colorAccent)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnCloseSheet = TextView(this).apply {
            text = "✕"
            textSize = 15f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(colorTextSecondary)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { dialog.dismiss() }
        }
        headerRow.addView(tvSheetTitle)
        headerRow.addView(btnCloseSheet)
        root.addView(headerRow)

        // Search Box Row
        val searchBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(colorCard)
                setStroke((1.5f * density).toInt(), colorAccent)
            }
        }
        val ivSearchIcon = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_search_minimal)
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                rightMargin = dp(10)
            }
        }
        val etSearch = android.widget.EditText(this).apply {
            id = R.id.etSearch
            hint = "Type first name, last name, or birth year..."
            textSize = 14f
            setSingleLine(true)
            background = null
            setTextColor(colorTextPrimary)
            setHintTextColor(colorTextHint)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClearQuery = TextView(this).apply {
            text = "✕"
            textSize = 13f
            visibility = View.GONE
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setTextColor(colorTextSecondary)
        }
        searchBox.addView(ivSearchIcon)
        searchBox.addView(etSearch)
        searchBox.addView(btnClearQuery)
        root.addView(searchBox)

        // Filter Pills Row
        val filterScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        filterScroll.addView(filterRow)
        root.addView(filterScroll)

        var activeFilter = "ALL"
        val filterOptions = listOf(
            "ALL" to "All (${familyMembers.size})",
            "LIVING" to "Living",
            "DECEASED" to "Deceased",
            "MALE" to "Male",
            "FEMALE" to "Female"
        )
        val pillViews = mutableMapOf<String, TextView>()

        // Result Count Subtitle
        val tvMatchCount = TextView(this).apply {
            textSize = 11f
            setTextColor(colorTextSecondary)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        root.addView(tvMatchCount)

        // Scrollable Member List
        val listScroll = android.widget.ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.48f).toInt()
            )
        }
        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        listScroll.addView(listContainer)
        root.addView(listScroll)

        fun styleFilterPills() {
            pillViews.forEach { (key, pill) ->
                val selected = key == activeFilter
                pill.background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 16 * density
                    if (selected) {
                        setColor(colorAccent)
                    } else {
                        setColor(colorCard)
                        setStroke(dp(1), colorBorder)
                    }
                }
                pill.setTextColor(if (selected) colorActivePillText else colorTextSecondary)
            }
        }

        fun renderMembers() {
            val query = etSearch.text?.toString().orEmpty()
            btnClearQuery.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
            val filtered = filterTraceMembers(familyMembers, query, activeFilter)
            tvMatchCount.text = "Showing ${filtered.size} of ${familyMembers.size} family members"
            listContainer.removeAllViews()

            if (filtered.isEmpty()) {
                val emptyTv = TextView(this).apply {
                    text = "No family members match \"${query.trim()}\"."
                    textSize = 13f
                    gravity = android.view.Gravity.CENTER
                    setPadding(dp(16), dp(28), dp(16), dp(28))
                    setTextColor(colorTextSecondary)
                }
                listContainer.addView(emptyTv)
                return
            }

            val currentOtherIndex = if (isPersonA) spinnerB.selectedItemPosition else spinnerA.selectedItemPosition
            val currentOtherId = familyMembers.getOrNull(currentOtherIndex)?.id

            filtered.forEach { person ->
                val isOtherSelected = person.id == currentOtherId
                val itemRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 12 * density
                        setColor(colorCard)
                        setStroke(dp(1), colorBorder)
                    }
                }

                // Initials Avatar
                val initials = listOfNotNull(
                    person.firstName.firstOrNull()?.uppercaseChar(),
                    person.lastName.firstOrNull()?.uppercaseChar()
                ).joinToString("").ifEmpty { "?" }

                val tvAvatar = TextView(this).apply {
                    textSize = 13f
                    gravity = android.view.Gravity.CENTER
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply {
                        rightMargin = dp(12)
                    }
                    styleGenderMedallion(this, person, 1.8f)
                }

                // Name + Meta Column
                val infoCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val tvName = TextView(this).apply {
                    text = person.standardDisplayName
                    textSize = 14f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(colorTextPrimary)
                }
                val birthPart = formatBirthYearProtected(person)
                val statusLabel = formatVitalStatusProtected(person)
                val otherNote = if (isOtherSelected) " • Currently Person ${if (isPersonA) "B" else "A"}" else ""
                val tvMeta = TextView(this).apply {
                    text = "${person.gender.ifBlank { "Member" }} • $birthPart • $statusLabel$otherNote"
                    textSize = 11.5f
                    setTextColor(colorTextSecondary)
                }
                infoCol.addView(tvName)
                infoCol.addView(tvMeta)

                // Select Pill
                val tvSelect = TextView(this).apply {
                    text = "Select ›"
                    textSize = 11.5f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                    setTextColor(colorAccent)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 10 * density
                        setColor(colorPillBg)
                        setStroke(dp(1), colorPillStroke)
                    }
                }

                itemRow.addView(tvAvatar)
                itemRow.addView(infoCol)
                itemRow.addView(tvSelect)

                itemRow.setOnClickListener {
                    if (onPersonSelectedOverride != null) {
                        onPersonSelectedOverride.invoke(person)
                        dialog.dismiss()
                        return@setOnClickListener
                    }
                    val targetIdx = familyMembers.indexOfFirst { it.id == person.id }
                    if (targetIdx >= 0) {
                        if (isPersonA) {
                            spinnerA.setSelection(targetIdx)
                            lastPersonAId = person.id
                        } else {
                            spinnerB.setSelection(targetIdx)
                            lastPersonBId = person.id
                        }
                        updatePickerSummaryViews()
                    }
                    dialog.dismiss()
                    if (autoTraceOnSelect && targetIdx >= 0 && spinnerA.selectedItemPosition != spinnerB.selectedItemPosition) {
                        spinnerB.post {
                            findViewById<Button>(R.id.btnTrace)?.performClick()
                        }
                    }
                }

                listContainer.addView(itemRow)
            }
        }

        filterOptions.forEach { (key, label) ->
            val pill = TextView(this).apply {
                text = label
                textSize = 11.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(8) }
                setOnClickListener {
                    activeFilter = key
                    styleFilterPills()
                    renderMembers()
                }
            }
            pillViews[key] = pill
            filterRow.addView(pill)
        }

        btnClearQuery.setOnClickListener {
            etSearch.setText("")
        }

        etSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderMembers()
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        styleFilterPills()
        renderMembers()

        dialog.setContentView(root)
        dialog.show()
        etSearch.requestFocus()
    }

    private fun setupTraceDegreeScale() {
        val titles = arrayOf(
            "Direct Line & Full Siblings",
            "Grandparents, Aunts & Uncles",
            "First Cousins (Pinsan Buo)",
            "Extended Bloodline",
            "Family by Marriage"
        )
        val badges = arrayOf(
            "1st-2nd Deg · 50%",
            "2nd-3rd Deg · 25%",
            "4th Deg · 12.5%",
            "5th+ Deg · 6.25%",
            "Affinity · 0%"
        )
        val rules = arrayOf(
            "Parents, children, and full siblings share half your blood—closest protected family circle.",
            "One generation outward or sideways—within the Philippine 4th-degree boundary.",
            "The exact Philippine legal boundary: marriage between 1st cousins (4th degree) is prohibited under the Family Code.",
            "Extended side-branch cousins (2nd cousins and beyond) may marry, except direct ancestors/descendants who can never marry at any degree.",
            "Spouses, in-laws, step-family, and legal adoptive family (0% birth blood; direct in-law, step, and adoptive bars still apply)."
        )

        val containers = intArrayOf(
            R.id.traceDegPill50,
            R.id.traceDegPill25,
            R.id.traceDegPill125,
            R.id.traceDegPill625,
            R.id.traceDegPill0
        )
        val pTexts = intArrayOf(
            R.id.tvTraceDegP50,
            R.id.tvTraceDegP25,
            R.id.tvTraceDegP125,
            R.id.tvTraceDegP625,
            R.id.tvTraceDegP0
        )
        val lTexts = intArrayOf(
            R.id.tvTraceDegL50,
            R.id.tvTraceDegL25,
            R.id.tvTraceDegL125,
            R.id.tvTraceDegL625,
            R.id.tvTraceDegL0
        )

        val tvTitle = findViewById<TextView?>(R.id.tvTraceDegreeScaleTitle) ?: return
        val tvBadge = findViewById<TextView?>(R.id.tvTraceDegreeScaleBadge) ?: return
        val tvRule = findViewById<TextView?>(R.id.tvTraceDegreeScaleRule) ?: return

        val ink = ContextCompat.getColor(this, R.color.pillar_ink)
        val ink2 = ContextCompat.getColor(this, R.color.pillar_ink_2)
        val activeFg = ContextCompat.getColor(this, R.color.pillar_accent_fg)

        fun selectScale(activeIdx: Int) {
            tvTitle.text = titles[activeIdx]
            tvBadge.text = badges[activeIdx]
            tvRule.text = rules[activeIdx]
            for (i in containers.indices) {
                val isAct = (i == activeIdx)
                findViewById<View?>(containers[i])?.setBackgroundResource(
                    if (isAct) R.drawable.bg_pillar_deg_pill_active else R.drawable.bg_pillar_deg_pill
                )
                findViewById<TextView?>(pTexts[i])?.setTextColor(if (isAct) activeFg else ink)
                findViewById<TextView?>(lTexts[i])?.setTextColor(if (isAct) activeFg else ink2)
            }
        }

        containers.forEachIndexed { idx, viewId ->
            findViewById<View?>(viewId)?.setOnClickListener { selectScale(idx) }
        }
        selectScale(2)
    }

    companion object {
        /**
         * Resolves initial spinner indices `(idxA, idxB)` for `TraceActivity` when launched with
         * `preselectedPersonA` and/or `preselectedPersonB`, guaranteeing that `idxA != idxB` whenever
         * at least 2 family members exist in the tree.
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
                com.example.btproject2.engine.ChildLinkingEligibilityEngine.matchesSearchQuery(person, query)
            }
        }
    }
}