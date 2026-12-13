package com.example.btproject2.ui.activities

import com.example.btproject2.utils.KinTraceAlert
import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator

import androidx.appcompat.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.*
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import com.example.btproject2.R
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.engine.KinshipTitleHelper
import com.example.btproject2.engine.TreeGridLayoutEngine
import com.example.btproject2.engine.TreeOrthogonalLineRouter
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.AttachedDocument
import com.example.btproject2.models.Person
import com.example.btproject2.models.CustomTreeLayout
import com.example.btproject2.models.CustomNodePosition
import com.example.btproject2.models.CustomBusOffset
import com.example.btproject2.models.LayoutHistoryAction
import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.ConflictChoice
import com.example.btproject2.sync.InteractiveTreeSyncCoordinator
import com.example.btproject2.sync.SyncChangeType
import com.example.btproject2.sync.SyncConflictEvent
import com.example.btproject2.sync.SyncEventListener
import com.example.btproject2.sync.TreeSyncEvent
import com.example.btproject2.utils.CanvasCameraMath
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.setDarkAdapter
import com.example.btproject2.ui.dialogs.ActionRestrictedDialog
import com.example.btproject2.utils.ThemePreferences
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

class InteractiveTreeActivity : AppCompatActivity(), SyncEventListener {

    override val subscriberKey: String
        get() = "InteractiveTreeActivity@${System.identityHashCode(this)}"

    override val screenType: AffectedScreen
        get() = AffectedScreen.INTERACTIVE_TREE

    override val interestedTreeId: String?
        get() = treeId.ifBlank {
            com.example.btproject2.utils.TreePreferences.getActiveTreeId(this).ifBlank { null }
        }

    private val firestoreHelper = FirestoreHelper()
    private val centralFamilyService = com.example.btproject2.service.FamilyRelationshipService()
    private val authHelper = com.example.btproject2.firebase.AuthHelper()
    internal lateinit var treeView: FamilyTreeView

    private lateinit var layoutOrganizeModeBar: LinearLayout
    private lateinit var btnUndoLayout: TextView
    private lateinit var btnResetLayout: TextView
    private lateinit var btnDoneOrganize: TextView
    private var btnToggleOrganizeMode: View? = null

    private var treeId = ""

    private var isOwner: Boolean = true
    private var isEditor: Boolean = false
    private var isViewer: Boolean = false
    fun isViewerUser(): Boolean = isViewer
    private var currentTree: com.example.btproject2.models.FamilyTree? = null
    private var currentTreeName: String = "Family Tree"
    private var treePrivacy: com.example.btproject2.models.PrivacySettings = com.example.btproject2.models.PrivacySettings()
    private var tvInteractiveTreeRoleBadge: TextView? = null
    private var layoutInteractiveViewerBanner: View? = null
    private var btnConnectBranchesShortcut: View? = null

    internal var allPersonsList: List<Person> = emptyList()
    internal var currentMode = "MAIN" // "MAIN", "PEDIGREE", "TRACE_HIGHLIGHT"

    private var highlightPersonAId: String? = null
    private var highlightPersonBId: String? = null
    private var mrcaId: String? = null
    private var mrcaIds: Set<String> = emptySet()
    private var isAffinityTrace: Boolean = false
    private var highlightPathIds: Set<String> = emptySet()
    internal var focalPedigreePersonId: String? = null
    private var hasUserPickedFocalPerson: Boolean = false

    private lateinit var chipMainTree: TextView
    private lateinit var chipPedigree: TextView
    private lateinit var chipFanChart: TextView
    private lateinit var chipTraceHighlight: TextView
    private var explicitFocusMemberId: String? = null

    private lateinit var layoutTraceBanner: LinearLayout
    private lateinit var tvTraceBannerText: TextView
    private lateinit var btnCloseTraceHighlight: TextView

    private lateinit var layoutPedigreeFocalBar: LinearLayout
    private lateinit var tvFocalBarLabel: TextView
    private lateinit var spinnerPedigreeFocal: Spinner
    private lateinit var btnResetFocal: TextView

    private lateinit var layoutConflictBanner: LinearLayout
    private lateinit var tvConflictBannerText: TextView
    private lateinit var btnCloseConflictBanner: TextView

    private var isClanSpace: Boolean = false
    private var skipFirstResumeLoad: Boolean = true
    private var layoutMergedClanBanner: LinearLayout? = null
    private var tvMergedClanBanner: TextView? = null
    private var etTreeSearch: EditText? = null
    private var btnClearTreeSearch: TextView? = null
    private var cardSearchMatches: LinearLayout? = null
    private var layoutSearchMatches: LinearLayout? = null
    private var hsvGenElevator: HorizontalScrollView? = null
    private var layoutGenElevator: LinearLayout? = null
    private var chipFocusFold: TextView? = null
    private var chipExpandAllTree: TextView? = null
    private var isAllBranchesExpanded: Boolean = false

    private var layoutFloatingOmnibar: LinearLayout? = null
    private var scrollConnectedClansStrip: HorizontalScrollView? = null
    private var layoutConnectedClansStrip: LinearLayout? = null
    private var lastConnectedClans: List<TreeGridLayoutEngine.ConnectedClanSummary> = emptyList()
    private var btnFocalPickerChip: TextView? = null
    private var layoutZoomStack: LinearLayout? = null
    private var floatingMagneticTreeLegend: com.example.btproject2.ui.views.FloatingMagneticLegendRailView? = null
    private var baseZoomStackBottomDp: Int = 86
    private var activeZoomDodgeMode = com.example.btproject2.ui.views.FloatingLegendDockCalculator.ZoomDodgeMode.NONE
    private var viewSheetBackdrop: View? = null
    private var layoutDockPopoverContainer: LinearLayout? = null
    private var layoutBloodlineLensBar: LinearLayout? = null
    private var layoutGenTray: LinearLayout? = null
    private var layoutFoldTray: LinearLayout? = null
    private var layoutBottomIslandDock: LinearLayout? = null
    private var btnDockLens: View? = null
    private var ivDockLens: ImageView? = null
    private var tvDockLens: TextView? = null
    private var viewDockLensDot: View? = null
    private var btnDockGen: View? = null
    private var ivDockGen: ImageView? = null
    private var tvDockGen: TextView? = null
    private var btnDockFold: View? = null
    private var ivDockFold: ImageView? = null
    private var tvDockFold: TextView? = null
    private var ivDockOrganize: ImageView? = null
    private var tvDockOrganize: TextView? = null
    private var btnCloseFocalSheet: TextView? = null
    private var etFocalSearch: EditText? = null
    private var layoutFocalMemberList: LinearLayout? = null
    private var activeDockTray: String? = null
    private var activeBloodlineLens: String = "ALL"
    private var showBirthOrderChips: Boolean = false
    private var pendingInitialBloodlineLens: String? = null
    private var lastGenLabels: Map<Int, String> = emptyMap()
    private var lastActiveGenRow: Int = 0

    private var activeProfilePersonId: String? = null
    private var activeProfileDialog: AlertDialog? = null

    private val photoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val targetPersonId = activeProfilePersonId
        if (uri != null && !targetPersonId.isNullOrEmpty()) {
            Thread {
                val result = DocumentHelper.saveImageToInternal(applicationContext, uri, targetPersonId)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (result != null) {
                        val (filePath, base64) = result
                        firestoreHelper.updatePersonPhoto(
                            targetPersonId,
                            base64,
                            filePath,
                            onSuccess = {
                                val updatedList = allPersonsList.map { p ->
                                    if (p.id == targetPersonId) p.copy(photoBase64 = base64, photoUri = filePath) else p
                                }
                                allPersonsList = updatedList
                                if (::treeView.isInitialized) {
                                    treeView.evictAvatar(targetPersonId)
                                    treeView.setPersons(updatedList)
                                }
                                KinTraceAlert.show(this, "Profile photo updated")
                                if (activeProfilePersonId == null) {
                                    activeProfilePersonId = targetPersonId
                                }
                                showMemberProfileDialog(targetPersonId)
                            },
                            onFailure = {
                                KinTraceAlert.show(this, "Failed to update photo: ${it.message}")
                            }
                        )
                    }
                }
            }.start()
        }
    }

    private val reconciledConsangTreeIds = mutableSetOf<String>()

    private val documentPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val targetPersonId = activeProfilePersonId
        if (uri != null && !targetPersonId.isNullOrEmpty()) {
            Thread {
                val doc = DocumentHelper.saveDocumentToInternal(applicationContext, uri, targetPersonId)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (doc != null) {
                        firestoreHelper.attachDocument(
                            targetPersonId,
                            doc,
                            onSuccess = {
                                KinTraceAlert.show(this, "Document attached successfully")
                                if (activeProfilePersonId == null) {
                                    activeProfilePersonId = targetPersonId
                                }
                                showMemberProfileDialog(targetPersonId)
                            },
                            onFailure = {
                                KinTraceAlert.show(this, "Failed to attach document: ${it.message}")
                            }
                        )
                    } else {
                        KinTraceAlert.show(this, "Could not read the selected document file.")
                    }
                }
            }.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_interactive_tree)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)
        isClanSpace = intent.getBooleanExtra("IS_CLAN_SPACE", false)

        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }

        findViewById<TextView>(R.id.btnQuickAssistInteractiveTree)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.CANVAS
            )
        }

        btnConnectBranchesShortcut = findViewById(R.id.btnConnectBranchesShortcut)
        btnConnectBranchesShortcut?.setOnClickListener {
            val activeTreeId = treeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this@InteractiveTreeActivity) }
            val intent = Intent(this, MergeBranchesActivity::class.java).apply {
                putExtra("TREE_ID", activeTreeId)
                putExtra("treeId", activeTreeId)
            }
            startActivity(intent)
        }
        tvInteractiveTreeRoleBadge = findViewById(R.id.tvInteractiveTreeRoleBadge)
        layoutInteractiveViewerBanner = findViewById(R.id.layoutInteractiveViewerBanner)
        loadRoleAndApplyPermissions(treeId)

        findViewById<TextView>(R.id.btnExportTreeShortcut)?.setOnClickListener {
            val intent = Intent(this, ExportTreeActivity::class.java).apply {
                val activeTreeId = treeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this@InteractiveTreeActivity) }
                putExtra("TREE_ID", activeTreeId)
                putExtra("treeId", activeTreeId)
            }
            startActivity(intent)
        }

        findViewById<TextView>(R.id.btnInteractiveLegend)?.setOnClickListener {
            showTreeLegendDialog()
        }
        findViewById<com.example.btproject2.ui.views.AlwaysVisibleLegendBarView>(R.id.alwaysVisibleTreeLegendBar)?.onOpenFullLegend = {
            showTreeLegendDialog()
        }
        floatingMagneticTreeLegend = findViewById<com.example.btproject2.ui.views.FloatingMagneticLegendRailView>(R.id.floatingMagneticTreeLegend)?.apply {
            onOpenClassicGuide = { showTreeLegendDialog() }
            onZoomDodgeChanged = { dodge ->
                activeZoomDodgeMode = dodge
                applyZoomStackDodge()
            }
        }

        findViewById<TextView>(R.id.btnAuditTree)?.setOnClickListener {
            val intent = Intent(this, TreeAuditActivity::class.java).apply {
                putExtra("TREE_ID", treeId)
                putExtra("treeId", treeId)
            }
            startActivity(intent)
        }

        findViewById<TextView>(R.id.btnInteractiveToolsMenu)?.setOnClickListener { anchorView ->
            val currentShowTitles = if (::treeView.isInitialized) {
                treeView.showKinshipLabels
            } else {
                getSharedPreferences("kintrace_tree_ui_prefs", MODE_PRIVATE)
                    .getBoolean("show_node_kinship_labels", true)
            }
            com.example.btproject2.ui.dialogs.TreeToolsPopoverHelper.show(
                context = this,
                anchor = anchorView,
                showConnect = isOwner,
                showAudit = true,
                showOrganize = !isViewer,
                showKinshipTitlesToggle = true,
                kinshipTitlesEnabled = currentShowTitles,
                onConnect = { btnConnectBranchesShortcut?.performClick() },
                onAudit = { findViewById<TextView>(R.id.btnAuditTree)?.performClick() },
                onExport = { findViewById<TextView>(R.id.btnExportTreeShortcut)?.performClick() },
                onLegend = { findViewById<TextView>(R.id.btnInteractiveLegend)?.performClick() },
                onOrganize = { setOrganizeMode(true) },
                onToggleKinshipTitles = {
                    val next = !currentShowTitles
                    getSharedPreferences("kintrace_tree_ui_prefs", MODE_PRIVATE)
                        .edit()
                        .putBoolean("show_node_kinship_labels", next)
                        .apply()
                    if (::treeView.isInitialized) {
                        treeView.setShowKinshipLabels(next)
                    }
                    KinTraceAlert.show(
                        this,
                        if (next) "Relationship titles shown on tree nodes" else "Relationship titles hidden on tree nodes"
                    )
                }
            )
        }

        chipMainTree = findViewById(R.id.chipMainTree)
        chipPedigree = findViewById(R.id.chipPedigree)
        chipFanChart = findViewById(R.id.chipFanChart)
        chipTraceHighlight = findViewById(R.id.chipTraceHighlight)

        val chipLensAll = findViewById<TextView?>(R.id.chipLensAll)
        val chipLensPureBlood = findViewById<TextView?>(R.id.chipLensPureBlood)
        val chipLensPaternal = findViewById<TextView?>(R.id.chipLensPaternal)
        val chipLensMaternal = findViewById<TextView?>(R.id.chipLensMaternal)
        val chipLens4thDegree = findViewById<TextView?>(R.id.chipLens4thDegree)

        fun applyLensUI(lens: String) {
            activeBloodlineLens = lens
            updateLensChipSelectionUI(lens)
            val lensResult = if (::treeView.isInitialized) {
                treeView.setBloodlineLens(lens)
            } else {
                null
            }
            updateDockVisuals()
            closeAllOverlays()
            if (lensResult != null) {
                when {
                    lens == "PATERNAL" && lensResult.matchingRelativeCount == 0 && lensResult.focalName.isNotBlank() -> {
                        KinTraceAlert.show(
                            this,
                            "No father-side relatives recorded for ${lensResult.focalName} yet"
                        )
                    }
                    lens == "MATERNAL" && lensResult.matchingRelativeCount == 0 && lensResult.focalName.isNotBlank() -> {
                        KinTraceAlert.show(
                            this,
                            "No mother-side relatives recorded for ${lensResult.focalName} yet"
                        )
                    }
                    lensResult.autoExpandedHiddenBranch -> {
                        val sideWord = when (lens) {
                            "MATERNAL" -> "maternal"
                            "PATERNAL" -> "paternal"
                            else -> "bloodline"
                        }
                        KinTraceAlert.show(
                            this,
                            "Opened $sideWord branch (${lensResult.matchingRelativeCount} relatives)"
                        )
                    }
                }
            }
        }
        chipLensAll?.setOnClickListener { applyLensUI("ALL") }
        chipLensPureBlood?.setOnClickListener { applyLensUI("PURE_BLOOD") }
        chipLensPaternal?.setOnClickListener { applyLensUI("PATERNAL") }
        chipLensMaternal?.setOnClickListener { applyLensUI("MATERNAL") }
        chipLens4thDegree?.setOnClickListener { applyLensUI("FOURTH_DEGREE") }
        findViewById<TextView?>(R.id.chipLensBirthOrder)?.setOnClickListener {
            showBirthOrderChips = !showBirthOrderChips
            if (::treeView.isInitialized) {
                treeView.setShowBirthOrderChips(showBirthOrderChips)
            }
            updateLensChipSelectionUI(activeBloodlineLens)
            updateDockVisuals()
            closeAllOverlays()
            KinTraceAlert.show(
                this,
                if (showBirthOrderChips) "Birth Order chips shown on tree" else "Birth Order chips hidden"
            )
        }

        layoutTraceBanner = findViewById(R.id.layoutTraceBanner)
        tvTraceBannerText = findViewById(R.id.tvTraceBannerText)
        btnCloseTraceHighlight = findViewById(R.id.btnCloseTraceHighlight)

        layoutPedigreeFocalBar = findViewById(R.id.layoutPedigreeFocalBar)
        tvFocalBarLabel = findViewById(R.id.tvFocalBarLabel)
        spinnerPedigreeFocal = findViewById(R.id.spinnerPedigreeFocal)
        btnResetFocal = findViewById(R.id.btnResetFocal)
        btnCloseFocalSheet = findViewById(R.id.btnCloseFocalSheet)
        etFocalSearch = findViewById(R.id.etFocalSearch)
        layoutFocalMemberList = findViewById(R.id.layoutFocalMemberList)
        btnResetFocal.setOnClickListener {
            val defaultFocal = if (currentMode == "PEDIGREE") {
                findBestPedigreeFocalMember(allPersonsList) ?: findBestMainTreeFocalMember(allPersonsList)
            } else {
                findBestMainTreeFocalMember(allPersonsList)
            }
            if (defaultFocal != null) {
                focalPedigreePersonId = defaultFocal.id
                val idx = allPersonsList.indexOfFirst { it.id == defaultFocal.id }
                if (idx >= 0) spinnerPedigreeFocal.setSelection(idx)
                treeView.setMode(
                    mode = currentMode,
                    highlightIds = highlightPathIds,
                    mrcaId = mrcaId,
                    focalPedigreeId = focalPedigreePersonId,
                    personAId = highlightPersonAId,
                    personBId = highlightPersonBId,
                    mrcaIds = mrcaIds,
                    isAffinityTrace = isAffinityTrace
                )
                treeView.post {
                    treeView.centerOnPerson(defaultFocal.id, animate = true)
                }
                updateFocalChipUI()
                updateFocalResetButton()
                closeAllOverlays()
                KinTraceAlert.show(this, "Perspective reset to ${defaultFocal.firstName}")
            }
        }

        layoutConflictBanner = findViewById(R.id.layoutConflictBanner)
        tvConflictBannerText = findViewById(R.id.tvConflictBannerText)
        btnCloseConflictBanner = findViewById(R.id.btnCloseConflictBanner)
        btnCloseConflictBanner.setOnClickListener {
            layoutConflictBanner.visibility = View.GONE
        }

        highlightPersonAId = intent.getStringExtra("highlightPersonAId")
        highlightPersonBId = intent.getStringExtra("highlightPersonBId")
        mrcaId = intent.getStringExtra("mrcaId")
        val mrcaList = intent.getStringArrayListExtra("mrcaIds")
        mrcaIds = buildSet {
            mrcaId?.takeIf { it.isNotBlank() }?.let { add(it) }
            mrcaList?.forEach { if (it.isNotBlank()) add(it) }
        }
        isAffinityTrace = intent.getBooleanExtra("isAffinityTrace", false)
        val pathList = intent.getStringArrayListExtra("highlightPathIds")
        if (pathList != null && pathList.isNotEmpty()) {
            highlightPathIds = pathList.toSet()
        }
        focalPedigreePersonId = intent.getStringExtra("focalPedigreePersonId")
        val focusMemberId = intent.getStringExtra("FOCUS_MEMBER_ID")
        if (!focusMemberId.isNullOrBlank()) {
            explicitFocusMemberId = focusMemberId
            highlightPersonAId = focusMemberId
            focalPedigreePersonId = focusMemberId
        }
        val requestedMode = intent.getStringExtra("viewMode")
        pendingInitialBloodlineLens = intent.getStringExtra("BLOODLINE_LENS")

        val container = findViewById<FrameLayout>(R.id.treeContainer)

        treeView = FamilyTreeView(
            context = this,
            onOpenPerson = { personId ->
                val activeSpotlight = com.example.btproject2.utils.KinTraceSpotlightManager.getActiveSpotlightView()
                if (activeSpotlight != null && activeSpotlight.getCurrentStepIndex() == 0) {
                    tutorialSelectedPersonId = personId
                    val nodeBounds = treeView.getNodeScreenBounds(personId)
                    if (nodeBounds != null) {
                        val density = resources.displayMetrics.density
                        val paddedRect = RectF(
                            nodeBounds.left - 6f * density,
                            nodeBounds.top - 6f * density,
                            nodeBounds.right + 6f * density,
                            nodeBounds.bottom + 6f * density
                        )
                        val cornerRadius = 16f * density
                        activeSpotlight.morphToTargetRect(paddedRect, cornerRadius, durationMs = 380L) {
                            window.decorView.postDelayed({
                                showMemberProfileDialog(personId)
                                activeSpotlight.nextStep()
                            }, 200L)
                        }
                    } else {
                        showMemberProfileDialog(personId)
                        activeSpotlight.nextStep()
                    }
                } else {
                    showMemberProfileDialog(personId)
                    if (activeSpotlight != null) {
                        activeSpotlight.nextStep()
                    }
                }
            },
            onAddChild = { parentId ->
                if (isViewer) {
                    ActionRestrictedDialog.newInstance(
                        treeId = treeId,
                        treeName = currentTreeName,
                        actionAttempted = "Add Child"
                    ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
                } else {
                    promptAddChildChoices(parentId)
                }
            },
            onAddFirst = {
                if (isViewer) {
                    ActionRestrictedDialog.newInstance(
                        treeId = treeId,
                        treeName = currentTreeName,
                        actionAttempted = "Add Member"
                    ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
                } else {
                    val intent = Intent(this, AddMemberActivity::class.java).apply {
                        putExtra("TREE_ID", treeId)
                    }
                    startActivity(intent)
                }
            },
            onAddAncestor = { childId, isFather ->
                if (isViewer) {
                    ActionRestrictedDialog.newInstance(
                        treeId = treeId,
                        treeName = currentTreeName,
                        actionAttempted = "Add Ancestor"
                    ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
                } else {
                    val child = allPersonsList.find { it.id == childId }
                    if (child != null) {
                        val existingParents = com.example.btproject2.engine.FamilyLinkValidator.getExistingParentsInfo(child, allPersonsList)
                        val hasSlotFilled = if (isFather) existingParents.father != null else existingParents.mother != null
                        val childName = "${child.firstName} ${child.lastName}".trim()
                        if (existingParents.hasTwoParents || hasSlotFilled) {
                            val existingMsg = if (existingParents.hasTwoParents) {
                                "$childName already has both biological parents recorded: ${existingParents.fatherName} and ${existingParents.motherName}.\n\nWould you like to link or manage Legal Adoptive Parent(s) under RA 11642? Recorded birth parents and bloodline % stay untouched."
                            } else {
                                val role = if (isFather) "father" else "mother"
                                val existingName = if (isFather) existingParents.fatherName else existingParents.motherName
                                "$childName already has a biological $role recorded ($existingName).\n\nWould you like to link or manage Legal Adoptive Parent(s) under RA 11642 instead?"
                            }
                            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                                .setTitle("Biological Parent Slot Filled")
                                .setMessage(existingMsg)
                                .setPositiveButton("Link / Manage Adoptive Parent(s)") { _, _ ->
                                    com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.openLinkAdoptiveParentForChildSheet(
                                        activity = this,
                                        child = child,
                                        allMembers = allPersonsList,
                                        treeId = treeId,
                                        preferMotherSlot = null,
                                        firestoreHelper = firestoreHelper
                                    ) { loadTree(refreshProfile = false) }
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                            return@FamilyTreeView
                        }

                        val bioRoleLabel = if (isFather) "Father" else "Mother"
                        val choices = arrayOf(
                            "1. Add Biological $bioRoleLabel\n   (Biological parentage only · zero adoptive clutter)",
                            "2. Link / Manage Legal Adoptive Parent(s) (RA 11642)\n   (Select an uncle/aunt, relative, or step-parent in this tree)"
                        )
                        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                            .setTitle("Add Parent for $childName")
                            .setItems(choices) { _, which ->
                                when (which) {
                                    0 -> {
                                        val intent = Intent(this, AddMemberActivity::class.java).apply {
                                            putExtra("TREE_ID", treeId)
                                            putExtra("presetChildId", childId)
                                            putExtra("presetGender", if (isFather) "Male" else "Female")
                                            putExtra(
                                                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.EXTRA_CHILD_MODE,
                                                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
                                            )
                                        }
                                        startActivity(intent)
                                    }
                                    1 -> {
                                        com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.openLinkAdoptiveParentForChildSheet(
                                            activity = this,
                                            child = child,
                                            allMembers = allPersonsList,
                                            treeId = treeId,
                                            preferMotherSlot = null,
                                            firestoreHelper = firestoreHelper
                                        ) { loadTree(refreshProfile = false) }
                                    }
                                }
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                        return@FamilyTreeView
                    }
                    val intent = Intent(this, AddMemberActivity::class.java).apply {
                        putExtra("TREE_ID", treeId)
                        putExtra("presetChildId", childId)
                        putExtra("presetGender", if (isFather) "Male" else "Female")
                        putExtra(
                            com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.EXTRA_CHILD_MODE,
                            com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
                        )
                    }
                    startActivity(intent)
                }
            }
    )

        container.addView(
            treeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        treeView.setMergedClanSpaceMode(isClanSpace)

        findViewById<View>(R.id.btnZoomIn)?.setOnClickListener { treeView.zoomIn() }
        findViewById<View>(R.id.btnZoomOut)?.setOnClickListener { treeView.zoomOut() }
        findViewById<View>(R.id.btnResetView)?.setOnClickListener { treeView.resetView() }

        layoutOrganizeModeBar = findViewById(R.id.layoutOrganizeModeBar)
        btnUndoLayout = findViewById(R.id.btnUndoLayout)
        btnResetLayout = findViewById(R.id.btnResetLayout)
        btnDoneOrganize = findViewById(R.id.btnDoneOrganize)
        btnToggleOrganizeMode = findViewById(R.id.btnToggleOrganizeMode)

        btnToggleOrganizeMode?.setOnClickListener {
            closeAllOverlays()
            setOrganizeMode(!treeView.isOrganizeMode)
        }

        btnUndoLayout.setOnClickListener {
            treeView.undoLastAction()
        }

        btnResetLayout.setOnClickListener {
            treeView.resetCustomLayout()
            val effectiveTreeId = treeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this) }
            firestoreHelper.saveCustomTreeLayout(treeView.exportCustomLayout(effectiveTreeId))
        }

        btnDoneOrganize.setOnClickListener {
            setOrganizeMode(false)
            val effectiveTreeId = treeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this) }
            val layout = treeView.exportCustomLayout(effectiveTreeId)
            firestoreHelper.saveCustomTreeLayout(layout, onSuccess = {
                KinTraceAlert.show(this, "Tree layout saved!")
            })
        }

        treeView.onUndoStackChanged = { count ->
            btnUndoLayout.text = "↩ Undo ($count)"
            btnUndoLayout.isEnabled = count > 0
            btnUndoLayout.alpha = if (count > 0) 1f else 0.4f
        }

        treeView.onOpenFormerSpousePicker = { wing ->
            showFormerSpouseQuickJumpDialog(wing)
        }
        treeView.onOpenExtraCoParentPicker = { wing ->
            showExtraCoParentQuickJumpDialog(wing)
        }

        layoutMergedClanBanner = findViewById(R.id.layoutMergedClanBanner)
        tvMergedClanBanner = findViewById(R.id.tvMergedClanBanner)
        layoutFloatingOmnibar = findViewById(R.id.layoutFloatingOmnibar)
        scrollConnectedClansStrip = findViewById(R.id.scrollConnectedClansStrip)
        layoutConnectedClansStrip = findViewById(R.id.layoutConnectedClansStrip)
        btnFocalPickerChip = findViewById(R.id.btnFocalPickerChip)
        layoutZoomStack = findViewById(R.id.layoutZoomStack)
        viewSheetBackdrop = findViewById(R.id.viewSheetBackdrop)
        layoutDockPopoverContainer = findViewById(R.id.layoutDockPopoverContainer)
        layoutBloodlineLensBar = findViewById(R.id.layoutBloodlineLensBar)
        layoutGenTray = findViewById(R.id.layoutGenTray)
        layoutFoldTray = findViewById(R.id.layoutFoldTray)
        layoutBottomIslandDock = findViewById(R.id.layoutBottomIslandDock)
        btnDockLens = findViewById(R.id.btnDockLens)
        ivDockLens = findViewById(R.id.ivDockLens)
        tvDockLens = findViewById(R.id.tvDockLens)
        viewDockLensDot = findViewById(R.id.viewDockLensDot)
        btnDockGen = findViewById(R.id.btnDockGen)
        ivDockGen = findViewById(R.id.ivDockGen)
        tvDockGen = findViewById(R.id.tvDockGen)
        btnDockFold = findViewById(R.id.btnDockFold)
        ivDockFold = findViewById(R.id.ivDockFold)
        tvDockFold = findViewById(R.id.tvDockFold)
        ivDockOrganize = findViewById(R.id.ivDockOrganize)
        tvDockOrganize = findViewById(R.id.tvDockOrganize)

        etTreeSearch = findViewById(R.id.etTreeSearch)
        btnClearTreeSearch = findViewById(R.id.btnClearTreeSearch)
        cardSearchMatches = findViewById(R.id.cardSearchMatches)
        layoutSearchMatches = findViewById(R.id.layoutSearchMatches)
        hsvGenElevator = findViewById(R.id.hsvGenElevator)
        layoutGenElevator = findViewById(R.id.layoutGenElevator)
        chipFocusFold = findViewById(R.id.chipFocusFold)
        chipExpandAllTree = findViewById(R.id.chipExpandAllTree)

        setupTreeNavigationControls()
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val focalOpen = ::layoutPedigreeFocalBar.isInitialized && layoutPedigreeFocalBar.visibility == View.VISIBLE
                if (activeDockTray != null || focalOpen) {
                    closeAllOverlays()
                } else if (::treeView.isInitialized && treeView.isOrganizeMode) {
                    setOrganizeMode(false)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
        updateDockVisuals()
        updateFocalChipUI()


        chipMainTree.setOnClickListener { setMode("MAIN") }
        chipPedigree.setOnClickListener { setMode("PEDIGREE") }
        chipFanChart.setOnClickListener {
            com.example.btproject2.utils.KinTraceSpotlightManager.dismissActiveOverlay()
            com.example.btproject2.utils.KinTraceSpotlightManager.cancelPendingTutorials()
            val focusTarget = activeProfilePersonId ?: focalPedigreePersonId
            val fanIntent = Intent(this, FamilyTreeActivity::class.java).apply {
                putExtra("TREE_ID", treeId)
                putExtra("treeId", treeId)
                putExtra("OPEN_TAB", "FAN_CHART")
                focusTarget?.takeIf { it.isNotBlank() }?.let {
                    putExtra("FOCUS_MEMBER_ID", it)
                }
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(fanIntent)
        }
        chipTraceHighlight.setOnClickListener { setMode("TRACE_HIGHLIGHT") }

        btnCloseTraceHighlight.setOnClickListener {
            setMode("MAIN")
        }

        findViewById<View>(R.id.btnOpenTraceReportFromBanner)?.setOnClickListener {
            val aId = highlightPersonAId
            val bId = highlightPersonBId
            if (!aId.isNullOrBlank() && !bId.isNullOrBlank()) {
                val intent = Intent(this, RelationshipReportActivity::class.java).apply {
                    putExtra("personAId", aId)
                    putExtra("personBId", bId)
                    putExtra("treeId", treeId)
                    putExtra("TREE_ID", treeId)
                }
                startActivity(intent)
            }
        }

        currentMode = when {
            requestedMode != null -> requestedMode
            highlightPathIds.isNotEmpty() || !mrcaId.isNullOrEmpty() -> "TRACE_HIGHLIGHT"
            !focalPedigreePersonId.isNullOrEmpty() -> "PEDIGREE"
            else -> "MAIN"
        }

        if (highlightPathIds.isNotEmpty() || !mrcaId.isNullOrEmpty()) {
            chipTraceHighlight.visibility = View.VISIBLE
        }

        loadTree()
    }

    override fun onResume() {
        super.onResume()
        com.example.btproject2.utils.MemberDeleteUndoHelper.consumePendingUndoIfAny(
            activity = this,
            firestoreHelper = firestoreHelper,
            onRestored = {
                loadTree(refreshProfile = true)
            }
        )
        if (::treeView.isInitialized) {
            treeView.updateThemeColors()
        }
        floatingMagneticTreeLegend?.refreshTheme()
        updateDockVisuals()
        updateFocalChipUI()
        if (skipFirstResumeLoad) {
            skipFirstResumeLoad = false
        } else {
            loadTree()
        }

        com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialIfNotSeen(
            this,
            com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.INTERACTIVE_TREE,
            treeId = treeId,
            dialogProvider = { activeProfileDialog }
        )
    }

    private val accessGuard = com.example.btproject2.sync.ActiveTreeAccessGuard()

    override fun onStart() {
        super.onStart()
        if (treeId.isBlank()) {
            treeId = com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)
        }
        CentralTreeSynchronizer.getInstance().startRealtimeListener(treeId)
        CentralTreeSynchronizer.getInstance().registerListener(this)
        accessGuard.attach(this, treeId) { recreate() }
    }

    override fun onStop() {
        accessGuard.detach()
        super.onStop()
        com.example.btproject2.utils.AudioTimeCapsuleEngine.stopAudio()
    }

    override fun onDestroy() {
        super.onDestroy()
        activeProfileDialog?.dismiss()
        activeProfileDialog = null
        activeProfilePersonId = null
        CentralTreeSynchronizer.getInstance().unregisterListener(this)
        val activePersonalTreeId = com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)
        if (activePersonalTreeId.isNotBlank() && activePersonalTreeId != treeId) {
            CentralTreeSynchronizer.getInstance().startRealtimeListener(activePersonalTreeId)
        }
        com.example.btproject2.utils.AudioTimeCapsuleEngine.releaseAll()
    }

    internal val syncCoordinator by lazy {
        InteractiveTreeSyncCoordinator(
            treeId = treeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this) },
            listenerKey = subscriberKey,
            allPersonsList = allPersonsList,
            focalPedigreePersonId = focalPedigreePersonId,
            onTreeLayoutChanged = {
                val effectiveTreeId = treeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this@InteractiveTreeActivity) }
                firestoreHelper.getCustomTreeLayout(effectiveTreeId, onSuccess = { layout ->
                    if (layout != null) {
                        treeView.applyCustomLayout(layout)
                    }
                })
            },
            onMemberAddedReveal = { newPersonId ->
                if (::treeView.isInitialized && currentMode == "MAIN") {
                    treeView.revealAndFocusNewMember(newPersonId)
                }
            },
            onTreeUpdated = { updatedList, requiresRelayout ->
                allPersonsList = updatedList
                if (highlightPersonAId?.let { id -> updatedList.none { it.id == id } } == true ||
                    highlightPersonBId?.let { id -> updatedList.none { it.id == id } } == true ||
                    mrcaId?.let { id -> updatedList.none { it.id == id } } == true) {
                    highlightPersonAId = null
                    highlightPersonBId = null
                    mrcaId = null
                    highlightPathIds = emptySet()
                    setMode("MAIN")
                }
                if (focalPedigreePersonId != null && updatedList.none { it.id == focalPedigreePersonId }) {
                    val replacementFocal: String? = if (currentMode == "PEDIGREE") {
                        findBestPedigreeFocalMember(updatedList)?.id
                    } else {
                        findBestMainTreeFocalMember(updatedList)?.id
                    }
                    focalPedigreePersonId = replacementFocal ?: updatedList.firstOrNull()?.id
                }
                if (::spinnerPedigreeFocal.isInitialized && requiresRelayout) refreshFocalSpinner()
                if (::treeView.isInitialized) {
                    treeView.setDataAndMode(
                        list = allPersonsList,
                        mode = currentMode,
                        highlightIds = highlightPathIds,
                        mrcaId = mrcaId,
                        focalPedigreeId = focalPedigreePersonId,
                        personAId = highlightPersonAId,
                        personBId = highlightPersonBId,
                        forceRefresh = requiresRelayout
                    )
                }
                if (currentMode == "TRACE_HIGHLIGHT" && ::layoutTraceBanner.isInitialized) {
                    updateTraceBannerText()
                }
                if (::layoutConflictBanner.isInitialized && requiresRelayout) {
                    checkForTreeConflicts(allPersonsList)
                }
            },
            onMemberEvictedFromAvatarCache = { id ->
                if (::treeView.isInitialized) treeView.evictAvatar(id)
            },
            onActiveProfileDismissed = { id ->
                if (activeProfilePersonId == id) {
                    val dialogToClose = activeProfileDialog
                    activeProfileDialog = null
                    activeProfilePersonId = null
                    dialogToClose?.setOnDismissListener(null)
                    dialogToClose?.dismiss()
                }
            },
            onActiveProfileRefreshed = { id ->
                if (activeProfilePersonId == id && activeProfileDialog?.isShowing == true) {
                    val dialogToClose = activeProfileDialog
                    activeProfileDialog = null
                    dialogToClose?.setOnDismissListener(null)
                    dialogToClose?.dismiss()
                    showMemberProfileDialog(id)
                }
            }
        )
    }

    override fun onConflictDetected(
        conflict: SyncConflictEvent,
        resolver: (ConflictChoice) -> Unit
    ) {
        syncCoordinator.onConflictDetected(conflict, resolver)
    }

    override fun onSyncEvent(event: TreeSyncEvent) {
        if (event.changeType == SyncChangeType.TREE_DELETED && (event.treeId == treeId || event.treeId == interestedTreeId)) {
            runOnUiThread {
                KinTraceAlert.show(this, "The displayed family tree was removed.")
                finish()
            }
            return
        }
        try {
            runOnUiThread {
                if (isSafeToUpdateUI) {
                    applySyncEvent(event)
                }
            }
        } catch (_: Throwable) {
            if (isSafeToUpdateUI) {
                applySyncEvent(event)
            }
        }
    }

    private val isSafeToUpdateUI: Boolean
        get() = try {
            !isFinishing && !isDestroyed
        } catch (_: Throwable) {
            true
        }

    /**
     * Authoritatively synchronizes InteractiveTreeActivity with a confirmed tree mutation.
     * Updates the in-memory member list, evicts stale avatar caches, re-layouts FamilyTreeView,
     * re-binds focal spinner and open profile modals, and re-scans tree conflicts.
     */
    fun applySyncEvent(event: TreeSyncEvent) {
        if (!isSafeToUpdateUI) return
        syncCoordinator.allPersonsList = allPersonsList
        syncCoordinator.focalPedigreePersonId = focalPedigreePersonId
        syncCoordinator.applySyncEvent(event)
    }

    
    private fun setOrganizeMode(enabled: Boolean) {
        if (isViewer && enabled) {
            KinTraceAlert.show(this, "View-only access cannot customize tree layout")
            return
        }
        if (currentMode == "PEDIGREE" && enabled) {
            KinTraceAlert.show(this, "Organize Mode is for Main Tree only")
            return
        }
        closeAllOverlays()
        treeView.isOrganizeMode = enabled
        findViewById<TextView>(R.id.tvOrganizeModeTitle)?.text =
            "Organize Grid · Drag medallions sideways within their generation row"
        btnToggleOrganizeMode?.isSelected = enabled
        updateDockVisuals()
        updateChromeForMode()
        if (enabled) {
            KinTraceAlert.canvas(this, "Organize Grid", "Drag medallions horizontally along generation rows")
            if (!isViewer) {
                com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialIfNotSeen(
                    activity = this,
                    feature = com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.ORGANIZE_MODE,
                    treeId = treeId
                )
            }
        } else {
            updateModeChips(currentMode)
            if (com.example.btproject2.utils.KinTraceSpotlightManager.getActiveFeatureKey() == com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.ORGANIZE_MODE) {
                com.example.btproject2.utils.KinTraceSpotlightManager.dismissActiveOverlay()
            }
        }
    }

    private fun updateLensChipSelectionUI(lens: String) {
        val activeText = androidx.core.content.ContextCompat.getColor(this, R.color.btn_gold_text)
        val inactiveText = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary)
        val map = listOf(
            findViewById<TextView?>(R.id.chipLensAll) to "ALL",
            findViewById<TextView?>(R.id.chipLensPureBlood) to "PURE_BLOOD",
            findViewById<TextView?>(R.id.chipLensPaternal) to "PATERNAL",
            findViewById<TextView?>(R.id.chipLensMaternal) to "MATERNAL",
            findViewById<TextView?>(R.id.chipLens4thDegree) to "FOURTH_DEGREE"
        )
        for ((chip, key) in map) {
            val active = (lens == key)
            chip?.setBackgroundResource(if (active) R.drawable.badge_pill_gold else R.drawable.badge_pill_dark)
            chip?.setTextColor(if (active) activeText else inactiveText)
        }
        findViewById<TextView?>(R.id.chipLensBirthOrder)?.let { boChip ->
            boChip.setBackgroundResource(if (showBirthOrderChips) R.drawable.badge_pill_gold else R.drawable.badge_pill_dark)
            boChip.setTextColor(if (showBirthOrderChips) activeText else inactiveText)
        }
    }

    private fun closeAllOverlays() {
        activeDockTray = null
        layoutDockPopoverContainer?.visibility = View.GONE
        layoutBloodlineLensBar?.visibility = View.GONE
        layoutGenTray?.visibility = View.GONE
        layoutFoldTray?.visibility = View.GONE
        if (::layoutPedigreeFocalBar.isInitialized) {
            layoutPedigreeFocalBar.visibility = View.GONE
        }
        viewSheetBackdrop?.visibility = View.GONE
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        imm?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
        updateDockVisuals()
    }

    private fun toggleDockTray(tray: String) {
        if (treeView.isOrganizeMode) return
        cardSearchMatches?.visibility = View.GONE
        if (activeDockTray == tray) {
            closeAllOverlays()
            return
        }
        if (::layoutPedigreeFocalBar.isInitialized) {
            layoutPedigreeFocalBar.visibility = View.GONE
        }
        activeDockTray = tray
        layoutDockPopoverContainer?.visibility = View.VISIBLE
        layoutBloodlineLensBar?.visibility = if (tray == "LENS") View.VISIBLE else View.GONE
        layoutGenTray?.visibility = if (tray == "GEN") View.VISIBLE else View.GONE
        layoutFoldTray?.visibility = if (tray == "FOLD") View.VISIBLE else View.GONE
        viewSheetBackdrop?.visibility = View.VISIBLE
        if (tray == "GEN" && lastGenLabels.isNotEmpty()) {
            populateGenElevator(lastGenLabels, lastActiveGenRow)
        }
        updateDockVisuals()
    }

    private fun updateDockVisuals() {
        val activeAccent = androidx.core.content.ContextCompat.getColor(this, R.color.gold_accent)
        val inactiveColor = androidx.core.content.ContextCompat.getColor(this, R.color.dark_nav_inactive)

        tvDockLens?.text = when (activeBloodlineLens) {
            "PURE_BLOOD" -> "Pure Blood"
            "PATERNAL" -> "Paternal"
            "MATERNAL" -> "Maternal"
            "FOURTH_DEGREE" -> "≤4th Deg"
            else -> if (showBirthOrderChips) "Birth Order" else "Lens"
        }
        viewDockLensDot?.visibility = if (activeBloodlineLens != "ALL" || showBirthOrderChips) View.VISIBLE else View.GONE
        val lensActive = activeDockTray == "LENS" || activeBloodlineLens != "ALL" || showBirthOrderChips

        tvDockGen?.text = "Gen ${lastActiveGenRow + 1}"
        val genActive = activeDockTray == "GEN"

        tvDockFold?.text = if (isAllBranchesExpanded) "All Open" else "Fold"
        val foldActive = activeDockTray == "FOLD" || isAllBranchesExpanded

        val pillTabs = listOf(
            Triple(btnDockLens, ivDockLens, tvDockLens) to lensActive,
            Triple(btnDockGen, ivDockGen, tvDockGen) to genActive,
            Triple(btnDockFold, ivDockFold, tvDockFold) to foldActive
        )
        for ((triple, active) in pillTabs) {
            val (container, iv, tv) = triple
            container?.setBackgroundResource(if (active) R.drawable.bg_nav_tab_active_pill else android.R.color.transparent)
            val tint = if (active) activeAccent else inactiveColor
            tv?.setTextColor(tint)
            if (iv != null) {
                androidx.core.widget.ImageViewCompat.setImageTintList(
                    iv,
                    android.content.res.ColorStateList.valueOf(tint)
                )
            }
        }

        // Detached circular Heritage Crest Orb (Organize Grid) stays framed in gold
        btnToggleOrganizeMode?.setBackgroundResource(R.drawable.bg_nav_guide_crest)
        tvDockOrganize?.setTextColor(activeAccent)
        ivDockOrganize?.let { iv ->
            androidx.core.widget.ImageViewCompat.setImageTintList(
                iv,
                android.content.res.ColorStateList.valueOf(activeAccent)
            )
        }

        btnFocalPickerChip?.let { chip ->
            val primaryColor = androidx.core.content.ContextCompat.getColor(this, R.color.primary)
            chip.setTextColor(primaryColor)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
                chip,
                android.content.res.ColorStateList.valueOf(primaryColor)
            )
        }
    }

    private fun openFocalSheet() {
        if (treeView.isOrganizeMode) return
        cardSearchMatches?.visibility = View.GONE
        activeDockTray = null
        layoutDockPopoverContainer?.visibility = View.GONE
        layoutBloodlineLensBar?.visibility = View.GONE
        layoutGenTray?.visibility = View.GONE
        layoutFoldTray?.visibility = View.GONE

        tvFocalBarLabel.text = if (currentMode == "PEDIGREE") {
            "Pedigree Ancestors For"
        } else {
            "Measure Kinship Relative To"
        }
        etFocalSearch?.setText("")
        populateFocalSheetList("")
        layoutPedigreeFocalBar.visibility = View.VISIBLE
        viewSheetBackdrop?.visibility = View.VISIBLE
        updateFocalResetButton()
        updateDockVisuals()
    }

    private fun populateFocalSheetList(query: String) {
        val container = layoutFocalMemberList ?: return
        container.removeAllViews()
        val list = allPersonsList
        if (list.isEmpty()) return

        val roleForMask = if (isViewer) com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER else com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR
        val lower = query.trim().lowercase()
        val filtered = if (lower.isEmpty()) list else list.filter { p ->
            com.example.btproject2.utils.TreePrivacyPolicyEngine.matchesSafeSearchQuery(p, lower, treePrivacy, roleForMask)
        }

        val density = resources.displayMetrics.density
        val textPrimary = androidx.core.content.ContextCompat.getColor(this, R.color.text_primary)
        val textSecondary = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary)
        val accentColor = androidx.core.content.ContextCompat.getColor(this, R.color.gold_accent)

        if (filtered.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "No matching family member"
                textSize = 12f
                setTextColor(textSecondary)
                setPadding((12 * density).toInt(), (14 * density).toInt(), (12 * density).toInt(), (14 * density).toInt())
            }
            container.addView(emptyTv)
            return
        }

        val byId = list.associateBy { it.id }
        val genMap = GenerationHierarchyEngine.computeGenerations1Based(list)

        filtered.forEach { person ->
            val g = GenerationHierarchyEngine.getGeneration(genMap, person.id) ?: 1
            val depth = GenerationHierarchyEngine.computeUpwardAncestorDepth(person, byId, maxDepth = 30)
            val meta = when {
                depth > 0 -> "Gen $g · $depth° Ancestors"
                g == 1 -> "Gen 1 · Founder"
                else -> "Gen $g"
            }
            val selected = person.id == focalPedigreePersonId
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(if (selected) R.drawable.bg_dock_item_active else R.drawable.bg_forest_card)
                setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (6 * density).toInt()
                }
                isClickable = true
                isFocusable = true
            }
            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvName = TextView(this).apply {
                text = person.standardDisplayName.ifBlank { "${person.firstName} ${person.lastName}".trim() }
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(if (selected) accentColor else textPrimary)
            }
            val tvMeta = TextView(this).apply {
                text = meta
                textSize = 11f
                setTextColor(textSecondary)
            }
            infoCol.addView(tvName)
            infoCol.addView(tvMeta)
            row.addView(infoCol)

            if (selected) {
                val badge = TextView(this).apply {
                    text = "Active"
                    textSize = 10.5f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(accentColor)
                }
                row.addView(badge)
            }

            row.setOnClickListener {
                hasUserPickedFocalPerson = true
                focalPedigreePersonId = person.id
                val idx = allPersonsList.indexOfFirst { it.id == person.id }
                if (idx >= 0 && ::spinnerPedigreeFocal.isInitialized) {
                    spinnerPedigreeFocal.setSelection(idx)
                }
                treeView.setMode(
                    mode = currentMode,
                    highlightIds = highlightPathIds,
                    mrcaId = mrcaId,
                    focalPedigreeId = focalPedigreePersonId,
                    personAId = highlightPersonAId,
                    personBId = highlightPersonBId,
                    mrcaIds = mrcaIds,
                    isAffinityTrace = isAffinityTrace
                )
                treeView.post {
                    treeView.centerOnPerson(person.id, animate = true)
                }
                updateFocalChipUI()
                updateFocalResetButton()
                closeAllOverlays()
            }
            container.addView(row)
        }
    }

    private fun updateFocalChipUI() {
        val chip = btnFocalPickerChip ?: return
        val focalPerson = allPersonsList.find { it.id == focalPedigreePersonId }
            ?: allPersonsList.firstOrNull()
        val firstName = focalPerson?.firstName?.trim().orEmpty().ifBlank { "Focus" }
        chip.text = if (currentMode == "PEDIGREE") "Pedigree: $firstName" else firstName
    }

    private fun setZoomStackBottomMargin(dp: Int) {
        baseZoomStackBottomDp = dp
        applyZoomStackDodge()
    }

    private fun applyZoomStackDodge() {
        val stack = layoutZoomStack ?: return
        val lp = stack.layoutParams as? FrameLayout.LayoutParams ?: return
        val density = resources.displayMetrics.density
        val extraBottomDp = if (activeZoomDodgeMode == com.example.btproject2.ui.views.FloatingLegendDockCalculator.ZoomDodgeMode.DODGE_UP) 68 else 0
        val effectiveDp = (baseZoomStackBottomDp + extraBottomDp - 8).coerceAtLeast(4)
        val px = (effectiveDp * density).toInt()
        if (lp.bottomMargin != px) {
            lp.bottomMargin = px
            stack.layoutParams = lp
        }
        val targetTransX = if (activeZoomDodgeMode == com.example.btproject2.ui.views.FloatingLegendDockCalculator.ZoomDodgeMode.DODGE_LEFT) {
            -76f * density
        } else {
            0f
        }
        stack.animate().translationX(targetTransX).setDuration(200).start()
    }

    private fun updateChromeForMode() {
        val isOrg = ::treeView.isInitialized && treeView.isOrganizeMode
        if (isOrg) {
            layoutOrganizeModeBar.visibility = View.VISIBLE
            layoutFloatingOmnibar?.visibility = View.GONE
            scrollConnectedClansStrip?.visibility = View.GONE
            cardSearchMatches?.visibility = View.GONE
            layoutBottomIslandDock?.visibility = View.GONE
            layoutTraceBanner.visibility = View.GONE
            floatingMagneticTreeLegend?.visibility = View.GONE
            activeZoomDodgeMode = com.example.btproject2.ui.views.FloatingLegendDockCalculator.ZoomDodgeMode.NONE
            if (::layoutPedigreeFocalBar.isInitialized) layoutPedigreeFocalBar.visibility = View.GONE
            setZoomStackBottomMargin(20)
            return
        }

        layoutOrganizeModeBar.visibility = View.GONE
        floatingMagneticTreeLegend?.visibility = View.VISIBLE
        if (currentMode == "TRACE_HIGHLIGHT") {
            layoutTraceBanner.visibility = View.VISIBLE
            layoutFloatingOmnibar?.visibility = View.GONE
            scrollConnectedClansStrip?.visibility = View.GONE
            cardSearchMatches?.visibility = View.GONE
            layoutBottomIslandDock?.visibility = View.VISIBLE
            updateTraceBannerText()
            setZoomStackBottomMargin(86)
            floatingMagneticTreeLegend?.setSafeInsets(topDp = 64, bottomDp = 84, zoomBottomDp = 84)
        } else if (currentMode == "PEDIGREE" || currentMode == "FAN_CHART") {
            layoutTraceBanner.visibility = View.GONE
            layoutFloatingOmnibar?.visibility = View.VISIBLE
            scrollConnectedClansStrip?.visibility = View.GONE
            etTreeSearch?.hint = "Find ancestor by name or year..."
            layoutBottomIslandDock?.visibility = View.GONE
            setZoomStackBottomMargin(20)
            floatingMagneticTreeLegend?.setSafeInsets(topDp = 56, bottomDp = 16, zoomBottomDp = 16)
        } else {
            layoutTraceBanner.visibility = View.GONE
            layoutFloatingOmnibar?.visibility = View.VISIBLE
            etTreeSearch?.hint = "Find relative by name or year..."
            layoutBottomIslandDock?.visibility = View.VISIBLE
            setZoomStackBottomMargin(86)
            populateConnectedClansStrip(lastConnectedClans)
            val topInset = if (scrollConnectedClansStrip?.visibility == View.VISIBLE) 96 else 56
            floatingMagneticTreeLegend?.setSafeInsets(topDp = topInset, bottomDp = 84, zoomBottomDp = 84)
        }
        updateFocalChipUI()
    }

    private fun populateConnectedClansStrip(clans: List<TreeGridLayoutEngine.ConnectedClanSummary>) {
        val scroll = scrollConnectedClansStrip ?: return
        val container = layoutConnectedClansStrip ?: return
        val isOrg = ::treeView.isInitialized && treeView.isOrganizeMode
        if (isOrg || currentMode != "MAIN" || clans.size < 2) {
            scroll.visibility = View.GONE
            return
        }
        val isDark = ThemePreferences.isDarkTheme(this)
        val dp = resources.displayMetrics.density
        container.removeAllViews()

        val copperSolid = Color.parseColor(if (isDark) "#D98344" else "#B55B18")
        val copperSoft = Color.parseColor(if (isDark) "#261B13" else "#FDF2E9")
        val tealSolid = Color.parseColor(if (isDark) "#56B89A" else "#1F7A63")
        val tealSoft = Color.parseColor(if (isDark) "#11251F" else "#EBF7F3")

        clans.forEachIndexed { idx, clan ->
            val chip = TextView(this).apply {
                textSize = 11.5f
                typeface = ResourcesCompat.getFont(context, R.font.sora_bold) ?: Typeface.DEFAULT_BOLD
                maxLines = 1
                isSingleLine = true
                gravity = Gravity.CENTER_VERTICAL
                setPadding((12 * dp).toInt(), (7 * dp).toInt(), (12 * dp).toInt(), (7 * dp).toInt())
                isClickable = true
                isFocusable = true

                val isCopper = clan.attachSide == TreeGridLayoutEngine.WingSide.LEFT
                val solidCol = if (isCopper) copperSolid else tealSolid
                val softCol = if (isCopper) copperSoft else tealSoft

                text = if (clan.isOpen) {
                    "✓ ${clan.surname} (${clan.memberCount}) · Fold"
                } else {
                    "+ Open ${clan.surname} (${clan.memberCount}) ▸"
                }
                setTextColor(if (clan.isOpen) solidCol else Color.WHITE)

                val bg = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = 999f * dp
                    if (clan.isOpen) {
                        setColor(softCol)
                        setStroke((1.3f * dp).toInt().coerceAtLeast(1), solidCol)
                    } else {
                        setColor(solidCol)
                        setStroke((1.2f * dp).toInt().coerceAtLeast(1), solidCol)
                    }
                }
                background = bg
                elevation = if (clan.isOpen) 1f * dp else 3f * dp

                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) marginStart = (7 * dp).toInt()
                }

                setOnClickListener {
                    treeView.toggleConnectedClan(clan)
                }
            }
            container.addView(chip)
        }
        scroll.visibility = View.VISIBLE
    }

    private fun setupTreeNavigationControls() {
        treeView.onGenerationSummaryChanged = { genLabels, activeGenRow ->
            runOnUiThread {
                if (isSafeToUpdateUI) {
                    lastGenLabels = genLabels
                    lastActiveGenRow = activeGenRow
                    populateGenElevator(genLabels, activeGenRow)
                }
            }
        }
        treeView.onConnectedClansChanged = { clans ->
            runOnUiThread {
                if (isSafeToUpdateUI) {
                    lastConnectedClans = clans
                    populateConnectedClansStrip(clans)
                }
            }
        }

        btnDockLens?.setOnClickListener { toggleDockTray("LENS") }
        btnDockGen?.setOnClickListener { toggleDockTray("GEN") }
        btnDockFold?.setOnClickListener { toggleDockTray("FOLD") }
        btnFocalPickerChip?.setOnClickListener { openFocalSheet() }
        btnCloseFocalSheet?.setOnClickListener { closeAllOverlays() }
        viewSheetBackdrop?.setOnClickListener { closeAllOverlays() }

        etFocalSearch?.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                populateFocalSheetList(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        chipFocusFold?.setOnClickListener {
            val next = !treeView.isFocusFoldEnabled
            treeView.toggleFocusFold(next)
            val activeText = androidx.core.content.ContextCompat.getColor(this, R.color.btn_gold_text)
            val inactiveText = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary)
            chipFocusFold?.text = if (next) "ON" else "OFF"
            chipFocusFold?.setBackgroundResource(if (next) R.drawable.badge_pill_gold else R.drawable.badge_pill_dark)
            chipFocusFold?.setTextColor(if (next) activeText else inactiveText)
            updateDockVisuals()
        }

        chipExpandAllTree?.setOnClickListener {
            if (!isAllBranchesExpanded) {
                treeView.expandAllBranches()
                isAllBranchesExpanded = true
                chipExpandAllTree?.text = "Fold Side"
                val activeText = androidx.core.content.ContextCompat.getColor(this, R.color.btn_gold_text)
                chipExpandAllTree?.setBackgroundResource(R.drawable.badge_pill_gold)
                chipExpandAllTree?.setTextColor(activeText)
            } else {
                treeView.resetFoldDefaults()
                isAllBranchesExpanded = false
                chipExpandAllTree?.text = "Expand All"
                val inactiveText = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary)
                chipExpandAllTree?.setBackgroundResource(R.drawable.badge_pill_dark)
                chipExpandAllTree?.setTextColor(inactiveText)
            }
            updateDockVisuals()
        }

        btnClearTreeSearch?.setOnClickListener {
            etTreeSearch?.setText("")
            cardSearchMatches?.visibility = View.GONE
        }

        etTreeSearch?.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim().orEmpty()
                btnClearTreeSearch?.visibility = if (q.isNotEmpty()) View.VISIBLE else View.GONE
                if (q.isNotEmpty() && activeDockTray != null) {
                    closeAllOverlays()
                }
                refreshSearchMatches(q)
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
    }

    private fun refreshSearchMatches(query: String) {
        val card = cardSearchMatches ?: return
        val container = layoutSearchMatches ?: return
        container.removeAllViews()
        if (query.isBlank() || allPersonsList.isEmpty()) {
            card.visibility = View.GONE
            return
        }

        val roleForMask = if (isViewer) com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER else com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR
        val lower = query.lowercase()
        val genMap = GenerationHierarchyEngine.computeGenerations1Based(allPersonsList)
        val matches = allPersonsList.filter { p ->
            com.example.btproject2.utils.TreePrivacyPolicyEngine.matchesSafeSearchQuery(p, lower, treePrivacy, roleForMask)
        }.take(6)

        if (matches.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "No matching relative found"
                textSize = 12f
                setTextColor(androidx.core.content.ContextCompat.getColor(this@InteractiveTreeActivity, R.color.text_secondary))
                setPadding(16, 12, 16, 12)
            }
            container.addView(emptyTv)
            card.visibility = View.VISIBLE
            return
        }

        val textPrimary = androidx.core.content.ContextCompat.getColor(this, R.color.text_primary)
        val textSecondary = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary)
        val density = resources.displayMetrics.density

        matches.forEach { person ->
            val g = GenerationHierarchyEngine.getGeneration(genMap, person.id) ?: 1
            val hideBirth = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(person, treePrivacy, roleForMask)
            val birthYr = if (hideBirth) "" else com.example.btproject2.engine.FamilyLinkValidator.extractYear(person.birthDate)?.toString().orEmpty()
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * density).toInt(), (9 * density).toInt(), (10 * density).toInt(), (9 * density).toInt())
                isClickable = true
                isFocusable = true
            }
            val tvName = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayNameFor(person, treePrivacy, roleForMask)
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(textPrimary)
            }
            val tvMeta = TextView(this).apply {
                text = if (birthYr.isNotBlank()) "Gen $g · $birthYr" else "Gen $g"
                textSize = 11.5f
                setTextColor(textSecondary)
            }
            row.addView(tvName)
            row.addView(tvMeta)
            row.setOnClickListener {
                card.visibility = View.GONE
                etTreeSearch?.clearFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                imm?.hideSoftInputFromWindow(etTreeSearch?.windowToken, 0)
                if (currentMode != "MAIN") {
                    setMode("MAIN")
                }
                treeView.revealAndCenterPerson(person.id)
                hasUserPickedFocalPerson = true
                focalPedigreePersonId = person.id
                val idx = allPersonsList.indexOfFirst { it.id == person.id }
                if (idx >= 0 && ::spinnerPedigreeFocal.isInitialized) {
                    spinnerPedigreeFocal.setSelection(idx)
                }
                updateFocalChipUI()
                updateFocalResetButton()
            }
            container.addView(row)
        }
        card.visibility = View.VISIBLE
    }

    private fun populateGenElevator(genLabels: Map<Int, String>, activeGenRow: Int) {
        val strip = layoutGenElevator ?: return
        strip.removeAllViews()
        updateDockVisuals()
        if (genLabels.isEmpty() || currentMode == "PEDIGREE") {
            return
        }
        val density = resources.displayMetrics.density
        val activeText = androidx.core.content.ContextCompat.getColor(this, R.color.btn_gold_text)
        val inactiveText = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary)

        genLabels.keys.sorted().forEach { rowIdx ->
            val era = genLabels[rowIdx].orEmpty()
            val labelText = if (era.isNotBlank()) "GEN ${rowIdx + 1} · $era" else "GEN ${rowIdx + 1}"
            val isActive = rowIdx == activeGenRow
            val pill = TextView(this).apply {
                text = labelText
                textSize = 11f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(if (isActive) activeText else inactiveText)
                setBackgroundResource(if (isActive) R.drawable.badge_pill_gold else R.drawable.badge_pill_dark)
                gravity = Gravity.CENTER
                setPadding((12 * density).toInt(), (5 * density).toInt(), (12 * density).toInt(), (5 * density).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (32 * density).toInt()
                ).apply {
                    marginEnd = (6 * density).toInt()
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (currentMode == "PEDIGREE") setMode("MAIN")
                    lastActiveGenRow = rowIdx
                    treeView.scrollToGeneration(rowIdx)
                    populateGenElevator(genLabels, rowIdx)
                    closeAllOverlays()
                }
            }
            strip.addView(pill)
        }
    }

    private fun updateMergedClanBanner() {
        val isMerged = isClanSpace || currentTree?.isMergedClan() == true
        val bridgeIds = if (isMerged && allPersonsList.isNotEmpty()) {
            com.example.btproject2.engine.MasterClanBridgeGuard
                .resolveEffectiveBridges(currentTree, allPersonsList)
                .flatMap { listOf(it.mergedPersonAId, it.mergedPersonBId) }
                .filter { it.isNotBlank() }
                .toSet()
        } else {
            emptySet()
        }
        var resolvedDefaultBridgeFocalId: String? = null
        if (isMerged && bridgeIds.isNotEmpty() && currentMode == "MAIN" && !hasUserPickedFocalPerson && explicitFocusMemberId == null && allPersonsList.isNotEmpty()) {
            val currentIsBridge = focalPedigreePersonId != null && bridgeIds.any { it.equals(focalPedigreePersonId, ignoreCase = true) }
            if (!currentIsBridge) {
                val bridgePerson = bridgeIds.firstNotNullOfOrNull { bid ->
                    allPersonsList.firstOrNull { it.id.equals(bid, ignoreCase = true) }
                }
                if (bridgePerson != null) {
                    focalPedigreePersonId = bridgePerson.id
                    syncCoordinator.focalPedigreePersonId = bridgePerson.id
                    resolvedDefaultBridgeFocalId = bridgePerson.id
                    refreshFocalSpinner()
                }
            }
        }
        if (::treeView.isInitialized) {
            treeView.setMergedClanSpaceMode(isMerged, bridgeIds, resolvedDefaultBridgeFocalId)
        }
        val banner = layoutMergedClanBanner ?: return
        val tv = tvMergedClanBanner ?: return
        if (!isMerged) {
            banner.visibility = View.GONE
            return
        }
        val list = allPersonsList
        val genCount = if (list.isNotEmpty()) {
            (GenerationHierarchyEngine.computeGenerations1Based(list).values.maxOrNull() ?: 1)
        } else 0
        val desc = currentTree?.bridgeDescription?.takeIf { it.isNotBlank() }
        val baseTitle = currentTreeName.ifBlank { "Master Clan Tree" }
        val summary = buildString {
            append(baseTitle)
            if (list.isNotEmpty()) {
                append(" · ${list.size} Members · $genCount Generations")
            }
            if (!desc.isNullOrBlank()) {
                append(" · $desc")
            }
        }
        tv.text = summary
        banner.visibility = View.VISIBLE
    }

    private fun setMode(mode: String) {
        currentMode = mode
        closeAllOverlays()
        cardSearchMatches?.visibility = View.GONE
        if (mode == "PEDIGREE" && allPersonsList.isNotEmpty()) {
            val byId = allPersonsList.associateBy { it.id }
            val currentFocal = focalPedigreePersonId?.let { byId[it] }
            val bestPedigreeFocal = findBestPedigreeFocalMember(allPersonsList)
            val currentDepth = currentFocal?.let { computeUpwardAncestorDepth(it, byId) } ?: 0
            val bestDepth = bestPedigreeFocal?.let { computeUpwardAncestorDepth(it, byId) } ?: 0
            if (bestPedigreeFocal != null && currentDepth < bestDepth) {
                focalPedigreePersonId = bestPedigreeFocal.id
                refreshFocalSpinner()
            }
        }
        updateModeChips(mode)
        treeView.setMode(
            mode = mode,
            highlightIds = highlightPathIds,
            mrcaId = mrcaId,
            focalPedigreeId = focalPedigreePersonId,
            personAId = highlightPersonAId,
            personBId = highlightPersonBId,
            mrcaIds = mrcaIds,
            isAffinityTrace = isAffinityTrace
        )
    }

    private fun computeUpwardAncestorDepth(person: Person, byId: Map<String, Person>, visited: MutableSet<String> = mutableSetOf()): Int {
        if (!visited.add(person.id) || visited.size > 6) return 0
        val fDepth = if (com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(person.fatherRelationshipType)) {
            person.fatherId?.takeIf { it.isNotBlank() }?.let { byId[it] }?.let { 1 + computeUpwardAncestorDepth(it, byId, visited.toMutableSet()) } ?: 0
        } else 0
        val mDepth = if (com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(person.motherRelationshipType)) {
            person.motherId?.takeIf { it.isNotBlank() }?.let { byId[it] }?.let { 1 + computeUpwardAncestorDepth(it, byId, visited.toMutableSet()) } ?: 0
        } else 0
        return maxOf(fDepth, mDepth).coerceAtMost(4)
    }

    private fun countUpwardAncestorsWithin4Degrees(person: Person, byId: Map<String, Person>): Int {
        val ancestors = mutableSetOf<String>()
        var frontier = listOf(person)
        for (deg in 1..4) {
            val next = mutableListOf<Person>()
            for (curr in frontier) {
                if (com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(curr.fatherRelationshipType)) {
                    curr.fatherId?.takeIf { it.isNotBlank() }?.let { byId[it] }?.let {
                        if (ancestors.add(it.id)) next.add(it)
                    }
                }
                if (com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(curr.motherRelationshipType)) {
                    curr.motherId?.takeIf { it.isNotBlank() }?.let { byId[it] }?.let {
                        if (ancestors.add(it.id)) next.add(it)
                    }
                }
            }
            frontier = next
            if (frontier.isEmpty()) break
        }
        return ancestors.size
    }

    private fun findBestPedigreeFocalMember(list: List<Person>): Person? {
        return com.example.btproject2.engine.GenerationHierarchyEngine.findBestPedigreeFocalMember(list)
    }

    /**
     * Picks the best starting focal person for the Main Tree ("Kinship relative to:"):
     * Prefers the central multi-generational hub (a member who has both upward ancestors and children/spouse/siblings,
     * with a tie-breaker favoring the logged-in user's first name if present in the tree).
     */
    private fun findBestMainTreeFocalMember(list: List<Person>): Person? {
        if (list.isEmpty()) return null
        val byId = list.associateBy { it.id }
        val userFirst = authHelper.getCurrentUser()?.displayName?.substringBefore(" ")?.trim().orEmpty()

        return list.maxWithOrNull(
            compareBy<Person> { p ->
                val hasParents = (!p.fatherId.isNullOrBlank() && byId.containsKey(p.fatherId)) ||
                    (!p.motherId.isNullOrBlank() && byId.containsKey(p.motherId))
                val childCount = list.count { it.fatherId == p.id || it.motherId == p.id }
                val hasSpouse = !p.spouseId.isNullOrBlank() && byId.containsKey(p.spouseId)
                val upCount = countUpwardAncestorsWithin4Degrees(p, byId)
                val userBonus = if (userFirst.isNotBlank() && p.firstName.equals(userFirst, ignoreCase = true) && (hasParents || childCount > 0)) 20 else 0
                val hubBonus = if (hasParents && childCount > 0) 15 else 0
                userBonus + hubBonus + upCount * 2 + childCount * 3 + (if (hasSpouse) 2 else 0)
            }.thenBy { it.firstName }
        )
    }

    private fun updateModeChips(mode: String) {
        val activeBg = R.drawable.bg_segmented_item_active
        val inactiveBg = android.R.color.transparent
        val activeText = androidx.core.content.ContextCompat.getColor(this, R.color.btn_gold_text)
        val inactiveText = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary)

        chipMainTree.setBackgroundResource(if (mode == "MAIN") activeBg else inactiveBg)
        chipMainTree.setTextColor(if (mode == "MAIN") activeText else inactiveText)
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
            chipMainTree,
            android.content.res.ColorStateList.valueOf(if (mode == "MAIN") activeText else inactiveText)
        )

        chipPedigree.setBackgroundResource(if (mode == "PEDIGREE") activeBg else inactiveBg)
        chipPedigree.setTextColor(if (mode == "PEDIGREE") activeText else inactiveText)
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
            chipPedigree,
            android.content.res.ColorStateList.valueOf(if (mode == "PEDIGREE") activeText else inactiveText)
        )

        chipFanChart.setBackgroundResource(inactiveBg)
        chipFanChart.setTextColor(inactiveText)
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
            chipFanChart,
            android.content.res.ColorStateList.valueOf(inactiveText)
        )

        chipTraceHighlight.setBackgroundResource(if (mode == "TRACE_HIGHLIGHT") activeBg else inactiveBg)
        chipTraceHighlight.setTextColor(if (mode == "TRACE_HIGHLIGHT") activeText else inactiveText)
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
            chipTraceHighlight,
            android.content.res.ColorStateList.valueOf(if (mode == "TRACE_HIGHLIGHT") activeText else inactiveText)
        )

        if (mode == "TRACE_HIGHLIGHT") {
            updateTraceBannerText()
        }
        updateChromeForMode()
    }

    private fun updateTraceBannerText() {
        val byId = allPersonsList.associateBy { it.id }
        val nameA = highlightPersonAId?.let { byId[it]?.firstName } ?: "Person A"
        val nameB = highlightPersonBId?.let { byId[it]?.firstName } ?: "Person B"
        val aId = highlightPersonAId
        val bId = highlightPersonBId
        val relTitle = if (!aId.isNullOrBlank() && !bId.isNullOrBlank() && byId.containsKey(aId) && byId.containsKey(bId)) {
            com.example.btproject2.engine.BloodlineTracer().trace(aId, bId, byId).relationshipType
        } else null
        val mrcaNames = mrcaIds.mapNotNull { byId[it]?.firstName }.distinct()
            .ifEmpty { listOfNotNull(mrcaId?.let { byId[it]?.firstName }) }

        val titleSuffix = if (!relTitle.isNullOrBlank()) " ($relTitle)" else ""
        tvTraceBannerText.text = when {
            isAffinityTrace && mrcaNames.isNotEmpty() -> {
                "💍 $nameA ↔ $nameB$titleSuffix • Bridge: ${mrcaNames.joinToString(" & ")}"
            }
            mrcaNames.size >= 2 -> {
                "⭐ $nameA ↔ $nameB$titleSuffix • ★ ${mrcaNames.joinToString(" & ")}"
            }
            mrcaNames.size == 1 -> {
                "⭐ $nameA ↔ $nameB$titleSuffix • ★ ${mrcaNames.first()}"
            }
            else -> {
                "⭐ $nameA ↔ $nameB$titleSuffix"
            }
        }
    }

    private fun showTreeLegendDialog() {
        com.example.btproject2.ui.dialogs.TreeLegendBottomSheetHelper.show(this)
    }

    private fun refreshFocalSpinner() {
        val list = allPersonsList
        if (list.isEmpty()) return
        val byId = list.associateBy { it.id }
        val genMap = GenerationHierarchyEngine.computeGenerations1Based(list)
        val names = list.map { p ->
            val g = GenerationHierarchyEngine.getGeneration(genMap, p.id) ?: 1
            val depth = GenerationHierarchyEngine.computeUpwardAncestorDepth(p, byId, maxDepth = 30)
            when {
                depth > 0 -> "${p.standardDisplayName} (Gen $g · $depth° Ancestors)"
                g == 1 -> "${p.standardDisplayName} (Gen 1 · Founder)"
                else -> "${p.standardDisplayName} (Gen $g)"
            }
        }
        spinnerPedigreeFocal.setDarkAdapter(this, names)

        val defaultIdx = if (!focalPedigreePersonId.isNullOrEmpty()) {
            list.indexOfFirst { it.id == focalPedigreePersonId }.coerceAtLeast(0)
        } else if (currentMode == "PEDIGREE") {
            val best = findBestPedigreeFocalMember(list)
            best?.let { b -> list.indexOfFirst { it.id == b.id }.coerceAtLeast(0) } ?: 0
        } else {
            val bestMain = findBestMainTreeFocalMember(list)
            bestMain?.let { b -> list.indexOfFirst { it.id == b.id }.coerceAtLeast(0) } ?: 0
        }

        if (focalPedigreePersonId.isNullOrEmpty()) {
            focalPedigreePersonId = list[defaultIdx].id
        }
        spinnerPedigreeFocal.setSelection(defaultIdx)

        spinnerPedigreeFocal.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selectedId = allPersonsList.getOrNull(position)?.id
                if (!selectedId.isNullOrEmpty() && selectedId != focalPedigreePersonId) {
                    hasUserPickedFocalPerson = true
                    focalPedigreePersonId = selectedId
                    treeView.setMode(
                        mode = currentMode,
                        highlightIds = highlightPathIds,
                        mrcaId = mrcaId,
                        focalPedigreeId = focalPedigreePersonId,
                        personAId = highlightPersonAId,
                        personBId = highlightPersonBId,
                        mrcaIds = mrcaIds,
                        isAffinityTrace = isAffinityTrace
                    )
                    treeView.post {
                        treeView.centerOnPerson(selectedId, animate = true)
                    }
                    updateFocalChipUI()
                    updateFocalResetButton()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        updateFocalChipUI()
        updateFocalResetButton()
    }

    private fun updateFocalResetButton() {
        if (!::btnResetFocal.isInitialized) return
        val defaultFocalId = findBestMainTreeFocalMember(allPersonsList)?.id
        val isCustomFocal = !focalPedigreePersonId.isNullOrEmpty() && focalPedigreePersonId != defaultFocalId
        btnResetFocal.visibility = if (isCustomFocal) View.VISIBLE else View.GONE
    }

    private fun loadTree(refreshProfile: Boolean = false) {
        val effectiveTreeId = treeId.ifBlank {
            com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)
        }
        if (effectiveTreeId.isBlank()) {
            allPersonsList = emptyList()
            syncCoordinator.allPersonsList = emptyList()
            treeView.setDataAndMode(
                list = emptyList(),
                mode = currentMode,
                highlightIds = highlightPathIds,
                mrcaId = mrcaId,
                focalPedigreeId = focalPedigreePersonId,
                personAId = highlightPersonAId,
                personBId = highlightPersonBId,
                mrcaIds = mrcaIds,
                isAffinityTrace = isAffinityTrace
            )
            return
        }
        if (treeId.isBlank()) {
            treeId = effectiveTreeId
        }

        firestoreHelper.getPersonsByTree(
            treeId = effectiveTreeId,
            onSuccess = { rawList ->
                val list = com.example.btproject2.firebase.FirestoreHelper.sanitizeTreeRecords(rawList)
                allPersonsList = list
                syncCoordinator.allPersonsList = list
                if (!isViewer && effectiveTreeId.isNotBlank() && reconciledConsangTreeIds.add(effectiveTreeId)) {
                    firestoreHelper.reconcileTreeConsanguineousBirthFlags(effectiveTreeId, sourceScreen = "treeIntegritySync")
                }
                if (currentMode == "PEDIGREE" && list.isNotEmpty()) {
                    val byId = list.associateBy { it.id }
                    val currentFocal = focalPedigreePersonId?.let { byId[it] }
                    val bestPedigreeFocal = findBestPedigreeFocalMember(list)
                    val currentDepth = currentFocal?.let { computeUpwardAncestorDepth(it, byId) } ?: 0
                    val bestDepth = bestPedigreeFocal?.let { computeUpwardAncestorDepth(it, byId) } ?: 0
                    if (bestPedigreeFocal != null && currentDepth < bestDepth) {
                        focalPedigreePersonId = bestPedigreeFocal.id
                    }
                } else if (currentMode == "MAIN" && focalPedigreePersonId.isNullOrEmpty() && list.isNotEmpty()) {
                    val isMergedSpace = isClanSpace || currentTree?.isMergedClan() == true
                    val bridgeFocalId = if (isMergedSpace) {
                        val effectiveBridges = com.example.btproject2.engine.MasterClanBridgeGuard
                            .resolveEffectiveBridges(currentTree, list)
                        effectiveBridges
                            .flatMap { listOf(it.mergedPersonAId, it.mergedPersonBId) }
                            .firstOrNull { bid -> bid.isNotBlank() && list.any { it.id.equals(bid, ignoreCase = true) } }
                            ?.let { bid -> list.firstOrNull { it.id.equals(bid, ignoreCase = true) }?.id }
                    } else null
                    focalPedigreePersonId = bridgeFocalId ?: findBestMainTreeFocalMember(list)?.id
                }
                syncCoordinator.focalPedigreePersonId = focalPedigreePersonId

                refreshFocalSpinner()
                updateMergedClanBanner()

                updateModeChips(currentMode)
                treeView.setDataAndMode(
                    list = list,
                    mode = currentMode,
                    highlightIds = highlightPathIds,
                    mrcaId = mrcaId,
                    focalPedigreeId = focalPedigreePersonId,
                    personAId = highlightPersonAId,
                    personBId = highlightPersonBId,
                    mrcaIds = mrcaIds,
                    isAffinityTrace = isAffinityTrace
                )
                val explicitFocus = explicitFocusMemberId?.takeIf { fid -> list.any { it.id == fid } }
                val initialLens = pendingInitialBloodlineLens?.takeIf { it.isNotBlank() && it != "ALL" }
                if (initialLens != null) {
                    pendingInitialBloodlineLens = null
                    activeBloodlineLens = initialLens
                    treeView.setBloodlineLens(initialLens)
                    updateLensChipSelectionUI(initialLens)
                    updateDockVisuals()
                }
                if (explicitFocus != null) {
                    explicitFocusMemberId = null
                    treeView.post {
                        if (currentMode == "MAIN") {
                            treeView.revealAndFocusNewMember(explicitFocus)
                        } else {
                            treeView.centerOnPerson(explicitFocus, animate = true)
                        }
                    }
                } else if (currentMode == "TRACE_HIGHLIGHT") {
                    treeView.post {
                        treeView.frameTracePath()
                    }
                } else if (!focalPedigreePersonId.isNullOrEmpty()) {
                    treeView.post {
                        treeView.centerOnPerson(focalPedigreePersonId!!, animate = false)
                    }
                }

                // Synchronously apply local cached custom layout immediately if available
                val cachedLayout = com.example.btproject2.firebase.FirestoreHelper.getCachedCustomLayout(effectiveTreeId)
                if (cachedLayout != null && (cachedLayout.nodePositions.isNotEmpty() || cachedLayout.busOffsets.isNotEmpty())) {
                    treeView.applyCustomLayout(cachedLayout)
                    if (currentMode == "TRACE_HIGHLIGHT") {
                        treeView.post { treeView.frameTracePath() }
                    }
                }
                // Asynchronously fetch latest custom layout from Firestore to guarantee persistence across app restarts
                firestoreHelper.getCustomTreeLayout(
                    treeId = effectiveTreeId,
                    onSuccess = { layout ->
                        if (layout != null && (layout.nodePositions.isNotEmpty() || layout.busOffsets.isNotEmpty())) {
                            treeView.applyCustomLayout(layout)
                            if (currentMode == "TRACE_HIGHLIGHT") {
                                treeView.post { treeView.frameTracePath() }
                            }
                        }
                    }
                )
                checkForTreeConflicts(list)
                DocumentHelper.compactOversizedInlineDocuments(this, list)

                if (refreshProfile && !activeProfilePersonId.isNullOrEmpty()) {
                    val activeId = activeProfilePersonId
                    val dialogToClose = activeProfileDialog
                    activeProfileDialog = null
                    dialogToClose?.setOnDismissListener(null)
                    dialogToClose?.dismiss()
                    if (activeId != null) {
                        showMemberProfileDialog(activeId)
                    }
                }
                loadRoleAndApplyPermissions(effectiveTreeId)
            },
            onFailure = {
                KinTraceAlert.show(this, "Failed to load tree")
            }
        )
    }

    private fun loadRoleAndApplyPermissions(targetTreeId: String = treeId) {
        val effectiveTreeId = targetTreeId.ifBlank {
            com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)
        }
        val currentUserId = authHelper.getCurrentUserId() ?: ""
        if (effectiveTreeId.isBlank()) return

        firestoreHelper.getTree(effectiveTreeId,
            onSuccess = { tree ->
                currentTree = tree
                currentTreeName = tree?.name ?: "Family Tree"
                updateMergedClanBanner()
                val ownerMatch = tree == null || tree.isOwnedBy(currentUserId)
                if (ownerMatch) {
                    isOwner = true
                    isEditor = false
                    isViewer = false
                    applyRolePermissionsToUI()
                } else {
                    firestoreHelper.getUserMembership(currentUserId, effectiveTreeId,
                        onSuccess = { member ->
                            val role = member?.role ?: "Viewer"
                            isOwner = false
                            isEditor = role.equals("Editor", ignoreCase = true)
                            isViewer = !isEditor
                            applyRolePermissionsToUI()
                        },
                        onFailure = {
                            isOwner = false
                            isEditor = false
                            isViewer = true
                            applyRolePermissionsToUI()
                        }
                    )
                }
            },
            onFailure = {
                isOwner = false
                isEditor = false
                isViewer = true
                applyRolePermissionsToUI()
            }
        )

        firestoreHelper.getPrivacySettings(effectiveTreeId,
            onSuccess = { settings ->
                treePrivacy = settings
                if (::treeView.isInitialized) {
                    treeView.treePrivacy = settings
                    treeView.refreshPrivacyDisplay()
                }
            },
            onFailure = {}
        )
    }

    private fun applyRolePermissionsToUI() {
        val activeRoleName: String
        if (isOwner) {
            activeRoleName = "Owner"
            tvInteractiveTreeRoleBadge?.text = "Owner"
            layoutInteractiveViewerBanner?.visibility = View.GONE
            btnConnectBranchesShortcut?.visibility = View.VISIBLE
        } else if (isEditor) {
            activeRoleName = "Editor"
            tvInteractiveTreeRoleBadge?.text = "Editor"
            layoutInteractiveViewerBanner?.visibility = View.GONE
            btnConnectBranchesShortcut?.visibility = View.GONE
        } else {
            activeRoleName = "Viewer"
            tvInteractiveTreeRoleBadge?.text = "Viewer"
            layoutInteractiveViewerBanner?.visibility = View.VISIBLE
            btnConnectBranchesShortcut?.visibility = View.GONE
        }
        btnToggleOrganizeMode?.visibility = if (isViewer) View.GONE else View.VISIBLE
        tvInteractiveTreeRoleBadge?.setOnClickListener {
            com.example.btproject2.utils.BotanicalRoleFlashManager.showRoleAssignedCeremony(
                activity = this,
                rawRole = activeRoleName,
                isTreeOwner = isOwner,
                treeName = currentTreeName
            )
        }
        layoutInteractiveViewerBanner?.setOnClickListener {
            com.example.btproject2.utils.BotanicalRoleFlashManager.showRestrictedActionFlash(
                activity = this,
                rawRole = activeRoleName,
                isTreeOwner = isOwner,
                featureTitle = "Graft & Edit Family Members",
                requiredTier = com.example.btproject2.utils.BotanicalRolePolicy.BotanicalTier.BRANCH_EDITOR,
                treeId = treeId,
                treeName = currentTreeName
            )
        }
        if (::treeView.isInitialized) {
            val viewerChanged = treeView.isViewerMode != isViewer
            treeView.isViewerMode = isViewer
            treeView.treePrivacy = treePrivacy
            if (viewerChanged && allPersonsList.isNotEmpty()) {
                treeView.setDataAndMode(
                    list = allPersonsList,
                    mode = currentMode,
                    highlightIds = highlightPathIds,
                    mrcaId = mrcaId,
                    focalPedigreeId = focalPedigreePersonId,
                    personAId = highlightPersonAId,
                    personBId = highlightPersonBId,
                    forceRefresh = true
                )
            } else {
                treeView.invalidate()
            }
        }
    }

    @Volatile
    private var conflictScanToken: Int = 0
    @Volatile
    private var isScanningConflicts: Boolean = false
    @Volatile
    private var pendingConflictScanPersons: List<Person>? = null

    private fun checkForTreeConflicts(persons: List<Person>) {
        if (persons.isEmpty()) {
            layoutConflictBanner.visibility = View.GONE
            return
        }
        val token = ++conflictScanToken
        if (isScanningConflicts) {
            pendingConflictScanPersons = persons
            return
        }
        isScanningConflicts = true
        Thread {
            try {
                var currentList = persons
                var currentToken = token
                while (true) {
                    val conflicts = com.example.btproject2.engine.ConflictScanner().scanAll(currentList)
                    if (currentToken == conflictScanToken) {
                        runOnUiThread {
                            if (isFinishing || isDestroyed || currentToken != conflictScanToken) return@runOnUiThread
                            if (conflicts.isNotEmpty()) {
                                val totalCount = conflicts.size
                                layoutConflictBanner.visibility = View.VISIBLE
                                tvConflictBannerText.text = if (totalCount == 1) {
                                    "🧭 1 family question to check • Tap for step-by-step guide"
                                } else {
                                    "🧭 $totalCount family questions to check • Tap for step-by-step guide"
                                }
                                layoutConflictBanner.setOnClickListener {
                                    showTreeConflictsDialog(conflicts)
                                }
                            } else {
                                layoutConflictBanner.visibility = View.GONE
                            }
                        }
                    }
                    val nextList = pendingConflictScanPersons
                    if (nextList != null) {
                        pendingConflictScanPersons = null
                        currentList = nextList
                        currentToken = conflictScanToken
                    } else {
                        break
                    }
                }
            } finally {
                isScanningConflicts = false
            }
        }.start()
    }

    private fun showTreeConflictsDialog(conflicts: List<com.example.btproject2.engine.ConflictScanner.Conflict>) {
        if (conflicts.isEmpty()) return

        val dialogView = layoutInflater.inflate(R.layout.dialog_tree_conflict_wizard, null, false)
        val dialog = com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setView(dialogView)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val tvHeaderBadge = dialogView.findViewById<TextView>(R.id.tvWizardHeaderBadge)
        val btnFixAll = dialogView.findViewById<TextView>(R.id.btnWizardFixAll)
        val tvModalTitle = dialogView.findViewById<TextView>(R.id.tvWizardModalTitle)
        val tvModalSub = dialogView.findViewById<TextView>(R.id.tvWizardModalSub)
        val tvStepCounter = dialogView.findViewById<TextView>(R.id.tvWizardStepCounter)
        val tvStepPercent = dialogView.findViewById<TextView>(R.id.tvWizardStepPercent)
        val progressSteps = dialogView.findViewById<ProgressBar>(R.id.progressWizardSteps)

        val tvPersonName = dialogView.findViewById<TextView>(R.id.tvWizardPersonName)
        val tvStepTag = dialogView.findViewById<TextView>(R.id.tvWizardStepTag)
        val tvHeadline = dialogView.findViewById<TextView>(R.id.tvWizardQuestionHeadline)
        val tvExplain = dialogView.findViewById<TextView>(R.id.tvWizardQuestionExplain)
        val tvHelper = dialogView.findViewById<TextView>(R.id.tvWizardHelperPrompt)
        val layoutOptionsGroup = dialogView.findViewById<LinearLayout>(R.id.layoutWizardOptionsGroup)
        val btnPrimary = dialogView.findViewById<Button>(R.id.btnWizardPrimaryChoice)
        val btnSecondary = dialogView.findViewById<Button>(R.id.btnWizardSecondaryChoice)
        val btnPrev = dialogView.findViewById<Button>(R.id.btnWizardPrev)
        val btnSkip = dialogView.findViewById<Button>(R.id.btnWizardSkip)

        // Hide reckless blind bulk fix; always guide user through verified steps
        btnFixAll.visibility = View.GONE

        tvHeaderBadge.text = "🛡️ GUIDED RESOLUTION STEPPER"
        tvHeaderBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.warning))
        tvModalTitle.text = "Guided Family Tree Resolution"
        tvModalSub.text = "Step through relationship details with guided instructions."

        val activeConflicts = conflicts.toMutableList()
        var currentIndex = 0

        fun refreshCanvasAfterRepair() {
            val cached = FirestoreHelper.getCachedPersons(treeId.ifBlank { null })
            if (!cached.isNullOrEmpty()) {
                allPersonsList = cached.filter { it.treeId.isEmpty() || it.treeId == treeId }
            }
            treeView.setDataAndMode(
                list = allPersonsList,
                mode = currentMode,
                highlightIds = highlightPathIds,
                mrcaId = mrcaId,
                focalPedigreeId = focalPedigreePersonId,
                personAId = highlightPersonAId,
                personBId = highlightPersonBId,
                forceRefresh = true
            )
            checkForTreeConflicts(allPersonsList)
        }

        fun renderCompleteState() {
            tvHeaderBadge.text = "🏆 ALL ISSUES RESOLVED"
            tvHeaderBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.mint_text))
            btnFixAll.visibility = View.GONE
            tvModalTitle.text = "Tree Integrity Verified!"
            tvModalSub.text = "All relationship connections, spouses, and parent links are clean."
            tvStepCounter.text = "All Steps Complete"
            tvStepPercent.text = "100% Verified"
            progressSteps.progress = 100

            tvPersonName.text = "🎉 Family Tree Healthy"
            tvStepTag.text = "✓ Flawless"
            tvStepTag.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.mint_text))
            tvHeadline.text = "“Tree Integrity Verified!”"
            tvExplain.text = "All missing parent and spouse spots have been cleaned up. You can go back to exploring your family tree now."
            tvHelper.text = "✨ 0 issues remaining."
            layoutOptionsGroup?.removeAllViews()

            btnPrimary.isEnabled = true
            btnPrimary.text = "✓ Back to Family Tree"
            btnPrimary.setOnClickListener { dialog.dismiss() }
            btnSecondary.visibility = View.GONE
            btnPrev.visibility = View.GONE
            btnSkip.text = "Close"
            btnSkip.setOnClickListener { dialog.dismiss() }
        }

        fun renderCurrentStep() {
            if (activeConflicts.isEmpty()) {
                renderCompleteState()
                return
            }
            if (currentIndex >= activeConflicts.size) {
                currentIndex = activeConflicts.size - 1
            }
            if (currentIndex < 0) {
                currentIndex = 0
            }

            val total = activeConflicts.size
            val item = activeConflicts[currentIndex]
            val pct = (((currentIndex + 1) * 100) / total).coerceIn(1, 100)

            tvStepCounter.text = "Issue ${currentIndex + 1} of $total"
            tvStepPercent.text = "$pct% Done"
            progressSteps.progress = pct

            tvPersonName.text = "👤 ${item.personName}"
            tvStepTag.text = "Issue ${currentIndex + 1}"
            tvHeadline.text = item.questionHeadline
            tvExplain.text = item.simpleExplanation
            tvHelper.text = item.helperPrompt

            btnSecondary.visibility = View.GONE
            layoutOptionsGroup?.removeAllViews()

            val currentOptions = if (item.options.isNotEmpty()) {
                item.options
            } else {
                listOf(
                    com.example.btproject2.engine.ConflictScanner.ResolutionOption(
                        id = "default_safe_fix",
                        title = item.primaryActionLabel.replace("✨", "").replace("✅", "").trim(),
                        tag = "Safe Fix",
                        tagType = "safe",
                        description = item.simpleExplanation,
                        actionType = if (item.canAutoFix) com.example.btproject2.engine.ConflictScanner.ResolutionActionType.UNLINK else com.example.btproject2.engine.ConflictScanner.ResolutionActionType.EDIT_PROFILE,
                        targetField = item.field
                    )
                )
            }

            var selectedOptionIndex = currentOptions.indexOfFirst { it.actionType == com.example.btproject2.engine.ConflictScanner.ResolutionActionType.SET_ADOPTIVE }
            if (selectedOptionIndex < 0) selectedOptionIndex = 0

            val cardViews = mutableListOf<View>()

            fun updateSelectionUI() {
                val chosen = currentOptions.getOrNull(selectedOptionIndex) ?: currentOptions[0]
                btnPrimary.isEnabled = true
                btnPrimary.text = "✨ Apply: ${chosen.title}"

                cardViews.forEachIndexed { idx, cardView ->
                    val isSelected = idx == selectedOptionIndex
                    cardView.setBackgroundResource(
                        if (isSelected) R.drawable.bg_wizard_option_card_selected else R.drawable.bg_wizard_option_card_default
                    )
                    val ivRadio = cardView.findViewById<ImageView>(R.id.ivOptionRadio)
                    ivRadio?.setImageResource(
                        if (isSelected) R.drawable.ic_wizard_radio_checked else R.drawable.ic_wizard_radio_unchecked
                    )
                }
            }

            currentOptions.forEachIndexed { index, option ->
                val cardView = layoutInflater.inflate(R.layout.item_wizard_resolution_option, layoutOptionsGroup, false)
                val tvTitle = cardView.findViewById<TextView>(R.id.tvOptionTitle)
                val tvBadge = cardView.findViewById<TextView>(R.id.tvOptionBadge)
                val tvDesc = cardView.findViewById<TextView>(R.id.tvOptionDescription)

                tvTitle.text = option.title
                tvBadge.text = option.tag
                when (option.tagType) {
                    "warning" -> {
                        tvBadge.setBackgroundResource(R.drawable.bg_live_guard_badge_error)
                        tvBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.audit_critical_text))
                    }
                    "legal" -> {
                        tvBadge.setBackgroundResource(R.drawable.badge_pill_mint)
                        tvBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.mint_text))
                    }
                    "edit" -> {
                        tvBadge.setBackgroundResource(R.drawable.badge_pill_slate)
                        tvBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary))
                    }
                    else -> {
                        tvBadge.setBackgroundResource(R.drawable.badge_pill_gold)
                        tvBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.btn_gold_text))
                    }
                }
                tvDesc.text = option.description

                cardView.setOnClickListener {
                    selectedOptionIndex = index
                    updateSelectionUI()
                }

                cardViews.add(cardView)
                layoutOptionsGroup?.addView(cardView)
            }

            updateSelectionUI()

            btnPrev.visibility = if (total > 1) View.VISIBLE else View.GONE
            btnPrev.isEnabled = currentIndex > 0
            btnPrev.alpha = if (currentIndex > 0) 1.0f else 0.45f
            btnSkip.text = if (currentIndex < total - 1) "Skip for Now →" else "Close"

            btnPrimary.setOnClickListener {
                if (isViewer) {
                    dialog.dismiss()
                    ActionRestrictedDialog.newInstance(
                        treeId = treeId,
                        treeName = currentTreeName,
                        actionAttempted = "Update Family Connection"
                    ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
                    return@setOnClickListener
                }

                val chosen = currentOptions.getOrNull(selectedOptionIndex) ?: currentOptions[0]
                if (chosen.actionType == com.example.btproject2.engine.ConflictScanner.ResolutionActionType.INSPECT_PATH &&
                    item.relatedPersonId.isNotBlank()
                ) {
                    dialog.dismiss()
                    val intent = Intent(this, RelationshipPathActivity::class.java).apply {
                        putExtra("personAId", item.personId)
                        putExtra("personBId", item.relatedPersonId)
                        putExtra("TREE_ID", treeId)
                    }
                    startActivity(intent)
                    return@setOnClickListener
                }
                if (chosen.actionType == com.example.btproject2.engine.ConflictScanner.ResolutionActionType.EDIT_PROFILE ||
                    chosen.actionType == com.example.btproject2.engine.ConflictScanner.ResolutionActionType.INSPECT_PATH
                ) {
                    dialog.dismiss()
                    val relatedExists = item.relatedPersonId.isNotBlank() &&
                        allPersonsList.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, item.relatedPersonId) }
                    val targetPersonId = if (
                        item.type != "broken_link" &&
                        item.field == "motherId" &&
                        chosen.id.contains("mother") &&
                        relatedExists
                    ) {
                        item.relatedPersonId
                    } else {
                        item.personId
                    }
                    val intent = Intent(this, EditMemberActivity::class.java).apply {
                        putExtra("personId", targetPersonId)
                        putExtra("TREE_ID", treeId)
                        putExtra("isViewer", isViewer)
                    }
                    startActivity(intent)
                    return@setOnClickListener
                }

                val bridgeBreakRes = com.example.btproject2.engine.MasterClanBridgeGuard.checkResolutionAction(
                    tree = currentTree,
                    currentMembers = allPersonsList,
                    conflict = item,
                    option = chosen
                )
                if (bridgeBreakRes != null) {
                    dialog.dismiss()
                    com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                        activity = this,
                        result = bridgeBreakRes,
                        firestoreHelper = firestoreHelper
                    )
                    return@setOnClickListener
                }

                btnPrimary.isEnabled = false
                btnPrimary.text = "⏳ Applying Resolution..."
                firestoreHelper.executeResolutionAction(
                    conflict = item,
                    option = chosen,
                    allPersons = allPersonsList,
                    onSuccess = { updatedPerson ->
                        runOnUiThread {
                            if (updatedPerson != null) {
                                allPersonsList = allPersonsList.map { if (it.id == updatedPerson.id) updatedPerson else it }
                            }
                            activeConflicts.removeAt(currentIndex)
                            KinTraceAlert.conflict(this, "Resolution Applied", "${chosen.title} saved successfully.")
                            refreshCanvasAfterRepair()
                            renderCurrentStep()
                        }
                    },
                    onFailure = { err ->
                        runOnUiThread {
                            btnPrimary.isEnabled = true
                            btnPrimary.text = "✨ Apply: ${chosen.title}"
                            KinTraceAlert.warning(this, "Could Not Save", err.message ?: "Please try again.")
                        }
                    }
                )
            }

            btnSecondary.setOnClickListener {
                if (isViewer) {
                    dialog.dismiss()
                    ActionRestrictedDialog.newInstance(
                        treeId = treeId,
                        treeName = currentTreeName,
                        actionAttempted = "Edit Family Member"
                    ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
                    return@setOnClickListener
                }
                dialog.dismiss()
                val intent = Intent(this, EditMemberActivity::class.java).apply {
                    putExtra("personId", item.personId)
                    putExtra("TREE_ID", treeId)
                    putExtra("isViewer", isViewer)
                }
                startActivity(intent)
            }
        }

        btnPrev.setOnClickListener {
            if (currentIndex > 0) {
                currentIndex--
                renderCurrentStep()
            }
        }

        btnSkip.setOnClickListener {
            if (currentIndex < activeConflicts.size - 1) {
                currentIndex++
                renderCurrentStep()
            } else {
                dialog.dismiss()
            }
        }

        btnFixAll.setOnClickListener {
            if (isViewer) {
                dialog.dismiss()
                ActionRestrictedDialog.newInstance(
                    treeId = treeId,
                    treeName = currentTreeName,
                    actionAttempted = "Auto-Clean Family Connections"
                ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
                return@setOnClickListener
            }
            val fixable = activeConflicts.filter { it.canAutoFix }
            if (fixable.isEmpty()) {
                KinTraceAlert.show(this, "Please open the member's page to review birth dates.")
                return@setOnClickListener
            }
            btnFixAll.isEnabled = false
            btnFixAll.text = "⏳ Fixing..."
            btnPrimary.isEnabled = false
            firestoreHelper.autoRepairAllConflicts(
                conflicts = fixable,
                allPersons = allPersonsList,
                onSuccess = {
                    runOnUiThread {
                        activeConflicts.removeAll(fixable.toSet())
                        refreshCanvasAfterRepair()
                        renderCurrentStep()
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        btnFixAll.isEnabled = true
                        btnFixAll.text = "✨ Fix All at Once"
                        btnPrimary.isEnabled = true
                        KinTraceAlert.warning(this, "Auto-Fix Failed", err.message ?: "Please try again.")
                    }
                }
            )
        }

        renderCurrentStep()
        dialog.show()
    }

    // ══════════════════════════════════════════════════════════════════
    // Automatic Profile Reveal Modal with Photos & Document Proofs
    // ══════════════════════════════════════════════════════════════════
    private var tutorialSelectedPersonId: String? = null

    fun openTutorialFounderProfile() {
        if (activeProfileDialog == null && !isFinishing && !isDestroyed) {
            val targetId = tutorialSelectedPersonId
                ?: treeView.getFirstVisiblePersonId()
                ?: allPersonsList.firstOrNull()?.id
            if (targetId != null) {
                showMemberProfileDialog(targetId)
            }
        }
    }

    fun closeTutorialProfileDialog() {
        if (!isFinishing && !isDestroyed) {
            val spotlightView = com.example.btproject2.utils.KinTraceSpotlightManager.getActiveSpotlightView()
            val activityRoot = findViewById<ViewGroup>(android.R.id.content)
            if (spotlightView != null && activityRoot != null && spotlightView.parent !== activityRoot) {
                try {
                    (spotlightView.parent as? ViewGroup)?.removeView(spotlightView)
                    activityRoot.addView(
                        spotlightView,
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    )
                    spotlightView.bringToFront()
                } catch (_: Exception) {}
            }

            activeProfileDialog?.let { dialog ->
                dialog.setOnDismissListener(null)
                if (dialog.isShowing) {
                    dialog.dismiss()
                }
            }
            activeProfileDialog = null
            activeProfilePersonId = null
        }
    }

    fun getActiveProfileDialog(): android.app.Dialog? = activeProfileDialog

    private fun showMemberProfileDialog(personId: String) {
        if (isFinishing || isDestroyed) return
        val person = allPersonsList.find { it.id == personId } ?: return
        activeProfileDialog?.let { prevDialog ->
            if (prevDialog.isShowing) {
                prevDialog.setOnDismissListener(null)
                prevDialog.dismiss()
            }
        }
        activeProfilePersonId = personId
        treeView.setAdoptiveFocusPerson(personId)

        val dialogView = layoutInflater.inflate(R.layout.dialog_tree_member_profile, null)
        val dialog = com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setView(dialogView)
            .create()

        activeProfileDialog = dialog
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setWindowAnimations(android.R.style.Animation_Dialog)

        // Find views
        val btnClose = dialogView.findViewById<TextView>(R.id.btnProfileClose)
        btnClose.setOnClickListener {
            dialog.dismiss()
        }
        val ivPhoto = dialogView.findViewById<ImageView>(R.id.ivProfilePhoto)
        val tvAvatar = dialogView.findViewById<TextView>(R.id.tvProfileAvatar)
        val btnChangePhoto = dialogView.findViewById<TextView>(R.id.btnProfileChangePhoto)

        val tvFullName = dialogView.findViewById<TextView>(R.id.tvProfileFullName)
        val tvSubtitle = dialogView.findViewById<TextView>(R.id.tvProfileSubtitle)
        val tvKinshipBadge = dialogView.findViewById<TextView>(R.id.tvProfileKinshipBadge)
        val tvAgeBadge = dialogView.findViewById<TextView>(R.id.tvProfileAgeBadge)
        val tvSexBadge = dialogView.findViewById<TextView>(R.id.tvProfileSexBadge)
        val btnSetAsFocal = dialogView.findViewById<TextView>(R.id.btnProfileSetAsFocal)

        val tvBirth = dialogView.findViewById<TextView>(R.id.tvProfileBirth)
        val tvParents = dialogView.findViewById<TextView>(R.id.tvProfileParents)
        val tvSpouse = dialogView.findViewById<TextView>(R.id.tvProfileSpouse)

        val tvVerificationBadge = dialogView.findViewById<TextView>(R.id.tvProfileVerificationBadge)
        val layoutDocsContainer = dialogView.findViewById<LinearLayout>(R.id.layoutProfileDocsContainer)
        val tvNoDocs = dialogView.findViewById<TextView>(R.id.tvProfileNoDocs)
        val btnAttachDoc = dialogView.findViewById<TextView>(R.id.btnProfileAttachDoc)

        val tvVoiceBadge = dialogView.findViewById<TextView>(R.id.tvProfileVoiceBadge)
        val layoutVoiceContainer = dialogView.findViewById<LinearLayout>(R.id.layoutProfileVoiceContainer)
        val tvNoVoice = dialogView.findViewById<TextView>(R.id.tvProfileNoVoice)
        val btnRecordVoice = dialogView.findViewById<TextView>(R.id.btnProfileRecordVoice)

        val btnAddChild = dialogView.findViewById<TextView>(R.id.btnProfileAddChild)
        val btnEdit = dialogView.findViewById<TextView>(R.id.btnProfileEdit)
        val btnFullDetail = dialogView.findViewById<TextView>(R.id.btnProfileFullDetail)

        // Bind Avatar with unified Direction A Gender Medallion & Framed Portrait
        com.example.btproject2.utils.GenderMedallionPalette.bindAvatarMedallion(
            context = this,
            textView = tvAvatar,
            photoView = ivPhoto,
            person = person,
            sizeDp = 64,
            strokeDp = 2.6f
        )

        btnChangePhoto.setOnClickListener {
            activeProfilePersonId = person.id
            photoPickerLauncher.launch("image/*")
        }

        // Names & Status
        val fullNameStr = "${person.firstName} ${person.middleName} ${person.lastName} ${person.suffix}".replace(Regex("\\s+"), " ").trim()
        tvFullName.text = fullNameStr

        val focalPerson = allPersonsList.find { it.id == focalPedigreePersonId }
        val kinshipTitle = if (person.id == focalPedigreePersonId) {
            "\u2605 YOU (SELF)"
        } else {
            KinshipTitleHelper.resolveTitle(person, focalPerson, allPersonsList)
        }
        val kinshipSubtitle = if (person.id == focalPedigreePersonId) {
            "Focal Center (${person.firstName})"
        } else {
            KinshipTitleHelper.resolveSubtitle(person, focalPerson, allPersonsList)
        }

        val spouseObj = allPersonsList.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, person.spouseId) }
            ?: allPersonsList.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, person.id) }

        val roleForMask = if (isViewer) com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER else com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR
        val shouldHideBirth = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(person, treePrivacy, roleForMask)
        val shouldHideDeceased = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, roleForMask)

        tvKinshipBadge?.text = if (!person.isLiving && !shouldHideDeceased) "🕊️ $kinshipTitle" else kinshipTitle
        val livingStr = if (!shouldHideDeceased) {
            if (person.isLiving) "Living" else "🕊️ Deceased"
        } else "Protected"
        val effectiveCivilStatus = if (spouseObj != null) {
            if (!shouldHideDeceased && (!spouseObj.isLiving || spouseObj.deathDate.isNotBlank()) && person.isLiving) "Widowed" else "Married"
        } else {
            person.maritalStatus.ifEmpty { "Single" }
        }
        tvSubtitle.text = "$kinshipSubtitle · $effectiveCivilStatus · $livingStr"
        if (!person.isLiving && !shouldHideDeceased) {
            tvSubtitle.setTextColor(resources.getColor(R.color.text_secondary, null))
        } else {
            tvSubtitle.setTextColor(resources.getColor(R.color.mint_text, null))
        }

        val btnToggleVital = dialogView.findViewById<TextView?>(R.id.btnProfileToggleVitalStatus)
        if (shouldHideDeceased || isViewer) {
            btnToggleVital?.visibility = View.GONE
        } else {
            btnToggleVital?.visibility = View.VISIBLE
            btnToggleVital?.text = if (person.isLiving) "🕊️ Mark as Deceased" else "🌱 Mark as Living"
            btnToggleVital?.setOnClickListener {
                showQuickVitalStatusDialog(person)
            }
        }

                val isCurrentFocal = person.id == focalPedigreePersonId
        btnSetAsFocal?.text = if (isCurrentFocal) {
            "\uD83C\uDFAF Center on ${person.firstName} (Current Perspective)"
        } else {
            "\uD83C\uDFAF Center & View Tree from ${person.firstName}"
        }
        btnSetAsFocal?.setOnClickListener {
            focalPedigreePersonId = person.id
            val idx = allPersonsList.indexOfFirst { it.id == person.id }
            if (idx >= 0) spinnerPedigreeFocal.setSelection(idx)
            treeView.setMode(currentMode, highlightPathIds, mrcaId, focalPedigreePersonId)
            treeView.post {
                treeView.centerOnPerson(person.id, animate = true)
            }
            updateFocalChipUI()
            updateFocalResetButton()
            KinTraceAlert.show(this, "Tree perspective centered on ${person.firstName}")
            dialog.dismiss()
        }

        // Direction 1 Tap-a-Person Shortcut: Open / Fold Connected Family Tree right from this parent's profile!
        val layoutConnectedClanCard = dialogView.findViewById<LinearLayout?>(R.id.layoutProfileConnectedClanCard)
        val tvConnectedClanTitle = dialogView.findViewById<TextView?>(R.id.tvProfileConnectedClanTitle)
        val tvConnectedClanSub = dialogView.findViewById<TextView?>(R.id.tvProfileConnectedClanSub)
        val btnConnectedClanToggle = dialogView.findViewById<TextView?>(R.id.btnProfileConnectedClanToggle)
        val matchedClan = if (::treeView.isInitialized && currentMode == "MAIN") {
            treeView.getConnectedClanForPerson(person.id)
        } else null
        if (matchedClan != null && layoutConnectedClanCard != null && btnConnectedClanToggle != null) {
            val isDark = ThemePreferences.isDarkTheme(this)
            val dp = resources.displayMetrics.density
            val isCopper = matchedClan.isHomeClan || matchedClan.attachSide == TreeGridLayoutEngine.WingSide.LEFT
            val accentCol = Color.parseColor(
                when {
                    isCopper && isDark -> "#D98344"
                    isCopper -> "#B55B18"
                    isDark -> "#56B89A"
                    else -> "#1F7A63"
                }
            )
            tvConnectedClanTitle?.text = "${matchedClan.surname} Family Tree"
            tvConnectedClanSub?.text = if (matchedClan.isOpen) {
                "${matchedClan.memberCount} relatives · Currently open on the tree"
            } else {
                "${matchedClan.memberCount} relatives · Parents, grandparents & siblings"
            }
            btnConnectedClanToggle.text = if (matchedClan.isOpen) "Fold Tree" else "Open Tree ▸"
            btnConnectedClanToggle.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 999f * dp
                setColor(accentCol)
            }
            btnConnectedClanToggle.setOnClickListener {
                treeView.toggleConnectedClan(matchedClan)
                dialog.dismiss()
            }
            layoutConnectedClanCard.visibility = View.VISIBLE
        } else {
            layoutConnectedClanCard?.visibility = View.GONE
        }

        // Scenario 5 Shortcut: Switch between Multiple Unmarried Co-Parents right from this parent's profile!
        val layoutExtraCoCard = dialogView.findViewById<LinearLayout?>(R.id.layoutProfileExtraCoParentCard)
        val tvExtraCoTitle = dialogView.findViewById<TextView?>(R.id.tvProfileExtraCoParentTitle)
        val tvExtraCoSub = dialogView.findViewById<TextView?>(R.id.tvProfileExtraCoParentSub)
        val btnExtraCoSwitch = dialogView.findViewById<TextView?>(R.id.btnProfileExtraCoParentSwitch)
        val matchedCoWing = if (::treeView.isInitialized && currentMode == "MAIN") {
            treeView.getExtraCoParentWingForPerson(person.id)
        } else null
        if (matchedCoWing != null && matchedCoWing.entries.size >= 2 && layoutExtraCoCard != null && btnExtraCoSwitch != null) {
            val isDark = ThemePreferences.isDarkTheme(this)
            val dp = resources.displayMetrics.density
            val activePartner = matchedCoWing.entries.getOrNull(matchedCoWing.activeIndex)?.otherParent
            val activeName = activePartner?.firstName ?: "Partner"
            tvExtraCoTitle?.text = "Unmarried Co-Parents (${matchedCoWing.entries.size})"
            tvExtraCoSub?.text = "Currently showing $activeName · Tap to switch partner"
            btnExtraCoSwitch.text = "Switch ▸"
            btnExtraCoSwitch.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 999f * dp
                setColor(Color.parseColor(if (isDark) "#56B89A" else "#1F7A63"))
            }
            btnExtraCoSwitch.setOnClickListener {
                dialog.dismiss()
                if (matchedCoWing.entries.size == 2) {
                    treeView.selectExtraCoParentIndex(matchedCoWing.hubPersonId, (matchedCoWing.activeIndex + 1) % 2)
                } else {
                    showExtraCoParentQuickJumpDialog(matchedCoWing)
                }
            }
            layoutExtraCoCard.visibility = View.VISIBLE
        } else {
            layoutExtraCoCard?.visibility = View.GONE
        }

        // Direction 1 Subtle Shield: Age & Sex Badges
        if (shouldHideBirth) {
            tvAgeBadge.text = "🔒 Private"
            tvAgeBadge.setTextColor(resources.getColor(R.color.gold_accent, null))
        } else {
            val ageStr = DocumentHelper.calculateAge(person.birthDate, person.deathDate, person.isLiving)
            tvAgeBadge.text = ageStr.ifEmpty { "Age N/A" }
            tvAgeBadge.setTextColor(resources.getColor(R.color.gold_accent, null))
        }
        val isFem = person.gender.equals("Female", ignoreCase = true)
        tvSexBadge.text = "${person.gender} ${if (isFem) "♀" else "♂"}"
        tvSexBadge.setTextColor(if (isFem) resources.getColor(R.color.pink, null) else resources.getColor(R.color.emerald_accent, null))

        // Vital details: Direction 1 Subtle Shield
        if (shouldHideBirth) {
            tvBirth.text = "🔒 Hidden by Owner"
            tvBirth.setTextColor(resources.getColor(R.color.text_hint, null))
            tvBirth.setTypeface(null, android.graphics.Typeface.ITALIC)
        } else {
            val bDate = person.birthDate.ifEmpty { "Unknown" }
            val bPlace = if (person.birthPlace.isNotEmpty()) " · ${person.birthPlace}" else ""
            val birthOrderSummary = com.example.btproject2.engine.BirthOrderEngine.formatProfileBirthOrderLabel(person)
            val orderSuffix = if (birthOrderSummary.isNotEmpty()) " · $birthOrderSummary" else ""
            tvBirth.text = "$bDate$bPlace$orderSuffix"
            tvBirth.setTextColor(resources.getColor(R.color.text_primary, null))
            tvBirth.setTypeface(null, android.graphics.Typeface.NORMAL)
        }

        val fObj = com.example.btproject2.engine.FamilyLinkValidator.findPersonInList(person.fatherId, allPersonsList)
        val mObj = com.example.btproject2.engine.FamilyLinkValidator.findPersonInList(person.motherId, allPersonsList)
        val fName = fObj?.let { "${it.firstName} ${it.lastName}" }
        val mName = mObj?.let { "${it.firstName} ${it.lastName}" }
        val parentsText = when {
            fName != null && mName != null -> "$fName & $mName"
            fName != null -> fName
            mName != null -> mName
            else -> "None linked"
        }
        tvParents.text = parentsText

        val afObj = com.example.btproject2.engine.FamilyLinkValidator.findPersonInList(person.effectiveAdoptiveFatherId(), allPersonsList)
            ?.takeIf { fObj == null || !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, fObj.id) }
        val amObj = com.example.btproject2.engine.FamilyLinkValidator.findPersonInList(person.effectiveAdoptiveMotherId(), allPersonsList)
            ?.takeIf { mObj == null || !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, mObj.id) }
        val tvProfileAdoptiveParents = dialogView.findViewById<TextView?>(R.id.tvProfileAdoptiveParents)
        val btnProfileEditBioParents = dialogView.findViewById<TextView?>(R.id.btnProfileEditBioParents)
        val btnProfileManageAdoptiveParents = dialogView.findViewById<TextView?>(R.id.btnProfileManageAdoptiveParents)
        val rowProfileAdoptiveParents = dialogView.findViewById<View?>(R.id.rowProfileAdoptiveParents)
        val adoptiveNames = listOfNotNull(
            afObj?.let { ap ->
                val tie = com.example.btproject2.engine.RelativeAdoptionRuleEngine.classifyBiologicalTie(ap, person, allPersonsList)
                if (tie.isBloodRelated) "${ap.firstName} ${ap.lastName} (${tie.adopterRoleLabel.removePrefix("Biological ").trim()})"
                else "${ap.firstName} ${ap.lastName}"
            },
            amObj?.let { ap ->
                val tie = com.example.btproject2.engine.RelativeAdoptionRuleEngine.classifyBiologicalTie(ap, person, allPersonsList)
                if (tie.isBloodRelated) "${ap.firstName} ${ap.lastName} (${tie.adopterRoleLabel.removePrefix("Biological ").trim()})"
                else "${ap.firstName} ${ap.lastName}"
            }
        )
        val hasAdoptiveLinked = adoptiveNames.isNotEmpty()
        tvProfileAdoptiveParents?.text = if (hasAdoptiveLinked) adoptiveNames.joinToString(" & ") else "None (RA 11642)"
        if (isViewer && !hasAdoptiveLinked) {
            rowProfileAdoptiveParents?.visibility = View.GONE
        } else {
            rowProfileAdoptiveParents?.visibility = View.VISIBLE
        }

        val explicitMaritalSpouses = com.example.btproject2.engine.FamilyLinkValidator.findExplicitMaritalSpouses(person, allPersonsList)
        val unmarriedCoParents = com.example.btproject2.engine.FamilyLinkValidator.findUnmarriedCoParents(person, allPersonsList)
        val roleForMaskSp = if (isViewer) com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER else com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR
        val hideDeceasedSp = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, roleForMaskSp)

        val spName = if (explicitMaritalSpouses.size > 1) {
            explicitMaritalSpouses.joinToString(" · ") { sp ->
                val isPrimary = com.example.btproject2.engine.FamilyLinkValidator.isSameId(sp.id, person.spouseId)
                val tag = when {
                    isPrimary -> ""
                    !hideDeceasedSp && (!sp.isLiving || sp.deathDate.isNotBlank()) -> " (Late)"
                    else -> " (Former)"
                }
                "${com.example.btproject2.utils.TreePrivacyPolicyEngine.displayShortNameFor(sp, treePrivacy, roleForMaskSp)}$tag"
            }
        } else {
            val onlySpouse = spouseObj?.takeIf {
                com.example.btproject2.engine.FamilyLinkValidator.isExplicitMaritalPartner(person, it)
            } ?: explicitMaritalSpouses.firstOrNull()
            onlySpouse?.let { sp ->
                com.example.btproject2.utils.TreePrivacyPolicyEngine.displayShortNameFor(sp, treePrivacy, roleForMaskSp)
            } ?: "Not documented"
        }
        tvSpouse.text = spName

        val rowProfileCoParent = dialogView.findViewById<View?>(R.id.rowProfileCoParent)
        val tvProfileCoParentLabel = dialogView.findViewById<TextView?>(R.id.tvProfileCoParentLabel)
        val tvProfileCoParent = dialogView.findViewById<TextView?>(R.id.tvProfileCoParent)
        if (unmarriedCoParents.isNotEmpty()) {
            rowProfileCoParent?.visibility = View.VISIBLE
            tvProfileCoParentLabel?.text = if (unmarriedCoParents.size > 1) "Co-Parents:" else "Co-Parent:"
            tvProfileCoParent?.text = unmarriedCoParents.joinToString(" · ") { cp ->
                val cpName = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayShortNameFor(cp, treePrivacy, roleForMaskSp)
                "$cpName (Unmarried)"
            }
            rowProfileCoParent?.setOnClickListener {
                val target = unmarriedCoParents.firstOrNull() ?: return@setOnClickListener
                dialog.dismiss()
                showMemberProfileDialog(target.id)
            }
        } else {
            rowProfileCoParent?.visibility = View.GONE
            rowProfileCoParent?.setOnClickListener(null)
        }

        // Documents & Verification Badge
        renderProfileDocuments(person, layoutDocsContainer, tvNoDocs, tvVerificationBadge)
        renderProfileVoiceCapsules(person, layoutVoiceContainer, tvNoVoice, tvVoiceBadge, btnRecordVoice)

        val btnAddSpouse = dialogView.findViewById<TextView?>(R.id.btnProfileAddSpouse)
        val rowProfileSpouse = dialogView.findViewById<View?>(R.id.rowProfileSpouse)
        val rowProfileParents = dialogView.findViewById<View?>(R.id.rowProfileParents)

        if (isViewer) {
            btnChangePhoto.visibility = View.GONE
            btnAttachDoc.visibility = View.GONE
            btnRecordVoice.visibility = View.GONE
            btnEdit.visibility = View.GONE
            btnAddChild.visibility = View.GONE
            btnAddSpouse?.visibility = View.GONE
            btnToggleVital?.visibility = View.GONE
            tvSubtitle.setOnClickListener {
                dialog.dismiss()
                ActionRestrictedDialog.newInstance(
                    treeId = treeId,
                    treeName = currentTreeName,
                    actionAttempted = "Modify Vital Status"
                ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
            }
            rowProfileSpouse?.setOnClickListener {
                dialog.dismiss()
                ActionRestrictedDialog.newInstance(
                    treeId = treeId,
                    treeName = currentTreeName,
                    actionAttempted = "Modify Spouse Connection"
                ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
            }
            rowProfileParents?.setOnClickListener {
                dialog.dismiss()
                ActionRestrictedDialog.newInstance(
                    treeId = treeId,
                    treeName = currentTreeName,
                    actionAttempted = "Modify Parent Connection"
                ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
            }
        } else {
            tvSubtitle.setOnClickListener {
                showQuickVitalStatusDialog(person)
            }
            btnChangePhoto.visibility = View.VISIBLE
            btnAttachDoc.visibility = View.VISIBLE
            btnRecordVoice.visibility = View.VISIBLE
            btnEdit.visibility = View.VISIBLE
            btnAddChild.visibility = View.VISIBLE
            btnAddSpouse?.visibility = View.VISIBLE
            btnProfileEditBioParents?.visibility = View.VISIBLE
            btnProfileManageAdoptiveParents?.visibility = View.VISIBLE
            btnProfileManageAdoptiveParents?.text = if (hasAdoptiveLinked) "Manage" else "+ Link"
            btnProfileEditBioParents?.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(this, EditMemberActivity::class.java).apply {
                    putExtra("personId", person.id)
                    putExtra("TREE_ID", treeId)
                    putExtra("isViewer", isViewer)
                    putExtra(
                        com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.EXTRA_CHILD_MODE,
                        com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
                    )
                }
                startActivity(intent)
            }
            val openAdoptiveManager = {
                dialog.dismiss()
                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.openLinkAdoptiveParentForChildSheet(
                    activity = this,
                    child = person,
                    allMembers = allPersonsList,
                    treeId = treeId,
                    preferMotherSlot = null,
                    firestoreHelper = firestoreHelper
                ) { loadTree(refreshProfile = false) }
            }
            btnProfileManageAdoptiveParents?.setOnClickListener { openAdoptiveManager() }
            rowProfileAdoptiveParents?.setOnClickListener { openAdoptiveManager() }
            btnAttachDoc.setOnClickListener {
                activeProfilePersonId = person.id
                documentPickerLauncher.launch("*/*")
            }
            btnAddChild.setOnClickListener {
                dialog.dismiss()
                promptAddChildChoices(person.id)
            }
            btnAddSpouse?.setOnClickListener {
                dialog.dismiss()
                promptAddSpouse(person)
            }
            rowProfileSpouse?.setOnClickListener {
                dialog.dismiss()
                promptAddSpouse(person)
            }
            btnEdit.setOnClickListener {
                dialog.dismiss()
                val intent = Intent(this, EditMemberActivity::class.java).apply {
                    putExtra("personId", person.id)
                    putExtra("TREE_ID", treeId)
                    putExtra("isViewer", isViewer)
                }
                startActivity(intent)
            }
        }

        btnFullDetail.setOnClickListener {
            dialog.dismiss()
            val intent = Intent(this, MemberDetailActivity::class.java).apply {
                putExtra("personId", person.id)
                putExtra("TREE_ID", treeId)
                putExtra("isViewer", isViewer)
            }
            startActivity(intent)
        }

        dialogView.findViewById<TextView?>(R.id.btnProfileFamilyMoments)?.setOnClickListener {
            dialog.dismiss()
            val intent = Intent(this, FamilyMomentsActivity::class.java).apply {
                putExtra("TREE_ID", treeId)
                putExtra("PRETAG_PERSON_ID", person.id)
            }
            startActivity(intent)
        }

        dialog.setOnDismissListener {
            com.example.btproject2.utils.AudioTimeCapsuleEngine.stopAudio()
            if (activeProfileDialog === dialog) {
                activeProfileDialog = null
                if (activeProfilePersonId == person.id) {
                    activeProfilePersonId = null
                }
            }
            if (com.example.btproject2.utils.KinTraceSpotlightManager.isTourActive()) {
                com.example.btproject2.utils.KinTraceSpotlightManager.dismissActiveOverlay()
            }
        }

        dialog.show()
    }

    private fun showQuickVitalStatusDialog(person: Person) {
        if (person.isLiving) {
            val allPersons = allPersonsList.ifEmpty { FirestoreHelper.getCachedPersons(treeId).orEmpty() }
            com.example.btproject2.utils.LiveGuardMotionHelper.showMarkDeceasedLiveDialog(
                activity = this,
                person = person,
                allPersons = allPersons,
                initialDate = person.deathDate,
                initialPlace = person.deathPlace,
                firestoreHelper = firestoreHelper
            ) {
                activeProfileDialog?.setOnDismissListener(null)
                activeProfileDialog?.dismiss()
                activeProfileDialog = null
                activeProfilePersonId = person.id
                KinTraceAlert.show(this, "Marked as Deceased")
                loadTree(refreshProfile = true)
            }
        } else {
            val pName = "${person.firstName} ${person.lastName}".trim()
            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                .setTitle("Mark as Living")
                .setMessage("Are you sure you want to mark $pName as Living?\n\nThe recorded date and place of passing will be cleared, and if their spouse was marked as Widowed, their status will be restored to Married.")
                .setPositiveButton("Mark Living") { dialog, _ ->
                    firestoreHelper.updateVitalStatus(
                        personId = person.id,
                        isLiving = true,
                        deathDate = "",
                        deathPlace = "",
                        onSuccess = { updated ->
                            dialog.dismiss()
                            activeProfileDialog?.setOnDismissListener(null)
                            activeProfileDialog?.dismiss()
                            activeProfileDialog = null
                            activeProfilePersonId = person.id
                            KinTraceAlert.show(this, "Marked as Living")
                            loadTree(refreshProfile = true)
                        },
                        onFailure = { err ->
                            KinTraceAlert.show(this, "Failed to update: ${err.message}")
                        }
                    )
                }
                .setNegativeButton("Cancel") { dialog, _ -> dialog.dismiss() }
                .show()
        }
    }

    /**
     * Clear choices when user selects "Add Spouse" on a family member.
     * Follows the 9-step statutory validation and gatekeeping rules:
     * 1. Get profile details.
     * 2. Confirm not the same person.
     * 3. Calculate and validate ages from DOB.
     * 4. Check minimum spouse age.
     * 5. Apply gender policy.
     * 6. Check active spouse relationship.
     * 7. Check blood relationship & legal impediments.
     * 8. Block if any validation fails and display clear user-friendly message.
     * 9. Save and update display if all pass.
     */
    private fun promptAddSpouse(person: Person) {
        val personName = "${person.firstName} ${person.lastName}".trim()
        val existingSpouse = allPersonsList.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, person.spouseId) }
            ?: allPersonsList.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, person.id) }

        if (existingSpouse != null && existingSpouse.isLiving && person.maritalStatus.equals("Married", ignoreCase = true)) {
            val spouseName = "${existingSpouse.firstName} ${existingSpouse.lastName}".trim()
            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                .setTitle("Active Spouse Already Linked")
                .setMessage("Unable to add this person as a spouse because $personName already has an active spouse relationship with $spouseName.\n\nUnder Philippine law (Family Code Articles 35(4) and 40), bigamous or polygamous marriages are void from the beginning.")
                .setPositiveButton("View Spouse") { _, _ ->
                    showMemberProfileDialog(existingSpouse.id)
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        val choices = arrayOf(
            "Select Existing Family Member as Spouse",
            "Add New Member as Spouse"
        )

        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle("Add Spouse for $personName")
            .setItems(choices) { _, which ->
                when (which) {
                    0 -> promptSelectExistingMemberForSpouse(person)
                    1 -> {
                        val intent = Intent(this, AddMemberActivity::class.java).apply {
                            putExtra("presetSpouseId", person.id)
                            putExtra("TREE_ID", treeId)
                            putExtra("treeId", treeId)
                        }
                        startActivity(intent)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun promptSelectExistingMemberForSpouse(person: Person) {
        val personName = "${person.firstName} ${person.lastName}".trim()
        val effectiveTree = treeId.ifBlank { person.treeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this) } }
        val partition = com.example.btproject2.engine.MemberLinkingEligibilityEngine.evaluateCandidates(
            role = com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole.SPOUSE,
            draftPerson = person,
            allMembers = allPersonsList,
            currentSelectedId = person.spouseId
        )

        if (partition.eligible.isEmpty() && partition.restricted.isEmpty()) {
            KinTraceAlert.show(this, "No other members available in the tree.")
            return
        }

        val handleSpouseSelection: (Person) -> Unit = { candidate ->
            val effMDate = com.example.btproject2.engine.FamilyLinkValidator.resolveEffectiveMarriageDateForSpouseProposal(person, candidate)
            val treeMap = allPersonsList.associateBy { it.id }.toMutableMap()
            treeMap[person.id] = com.example.btproject2.engine.FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(person, candidate.id, effMDate)
            treeMap[candidate.id] = com.example.btproject2.engine.FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(candidate, person.id, effMDate)

            val serviceCheck = centralFamilyService.checkProposedRelationship(
                type = com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType.SPOUSE,
                primaryPersonId = person.id,
                secondaryPersonId = candidate.id,
                tree = treeMap
            )

            if (!serviceCheck.isAllowed) {
                val formattedError = com.example.btproject2.utils.SpouseValidationMessageHelper.formatErrorMessage(person, candidate, serviceCheck)
                val primaryMessage = com.example.btproject2.utils.SpouseValidationMessageHelper.getPrimaryErrorMessage(person, candidate, serviceCheck)

                val currentUserId = authHelper.getCurrentUserId().orEmpty()
                val notif = com.example.btproject2.utils.NotificationHelper.createValidationConflictNotification(
                    treeId = treeId,
                    userId = currentUserId,
                    memberName = personName,
                    conflictDetails = "Spouse link blocked: $primaryMessage"
                )
                firestoreHelper.addNotification(notif)

                val isOppositeSex = person.gender.isNotBlank() && candidate.gender.isNotBlank() &&
                    !person.gender.equals(candidate.gender, ignoreCase = true)
                val coCheck = if (isOppositeSex) {
                    val f = if (person.gender.equals("Male", ignoreCase = true)) person else candidate
                    val m = if (person.gender.equals("Female", ignoreCase = true)) person else candidate
                    com.example.btproject2.engine.FamilyLinkValidator.validateCoParents(f, m, allPersonsList)
                } else null
                val canRecordBioChild = coCheck != null &&
                    !coCheck.isValid &&
                    com.example.btproject2.engine.FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck)

                val modalBuilder = com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                    .setTitle(if (canRecordBioChild) "Legal Marriage Blocked (Art. 37 / 38)" else "Cannot Link Spouse")
                    .setMessage(formattedError)
                if (canRecordBioChild) {
                    modalBuilder.setPositiveButton("Record Biological Child Instead") { _, _ ->
                        com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.startAddMemberActivity(
                            context = this,
                            result = com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.BiologicalParentSelectionResult(
                                choice = com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CoParentChoice.ANOTHER_PERSON,
                                primaryParent = person,
                                otherParent = candidate,
                                isAdoptive = false
                            ),
                            treeId = effectiveTree,
                            launcher = null
                        )
                    }
                    modalBuilder.setNegativeButton("Understood", null)
                } else {
                    modalBuilder.setPositiveButton("Understood", null)
                }
                modalBuilder.show()
            } else {
                val commitSpouseLink: (Person) -> Unit = { persisted ->
                    firestoreHelper.updateSpouse(
                        person.id,
                        persisted.id,
                        "Married",
                        onSuccess = {
                            val currentUserId = authHelper.getCurrentUserId().orEmpty()
                            val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                            firestoreHelper.logActivity(
                                treeId = treeId,
                                userId = currentUserId,
                                userName = currentUserName,
                                type = "LINK",
                                description = "Linked ${person.firstName} ${person.lastName} and ${persisted.firstName} ${persisted.lastName} as spouses",
                                targetId = person.id,
                                targetName = personName
                            )
                            KinTraceAlert.show(this, "Spouse relationship successfully saved!")
                            loadTree(refreshProfile = true)
                        },
                        onFailure = { err ->
                            KinTraceAlert.show(this, "Failed to save spouse: ${err.message}")
                        }
                    )
                }
                if (com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.isDraftPersonId(candidate.id)) {
                    firestoreHelper.addPerson(
                        candidate.copy(id = ""),
                        onSuccess = { savedId ->
                            val saved = candidate.copy(id = savedId)
                            allPersonsList = (allPersonsList.filterNot { it.id == candidate.id } + saved).distinctBy { it.id }
                            commitSpouseLink(saved)
                        },
                        onFailure = { err ->
                            KinTraceAlert.show(this, "Failed to create spouse: ${err.message}")
                        }
                    )
                } else {
                    commitSpouseLink(candidate)
                }
            }
        }

        val defaultSpouseGender = if (person.gender.equals("Male", ignoreCase = true)) "Female" else "Male"
        val sheet = com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.newInstance(
            roleKind = com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.RoleKind.SPOUSE,
            treeId = effectiveTree,
            selectedPersonId = person.spouseId,
            defaultSpouseGender = defaultSpouseGender
        ).apply {
            this.eligibilityPartition = partition
            this.allTreeMembers = allPersonsList
            this.draftSubjectPerson = person
            this.deferPersistence = true
            this.validateBeforeImmediateCommit = true
            this.candidates = partition.eligible.map { it.person }
            this.skipButtonLabel = "Cancel"
            this.onRecordBiologicalChildInstead = { otherPartner ->
                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.startAddMemberActivity(
                    context = this@InteractiveTreeActivity,
                    result = com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.BiologicalParentSelectionResult(
                        choice = com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CoParentChoice.ANOTHER_PERSON,
                        primaryParent = person,
                        otherParent = otherPartner,
                        isAdoptive = false
                    ),
                    treeId = effectiveTree,
                    launcher = null
                )
            }
            this.onMemberPicked = { picked ->
                if (picked != null) {
                    handleSpouseSelection(picked)
                }
            }
            this.onQuickCreated = { created ->
                handleSpouseSelection(created)
            }
        }
        sheet.show(supportFragmentManager, com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.TAG)
    }
    private fun promptAddChildChoices(parentId: String) {
        val parent = allPersonsList.find { it.id == parentId }
        val parentName = parent?.standardDisplayName?.takeIf { it.isNotBlank() } ?: "this member"

        if (parent != null) {
            com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.showAddChildConnectionDialog(
                context = this,
                parent = parent,
                allMembers = allPersonsList,
                treeId = treeId,
                onAddSpouseOfExistingChild = {
                    promptSelectChildForSpouse(parentId, parentName)
                },
                onAdoptExistingRelative = { adopter ->
                    com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.openAdoptExistingRelativeSheet(
                        activity = this,
                        adopter = adopter,
                        allMembers = allPersonsList,
                        treeId = treeId,
                        firestoreHelper = firestoreHelper
                    ) { loadTree(refreshProfile = false) }
                }
            )
            return
        }

        val intent = Intent(this, AddMemberActivity::class.java).apply {
            putExtra("presetParentId", parentId)
            putExtra(
                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.EXTRA_CHILD_MODE,
                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
            )
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
        }
        startActivity(intent)
    }

    private fun promptSelectChildForSpouse(parentId: String, parentName: String) {
        val children = allPersonsList.filter {
            com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.fatherId, parentId) ||
            com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.motherId, parentId) ||
            it.hasAdoptiveParent(parentId)
        }

        if (children.isEmpty()) {
            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                .setTitle("No Registered Children")
                .setMessage("$parentName does not have any children registered in the family tree yet.\n\nUnder Philippine law and genealogical rules, a son-in-law or daughter-in-law must be connected as the spouse of an existing child. They must never be connected directly as a biological child of the parent-in-law.\n\nPlease add a child to $parentName first.")
                .setPositiveButton("Add Child First") { _, _ ->
                    val parentObj = allPersonsList.find { it.id == parentId }
                    if (parentObj != null) {
                        com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.startBiologicalChildFlow(
                            context = this,
                            parent = parentObj,
                            allMembers = allPersonsList,
                            treeId = treeId
                        )
                    } else {
                        val intent = Intent(this, AddMemberActivity::class.java).apply {
                            putExtra("presetParentId", parentId)
                            putExtra(
                                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.EXTRA_CHILD_MODE,
                                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
                            )
                            putExtra("TREE_ID", treeId)
                            putExtra("treeId", treeId)
                        }
                        startActivity(intent)
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        val childNames = children.map { child ->
            val spouseNote = if (!child.spouseId.isNullOrBlank()) {
                val sp = allPersonsList.find { it.id == child.spouseId }
                val spName = sp?.standardDisplayName?.takeIf { it.isNotBlank() } ?: "existing spouse"
                val isWidowed = sp != null && (!sp.isLiving || sp.deathDate.isNotBlank())
                if (isWidowed) " (Widowed · Late spouse: $spName)" else " (Married to $spName)"
            } else ""
            "${child.standardDisplayName}$spouseNote"
        }.toTypedArray()

        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle("Select Existing Child of $parentName")
            .setItems(childNames) { _, which ->
                val selectedChild = children[which]
                if (!selectedChild.spouseId.isNullOrBlank()) {
                    val sp = allPersonsList.find { it.id == selectedChild.spouseId }
                    val isActiveMarriage = sp != null && sp.isLiving && sp.deathDate.isBlank() &&
                        selectedChild.maritalStatus.equals("Married", ignoreCase = true)
                    if (isActiveMarriage) {
                        val spName = "${sp?.firstName.orEmpty()} ${sp?.lastName.orEmpty()}".trim().ifEmpty { "another spouse" }
                        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                            .setTitle("Child Already Married")
                            .setMessage("Unable to add this person as a spouse because one member already has an active spouse relationship.\n\n${selectedChild.firstName} ${selectedChild.lastName} is already married to $spName (Philippine Family Code Articles 35(4) and 40).")
                            .setPositiveButton("Understood", null)
                            .show()
                        return@setItems
                    }
                }

                val intent = Intent(this, AddMemberActivity::class.java).apply {
                    putExtra("presetSpouseId", selectedChild.id)
                    putExtra("isChildSpouseMode", true)
                    putExtra("inLawParentId", parentId)
                    putExtra("TREE_ID", treeId)
                    putExtra("treeId", treeId)
                }
                startActivity(intent)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showFormerSpouseQuickJumpDialog(wing: TreeGridLayoutEngine.FormerSpouseWingSpec) {
        val hub = allPersonsList.find { it.id == wing.hubPersonId }
        val hubName = hub?.standardDisplayName?.takeIf { it.isNotBlank() } ?: "Member"
        val items = wing.entries.mapIndexed { idx, entry ->
            val icon = if (entry.unionKind == TreeGridLayoutEngine.UnionKind.WIDOWED) "†" else "×"
            val name = entry.person.standardDisplayName.ifBlank {
                "${entry.person.firstName} ${entry.person.lastName}".trim()
            }
            val kidStr = if (entry.childCount == 1) "1 child" else "${entry.childCount} children"
            val activeMark = if (idx == wing.activeIndex && wing.isExpanded) "  ✓" else ""
            "$icon $name — ${entry.smartLabel} ($kidStr)$activeMark"
        }.toTypedArray()

        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle("Former Spouses of $hubName")
            .setItems(items) { _, which ->
                treeView.selectFormerSpouseIndex(wing.hubPersonId, which)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showExtraCoParentQuickJumpDialog(wing: TreeGridLayoutEngine.ExtraCoParentWingSpec) {
        val hub = allPersonsList.find { it.id == wing.hubPersonId }
        val hubName = hub?.standardDisplayName?.takeIf { it.isNotBlank() } ?: "Member"
        val items = wing.entries.mapIndexed { idx, entry ->
            val name = entry.otherParent.standardDisplayName.ifBlank {
                "${entry.otherParent.firstName} ${entry.otherParent.lastName}".trim()
            }
            val kidStr = if (entry.sharedChildCount == 1) "1 shared child" else "${entry.sharedChildCount} shared children"
            val clanHint = if (entry.hasFamilyClan && entry.clanSurname.isNotBlank()) " · ${entry.clanSurname} Tree" else ""
            val activeMark = if (idx == wing.activeIndex) "  ✓" else ""
            "$name ($kidStr$clanHint)$activeMark"
        }.toTypedArray()

        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle("Unmarried Co-Parents of $hubName")
            .setItems(items) { _, which ->
                treeView.selectExtraCoParentIndex(wing.hubPersonId, which)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun renderProfileDocuments(
        person: Person,
        container: LinearLayout,
        tvNoDocs: TextView,
        badge: TextView
    ) {
        container.removeAllViews()
        val docs = person.documents

        if (docs.isEmpty()) {
            tvNoDocs.visibility = View.VISIBLE
            badge.text = "⚠️ Unverified"
            badge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.audit_warning_text))
            badge.setBackgroundResource(R.drawable.badge_pill_dark)
        } else {
            tvNoDocs.visibility = View.GONE
            badge.text = "✓ Verified (${docs.size} Docs)"
            badge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.status_mint_text))
            badge.setBackgroundResource(R.drawable.badge_pill_dark)

            docs.forEach { doc ->
                val docView = layoutInflater.inflate(R.layout.item_attached_document, container, false)
                val tvName = docView.findViewById<TextView>(R.id.tvDocName)
                val tvCat = docView.findViewById<TextView>(R.id.tvDocCategory)
                val tvMeta = docView.findViewById<TextView>(R.id.tvDocMeta)
                val btnView = docView.findViewById<TextView>(R.id.btnViewDoc)
                val btnDelete = docView.findViewById<TextView>(R.id.btnDeleteDoc)

                tvName.text = doc.name
                tvCat.text = doc.category
                tvMeta.text = doc.fileSize.ifEmpty { "Attached" }

                btnView.setOnClickListener {
                    DocumentHelper.openDocument(this, doc)
                }

                btnDelete.visibility = if (isViewer) View.GONE else View.VISIBLE
                btnDelete.setOnClickListener {
                    if (isViewer) {
                        KinTraceAlert.warning(this, "Read-Only Access", "Read-only Viewers cannot remove attached documents.")
                        return@setOnClickListener
                    }
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                        .setTitle("Remove Document")
                        .setMessage("Remove \"${doc.name}\" from ${person.firstName}'s profile?")
                        .setPositiveButton("Remove") { _, _ ->
                            val targetPersonId = person.id
                            firestoreHelper.removeDocument(targetPersonId, doc.id,
                                onSuccess = {
                                    KinTraceAlert.show(this, "Document removed")
                                    if (activeProfilePersonId == null) {
                                        activeProfilePersonId = targetPersonId
                                    }
                                    showMemberProfileDialog(targetPersonId)
                                },
                                onFailure = {
                                    KinTraceAlert.show(this, "Failed to remove: ${it.message}")
                                }
                            )
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }

                container.addView(docView)
            }
        }
    }

    private fun renderProfileVoiceCapsules(
        person: Person,
        container: LinearLayout,
        tvNoVoice: TextView,
        badge: TextView,
        btnRecordVoice: TextView
    ) {
        container.removeAllViews()
        val capsules = person.voiceCapsules
        val isPrem = currentTree?.isPremium == true || (currentTree?.effectiveQuota ?: 50) >= 200

        if (capsules.isEmpty()) {
            tvNoVoice.visibility = View.VISIBLE
            badge.text = if (isPrem) "0 Stories • Unlimited 👑" else "0 / 5 Free"
            badge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.text_hint))
        } else {
            tvNoVoice.visibility = View.GONE
            val count = capsules.size
            if (isPrem) {
                badge.text = "$count ${if (count == 1) "Story" else "Stories"} • Unlimited 👑"
                badge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.gold_accent))
            } else {
                badge.text = "$count / 5 Stories"
                if (count >= 5) {
                    badge.setTextColor(android.graphics.Color.parseColor("#F59E0B"))
                } else {
                    badge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.mint_text))
                }
            }

            capsules.forEach { capsule ->
                val capsuleView = layoutInflater.inflate(R.layout.item_voice_capsule, container, false)
                val btnPlay = capsuleView.findViewById<TextView>(R.id.btnPlayCapsule)
                val tvTitle = capsuleView.findViewById<TextView>(R.id.tvCapsuleTitle)
                val tvDuration = capsuleView.findViewById<TextView>(R.id.tvCapsuleDuration)
                val tvMeta = capsuleView.findViewById<TextView>(R.id.tvCapsuleMeta)
                val btnDelete = capsuleView.findViewById<TextView>(R.id.btnDeleteCapsule)

                tvTitle.text = capsule.title.ifBlank { "Family Story" }
                tvDuration.text = "🎙️ ${capsule.durationFormatted.ifBlank { "0:00" }}"
                tvMeta.text = listOfNotNull(
                    capsule.fileSizeFormatted.takeIf { it.isNotBlank() },
                    capsule.promptQuestion.takeIf { it.isNotBlank() }
                ).joinToString(" • ").ifBlank { "Recorded Audio" }

                val isThisPlaying = com.example.btproject2.utils.AudioTimeCapsuleEngine.isCurrentlyPlaying &&
                    com.example.btproject2.utils.AudioTimeCapsuleEngine.activeAudioUri == capsule.audioUri
                btnPlay.text = if (isThisPlaying) "⏸" else "▶"

                btnPlay.setOnClickListener {
                    if (com.example.btproject2.utils.AudioTimeCapsuleEngine.isCurrentlyPlaying &&
                        com.example.btproject2.utils.AudioTimeCapsuleEngine.activeAudioUri == capsule.audioUri
                    ) {
                        com.example.btproject2.utils.AudioTimeCapsuleEngine.pauseAudio()
                        btnPlay.text = "▶"
                    } else if (!com.example.btproject2.utils.AudioTimeCapsuleEngine.isCurrentlyPlaying &&
                        com.example.btproject2.utils.AudioTimeCapsuleEngine.activeAudioUri == capsule.audioUri
                    ) {
                        com.example.btproject2.utils.AudioTimeCapsuleEngine.resumeAudio()
                        btnPlay.text = "⏸"
                    } else {
                        val started = com.example.btproject2.utils.AudioTimeCapsuleEngine.playAudio(
                            context = this,
                            audioUri = capsule.audioUri,
                            audioBase64 = capsule.audioBase64,
                            onProgress = { current, total ->
                                runOnUiThread {
                                    tvDuration.text = "🔊 ${com.example.btproject2.utils.AudioTimeCapsuleEngine.formatSeconds(current)} / ${com.example.btproject2.utils.AudioTimeCapsuleEngine.formatSeconds(total)}"
                                }
                            },
                            onCompletion = {
                                runOnUiThread {
                                    tvDuration.text = "🎙️ ${capsule.durationFormatted}"
                                    btnPlay.text = "▶"
                                }
                            }
                        )
                        if (started) {
                            for (i in 0 until container.childCount) {
                                val otherChild = container.getChildAt(i)
                                otherChild.findViewById<TextView>(R.id.btnPlayCapsule)?.text = "▶"
                            }
                            btnPlay.text = "⏸"
                        } else {
                            KinTraceAlert.warning(this, "Audio Unavailable", "Could not play this recording.")
                        }
                    }
                }

                btnDelete.visibility = if (isViewer) View.GONE else View.VISIBLE
                btnDelete.setOnClickListener {
                    if (isViewer) {
                        KinTraceAlert.warning(this, "Read-Only Access", "Read-only Viewers cannot remove voice memories.")
                        return@setOnClickListener
                    }
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                        .setTitle("Remove Voice Story")
                        .setMessage("Remove \"${capsule.title}\" from ${person.firstName}'s profile?")
                        .setPositiveButton("Remove") { _, _ ->
                            val targetPersonId = person.id
                            firestoreHelper.removeVoiceCapsule(targetPersonId, capsule.id,
                                onSuccess = {
                                    KinTraceAlert.show(this, "Voice story removed")
                                    val updatedList = allPersonsList.map { p ->
                                        if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(p.id, targetPersonId)) {
                                            p.copy(voiceCapsules = p.voiceCapsules.filter { it.id != capsule.id })
                                        } else p
                                    }
                                    allPersonsList = updatedList
                                    val refreshedPerson = updatedList.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, targetPersonId) }
                                    if (refreshedPerson != null) {
                                        renderProfileVoiceCapsules(refreshedPerson, container, tvNoVoice, badge, btnRecordVoice)
                                    }
                                },
                                onFailure = {
                                    KinTraceAlert.show(this, "Failed to remove: ${it.message}")
                                }
                            )
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }

                container.addView(capsuleView)
            }
        }

        btnRecordVoice.visibility = if (isViewer) View.GONE else View.VISIBLE
        btnRecordVoice.setOnClickListener {
            val totalClanStories = allPersonsList.sumOf { it.voiceCapsules.size }
            if (!isPrem && (person.voiceCapsules.size >= com.example.btproject2.models.FamilyTree.FREE_AUDIO_CAP || totalClanStories >= com.example.btproject2.models.FamilyTree.FREE_AUDIO_CAP)) {
                activeProfileDialog?.dismiss()
                val passSheet = com.example.btproject2.ui.dialogs.HeritagePassBottomSheetDialog.newInstance(
                    treeId = treeId,
                    treeName = currentTreeName,
                    currentQuota = currentTree?.effectiveQuota ?: com.example.btproject2.models.FamilyTree.DEFAULT_FREEMIUM_QUOTA,
                    currentCount = allPersonsList.size,
                    isPremium = false
                )
                passSheet.onPassUnlocked = {
                    currentTree?.isPremium = true
                    loadTree(refreshProfile = true)
                }
                passSheet.show(supportFragmentManager, "HeritagePassTreeAudioGatekeeper")
                return@setOnClickListener
            }
            activeProfileDialog?.dismiss()
            val intent = Intent(this, MemberDetailActivity::class.java).apply {
                putExtra("personId", person.id)
                putExtra("TREE_ID", treeId)
                putExtra("isViewer", isViewer)
            }
            startActivity(intent)
        }
    }
}

// ══════════════════════════════════════════════════════════════════════
// FamilyTreeView — Canvas with Photo Nodes, Ahnentafel Pedigree & Trace
// ══════════════════════════════════════════════════════════════════════

class FamilyTreeView @JvmOverloads constructor(
    context: Context,
    private val onOpenPerson:  (personId: String) -> Unit = {},
    private val onAddChild:    (parentId: String) -> Unit = {},
    private val onAddFirst:    () -> Unit = {},
    private val onAddAncestor: (childId: String, isFather: Boolean) -> Unit = { _, _ -> }
) : View(context) {

    var isExportMode: Boolean = false

    private val pWaypointGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#48D4AF37")
        style = Paint.Style.FILL
    }
    private val pWaypointInner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4AF37")
        style = Paint.Style.FILL
    }
    private val pWaypointBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val pWaypointPip = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    data class TreeWaypointHandle(
        val id: String,
        val busId: String,
        var x: Float,
        var y: Float,
        val defaultY: Float = y,
        val minY: Float = y,
        val maxY: Float = y
    )
    val waypointHandles = mutableListOf<TreeWaypointHandle>()

    var isOrganizeMode: Boolean = false
        set(value) {
            field = value
            precomputeMainTreeConnectorsAndHitAreas()
            invalidate()
        }

    val customNodePositions = mutableMapOf<String, CustomNodePosition>()
    val customBusOffsets = mutableMapOf<String, CustomBusOffset>()
    val undoStack = java.util.ArrayDeque<LayoutHistoryAction>()

    var onUndoStackChanged: ((count: Int) -> Unit)? = null
    var onLayoutModified: (() -> Unit)? = null
    var onGenerationSummaryChanged: ((genLabels: Map<Int, String>, activeGenRow: Int) -> Unit)? = null
    var onConnectedClansChanged: ((List<TreeGridLayoutEngine.ConnectedClanSummary>) -> Unit)? = null
    var onOpenFormerSpousePicker: ((TreeGridLayoutEngine.FormerSpouseWingSpec) -> Unit)? = null
    var onOpenExtraCoParentPicker: ((TreeGridLayoutEngine.ExtraCoParentWingSpec) -> Unit)? = null

    private var gridResult: TreeGridLayoutEngine.GridLayoutResult? = null
    private val unfoldedClanKeys = mutableSetOf<String>()
    private val foldedHomeClanKeys = mutableSetOf<String>()
    private val fullExpandedClanKeys = mutableSetOf<String>()
    private val clanGenDepthByKey = mutableMapOf<String, Int>()
    private val clanSiblingPageByKey = mutableMapOf<String, Int>()
    private val unfoldedPaginatedChildUnions = mutableSetOf<String>()
    private val foldedUnionIds = mutableSetOf<String>()
    private val expandedFormerWingHubIds = mutableSetOf<String>()
    private val activeFormerIndexByHub = mutableMapOf<String, Int>()
    private val activeCoParentIndexByHub = mutableMapOf<String, Int>()
    private var hasInitializedAutoFold = false
    private var lastTreePersonIdSet: Set<String> = emptySet()
    var isFocusFoldEnabled: Boolean = true
    private val litCandlePersonIds = mutableSetOf<String>()
    private val stickyRulerHitRects = mutableListOf<Pair<Int, RectF>>()
    private var dragStartColSlotOffset = 0f
    private var dragLockedGenRow = 0

    private var draggedHandle: TreeWaypointHandle? = null
    private var draggedCardPersonId: String? = null
    private var draggedSpouseId: String? = null
    private var dragStartTouchX = 0f
    private var dragStartTouchY = 0f
    private var dragStartCardX = 0f
    private var dragStartCardY = 0f
    private var dragStartSpouseX = 0f
    private var dragStartSpouseY = 0f
    private var dragStartBusY = 0f
    private var dragStartOffsetDp = 0f
    private var dragStartDropX = 0f
    private var isDraggingInOrganize = false

    var isViewerMode: Boolean = false
    var treePrivacy: com.example.btproject2.models.PrivacySettings = com.example.btproject2.models.PrivacySettings()

    private val dp = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity

    private val CARD_W         = 108f * dp
    private val CARD_H         = 118f * dp
    private val CARD_CORNER    = 14f * dp
    private val NODE_RADIUS    = 28f * dp
    private val MEDALLION_R    = 27f * dp
    private val SLOT_PITCH_X   = 132f * dp
    private val GEN_ROW_PITCH_Y = 178f * dp
    private val RULER_GUTTER_W = 64f * dp
    private val COUPLE_GAP     = 28f * dp
    private val SIBLING_GAP    = 36f * dp
    private val BRANCH_GAP     = 60f * dp
    private val COL_GAP        = 240f * dp
    private val ROW_GAP        = GEN_ROW_PITCH_Y
    private val V_GAP          = 64f * dp
    private val SLOT_H         = 96f * dp
    private val MARGIN         = 90f * dp
    private val ADD_BTN_R      = 9.5f * dp

    data class LensApplyResult(
        val lens: String,
        val matchingRelativeCount: Int,
        val autoExpandedHiddenBranch: Boolean,
        val focalName: String
    )

    // ── Choice 7: Minimalist Executive Typefaces ──────────────────
    private val tfSoraBold: Typeface = ResourcesCompat.getFont(context, R.font.sora_bold) ?: Typeface.DEFAULT_BOLD
    private val tfSoraSemiBold: Typeface = ResourcesCompat.getFont(context, R.font.sora_semibold) ?: Typeface.DEFAULT_BOLD
    private val tfInterRegular: Typeface = ResourcesCompat.getFont(context, R.font.inter_regular) ?: Typeface.DEFAULT
    private val tfInterMedium: Typeface = ResourcesCompat.getFont(context, R.font.inter_medium) ?: Typeface.DEFAULT
    private val tfInterBold: Typeface = ResourcesCompat.getFont(context, R.font.inter_bold) ?: Typeface.DEFAULT_BOLD
    private val tfJetBrainsMono: Typeface = ResourcesCompat.getFont(context, R.font.jetbrains_mono_medium) ?: Typeface.MONOSPACE

    // ── Paints ───────────────────────────────────────────────────
    private val pMale     = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2B5F8A") }
    private val pFemale   = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#9D174D") }
    private val pDeceased = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#475569") }
    private val pMrcaNode = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B45309") }

    private val pBorder   = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 3f
    }
    private val pDeceasedBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8"); style = Paint.Style.STROKE; strokeWidth = 3f
    }
    private val pGoldHighlightBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4A359"); style = Paint.Style.STROKE; strokeWidth = 5f
    }
    private val pMrcaGoldHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FDE68A"); style = Paint.Style.STROKE; strokeWidth = 6f
    }
    private val pFocalPillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A1F08"); style = Paint.Style.FILL
    }
    private val pFocalGoldBeaconHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FDE68A"); style = Paint.Style.STROKE; strokeWidth = 5f
    }
    private val pFocalRestingBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4AF37"); style = Paint.Style.STROKE; strokeWidth = 2.5f
    }

    // Rectangular Node Card Paints (Matching Reference Diagram & Tree Legend)
    private val pCardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A1816"); style = Paint.Style.FILL
    }
    private val pCardBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2E2A25"); style = Paint.Style.STROKE; strokeWidth = 2f
    }
    private val pCardDeceasedBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155"); style = Paint.Style.FILL // Slate Gray
    }
    private val pCardDeceasedBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8"); style = Paint.Style.STROKE; strokeWidth = 2.5f // Light Slate Gray
    }
    private val pCardDeceasedBgDim = Paint(pCardDeceasedBg).apply {
        color = Color.parseColor("#1E293B"); alpha = 70
    }
    private val pCardDeceasedBorderDim = Paint(pCardDeceasedBorder).apply {
        color = Color.parseColor("#475569"); alpha = 70
    }
    private val pCardHighlightBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#29231C"); style = Paint.Style.FILL
    }
    private val pCardHighlightBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D98A4E"); style = Paint.Style.STROKE; strokeWidth = 3f
    }
    private val pCardMrcaBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A1F08"); style = Paint.Style.FILL
    }
    private val pCardMrcaBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5D77F"); style = Paint.Style.STROKE; strokeWidth = 3.5f
    }
    private val pCardShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#40000000"); style = Paint.Style.FILL
    }

    private val pLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6B6257"); style = Paint.Style.STROKE; strokeWidth = 3.5f
        strokeCap = Paint.Cap.SQUARE; strokeJoin = Paint.Join.MITER
    }
    private val pLineAdoptive = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B"); style = Paint.Style.STROKE
        strokeWidth = 3.0f; pathEffect = DashPathEffect(floatArrayOf(10f, 7f), 0f)
    }
    private val pGoldPathLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4A359"); style = Paint.Style.STROKE; strokeWidth = 6f
    }
    private val pSpouseLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4A359"); style = Paint.Style.STROKE
        strokeWidth = 2.6f
    }
    private val pSpouseLineWidowed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8"); style = Paint.Style.STROKE
        strokeWidth = 2.2f
    }
    private val pSpouseLineEnded = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8"); style = Paint.Style.STROKE
        strokeWidth = 2.2f; pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }

    // Marital Center Pill Paints
    private val pMaritalPillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#23201D"); style = Paint.Style.FILL
    }
    private val pMaritalPillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D98A4E"); style = Paint.Style.STROKE; strokeWidth = 1.5f
    }
    private val pMaritalPillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5D77F"); textSize = 13f; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }

    // In-Law Lineage Badge Paints (Mega-Clan Scale >= 100 members)
    private val pInLawBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#23201D"); style = Paint.Style.FILL
    }
    private val pInLawBadgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4AF37"); style = Paint.Style.STROKE; strokeWidth = 1.2f
    }
    private val pInLawBadgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F3E5AB"); textSize = 9.5f; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }

    // Heritage Milestone Badges (Candles & Birthday Celebrations)
    private val pCandleBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#251D0F"); style = Paint.Style.FILL
    }
    private val pCandleBadgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFB703"); style = Paint.Style.STROKE; strokeWidth = 1.4f
    }
    private val pCandleBadgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f; textAlign = Paint.Align.CENTER
    }

    private val pBirthdayBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2B1218"); style = Paint.Style.FILL
    }
    private val pBirthdayBadgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FB7185"); style = Paint.Style.STROKE; strokeWidth = 1.4f
    }
    private val pBirthdayBadgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f; textAlign = Paint.Align.CENTER
    }

    private val todayBirthdayPersonIds = mutableSetOf<String>()

    // Node Drop Shadow Paint
    private val pNodeShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#40000000"); style = Paint.Style.FILL
    }

    // Kinship Title Badge Pill Paints
    private val pTitleBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#23201D")
        style = Paint.Style.FILL
    }
    private val pTitleBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D98A4E")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val pTitleText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5D77F")
        textSize = 11f
        textAlign = Paint.Align.CENTER
        typeface = tfInterBold
    }

    // Dashed circle and connector for empty/unadded ancestor slots
    private val pDashedCircle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4E4740")
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val pDashedLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38332D")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }
    private val pPedigreeLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }
    private val pPedigreeDashedLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }
    private val pDashedText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A89F94"); textSize = 22f; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pDashedLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#746B62"); textSize = 20f; textAlign = Paint.Align.CENTER; typeface = tfInterMedium
    }

    private val pInitials = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 26f; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pFirstName = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 16f; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pLastName = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A89F94"); textSize = 14f; textAlign = Paint.Align.CENTER; typeface = tfInterMedium
    }
    private val pYear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#746B62"); textSize = 12f; textAlign = Paint.Align.CENTER; typeface = tfJetBrainsMono
    }
    private val pMrcaBadge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D98A4E"); textSize = 12f; textAlign = Paint.Align.CENTER; typeface = tfInterBold
    }

    // Role Badges for Bloodline Tracing
    private val pPersonABadge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D98A4E"); textSize = 11f; textAlign = Paint.Align.CENTER; typeface = tfInterBold
    }
    private val pPersonBBadge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5FA882"); textSize = 11f; textAlign = Paint.Align.CENTER; typeface = tfInterBold
    }
    private val pBloodlineBadge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F5D77F"); textSize = 11f; textAlign = Paint.Align.CENTER; typeface = tfInterBold
    }
    private val pGoldPathGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#44D4A359")
        style = Paint.Style.STROKE
        strokeWidth = 16f
    }

    // Pre-allocated Dimmed & State Paints for Zero-Allocation onDraw()
    private val pCardBgDim = Paint(pCardBg).apply { alpha = 70 }
    private val pCardBorderDim = Paint(pCardBorder).apply { alpha = 70 }
    private val pMaleDim = Paint(pMale).apply { alpha = 80 }
    private val pFemaleDim = Paint(pFemale).apply { alpha = 80 }
    private val pDeceasedDim = Paint(pDeceased).apply { alpha = 80 }
    private val pBorderDim = Paint(pBorder).apply { alpha = 80 }
    private val pDeceasedBorderDim = Paint(pDeceasedBorder).apply { alpha = 80 }
    private val pInitialsDim = Paint(pInitials).apply { alpha = 80 }
    private val pFirstNameDim = Paint(pFirstName).apply { textSize = 15f; alpha = 80 }
    private val pLastNameDim = Paint(pLastName).apply { textSize = 13f; alpha = 80 }
    private val pYearDim = Paint(pYear).apply { textSize = 11.5f; alpha = 80 }
    private val pYearDeceased = Paint(pYear).apply { textSize = 11.5f; color = Color.parseColor("#94A3B8") }
    private val pYearDeceasedDim = Paint(pYearDeceased).apply { alpha = 80 }
    private val pLineDim = Paint(pLine).apply { alpha = 70 }
    private val pLineAdoptiveDim = Paint(pLineAdoptive).apply { alpha = 70 }
    private val pSpouseLineDim = Paint(pSpouseLine).apply { alpha = 70 }
    private val pSpouseLineWidowedDim = Paint(pSpouseLineWidowed).apply { alpha = 70 }
    private val pSpouseLineEndedDim = Paint(pSpouseLineEnded).apply { alpha = 70 }
    private val pMaritalPillBgDim = Paint(pMaritalPillBg).apply { alpha = 80 }
    private val pMaritalPillBorderDim = Paint(pMaritalPillBorder).apply { alpha = 80 }
    private val pMaritalPillTextDim = Paint(pMaritalPillText).apply { alpha = 80 }
    private val pTitleBgDim = Paint(pTitleBg).apply { alpha = 70 }
    private val pTitleBorderDim = Paint(pTitleBorder).apply { alpha = 70 }
    private val pTitleTextDim = Paint(pTitleText).apply { textSize = 11f; alpha = 70 }

    private val pDeceasedTitleBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B"); style = Paint.Style.FILL }
    private val pDeceasedTitleBgDim = Paint(pDeceasedTitleBg).apply { alpha = 70 }
    private val pDeceasedTitleBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#64748B"); style = Paint.Style.STROKE; strokeWidth = 1.5f }
    private val pDeceasedTitleBorderDim = Paint(pDeceasedTitleBorder).apply { alpha = 70 }
    private val pDeceasedTitleText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CBD5E1"); textSize = 11f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pDeceasedTitleTextDim = Paint(pDeceasedTitleText).apply { alpha = 70 }

    private val pMemBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#334155") }
    private val pMemTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pCheckBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5FA882") }
    private val pCheckTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 14f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pVoiceBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B45309") }
    private val pVoiceBadgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pLensBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#18241D"); style = Paint.Style.FILL }
    private val pLensBadgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5FA882"); style = Paint.Style.STROKE; strokeWidth = 1.4f }
    private val pLensBadgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#88CCA8"); textSize = 9.5f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pBioWarningBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#331311"); style = Paint.Style.FILL }
    private val pBioWarningBadgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E85A50"); style = Paint.Style.STROKE; strokeWidth = 1.4f }
    private val pBioWarningBadgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF9D96"); textSize = 8.5f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    // Official NSGC Pedigree Collapse / Consanguineous Union (Double Parallel Solid Red Line ══) Paints
    private val pLineConsang = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E85A50"); style = Paint.Style.STROKE; strokeWidth = 2.4f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val pLineConsangRail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E85A50"); style = Paint.Style.STROKE; strokeWidth = 2.0f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val pLineConsangGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2EE85A50"); style = Paint.Style.STROKE; strokeWidth = 7.5f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val pLineConsangDim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E85A50"); alpha = 75; style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val pLineConsangClear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#110F0C"); style = Paint.Style.STROKE; strokeWidth = 3.2f; strokeCap = Paint.Cap.BUTT
    }
    private val pLineOverpassGap = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#110F0C"); style = Paint.Style.STROKE; strokeWidth = 10.0f; strokeCap = Paint.Cap.BUTT
    }
    private val pConsangRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E85A50"); style = Paint.Style.STROKE; strokeWidth = 2.0f
    }
    private val pAdoptiveNodeBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2A2312"); style = Paint.Style.FILL }
    private val pAdoptiveNodeBadgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D4A359"); style = Paint.Style.STROKE; strokeWidth = 1.4f }
    private val pAdoptiveNodeBadgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F0C36D"); textSize = 8.5f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    // Genogram Twin V-Fork & Optional Birth Order Rank Chip Paints (PSA Form 102 Items 5a-5c)
    private val pTwinLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8BE78"); style = Paint.Style.STROKE; strokeWidth = 3.6f; strokeCap = Paint.Cap.ROUND }
    private val pTwinLineDim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8BE78"); alpha = 70; style = Paint.Style.STROKE; strokeWidth = 3.2f; strokeCap = Paint.Cap.ROUND }
    private val pTwinApexDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8BE78"); style = Paint.Style.FILL }
    private val pTwinPillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2E2516"); style = Paint.Style.FILL }
    private val pTwinPillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D4A359"); style = Paint.Style.STROKE; strokeWidth = 1.2f }
    private val pTwinPillTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F0C36D"); textSize = 8.2f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pBirthOrderPillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2E2516"); style = Paint.Style.FILL }
    private val pBirthOrderPillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D4A359"); style = Paint.Style.STROKE; strokeWidth = 1.1f }
    private val pBirthOrderPillTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F0C36D"); textSize = 8.5f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pAdoptiveFocusArcGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#33F0C36D"); style = Paint.Style.STROKE; strokeWidth = 10f }
    private val pAdoptiveFocusArc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F0C36D"); style = Paint.Style.STROKE
        strokeWidth = 3.2f; strokeCap = Paint.Cap.BUTT; strokeJoin = Paint.Join.MITER
        pathEffect = DashPathEffect(floatArrayOf(14f, 8f), 0f)
    }
    private val pAdoptiveVerticalBridge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F0C36D"); style = Paint.Style.STROKE
        strokeWidth = 3.2f; strokeCap = Paint.Cap.BUTT
    }
    private val pAdoptiveAnchorDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E9AE7D"); style = Paint.Style.FILL }
    private val pAdoptiveArcPillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D190E"); style = Paint.Style.FILL }
    private val pAdoptiveArcPillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F0C36D"); style = Paint.Style.STROKE; strokeWidth = 1.4f }
    private val pAdoptiveArcPillTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F0C36D"); textSize = 9.5f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val tempAdoptiveArcPath = Path()
    private val tempAdoptivePillRect = RectF()
    private var adoptiveFocusPersonId: String? = null
    private var activeAdoptiveFocusTargets: Set<String> = emptySet()

    fun setAdoptiveFocusPerson(personId: String?) {
        val clean = personId?.trim()?.takeIf { it.isNotEmpty() }
        if (adoptiveFocusPersonId == clean) return
        adoptiveFocusPersonId = clean
        invalidate()
    }

    // Concept 1: Compact Floating Relationship Pills Above Circular Nodes (Zero-GC Pre-allocated Paints)
    private val pKinshipYouBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D98A4E"); style = Paint.Style.FILL }
    private val pKinshipYouBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D98A4E"); style = Paint.Style.STROKE; strokeWidth = 1.0f }
    private val pKinshipYouTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#14100C"); textSize = 8.5f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pKinshipFemaleBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#281A20"); style = Paint.Style.FILL }
    private val pKinshipFemaleBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8C5364"); style = Paint.Style.STROKE; strokeWidth = 1.0f }
    private val pKinshipFemaleTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8A6B8"); textSize = 8.5f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pKinshipMaleBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#15242E"); style = Paint.Style.FILL }
    private val pKinshipMaleBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#426D8E"); style = Paint.Style.STROKE; strokeWidth = 1.0f }
    private val pKinshipMaleTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8EC2EC"); textSize = 8.5f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val pKinshipNeutralBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#23201D"); style = Paint.Style.FILL }
    private val pKinshipNeutralBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#403932"); style = Paint.Style.STROKE; strokeWidth = 1.0f }
    private val pKinshipNeutralTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8E1D7"); textSize = 8.5f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val tempKinshipPillRect = RectF()
    var showKinshipLabels: Boolean = context
        .getSharedPreferences("kintrace_tree_ui_prefs", Context.MODE_PRIVATE)
        .getBoolean("show_node_kinship_labels", true)
        private set

    fun setShowKinshipLabels(enabled: Boolean) {
        if (showKinshipLabels == enabled) return
        showKinshipLabels = enabled
        if (gridResult != null) {
            precomputeMainTreeConnectorsAndHitAreas()
        }
        invalidate()
    }

    var isMergedClanSpaceMode: Boolean = false
        private set

    private var mergedBridgePersonIds: Set<String> = emptySet()

    /**
     * Enables Merged Clan Space folding pills ("Open Surname Tree (N)"), Connected Clans strip,
     * and clan highlight boxes strictly when viewing a Merged Clan Space tree.
     * On standalone personal family trees, all added relatives (including maternal/in-law parents)
     * appear directly on the canvas with zero merge-space chrome.
     */
    fun setMergedClanSpaceMode(
        enabled: Boolean,
        bridgePersonIds: Set<String> = emptySet(),
        defaultBridgeFocalId: String? = null
    ) {
        val cleanBridges = if (enabled) bridgePersonIds.filter { it.isNotBlank() }.toSet() else emptySet()
        val modeChanged = isMergedClanSpaceMode != enabled
        val bridgesChanged = mergedBridgePersonIds != cleanBridges
        val focalChanged = !defaultBridgeFocalId.isNullOrBlank() && defaultBridgeFocalId != this.focalPersonId
        if (!modeChanged && !bridgesChanged && !focalChanged) return
        isMergedClanSpaceMode = enabled
        mergedBridgePersonIds = cleanBridges
        if (!defaultBridgeFocalId.isNullOrBlank()) {
            this.focalPersonId = defaultBridgeFocalId
        }
        if (!enabled) {
            unfoldedClanKeys.clear()
            foldedHomeClanKeys.clear()
            fullExpandedClanKeys.clear()
            clanGenDepthByKey.clear()
            clanSiblingPageByKey.clear()
        } else if (modeChanged || (bridgesChanged && unfoldedClanKeys.isEmpty())) {
            hasInitializedAutoFold = false
            unfoldedClanKeys.clear()
            foldedHomeClanKeys.clear()
            fullExpandedClanKeys.clear()
            clanGenDepthByKey.clear()
            clanSiblingPageByKey.clear()
        }
        if (displayPersons.isNotEmpty() && mode != "PEDIGREE") {
            computeLayout()
            if (enabled && (modeChanged || bridgesChanged || focalChanged)) {
                resetView()
            } else {
                invalidate()
            }
        }
    }
    private val pBmpDim = Paint().apply { alpha = 90 }
    private val pBmpNormal = Paint()
    private val pBmpDeceasedNormal = Paint().apply {
        val matrix = ColorMatrix().apply { setSaturation(0f) }
        colorFilter = ColorMatrixColorFilter(matrix)
    }
    private val pBmpDeceasedDim = Paint().apply {
        alpha = 90
        val matrix = ColorMatrix().apply { setSaturation(0f) }
        colorFilter = ColorMatrixColorFilter(matrix)
    }
    private val pAddBtnBorder = Paint(pBorder).apply { strokeWidth = 2.5f }

    private val pAddBtn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#5FA882") }
    private val pAddIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 16f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }
    private val pEmpty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A89F94"); textSize = 40f; textAlign = Paint.Align.CENTER
    }
    private val pEmptySub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#746B62"); textSize = 28f; textAlign = Paint.Align.CENTER
    }
    private val pFab = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D98A4E") }
    private val pFabIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#14100C"); textSize = 22f * sp; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }

    // Concept A Heritage Medallion, Generation Band, Grid Guide, Sticky Ruler & Foldable Pill Paints
    private val pGenBandOdd = Paint().apply { style = Paint.Style.FILL }
    private val pGenBandDivider = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 1f * dp }
    private val pGridGuideLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1f * dp
        pathEffect = DashPathEffect(floatArrayOf(5f * dp, 5f * dp), 0f)
    }
    private val pGridGuideText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9f * sp; textAlign = Paint.Align.CENTER; typeface = tfJetBrainsMono
    }

    private val pRingPrimary = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.2f * dp }
    private val pRingInLaw = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.2f * dp }
    private val pRingMergedDesc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.2f * dp }
    private val pRingFormer = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.0f * dp }
    private val pRingDeceased = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.8f * dp }
    private val pRingDim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * dp }

    private val pFillPrimary = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFillInLaw = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFillMergedDesc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFillFormer = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFillDeceased = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFillDim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val pMonoPrimary = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold }
    private val pMonoInLaw = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold }
    private val pMonoMergedDesc = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold }
    private val pMonoFormer = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold }
    private val pMonoDeceased = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 15f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold }

    // Direction A: Heritage Dual-Ring Gender Medallions + Photo Separator Paints
    private val pRingMale = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.1f * dp }
    private val pRingFemale = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.1f * dp }
    private val pRingNeutral = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.0f * dp }
    private val pRingDecMale = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.8f * dp }
    private val pRingDecFemale = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.8f * dp }
    private val pRingDecNeutral = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.8f * dp }

    private val pFillMale = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFillFemale = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFillNeutral = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFillDecMed = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val pMonoMale = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold }
    private val pMonoFemale = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold }
    private val pMonoNeutral = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold }
    private val pMonoDecMed = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 14f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold }

    private val pHairMale = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.0f * dp }
    private val pHairFemale = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.0f * dp }
    private val pHairNeutral = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.0f * dp }
    private val pPhotoSepRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * dp }

    private val pClanBoxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pClanBoxBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.4f * dp
        pathEffect = DashPathEffect(floatArrayOf(6f * dp, 4f * dp), 0f)
    }
    private val pClanBoxLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * sp; textAlign = Paint.Align.LEFT; typeface = tfSoraBold
    }
    private val pClanBoxLeftFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pClanBoxLeftBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.4f * dp
        pathEffect = DashPathEffect(floatArrayOf(6f * dp, 4f * dp), 0f)
    }
    private val pClanBoxLeftLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * sp; textAlign = Paint.Align.LEFT; typeface = tfSoraBold
    }

    private val pClanPillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pClanPillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.4f * dp }
    private val pClanPillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pClanPillTealBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pClanPillTealBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.4f * dp }
    private val pClanPillTealText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pClanCtaCopperBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pClanCtaTealBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pClanCtaText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold; color = Color.WHITE
    }
    private val pClanCtaIcon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL; color = Color.WHITE
    }
    private val pClanCtaIconStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.3f * dp; strokeCap = Paint.Cap.ROUND; color = Color.WHITE
    }
    private val pClanPillActiveBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pClanPillActiveBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.25f * dp }
    private val pClanPillActiveText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.0f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pClanStubCopper = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.6f * dp
        pathEffect = DashPathEffect(floatArrayOf(4f * dp, 3f * dp), 0f)
    }
    private val pClanStubTeal = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.6f * dp
        pathEffect = DashPathEffect(floatArrayOf(4f * dp, 3f * dp), 0f)
    }
    private val pUnmarriedFatherLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.0f * dp; strokeCap = Paint.Cap.SQUARE; strokeJoin = Paint.Join.MITER
    }
    private val pUnmarriedMotherLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.0f * dp; strokeCap = Paint.Cap.SQUARE; strokeJoin = Paint.Join.MITER
    }
    private val pLinkedUnmarriedTether = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * dp; strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(3.5f * dp, 3.5f * dp), 0f)
    }
    private val pLinkedRefDashRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.2f * dp
        pathEffect = DashPathEffect(floatArrayOf(5f * dp, 3.5f * dp), 0f)
    }
    private val pLinkedRefBadgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pLinkedRefBadgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.1f * dp }
    private val pLinkedRefBadgeTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 7.8f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pLinkedRefBadgeActiveBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pLinkedRefBadgeActiveTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 7.8f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pLinkedTraceArcGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 7.5f * dp; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val pLinkedTraceArc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.8f * dp; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val pLinkedTraceDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pLinkedBannerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pLinkedBannerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * dp }
    private val pLinkedBannerTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11.2f * sp; textAlign = Paint.Align.LEFT; typeface = tfSoraBold
    }
    private val pLinkedBannerBtnBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pLinkedBannerBtnTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10.2f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pUnmarriedDotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pUnmarriedChipBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pUnmarriedChipBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.0f * dp }
    private val pUnmarriedChipText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 8.2f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }

    private val pFoldBubbleBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFoldBubbleBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.3f * dp }
    private val pFoldBubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.5f * sp; textAlign = Paint.Align.CENTER; typeface = tfJetBrainsMono
    }
    private val pFoldBubbleOpenBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFoldBubbleOpenBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.1f * dp }
    private val pFoldBubbleOpenText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }

    private val pRulerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pRulerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * dp }
    private val pRulerTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9f * sp; textAlign = Paint.Align.CENTER; typeface = tfJetBrainsMono
    }
    private val pRulerEra = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 8f * sp; textAlign = Paint.Align.CENTER; typeface = tfInterMedium
    }

    private val tempClanBoxRect = RectF()
    private val tempClanPillRect = RectF()
    private val tempFoldRect = RectF()
    private val tempRulerRect = RectF()
    private val tempBitmapRect = RectF()
    private val tempWingRect = RectF()
    private val tempFormerPillRect = RectF()
    private val sharedHeartPath = Path()
    private val pHeartFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val pWingBoxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pWingBoxBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.3f * dp
        pathEffect = DashPathEffect(floatArrayOf(5f * dp, 4f * dp), 0f)
    }
    private val pWingHeaderText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 8.2f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pFormerStubLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.6f * dp
        pathEffect = DashPathEffect(floatArrayOf(3f * dp, 2.5f * dp), 0f)
    }
    private val pFormerPagerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pFormerPagerBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.25f * dp }
    private val pFormerPagerText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9.0f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }
    private val pFormerArrowText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11.5f * sp; textAlign = Paint.Align.CENTER; typeface = tfSoraBold
    }

    private fun applyConceptACommonTypography() {
        pFirstName.textSize = 11.5f * sp; pFirstNameDim.textSize = 11.5f * sp
        pLastName.textSize = 10.5f * sp; pLastNameDim.textSize = 10.5f * sp
        pYear.textSize = 9.5f * sp; pYearDim.textSize = 9.5f * sp
        pYearDeceased.textSize = 9.5f * sp; pYearDeceasedDim.textSize = 9.5f * sp
        pInitials.textSize = 14f * sp; pInitialsDim.textSize = 14f * sp
        pTitleText.textSize = 8.5f * sp; pTitleTextDim.textSize = 8.5f * sp
        pDeceasedTitleText.textSize = 8.5f * sp; pDeceasedTitleTextDim.textSize = 8.5f * sp
        pMrcaBadge.textSize = 9.5f * sp; pPersonABadge.textSize = 9.5f * sp
        pPersonBBadge.textSize = 9.5f * sp; pBloodlineBadge.textSize = 9.5f * sp
        pMaritalPillText.textSize = 10f * sp; pMaritalPillTextDim.textSize = 10f * sp
        pLensBadgeTxt.textSize = 8.5f * sp
        pBioWarningBadgeTxt.textSize = 8.0f * sp
        pBioWarningBadgeBorder.strokeWidth = 1.2f * dp
        pLineConsang.strokeWidth = 2.4f * dp
        pLineConsangRail.strokeWidth = 1.9f * dp
        pLineConsangGlow.strokeWidth = 7.0f * dp
        pLineConsangDim.strokeWidth = 1.8f * dp
        pLineConsangClear.strokeWidth = 3.0f * dp
        pLineOverpassGap.strokeWidth = 10.0f * dp
        pConsangRing.strokeWidth = 2.1f * dp
        pAdoptiveNodeBadgeTxt.textSize = 8.0f * sp
        pAdoptiveNodeBadgeBorder.strokeWidth = 1.25f * dp
        pAdoptiveFocusArcGlow.strokeWidth = 7.5f * dp
        pAdoptiveFocusArc.strokeWidth = 2.6f * dp
        pAdoptiveFocusArc.pathEffect = DashPathEffect(floatArrayOf(8f * dp, 5f * dp), 0f)
        pAdoptiveVerticalBridge.strokeWidth = 2.6f * dp
        pAdoptiveArcPillBorder.strokeWidth = 1.25f * dp
        pAdoptiveArcPillTxt.textSize = 8.5f * sp
        pKinshipYouTxt.textSize = 8.5f * sp; pKinshipYouBorder.strokeWidth = 1.0f * dp
        pKinshipFemaleTxt.textSize = 8.5f * sp; pKinshipFemaleBorder.strokeWidth = 1.0f * dp
        pKinshipMaleTxt.textSize = 8.5f * sp; pKinshipMaleBorder.strokeWidth = 1.0f * dp
        pKinshipNeutralTxt.textSize = 8.5f * sp; pKinshipNeutralBorder.strokeWidth = 1.0f * dp
        pAddIcon.textSize = 11.5f * sp
        pCheckTxt.textSize = 8.5f * sp; pMemTxt.textSize = 8.5f * sp; pVoiceBadgeTxt.textSize = 8f * sp
        pLine.strokeWidth = 2.0f * dp; pLineDim.strokeWidth = 1.6f * dp
        pLineAdoptive.strokeWidth = 1.8f * dp; pLineAdoptiveDim.strokeWidth = 1.5f * dp
        pGoldPathLine.strokeWidth = 3.2f * dp; pGoldPathGlow.strokeWidth = 8f * dp
        pSpouseLine.strokeWidth = 2.0f * dp; pSpouseLineDim.strokeWidth = 1.6f * dp
        pSpouseLineWidowed.strokeWidth = 1.8f * dp; pSpouseLineWidowedDim.strokeWidth = 1.5f * dp
        pSpouseLineEnded.strokeWidth = 1.8f * dp; pSpouseLineEndedDim.strokeWidth = 1.5f * dp
        pDashedCircle.strokeWidth = 2.2f * dp; pDashedLine.strokeWidth = 1.8f * dp
        pPedigreeLine.strokeWidth = 2.2f * dp; pPedigreeDashedLine.strokeWidth = 1.8f * dp
        pDashedText.textSize = 15f * sp; pDashedLabel.textSize = 11.5f * sp
        pEmpty.textSize = 16f * sp; pEmptySub.textSize = 12.5f * sp
        pWingHeaderText.textSize = 8.2f * sp
        pFormerPagerText.textSize = 9.0f * sp
        pFormerArrowText.textSize = 11.5f * sp
        pWingBoxBorder.strokeWidth = 1.3f * dp
        pFormerStubLine.strokeWidth = 1.6f * dp
        pFormerPagerBorder.strokeWidth = 1.25f * dp
    }

    private fun applyGenderMedallionPaints(isDark: Boolean) {
        val m = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Male", isLiving = true, isDark = isDark)
        val f = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Female", isLiving = true, isDark = isDark)
        val n = com.example.btproject2.utils.GenderMedallionPalette.resolveColors(null, isLiving = true, isDark = isDark)
        val dm = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Male", isLiving = false, isDark = isDark)
        val df = com.example.btproject2.utils.GenderMedallionPalette.resolveColors("Female", isLiving = false, isDark = isDark)
        val dn = com.example.btproject2.utils.GenderMedallionPalette.resolveColors(null, isLiving = false, isDark = isDark)

        pRingMale.color = m.ring; pFillMale.color = m.fill; pMonoMale.color = m.ink; pHairMale.color = m.innerHair
        pRingFemale.color = f.ring; pFillFemale.color = f.fill; pMonoFemale.color = f.ink; pHairFemale.color = f.innerHair
        pRingNeutral.color = n.ring; pFillNeutral.color = n.fill; pMonoNeutral.color = n.ink; pHairNeutral.color = n.innerHair

        pRingDecMale.color = dm.ring
        pRingDecFemale.color = df.ring
        pRingDecNeutral.color = dn.ring
        pFillDecMed.color = dn.fill
        pMonoDecMed.color = dn.ink
        pPhotoSepRing.color = m.separatorRim

        val pedTextSize = (NODE_RADIUS * 0.48f).coerceAtLeast(14f * sp)
        pMonoMale.textSize = 14f * sp
        pMonoFemale.textSize = 14f * sp
        pMonoNeutral.textSize = 14f * sp
        pMonoDecMed.textSize = 14f * sp
        if (pedTextSize > 0f && false) { /* keep standard 14f * sp */ }
    }

    private fun applyConceptALightColors() {
        applyConceptACommonTypography()
        applyGenderMedallionPaints(isDark = false)
        pGenBandOdd.color = Color.parseColor("#66F2ECE1")
        pGenBandDivider.color = Color.parseColor("#E5DDD0")
        pGridGuideLine.color = Color.parseColor("#55B45309")
        pGridGuideText.color = Color.parseColor("#92400E")

        pRingPrimary.color = Color.parseColor("#B45309")
        pRingInLaw.color = Color.parseColor("#9F2B48")
        pRingMergedDesc.color = Color.parseColor("#7C3AED")
        pRingFormer.color = Color.parseColor("#DC2626")
        pRingDeceased.color = Color.parseColor("#64748B")
        pRingDim.color = Color.parseColor("#CBD5E1"); pRingDim.alpha = 140

        pFillPrimary.color = Color.parseColor("#FFF8EC")
        pFillInLaw.color = Color.parseColor("#FDF2F6")
        pFillMergedDesc.color = Color.parseColor("#F5F3FF")
        pFillFormer.color = Color.parseColor("#FEF2F2")
        pFillDeceased.color = Color.parseColor("#F1F5F9")
        pFillDim.color = Color.parseColor("#F5F3EE"); pFillDim.alpha = 150

        pMonoPrimary.color = Color.parseColor("#92400E")
        pMonoInLaw.color = Color.parseColor("#9F2B48")
        pMonoMergedDesc.color = Color.parseColor("#6D28D9")
        pMonoFormer.color = Color.parseColor("#B91C1C")
        pMonoDeceased.color = Color.parseColor("#475569")

        // Prototype v3 Heritage Teal (Mother / Right Clan) & Warm Copper (Father / Left Clan)
        pClanBoxFill.color = Color.parseColor("#121F7A63")
        pClanBoxBorder.color = Color.parseColor("#1F7A63")
        pClanBoxLabel.color = Color.parseColor("#1F7A63")
        pClanBoxLeftFill.color = Color.parseColor("#10B55B18")
        pClanBoxLeftBorder.color = Color.parseColor("#B55B18")
        pClanBoxLeftLabel.color = Color.parseColor("#B55B18")

        pClanPillBg.color = Color.parseColor("#FFF8EC")
        pClanPillBorder.color = Color.parseColor("#B55B18")
        pClanPillText.color = Color.parseColor("#92400E")
        pClanPillTealBg.color = Color.parseColor("#F0FAF7")
        pClanPillTealBorder.color = Color.parseColor("#1F7A63")
        pClanPillTealText.color = Color.parseColor("#17624F")
        pClanCtaCopperBg.color = Color.parseColor("#B55B18")
        pClanCtaTealBg.color = Color.parseColor("#1F7A63")
        pClanCtaText.color = Color.WHITE
        pClanPillActiveBg.color = Color.parseColor("#F7F3EA")
        pClanPillActiveBorder.color = Color.parseColor("#B7AA98")
        pClanPillActiveText.color = Color.parseColor("#594F45")
        pClanStubCopper.color = Color.parseColor("#B55B18")
        pClanStubTeal.color = Color.parseColor("#1F7A63")

        // Synchronized 1-to-1 with Tree Legend: official Solid Amber-Brown biological line for BOTH parents!
        pUnmarriedFatherLine.color = Color.parseColor("#B45309")
        pUnmarriedMotherLine.color = Color.parseColor("#B45309")
        pLinkedUnmarriedTether.color = Color.argb(165, 180, 83, 9)
        pLinkedRefBadgeBg.color = Color.parseColor("#FFF8EB")
        pLinkedRefBadgeBorder.color = Color.parseColor("#C89B3C")
        pLinkedRefBadgeTxt.color = Color.parseColor("#8B5E15")
        pLinkedRefBadgeActiveBg.color = Color.parseColor("#B45309")
        pLinkedRefBadgeActiveTxt.color = Color.WHITE
        pLinkedTraceArcGlow.color = Color.argb(66, 212, 175, 55)
        pLinkedTraceArc.color = Color.parseColor("#B45309")
        pLinkedTraceDot.color = Color.parseColor("#B45309")
        pLinkedBannerBg.color = Color.parseColor("#FBF8F1")
        pLinkedBannerBorder.color = Color.parseColor("#C89B3C")
        pLinkedBannerTxt.color = Color.parseColor("#1C1917")
        pLinkedBannerBtnBg.color = Color.parseColor("#B45309")
        pLinkedBannerBtnTxt.color = Color.WHITE
        pUnmarriedDotFill.color = Color.parseColor("#A9601D")
        pUnmarriedChipBg.color = Color.parseColor("#FFF7EC")
        pUnmarriedChipBorder.color = Color.parseColor("#B45309")
        pUnmarriedChipText.color = Color.parseColor("#7C3A08")

        pFoldBubbleBg.color = Color.parseColor("#FEF3C7")
        pFoldBubbleBorder.color = Color.parseColor("#B45309")
        pFoldBubbleText.color = Color.parseColor("#92400E")
        pFoldBubbleOpenBg.color = Color.parseColor("#FBF9F4")
        pFoldBubbleOpenBorder.color = Color.parseColor("#D6CFC2")
        pFoldBubbleOpenText.color = Color.parseColor("#78716C")

        pRulerBg.color = Color.parseColor("#F4EFE6")
        pRulerBorder.color = Color.parseColor("#D6CFC2")
        pRulerTitle.color = Color.parseColor("#92400E")
        pRulerEra.color = Color.parseColor("#78716C")
        pHeartFill.color = Color.parseColor("#92400E")

        pWingBoxFill.color = Color.parseColor("#0FB45309")
        pWingBoxBorder.color = Color.parseColor("#88B45309")
        pWingHeaderText.color = Color.parseColor("#92400E")
        pFormerStubLine.color = Color.parseColor("#78716C")
        pFormerPagerBg.color = Color.parseColor("#FFFFFF")
        pFormerPagerBorder.color = Color.parseColor("#B45309")
        pFormerPagerText.color = Color.parseColor("#1C1917")
        pFormerArrowText.color = Color.parseColor("#B45309")
    }

    private fun applyConceptADarkColors() {
        applyConceptACommonTypography()
        applyGenderMedallionPaints(isDark = true)
        pGenBandOdd.color = Color.parseColor("#501A1714")
        pGenBandDivider.color = Color.parseColor("#26221E")
        pGridGuideLine.color = Color.parseColor("#48D98A4E")
        pGridGuideText.color = Color.parseColor("#D98A4E")

        pRingPrimary.color = Color.parseColor("#D98A4E")
        pRingInLaw.color = Color.parseColor("#D9836A")
        pRingMergedDesc.color = Color.parseColor("#5FA882")
        pRingFormer.color = Color.parseColor("#E06C6C")
        pRingDeceased.color = Color.parseColor("#7D7872")
        pRingDim.color = Color.parseColor("#3D3730"); pRingDim.alpha = 110

        pFillPrimary.color = Color.parseColor("#23201D")
        pFillInLaw.color = Color.parseColor("#2B1F1B")
        pFillMergedDesc.color = Color.parseColor("#18241D")
        pFillFormer.color = Color.parseColor("#2B1818")
        pFillDeceased.color = Color.parseColor("#1D1D1E")
        pFillDim.color = Color.parseColor("#161412"); pFillDim.alpha = 110

        pMonoPrimary.color = Color.parseColor("#E9AE7D")
        pMonoInLaw.color = Color.parseColor("#F0B29F")
        pMonoMergedDesc.color = Color.parseColor("#88CCA8")
        pMonoFormer.color = Color.parseColor("#F2A5A5")
        pMonoDeceased.color = Color.parseColor("#D4CFC7")

        // Prototype v3 Heritage Teal (Mother / Right Clan) & Warm Copper (Father / Left Clan) in Dark Obsidian
        pClanBoxFill.color = Color.parseColor("#1756B89A")
        pClanBoxBorder.color = Color.parseColor("#56B89A")
        pClanBoxLabel.color = Color.parseColor("#7BD4B9")
        pClanBoxLeftFill.color = Color.parseColor("#15D98344")
        pClanBoxLeftBorder.color = Color.parseColor("#D98344")
        pClanBoxLeftLabel.color = Color.parseColor("#F0AD7A")

        pClanPillBg.color = Color.parseColor("#231D18")
        pClanPillBorder.color = Color.parseColor("#D98344")
        pClanPillText.color = Color.parseColor("#F0AD7A")
        pClanPillTealBg.color = Color.parseColor("#12241E")
        pClanPillTealBorder.color = Color.parseColor("#56B89A")
        pClanPillTealText.color = Color.parseColor("#8ADDC4")
        pClanCtaCopperBg.color = Color.parseColor("#D98344")
        pClanCtaTealBg.color = Color.parseColor("#56B89A")
        pClanCtaText.color = Color.WHITE
        pClanPillActiveBg.color = Color.parseColor("#1E1B18")
        pClanPillActiveBorder.color = Color.parseColor("#4A4239")
        pClanPillActiveText.color = Color.parseColor("#C7BEB4")
        pClanStubCopper.color = Color.parseColor("#D98344")
        pClanStubTeal.color = Color.parseColor("#56B89A")

        // Synchronized 1-to-1 with Tree Legend: official Solid Warm Stone biological line for BOTH parents!
        pUnmarriedFatherLine.color = Color.parseColor("#6B6257")
        pUnmarriedMotherLine.color = Color.parseColor("#6B6257")
        pLinkedUnmarriedTether.color = Color.argb(175, 217, 138, 78)
        pLinkedRefBadgeBg.color = Color.parseColor("#2A2112")
        pLinkedRefBadgeBorder.color = Color.parseColor("#D4AF37")
        pLinkedRefBadgeTxt.color = Color.parseColor("#F5D77F")
        pLinkedRefBadgeActiveBg.color = Color.parseColor("#D4AF37")
        pLinkedRefBadgeActiveTxt.color = Color.parseColor("#141008")
        pLinkedTraceArcGlow.color = Color.argb(72, 212, 175, 55)
        pLinkedTraceArc.color = Color.parseColor("#D4AF37")
        pLinkedTraceDot.color = Color.parseColor("#F5D77F")
        pLinkedBannerBg.color = Color.parseColor("#1A1816")
        pLinkedBannerBorder.color = Color.parseColor("#D4AF37")
        pLinkedBannerTxt.color = Color.parseColor("#F2EDE6")
        pLinkedBannerBtnBg.color = Color.parseColor("#D98A4E")
        pLinkedBannerBtnTxt.color = Color.parseColor("#141008")
        pUnmarriedDotFill.color = Color.parseColor("#D4AF37")
        pUnmarriedChipBg.color = Color.parseColor("#231E18")
        pUnmarriedChipBorder.color = Color.parseColor("#D98A4E")
        pUnmarriedChipText.color = Color.parseColor("#F6CE9C")

        pFoldBubbleBg.color = Color.parseColor("#29231C")
        pFoldBubbleBorder.color = Color.parseColor("#D98A4E")
        pFoldBubbleText.color = Color.parseColor("#E9AE7D")
        pFoldBubbleOpenBg.color = Color.parseColor("#1A1816")
        pFoldBubbleOpenBorder.color = Color.parseColor("#403932")
        pFoldBubbleOpenText.color = Color.parseColor("#A89F94")

        pRulerBg.color = Color.parseColor("#1A1816")
        pRulerBorder.color = Color.parseColor("#2E2A25")
        pRulerTitle.color = Color.parseColor("#D98A4E")
        pRulerEra.color = Color.parseColor("#746B62")
        pHeartFill.color = Color.parseColor("#E9AE7D")

        pWingBoxFill.color = Color.parseColor("#14D98A4E")
        pWingBoxBorder.color = Color.parseColor("#88D98A4E")
        pWingHeaderText.color = Color.parseColor("#E9AE7D")
        pFormerStubLine.color = Color.parseColor("#8A8177")
        pFormerPagerBg.color = Color.parseColor("#23201D")
        pFormerPagerBorder.color = Color.parseColor("#D98A4E")
        pFormerPagerText.color = Color.parseColor("#F2EDE6")
        pFormerArrowText.color = Color.parseColor("#D98A4E")
    }

    init {
        updateThemeColors()
    }

    fun applyDarkPalette() {
        pCardBg.color = Color.parseColor("#1A1816")
        pCardBorder.color = Color.parseColor("#2E2A25")
        pCardBgDim.color = Color.parseColor("#1A1816"); pCardBgDim.alpha = 70
        pCardBorderDim.color = Color.parseColor("#2E2A25"); pCardBorderDim.alpha = 70
        pCardDeceasedBg.color = Color.parseColor("#232221")
        pCardDeceasedBorder.color = Color.parseColor("#7D7872")
        pCardDeceasedBgDim.color = Color.parseColor("#1C1B1A"); pCardDeceasedBgDim.alpha = 70
        pCardDeceasedBorderDim.color = Color.parseColor("#4A4641"); pCardDeceasedBorderDim.alpha = 70
        pCardHighlightBg.color = Color.parseColor("#29231C")
        pCardHighlightBorder.color = Color.parseColor("#D98A4E")
        pCardMrcaBg.color = Color.parseColor("#2B2115")
        pCardMrcaBorder.color = Color.parseColor("#E9AE7D")
        pFirstName.color = Color.parseColor("#F2EDE6")
        pFirstNameDim.color = Color.parseColor("#F2EDE6"); pFirstNameDim.alpha = 80
        pLastName.color = Color.parseColor("#A89F94")
        pLastNameDim.color = Color.parseColor("#A89F94"); pLastNameDim.alpha = 80
        pYear.color = Color.parseColor("#746B62")
        pYearDim.color = Color.parseColor("#746B62"); pYearDim.alpha = 80
        pYearDeceased.color = Color.parseColor("#8A837A")
        pYearDeceasedDim.color = Color.parseColor("#8A837A"); pYearDeceasedDim.alpha = 80
        pDashedCircle.color = Color.parseColor("#4E4740")
        pDashedLine.color = Color.parseColor("#38332D")
        pPedigreeLine.color = Color.parseColor("#6B6257")
        pPedigreeDashedLine.color = Color.parseColor("#38332D")
        pDashedText.color = Color.parseColor("#A89F94")
        pDashedLabel.color = Color.parseColor("#746B62")
        pLine.color = Color.parseColor("#6B6257")
        pLineDim.color = Color.parseColor("#6B6257"); pLineDim.alpha = 70
        pLineAdoptive.color = Color.parseColor("#746B62")
        pLineAdoptiveDim.color = Color.parseColor("#746B62"); pLineAdoptiveDim.alpha = 70
        pSpouseLine.color = Color.parseColor("#D98A4E")
        pSpouseLineDim.color = Color.parseColor("#D98A4E"); pSpouseLineDim.alpha = 70
        pSpouseLineWidowed.color = Color.parseColor("#8A837A")
        pSpouseLineWidowedDim.color = Color.parseColor("#8A837A"); pSpouseLineWidowedDim.alpha = 70
        pSpouseLineEnded.color = Color.parseColor("#8A837A")
        pSpouseLineEndedDim.color = Color.parseColor("#8A837A"); pSpouseLineEndedDim.alpha = 70
        pGoldPathLine.color = Color.parseColor("#D98A4E")
        pMaritalPillBg.color = Color.parseColor("#23201D")
        pMaritalPillBorder.color = Color.parseColor("#D98A4E")
        pMaritalPillText.color = Color.parseColor("#E9AE7D")
        pMaritalPillBgDim.color = Color.parseColor("#23201D"); pMaritalPillBgDim.alpha = 80
        pMaritalPillBorderDim.color = Color.parseColor("#D98A4E"); pMaritalPillBorderDim.alpha = 80
        pMaritalPillTextDim.color = Color.parseColor("#E9AE7D"); pMaritalPillTextDim.alpha = 80
        pInLawBadgeBg.color = Color.parseColor("#23201D")
        pInLawBadgeBorder.color = Color.parseColor("#D98A4E")
        pInLawBadgeText.color = Color.parseColor("#E9AE7D")
        pTitleBg.color = Color.parseColor("#23201D")
        pTitleBorder.color = Color.parseColor("#D98A4E")
        pTitleText.color = Color.parseColor("#E9AE7D")
        pTitleBgDim.color = Color.parseColor("#23201D"); pTitleBgDim.alpha = 70
        pTitleBorderDim.color = Color.parseColor("#D98A4E"); pTitleBorderDim.alpha = 70
        pTitleTextDim.color = Color.parseColor("#E9AE7D"); pTitleTextDim.alpha = 70
        pDeceasedTitleBg.color = Color.parseColor("#1D1D1E")
        pDeceasedTitleBorder.color = Color.parseColor("#6E6A65")
        pDeceasedTitleText.color = Color.parseColor("#D4CFC7")
        pDeceasedTitleBgDim.color = Color.parseColor("#1D1D1E"); pDeceasedTitleBgDim.alpha = 70
        pDeceasedTitleBorderDim.color = Color.parseColor("#6E6A65"); pDeceasedTitleBorderDim.alpha = 70
        pDeceasedTitleTextDim.color = Color.parseColor("#D4CFC7"); pDeceasedTitleTextDim.alpha = 70
        pMemBg.color = Color.parseColor("#262422")
        pPersonABadge.color = Color.parseColor("#D98A4E")
        pPersonBBadge.color = Color.parseColor("#5FA882")
        pBloodlineBadge.color = Color.parseColor("#E9AE7D")
        pMrcaBadge.color = Color.parseColor("#D98A4E")
        pFab.color = Color.parseColor("#D98A4E")
        pFabIcon.color = Color.parseColor("#14100C")
        pEmpty.color = Color.parseColor("#A89F94")
        pEmptySub.color = Color.parseColor("#746B62")
        pCheckBg.color = Color.parseColor("#5FA882")
        pAddBtn.color = Color.parseColor("#5FA882")
        pAddBtnBorder.color = Color.parseColor("#11100E")
        pAddBtnBorder.strokeWidth = 2.0f * dp
        pLensBadgeBg.color = Color.parseColor("#18241D")
        pLensBadgeBorder.color = Color.parseColor("#5FA882")
        pLensBadgeTxt.color = Color.parseColor("#88CCA8")
        pBioWarningBadgeBg.color = Color.parseColor("#331311")
        pBioWarningBadgeBorder.color = Color.parseColor("#E85A50")
        pBioWarningBadgeTxt.color = Color.parseColor("#FF9D96")
        pLineConsang.color = Color.parseColor("#E85A50")
        pLineConsangRail.color = Color.parseColor("#E85A50")
        pLineConsangGlow.color = Color.parseColor("#2CE85A50")
        pLineConsangDim.color = Color.parseColor("#E85A50"); pLineConsangDim.alpha = 75
        pLineConsangClear.color = Color.parseColor("#110F0C")
        pLineOverpassGap.color = Color.parseColor("#110F0C")
        pConsangRing.color = Color.parseColor("#E85A50")
        pAdoptiveNodeBadgeBg.color = Color.parseColor("#29231C")
        pAdoptiveNodeBadgeBorder.color = Color.parseColor("#D98A4E")
        pAdoptiveNodeBadgeTxt.color = Color.parseColor("#E9AE7D")
        pTwinLine.color = Color.parseColor("#D98A4E"); pTwinLine.strokeWidth = 2.4f * dp
        pTwinLineDim.color = Color.parseColor("#D98A4E"); pTwinLineDim.alpha = 70; pTwinLineDim.strokeWidth = 2.0f * dp
        pTwinApexDot.color = Color.parseColor("#D98A4E")
        pTwinPillBg.color = Color.parseColor("#29231C")
        pTwinPillBorder.color = Color.parseColor("#D98A4E"); pTwinPillBorder.strokeWidth = 1.1f * dp
        pTwinPillTxt.color = Color.parseColor("#E9AE7D"); pTwinPillTxt.textSize = 7.8f * sp
        pBirthOrderPillBg.color = Color.parseColor("#29231C")
        pBirthOrderPillBorder.color = Color.parseColor("#D98A4E"); pBirthOrderPillBorder.strokeWidth = 1.1f * dp
        pBirthOrderPillTxt.color = Color.parseColor("#E9AE7D"); pBirthOrderPillTxt.textSize = 8.2f * sp
        pAdoptiveFocusArcGlow.color = Color.parseColor("#33E9AE7D")
        pAdoptiveFocusArc.color = Color.parseColor("#E9AE7D")
        pAdoptiveVerticalBridge.color = Color.parseColor("#E9AE7D")
        pAdoptiveAnchorDot.color = Color.parseColor("#E9AE7D")
        pAdoptiveArcPillBg.color = Color.parseColor("#231D16")
        pAdoptiveArcPillBorder.color = Color.parseColor("#E9AE7D")
        pAdoptiveArcPillTxt.color = Color.parseColor("#E9AE7D")
        pKinshipYouBg.color = Color.parseColor("#D98A4E")
        pKinshipYouBorder.color = Color.parseColor("#D98A4E")
        pKinshipYouTxt.color = Color.parseColor("#14100C")
        pKinshipFemaleBg.color = Color.parseColor("#2B1D23")
        pKinshipFemaleBorder.color = Color.parseColor("#8A4F63")
        pKinshipFemaleTxt.color = Color.parseColor("#F0C9D6")
        pKinshipMaleBg.color = Color.parseColor("#19222C")
        pKinshipMaleBorder.color = Color.parseColor("#4A6E8E")
        pKinshipMaleTxt.color = Color.parseColor("#BDD7EE")
        pKinshipNeutralBg.color = Color.parseColor("#23201D")
        pKinshipNeutralBorder.color = Color.parseColor("#403932")
        pKinshipNeutralTxt.color = Color.parseColor("#E6E0D8")
        applyConceptADarkColors()
    }

    fun updateThemeColors() {
        val isDark = ThemePreferences.isDarkTheme(context)
        if (isDark) {
            applyDarkPalette()
        } else {
            applyLightPalette()
        }
        invalidate()
    }

    fun applyLightPalette() {
        pCardBg.color = Color.parseColor("#FFFFFF")
            pCardBorder.color = Color.parseColor("#E2DDD3")
            pCardBgDim.color = Color.parseColor("#F5F1E9"); pCardBgDim.alpha = 160
            pCardBorderDim.color = Color.parseColor("#D6CFC2"); pCardBorderDim.alpha = 160
            pCardDeceasedBg.color = Color.parseColor("#F1F5F9")
            pCardDeceasedBorder.color = Color.parseColor("#64748B")
            pCardDeceasedBgDim.color = Color.parseColor("#E2E8F0"); pCardDeceasedBgDim.alpha = 140
            pCardDeceasedBorderDim.color = Color.parseColor("#94A3B8"); pCardDeceasedBorderDim.alpha = 140
            pCardHighlightBg.color = Color.parseColor("#FEF3C7")
            pCardHighlightBorder.color = Color.parseColor("#B45309")
            pCardMrcaBg.color = Color.parseColor("#FEF3C7")
            pCardMrcaBorder.color = Color.parseColor("#B45309")
            pFirstName.color = Color.parseColor("#1C1917")
            pFirstNameDim.color = Color.parseColor("#1C1917"); pFirstNameDim.alpha = 110
            pLastName.color = Color.parseColor("#57534E")
            pLastNameDim.color = Color.parseColor("#57534E"); pLastNameDim.alpha = 110
            pYear.color = Color.parseColor("#78716C")
            pYearDim.color = Color.parseColor("#78716C"); pYearDim.alpha = 110
            pYearDeceased.color = Color.parseColor("#64748B")
            pYearDeceasedDim.color = Color.parseColor("#64748B"); pYearDeceasedDim.alpha = 110
            pDashedCircle.color = Color.parseColor("#78716C")
            pDashedLine.color = Color.parseColor("#A8A29E")
            pPedigreeLine.color = Color.parseColor("#B45309")
            pPedigreeDashedLine.color = Color.parseColor("#78716C")
            pDashedText.color = Color.parseColor("#57534E")
            pDashedLabel.color = Color.parseColor("#78716C")
            pLine.color = Color.parseColor("#B45309")
            pLineDim.color = Color.parseColor("#B45309"); pLineDim.alpha = 70
            pLineAdoptive.color = Color.parseColor("#64748B")
            pLineAdoptiveDim.color = Color.parseColor("#64748B"); pLineAdoptiveDim.alpha = 70
            pSpouseLine.color = Color.parseColor("#B45309")
            pSpouseLineDim.color = Color.parseColor("#B45309"); pSpouseLineDim.alpha = 70
            pSpouseLineWidowed.color = Color.parseColor("#78716C")
            pSpouseLineWidowedDim.color = Color.parseColor("#78716C"); pSpouseLineWidowedDim.alpha = 70
            pSpouseLineEnded.color = Color.parseColor("#DC2626")
            pSpouseLineEndedDim.color = Color.parseColor("#DC2626"); pSpouseLineEndedDim.alpha = 70
            pGoldPathLine.color = Color.parseColor("#B45309")
            pMaritalPillBg.color = Color.parseColor("#FEF3C7")
            pMaritalPillBorder.color = Color.parseColor("#B45309")
            pMaritalPillText.color = Color.parseColor("#92400E")
            pMaritalPillBgDim.color = Color.parseColor("#FEF3C7"); pMaritalPillBgDim.alpha = 130
            pMaritalPillBorderDim.color = Color.parseColor("#B45309"); pMaritalPillBorderDim.alpha = 130
            pMaritalPillTextDim.color = Color.parseColor("#92400E"); pMaritalPillTextDim.alpha = 130
            pInLawBadgeBg.color = Color.parseColor("#FFF7ED")
            pInLawBadgeBorder.color = Color.parseColor("#B45309")
            pInLawBadgeText.color = Color.parseColor("#92400E")
            pTitleBg.color = Color.parseColor("#FEF3C7")
            pTitleBorder.color = Color.parseColor("#F59E0B")
            pTitleText.color = Color.parseColor("#92400E")
            pTitleBgDim.color = Color.parseColor("#FEF3C7"); pTitleBgDim.alpha = 130
            pTitleBorderDim.color = Color.parseColor("#F59E0B"); pTitleBorderDim.alpha = 130
            pTitleTextDim.color = Color.parseColor("#92400E"); pTitleTextDim.alpha = 130
            pDeceasedTitleBg.color = Color.parseColor("#E2E8F0")
            pDeceasedTitleBorder.color = Color.parseColor("#94A3B8")
            pDeceasedTitleText.color = Color.parseColor("#334155")
            pDeceasedTitleBgDim.color = Color.parseColor("#E2E8F0"); pDeceasedTitleBgDim.alpha = 130
            pDeceasedTitleBorderDim.color = Color.parseColor("#94A3B8"); pDeceasedTitleBorderDim.alpha = 130
            pDeceasedTitleTextDim.color = Color.parseColor("#334155"); pDeceasedTitleTextDim.alpha = 130
            pMemBg.color = Color.parseColor("#64748B")
            pCheckBg.color = Color.parseColor("#B45309")
            pAddBtn.color = Color.parseColor("#B45309")
            pAddBtnBorder.color = Color.parseColor("#FFFFFF")
            pAddBtnBorder.strokeWidth = 2.0f * dp
            pLensBadgeBg.color = Color.parseColor("#FFFBEB")
            pLensBadgeBorder.color = Color.parseColor("#B45309")
            pLensBadgeTxt.color = Color.parseColor("#92400E")
            pBioWarningBadgeBg.color = Color.parseColor("#FDECEB")
            pBioWarningBadgeBorder.color = Color.parseColor("#C62E27")
            pBioWarningBadgeTxt.color = Color.parseColor("#9E1F19")
            pLineConsang.color = Color.parseColor("#C62E27")
            pLineConsangRail.color = Color.parseColor("#C62E27")
            pLineConsangGlow.color = Color.parseColor("#26C62E27")
            pLineConsangDim.color = Color.parseColor("#C62E27"); pLineConsangDim.alpha = 70
            pLineConsangClear.color = Color.parseColor("#F5F2EB")
            pLineOverpassGap.color = Color.parseColor("#F5F2EB")
            pConsangRing.color = Color.parseColor("#C62E27")
            pTwinLine.color = Color.parseColor("#A94D0B"); pTwinLine.strokeWidth = 2.4f * dp
            pTwinLineDim.color = Color.parseColor("#A94D0B"); pTwinLineDim.alpha = 70; pTwinLineDim.strokeWidth = 2.0f * dp
            pTwinApexDot.color = Color.parseColor("#A94D0B")
            pTwinPillBg.color = Color.parseColor("#F7E8D2")
            pTwinPillBorder.color = Color.parseColor("#A94D0B"); pTwinPillBorder.strokeWidth = 1.0f * dp
            pTwinPillTxt.color = Color.parseColor("#A94D0B"); pTwinPillTxt.textSize = 7.8f * sp
            pBirthOrderPillBg.color = Color.parseColor("#F7E8D2")
            pBirthOrderPillBorder.color = Color.parseColor("#A94D0B"); pBirthOrderPillBorder.strokeWidth = 1.0f * dp
            pBirthOrderPillTxt.color = Color.parseColor("#A94D0B"); pBirthOrderPillTxt.textSize = 8.2f * sp
            pPersonABadge.color = Color.parseColor("#B45309")
            pPersonBBadge.color = Color.parseColor("#9F2B48")
            pBloodlineBadge.color = Color.parseColor("#92400E")
            pMrcaBadge.color = Color.parseColor("#B45309")
            pFab.color = Color.parseColor("#B45309")
            pFabIcon.color = Color.WHITE
            pEmpty.color = Color.parseColor("#57534E")
            pEmptySub.color = Color.parseColor("#78716C")
            pAdoptiveNodeBadgeBg.color = Color.parseColor("#FEF3C7")
            pAdoptiveNodeBadgeBorder.color = Color.parseColor("#B45309")
            pAdoptiveNodeBadgeTxt.color = Color.parseColor("#78350F")
            pAdoptiveFocusArcGlow.color = Color.parseColor("#33B45309")
            pAdoptiveFocusArc.color = Color.parseColor("#B45309")
            pAdoptiveVerticalBridge.color = Color.parseColor("#B45309")
            pAdoptiveAnchorDot.color = Color.parseColor("#B45309")
            pAdoptiveArcPillBg.color = Color.parseColor("#FFFBEB")
            pAdoptiveArcPillBorder.color = Color.parseColor("#B45309")
            pAdoptiveArcPillTxt.color = Color.parseColor("#78350F")
            pKinshipYouBg.color = Color.parseColor("#A94D0B")
            pKinshipYouBorder.color = Color.parseColor("#A94D0B")
            pKinshipYouTxt.color = Color.parseColor("#FFFBF4")
            pKinshipFemaleBg.color = Color.parseColor("#F7EAEF")
            pKinshipFemaleBorder.color = Color.parseColor("#C793A1")
            pKinshipFemaleTxt.color = Color.parseColor("#844557")
            pKinshipMaleBg.color = Color.parseColor("#E8F0F7")
            pKinshipMaleBorder.color = Color.parseColor("#8EAAC2")
            pKinshipMaleTxt.color = Color.parseColor("#2E5270")
            pKinshipNeutralBg.color = Color.parseColor("#FFFDF8")
            pKinshipNeutralBorder.color = Color.parseColor("#DDD2BE")
            pKinshipNeutralTxt.color = Color.parseColor("#4A433B")
            applyConceptALightColors()
    }

    // Reusable geometry buffers for zero GC allocation during onDraw
    private val tempCardRect = RectF()
    private val tempShadowRect = RectF()
    private val tempHaloRect = RectF()
    private val tempBarRect = RectF()
    private var cameraAnimator: ValueAnimator? = null
    private val tempMaritalRect = RectF()
    private val tempLensRect = RectF()
    private val sharedTracePath = Path()
    private val sharedBranchPath = Path()
    private val sharedLinePath = Path()
    private val sharedPedigreePath = Path()
    private var activeBloodlineLens: String = "ALL"
    private var showBirthOrderChips: Boolean = false

    fun setShowBirthOrderChips(show: Boolean) {
        if (showBirthOrderChips == show) return
        showBirthOrderChips = show
        if (mode != "PEDIGREE" && displayPersons.isNotEmpty()) {
            computeMainDownwardLayout()
        }
        invalidate()
    }

    // Precomputed Card Display Cache
    data class CardDisplayData(
        val displayFirstName: String,
        val displayLastName: String,
        val displayYear: String,
        val kinshipTitle: String,
        val initials: String,
        val displayFullName: String = "",
        val bloodBadgeText: String = "",
        val isVerifiedConsanguineousBirth: Boolean = false,
        val prohibitedBirthBadgeText: String = "",
        val isDimmedByLens: Boolean = false,
        val shortKinshipLabel: String = "",
        val birthOrderBadgeText: String = "",
        val adoptiveNodeBadgeText: String = ""
    )
    private val cardDisplayCache = mutableMapOf<String, CardDisplayData>()

    private data class PrecomputedAdoptiveArc(
        val primaryAdopterId: String,
        val coAdopterId: String? = null,
        val childId: String,
        val pillLabel: String
    )
    private val precomputedAdoptiveArcs = mutableListOf<PrecomputedAdoptiveArc>()

    private data class PrecomputedRoutedAdoptive(
        val arc: PrecomputedAdoptiveArc,
        val path: Path,
        val startDotX: Float,
        val startDotY: Float,
        val endDotX: Float,
        val endDotY: Float,
        val pillCenterX: Float,
        val pillCenterY: Float,
        val isJointSameRow: Boolean,
        val jointLeftAnchorX: Float = 0f,
        val jointRightAnchorX: Float = 0f,
        val jointAnchorY: Float = 0f,
        val hasBottomCollar: Boolean = false,
        val collarFromX: Float = 0f,
        val collarY: Float = 0f,
        val collarNeedsCenterStub: Boolean = false,
        val collarStubTopY: Float = 0f,
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float
    )
    private val precomputedRoutedAdoptives = mutableListOf<PrecomputedRoutedAdoptive>()

    private data class PrecomputedCrossingGap(
        val x: Float,
        val y: Float,
        val isAdoptiveVertical: Boolean,
        val isAdoptiveHorizontal: Boolean = false,
        val isConsangVertical: Boolean = false,
        val isCrossGenMarriageVertical: Boolean = false
    )
    private val precomputedCrossingGaps = mutableListOf<PrecomputedCrossingGap>()
    private var lastRoutingAuditReport: TreeOrthogonalLineRouter.RoutingAuditReport? = null
    fun getLastRoutingAudit(): TreeOrthogonalLineRouter.RoutingAuditReport? = lastRoutingAuditReport

    private var dynamicRowLayout: TreeOrthogonalLineRouter.DynamicRowLayout? = null
    private data class PrecomputedClanBoxDrawable(
        val box: TreeGridLayoutEngine.ClanHighlightBox,
        val path: Path,
        val headerX: Float,
        val headerY: Float,
        val headerText: String,
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float
    )
    private val precomputedClanBoxes = mutableListOf<PrecomputedClanBoxDrawable>()

    private fun clanBoxRowHorizontalBounds(
        minColSlot: Float,
        maxColSlot: Float,
        isLeftSide: Boolean
    ): Pair<Float, Float> {
        val leftPad = if (isLeftSide) CARD_W * 0.56f else CARD_W * 0.48f
        val rightPad = if (isLeftSide) CARD_W * 0.48f else CARD_W * 0.56f
        val xMin = (MARGIN + RULER_GUTTER_W + minColSlot * SLOT_PITCH_X) - leftPad
        val xMax = (MARGIN + RULER_GUTTER_W + maxColSlot * SLOT_PITCH_X) + rightPad
        return xMin to xMax
    }

    private fun clanBoxHorizontalBounds(box: TreeGridLayoutEngine.ClanHighlightBox): Pair<Float, Float> {
        val isLeftSide = box.attachSide == TreeGridLayoutEngine.WingSide.LEFT
        return clanBoxRowHorizontalBounds(box.minColSlot, box.maxColSlot, isLeftSide)
    }

    private fun clanBoxTopRowHorizontalBounds(box: TreeGridLayoutEngine.ClanHighlightBox): Pair<Float, Float> {
        val isLeftSide = box.attachSide == TreeGridLayoutEngine.WingSide.LEFT
        val topSpan = box.rowSpans.firstOrNull()
        return if (topSpan != null) {
            clanBoxRowHorizontalBounds(topSpan.minColSlot, topSpan.maxColSlot, isLeftSide)
        } else {
            clanBoxHorizontalBounds(box)
        }
    }

    private fun buildClosedRoundedOrthogonalPath(rawPts: List<Pair<Float, Float>>, cornerR: Float): Path {
        val path = Path()
        if (rawPts.size < 3) return path
        val pts = mutableListOf<Pair<Float, Float>>()
        for (p in rawPts) {
            if (pts.isEmpty() || kotlin.math.abs(pts.last().first - p.first) > 1f || kotlin.math.abs(pts.last().second - p.second) > 1f) {
                pts.add(p)
            }
        }
        if (pts.size >= 2 && kotlin.math.abs(pts.first().first - pts.last().first) <= 1f && kotlin.math.abs(pts.first().second - pts.last().second) <= 1f) {
            pts.removeAt(pts.lastIndex)
        }
        // Collapse any collinear mid-vertices (including wrap-around) so every remaining corner is a true 90° bend
        var changed = true
        while (changed && pts.size >= 4) {
            changed = false
            var idx = 0
            while (idx < pts.size && pts.size >= 4) {
                val prev = pts[(idx - 1 + pts.size) % pts.size]
                val curr = pts[idx]
                val next = pts[(idx + 1) % pts.size]
                val sameX = kotlin.math.abs(prev.first - curr.first) <= 1f && kotlin.math.abs(curr.first - next.first) <= 1f
                val sameY = kotlin.math.abs(prev.second - curr.second) <= 1f && kotlin.math.abs(curr.second - next.second) <= 1f
                if (sameX || sameY) {
                    pts.removeAt(idx)
                    changed = true
                } else {
                    idx++
                }
            }
        }
        val n = pts.size
        if (n < 3) return path
        for (i in 0 until n) {
            val prev = pts[(i - 1 + n) % n]
            val curr = pts[i]
            val next = pts[(i + 1) % n]
            val dx1 = curr.first - prev.first
            val dy1 = curr.second - prev.second
            val dx2 = next.first - curr.first
            val dy2 = next.second - curr.second
            val len1 = kotlin.math.hypot(dx1.toDouble(), dy1.toDouble()).toFloat().coerceAtLeast(1f)
            val len2 = kotlin.math.hypot(dx2.toDouble(), dy2.toDouble()).toFloat().coerceAtLeast(1f)
            val r = minOf(cornerR, len1 * 0.44f, len2 * 0.44f)
            val beforeX = curr.first - (dx1 / len1) * r
            val beforeY = curr.second - (dy1 / len1) * r
            val afterX = curr.first + (dx2 / len2) * r
            val afterY = curr.second + (dy2 / len2) * r
            if (i == 0) {
                path.moveTo(beforeX, beforeY)
            } else {
                path.lineTo(beforeX, beforeY)
            }
            path.quadTo(curr.first, curr.second, afterX, afterY)
        }
        path.close()
        return path
    }

    private fun buildClanBoxDrawable(
        box: TreeGridLayoutEngine.ClanHighlightBox,
        hasOppositeOpenClan: Boolean,
        res: TreeGridLayoutEngine.GridLayoutResult,
        headerText: String
    ): PrecomputedClanBoxDrawable {
        val isLeftSide = box.attachSide == TreeGridLayoutEngine.WingSide.LEFT
        val rightVennYShift = if (hasOppositeOpenClan && !isLeftSide) 5f * dp else 0f
        val rightVennBotExtra = if (hasOppositeOpenClan && !isLeftSide) 6f * dp else 0f
        val spans = if (box.rowSpans.isNotEmpty()) {
            box.rowSpans
        } else {
            listOf(TreeGridLayoutEngine.ClanRowColSpan(box.minGenRow, box.minColSlot, box.maxColSlot))
        }

        data class RowBand(var topY: Float, var botY: Float, val leftX: Float, val rightX: Float)
        val bands = mutableListOf<RowBand>()
        spans.forEachIndexed { idx, sp ->
            val (rawL, rawR) = clanBoxRowHorizontalBounds(sp.minColSlot, sp.maxColSlot, isLeftSide)
            // Subtle 3dp horizontal separation when Right box steps into Left Venn territory so both dashed borders stay crisp
            val leftX = if (hasOppositeOpenClan && !isLeftSide && sp.minColSlot < box.minColSlot - 0.05f) rawL - 3f * dp else rawL
            val rightX = rawR
            var topY = if (idx == 0) {
                genRowTopY(sp.genRow) - 16f * dp
            } else {
                genRowTopY(sp.genRow) + rightVennYShift
            }
            // Keep opposite clan's folded "+ Open <Clan> Tree" pill cleanly OUTSIDE & ABOVE the stepped Venn shelf!
            if (idx > 0 && sp.includesSteppedBridgeSpouse && box.steppedBridgeSpouseId != null) {
                val spousePill = res.nodeByPersonId[box.steppedBridgeSpouseId]?.clanPill
                if (spousePill != null && !spousePill.isUnfolded) {
                    val spouseAvatarTop = medallionCenterY(genRowNodeY(sp.genRow)) - MEDALLION_R
                    val safeStepY = spouseAvatarTop - 30f * dp
                    if (safeStepY > topY) topY = safeStepY
                }
            }
            val botY = if (idx == spans.lastIndex) {
                (genRowTopY(sp.genRow) + genRowHeight(sp.genRow)) - 10f * dp + rightVennBotExtra
            } else {
                genRowTopY(spans[idx + 1].genRow) + rightVennYShift
            }
            bands.add(RowBand(topY, botY, leftX, rightX))
        }
        // Keep consecutive bands seamlessly joined along exact shared seams
        for (i in 1 until bands.size) {
            bands[i - 1].botY = bands[i].topY
        }

        val rawPoly = mutableListOf<Pair<Float, Float>>()
        rawPoly.add(bands.first().leftX to bands.first().topY)
        rawPoly.add(bands.first().rightX to bands.first().topY)
        for (i in bands.indices) {
            rawPoly.add(bands[i].rightX to bands[i].botY)
            if (i < bands.lastIndex && kotlin.math.abs(bands[i + 1].rightX - bands[i].rightX) > 2f) {
                rawPoly.add(bands[i + 1].rightX to bands[i].botY)
            }
        }
        rawPoly.add(bands.last().leftX to bands.last().botY)
        for (i in bands.indices.reversed()) {
            rawPoly.add(bands[i].leftX to bands[i].topY)
            if (i > 0 && kotlin.math.abs(bands[i - 1].leftX - bands[i].leftX) > 2f) {
                rawPoly.add(bands[i - 1].leftX to bands[i].topY)
            }
        }
        val path = buildClosedRoundedOrthogonalPath(rawPoly, cornerR = 14f * dp)
        val topBand = bands.first()
        return PrecomputedClanBoxDrawable(
            box = box,
            path = path,
            headerX = topBand.leftX + 12f * dp,
            headerY = topBand.topY + 16f * dp,
            headerText = headerText,
            minX = bands.minOf { it.leftX },
            maxX = bands.maxOf { it.rightX },
            minY = bands.minOf { it.topY },
            maxY = bands.maxOf { it.botY }
        )
    }

    private fun resolveAdoptiveGuardContext(
        arc: PrecomputedAdoptiveArc,
        res: TreeGridLayoutEngine.GridLayoutResult,
        xLookup: (String) -> Float?,
        adopterGen: Int,
        childGen: Int,
        adopterX: Float,
        childX: Float
    ): Triple<Boolean, Float?, Float?> {
        val loX = minOf(adopterX, childX)
        val hiX = maxOf(adopterX, childX)
        val hasIntermediateCards = res.nodes.any { n ->
            if (n.person.id == arc.primaryAdopterId || n.person.id == arc.coAdopterId || n.person.id == arc.childId) return@any false
            if (n.genRow != adopterGen && n.genRow != childGen) return@any false
            val nx = xLookup(n.person.id) ?: return@any false
            nx > loX + CARD_W * 0.35f && nx < hiX - CARD_W * 0.35f
        }
        // Clamp guarded MIDDLE_CORRIDOR auto-push strictly inside the host clan box when both endpoints live in it!
        val hostBox = res.clanBoxes.firstOrNull { box ->
            val spans = box.rowSpans
            if (spans.isEmpty()) return@firstOrNull false
            val isLeft = box.attachSide == TreeGridLayoutEngine.WingSide.LEFT
            val aSpan = spans.firstOrNull { it.genRow == adopterGen } ?: return@firstOrNull false
            val cSpan = spans.firstOrNull { it.genRow == childGen } ?: return@firstOrNull false
            val (aMin, aMax) = clanBoxRowHorizontalBounds(aSpan.minColSlot, aSpan.maxColSlot, isLeft)
            val (cMin, cMax) = clanBoxRowHorizontalBounds(cSpan.minColSlot, cSpan.maxColSlot, isLeft)
            adopterX in aMin..aMax && childX in cMin..cMax
        }
        if (hostBox == null) return Triple(hasIntermediateCards, null, null)
        val isLeft = hostBox.attachSide == TreeGridLayoutEngine.WingSide.LEFT
        val relevantSpans = hostBox.rowSpans.filter { it.genRow in minOf(adopterGen, childGen)..maxOf(adopterGen, childGen) }
        val minBound = relevantSpans.maxOfOrNull { clanBoxRowHorizontalBounds(it.minColSlot, it.maxColSlot, isLeft).first }
        val maxBound = relevantSpans.minOfOrNull { clanBoxRowHorizontalBounds(it.minColSlot, it.maxColSlot, isLeft).second }
        val clampMin = minBound?.plus(8f * dp)
        val clampMax = maxBound?.minus(8f * dp)
        return if (clampMin != null && clampMax != null && clampMax > clampMin) {
            Triple(hasIntermediateCards, clampMin, clampMax)
        } else {
            Triple(hasIntermediateCards, null, null)
        }
    }

    private fun genRowTopY(g: Int): Float = dynamicRowLayout?.topY(g) ?: (MARGIN + g * GEN_ROW_PITCH_Y)
    private fun genRowHeight(g: Int): Float = dynamicRowLayout?.height(g) ?: GEN_ROW_PITCH_Y
    private fun genRowNodeY(g: Int): Float = dynamicRowLayout?.nodeY(g) ?: (MARGIN + g * GEN_ROW_PITCH_Y + GEN_ROW_PITCH_Y * 0.48f)
    private fun genRowAtY(y: Float): Int = dynamicRowLayout?.rowIndexAtY(y) ?: ((y - MARGIN) / GEN_ROW_PITCH_Y).toInt()

    // Precomputed Connectors for Zero-Allocation Rendering
    private data class PrecomputedMaritalLine(
        val primaryId: String,
        val spouseId: String,
        val leftX: Float,
        val rightX: Float,
        val y: Float,
        val pillMidX: Float,
        val pillMidY: Float,
        val leftY: Float = y,
        val rightY: Float = y,
        val isMarried: Boolean = true,
        val unionStyle: String = "ACTIVE",
        val archY: Float? = null
    )

    private data class PrecomputedChildDrop(
        val childId: String,
        val x: Float,
        val yBus: Float,
        val targetY: Float,
        val isNonBiological: Boolean = false
    )

    private data class PrecomputedTwinFork(
        val apexX: Float,
        val yBus: Float,
        val apexY: Float,
        val childDrops: List<PrecomputedChildDrop>,
        val isIdentical: Boolean,
        val label: String
    )

    private data class PrecomputedFamilyBus(
        val primaryId: String,
        val spouseId: String?,
        val dropX: Float,
        val dropStartY: Float,
        val yBus: Float,
        val busLeft: Float,
        val busRight: Float,
        val childDrops: List<PrecomputedChildDrop>,
        val bridgeTargetX: Float = (busLeft + busRight) / 2f,
        val bridgeStepY: Float = (dropStartY + yBus) / 2f,
        val hasSteppedBridge: Boolean = false,
        val twinForks: List<PrecomputedTwinFork> = emptyList()
    )

    private data class PrecomputedFallbackLine(
        val parentId: String,
        val secondParentId: String? = null,
        val childId: String,
        val pX: Float,
        val pY: Float,
        val cX: Float,
        val cY: Float,
        val isStep: Boolean,
        val midY: Float,
        val isNonBiological: Boolean = false
    )

    private data class PrecomputedPedigreeConnector(
        val childIndex: Int,
        val parentIndex: Int,
        val cX: Float,
        val cY: Float,
        val pX: Float,
        val pY: Float,
        val midX: Float,
        val isFilled: Boolean
    )

    private val precomputedMaritalLines = mutableListOf<PrecomputedMaritalLine>()
    private val precomputedBuses = mutableListOf<PrecomputedFamilyBus>()
    private val precomputedFallbackLines = mutableListOf<PrecomputedFallbackLine>()
    private val precomputedPedigreeConnectors = mutableListOf<PrecomputedPedigreeConnector>()

    private data class PrecomputedInLawBadge(
        val personId: String,
        val targetParentId: String,
        val label: String,
        val cx: Float,
        val cy: Float,
        val w: Float,
        val h: Float
    )
    private val precomputedInLawBadges = mutableListOf<PrecomputedInLawBadge>()
    private val tempBadgeRect = RectF()

    private data class PrecomputedClanPill(
        val clanKey: String,
        val label: String,
        val cx: Float,
        val cy: Float,
        val w: Float,
        val h: Float,
        val isUnfolded: Boolean,
        val isTealSide: Boolean = true,
        val stubBottomY: Float? = null,
        val stubPath: Path? = null,
        val showTreeIcon: Boolean = false,
        val tag: String = "clan:$clanKey"
    )

    private data class PrecomputedUnmarriedUnion(
        val pairKey: String,
        val fatherId: String,
        val motherId: String,
        val childIds: List<String>,
        val chipCx: Float,
        val chipCy: Float,
        val chipW: Float,
        val chipH: Float,
        val fatherPath: Path,
        val motherPath: Path,
        val childBusPath: Path?,
        val joinX: Float,
        val joinY: Float,
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float,
        val isFolded: Boolean = false,
        val isProhibitedConsanguineous: Boolean = false,
        val isPedigreeCollapse: Boolean = false,
        val barMinX: Float = 0f,
        val barMaxX: Float = 0f
    )

    private data class PrecomputedClanPagerControl(
        val clanKey: String,
        val tag: String,
        val label: String,
        val cx: Float,
        val cy: Float,
        val w: Float,
        val h: Float,
        val isTealSide: Boolean,
        val isNeutralFold: Boolean = false,
        val connectorPath: Path? = null
    )

    private data class PrecomputedFoldBubble(
        val unionKey: String,
        val label: String,
        val cx: Float,
        val cy: Float,
        val w: Float,
        val h: Float,
        val isFolded: Boolean
    )

    private data class PrecomputedFormerCollapsedPill(
        val hubPersonId: String,
        val label: String,
        val cx: Float,
        val cy: Float,
        val w: Float,
        val h: Float,
        val stubStartX: Float,
        val stubEndX: Float,
        val stubY: Float
    )

    private data class PrecomputedFormerExpandedWing(
        val hubPersonId: String,
        val headerLabel: String,
        val boxLeft: Float,
        val boxTop: Float,
        val boxRight: Float,
        val boxBottom: Float,
        val hideCx: Float,
        val hideCy: Float,
        val hideW: Float,
        val hideH: Float,
        val showPager: Boolean,
        val pagerCx: Float,
        val pagerCy: Float,
        val pagerW: Float,
        val pagerH: Float,
        val pagerText: String
    )

    private data class PrecomputedConsangUnion(
        val childId: String,
        val closeParentId: String,
        val farParentId: String,
        val isHorizontalAdjacent: Boolean,
        val farDropPath: Path,
        val closeDropPath: Path,
        val barMinX: Float,
        val barMaxX: Float,
        val barY: Float,
        val descentPath: Path,
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float,
        val overpassCrossings: List<Pair<Float, Float>> = emptyList(),
        val originTagLabel: String? = null,
        val originTagX: Float = 0f,
        val originTagY: Float = 0f,
        val isPedigreeCollapse: Boolean = true
    )

    private data class PrecomputedSecondaryBioConnector(
        val parentId: String,
        val childId: String,
        val isProhibitedUnmarried: Boolean,
        val path: Path,
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float,
        val overpassCrossings: List<Pair<Float, Float>> = emptyList()
    )

    private data class PrecomputedLinkedReference(
        val spec: TreeGridLayoutEngine.LinkedReferenceNodeSpec,
        val originPerson: Person,
        val cx: Float,
        val cy: Float,
        val anchorX: Float,
        val anchorY: Float,
        val barMinX: Float,
        val barMaxX: Float,
        val barY: Float,
        val descentPath: Path,
        val anchorDropPath: Path,
        val refDropPath: Path,
        val childBusPath: Path?,
        val chipCx: Float,
        val chipCy: Float,
        val chipW: Float,
        val chipH: Float,
        val joinX: Float,
        val joinY: Float,
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float
    )

    private data class PrecomputedCrossGenMarriage(
        val spec: TreeGridLayoutEngine.CrossGenMarriageSpec,
        val marriagePath: Path,
        val childDescentPaths: List<Path>,
        val heartCenterX: Float,
        val heartCenterY: Float,
        val pillCenterX: Float,
        val pillCenterY: Float,
        val pillLabel: String,
        val pillW: Float,
        val pillH: Float,
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float
    )

    private val precomputedClanPills = mutableListOf<PrecomputedClanPill>()
    private val precomputedUnmarriedUnions = mutableListOf<PrecomputedUnmarriedUnion>()
    private val precomputedClanPagerControls = mutableListOf<PrecomputedClanPagerControl>()
    private val precomputedFoldBubbles = mutableListOf<PrecomputedFoldBubble>()
    private val precomputedFormerCollapsedPills = mutableListOf<PrecomputedFormerCollapsedPill>()
    private val precomputedFormerExpandedWings = mutableListOf<PrecomputedFormerExpandedWing>()
    private val precomputedConsangUnions = mutableListOf<PrecomputedConsangUnion>()
    private val precomputedSecondaryBioConnectors = mutableListOf<PrecomputedSecondaryBioConnector>()
    private val precomputedLinkedRefs = mutableListOf<PrecomputedLinkedReference>()
    private val precomputedCrossGenMarriages = mutableListOf<PrecomputedCrossGenMarriage>()

    // Interactive Linked Reference Spotlight (Direction 1: clean tap-to-trace glowing gold arc + dim unrelated)
    private var activeLinkedOriginId: String? = null
    private var activeLinkedFocusTargets: Set<String> = emptySet()
    private val linkedTraceArcPath = Path()
    private val linkedBannerRect = RectF()
    private val linkedJumpBtnRect = RectF()
    private val linkedProfileBtnRect = RectF()
    private val linkedCloseBtnRect = RectF()

    // ── State ─────────────────────────────────────────────────────
    private var allPersons: List<Person> = emptyList()
    private var displayPersons: List<Person> = emptyList()

    private var mode = "MAIN"
    private var highlightIds: Set<String> = emptySet()
    private var mrcaPersonId: String? = null
    private var mrcaPersonIds: Set<String> = emptySet()
    private var isAffinityTraceMode: Boolean = false
    private var focalPersonId: String? = null
    private var focalBeaconStartTime: Long = 0L
    private var tracePersonAId: String? = null

    private fun getFocalBeaconMetrics(): Pair<Float, Float> {
        val elapsed = if (!focalPersonId.isNullOrEmpty() && focalBeaconStartTime > 0L) {
            System.currentTimeMillis() - focalBeaconStartTime
        } else {
            Long.MAX_VALUE
        }
        if (elapsed >= 3600L) {
            return Pair(0f, 0f)
        }
        val fadeAlpha = when {
            elapsed <= 3000L -> 1.0f
            else -> (1.0f - (elapsed - 3000L) / 600f).coerceIn(0f, 1f)
        }
        // Heart-throbbing organic rhythm (~75 bpm -> 800ms cycle)
        val cycleFrac = ((elapsed % 800L) / 800.0) * 2.0 * Math.PI
        val throb = kotlin.math.sin(cycleFrac).toFloat().coerceIn(-1f, 1f)
        return Pair(fadeAlpha, throb)
    }
    private var tracePersonBId: String? = null

    data class FamilyUnit(
        val primary: Person,
        val spouse: Person?,
        var generation: Int,
        val children: MutableList<FamilyUnit> = mutableListOf(),
        val formerSpouses: MutableList<Person> = mutableListOf()
    ) {
        var width: Float = 0f
        var x: Float = 0f
    }
    private val familyUnits = mutableListOf<FamilyUnit>()

    private val posMap = mutableMapOf<String, PointF>()
    private var canvasW = 0f
    private var canvasH = 0f

    // In-memory circular bitmap cache + Base64 signature tracking so photo removals/updates refresh immediately
    private val avatarBitmapCache = mutableMapOf<String, Bitmap>()
    private val avatarPhotoSignatureCache = mutableMapOf<String, String>()

    data class PedigreeSlot(
        val index: Int,            // Ahnentafel index 1..31
        val level: Int,            // 0..4
        val childIndex: Int?,      // Index of child slot
        val isFather: Boolean,
        val person: Person?,
        val childPerson: Person?,
        val relationLabel: String,
        val cx: Float,
        val cy: Float
    )
    private val pedigreeSlots = mutableListOf<PedigreeSlot>()

    private data class HitArea(
        val cx: Float,
        val cy: Float,
        val r: Float,
        val tag: String,
        val w: Float = 0f,
        val h: Float = 0f
    )
    private val hitAreas = mutableListOf<HitArea>()

    private var offsetX = 0f
    private var offsetY = 0f
    private var scaleFactor = 1f
    private var isPinchScaling = false
    private var hadMultiTouchInGesture = false
    private var lastPinchEndMs = 0L
    private var lastPinchFocusX = 0f
    private var lastPinchFocusY = 0f

    private fun computeVisibleTreeContentRect(): RectF {
        if (mode == "PEDIGREE" && pedigreeSlots.isNotEmpty()) {
            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (slot in pedigreeSlots) {
                if (slot.cx < minX) minX = slot.cx
                if (slot.cx > maxX) maxX = slot.cx
                if (slot.cy < minY) minY = slot.cy
                if (slot.cy > maxY) maxY = slot.cy
            }
            return RectF(minX - CARD_W * 0.9f, minY - CARD_H * 0.9f, maxX + CARD_W * 0.9f, maxY + CARD_H * 0.9f)
        }
        if (posMap.isNotEmpty()) {
            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (pt in posMap.values) {
                if (pt.x < minX) minX = pt.x
                if (pt.x > maxX) maxX = pt.x
                if (pt.y < minY) minY = pt.y
                if (pt.y > maxY) maxY = pt.y
            }
            for (lr in precomputedLinkedRefs) {
                if (lr.cx < minX) minX = lr.cx
                if (lr.cx > maxX) maxX = lr.cx
                if (lr.cy < minY) minY = lr.cy
                if (lr.cy > maxY) maxY = lr.cy
            }
            for (ra in precomputedRoutedAdoptives) {
                if (ra.minX < minX) minX = ra.minX
                if (ra.maxX > maxX) maxX = ra.maxX
                if (ra.minY < minY) minY = ra.minY
                if (ra.maxY > maxY) maxY = ra.maxY
            }
            return RectF(
                minX - CARD_W * 0.9f - RULER_GUTTER_W * 0.5f,
                minY - CARD_H * 0.9f,
                maxX + CARD_W * 0.9f,
                maxY + CARD_H * 1.1f
            )
        }
        return RectF(0f, 0f, if (canvasW > 0f) canvasW else width.toFloat(), if (canvasH > 0f) canvasH else height.toFloat())
    }

    private fun clampTreeCameraBounds() {
        if (width <= 0 || height <= 0 || canvasW <= 0f || canvasH <= 0f) return
        val rect = computeVisibleTreeContentRect()
        val clamped = CanvasCameraMath.clampPivotOffsetCamera(
            camera = CanvasCameraMath.PivotOffsetCamera(offsetX, offsetY, scaleFactor),
            viewWidth = width.toFloat(),
            viewHeight = height.toFloat(),
            canvasW = canvasW,
            canvasH = canvasH,
            marginY = MARGIN,
            contentMinX = rect.left,
            contentMaxX = rect.right,
            contentMinY = rect.top,
            contentMaxY = rect.bottom
        )
        offsetX = clamped.offsetX
        offsetY = clamped.offsetY
    }

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
                isPinchScaling = true
                hadMultiTouchInGesture = true
                lastPinchFocusX = d.focusX
                lastPinchFocusY = d.focusY
                cameraAnimator?.cancel()
                return true
            }

            override fun onScale(d: ScaleGestureDetector): Boolean {
                if (width <= 0 || height <= 0) return false
                val rect = computeVisibleTreeContentRect()
                val updated = CanvasCameraMath.applyPivotOffsetPinchZoom(
                    camera = CanvasCameraMath.PivotOffsetCamera(offsetX, offsetY, scaleFactor),
                    viewWidth = width.toFloat(),
                    viewHeight = height.toFloat(),
                    canvasW = if (canvasW > 0f) canvasW else width.toFloat(),
                    canvasH = if (canvasH > 0f) canvasH else height.toFloat(),
                    marginY = MARGIN,
                    prevFocusX = lastPinchFocusX,
                    prevFocusY = lastPinchFocusY,
                    focusX = d.focusX,
                    focusY = d.focusY,
                    rawScaleFactor = d.scaleFactor,
                    minScale = 0.15f,
                    maxScale = 3.5f,
                    contentMinX = rect.left,
                    contentMaxX = rect.right,
                    contentMinY = rect.top,
                    contentMaxY = rect.bottom
                )
                offsetX = updated.offsetX
                offsetY = updated.offsetY
                scaleFactor = updated.scale
                lastPinchFocusX = d.focusX
                lastPinchFocusY = d.focusY
                invalidate()
                return true
            }

            override fun onScaleEnd(d: ScaleGestureDetector) {
                isPinchScaling = false
                lastPinchEndMs = SystemClock.uptimeMillis()
            }
        }).apply {
        isQuickScaleEnabled = false
    }

    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (isPinchScaling || scaleDetector.isInProgress || e2.pointerCount > 1) return false
                if (SystemClock.uptimeMillis() - lastPinchEndMs < CanvasCameraMath.POST_SCALE_PAN_COOLDOWN_MS) return false
                cameraAnimator?.cancel()
                offsetX -= dx / scaleFactor
                offsetY -= dy / scaleFactor
                clampTreeCameraBounds()
                invalidate()
                return true
            }
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (hadMultiTouchInGesture || isPinchScaling) return false
                if (SystemClock.uptimeMillis() - lastPinchEndMs < 120L) return false
                handleTap(e.x, e.y); return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (hadMultiTouchInGesture || isPinchScaling) return false
                if (scaleFactor > 1.6f) {
                    resetView()
                } else {
                    cameraAnimator?.cancel()
                    val oldScale = scaleFactor
                    scaleFactor = (scaleFactor * 1.6f).coerceAtMost(3.5f)
                    val pivotX = width / 2f
                    val pivotY = height / 2f
                    offsetX += (e.x - pivotX) * (1f / scaleFactor - 1f / oldScale)
                    offsetY += (e.y - pivotY) * (1f / scaleFactor - 1f / oldScale)
                    clampTreeCameraBounds()
                    invalidate()
                }
                return true
            }
        })

    fun zoomIn() {
        cameraAnimator?.cancel()
        scaleFactor = (scaleFactor * 1.3f).coerceIn(0.15f, 3.5f)
        clampTreeCameraBounds()
        invalidate()
    }
    fun zoomOut() {
        cameraAnimator?.cancel()
        scaleFactor = (scaleFactor / 1.3f).coerceIn(0.15f, 3.5f)
        clampTreeCameraBounds()
        invalidate()
    }

    fun scrollToGeneration(genRow: Int) {
        if (width <= 0 || height <= 0) {
            post { scrollToGeneration(genRow) }
            return
        }
        val rowCy = genRowNodeY(genRow)
        val rowNodes = gridResult?.nodes?.filter { it.genRow == genRow }.orEmpty()
        val midX = if (rowNodes.isNotEmpty()) {
            rowNodes.mapNotNull { posMap[it.person.id]?.x }.average().toFloat()
        } else {
            canvasW / 2f
        }
        val targetScale = scaleFactor.coerceIn(0.65f, 1.35f)
        val targetOffsetX = (width / 2f - midX) - (width - canvasW) / 2f
        val targetOffsetY = (height / 2f - rowCy) - MARGIN / 2f
        animateCamera(targetScale, targetOffsetX, targetOffsetY)
        onGenerationSummaryChanged?.invoke(gridResult?.generationEraLabels ?: emptyMap(), genRow)
    }

    fun revealAndCenterPerson(personId: String) {
        if (allPersons.isEmpty()) return
        focalPersonId = personId
        focalBeaconStartTime = System.currentTimeMillis()
        val reveal = TreeGridLayoutEngine.computeFullRevealStateForPerson(
            persons = allPersons,
            targetPersonId = personId,
            currentUnfoldedClans = unfoldedClanKeys,
            currentFoldedUnions = foldedUnionIds,
            currentExpandedFormerWingHubIds = expandedFormerWingHubIds,
            currentActiveFormerIndexByHub = activeFormerIndexByHub,
            currentClanGenDepthByKey = clanGenDepthByKey,
            currentClanSiblingPageByKey = clanSiblingPageByKey,
            currentUnfoldedPaginatedChildUnions = unfoldedPaginatedChildUnions,
            focalPersonId = focalPersonId,
            currentFoldedHomeClans = foldedHomeClanKeys,
            currentActiveCoParentIndexByHub = activeCoParentIndexByHub,
            currentFullExpandedClanKeys = fullExpandedClanKeys,
            mergedBridgePersonIds = if (isMergedClanSpaceMode) mergedBridgePersonIds else emptySet()
        )
        unfoldedClanKeys.clear()
        unfoldedClanKeys.addAll(reveal.unfoldedClans)
        foldedHomeClanKeys.clear()
        foldedHomeClanKeys.addAll(reveal.foldedHomeClans)
        fullExpandedClanKeys.clear()
        fullExpandedClanKeys.addAll(reveal.fullExpandedClanKeys)
        clanGenDepthByKey.clear()
        clanGenDepthByKey.putAll(reveal.clanGenDepthByKey)
        clanSiblingPageByKey.clear()
        clanSiblingPageByKey.putAll(reveal.clanSiblingPageByKey)
        unfoldedPaginatedChildUnions.clear()
        unfoldedPaginatedChildUnions.addAll(reveal.unfoldedPaginatedChildUnions)
        foldedUnionIds.clear()
        foldedUnionIds.addAll(reveal.foldedUnions)
        expandedFormerWingHubIds.clear()
        expandedFormerWingHubIds.addAll(reveal.expandedFormerWingHubIds)
        activeFormerIndexByHub.clear()
        activeFormerIndexByHub.putAll(reveal.activeFormerIndexByHub)
        activeCoParentIndexByHub.clear()
        activeCoParentIndexByHub.putAll(reveal.activeCoParentIndexByHub)
        hasInitializedAutoFold = true
        updateDisplayPersons()
        if (mode == "MAIN" && activeBloodlineLens != "ALL") {
            revealHiddenBranchesForActiveLens()
        }
        post { centerOnPerson(personId, animate = true) }
    }

    fun revealAndFocusNewMember(personId: String) {
        if (allPersons.isEmpty()) return
        val reveal = TreeGridLayoutEngine.computeFullRevealStateForPerson(
            persons = allPersons,
            targetPersonId = personId,
            currentUnfoldedClans = unfoldedClanKeys,
            currentFoldedUnions = foldedUnionIds,
            currentExpandedFormerWingHubIds = expandedFormerWingHubIds,
            currentActiveFormerIndexByHub = activeFormerIndexByHub,
            currentClanGenDepthByKey = clanGenDepthByKey,
            currentClanSiblingPageByKey = clanSiblingPageByKey,
            currentUnfoldedPaginatedChildUnions = unfoldedPaginatedChildUnions,
            focalPersonId = focalPersonId,
            currentFoldedHomeClans = foldedHomeClanKeys,
            currentActiveCoParentIndexByHub = activeCoParentIndexByHub,
            currentFullExpandedClanKeys = fullExpandedClanKeys,
            mergedBridgePersonIds = if (isMergedClanSpaceMode) mergedBridgePersonIds else emptySet()
        )
        unfoldedClanKeys.clear()
        unfoldedClanKeys.addAll(reveal.unfoldedClans)
        foldedHomeClanKeys.clear()
        foldedHomeClanKeys.addAll(reveal.foldedHomeClans)
        fullExpandedClanKeys.clear()
        fullExpandedClanKeys.addAll(reveal.fullExpandedClanKeys)
        clanGenDepthByKey.clear()
        clanGenDepthByKey.putAll(reveal.clanGenDepthByKey)
        clanSiblingPageByKey.clear()
        clanSiblingPageByKey.putAll(reveal.clanSiblingPageByKey)
        unfoldedPaginatedChildUnions.clear()
        unfoldedPaginatedChildUnions.addAll(reveal.unfoldedPaginatedChildUnions)
        foldedUnionIds.clear()
        foldedUnionIds.addAll(reveal.foldedUnions)
        expandedFormerWingHubIds.clear()
        expandedFormerWingHubIds.addAll(reveal.expandedFormerWingHubIds)
        activeFormerIndexByHub.clear()
        activeFormerIndexByHub.putAll(reveal.activeFormerIndexByHub)
        activeCoParentIndexByHub.clear()
        activeCoParentIndexByHub.putAll(reveal.activeCoParentIndexByHub)
        hasInitializedAutoFold = true
        updateDisplayPersons()
        post { centerOnPerson(personId, animate = true) }
    }

    fun toggleConnectedClan(clan: TreeGridLayoutEngine.ConnectedClanSummary) {
        if (clan.isHomeClan) {
            if (clan.clanKey in foldedHomeClanKeys) {
                foldedHomeClanKeys.remove(clan.clanKey)
            } else {
                foldedHomeClanKeys.add(clan.clanKey)
            }
        } else {
            val unfolding = clan.clanKey !in unfoldedClanKeys
            if (unfolding) {
                if (isFocusFoldEnabled) {
                    unfoldedClanKeys.clear()
                    fullExpandedClanKeys.clear()
                    clanGenDepthByKey.clear()
                    clanSiblingPageByKey.clear()
                }
                unfoldedClanKeys.add(clan.clanKey)
                fullExpandedClanKeys.remove(clan.clanKey)
                clanGenDepthByKey[clan.clanKey] = 1
                clanSiblingPageByKey[clan.clanKey] = 0
            } else {
                unfoldedClanKeys.remove(clan.clanKey)
                fullExpandedClanKeys.remove(clan.clanKey)
                clanGenDepthByKey.remove(clan.clanKey)
                clanSiblingPageByKey.remove(clan.clanKey)
            }
        }
        hasInitializedAutoFold = true
        computeMainDownwardLayout()
        resetView()
    }

    fun getConnectedClanForPerson(personId: String): TreeGridLayoutEngine.ConnectedClanSummary? {
        val target = personId.trim().lowercase()
        return gridResult?.connectedClans?.firstOrNull {
            it.bridgePersonId.trim().lowercase() == target
        }
    }

    fun getExtraCoParentWingForPerson(personId: String): TreeGridLayoutEngine.ExtraCoParentWingSpec? {
        val target = personId.trim().lowercase()
        return gridResult?.extraCoParentWings?.firstOrNull {
            it.hubPersonId.trim().lowercase() == target || it.activeOtherParentId.trim().lowercase() == target
        }
    }

    fun selectExtraCoParentIndex(hubPersonId: String, index: Int) {
        activeCoParentIndexByHub[hubPersonId] = index
        hasInitializedAutoFold = true
        computeMainDownwardLayout()
        invalidate()
        post { centerOnPerson(hubPersonId, animate = true, updateFocal = false) }
    }

    fun selectFormerSpouseIndex(hubPersonId: String, index: Int) {
        expandedFormerWingHubIds.add(hubPersonId)
        activeFormerIndexByHub[hubPersonId] = index
        computeMainDownwardLayout()
        invalidate()
    }

    fun expandAllBranches() {
        val result = gridResult ?: return
        foldedUnionIds.clear()
        foldedHomeClanKeys.clear()
        unfoldedClanKeys.addAll(result.clanKeysByBridgePerson.values.filterNot { it.startsWith("home_") })
        hasInitializedAutoFold = true
        updateDisplayPersons()
        post { resetView() }
    }

    fun resetFoldDefaults() {
        unfoldedClanKeys.clear()
        foldedHomeClanKeys.clear()
        fullExpandedClanKeys.clear()
        clanGenDepthByKey.clear()
        clanSiblingPageByKey.clear()
        unfoldedPaginatedChildUnions.clear()
        foldedUnionIds.clear()
        expandedFormerWingHubIds.clear()
        activeFormerIndexByHub.clear()
        activeCoParentIndexByHub.clear()
        hasInitializedAutoFold = false
        updateDisplayPersons()
        post { resetView() }
    }

    fun toggleFocusFold(enabled: Boolean) {
        isFocusFoldEnabled = enabled
    }

    private fun animateCamera(targetScale: Float, targetOffsetX: Float, targetOffsetY: Float) {
        cameraAnimator?.cancel()
        val startScale = scaleFactor
        val startOffsetX = offsetX
        val startOffsetY = offsetY
        cameraAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420L
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { va ->
                val frac = va.animatedFraction
                scaleFactor = startScale + (targetScale - startScale) * frac
                offsetX = startOffsetX + (targetOffsetX - startOffsetX) * frac
                offsetY = startOffsetY + (targetOffsetY - startOffsetY) * frac
                invalidate()
            }
            start()
        }
    }
    fun centerOnPerson(personId: String, animate: Boolean = true, updateFocal: Boolean = true) {
        if (width <= 0 || height <= 0) {
            post { centerOnPerson(personId, animate, updateFocal) }
            return
        }

        if (updateFocal) {
            val existsInTree = allPersons.any { it.id == personId }
            val focalChanged = existsInTree && focalPersonId != personId
            if (existsInTree) {
                focalPersonId = personId
                focalBeaconStartTime = System.currentTimeMillis()
                postInvalidateOnAnimation()
            }
            if (focalChanged) {
                precomputeCardDisplayData()
                if (mode == "MAIN" && activeBloodlineLens != "ALL") {
                    revealHiddenBranchesForActiveLens()
                }
            }
        }
        val pt = posMap[personId] ?: return

        val targetScale = 0.78f.coerceIn(0.55f, 1.4f)
        val targetOffsetX = (width / 2f - pt.x) - (width - canvasW) / 2f
        val targetOffsetY = (height * 0.51f - pt.y) - MARGIN / 2f

        cameraAnimator?.cancel()

        if (!animate) {
            scaleFactor = targetScale
            offsetX = targetOffsetX
            offsetY = targetOffsetY
            invalidate()
            return
        }

        val startScale = scaleFactor
        val startOffsetX = offsetX
        val startOffsetY = offsetY

        cameraAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450L
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { va ->
                val frac = va.animatedFraction
                scaleFactor = startScale + (targetScale - startScale) * frac
                offsetX = startOffsetX + (targetOffsetX - startOffsetX) * frac
                offsetY = startOffsetY + (targetOffsetY - startOffsetY) * frac
                invalidate()
            }
            start()
        }
    }

    fun resetView() {
        if (posMap.isNotEmpty() && width > 0 && height > 0) {
            var rawMinX = posMap.values.minOf { it.x }
            var rawMaxX = posMap.values.maxOf { it.x }
            var rawMinY = posMap.values.minOf { it.y }
            var rawMaxY = posMap.values.maxOf { it.y }
            for (lr in precomputedLinkedRefs) {
                rawMinX = minOf(rawMinX, lr.cx)
                rawMaxX = maxOf(rawMaxX, lr.cx)
                rawMinY = minOf(rawMinY, lr.cy)
                rawMaxY = maxOf(rawMaxY, lr.cy)
            }
            for (ra in precomputedRoutedAdoptives) {
                rawMinX = minOf(rawMinX, ra.minX)
                rawMaxX = maxOf(rawMaxX, ra.maxX)
                rawMinY = minOf(rawMinY, ra.minY)
                rawMaxY = maxOf(rawMaxY, ra.maxY)
            }
            for (cp in precomputedClanPills) {
                rawMinX = minOf(rawMinX, cp.cx - cp.w / 2f)
                rawMaxX = maxOf(rawMaxX, cp.cx + cp.w / 2f)
                rawMinY = minOf(rawMinY, cp.cy - cp.h / 2f)
                rawMaxY = maxOf(rawMaxY, cp.cy + cp.h / 2f)
            }
            for (cb in precomputedClanBoxes) {
                rawMinX = minOf(rawMinX, cb.minX)
                rawMaxX = maxOf(rawMaxX, cb.maxX)
                rawMinY = minOf(rawMinY, cb.minY)
                rawMaxY = maxOf(rawMaxY, cb.maxY)
            }
            val minX = rawMinX - CARD_W * 0.7f
            val maxX = rawMaxX + CARD_W * 0.7f
            val minY = rawMinY - CARD_H * 0.7f
            val maxY = rawMaxY + CARD_H * 0.7f
            val treeW = maxOf(maxX - minX, CARD_W * 2)
            val treeH = maxOf(maxY - minY, CARD_H * 2)
            // Keep entire fitted tree cleanly to the right of the sticky left GEN N ruler pills (8dp..62dp)
            val rulerSafeLeftPx = if (mode != "PEDIGREE" && !isExportMode) 68f * dp else 16f * dp
            val safeRightPx = width - 16f * dp
            val usableW = (safeRightPx - rulerSafeLeftPx).coerceAtLeast(width * 0.65f)
            val safeCenterX = (rulerSafeLeftPx + safeRightPx) / 2f
            val fitScale = minOf(usableW * 0.96f / treeW, height * 0.84f / treeH).coerceIn(0.15f, 1.15f)
            val midX = (minX + maxX) / 2f
            val midY = (minY + maxY) / 2f
            scaleFactor = fitScale
            offsetX = (safeCenterX - width / 2f) / fitScale + canvasW / 2f - midX
            offsetY = (height / 2f - midY) - MARGIN / 2f
        } else {
            scaleFactor = 1.0f
            offsetX = 0f
            offsetY = 0f
        }
        invalidate()
    }

    fun frameTracePath() {
        if (width <= 0 || height <= 0) {
            post { frameTracePath() }
            return
        }
        val targetIds = highlightIds + mrcaPersonIds + listOfNotNull(mrcaPersonId, tracePersonAId, tracePersonBId)
        val targetPoints = targetIds.mapNotNull { posMap[it] }
        if (targetPoints.isEmpty()) return

        val minX = targetPoints.minOf { it.x } - CARD_W
        val maxX = targetPoints.maxOf { it.x } + CARD_W
        val minY = targetPoints.minOf { it.y } - CARD_H
        val maxY = targetPoints.maxOf { it.y } + CARD_H

        val pathW = maxOf(maxX - minX, CARD_W * 2)
        val pathH = maxOf(maxY - minY, CARD_H * 2)

        val fitScaleX = width * 0.82f / pathW
        val fitScaleY = height * 0.72f / pathH
        val newScale = minOf(fitScaleX, fitScaleY).coerceIn(0.15f, 1.15f)

        val midX = (minX + maxX) / 2f
        val midY = (minY + maxY) / 2f

        cameraAnimator?.cancel()
        scaleFactor = newScale
        offsetX = (width / 2f - midX) - (width - canvasW) / 2f
        offsetY = (height * 0.52f - midY) - MARGIN / 2f
        invalidate()
    }

    private fun hasSameTopology(oldList: List<Person>, newList: List<Person>): Boolean {
        if (oldList.size != newList.size) return false
        val oldMap = oldList.associateBy { it.id }
        for (np in newList) {
            val op = oldMap[np.id] ?: return false
            if (op.fatherId != np.fatherId ||
                op.motherId != np.motherId ||
                op.spouseId != np.spouseId ||
                op.formerSpouseIds != np.formerSpouseIds ||
                op.gender != np.gender ||
                op.fatherRelationshipType != np.fatherRelationshipType ||
                op.motherRelationshipType != np.motherRelationshipType ||
                op.adoptiveFatherId != np.adoptiveFatherId ||
                op.adoptiveMotherId != np.adoptiveMotherId ||
                op.birthDate != np.birthDate ||
                op.birthOrder != np.birthOrder ||
                op.birthType != np.birthType ||
                op.multipleBirthOrder != np.multipleBirthOrder ||
                op.twinGroupId != np.twinGroupId ||
                op.isIdenticalTwin != np.isIdenticalTwin ||
                op.isVerifiedConsanguineousBirth != np.isVerifiedConsanguineousBirth
            ) {
                return false
            }
        }
        return true
    }

    private fun ensureTraceTargetsRevealed() {
        if (this.mode != "TRACE_HIGHLIGHT" || allPersons.isEmpty()) return
        val toReveal = this.highlightIds + this.mrcaPersonIds +
            listOfNotNull(this.mrcaPersonId, this.tracePersonAId, this.tracePersonBId)
        toReveal.forEach { tid ->
            val reveal = TreeGridLayoutEngine.computeFullRevealStateForPerson(
                persons = allPersons,
                targetPersonId = tid,
                currentUnfoldedClans = unfoldedClanKeys,
                currentFoldedUnions = foldedUnionIds,
                currentExpandedFormerWingHubIds = expandedFormerWingHubIds,
                currentActiveFormerIndexByHub = activeFormerIndexByHub,
                currentClanGenDepthByKey = clanGenDepthByKey,
                currentClanSiblingPageByKey = clanSiblingPageByKey,
                currentUnfoldedPaginatedChildUnions = unfoldedPaginatedChildUnions,
                focalPersonId = focalPersonId,
                currentFoldedHomeClans = foldedHomeClanKeys,
                currentActiveCoParentIndexByHub = activeCoParentIndexByHub,
                currentFullExpandedClanKeys = fullExpandedClanKeys,
                mergedBridgePersonIds = if (isMergedClanSpaceMode) mergedBridgePersonIds else emptySet()
            )
            unfoldedClanKeys.clear()
            unfoldedClanKeys.addAll(reveal.unfoldedClans)
            foldedHomeClanKeys.clear()
            foldedHomeClanKeys.addAll(reveal.foldedHomeClans)
            fullExpandedClanKeys.clear()
            fullExpandedClanKeys.addAll(reveal.fullExpandedClanKeys)
            clanGenDepthByKey.clear()
            clanGenDepthByKey.putAll(reveal.clanGenDepthByKey)
            clanSiblingPageByKey.clear()
            clanSiblingPageByKey.putAll(reveal.clanSiblingPageByKey)
            unfoldedPaginatedChildUnions.clear()
            unfoldedPaginatedChildUnions.addAll(reveal.unfoldedPaginatedChildUnions)
            foldedUnionIds.clear()
            foldedUnionIds.addAll(reveal.foldedUnions)
            expandedFormerWingHubIds.clear()
            expandedFormerWingHubIds.addAll(reveal.expandedFormerWingHubIds)
            activeFormerIndexByHub.clear()
            activeFormerIndexByHub.putAll(reveal.activeFormerIndexByHub)
        }
        hasInitializedAutoFold = true
    }

    fun setDataAndMode(
        list: List<Person>,
        mode: String,
        highlightIds: Set<String>,
        mrcaId: String?,
        focalPedigreeId: String?,
        personAId: String? = null,
        personBId: String? = null,
        mrcaIds: Set<String> = emptySet(),
        isAffinityTrace: Boolean = false,
        forceRefresh: Boolean = false
    ) {
        val newIdSet = list.map { it.id }.toSet()
        val overlap = if (lastTreePersonIdSet.isEmpty()) newIdSet.size else newIdSet.count { it in lastTreePersonIdSet }
        val isDifferentTree = lastTreePersonIdSet.isNotEmpty() &&
            overlap * 2 < minOf(lastTreePersonIdSet.size, newIdSet.size).coerceAtLeast(1)
        if (isDifferentTree) {
            hasInitializedAutoFold = false
            unfoldedClanKeys.clear()
            foldedHomeClanKeys.clear()
            fullExpandedClanKeys.clear()
            clanGenDepthByKey.clear()
            clanSiblingPageByKey.clear()
            unfoldedPaginatedChildUnions.clear()
            foldedUnionIds.clear()
            expandedFormerWingHubIds.clear()
            activeFormerIndexByHub.clear()
            gridResult = null
        }
        lastTreePersonIdSet = newIdSet

        val resolvedMrcaIds = if (mrcaIds.isNotEmpty()) mrcaIds else setOfNotNull(mrcaId)
        val sameModeAndHighlights =
                this.mode == mode &&
                this.highlightIds == highlightIds &&
                this.mrcaPersonId == mrcaId &&
                this.mrcaPersonIds == resolvedMrcaIds &&
                this.isAffinityTraceMode == isAffinityTrace &&
                this.focalPersonId == focalPedigreeId &&
                this.tracePersonAId == personAId &&
                this.tracePersonBId == personBId
        val sameData = !forceRefresh && allPersons == list && sameModeAndHighlights
        val sameTopologyOnly = !forceRefresh &&
                sameModeAndHighlights &&
                displayPersons.isNotEmpty() &&
                posMap.isNotEmpty() &&
                hasSameTopology(allPersons, list)

        allPersons = list
        this.mode = mode
        this.highlightIds = highlightIds
        this.mrcaPersonId = mrcaId
        this.mrcaPersonIds = resolvedMrcaIds
        this.isAffinityTraceMode = isAffinityTrace
        if (focalPedigreeId != null && focalPedigreeId != this.focalPersonId) {
            this.focalBeaconStartTime = System.currentTimeMillis()
        } else if (focalPedigreeId == null) {
            this.focalBeaconStartTime = 0L
        }
        this.focalPersonId = focalPedigreeId
        this.tracePersonAId = personAId
        this.tracePersonBId = personBId
        ensureTraceTargetsRevealed()

        // Evict removed persons' bitmaps to prevent native memory leaks
        val currentIds = list.map { it.id }.toSet()
        val it = avatarBitmapCache.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (!currentIds.contains(entry.key)) {
                it.remove()
                avatarPhotoSignatureCache.remove(entry.key)
            }
        }
        updateAvatarBitmaps(list)

        if (sameTopologyOnly) {
            val byId = allPersons.associateBy { it.id }
            displayPersons = displayPersons.map { byId[it.id] ?: it }
            precomputeCardDisplayData()
            if (mode == "MAIN" && activeBloodlineLens != "ALL") {
                revealHiddenBranchesForActiveLens()
            }
            invalidate()
        } else if (!sameData || displayPersons.isEmpty()) {
            updateDisplayPersons()
            if (mode == "MAIN" && activeBloodlineLens != "ALL") {
                revealHiddenBranchesForActiveLens()
            }
        }
        if (mode == "TRACE_HIGHLIGHT") {
            post { frameTracePath() }
        }
    }

    fun evictAvatar(personId: String) {
        avatarBitmapCache.remove(personId)
        avatarPhotoSignatureCache.remove(personId)
        invalidate()
    }

    fun getAllPersons(): List<Person> = allPersons

    fun setPersons(list: List<Person>) {
        val safeList = com.example.btproject2.engine.TreeValidationIntegrityGuard.sanitizeForTreePlotting(list)
        if (allPersons == safeList && displayPersons.isNotEmpty()) return
        allPersons = safeList
        // Evict removed persons' bitmaps to prevent native memory leaks
        val currentIds = safeList.map { it.id }.toSet()
        val it = avatarBitmapCache.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (!currentIds.contains(entry.key)) {
                it.remove()
                avatarPhotoSignatureCache.remove(entry.key)
            }
        }
        todayBirthdayPersonIds.clear()
        try {
            val todayMilestones = com.example.btproject2.utils.HeritageMilestoneEngine.findMilestonesForDate(safeList)
            for (m in todayMilestones) {
                if (m.category == com.example.btproject2.utils.HeritageMilestoneEngine.MilestoneCategory.BIRTHDAY) {
                    todayBirthdayPersonIds.add(m.personId)
                }
            }
        } catch (_: Throwable) {
        }
        updateAvatarBitmaps(safeList)
        updateDisplayPersons()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        avatarBitmapCache.clear()
        avatarPhotoSignatureCache.clear()
        cardDisplayCache.clear()
        precomputedAdoptiveArcs.clear()
    }

    private fun updateAvatarBitmaps(list: List<Person>) {
        val diameter = (NODE_RADIUS * 2).toInt().coerceAtLeast(96)
        var removedAny = false
        val toDecode = ArrayList<Pair<Person, String>>()
        for (p in list) {
            val sig = com.example.btproject2.utils.GenderMedallionPalette.photoSignature(p.photoBase64)
            if (sig.isEmpty()) {
                if (avatarBitmapCache.remove(p.id) != null) removedAny = true
                avatarPhotoSignatureCache.remove(p.id)
            } else if (avatarPhotoSignatureCache[p.id] != sig || avatarBitmapCache[p.id]?.isRecycled != false) {
                toDecode.add(p to sig)
            }
        }
        if (removedAny) postInvalidate()
        if (toDecode.isEmpty()) return

        Thread {
            val decodedPairs = ArrayList<Triple<String, String, Bitmap>>()
            toDecode.forEach { (p, sig) ->
                val raw = DocumentHelper.decodeBase64Bitmap(p.photoBase64, targetSize = diameter)
                if (raw != null) {
                    val circ = DocumentHelper.getCircularBitmap(raw, diameter)
                    if (raw != circ && !raw.isRecycled) {
                        raw.recycle()
                    }
                    decodedPairs.add(Triple(p.id, sig, circ))
                }
            }
            if (decodedPairs.isNotEmpty()) {
                post {
                    for ((pid, sig, circ) in decodedPairs) {
                        val latestSig = com.example.btproject2.utils.GenderMedallionPalette.photoSignature(
                            allPersons.find { it.id == pid }?.photoBase64
                        )
                        if (latestSig == sig) {
                            avatarBitmapCache[pid] = circ
                            avatarPhotoSignatureCache[pid] = sig
                        }
                    }
                    invalidate()
                }
            }
        }.start()
    }

    fun setMode(
        mode: String,
        highlightIds: Set<String>,
        mrcaId: String?,
        focalPedigreeId: String?,
        personAId: String? = null,
        personBId: String? = null,
        mrcaIds: Set<String> = emptySet(),
        isAffinityTrace: Boolean = false
    ) {
        val resolvedMrcaIds = if (mrcaIds.isNotEmpty()) mrcaIds else setOfNotNull(mrcaId)
        if (this.mode == mode &&
            this.highlightIds == highlightIds &&
            this.mrcaPersonId == mrcaId &&
            this.mrcaPersonIds == resolvedMrcaIds &&
            this.isAffinityTraceMode == isAffinityTrace &&
            this.focalPersonId == focalPedigreeId &&
            this.tracePersonAId == personAId &&
            this.tracePersonBId == personBId &&
            displayPersons.isNotEmpty()
        ) {
            return
        }
        this.mode = mode
        this.highlightIds = highlightIds
        this.mrcaPersonId = mrcaId
        this.mrcaPersonIds = resolvedMrcaIds
        this.isAffinityTraceMode = isAffinityTrace
        if (focalPedigreeId != null && focalPedigreeId != this.focalPersonId) {
            this.focalBeaconStartTime = System.currentTimeMillis()
        } else if (focalPedigreeId == null) {
            this.focalBeaconStartTime = 0L
        }
        this.focalPersonId = focalPedigreeId
        this.tracePersonAId = personAId
        this.tracePersonBId = personBId
        ensureTraceTargetsRevealed()
        updateDisplayPersons()
        if (mode == "MAIN" && activeBloodlineLens != "ALL") {
            revealHiddenBranchesForActiveLens()
        }
        if (mode == "TRACE_HIGHLIGHT") {
            post { frameTracePath() }
        }
    }

    private fun revealHiddenBranchesForActiveLens(): Boolean {
        if (mode != "MAIN" || activeBloodlineLens == "ALL" || displayPersons.isEmpty()) return false

        val targetIds = LinkedHashSet<String>()
        if (activeBloodlineLens == "PATERNAL" || activeBloodlineLens == "MATERNAL") {
            displayPersons.forEach { p ->
                if (p.id != focalPersonId &&
                    cardDisplayCache[p.id]?.isDimmedByLens == false &&
                    !posMap.containsKey(p.id)
                ) {
                    targetIds.add(p.id)
                }
            }
        } else {
            val focalId = focalPersonId
            if (!focalId.isNullOrBlank()) {
                val byId = displayPersons.associateBy { it.id }
                val visited = HashSet<String>()
                val queue = ArrayDeque<Pair<String, Int>>()
                queue.add(focalId to 0)
                while (queue.isNotEmpty()) {
                    val (currId, depth) = queue.removeFirst()
                    if (!visited.add(currId) || depth >= 16) continue
                    val p = byId[currId] ?: continue
                    if (currId != focalId &&
                        cardDisplayCache[currId]?.isDimmedByLens == false &&
                        !posMap.containsKey(currId)
                    ) {
                        targetIds.add(currId)
                    }
                    if (com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(p.fatherRelationshipType)) {
                        p.fatherId?.takeIf { it.isNotBlank() }?.let { queue.add(it to (depth + 1)) }
                    }
                    if (com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(p.motherRelationshipType)) {
                        p.motherId?.takeIf { it.isNotBlank() }?.let { queue.add(it to (depth + 1)) }
                    }
                }
            }
        }

        if (targetIds.isEmpty()) return false

        var curClans = unfoldedClanKeys.toSet()
        var curFoldedHome = foldedHomeClanKeys.toSet()
        var curFolded = foldedUnionIds.toSet()
        var curExpandedWings = expandedFormerWingHubIds.toSet()
        var curActiveFormer = activeFormerIndexByHub.toMap()
        var curClanDepth = clanGenDepthByKey.toMap()
        var curClanSibPage = clanSiblingPageByKey.toMap()
        var curUnfoldedPagKids = unfoldedPaginatedChildUnions.toSet()
        var changed = false
        for (tid in targetIds) {
            val reveal = TreeGridLayoutEngine.computeFullRevealStateForPerson(
                persons = displayPersons,
                targetPersonId = tid,
                currentUnfoldedClans = curClans,
                currentFoldedUnions = curFolded,
                currentExpandedFormerWingHubIds = curExpandedWings,
                currentActiveFormerIndexByHub = curActiveFormer,
                currentClanGenDepthByKey = curClanDepth,
                currentClanSiblingPageByKey = curClanSibPage,
                currentUnfoldedPaginatedChildUnions = curUnfoldedPagKids,
                focalPersonId = focalPersonId,
                currentFoldedHomeClans = curFoldedHome,
                mergedBridgePersonIds = if (isMergedClanSpaceMode) mergedBridgePersonIds else emptySet()
            )
            if (reveal.unfoldedClans != curClans ||
                reveal.foldedHomeClans != curFoldedHome ||
                reveal.foldedUnions != curFolded ||
                reveal.expandedFormerWingHubIds != curExpandedWings ||
                reveal.activeFormerIndexByHub != curActiveFormer ||
                reveal.clanGenDepthByKey != curClanDepth ||
                reveal.clanSiblingPageByKey != curClanSibPage ||
                reveal.unfoldedPaginatedChildUnions != curUnfoldedPagKids
            ) {
                curClans = reveal.unfoldedClans
                curFoldedHome = reveal.foldedHomeClans
                curFolded = reveal.foldedUnions
                curExpandedWings = reveal.expandedFormerWingHubIds
                curActiveFormer = reveal.activeFormerIndexByHub
                curClanDepth = reveal.clanGenDepthByKey
                curClanSibPage = reveal.clanSiblingPageByKey
                curUnfoldedPagKids = reveal.unfoldedPaginatedChildUnions
                changed = true
            }
        }
        if (!changed) return false

        unfoldedClanKeys.clear()
        unfoldedClanKeys.addAll(curClans)
        foldedHomeClanKeys.clear()
        foldedHomeClanKeys.addAll(curFoldedHome)
        clanGenDepthByKey.clear()
        clanGenDepthByKey.putAll(curClanDepth)
        clanSiblingPageByKey.clear()
        clanSiblingPageByKey.putAll(curClanSibPage)
        unfoldedPaginatedChildUnions.clear()
        unfoldedPaginatedChildUnions.addAll(curUnfoldedPagKids)
        foldedUnionIds.clear()
        foldedUnionIds.addAll(curFolded)
        expandedFormerWingHubIds.clear()
        expandedFormerWingHubIds.addAll(curExpandedWings)
        activeFormerIndexByHub.clear()
        activeFormerIndexByHub.putAll(curActiveFormer)
        hasInitializedAutoFold = true
        computeMainDownwardLayout()
        return true
    }

    fun setBloodlineLens(lens: String): LensApplyResult {
        this.activeBloodlineLens = lens
        precomputeCardDisplayData()
        val expanded = revealHiddenBranchesForActiveLens()
        if (!expanded && mode != "PEDIGREE" && displayPersons.isNotEmpty()) {
            computeMainDownwardLayout()
        }
        invalidate()
        val focalName = allPersons.find { it.id == focalPersonId }?.firstName?.trim().orEmpty()
        val matchingCount = allPersons.count { p ->
            p.id != focalPersonId && cardDisplayCache[p.id]?.isDimmedByLens == false
        }
        return LensApplyResult(
            lens = lens,
            matchingRelativeCount = matchingCount,
            autoExpandedHiddenBranch = expanded,
            focalName = focalName
        )
    }

    private fun updateDisplayPersons() {
        if (mode == "PEDIGREE" && !focalPersonId.isNullOrEmpty()) {
            val byId = allPersons.associateBy { it.id }
            val ancestorSet = mutableSetOf<String>()
            val queue = ArrayDeque<String>()
            queue.add(focalPersonId!!)

            while (queue.isNotEmpty()) {
                val currId = queue.removeFirst()
                if (ancestorSet.add(currId)) {
                    val p = byId[currId] ?: continue
                    if (com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(p.fatherRelationshipType)) {
                        p.fatherId?.let { if (it.isNotEmpty()) queue.add(it) }
                    }
                    if (com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(p.motherRelationshipType)) {
                        p.motherId?.let { if (it.isNotEmpty()) queue.add(it) }
                    }
                }
            }
            displayPersons = allPersons.filter { ancestorSet.contains(it.id) }
        } else {
            displayPersons = allPersons
        }

        computeLayout()
        invalidate()
    }

    fun refreshPrivacyDisplay() {
        precomputeCardDisplayData()
        invalidate()
    }

    private fun precomputeCardDisplayData() {
        cardDisplayCache.clear()
        precomputedAdoptiveArcs.clear()
        litCandlePersonIds.clear()
        val roleForMask = if (isViewerMode) {
            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
        } else {
            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR
        }
        val hideVitalGlobal = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, roleForMask)
        allPersons.forEach { p ->
            if (!p.isLiving && !hideVitalGlobal && com.example.btproject2.services.MilestoneNotificationManager.isCandleLit(context, p.id)) {
                litCandlePersonIds.add(p.id)
            }
        }
        val focalPerson = allPersons.find { it.id == focalPersonId }
        val maxTextWidth = CARD_W - 10f * dp
        val tempPaintFirst = TextPaint(pFirstName)
        val tempPaintLast = TextPaint(pLastName)
        val tempPaintTitle = TextPaint(pTitleText)
        val titleBarWidth = CARD_W - 14f * dp

        // Fast O(N) single-pass title calculation
        val allTitles = KinshipTitleHelper.resolveAllTitles(allPersons, focalPerson)

        val fullMapForBadge = allPersons.associateBy { it.id }
        val sharedSnap = if (allPersons.isNotEmpty()) {
            com.example.btproject2.engine.BloodlineStateEngine.BloodlineGraphSnapshot.fromPersonMap(fullMapForBadge)
        } else null

        // Single batched O(N) bloodline scan for Pure Bloodline Lens & Blood % badges (zero work in onDraw)
        val scanMap = if (focalPerson != null && sharedSnap != null) {
            com.example.btproject2.engine.BloodlineStateEngine.scanWholeBloodlineBatched(focalPerson.id, sharedSnap).bloodlineMapById
        } else {
            emptyMap()
        }

        // Pre-group biological children by parent pair for O(N) birth-order rank chip calculation
        val siblingsByParentKey = mutableMapOf<String, MutableList<Person>>()
        allPersons.forEach { member ->
            val fId = member.effectiveBiologicalFatherId()?.trim()?.lowercase().orEmpty()
            val mId = member.effectiveBiologicalMotherId()?.trim()?.lowercase().orEmpty()
            if (fId.isNotEmpty() || mId.isNotEmpty()) {
                siblingsByParentKey.getOrPut("$fId|$mId") { mutableListOf() }.add(member)
            }
        }
        val sortedSiblingsByKey = siblingsByParentKey.mapValues { (_, list) ->
            com.example.btproject2.engine.BirthOrderEngine.sortSiblings(list)
        }
        val prohibitedBadgeByPair = HashMap<String, String>()

        allPersons.forEach { p ->
            val hideIdentity = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideIdentity(p, treePrivacy, roleForMask)
            val suffixNorm = com.example.btproject2.utils.PhilippineNameRules.normalizeSuffix(p.suffix)
            val lastAndSuffix = if (hideIdentity) "Relative" else listOf(p.lastName, suffixNorm).filter { it.isNotBlank() }.joinToString(" ")
            val firstRaw = if (hideIdentity) "Protected" else p.firstName
            val first = TextUtils.ellipsize(firstRaw, tempPaintFirst, maxTextWidth, TextUtils.TruncateAt.END).toString()
            val last = TextUtils.ellipsize(lastAndSuffix, tempPaintLast, maxTextWidth, TextUtils.TruncateAt.END).toString()

            val shouldHideBirth = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(p, treePrivacy, roleForMask)
            val shouldHideDeceased = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, roleForMask)

            val yr = if (shouldHideBirth) "" else (com.example.btproject2.engine.FamilyLinkValidator.extractYear(p.birthDate)?.toString() ?: p.birthDate.take(4).trim())
            val dYr = if (!p.isLiving && !shouldHideDeceased) {
                val d = com.example.btproject2.engine.FamilyLinkValidator.extractYear(p.deathDate)?.toString() ?: p.deathDate.take(4).trim()
                if (d.isNotEmpty()) "–$d" else " (Late)"
            } else ""
            val yrStr = if (shouldHideBirth) {
                if (dYr.isNotEmpty()) dYr.trim() else "Protected"
            } else if (yr.isNotEmpty()) {
                if (dYr.isNotEmpty()) "$yr$dYr" else "b. $yr"
            } else dYr.trim()

            val rawTitle = if (p.id == focalPersonId) {
                "YOU"
            } else {
                allTitles[p.id] ?: KinshipTitleHelper.resolveTitle(p, focalPerson, allPersons)
            }
            val titleWithIcon = if (!p.isLiving && !shouldHideDeceased) "Late · $rawTitle" else rawTitle
            val title = TextUtils.ellipsize(titleWithIcon, tempPaintTitle, titleBarWidth, TextUtils.TruncateAt.END).toString()
            val formattedShortLabel = com.example.btproject2.utils.KinshipNodeLabelHelper.formatShortNodeLabel(
                rawTitle = rawTitle,
                isFocal = (p.id == focalPersonId),
                hideIdentity = hideIdentity
            )
            val shortKinshipLabel = if (formattedShortLabel.isNotEmpty()) {
                TextUtils.ellipsize(
                    formattedShortLabel,
                    android.text.TextPaint(pKinshipNeutralTxt),
                    CARD_W + 14f * dp,
                    TextUtils.TruncateAt.END
                ).toString()
            } else ""

            val initials = if (hideIdentity) "PR" else p.avatarMonogram
            val fullName = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayNameFor(p, treePrivacy, roleForMask)
            val pedigreeFullName = TextUtils.ellipsize(fullName, tempPaintFirst, CARD_W - 6f * dp, TextUtils.TruncateAt.END).toString()

            val entry = scanMap[p.id]
            val isFocalMember = focalPerson != null && p.id == focalPerson.id
            val isDimmed = !com.example.btproject2.engine.BloodlineStateEngine.matchesBloodlineLens(
                lens = activeBloodlineLens,
                isFocalMember = isFocalMember,
                entry = entry
            )

            val badgeText = if (activeBloodlineLens != "ALL") {
                when {
                    isFocalMember -> "★ FOCAL (100%)"
                    entry != null && entry.isBloodRelated && entry.sharedBloodPercentage > 0.0 -> {
                        val pctStr = String.format(java.util.Locale.US, "%.1f%%", entry.sharedBloodPercentage)
                            .replace(".0%", "%")
                        "${entry.civilDegree}° · $pctStr"
                    }
                    else -> "0% Blood"
                }
            } else ""

            val pKey = "${p.effectiveBiologicalFatherId()?.trim()?.lowercase().orEmpty()}|${p.effectiveBiologicalMotherId()?.trim()?.lowercase().orEmpty()}"
            val sibGroup = if (pKey != "|") sortedSiblingsByKey[pKey].orEmpty() else emptyList()
            val birthOrderBadge = if (hideIdentity) "" else {
                com.example.btproject2.engine.BirthOrderEngine.formatCompactRankChip(p, sibGroup).orEmpty()
            }

            val prohibitedBadge = if (pKey != "|" &&
                !p.effectiveBiologicalFatherId().isNullOrBlank() &&
                !p.effectiveBiologicalMotherId().isNullOrBlank()
            ) {
                prohibitedBadgeByPair.getOrPut(pKey) {
                    com.example.btproject2.engine.FamilyLinkValidator.resolveProhibitedBirthBadgeLabel(
                        child = p,
                        personMap = fullMapForBadge,
                        snapshot = sharedSnap
                    ).orEmpty()
                }
            } else ""

            val adoptParentIds = p.allAdoptiveParentIds()
            var resolvedAdoptNodeBadge = ""
            if (adoptParentIds.isNotEmpty()) {
                var priorityRank = 0
                val arcDescs = adoptParentIds.map { apId ->
                    val apObj = fullMapForBadge[apId]
                    val desc = if (apObj != null) {
                        com.example.btproject2.engine.RelativeAdoptionRuleEngine.describeExistingAdoptiveLink(
                            adopter = apObj,
                            child = p,
                            allPersons = allPersons
                        )
                    } else null
                    val candBadge = desc?.nodeCardBadge ?: "ADOPTIVE"
                    val candRank = when (candBadge) {
                        "STEP-ADOPTED" -> 3
                        "RELATIVE ADOPT" -> 2
                        else -> 1
                    }
                    if (candRank > priorityRank) {
                        priorityRank = candRank
                        resolvedAdoptNodeBadge = candBadge
                    }
                    Triple(apId, apObj, desc)
                }

                // Merge married joint adopters into ONE unified dashed gold arc (zero duplicate lines or overlapping pills!)
                val pairedHandled = mutableSetOf<String>()
                if (arcDescs.size == 2) {
                    val (id1, obj1, desc1) = arcDescs[0]
                    val (id2, obj2, desc2) = arcDescs[1]
                    val areActivelyMarriedSpouses = obj1 != null && obj2 != null &&
                        (com.example.btproject2.engine.FamilyLinkValidator.isSameId(obj1.spouseId, id2) ||
                            com.example.btproject2.engine.FamilyLinkValidator.isSameId(obj2.spouseId, id1)) &&
                        obj1.formerSpouseIds.none { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, id2) } &&
                        obj2.formerSpouseIds.none { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, id1) }
                    if (areActivelyMarriedSpouses) {
                        val bestPill = when {
                            desc1 != null && desc1.bioTie.isBloodRelated -> desc1.arcPillLabel
                            desc2 != null && desc2.bioTie.isBloodRelated -> desc2.arcPillLabel
                            desc1 != null -> desc1.arcPillLabel
                            desc2 != null -> desc2.arcPillLabel
                            else -> "Legal Adoptive · RA 11642"
                        }
                        precomputedAdoptiveArcs.add(
                            PrecomputedAdoptiveArc(
                                primaryAdopterId = id1,
                                coAdopterId = id2,
                                childId = p.id,
                                pillLabel = bestPill
                            )
                        )
                        pairedHandled.add(id1)
                        pairedHandled.add(id2)
                    }
                }
                for ((apId, _, desc) in arcDescs) {
                    if (apId in pairedHandled) continue
                    precomputedAdoptiveArcs.add(
                        PrecomputedAdoptiveArc(
                            primaryAdopterId = apId,
                            coAdopterId = null,
                            childId = p.id,
                            pillLabel = desc?.arcPillLabel ?: "Legal Adoptive · RA 11642"
                        )
                    )
                }
            }

            cardDisplayCache[p.id] = CardDisplayData(
                displayFirstName = first,
                displayLastName = last,
                displayYear = yrStr,
                kinshipTitle = title,
                initials = initials,
                displayFullName = pedigreeFullName,
                bloodBadgeText = badgeText,
                isVerifiedConsanguineousBirth = prohibitedBadge.isNotEmpty(),
                prohibitedBirthBadgeText = prohibitedBadge,
                isDimmedByLens = isDimmed,
                shortKinshipLabel = shortKinshipLabel,
                birthOrderBadgeText = birthOrderBadge,
                adoptiveNodeBadgeText = resolvedAdoptNodeBadge
            )
        }
    }

    private fun computeLayout() {
        posMap.clear()
        pedigreeSlots.clear()
        if (allPersons.isEmpty()) return

        precomputeCardDisplayData()
        if (mode == "PEDIGREE" && !focalPersonId.isNullOrEmpty()) {
            computeHorizontalPedigreeLayout()
        } else {
            computeMainDownwardLayout()
        }
    }

    // ── Horizontal Ancestor Pedigree (Matching Reference Diagram) ─────
    private fun computeHorizontalPedigreeLayout() {
        val byId = allPersons.associateBy { it.id }
        val focal = byId[focalPersonId] ?: return

        // 5 Generation Ahnentafel binary tree: slots 1..31
        // Level 0: 1, Level 1: 2..3, Level 2: 4..7, Level 3: 8..15, Level 4: 16..31
        val maxLevel = 4
        val totalSlotsGen4 = 16
        canvasH = MARGIN * 2 + totalSlotsGen4 * SLOT_H
        canvasW = MARGIN * 2 + (maxLevel + 1) * COL_GAP

        // Calculate Y for Level 4 (indices 16..31)
        val yCoords = mutableMapOf<Int, Float>()
        for (k in 0 until 16) {
            val idx = 16 + k
            yCoords[idx] = MARGIN + (k + 0.5f) * SLOT_H
        }

        // Calculate Y upward from Level 3 to Level 0 as midpoint of father & mother
        for (idx in 15 downTo 1) {
            val yFather = yCoords[2 * idx] ?: (MARGIN + 0.5f * SLOT_H)
            val yMother = yCoords[2 * idx + 1] ?: (MARGIN + 1.5f * SLOT_H)
            yCoords[idx] = (yFather + yMother) / 2f
        }

        // Build slots map: Ahnentafel index -> Person?
        val personAtSlot = mutableMapOf<Int, Person>()
        val childAtSlot = mutableMapOf<Int, Person>()
        personAtSlot[1] = focal

        fun fillSlots(currIdx: Int, currPerson: Person, level: Int) {
            if (level >= maxLevel) return

            // Father slot (Strictly Biological Only per Plan Requirement)
            val fIdx = 2 * currIdx
            childAtSlot[fIdx] = currPerson
            val father = if (com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(currPerson.fatherRelationshipType)) {
                currPerson.fatherId?.let { byId[it] }
            } else null
            if (father != null) {
                personAtSlot[fIdx] = father
                fillSlots(fIdx, father, level + 1)
            }

            // Mother slot (Strictly Biological Only per Plan Requirement)
            val mIdx = 2 * currIdx + 1
            childAtSlot[mIdx] = currPerson
            val mother = if (com.example.btproject2.engine.BloodlineStateEngine.isBiologicalEdge(currPerson.motherRelationshipType)) {
                currPerson.motherId?.let { byId[it] }
            } else null
            if (mother != null) {
                personAtSlot[mIdx] = mother
                fillSlots(mIdx, mother, level + 1)
            }
        }

        fillSlots(1, focal, 0)

        // Generate PedigreeSlot objects up to Level 4 (or where child person exists)
        for (idx in 1..31) {
            val level = getAhnentafelLevel(idx)
            val childIdx = if (idx == 1) null else idx / 2
            val isFather = idx % 2 == 0

            val person = personAtSlot[idx]
            val childPerson = childAtSlot[idx]

            // Only display slots that have a person, or whose direct child person exists
            if (person == null && childPerson == null) continue

            val cx = MARGIN + level * COL_GAP + NODE_RADIUS
            val cy = yCoords[idx] ?: (MARGIN + SLOT_H)

            val label = getAhnentafelRelation(idx)

            val slot = PedigreeSlot(
                index = idx,
                level = level,
                childIndex = childIdx,
                isFather = isFather,
                person = person,
                childPerson = childPerson,
                relationLabel = label,
                cx = cx,
                cy = cy
            )
            pedigreeSlots.add(slot)

            if (person != null) {
                posMap[person.id] = PointF(cx, cy)
            }
        }
        precomputePedigreeConnectorsAndHitAreas()
    }

    private fun precomputePedigreeConnectorsAndHitAreas() {
        precomputedPedigreeConnectors.clear()
        hitAreas.clear()

        val slotByIndex = pedigreeSlots.associateBy { it.index }
        pedigreeSlots.forEach { slot ->
            val childIdx = slot.childIndex
            if (childIdx != null) {
                val childSlot = slotByIndex[childIdx]
                if (childSlot != null) {
                    val cX = childSlot.cx + NODE_RADIUS
                    val cY = childSlot.cy
                    val pX = slot.cx - NODE_RADIUS
                    val pY = slot.cy
                    val midX = (cX + pX) / 2f
                    precomputedPedigreeConnectors.add(
                        PrecomputedPedigreeConnector(
                            childIndex = childIdx,
                            parentIndex = slot.index,
                            cX = cX,
                            cY = cY,
                            pX = pX,
                            pY = pY,
                            midX = midX,
                            isFilled = slot.person != null
                        )
                    )
                }
            }

            val cx = slot.cx
            val cy = slot.cy
            if (slot.person != null) {
                hitAreas.add(HitArea(cx, cy, NODE_RADIUS, slot.person.id))
            } else {
                val childId = slot.childPerson?.id ?: ""
                hitAreas.add(HitArea(cx, cy, NODE_RADIUS, "ancestor:$childId:${slot.isFather}"))
            }
        }
    }

    private fun getAhnentafelLevel(idx: Int): Int {
        return when {
            idx == 1 -> 0
            idx in 2..3 -> 1
            idx in 4..7 -> 2
            idx in 8..15 -> 3
            else -> 4
        }
    }

    private fun getAhnentafelRelation(idx: Int): String {
        return when (idx) {
            1 -> "Self"
            2 -> "Father"
            3 -> "Mother"
            4, 6 -> "Grandfather"
            5, 7 -> "Grandmother"
            in 8..15 -> if (idx % 2 == 0) "Great-GF" else "Great-GM"
            else -> if (idx % 2 == 0) "Gr-Gr-GF" else "Gr-Gr-GM"
        }
    }

    // ── Main Downward Genealogical Tree Layout (Grid-Slot Engine) ────
    private fun computeMainDownwardLayout() {
        familyUnits.clear()
        posMap.clear()
        precomputedMaritalLines.clear()
        precomputedBuses.clear()
        precomputedFallbackLines.clear()
        precomputedInLawBadges.clear()
        precomputedClanPills.clear()
        precomputedUnmarriedUnions.clear()
        precomputedClanPagerControls.clear()
        precomputedFoldBubbles.clear()
        precomputedFormerCollapsedPills.clear()
        precomputedFormerExpandedWings.clear()
        waypointHandles.clear()
        hitAreas.clear()

        if (displayPersons.isEmpty()) {
            gridResult = null
            dynamicRowLayout = null
            canvasW = 900f * dp
            canvasH = 640f * dp
            onGenerationSummaryChanged?.invoke(emptyMap(), 0)
            onConnectedClansChanged?.invoke(emptyList())
            return
        }

        val allowMergedClanFolding = isMergedClanSpaceMode && !isExportMode
        val activeBridgeIds = if (allowMergedClanFolding) mergedBridgePersonIds else emptySet()
        if (!hasInitializedAutoFold && !isExportMode) {
            foldedUnionIds.clear()
            foldedUnionIds.addAll(
                TreeGridLayoutEngine.computeInitialFoldedUnions(
                    persons = displayPersons,
                    focalPersonId = focalPersonId,
                    mergedBridgePersonIds = activeBridgeIds
                )
            )
            foldedHomeClanKeys.clear()
            if (allowMergedClanFolding) {
                foldedHomeClanKeys.addAll(
                    TreeGridLayoutEngine.computeInitialFoldedHomeClans(
                        persons = displayPersons,
                        focalPersonId = focalPersonId,
                        mergedBridgePersonIds = activeBridgeIds
                    )
                )
            }
            hasInitializedAutoFold = true
        }

        val res = TreeGridLayoutEngine.computeLayout(
            persons = displayPersons,
            unfoldedClanKeys = unfoldedClanKeys,
            foldedUnionIds = if (isExportMode) emptySet() else foldedUnionIds,
            customPositions = customNodePositions,
            autoCollapseUnclaimedInLaws = allowMergedClanFolding,
            collapseFormerSpouseWings = !isExportMode,
            expandedFormerWingHubIds = expandedFormerWingHubIds,
            activeFormerIndexByHub = activeFormerIndexByHub,
            paginateUnfoldedClans = allowMergedClanFolding,
            clanGenDepthByKey = clanGenDepthByKey,
            clanSiblingPageByKey = clanSiblingPageByKey,
            unfoldedPaginatedChildUnions = unfoldedPaginatedChildUnions,
            focalPersonId = focalPersonId,
            foldedHomeClanKeys = if (allowMergedClanFolding) foldedHomeClanKeys else emptySet(),
            activeCoParentIndexByHub = activeCoParentIndexByHub,
            fullExpandedClanKeys = if (allowMergedClanFolding) fullExpandedClanKeys else emptySet(),
            enableMergedClanFolding = allowMergedClanFolding,
            mergedBridgePersonIds = activeBridgeIds,
            showHomeClanBoxWhenOpen = allowMergedClanFolding
        )
        gridResult = res

        // Pre-compute X positions & build ONE Unified Single-Channel Layout across Channels 0 .. maxGenRow + 1!
        val xByPersonId = mutableMapOf<String, Float>()
        val genByPersonId = mutableMapOf<String, Int>()
        val byCanonEst = displayPersons.associateBy { it.id.trim().lowercase() }
        res.nodes.forEach { gn ->
            xByPersonId[gn.person.id] = MARGIN + RULER_GUTTER_W + gn.colSlot * SLOT_PITCH_X
            genByPersonId[gn.person.id] = gn.genRow
        }

        val consangChildCanonsEst = res.consanguineousUnions.map { it.childId.trim().lowercase() }.toSet()
        val linkedRefChildCanonsEst = mutableMapOf<String, MutableSet<String>>()
        res.linkedReferenceNodes.forEach { lr ->
            val set = linkedRefChildCanonsEst.getOrPut(lr.anchorParentId.trim().lowercase()) { mutableSetOf() }
            lr.childIds.forEach { set.add(it.trim().lowercase()) }
        }
        val coveredAdoptivePairsEst = if (mode == "MAIN") {
            buildSet {
                precomputedAdoptiveArcs.forEach { arc ->
                    val c = arc.childId.trim().lowercase()
                    add(arc.primaryAdopterId.trim().lowercase() to c)
                    arc.coAdopterId?.trim()?.lowercase()?.let { add(it to c) }
                }
            }
        } else emptySet()
        fun isCoveredByAdoptiveArcEst(child: Person?, p1: String, p2: String): Boolean {
            if (child == null || mode != "MAIN" || coveredAdoptivePairsEst.isEmpty()) return false
            if (!isNonBiologicalLink(child, p1, p2)) return false
            val c = child.id.trim().lowercase()
            return (p1.trim().lowercase() to c) in coveredAdoptivePairsEst ||
                (p2.trim().lowercase() to c) in coveredAdoptivePairsEst
        }

        val expandedPagerIdsEst = res.formerSpouseWings
            .filter { it.isExpanded && it.entries.size > 1 }
            .mapNotNull { it.activeFormerId }
            .toSet()

        // True Top Overhang & Bottom Depth per generation (includes Kinship, Linked, Clan CTA, Adoptive badge, Birth Order, Solo fold, Pagers!)
        val maxTopOverhangByGen = mutableMapOf<Int, Float>()
        val maxBottomDepthByGen = mutableMapOf<Int, Float>()
        val soloFoldPersonIdsEst = mutableSetOf<String>()
        res.unions.forEach { u ->
            if (u.rightPersonId == u.leftPersonId && u.hasChildren && !isExportMode) {
                val soloHandled = linkedRefChildCanonsEst[u.leftPersonId.trim().lowercase()].orEmpty()
                val hasVisibleKids = u.childIds.any { cid ->
                    val c = cid.trim().lowercase()
                    c !in consangChildCanonsEst && c !in soloHandled &&
                        xByPersonId.containsKey(cid) &&
                        !isCoveredByAdoptiveArcEst(byCanonEst[c], u.leftPersonId, u.rightPersonId)
                }
                if (u.isFolded || hasVisibleKids) soloFoldPersonIdsEst.add(u.leftPersonId)
            }
        }
        val bottomBracketParentIdsEst = mutableSetOf<String>()
        res.unmarriedCoParentUnions.forEach { uu ->
            if (!uu.isFolded && uu.childIds.any { xByPersonId.containsKey(it) }) {
                bottomBracketParentIdsEst.add(uu.fatherId)
                bottomBracketParentIdsEst.add(uu.motherId)
                bottomBracketParentIdsEst.add(uu.leftParentId)
                bottomBracketParentIdsEst.add(uu.rightParentId)
            }
        }
        res.linkedReferenceNodes.forEach { spec ->
            if (!spec.isConsanguineous && spec.childIds.any { xByPersonId.containsKey(it) }) {
                bottomBracketParentIdsEst.add(spec.anchorParentId)
            }
        }
        if (mode == "MAIN") {
            precomputedAdoptiveArcs.forEach { arc ->
                val pX = xByPersonId[arc.primaryAdopterId] ?: return@forEach
                val cX = xByPersonId[arc.childId] ?: return@forEach
                val pGen = genByPersonId[arc.primaryAdopterId] ?: return@forEach
                val cGen = genByPersonId[arc.childId] ?: return@forEach
                if (pGen < cGen && !isAdopterBottomCongestedForRoute(res, xByPersonId.keys, { xByPersonId[it] }, arc.primaryAdopterId, arc.childId)) {
                    bottomBracketParentIdsEst.add(arc.primaryAdopterId)
                }
            }
        }
        val baseAvatarCyZero = medallionCenterY(0f)
        res.nodes.forEach { gn ->
            val pid = gn.person.id
            val g = gn.genRow
            val hasFoldedClan = !isExportMode && gn.clanPill?.isUnfolded == false
            val topOver = cardTopOverhangPx(pid, hasFoldedClan)
            maxTopOverhangByGen[g] = maxOf(maxTopOverhangByGen[g] ?: 0f, topOver)

            val extraPager = if (pid in expandedPagerIdsEst) 26f else 0f
            val captionDepth = captionBottomY(pid, 0f, extraPager) - baseAvatarCyZero
            var botDepth = captionDepth
            if (pid in soloFoldPersonIdsEst) {
                botDepth += 31f * dp
            } else if (pid in bottomBracketParentIdsEst) {
                botDepth = maxOf(botDepth, captionDepth + 16f * dp)
            }
            maxBottomDepthByGen[g] = maxOf(maxBottomDepthByGen[g] ?: 0f, botDepth)
        }
        res.linkedReferenceNodes.forEach { spec ->
            maxTopOverhangByGen[spec.genRow] = maxOf(maxTopOverhangByGen[spec.genRow] ?: 0f, 24f * dp)
            maxBottomDepthByGen[spec.genRow] = maxOf(maxBottomDepthByGen[spec.genRow] ?: 0f, MEDALLION_R + 34f * dp)
        }
        if (!isExportMode) {
            res.clanBoxes.forEach { box ->
                maxTopOverhangByGen[box.minGenRow] = maxOf(maxTopOverhangByGen[box.minGenRow] ?: 0f, 44f * dp)
            }
            res.clanPaginationControls.forEach { ctrl ->
                val topRow = ctrl.topAncestorGenRow
                if (topRow != null && (ctrl.hasMoreAncestors || ctrl.currentGenDepth > 1)) {
                    maxTopOverhangByGen[topRow] = maxOf(maxTopOverhangByGen[topRow] ?: 0f, 46f * dp)
                }
            }
            res.extraCoParentWings.forEach { wing ->
                val g = genByPersonId[wing.hubPersonId] ?: return@forEach
                maxBottomDepthByGen[g] = maxOf(maxBottomDepthByGen[g] ?: 0f, 58f * dp)
            }
        }

        // ONE Unified Channel Track Map across ALL Channels `0 .. res.maxGenRow + 1`!
        // Row g's biological tracks book into Channel[g + 1] — the EXACT same channel as Row g+1's Upper Sky adoptives!
        val estChannelTracksByIdx = mutableMapOf<Int, MutableList<TreeOrthogonalLineRouter.CorridorTrackRequest>>()
        val bioLaneH = TreeOrthogonalLineRouter.BIO_LANE_GAP_DP * dp
        val badgedLaneH = TreeOrthogonalLineRouter.BADGED_LANE_GAP_DP * dp

        res.unions.forEach { u ->
            if (u.isFolded || u.childIds.isEmpty()) return@forEach
            val lX = xByPersonId[u.leftPersonId] ?: return@forEach
            val rX = if (u.rightPersonId != u.leftPersonId) xByPersonId[u.rightPersonId] else null
            val soloHandled = if (rX == null) linkedRefChildCanonsEst[u.leftPersonId.trim().lowercase()].orEmpty() else emptySet()
            val kidIds = u.childIds.filter { cid ->
                val c = cid.trim().lowercase()
                c !in consangChildCanonsEst &&
                    (rX != null || c !in soloHandled) &&
                    xByPersonId.containsKey(cid) &&
                    !isCoveredByAdoptiveArcEst(byCanonEst[c], u.leftPersonId, u.rightPersonId)
            }
            val kidXs = kidIds.mapNotNull { xByPersonId[it] }
            if (kidXs.isEmpty()) return@forEach
            val dropX = if (rX != null) (lX + rX) / 2f else lX
            val lo = minOf(dropX, kidXs.minOrNull() ?: dropX)
            val hi = maxOf(dropX, kidXs.maxOrNull() ?: dropX)
            val hasTwins = com.example.btproject2.engine.BirthOrderEngine
                .detectMultipleBirthClusters(kidIds.mapNotNull { byCanonEst[it.trim().lowercase()] })
                .any { it.memberIds.size >= 2 }
            if (hi - lo > 4f * dp || hasTwins) {
                val chIdx = u.genRow + 1
                estChannelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                    TreeOrthogonalLineRouter.CorridorTrackRequest(
                        trackId = "estBus:${u.unionKey}",
                        corridorKey = chIdx,
                        minX = lo,
                        maxX = hi,
                        laneHeightPx = if (hasTwins) badgedLaneH else bioLaneH,
                        priority = 0,
                        topPins = listOf(dropX),
                        bottomPins = kidXs,
                        weight = 20
                    )
                )
            }
        }
        res.linkedReferenceNodes.forEach { spec ->
            val aX = xByPersonId[spec.anchorParentId] ?: return@forEach
            val rX = MARGIN + RULER_GUTTER_W + spec.colSlot * SLOT_PITCH_X
            val kidXs = spec.childIds.mapNotNull { xByPersonId[it] }
            if (kidXs.isEmpty()) return@forEach
            val chIdx = spec.genRow + 1
            val midX = (aX + rX) / 2f
            val lo = minOf(aX, rX, kidXs.minOrNull() ?: aX)
            val hi = maxOf(aX, rX, kidXs.maxOrNull() ?: aX)
            if (spec.isConsanguineous) {
                if (hi - lo > 4f * dp) {
                    estChannelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                        TreeOrthogonalLineRouter.CorridorTrackRequest(
                            trackId = "estLrefConsang:${spec.refId}",
                            corridorKey = chIdx,
                            minX = minOf(midX, kidXs.minOrNull() ?: midX),
                            maxX = maxOf(midX, kidXs.maxOrNull() ?: midX),
                            laneHeightPx = bioLaneH,
                            priority = 0,
                            topPins = listOf(midX),
                            bottomPins = kidXs,
                            weight = 18
                        )
                    )
                }
            } else {
                val mustAbove = if (kidXs.size >= 2) setOf("estRefSib:${spec.refId}") else emptySet()
                estChannelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                    TreeOrthogonalLineRouter.CorridorTrackRequest(
                        trackId = "estRef:${spec.refId}",
                        corridorKey = chIdx,
                        minX = lo,
                        maxX = hi,
                        laneHeightPx = bioLaneH,
                        priority = 0,
                        topPins = listOf(aX, rX),
                        bottomPins = if (kidXs.size == 1) kidXs else listOf(midX),
                        mustBeAboveIds = mustAbove,
                        weight = 15
                    )
                )
                if (kidXs.size >= 2) {
                    estChannelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                        TreeOrthogonalLineRouter.CorridorTrackRequest(
                            trackId = "estRefSib:${spec.refId}",
                            corridorKey = chIdx,
                            minX = kidXs.minOrNull()!!,
                            maxX = kidXs.maxOrNull()!!,
                            laneHeightPx = bioLaneH,
                            priority = 1,
                            topPins = listOf(midX),
                            bottomPins = kidXs,
                            weight = 15
                        )
                    )
                }
            }
        }
        res.unmarriedCoParentUnions.forEach { uu ->
            if (uu.isFolded || uu.childIds.isEmpty()) return@forEach
            val fX = xByPersonId[uu.fatherId] ?: xByPersonId[uu.leftParentId] ?: return@forEach
            val mX = xByPersonId[uu.motherId] ?: xByPersonId[uu.rightParentId] ?: return@forEach
            val kidXs = uu.childIds.mapNotNull { xByPersonId[it] }
            if (kidXs.isEmpty()) return@forEach
            val chIdx = uu.parentGenRow + 1
            val midX = (fX + mX) / 2f
            val lo = minOf(fX, mX, kidXs.minOrNull() ?: fX)
            val hi = maxOf(fX, mX, kidXs.maxOrNull() ?: fX)
            val mustAbove = if (kidXs.size >= 2) setOf("estUnmSib:${uu.pairKey}") else emptySet()
            estChannelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                TreeOrthogonalLineRouter.CorridorTrackRequest(
                    trackId = "estUnm:${uu.pairKey}",
                    corridorKey = chIdx,
                    minX = lo,
                    maxX = hi,
                    laneHeightPx = bioLaneH,
                    priority = 0,
                    topPins = listOf(fX, mX),
                    bottomPins = if (kidXs.size == 1) kidXs else listOf(midX),
                    mustBeAboveIds = mustAbove,
                    weight = 15
                )
            )
            if (kidXs.size >= 2) {
                estChannelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                    TreeOrthogonalLineRouter.CorridorTrackRequest(
                        trackId = "estUnmSib:${uu.pairKey}",
                        corridorKey = chIdx,
                        minX = kidXs.minOrNull()!!,
                        maxX = kidXs.maxOrNull()!!,
                        laneHeightPx = bioLaneH,
                        priority = 1,
                        topPins = listOf(midX),
                        bottomPins = kidXs,
                        weight = 15
                    )
                )
            }
        }

        // Also book fallback non-adjacent Consanguineous Union red bars (`linkedRefId == null`) into the
        // EXACT SAME Unified Channels so dynamicRowLayout reserves dedicated non-overlapping Y-tracks!
        res.consanguineousUnions.forEachIndexed { idx, cu ->
            if (cu.linkedRefId != null) return@forEachIndexed
            val childX = xByPersonId[cu.childId] ?: return@forEachIndexed
            val closeX = xByPersonId[cu.closeParentId] ?: return@forEachIndexed
            val farX = xByPersonId[cu.farParentId] ?: return@forEachIndexed
            val cGen = genByPersonId[cu.childId] ?: return@forEachIndexed
            val closeGen = genByPersonId[cu.closeParentId] ?: return@forEachIndexed
            val minPX = minOf(closeX, farX)
            val maxPX = maxOf(closeX, farX)
            val hasBetween = cu.isSameGenParents && res.nodes.any { n ->
                n.genRow == closeGen && n.person.id != cu.closeParentId && n.person.id != cu.farParentId &&
                    (xByPersonId[n.person.id] ?: -9999f).let { nx -> nx > minPX + 4f && nx < maxPX - 4f }
            }
            val isHorizAdj = cu.isSameGenParents && !hasBetween && (maxPX - minPX) <= SLOT_PITCH_X * 1.55f
            if (!isHorizAdj) {
                estChannelTracksByIdx.getOrPut(cGen) { mutableListOf() }.add(
                    TreeOrthogonalLineRouter.CorridorTrackRequest(
                        trackId = "consang:$idx",
                        corridorKey = cGen,
                        minX = minOf(closeX, farX, childX),
                        maxX = maxOf(closeX, farX, childX),
                        laneHeightPx = maxOf(bioLaneH, 16f * dp),
                        priority = 2,
                        topPins = listOf(closeX, farX),
                        bottomPins = listOf(childX),
                        weight = 18
                    )
                )
            }
        }

        // Book ALL RA 11642 Adoptive tracks into the EXACT SAME Unified Channels (including Channel[0] Top Sky,
        // Channel[1..maxGen] shared inter-row highways, AND Channel[maxGen + 1] 0-crossing Bottom Highway!)
        val adoptiveEstReqs = if (mode == "MAIN") {
            precomputedAdoptiveArcs.mapIndexedNotNull { idx, arc ->
                val pX = xByPersonId[arc.primaryAdopterId] ?: return@mapIndexedNotNull null
                val coX = arc.coAdopterId?.let { xByPersonId[it] }
                val cX = xByPersonId[arc.childId] ?: return@mapIndexedNotNull null
                val pGen = genByPersonId[arc.primaryAdopterId] ?: return@mapIndexedNotNull null
                val coGen = arc.coAdopterId?.let { genByPersonId[it] }
                val cGen = genByPersonId[arc.childId] ?: return@mapIndexedNotNull null
                val isJoint = coX != null && coGen == pGen
                val aX = if (isJoint) (pX + coX!!) / 2f else pX
                val pw = maxOf(92f * dp, pAdoptiveArcPillTxt.measureText(arc.pillLabel) + 18f * dp)
                val bottomCongested = !isJoint && isAdopterBottomCongestedForRoute(
                    res = res,
                    visiblePersonIds = xByPersonId.keys,
                    xLookup = { xByPersonId[it] },
                    adopterId = arc.primaryAdopterId,
                    childId = arc.childId
                )
                val (hasIntermediateEst, hostMinXEst, hostMaxXEst) = resolveAdoptiveGuardContext(
                    arc = arc,
                    res = res,
                    xLookup = { xByPersonId[it] },
                    adopterGen = pGen,
                    childGen = cGen,
                    adopterX = aX,
                    childX = cX
                )
                TreeOrthogonalLineRouter.AdoptiveRouteRequest(
                    id = "adoptEst:$idx:${arc.primaryAdopterId}:${arc.childId}",
                    primaryAdopterId = arc.primaryAdopterId,
                    coAdopterId = arc.coAdopterId,
                    childId = arc.childId,
                    adopterGenRow = pGen,
                    childGenRow = cGen,
                    adopterX = aX,
                    adopterCenterY = 0f,
                    adopterTopRimY = 0f,
                    adopterBottomStartY = 0f,
                    isJointSameRow = isJoint,
                    childX = cX,
                    childCenterY = 0f,
                    childTopEntryY = 0f,
                    pillLabel = arc.pillLabel,
                    pillWidthPx = pw,
                    adopterHasCongestedBottom = bottomCongested,
                    hasIntermediateCardsBetween = hasIntermediateEst,
                    maxDirectMiddleSpanPx = SLOT_PITCH_X * 1.05f,
                    hostClanMinX = hostMinXEst,
                    hostClanMaxX = hostMaxXEst
                )
            }
        } else emptyList()

        TreeOrthogonalLineRouter.buildAdoptiveChannelTrackRequests(
            requests = adoptiveEstReqs,
            maxGenRow = res.maxGenRow,
            hasChildrenBelowChildRow = false,
            medallionRadiusPx = MEDALLION_R,
            dp = dp
        ).forEach { req ->
            estChannelTracksByIdx.getOrPut(req.corridorKey) { mutableListOf() }.add(req)
        }

        val channelReqHeightByIdx = estChannelTracksByIdx.mapValues { (_, list) ->
            TreeOrthogonalLineRouter.scheduleCorridorLanes(list, dp).totalRequiredHeightPx
        }

        val rowLayout = TreeOrthogonalLineRouter.computeUnifiedRowLayout(
            maxGenRow = res.maxGenRow,
            marginTopPx = MARGIN,
            baseRowPitchPx = GEN_ROW_PITCH_Y,
            medallionRadiusPx = MEDALLION_R,
            maxTopOverhangByGen = maxTopOverhangByGen,
            maxBottomDepthByGen = maxBottomDepthByGen,
            channelRequiredHeightByIdx = channelReqHeightByIdx,
            dp = dp
        )
        dynamicRowLayout = rowLayout

        res.nodes.forEach { gn ->
            val cx = xByPersonId[gn.person.id] ?: (MARGIN + RULER_GUTTER_W + gn.colSlot * SLOT_PITCH_X)
            val cy = rowLayout.nodeY(gn.genRow)
            posMap[gn.person.id] = PointF(cx, cy)
        }

        canvasW = maxOf(MARGIN * 2f + RULER_GUTTER_W + (res.maxColSlot + 1.6f) * SLOT_PITCH_X, 900f * dp)
        canvasH = maxOf(rowLayout.totalContentBottomY + MARGIN, 640f * dp)

        precomputeMainTreeConnectorsAndHitAreas()
        // Auto-expand canvas bounds if outer-flank adoptive routes extend slightly right/bottom
        precomputedRoutedAdoptives.forEach { ra ->
            canvasW = maxOf(canvasW, ra.maxX + MARGIN * 0.8f)
            canvasH = maxOf(canvasH, ra.maxY + MARGIN * 0.8f)
        }

        val focalRow = focalPersonId?.let { res.nodeByPersonId[it]?.genRow } ?: 0
        onGenerationSummaryChanged?.invoke(res.generationEraLabels, focalRow)
        onConnectedClansChanged?.invoke(res.connectedClans)
    }

    private fun isNonBiologicalLink(child: Person, parentId1: String?, parentId2: String?): Boolean {
        val fType = child.fatherRelationshipType.trim()
        val mType = child.motherRelationshipType.trim()
        val isFatherNonBio = fType.equals("Adoptive", ignoreCase = true) ||
            fType.equals("Adopted", ignoreCase = true) ||
            fType.equals("Step", ignoreCase = true)
        val isMotherNonBio = mType.equals("Adoptive", ignoreCase = true) ||
            mType.equals("Adopted", ignoreCase = true) ||
            mType.equals("Step", ignoreCase = true)

        if (parentId1 != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(parentId1, child.fatherId) && isFatherNonBio) return true
        if (parentId1 != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(parentId1, child.motherId) && isMotherNonBio) return true
        if (parentId1 != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(parentId1, child.adoptiveFatherId)) return true
        if (parentId1 != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(parentId1, child.adoptiveMotherId)) return true

        if (parentId2 != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(parentId2, child.fatherId) && isFatherNonBio) return true
        if (parentId2 != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(parentId2, child.motherId) && isMotherNonBio) return true
        if (parentId2 != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(parentId2, child.adoptiveFatherId)) return true
        if (parentId2 != null && com.example.btproject2.engine.FamilyLinkValidator.isSameId(parentId2, child.adoptiveMotherId)) return true

        return false
    }

    private fun medallionCenterY(centerY: Float): Float = centerY - 18f * dp

    private fun addBtnCenterX(nodeX: Float): Float = nodeX + MEDALLION_R * 0.74f

    private fun addBtnCenterY(nodeY: Float): Float = medallionCenterY(nodeY) + MEDALLION_R * 0.74f

    private fun captionBottomY(personId: String, nodeY: Float, extraBottomDp: Float = 0f): Float {
        val cached = cardDisplayCache[personId]
        val person = displayPersons.firstOrNull { it.id == personId }
        val avatarCy = medallionCenterY(nodeY)
        val shouldDim = cached?.isDimmedByLens == true
        val hasLensPill = !cached?.bloodBadgeText.isNullOrEmpty() &&
            !shouldDim &&
            activeBloodlineLens != "ALL"
        val hasBioWarning = cached?.isVerifiedConsanguineousBirth == true && !shouldDim
        val hasAdoptiveBadge = person != null && !shouldDim &&
            (person.hasDualAdoptiveParentage() || person.effectiveAdoptiveFatherId() != null || person.effectiveAdoptiveMotherId() != null)
        val hasBirthOrderChip = showBirthOrderChips && !cached?.birthOrderBadgeText.isNullOrEmpty() && !shouldDim

        var bottom = avatarCy + MEDALLION_R + 32f * dp
        var nextTop = avatarCy + MEDALLION_R + 35f * dp
        if (hasLensPill) {
            bottom = nextTop + 14.5f * dp
            nextTop = bottom + 3f * dp
        }
        if (hasBioWarning) {
            bottom = nextTop + 14.5f * dp
            nextTop = bottom + 3f * dp
        }
        if (hasAdoptiveBadge) {
            bottom = nextTop + 15f * dp
            nextTop = bottom + 3f * dp
        }
        if (hasBirthOrderChip) {
            bottom = nextTop + 14.5f * dp
        }
        return bottom + extraBottomDp * dp
    }

    private fun isAdopterBottomCongestedForRoute(
        res: TreeGridLayoutEngine.GridLayoutResult,
        visiblePersonIds: Set<String>,
        xLookup: (String) -> Float?,
        adopterId: String,
        childId: String
    ): Boolean {
        val aX = xLookup(adopterId) ?: return false
        val cX = xLookup(childId) ?: return false
        val goingRight = cX >= aX
        res.unmarriedCoParentUnions.forEach { uu ->
            if (uu.isFolded) return@forEach
            val hasVisibleKids = uu.childIds.any { it in visiblePersonIds }
            if (!hasVisibleKids) return@forEach
            val otherId = when (adopterId) {
                uu.fatherId -> uu.motherId
                uu.motherId -> uu.fatherId
                uu.leftParentId -> uu.rightParentId
                uu.rightParentId -> uu.leftParentId
                else -> null
            } ?: return@forEach
            val oX = xLookup(otherId) ?: return@forEach
            if ((goingRight && oX >= aX) || (!goingRight && oX <= aX)) {
                return true
            }
        }
        res.linkedReferenceNodes.forEach { spec ->
            if (spec.isConsanguineous || spec.anchorParentId != adopterId) return@forEach
            if (spec.childIds.none { it in visiblePersonIds }) return@forEach
            val refX = MARGIN + RULER_GUTTER_W + spec.colSlot * SLOT_PITCH_X
            if ((goingRight && refX >= aX) || (!goingRight && refX <= aX)) {
                return true
            }
        }
        return false
    }

    private fun cardTopOverhangPx(personId: String, hasFoldedClanPill: Boolean = false): Float {
        val cached = cardDisplayCache[personId]
        val hasKinPill = showKinshipLabels && !cached?.shortKinshipLabel.isNullOrEmpty()
        val hasLinkedPill = (gridResult?.linkedRefCountByOriginId?.get(personId) ?: 0) > 0 && mode != "TRACE_HIGHLIGHT"
        return when {
            hasFoldedClanPill && hasKinPill && hasLinkedPill -> 82f * dp
            hasFoldedClanPill && (hasKinPill || hasLinkedPill) -> 68f * dp
            hasFoldedClanPill -> 58f * dp
            hasKinPill && hasLinkedPill -> 41f * dp
            hasKinPill -> 24f * dp
            hasLinkedPill -> 24f * dp
            else -> 6f * dp
        }
    }

    private fun precomputeMainTreeConnectorsAndHitAreas() {
        waypointHandles.clear()
        precomputedMaritalLines.clear()
        precomputedBuses.clear()
        precomputedFallbackLines.clear()
        precomputedInLawBadges.clear()
        precomputedClanPills.clear()
        precomputedUnmarriedUnions.clear()
        precomputedClanPagerControls.clear()
        precomputedFoldBubbles.clear()
        precomputedFormerCollapsedPills.clear()
        precomputedFormerExpandedWings.clear()
        precomputedConsangUnions.clear()
        precomputedSecondaryBioConnectors.clear()
        precomputedLinkedRefs.clear()
        precomputedCrossGenMarriages.clear()
        precomputedRoutedAdoptives.clear()
        precomputedCrossingGaps.clear()
        precomputedClanBoxes.clear()
        hitAreas.clear()

        val res = gridResult ?: return
        val byCanonId = displayPersons.associateBy { it.id.trim().lowercase() }
        val consangChildCanons = res.consanguineousUnions.map { it.childId.trim().lowercase() }.toSet()
        val linkedRefChildCanonsByAnchor = mutableMapOf<String, MutableSet<String>>()
        res.linkedReferenceNodes.forEach { lr ->
            val set = linkedRefChildCanonsByAnchor.getOrPut(lr.anchorParentId.trim().lowercase()) { mutableSetOf() }
            lr.childIds.forEach { set.add(it.trim().lowercase()) }
        }
        res.crossGenMarriages.filter { it.useDirectCorridor }.forEach { cgm ->
            val set = linkedRefChildCanonsByAnchor.getOrPut(cgm.lowerSpouseId.trim().lowercase()) { mutableSetOf() }
            cgm.sharedChildIds.forEach { set.add(it.trim().lowercase()) }
        }
        val coveredAdoptivePairs = if (mode == "MAIN") {
            buildSet {
                precomputedAdoptiveArcs.forEach { arc ->
                    val c = arc.childId.trim().lowercase()
                    add(arc.primaryAdopterId.trim().lowercase() to c)
                    arc.coAdopterId?.trim()?.lowercase()?.let { add(it to c) }
                }
            }
        } else emptySet()
        fun isCoveredByAdoptiveArc(child: Person?, p1: String, p2: String): Boolean {
            if (child == null || mode != "MAIN" || coveredAdoptivePairs.isEmpty()) return false
            if (!isNonBiologicalLink(child, p1, p2)) return false
            val c = child.id.trim().lowercase()
            return (p1.trim().lowercase() to c) in coveredAdoptivePairs ||
                (p2.trim().lowercase() to c) in coveredAdoptivePairs
        }
        fun childTopEntryY(childId: String, childPos: PointF): Float {
            val avatarTop = medallionCenterY(childPos.y) - MEDALLION_R
            val hasClanPill = !isExportMode && res.nodeByPersonId[childId]?.clanPill?.isUnfolded == false
            return if (hasClanPill) avatarTop - 54f * dp else avatarTop - 4f * dp
        }

        val expandedPagerPersonIds = res.formerSpouseWings
            .filter { it.isExpanded && it.entries.size > 1 }
            .mapNotNull { it.activeFormerId }
            .toSet()

        // Step A: Determine solo parents with rendered "−"/"+" fold bubbles AND export-safe active solo trunks
        val renderedSoloFoldPersonIds = mutableSetOf<String>()
        val activeSoloStemPersonIds = mutableSetOf<String>()
        res.unions.forEach { u ->
            val rPos = if (u.rightPersonId != u.leftPersonId) posMap[u.rightPersonId] else null
            if (rPos == null) {
                val soloHandledByRef = linkedRefChildCanonsByAnchor[u.leftPersonId.trim().lowercase()].orEmpty()
                val hasVisibleRegularKids = u.childIds.any { cid ->
                    val c = cid.trim().lowercase()
                    c !in consangChildCanons && c !in soloHandledByRef && posMap.containsKey(cid) &&
                        !isCoveredByAdoptiveArc(byCanonId[c], u.leftPersonId, u.rightPersonId)
                }
                if (hasVisibleRegularKids && !u.isFolded) {
                    activeSoloStemPersonIds.add(u.leftPersonId)
                }
                if (u.hasChildren && !isExportMode && (u.isFolded || hasVisibleRegularKids)) {
                    renderedSoloFoldPersonIds.add(u.leftPersonId)
                }
            }
        }

        // Pre-compute mid-rim side blockers (marital ♥, "Unmarried" chip, Linked Ref bar, collapsed Former Spouse pill)
        // AND child biological top-stem map so adoptive routes NEVER clash with side chips or center bio drops!
        val midRimBlockedLeft = mutableSetOf<String>()
        val midRimBlockedRight = mutableSetOf<String>()
        res.unions.forEach { u ->
            val lPos = posMap[u.leftPersonId] ?: return@forEach
            val rPos = if (u.rightPersonId != u.leftPersonId) posMap[u.rightPersonId] else null
            if (rPos != null) {
                if (lPos.x <= rPos.x) {
                    midRimBlockedRight.add(u.leftPersonId); midRimBlockedLeft.add(u.rightPersonId)
                } else {
                    midRimBlockedLeft.add(u.leftPersonId); midRimBlockedRight.add(u.rightPersonId)
                }
            }
        }
        res.unmarriedCoParentUnions.forEach { uu ->
            val lPos = posMap[uu.leftParentId] ?: return@forEach
            val rPos = posMap[uu.rightParentId] ?: return@forEach
            if (lPos.x <= rPos.x) {
                midRimBlockedRight.add(uu.leftParentId); midRimBlockedLeft.add(uu.rightParentId)
            } else {
                midRimBlockedLeft.add(uu.leftParentId); midRimBlockedRight.add(uu.rightParentId)
            }
        }
        res.linkedReferenceNodes.forEach { spec ->
            val aPos = posMap[spec.anchorParentId] ?: return@forEach
            val refX = MARGIN + RULER_GUTTER_W + spec.colSlot * SLOT_PITCH_X
            if (refX >= aPos.x) midRimBlockedRight.add(spec.anchorParentId)
            else midRimBlockedLeft.add(spec.anchorParentId)
        }
        if (!isExportMode) {
            res.formerSpouseWings.filter { !it.isExpanded }.forEach { wing ->
                if (wing.side == TreeGridLayoutEngine.WingSide.LEFT) midRimBlockedLeft.add(wing.hubPersonId)
                else midRimBlockedRight.add(wing.hubPersonId)
            }
        }

        val childHasBioTopStem = mutableSetOf<String>()
        res.unions.forEach { u ->
            if (u.isFolded) return@forEach
            val rPos = if (u.rightPersonId != u.leftPersonId) posMap[u.rightPersonId] else null
            val soloHandledByRef = if (rPos == null) linkedRefChildCanonsByAnchor[u.leftPersonId.trim().lowercase()].orEmpty() else emptySet()
            u.childIds.forEach { cid ->
                val c = cid.trim().lowercase()
                if (c !in consangChildCanons && (rPos != null || c !in soloHandledByRef) &&
                    posMap.containsKey(cid) &&
                    !isCoveredByAdoptiveArc(byCanonId[c], u.leftPersonId, u.rightPersonId)
                ) {
                    childHasBioTopStem.add(cid)
                }
            }
        }
        res.unmarriedCoParentUnions.filter { !it.isFolded }.forEach { uu ->
            uu.childIds.filter { posMap.containsKey(it) }.forEach { childHasBioTopStem.add(it) }
        }
        res.crossGenMarriages.filter { it.useDirectCorridor && !it.isFolded }.forEach { cgm ->
            cgm.sharedChildIds.filter { posMap.containsKey(it) }.forEach { childHasBioTopStem.add(it) }
        }
        res.linkedReferenceNodes.forEach { spec ->
            spec.childIds.filter { posMap.containsKey(it) }.forEach { childHasBioTopStem.add(it) }
        }
        res.consanguineousUnions.forEach { childHasBioTopStem.add(it.childId) }
        res.secondaryBioParentEdges.forEach { childHasBioTopStem.add(it.childId) }

        // Step B: Sorted Personal-Space Exit-Port Fanning beneath every multi-partner parent (export-safe!)
        val parentExitRequests = mutableListOf<TreeOrthogonalLineRouter.ParentExitRequest>()
        res.unions.forEach { u ->
            if (u.leftPersonId == u.rightPersonId &&
                (u.leftPersonId in renderedSoloFoldPersonIds || u.leftPersonId in activeSoloStemPersonIds)
            ) {
                val lPos = posMap[u.leftPersonId] ?: return@forEach
                parentExitRequests.add(
                    TreeOrthogonalLineRouter.ParentExitRequest(
                        portId = "solo:${u.unionKey}",
                        parentId = u.leftPersonId,
                        parentCenterX = lPos.x,
                        targetX = lPos.x,
                        isSoloFoldCenter = true
                    )
                )
            }
        }
        res.linkedReferenceNodes.forEach { spec ->
            val dropsFromMidpoint = spec.isConsanguineous || (spec.isPartnerMarriageRef && spec.partnerMarriageStatus != "UNMARRIED")
            if (dropsFromMidpoint) return@forEach
            val anchorPos = posMap[spec.anchorParentId] ?: return@forEach
            val refX = MARGIN + RULER_GUTTER_W + spec.colSlot * SLOT_PITCH_X
            val visibleKids = spec.childIds.mapNotNull { posMap[it] }
            if (visibleKids.isEmpty()) return@forEach
            parentExitRequests.add(
                TreeOrthogonalLineRouter.ParentExitRequest(
                    portId = "lref:${spec.refId}",
                    parentId = spec.anchorParentId,
                    parentCenterX = anchorPos.x,
                    targetX = refX,
                    isSoloFoldCenter = false
                )
            )
        }
        res.unmarriedCoParentUnions.forEach { uu ->
            if (uu.isFolded || uu.childIds.isEmpty() || uu.isProhibitedConsanguineous) return@forEach
            val lPos = posMap[uu.leftParentId] ?: return@forEach
            val rPos = posMap[uu.rightParentId] ?: return@forEach
            val fPos = posMap[uu.fatherId] ?: lPos
            val mPos = posMap[uu.motherId] ?: rPos
            val hasVisibleKid = uu.childIds.any { posMap.containsKey(it) }
            if (!hasVisibleKid) return@forEach
            parentExitRequests.add(
                TreeOrthogonalLineRouter.ParentExitRequest(
                    portId = "unm:${uu.pairKey}:f",
                    parentId = uu.fatherId,
                    parentCenterX = fPos.x,
                    targetX = mPos.x,
                    isSoloFoldCenter = false
                )
            )
            parentExitRequests.add(
                TreeOrthogonalLineRouter.ParentExitRequest(
                    portId = "unm:${uu.pairKey}:m",
                    parentId = uu.motherId,
                    parentCenterX = mPos.x,
                    targetX = fPos.x,
                    isSoloFoldCenter = false
                )
            )
        }
        // Register fallback non-adjacent Consanguineous Union parent drops into the same sorted exit-port fan
        // so red vertical stems NEVER overlap copper/married stems dropping from the same parent!
        res.consanguineousUnions.forEachIndexed { idx, cu ->
            if (cu.linkedRefId != null) return@forEachIndexed
            val childPos = posMap[cu.childId] ?: return@forEachIndexed
            val closePos = posMap[cu.closeParentId] ?: return@forEachIndexed
            val farPos = posMap[cu.farParentId] ?: return@forEachIndexed
            val closeNode = res.nodeByPersonId[cu.closeParentId] ?: return@forEachIndexed
            val minPX = minOf(closePos.x, farPos.x)
            val maxPX = maxOf(closePos.x, farPos.x)
            val hasBetween = cu.isSameGenParents && res.nodes.any { n ->
                n.genRow == closeNode.genRow && n.person.id != cu.closeParentId && n.person.id != cu.farParentId &&
                    (posMap[n.person.id]?.x ?: -9999f).let { nx -> nx > minPX + 4f && nx < maxPX - 4f }
            }
            val isHorizAdj = cu.isSameGenParents && !hasBetween && (maxPX - minPX) <= SLOT_PITCH_X * 1.55f
            if (!isHorizAdj) {
                parentExitRequests.add(
                    TreeOrthogonalLineRouter.ParentExitRequest(
                        portId = "consang:$idx:close",
                        parentId = cu.closeParentId,
                        parentCenterX = closePos.x,
                        targetX = childPos.x,
                        isSoloFoldCenter = false
                    )
                )
                parentExitRequests.add(
                    TreeOrthogonalLineRouter.ParentExitRequest(
                        portId = "consang:$idx:far",
                        parentId = cu.farParentId,
                        parentCenterX = farPos.x,
                        targetX = childPos.x,
                        isSoloFoldCenter = false
                    )
                )
            }
        }
        // Also allocate clean bottom exit ports for adoptive links that may depart from below adopter's caption!
        // Skip bottom port allocation when adopter's departure side is congested by an unfolded Unmarried/Linked-Ref bar
        // (Direction A: congested adopters depart flush from their upper-shoulder circle rim via Unified Upper Highway!).
        if (mode == "MAIN") {
            precomputedAdoptiveArcs.forEachIndexed { idx, arc ->
                val pPos = posMap[arc.primaryAdopterId] ?: return@forEachIndexed
                val coPos = arc.coAdopterId?.let { posMap[it] }
                val cPos = posMap[arc.childId] ?: return@forEachIndexed
                val isJointSameRow = coPos != null && kotlin.math.abs(pPos.y - coPos.y) < 36f * dp
                if (!isJointSameRow) {
                    val pGen = res.nodeByPersonId[arc.primaryAdopterId]?.genRow ?: return@forEachIndexed
                    val cGen = res.nodeByPersonId[arc.childId]?.genRow ?: return@forEachIndexed
                    val bottomCongested = isAdopterBottomCongestedForRoute(
                        res = res,
                        visiblePersonIds = posMap.keys,
                        xLookup = { posMap[it]?.x },
                        adopterId = arc.primaryAdopterId,
                        childId = arc.childId
                    )
                    if (pGen < cGen && !bottomCongested) {
                        parentExitRequests.add(
                            TreeOrthogonalLineRouter.ParentExitRequest(
                                portId = "adoptPort:$idx:${arc.primaryAdopterId}:${arc.childId}",
                                parentId = arc.primaryAdopterId,
                                parentCenterX = pPos.x,
                                targetX = cPos.x,
                                isSoloFoldCenter = false
                            )
                        )
                    }
                }
            }
        }
        val exitPortX = TreeOrthogonalLineRouter.assignParentExitPorts(
            requests = parentExitRequests,
            renderedSoloFoldParentIds = renderedSoloFoldPersonIds + activeSoloStemPersonIds,
            dp = dp
        )
        val portsByParentId = mutableMapOf<String, MutableList<Pair<String, Float>>>()
        parentExitRequests.forEach { req ->
            exitPortX[req.portId]?.let { px ->
                portsByParentId.getOrPut(req.parentId) { mutableListOf() }.add(req.portId to px)
            }
        }
        fun otherPortsOnParent(parentId: String, myPortId: String): List<Float> =
            portsByParentId[parentId].orEmpty().filter { it.first != myPortId }.map { it.second }

        // Direction A Center-Anchored T-Bracket Helpers:
        // Connects every horizontally offset bottom stem back to the parent's center trunk cleanly above "−",
        // chaining outer ports onto inner ports so horizontal collar segments NEVER overlap!
        val emittedParentCollarStubIds = mutableSetOf<String>()
        fun innerCollarAnchorX(parentId: String, parentCenterX: Float, myPortId: String, myStemX: Float): Float {
            if (kotlin.math.abs(myStemX - parentCenterX) <= 1.5f * dp) return parentCenterX
            val candidates = portsByParentId[parentId].orEmpty()
                .filter { it.first != myPortId && !it.first.startsWith("solo:") }
                .map { it.second }
            return if (myStemX > parentCenterX) {
                candidates.filter { it > parentCenterX + 1.5f * dp && it < myStemX - 1.5f * dp }.maxOrNull() ?: parentCenterX
            } else {
                candidates.filter { it < parentCenterX - 1.5f * dp && it > myStemX + 1.5f * dp }.minOrNull() ?: parentCenterX
            }
        }
        fun prependParentCenterTBracket(
            parentId: String,
            parentPos: PointF,
            myPortId: String,
            stemX: Float,
            restOfDrop: List<Pair<Float, Float>>
        ): List<Pair<Float, Float>> {
            val extraPager = if (parentId in expandedPagerPersonIds) 26f else 0f
            val capBot = captionBottomY(parentId, parentPos.y, extraPager)
            val stubTopY = capBot + 2.0f * dp
            val bracketY = capBot + 4.5f * dp
            if (kotlin.math.abs(stemX - parentPos.x) <= 1.5f * dp) {
                return listOf(stemX to stubTopY) + restOfDrop
            }
            val anchorX = innerCollarAnchorX(parentId, parentPos.x, myPortId, stemX)
            val needsCenterStub = kotlin.math.abs(anchorX - parentPos.x) <= 1.5f * dp &&
                parentId !in activeSoloStemPersonIds &&
                emittedParentCollarStubIds.add(parentId)
            val prefix = if (needsCenterStub) {
                listOf(parentPos.x to stubTopY, parentPos.x to bracketY, stemX to bracketY)
            } else {
                listOf(anchorX to bracketY, stemX to bracketY)
            }
            return prefix + restOfDrop
        }

        // Pre-build RA 11642 Adoptive requests BEFORE unified channel scheduling so biological buses and adoptive
        // highways share ONE single inter-row highway controller (Channel[0 .. maxGenRow + 1])!
        val adoptiveRequests = mutableListOf<TreeOrthogonalLineRouter.AdoptiveRouteRequest>()
        val arcByReqId = mutableMapOf<String, PrecomputedAdoptiveArc>()
        if (mode == "MAIN") {
            precomputedAdoptiveArcs.forEachIndexed { idx, arc ->
                val pPos = posMap[arc.primaryAdopterId] ?: return@forEachIndexed
                val coPos = arc.coAdopterId?.let { posMap[it] }
                val cPos = posMap[arc.childId] ?: return@forEachIndexed
                val pGen = res.nodeByPersonId[arc.primaryAdopterId]?.genRow ?: return@forEachIndexed
                val cGen = res.nodeByPersonId[arc.childId]?.genRow ?: return@forEachIndexed
                val isJointSameRow = coPos != null && kotlin.math.abs(pPos.y - coPos.y) < 36f * dp
                val anchorX = if (isJointSameRow) (pPos.x + coPos!!.x) / 2f else pPos.x
                val anchorCy = medallionCenterY(pPos.y)
                val cachedAdopter = cardDisplayCache[arc.primaryAdopterId]
                val hasAdopterTopPill = showKinshipLabels && !cachedAdopter?.shortKinshipLabel.isNullOrEmpty()
                val adopterTopRimY = anchorCy - MEDALLION_R - (if (hasAdopterTopPill) 24f * dp else 4f * dp)
                val adopterExtra = if (arc.primaryAdopterId in expandedPagerPersonIds) 26f else 0f
                val adopterBottomStartY = if (isJointSameRow) anchorCy + 34f * dp else captionBottomY(arc.primaryAdopterId, pPos.y, adopterExtra) + 4.5f * dp
                val childCy = medallionCenterY(cPos.y)
                val childTopEntry = childTopEntryY(arc.childId, cPos)
                val pillW = maxOf(92f * dp, pAdoptiveArcPillTxt.measureText(arc.pillLabel) + 18f * dp)
                val reqId = "adopt:$idx:${arc.primaryAdopterId}:${arc.childId}"
                val portId = "adoptPort:$idx:${arc.primaryAdopterId}:${arc.childId}"
                val bottomCongested = !isJointSameRow && isAdopterBottomCongestedForRoute(
                    res = res,
                    visiblePersonIds = posMap.keys,
                    xLookup = { posMap[it]?.x },
                    adopterId = arc.primaryAdopterId,
                    childId = arc.childId
                )
                val (hasIntermediateCards, hostClanMinX, hostClanMaxX) = resolveAdoptiveGuardContext(
                    arc = arc,
                    res = res,
                    xLookup = { posMap[it]?.x },
                    adopterGen = pGen,
                    childGen = cGen,
                    adopterX = anchorX,
                    childX = cPos.x
                )
                arcByReqId[reqId] = arc
                adoptiveRequests.add(
                    TreeOrthogonalLineRouter.AdoptiveRouteRequest(
                        id = reqId,
                        primaryAdopterId = arc.primaryAdopterId,
                        coAdopterId = arc.coAdopterId,
                        childId = arc.childId,
                        adopterGenRow = pGen,
                        childGenRow = cGen,
                        adopterX = anchorX,
                        adopterCenterY = anchorCy,
                        adopterTopRimY = adopterTopRimY,
                        adopterBottomStartY = adopterBottomStartY,
                        isJointSameRow = isJointSameRow,
                        childX = cPos.x,
                        childCenterY = childCy,
                        childTopEntryY = childTopEntry,
                        pillLabel = arc.pillLabel,
                        pillWidthPx = pillW,
                        adopterRightMidBlocked = arc.primaryAdopterId in midRimBlockedRight,
                        adopterLeftMidBlocked = arc.primaryAdopterId in midRimBlockedLeft,
                        childLeftMidBlocked = arc.childId in midRimBlockedLeft,
                        childRightMidBlocked = arc.childId in midRimBlockedRight,
                        childHasBioTopStem = arc.childId in childHasBioTopStem,
                        adopterBottomPortX = exitPortX[portId],
                        adopterHasCongestedBottom = bottomCongested,
                        hasIntermediateCardsBetween = hasIntermediateCards,
                        maxDirectMiddleSpanPx = SLOT_PITCH_X * 1.05f,
                        hostClanMinX = hostClanMinX,
                        hostClanMaxX = hostClanMaxX
                    )
                )
            }
        }

        // Step C: ONE Shared Unified Channel Scheduler across ALL Channels `0 .. res.maxGenRow + 1`!
        val deferredFoldHitAreas = mutableListOf<HitArea>()
        val channelTracksByIdx = mutableMapOf<Int, MutableList<TreeOrthogonalLineRouter.CorridorTrackRequest>>()
        val bioLaneHeightPx = TreeOrthogonalLineRouter.BIO_LANE_GAP_DP * dp
        val badgedLaneHeightPx = TreeOrthogonalLineRouter.BADGED_LANE_GAP_DP * dp

        res.unions.forEach { u ->
            if (u.isFolded || u.childIds.isEmpty()) return@forEach
            val lPos = posMap[u.leftPersonId] ?: return@forEach
            val rPos = if (u.rightPersonId != u.leftPersonId) posMap[u.rightPersonId] else null
            val soloHandledByRef = if (rPos == null) linkedRefChildCanonsByAnchor[u.leftPersonId.trim().lowercase()].orEmpty() else emptySet()
            val visibleKidPts = u.childIds.mapNotNull { cid ->
                val c = cid.trim().lowercase()
                if (c in consangChildCanons || (rPos == null && c in soloHandledByRef) ||
                    isCoveredByAdoptiveArc(byCanonId[c], u.leftPersonId, u.rightPersonId)
                ) null else posMap[cid]?.let { cid to it }
            }
            if (visibleKidPts.isEmpty()) return@forEach
            val dropX = if (rPos != null) (lPos.x + rPos.x) / 2f else lPos.x
            val kidXs = visibleKidPts.map { it.second.x }
            val loX = minOf(dropX, kidXs.minOrNull() ?: dropX)
            val hiX = maxOf(dropX, kidXs.maxOrNull() ?: dropX)
            val hasTwins = com.example.btproject2.engine.BirthOrderEngine
                .detectMultipleBirthClusters(visibleKidPts.mapNotNull { byCanonId[it.first.trim().lowercase()] })
                .any { it.memberIds.size >= 2 }
            if (hiX - loX > 4f * dp || hasTwins) {
                val chIdx = u.genRow + 1
                channelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                    TreeOrthogonalLineRouter.CorridorTrackRequest(
                        trackId = "bus:${u.unionKey}",
                        corridorKey = chIdx,
                        minX = loX,
                        maxX = hiX,
                        laneHeightPx = if (hasTwins) badgedLaneHeightPx else bioLaneHeightPx,
                        priority = 0,
                        topPins = listOf(dropX),
                        bottomPins = kidXs,
                        weight = 20
                    )
                )
            }
        }
        res.linkedReferenceNodes.forEach { spec ->
            val anchorPos = posMap[spec.anchorParentId] ?: return@forEach
            val refX = MARGIN + RULER_GUTTER_W + spec.colSlot * SLOT_PITCH_X
            val visibleKids = spec.childIds.mapNotNull { cid -> posMap[cid]?.let { cid to it } }
            if (visibleKids.isEmpty()) return@forEach
            val chIdx = spec.genRow + 1
            val kidXs = visibleKids.map { it.second.x }
            val midX = (anchorPos.x + refX) / 2f
            val dropsFromMidpoint = spec.isConsanguineous || (spec.isPartnerMarriageRef && spec.partnerMarriageStatus != "UNMARRIED")
            if (dropsFromMidpoint) {
                val loX = minOf(midX, kidXs.minOrNull() ?: midX)
                val hiX = maxOf(midX, kidXs.maxOrNull() ?: midX)
                if (hiX - loX > 4f * dp || visibleKids.size >= 2) {
                    channelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                        TreeOrthogonalLineRouter.CorridorTrackRequest(
                            trackId = "lrefConsang:${spec.refId}",
                            corridorKey = chIdx,
                            minX = loX,
                            maxX = hiX,
                            laneHeightPx = bioLaneHeightPx,
                            priority = 0,
                            topPins = listOf(midX),
                            bottomPins = kidXs,
                            weight = 18
                        )
                    )
                }
            } else {
                val anchorStemX = exitPortX["lref:${spec.refId}"] ?: anchorPos.x
                val loX = minOf(anchorStemX, refX, kidXs.minOrNull() ?: anchorStemX)
                val hiX = maxOf(anchorStemX, refX, kidXs.maxOrNull() ?: anchorStemX)
                val mustAbove = if (visibleKids.size >= 2) setOf("lrefSib:${spec.refId}") else emptySet()
                channelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                    TreeOrthogonalLineRouter.CorridorTrackRequest(
                        trackId = "lref:${spec.refId}",
                        corridorKey = chIdx,
                        minX = loX,
                        maxX = hiX,
                        laneHeightPx = bioLaneHeightPx,
                        priority = 0,
                        topPins = listOf(anchorStemX, refX),
                        bottomPins = if (visibleKids.size == 1) kidXs else listOf(midX),
                        mustBeAboveIds = mustAbove,
                        weight = 15
                    )
                )
                if (visibleKids.size >= 2) {
                    channelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                        TreeOrthogonalLineRouter.CorridorTrackRequest(
                            trackId = "lrefSib:${spec.refId}",
                            corridorKey = chIdx,
                            minX = kidXs.minOrNull()!!,
                            maxX = kidXs.maxOrNull()!!,
                            laneHeightPx = bioLaneHeightPx,
                            priority = 1,
                            topPins = listOf(midX),
                            bottomPins = kidXs,
                            weight = 15
                        )
                    )
                }
            }
        }
        res.unmarriedCoParentUnions.forEach { uu ->
            if (uu.isFolded || uu.childIds.isEmpty()) return@forEach
            val lPos = posMap[uu.leftParentId] ?: return@forEach
            val rPos = posMap[uu.rightParentId] ?: return@forEach
            val fPos = posMap[uu.fatherId] ?: lPos
            val mPos = posMap[uu.motherId] ?: rPos
            val visibleKids = uu.childIds.mapNotNull { cid -> posMap[cid]?.let { cid to it } }
            if (visibleKids.isEmpty()) return@forEach
            val chIdx = uu.parentGenRow + 1
            val chipCx = (lPos.x + rPos.x) / 2f
            val kidXs = visibleKids.map { it.second.x }
            if (uu.isProhibitedConsanguineous) {
                val loX = minOf(chipCx, kidXs.minOrNull() ?: chipCx)
                val hiX = maxOf(chipCx, kidXs.maxOrNull() ?: chipCx)
                if (visibleKids.size >= 2 || hiX - loX > 4f * dp) {
                    channelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                        TreeOrthogonalLineRouter.CorridorTrackRequest(
                            trackId = "unm:${uu.pairKey}",
                            corridorKey = chIdx,
                            minX = loX,
                            maxX = hiX,
                            laneHeightPx = bioLaneHeightPx,
                            priority = 0,
                            topPins = listOf(chipCx),
                            bottomPins = kidXs,
                            weight = 18
                        )
                    )
                }
                return@forEach
            }
            val fStemX = exitPortX["unm:${uu.pairKey}:f"] ?: fPos.x
            val mStemX = exitPortX["unm:${uu.pairKey}:m"] ?: mPos.x
            val loX = minOf(fStemX, mStemX, kidXs.minOrNull() ?: fStemX)
            val hiX = maxOf(fStemX, mStemX, kidXs.maxOrNull() ?: fStemX)
            val mustAbove = if (visibleKids.size >= 2) setOf("unmSib:${uu.pairKey}") else emptySet()
            channelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                TreeOrthogonalLineRouter.CorridorTrackRequest(
                    trackId = "unm:${uu.pairKey}",
                    corridorKey = chIdx,
                    minX = loX,
                    maxX = hiX,
                    laneHeightPx = bioLaneHeightPx,
                    priority = 0,
                    topPins = listOf(fStemX, mStemX),
                    bottomPins = if (visibleKids.size == 1) kidXs else listOf(chipCx),
                    mustBeAboveIds = mustAbove,
                    weight = 15
                )
            )
            if (visibleKids.size >= 2) {
                channelTracksByIdx.getOrPut(chIdx) { mutableListOf() }.add(
                    TreeOrthogonalLineRouter.CorridorTrackRequest(
                        trackId = "unmSib:${uu.pairKey}",
                        corridorKey = chIdx,
                        minX = kidXs.minOrNull()!!,
                        maxX = kidXs.maxOrNull()!!,
                        laneHeightPx = bioLaneHeightPx,
                        priority = 1,
                        topPins = listOf(chipCx),
                        bottomPins = kidXs,
                        weight = 15
                    )
                )
            }
        }
        // Register fallback non-adjacent Consanguineous Union bars into the EXACT SAME unified channel scheduler
        // so red double bars (`══`) ALWAYS receive their own collision-free Y-lane separate from copper/married buses!
        res.consanguineousUnions.forEachIndexed { idx, cu ->
            if (cu.linkedRefId != null) return@forEachIndexed
            val childPos = posMap[cu.childId] ?: return@forEachIndexed
            val closePos = posMap[cu.closeParentId] ?: return@forEachIndexed
            val farPos = posMap[cu.farParentId] ?: return@forEachIndexed
            val closeNode = res.nodeByPersonId[cu.closeParentId] ?: return@forEachIndexed
            val childNode = res.nodeByPersonId[cu.childId] ?: return@forEachIndexed
            val minPX = minOf(closePos.x, farPos.x)
            val maxPX = maxOf(closePos.x, farPos.x)
            val hasBetween = cu.isSameGenParents && res.nodes.any { n ->
                n.genRow == closeNode.genRow && n.person.id != cu.closeParentId && n.person.id != cu.farParentId &&
                    (posMap[n.person.id]?.x ?: -9999f).let { nx -> nx > minPX + 4f && nx < maxPX - 4f }
            }
            val isHorizAdj = cu.isSameGenParents && !hasBetween && (maxPX - minPX) <= SLOT_PITCH_X * 1.55f
            if (!isHorizAdj) {
                val closeStemX = exitPortX["consang:$idx:close"] ?: closePos.x
                val farStemX = exitPortX["consang:$idx:far"] ?: farPos.x
                channelTracksByIdx.getOrPut(childNode.genRow) { mutableListOf() }.add(
                    TreeOrthogonalLineRouter.CorridorTrackRequest(
                        trackId = "consang:$idx",
                        corridorKey = childNode.genRow,
                        minX = minOf(closeStemX, farStemX, childPos.x),
                        maxX = maxOf(closeStemX, farStemX, childPos.x),
                        laneHeightPx = maxOf(bioLaneHeightPx, 16f * dp),
                        priority = 2,
                        topPins = listOf(closeStemX, farStemX),
                        bottomPins = listOf(childPos.x),
                        weight = 18
                    )
                )
            }
        }
        // Register compact Adaptive Direction D Cross-Gen Gold ♥ Marriage tracks into the EXACT SAME unified channel scheduler!
        val crossGenMarriageRequests = mutableListOf<TreeOrthogonalLineRouter.CrossGenMarriageRouteRequest>()
        val crossGenSpecByReqId = mutableMapOf<String, TreeGridLayoutEngine.CrossGenMarriageSpec>()
        res.crossGenMarriages.filter { it.useDirectCorridor }.forEach { cgm ->
            val uPos = posMap[cgm.upperSpouseId] ?: return@forEach
            val lPos = posMap[cgm.lowerSpouseId] ?: return@forEach
            val lowerObj = byCanonId[cgm.lowerSpouseId.trim().lowercase()]
            val lowerName = lowerObj?.firstName?.ifBlank { "Spouse" } ?: "Spouse"
            val pillLabel = if (cgm.isLegallyMarried) {
                "Married to $lowerName (G${cgm.lowerGenRow + 1})"
            } else {
                "Unmarried · $lowerName (G${cgm.lowerGenRow + 1})"
            }
            val heartPad = if (cgm.isLegallyMarried) 13f * dp else 0f
            val pillW = maxOf(108f * dp, pLinkedRefBadgeTxt.measureText(pillLabel) + 18f * dp + heartPad)
            val sharedTargets = if (cgm.isFolded) emptyList() else cgm.sharedChildIds.mapNotNull { cid ->
                posMap[cid]?.let { cp ->
                    cid to TreeOrthogonalLineRouter.Point2D(cp.x, childTopEntryY(cid, cp))
                }
            }
            val reqId = "cgm:${cgm.pairKey}"
            crossGenSpecByReqId[reqId] = cgm
            crossGenMarriageRequests.add(
                TreeOrthogonalLineRouter.CrossGenMarriageRouteRequest(
                    id = reqId,
                    upperSpouseId = cgm.upperSpouseId,
                    lowerSpouseId = cgm.lowerSpouseId,
                    upperGenRow = cgm.upperGenRow,
                    lowerGenRow = cgm.lowerGenRow,
                    upperX = uPos.x,
                    upperCenterY = medallionCenterY(uPos.y),
                    upperBottomStartY = captionBottomY(cgm.upperSpouseId, uPos.y) + 4.5f * dp,
                    lowerX = lPos.x,
                    lowerCenterY = medallionCenterY(lPos.y),
                    lowerBottomStartY = captionBottomY(cgm.lowerSpouseId, lPos.y) + 4.5f * dp,
                    sharedChildTargets = sharedTargets,
                    pillLabel = pillLabel,
                    pillWidthPx = pillW,
                    marriageStatus = cgm.marriageStatus,
                    isLegallyMarried = cgm.isLegallyMarried,
                    upperLeftMidBlocked = cgm.upperSpouseId in midRimBlockedLeft,
                    upperRightMidBlocked = cgm.upperSpouseId in midRimBlockedRight,
                    lowerLeftMidBlocked = cgm.lowerSpouseId in midRimBlockedLeft,
                    lowerRightMidBlocked = cgm.lowerSpouseId in midRimBlockedRight
                )
            )
        }
        TreeOrthogonalLineRouter.buildCrossGenMarriageChannelTrackRequests(
            requests = crossGenMarriageRequests,
            medallionRadiusPx = MEDALLION_R,
            dp = dp
        ).forEach { req ->
            channelTracksByIdx.getOrPut(req.corridorKey) { mutableListOf() }.add(req)
        }
        // Register ALL adoptive tracks directly into the EXACT SAME unified `channelTracksByIdx`!
        TreeOrthogonalLineRouter.buildAdoptiveChannelTrackRequests(
            requests = adoptiveRequests,
            maxGenRow = res.maxGenRow,
            hasChildrenBelowChildRow = false,
            medallionRadiusPx = MEDALLION_R,
            dp = dp
        ).forEach { req ->
            channelTracksByIdx.getOrPut(req.corridorKey) { mutableListOf() }.add(req)
        }

        val unifiedChannelPlans = channelTracksByIdx.mapValues { (_, list) ->
            TreeOrthogonalLineRouter.scheduleCorridorLanes(list, dp)
        }

        // ONE single uniform Y resolver per channel — ZERO per-caller bandTop drift & ZERO clamping collapse!
        fun resolveUnifiedChannelY(chIdx: Int, trackId: String): Float {
            val layout = dynamicRowLayout
            val chTop = layout?.channelTop(chIdx) ?: (MARGIN + chIdx * GEN_ROW_PITCH_Y)
            val chBot = layout?.channelBottom(chIdx) ?: (chTop + 44f * dp)
            val plan = unifiedChannelPlans[chIdx]
            val offset = plan?.laneCenterOffsetYByTrackId?.get(trackId)
            if (plan != null && offset != null) {
                val avail = (chBot - chTop).coerceAtLeast(0f)
                val bandTop = if (avail > plan.totalRequiredHeightPx) {
                    chTop + (avail - plan.totalRequiredHeightPx) * 0.45f
                } else {
                    chTop
                }
                return bandTop + offset
            }
            return (chTop + chBot) / 2f
        }

        // Accumulators for formal 90° adoptive routing, overpass cutouts, and built-in Stage-6 Zero-Overlap Audit
        val allBioHSegments = mutableListOf<TreeOrthogonalLineRouter.HSegment>()
        val allBioVSegments = mutableListOf<TreeOrthogonalLineRouter.VSegment>()
        val allPolylinesForAudit = mutableListOf<Pair<String, List<TreeOrthogonalLineRouter.Point2D>>>()
        val allPillBoxesForAudit = mutableListOf<TreeOrthogonalLineRouter.PillBox>()

        // 1. Marriage unions, downward sibling buses, and quiet +N / - fold bubbles
        res.unions.forEach { u ->
            val lPos = posMap[u.leftPersonId] ?: return@forEach
            val rPos = if (u.rightPersonId != u.leftPersonId) posMap[u.rightPersonId] else null
            val lAy = medallionCenterY(lPos.y)

            if (rPos != null) {
                val rAy = medallionCenterY(rPos.y)
                val minX = minOf(lPos.x, rPos.x)
                val maxX = maxOf(lPos.x, rPos.x)
                val leftX = minX + MEDALLION_R + 3f * dp
                val rightX = maxX - MEDALLION_R - 3f * dp
                val midX = (lPos.x + rPos.x) / 2f
                val heartY = (lAy + rAy) / 2f
                val unionStyle = when (u.kind) {
                    TreeGridLayoutEngine.UnionKind.WIDOWED -> "WIDOWED"
                    TreeGridLayoutEngine.UnionKind.ENDED -> "ENDED"
                    else -> "ACTIVE"
                }
                precomputedMaritalLines.add(
                    PrecomputedMaritalLine(
                        primaryId = u.leftPersonId,
                        spouseId = u.rightPersonId,
                        leftX = leftX,
                        rightX = rightX,
                        y = heartY,
                        pillMidX = midX,
                        pillMidY = heartY,
                        leftY = lAy,
                        rightY = rAy,
                        isMarried = true,
                        unionStyle = unionStyle,
                        archY = null
                    )
                )
            }

            val leftExtra = if (u.leftPersonId in expandedPagerPersonIds) 26f else 0f
            val rightExtra = if (rPos != null && u.rightPersonId in expandedPagerPersonIds) 26f else 0f
            val foldX = if (rPos != null) (lPos.x + rPos.x) / 2f else lPos.x
            val foldY = if (rPos != null) {
                ((lAy + medallionCenterY(rPos.y)) / 2f) + 27f * dp
            } else {
                captionBottomY(u.leftPersonId, lPos.y, leftExtra) + 18.5f * dp
            }

            val soloHandledByRef = if (rPos == null) {
                linkedRefChildCanonsByAnchor[u.leftPersonId.trim().lowercase()].orEmpty()
            } else emptySet()
            val hasVisibleRegularKids = u.childIds.any { cid ->
                val c = cid.trim().lowercase()
                c !in consangChildCanons && c !in soloHandledByRef && posMap.containsKey(cid) &&
                    !isCoveredByAdoptiveArc(byCanonId[c], u.leftPersonId, u.rightPersonId)
            }
            val unionFoldOwnedByCrossGenOrPartnerRef = rPos == null && (
                res.crossGenMarriages.any { it.useDirectCorridor && it.unionKey == u.unionKey } ||
                    res.linkedReferenceNodes.any { it.isPartnerMarriageRef && it.unionKey == u.unionKey }
                )
            val shouldDrawFoldBubble = u.hasChildren && !isExportMode && !unionFoldOwnedByCrossGenOrPartnerRef &&
                (u.isFolded || rPos != null || hasVisibleRegularKids)
            if (shouldDrawFoldBubble) {
                val label = if (u.isFolded) "+${u.hiddenDescendantCount}" else "−"
                val w = maxOf(22f * dp, pFoldBubbleText.measureText(label) + 12f * dp)
                val h = 18f * dp
                precomputedFoldBubbles.add(
                    PrecomputedFoldBubble(
                        unionKey = u.unionKey,
                        label = label,
                        cx = foldX,
                        cy = foldY,
                        w = w,
                        h = h,
                        isFolded = u.isFolded
                    )
                )
                deferredFoldHitAreas.add(HitArea(foldX, foldY, 14f * dp, "fold:${u.unionKey}", w = w + 10f * dp, h = h + 10f * dp))
            }

            if (!u.isFolded && u.childIds.isNotEmpty()) {
                val dropX = if (rPos != null) (lPos.x + rPos.x) / 2f else lPos.x
                val dropStartY = if (rPos != null) {
                    ((lAy + medallionCenterY(rPos.y)) / 2f) + 9f * dp
                } else {
                    captionBottomY(u.leftPersonId, lPos.y, leftExtra) + 2.0f * dp
                }

                val childDropsRaw = mutableListOf<Triple<String, PointF, Float>>()
                u.childIds.forEach { cid ->
                    val cCanon = cid.trim().lowercase()
                    // Skip consanguineous children, Linked Ref unmarried children, AND adoptive-only children
                    // already cleanly routed by the RA 11642 adoptive layer (zero duplicate lines!).
                    if (cCanon in consangChildCanons ||
                        (rPos == null && cCanon in soloHandledByRef) ||
                        isCoveredByAdoptiveArc(byCanonId[cCanon], u.leftPersonId, u.rightPersonId)
                    ) return@forEach
                    val cPos = posMap[cid] ?: return@forEach
                    val targetY = childTopEntryY(cid, cPos)
                    childDropsRaw.add(Triple(cid, cPos, targetY))
                }

                if (childDropsRaw.isNotEmpty()) {
                    val chIdx = u.genRow + 1
                    val chTop = dynamicRowLayout?.channelTop(chIdx) ?: (dropStartY + 12f * dp)
                    val chBot = dynamicRowLayout?.channelBottom(chIdx) ?: (chTop + 44f * dp)
                    val defaultYBus = resolveUnifiedChannelY(chIdx, "bus:${u.unionKey}")
                    val minSafeY = chTop + 6f * dp
                    val maxSafeY = maxOf(minSafeY + 6f * dp, chBot - 6f * dp)

                    val savedBus = customBusOffsets[u.unionKey]
                    val rawYBus = when {
                        savedBus?.offsetDp != null -> defaultYBus + savedBus.offsetDp!! * dp
                        savedBus != null && savedBus.yBus > 1f -> savedBus.yBus
                        else -> defaultYBus
                    }
                    val yBus = if (savedBus != null) rawYBus.coerceIn(minSafeY, maxSafeY) else defaultYBus

                    val allChildDrops = childDropsRaw.map { (cid, cPos, targetY) ->
                        val childObj = byCanonId[cid.trim().lowercase()]
                        val isNonBio = if (childObj != null) {
                            isNonBiologicalLink(childObj, u.leftPersonId, u.rightPersonId)
                        } else {
                            u.isNonBiologicalAny
                        }
                        PrecomputedChildDrop(
                            childId = cid,
                            x = cPos.x,
                            yBus = yBus,
                            targetY = targetY,
                            isNonBiological = isNonBio
                        )
                    }

                    // Detect Multiple-Birth clusters (Twins / Triplets — PSA Form 102 Items 5a-5b)
                    // and upgrade them to standard McGoldrick & Gerson Genogram V-Forks (/\)
                    val unionChildPersons = childDropsRaw.mapNotNull { (cid, _, _) -> byCanonId[cid.trim().lowercase()] }
                    val twinClusters = com.example.btproject2.engine.BirthOrderEngine.detectMultipleBirthClusters(unionChildPersons)
                    val dropByCanonId = allChildDrops.associateBy { it.childId.trim().lowercase() }
                    val clusteredChildCanons = mutableSetOf<String>()
                    val twinForks = mutableListOf<PrecomputedTwinFork>()

                    for (cluster in twinClusters) {
                        val clusterDrops = cluster.memberIds.mapNotNull { dropByCanonId[it.trim().lowercase()] }
                        if (clusterDrops.size < 2) continue
                        clusterDrops.forEach { clusteredChildCanons.add(it.childId.trim().lowercase()) }
                        val minX = clusterDrops.minOf { it.x }
                        val maxX = clusterDrops.maxOf { it.x }
                        val minTargetY = clusterDrops.minOf { it.targetY }
                        val apexX = (minX + maxX) / 2f
                        val stemDrop = minOf(15f * dp, ((minTargetY - yBus) * 0.34f).coerceAtLeast(6f * dp))
                        val apexY = (yBus + stemDrop).coerceAtMost(minTargetY - 12f * dp)
                        val forkLabel = when {
                            cluster.birthType.equals("Triplet", ignoreCase = true) -> "TRIPLETS"
                            cluster.isIdentical -> "IDENTICAL TWINS"
                            else -> "TWINS"
                        }
                        twinForks.add(
                            PrecomputedTwinFork(
                                apexX = apexX,
                                yBus = yBus,
                                apexY = apexY,
                                childDrops = clusterDrops.sortedBy { it.x },
                                isIdentical = cluster.isIdentical,
                                label = forkLabel
                            )
                        )
                    }

                    val singleChildDrops = allChildDrops.filter { it.childId.trim().lowercase() !in clusteredChildCanons }
                    val effectiveDropX = if (rPos == null && singleChildDrops.size == 1 && twinForks.isEmpty() &&
                        (u.leftPersonId !in renderedSoloFoldPersonIds || kotlin.math.abs(dropX - singleChildDrops.first().x) <= 2f * dp)
                    ) {
                        TreeOrthogonalLineRouter.alignStraightOrKeep(
                            sourceX = dropX,
                            targetX = singleChildDrops.first().x,
                            dp = dp,
                            otherPortsOnNode = otherPortsOnParent(u.leftPersonId, "solo:${u.unionKey}")
                        )
                    } else dropX
                    val busAnchorXs = mutableListOf(effectiveDropX)
                    singleChildDrops.forEach { busAnchorXs.add(it.x) }
                    twinForks.forEach { busAnchorXs.add(it.apexX) }
                    val busLeft = busAnchorXs.minOrNull() ?: effectiveDropX
                    val busRight = busAnchorXs.maxOrNull() ?: effectiveDropX

                    val busOwner = "bus:${u.unionKey}"
                    val busExcl = setOfNotNull(u.leftPersonId, u.rightPersonId) + singleChildDrops.map { it.childId }
                    allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(busOwner, busOwner, effectiveDropX, dropStartY, yBus, excludeObstacleIds = busExcl))
                    if (busRight - busLeft > 1f) {
                        allBioHSegments.add(TreeOrthogonalLineRouter.HSegment(busOwner, busOwner, busLeft, busRight, yBus, isBadged = twinForks.isNotEmpty(), excludeObstacleIds = busExcl))
                    }
                    singleChildDrops.forEach { d ->
                        allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(busOwner, busOwner, d.x, yBus, d.targetY, excludeObstacleIds = busExcl))
                    }
                    twinForks.forEach { tf ->
                        allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(busOwner, busOwner, tf.apexX, tf.yBus, tf.apexY, excludeObstacleIds = busExcl))
                    }

                    precomputedBuses.add(
                        PrecomputedFamilyBus(
                            primaryId = u.leftPersonId,
                            spouseId = if (u.rightPersonId != u.leftPersonId) u.rightPersonId else null,
                            dropX = effectiveDropX,
                            dropStartY = dropStartY,
                            yBus = yBus,
                            busLeft = busLeft,
                            busRight = busRight,
                            childDrops = singleChildDrops,
                            bridgeTargetX = effectiveDropX,
                            bridgeStepY = yBus,
                            hasSteppedBridge = false,
                            twinForks = twinForks
                        )
                    )
                    if (isOrganizeMode) {
                        waypointHandles.add(
                            TreeWaypointHandle(
                                id = "bus:${u.unionKey}",
                                busId = u.unionKey,
                                x = (busLeft + busRight) / 2f,
                                y = yBus,
                                defaultY = defaultYBus,
                                minY = minSafeY,
                                maxY = maxSafeY
                            )
                        )
                    }
                }
            }
        }

        // 1b. Official NSGC Consanguineous Unions (Double Parallel Solid Red Line ══) & Secondary Biological Co-Parent Connectors
        fun buildCleanOrthogonalPath(rawPts: List<Pair<Float, Float>>, cornerR: Float = 10f * dp): Path {
            val dedup = ArrayList<Pair<Float, Float>>(rawPts.size)
            for (pt in rawPts) {
                val prev = dedup.lastOrNull()
                if (prev == null || kotlin.math.hypot((pt.first - prev.first).toDouble(), (pt.second - prev.second).toDouble()) >= 0.5) {
                    dedup.add(pt)
                }
            }
            val pts = ArrayList<Pair<Float, Float>>(dedup.size)
            for (idx in dedup.indices) {
                if (idx == 0 || idx == dedup.lastIndex) {
                    pts.add(dedup[idx])
                } else {
                    val a = pts.last()
                    val b = dedup[idx]
                    val c = dedup[idx + 1]
                    val sameX = kotlin.math.abs(a.first - b.first) < 0.5f && kotlin.math.abs(b.first - c.first) < 0.5f
                    val sameY = kotlin.math.abs(a.second - b.second) < 0.5f && kotlin.math.abs(b.second - c.second) < 0.5f
                    if (!sameX && !sameY) pts.add(b)
                }
            }
            val path = Path()
            if (pts.size < 2) return path
            path.moveTo(pts[0].first, pts[0].second)
            if (pts.size == 2) {
                path.lineTo(pts[1].first, pts[1].second)
                return path
            }
            for (i in 1 until pts.lastIndex) {
                val (x0, y0) = pts[i - 1]
                val (x1, y1) = pts[i]
                val (x2, y2) = pts[i + 1]
                val dx1 = x1 - x0; val dy1 = y1 - y0
                val dx2 = x2 - x1; val dy2 = y2 - y1
                val len1 = kotlin.math.hypot(dx1.toDouble(), dy1.toDouble()).toFloat()
                val len2 = kotlin.math.hypot(dx2.toDouble(), dy2.toDouble()).toFloat()
                if (cornerR <= 0.1f || len1 < 0.1f || len2 < 0.1f) {
                    path.lineTo(x1, y1)
                    continue
                }
                val rr = minOf(cornerR, len1 * 0.45f, len2 * 0.45f)
                val ax = x1 - (dx1 / len1) * rr
                val ay = y1 - (dy1 / len1) * rr
                val bx = x1 + (dx2 / len2) * rr
                val by = y1 + (dy2 / len2) * rr
                path.lineTo(ax, ay)
                path.quadTo(x1, y1, bx, by)
            }
            path.lineTo(pts.last().first, pts.last().second)
            return path
        }

        // Collect all normal family bus vertical stems & horizontal bars so cross-generation Pedigree Collapse
        // and secondary co-parent connectors NEVER cut across couple heart stems or overlap child drop stems!
        val busVerticalStems = ArrayList<TreeGridLayoutEngine.VerticalStemObstacle>(precomputedBuses.size * 3)
        val busHorizontalBars = ArrayList<TreeGridLayoutEngine.HorizontalBarObstacle>(precomputedBuses.size)
        for (bus in precomputedBuses) {
            busVerticalStems.add(
                TreeGridLayoutEngine.VerticalStemObstacle(
                    x = bus.dropX,
                    minY = minOf(bus.dropStartY, bus.yBus),
                    maxY = maxOf(bus.dropStartY, bus.yBus)
                )
            )
            if (bus.busRight - bus.busLeft > 2f) {
                busHorizontalBars.add(
                    TreeGridLayoutEngine.HorizontalBarObstacle(
                        minX = bus.busLeft,
                        maxX = bus.busRight,
                        y = bus.yBus
                    )
                )
            }
            for (cd in bus.childDrops) {
                busVerticalStems.add(
                    TreeGridLayoutEngine.VerticalStemObstacle(
                        x = cd.x,
                        minY = minOf(cd.yBus, cd.targetY),
                        maxY = maxOf(cd.yBus, cd.targetY)
                    )
                )
            }
            for (tf in bus.twinForks) {
                busVerticalStems.add(
                    TreeGridLayoutEngine.VerticalStemObstacle(
                        x = tf.apexX,
                        minY = minOf(tf.yBus, tf.apexY),
                        maxY = maxOf(tf.yBus, tf.apexY)
                    )
                )
            }
        }

        fun pickClearCorridor(
            farX: Float,
            farStartY: Float,
            targetX: Float,
            barY: Float,
            fromRow: Int,
            toRow: Int,
            preferredJogY: Float
        ): TreeGridLayoutEngine.CorridorRouteResult {
            val blockingXs = if (toRow > fromRow + 1) {
                res.nodes
                    .filter { it.genRow in (fromRow + 1) until toRow }
                    .mapNotNull { posMap[it.person.id]?.x }
            } else {
                emptyList()
            }
            return TreeGridLayoutEngine.pickObstacleAwareCorridor(
                farX = farX,
                farStartY = farStartY,
                targetX = targetX,
                barY = barY,
                blockingNodeXs = blockingXs,
                verticalStems = busVerticalStems,
                horizontalBars = busHorizontalBars,
                nodeClearance = MEDALLION_R + 22f * dp,
                stemClearance = 16f * dp,
                outerPad = CARD_W * 0.62f,
                preferredJogY = preferredJogY
            )
        }

        val railHalfGap = 2.4f * dp
        val consangFallbackBarCountByRow = mutableMapOf<Int, Int>()
        res.consanguineousUnions.forEachIndexed { idx, cu ->
            // Cross-generation or cross-branch Pedigree Collapse pairs with a LinkedReferenceNode are
            // rendered cleanly as textbook horizontal NSGC double solid red bars (══) with ZERO crossing wires!
            if (cu.linkedRefId != null) return@forEachIndexed

            val childPos = posMap[cu.childId] ?: return@forEachIndexed
            val closePos = posMap[cu.closeParentId] ?: return@forEachIndexed
            val farPos = posMap[cu.farParentId] ?: return@forEachIndexed
            val closeNode = res.nodeByPersonId[cu.closeParentId] ?: return@forEachIndexed
            val farNode = res.nodeByPersonId[cu.farParentId] ?: return@forEachIndexed
            val childNode = res.nodeByPersonId[cu.childId] ?: return@forEachIndexed

            val targetY = childTopEntryY(cu.childId, childPos)
            val minParentX = minOf(closePos.x, farPos.x)
            val maxParentX = maxOf(closePos.x, farPos.x)
            val hasNodeBetweenSameRow = cu.isSameGenParents && res.nodes.any { n ->
                n.genRow == closeNode.genRow &&
                    n.person.id != cu.closeParentId &&
                    n.person.id != cu.farParentId &&
                    (posMap[n.person.id]?.x ?: -9999f).let { nx -> nx > minParentX + 4f && nx < maxParentX - 4f }
            }
            val isHorizontalAdjacent = cu.isSameGenParents &&
                !hasNodeBetweenSameRow &&
                (maxParentX - minParentX) <= SLOT_PITCH_X * 1.55f

            if (isHorizontalAdjacent) {
                val barY = (medallionCenterY(closePos.y) + medallionCenterY(farPos.y)) / 2f
                val barMinX = minParentX + MEDALLION_R + 4f * dp
                val barMaxX = maxParentX - MEDALLION_R - 4f * dp
                val midX = (barMinX + barMaxX) / 2f
                val parentCapBottom = maxOf(
                    captionBottomY(cu.closeParentId, closePos.y),
                    captionBottomY(cu.farParentId, farPos.y)
                ) + 8f * dp
                val stepY = ((parentCapBottom + targetY) / 2f).coerceIn(barY + 18f * dp, maxOf(barY + 18f * dp, targetY - 10f * dp))
                val descentPath = if (kotlin.math.abs(midX - childPos.x) < 2f * dp) {
                    buildCleanOrthogonalPath(listOf(midX to (barY + railHalfGap), childPos.x to targetY))
                } else {
                    buildCleanOrthogonalPath(
                        listOf(
                            midX to (barY + railHalfGap),
                            midX to stepY,
                            childPos.x to stepY,
                            childPos.x to targetY
                        )
                    )
                }
                precomputedConsangUnions.add(
                    PrecomputedConsangUnion(
                        childId = cu.childId,
                        closeParentId = cu.closeParentId,
                        farParentId = cu.farParentId,
                        isHorizontalAdjacent = true,
                        farDropPath = Path(),
                        closeDropPath = Path(),
                        barMinX = barMinX,
                        barMaxX = barMaxX,
                        barY = barY,
                        descentPath = descentPath,
                        minX = minOf(barMinX, childPos.x) - 8f * dp,
                        maxX = maxOf(barMaxX, childPos.x) + 8f * dp,
                        minY = barY - 12f * dp,
                        maxY = targetY + 8f * dp,
                        isPedigreeCollapse = cu.isPedigreeCollapse
                    )
                )
            } else {
                val closeStartY = captionBottomY(cu.closeParentId, closePos.y) + 6f * dp
                val farStartY = captionBottomY(cu.farParentId, farPos.y) + 6f * dp
                val rowIdx = childNode.genRow
                val shelfSlot = consangFallbackBarCountByRow.getOrDefault(rowIdx, 0)
                consangFallbackBarCountByRow[rowIdx] = shelfSlot + 1
                val maxInterBottom = if (childNode.genRow > closeNode.genRow + 1) {
                    res.nodes
                        .filter { it.genRow in (closeNode.genRow + 1) until childNode.genRow }
                        .mapNotNull { n -> posMap[n.person.id]?.let { captionBottomY(n.person.id, it.y) } }
                        .maxOrNull()
                } else null
                val safeBaseBarY = TreeGridLayoutEngine.computeSafeCrossGenBusY(
                    startY = closeStartY,
                    endY = targetY,
                    maxIntermediateBottomY = maxInterBottom,
                    topMargin = 12f * dp,
                    bottomMargin = 12f * dp
                )
                val routedBarY = unifiedChannelPlans[rowIdx]?.laneCenterOffsetYByTrackId?.get("consang:$idx")?.let {
                    resolveUnifiedChannelY(rowIdx, "consang:$idx")
                }
                val barY = (routedBarY ?: (safeBaseBarY + shelfSlot * 16f * dp))
                    .coerceIn(closeStartY + 10f * dp, maxOf(closeStartY + 10f * dp, targetY - 10f * dp))

                val routedCloseX = exitPortX["consang:$idx:close"] ?: closePos.x
                val routedFarX = exitPortX["consang:$idx:far"] ?: farPos.x

                val route = if (cu.isSameGenParents) {
                    val crossed = busHorizontalBars.filter { b ->
                        b.y > farStartY + 3f && b.y < (barY - railHalfGap) - 3f &&
                            routedFarX >= b.minX - 2f && routedFarX <= b.maxX + 2f
                    }
                    TreeGridLayoutEngine.CorridorRouteResult(
                        corridorX = routedFarX,
                        jogY = farStartY + 14f * dp,
                        crossedHorizontalBars = crossed
                    )
                } else {
                    pickClearCorridor(
                        farX = routedFarX,
                        farStartY = farStartY,
                        targetX = childPos.x,
                        barY = barY - railHalfGap,
                        fromRow = farNode.genRow,
                        toRow = childNode.genRow,
                        preferredJogY = farStartY + 14f * dp + shelfSlot * 8f * dp
                    )
                }
                val corridorX = route.corridorX
                val jogY = route.jogY
                val hasSoloStemAtFar = busVerticalStems.any { s ->
                    kotlin.math.abs(s.x - routedFarX) < 4f * dp && s.minY <= farStartY + 20f * dp && s.maxY >= farStartY - 4f * dp
                }
                val farOriginX = if (hasSoloStemAtFar && kotlin.math.abs(corridorX - routedFarX) >= 4f * dp) {
                    if (corridorX < routedFarX) routedFarX - 10f * dp else routedFarX + 10f * dp
                } else {
                    routedFarX
                }
                val farDropPts = if (kotlin.math.abs(corridorX - farOriginX) < 2f * dp) {
                    listOf(farOriginX to farStartY, farOriginX to (barY - railHalfGap))
                } else {
                    listOf(
                        farOriginX to farStartY,
                        farOriginX to jogY,
                        corridorX to jogY,
                        corridorX to (barY - railHalfGap)
                    )
                }
                val farDropPath = buildCleanOrthogonalPath(farDropPts)
                val closeDropPath = buildCleanOrthogonalPath(
                    listOf(routedCloseX to closeStartY, routedCloseX to (barY - railHalfGap))
                )
                val barMinX = minOf(corridorX, routedCloseX, childPos.x)
                val barMaxX = maxOf(corridorX, routedCloseX, childPos.x)
                val descentPath = buildCleanOrthogonalPath(
                    listOf(childPos.x to (barY + railHalfGap), childPos.x to targetY)
                )
                val consangOwner = "consang:$idx"
                val consangExcl = setOf(cu.closeParentId, cu.farParentId, cu.childId)
                TreeOrthogonalLineRouter.extractSegmentsFromPolyline(consangOwner, consangOwner, farDropPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = consangExcl)
                allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(consangOwner, consangOwner, routedCloseX, closeStartY, barY - railHalfGap, excludeObstacleIds = consangExcl))
                allBioHSegments.add(TreeOrthogonalLineRouter.HSegment(consangOwner, consangOwner, barMinX, barMaxX, barY, excludeObstacleIds = consangExcl))
                allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(consangOwner, consangOwner, childPos.x, barY + railHalfGap, targetY, excludeObstacleIds = consangExcl))
                // Feed routed vertical shaft & horizontal bar into live obstacle registry
                busVerticalStems.add(TreeGridLayoutEngine.VerticalStemObstacle(corridorX, minOf(farStartY, barY), maxOf(farStartY, barY)))
                busHorizontalBars.add(TreeGridLayoutEngine.HorizontalBarObstacle(barMinX, barMaxX, barY))
                val farPersonObj = byCanonId[cu.farParentId.trim().lowercase()] ?: farNode.person
                val originTagLabel = if (cu.useDirectLongSpanCorridor && !cu.isSameGenParents) {
                    "${farPersonObj.firstName.ifBlank { "Parent" }} (Gen ${farNode.genRow + 1}) ↓"
                } else null
                val originTagY = ((jogY + barY) / 2f).coerceIn(jogY + 18f * dp, maxOf(jogY + 18f * dp, barY - 18f * dp))
                precomputedConsangUnions.add(
                    PrecomputedConsangUnion(
                        childId = cu.childId,
                        closeParentId = cu.closeParentId,
                        farParentId = cu.farParentId,
                        isHorizontalAdjacent = false,
                        farDropPath = farDropPath,
                        closeDropPath = closeDropPath,
                        barMinX = barMinX,
                        barMaxX = barMaxX,
                        barY = barY,
                        descentPath = descentPath,
                        minX = minOf(farPos.x, corridorX, closePos.x, childPos.x) - 12f * dp,
                        maxX = maxOf(farPos.x, corridorX, closePos.x, childPos.x) + 12f * dp,
                        minY = minOf(farStartY, closeStartY, barY) - 12f * dp,
                        maxY = maxOf(targetY, barY) + 12f * dp,
                        overpassCrossings = route.crossedHorizontalBars.map { corridorX to it.y },
                        originTagLabel = originTagLabel,
                        originTagX = corridorX,
                        originTagY = originTagY,
                        isPedigreeCollapse = cu.isPedigreeCollapse
                    )
                )
            }
        }

        // Secondary solid biological lines (ONLY for rare fallback edges not upgraded to a Linked Reference Card)
        res.secondaryBioParentEdges
            .filter { it.childId.trim().lowercase() !in consangChildCanons && it.linkedRefId == null }
            .forEachIndexed { idx, edge ->
                val pPos = posMap[edge.parentId] ?: return@forEachIndexed
                val cPos = posMap[edge.childId] ?: return@forEachIndexed
                val pNode = res.nodeByPersonId[edge.parentId] ?: return@forEachIndexed
                val cNode = res.nodeByPersonId[edge.childId] ?: return@forEachIndexed
                val pStartY = captionBottomY(edge.parentId, pPos.y) + 6f * dp
                val targetY = childTopEntryY(edge.childId, cPos)
                val maxInterBottom = if (cNode.genRow > pNode.genRow + 1) {
                    res.nodes
                        .filter { it.genRow in (pNode.genRow + 1) until cNode.genRow }
                        .mapNotNull { n -> posMap[n.person.id]?.let { captionBottomY(n.person.id, it.y) } }
                        .maxOrNull()
                } else null
                val safeBaseBusY = TreeGridLayoutEngine.computeSafeCrossGenBusY(
                    startY = pStartY,
                    endY = targetY,
                    maxIntermediateBottomY = maxInterBottom,
                    topMargin = 12f * dp,
                    bottomMargin = 12f * dp
                )
                val busY = (safeBaseBusY + (idx % 3) * 14f * dp)
                    .coerceIn(pStartY + 12f * dp, maxOf(pStartY + 12f * dp, targetY - 12f * dp))
                val route = pickClearCorridor(
                    farX = pPos.x,
                    farStartY = pStartY,
                    targetX = cPos.x,
                    barY = busY,
                    fromRow = pNode.genRow,
                    toRow = cNode.genRow,
                    preferredJogY = pStartY + 14f * dp
                )
                val corridorX = route.corridorX
                val jogY = route.jogY
                val pts = if (kotlin.math.abs(corridorX - pPos.x) < 2f * dp) {
                    listOf(pPos.x to pStartY, pPos.x to busY, cPos.x to busY, cPos.x to targetY)
                } else {
                    listOf(pPos.x to pStartY, pPos.x to jogY, corridorX to jogY, corridorX to busY, cPos.x to busY, cPos.x to targetY)
                }
                val secOwner = "secBio:$idx"
                val secExcl = setOf(edge.parentId, edge.childId)
                TreeOrthogonalLineRouter.extractSegmentsFromPolyline(secOwner, secOwner, pts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = secExcl)
                busVerticalStems.add(TreeGridLayoutEngine.VerticalStemObstacle(corridorX, minOf(pStartY, busY), maxOf(pStartY, busY)))
                busHorizontalBars.add(TreeGridLayoutEngine.HorizontalBarObstacle(minOf(corridorX, cPos.x), maxOf(corridorX, cPos.x), busY))
                precomputedSecondaryBioConnectors.add(
                    PrecomputedSecondaryBioConnector(
                        parentId = edge.parentId,
                        childId = edge.childId,
                        isProhibitedUnmarried = edge.isProhibitedUnmarried,
                        path = buildCleanOrthogonalPath(pts),
                        minX = minOf(pPos.x, corridorX, cPos.x) - 10f * dp,
                        maxX = maxOf(pPos.x, corridorX, cPos.x) + 10f * dp,
                        minY = minOf(pStartY, targetY) - 10f * dp,
                        maxY = maxOf(pStartY, targetY) + 10f * dp,
                        overpassCrossings = route.crossedHorizontalBars.map { corridorX to it.y }
                    )
                )
            }

        // 1b-ref. Zero-Crossing Linked Reference Cards (Ancestry / Family Echo / NSGC Clinical Pedigree Standard)
        val deferredLinkedRefHitAreas = mutableListOf<HitArea>()
        res.linkedReferenceNodes.forEach { spec ->
            val originPerson = byCanonId[spec.originPersonId.trim().lowercase()]
                ?: res.nodeByPersonId[spec.originPersonId]?.person
                ?: return@forEach
            val anchorPos = posMap[spec.anchorParentId] ?: return@forEach
            val refX = MARGIN + RULER_GUTTER_W + spec.colSlot * SLOT_PITCH_X
            val refY = anchorPos.y
            val anchorAy = medallionCenterY(anchorPos.y)
            val refAy = medallionCenterY(refY)
            val minPX = minOf(anchorPos.x, refX)
            val maxPX = maxOf(anchorPos.x, refX)
            val barMinX = minPX + MEDALLION_R + 4f * dp
            val barMaxX = maxPX - MEDALLION_R - 4f * dp
            val midX = (anchorPos.x + refX) / 2f
            val midY = (anchorAy + refAy) / 2f

            val childPts = if (spec.isFolded) emptyList() else spec.childIds.mapNotNull { cid -> posMap[cid]?.let { cid to it } }.sortedBy { it.second.x }
            if (childPts.isEmpty() && !spec.isPartnerMarriageRef) return@forEach
            val maxChildTop = childPts.maxOfOrNull { (cid, cp) -> childTopEntryY(cid, cp) } ?: refY

            // For dense-tree Partner Reference couples (`[Son 2 ♥ Wife 2 (↗ G1)]` / `[You — Partner 4 (↗ G1)]`),
            // anchor their `+N` / `−` fold bubble cleanly right under the midpoint badge identically to normal couples!
            if (spec.isPartnerMarriageRef && !spec.unionKey.isNullOrBlank() && !isExportMode &&
                (spec.isFolded || childPts.isNotEmpty())
            ) {
                val fLabel = if (spec.isFolded) "+${spec.hiddenDescendantCount}" else "−"
                val fw = maxOf(22f * dp, pFoldBubbleText.measureText(fLabel) + 12f * dp)
                val fh = 18f * dp
                val fCy = midY + 25f * dp
                precomputedFoldBubbles.add(
                    PrecomputedFoldBubble(
                        unionKey = spec.unionKey,
                        label = fLabel,
                        cx = midX,
                        cy = fCy,
                        w = fw,
                        h = fh,
                        isFolded = spec.isFolded
                    )
                )
                deferredFoldHitAreas.add(HitArea(midX, fCy, 14f * dp, "fold:${spec.unionKey}", w = fw + 10f * dp, h = fh + 10f * dp))
            }

            val isMarriedPartnerRef = spec.isPartnerMarriageRef && spec.partnerMarriageStatus != "UNMARRIED"
            if (spec.isConsanguineous || isMarriedPartnerRef) {
                val descentPath = Path()
                val lrefOwnerKey = if (spec.isConsanguineous) "consang:lref:${spec.refId}" else "lrefMarry:${spec.refId}"
                val lrefConsExcl = setOf(spec.anchorParentId, spec.refId) + spec.childIds
                val stemStartY = if (isMarriedPartnerRef) midY + 9f * dp else midY + railHalfGap
                if (childPts.size == 1) {
                    val (cid, cp) = childPts.first()
                    val ty = childTopEntryY(cid, cp)
                    if (kotlin.math.abs(midX - cp.x) < 2.5f * dp) {
                        descentPath.moveTo(midX, stemStartY)
                        descentPath.lineTo(cp.x, ty)
                        allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(lrefOwnerKey, lrefOwnerKey, midX, stemStartY, ty, excludeObstacleIds = lrefConsExcl))
                    } else {
                        val stepY = resolveUnifiedChannelY(spec.genRow + 1, "lrefConsang:${spec.refId}")
                        val cPts = listOf(midX to stemStartY, midX to stepY, cp.x to stepY, cp.x to ty)
                        descentPath.addPath(buildCleanOrthogonalPath(cPts, cornerR = 0f))
                        TreeOrthogonalLineRouter.extractSegmentsFromPolyline(lrefOwnerKey, lrefOwnerKey, cPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = lrefConsExcl)
                    }
                } else if (childPts.size >= 2) {
                    val sibBusY = resolveUnifiedChannelY(spec.genRow + 1, "lrefConsang:${spec.refId}")
                    val busL = minOf(midX, childPts.first().second.x)
                    val busR = maxOf(midX, childPts.last().second.x)
                    descentPath.moveTo(midX, stemStartY)
                    descentPath.lineTo(midX, sibBusY)
                    descentPath.moveTo(busL, sibBusY)
                    descentPath.lineTo(busR, sibBusY)
                    allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(lrefOwnerKey, lrefOwnerKey, midX, stemStartY, sibBusY, excludeObstacleIds = lrefConsExcl))
                    allBioHSegments.add(TreeOrthogonalLineRouter.HSegment(lrefOwnerKey, lrefOwnerKey, busL, busR, sibBusY, excludeObstacleIds = lrefConsExcl))
                    childPts.forEach { (cid, cp) ->
                        val cTy = childTopEntryY(cid, cp)
                        descentPath.moveTo(cp.x, sibBusY)
                        descentPath.lineTo(cp.x, cTy)
                        allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(lrefOwnerKey, lrefOwnerKey, cp.x, sibBusY, cTy, excludeObstacleIds = lrefConsExcl))
                    }
                }
                val allXs = childPts.map { it.second.x } + listOf(anchorPos.x, refX)
                precomputedLinkedRefs.add(
                    PrecomputedLinkedReference(
                        spec = spec,
                        originPerson = originPerson,
                        cx = refX,
                        cy = refY,
                        anchorX = anchorPos.x,
                        anchorY = anchorPos.y,
                        barMinX = barMinX,
                        barMaxX = barMaxX,
                        barY = midY,
                        descentPath = descentPath,
                        anchorDropPath = Path(),
                        refDropPath = Path(),
                        childBusPath = null,
                        chipCx = midX,
                        chipCy = midY,
                        chipW = 0f,
                        chipH = 0f,
                        joinX = midX,
                        joinY = midY,
                        minX = (allXs.minOrNull() ?: refX) - CARD_W * 0.6f,
                        maxX = (allXs.maxOrNull() ?: refX) + CARD_W * 0.6f,
                        minY = minOf(refY, anchorPos.y) - CARD_H * 0.7f,
                        maxY = maxOf(maxChildTop, refY) + CARD_H * 0.6f
                    )
                )
            } else {
                // Non-consanguineous unmarried co-parent pair (or folded/childless unmarried Partner Ref):
                val chipW = maxOf(62f * dp, pUnmarriedChipText.measureText("Unmarried") + 16f * dp)
                val chipH = 17f * dp
                val anchorStemX = exitPortX["lref:${spec.refId}"] ?: anchorPos.x
                val refStartY = captionBottomY(spec.originPersonId, refY) + 2.0f * dp
                val joinY = if (childPts.isNotEmpty()) resolveUnifiedChannelY(spec.genRow + 1, "lref:${spec.refId}") else midY

                val lrefOwner = "lref:${spec.refId}"
                val lrefExcl = setOf(spec.anchorParentId, spec.refId) + spec.childIds
                val anchorDrop: Path
                val refDrop: Path
                val childBus: Path?
                val joinX: Float
                if (childPts.isEmpty()) {
                    joinX = midX
                    anchorDrop = Path()
                    refDrop = Path()
                    childBus = null
                } else if (childPts.size == 1) {
                    val (cid, cp) = childPts.first()
                    val ty = childTopEntryY(cid, cp)
                    joinX = cp.x
                    val alignedRefX = TreeOrthogonalLineRouter.alignStraightOrKeep(refX, joinX, dp)
                    val alignedAnchorX = TreeOrthogonalLineRouter.alignStraightOrKeep(
                        sourceX = anchorStemX,
                        targetX = joinX,
                        dp = dp,
                        otherPortsOnNode = otherPortsOnParent(spec.anchorParentId, "lref:${spec.refId}")
                    )
                    val anchorPts = prependParentCenterTBracket(
                        parentId = spec.anchorParentId,
                        parentPos = anchorPos,
                        myPortId = "lref:${spec.refId}",
                        stemX = alignedAnchorX,
                        restOfDrop = listOf(alignedAnchorX to joinY, joinX to joinY, joinX to ty)
                    )
                    val refPts = if (kotlin.math.abs(alignedRefX - joinX) < 0.5f) {
                        listOf(joinX to refStartY, joinX to ty)
                    } else {
                        listOf(alignedRefX to refStartY, alignedRefX to joinY, joinX to joinY, joinX to ty)
                    }
                    anchorDrop = buildCleanOrthogonalPath(anchorPts, cornerR = 0f)
                    refDrop = buildCleanOrthogonalPath(refPts, cornerR = 0f)
                    childBus = null
                    TreeOrthogonalLineRouter.extractSegmentsFromPolyline(lrefOwner, lrefOwner, anchorPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = lrefExcl)
                    TreeOrthogonalLineRouter.extractSegmentsFromPolyline(lrefOwner, lrefOwner, refPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = lrefExcl)
                } else {
                    val snappedKidX = childPts.firstOrNull { kotlin.math.abs(it.second.x - midX) <= TreeOrthogonalLineRouter.AXIS_SNAP_THRESHOLD_DP * dp }?.second?.x
                    joinX = snappedKidX ?: midX
                    val sibBusY = resolveUnifiedChannelY(spec.genRow + 1, "lrefSib:${spec.refId}")
                    val anchorPts = prependParentCenterTBracket(
                        parentId = spec.anchorParentId,
                        parentPos = anchorPos,
                        myPortId = "lref:${spec.refId}",
                        stemX = anchorStemX,
                        restOfDrop = listOf(anchorStemX to joinY, joinX to joinY)
                    )
                    val refPts = listOf(refX to refStartY, refX to joinY, joinX to joinY)
                    anchorDrop = buildCleanOrthogonalPath(anchorPts, cornerR = 0f)
                    refDrop = buildCleanOrthogonalPath(refPts, cornerR = 0f)
                    val bp = Path()
                    val busL = minOf(joinX, childPts.first().second.x)
                    val busR = maxOf(joinX, childPts.last().second.x)
                    bp.moveTo(joinX, joinY)
                    bp.lineTo(joinX, sibBusY)
                    bp.moveTo(busL, sibBusY)
                    bp.lineTo(busR, sibBusY)
                    childPts.forEach { (cid, cp) ->
                        val cTy = childTopEntryY(cid, cp)
                        bp.moveTo(cp.x, sibBusY)
                        bp.lineTo(cp.x, cTy)
                        allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(lrefOwner, lrefOwner, cp.x, sibBusY, cTy, excludeObstacleIds = lrefExcl))
                    }
                    childBus = bp
                    TreeOrthogonalLineRouter.extractSegmentsFromPolyline(lrefOwner, lrefOwner, anchorPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = lrefExcl)
                    TreeOrthogonalLineRouter.extractSegmentsFromPolyline(lrefOwner, lrefOwner, refPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = lrefExcl)
                    allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(lrefOwner, lrefOwner, joinX, joinY, sibBusY, excludeObstacleIds = lrefExcl))
                    allBioHSegments.add(TreeOrthogonalLineRouter.HSegment(lrefOwner, lrefOwner, busL, busR, sibBusY, excludeObstacleIds = lrefExcl))
                }
                val allXs = childPts.map { it.second.x } + listOf(anchorPos.x, refX)
                precomputedLinkedRefs.add(
                    PrecomputedLinkedReference(
                        spec = spec,
                        originPerson = originPerson,
                        cx = refX,
                        cy = refY,
                        anchorX = anchorPos.x,
                        anchorY = anchorPos.y,
                        barMinX = barMinX,
                        barMaxX = barMaxX,
                        barY = midY,
                        descentPath = Path(),
                        anchorDropPath = anchorDrop,
                        refDropPath = refDrop,
                        childBusPath = childBus,
                        chipCx = midX,
                        chipCy = midY,
                        chipW = chipW,
                        chipH = chipH,
                        joinX = joinX,
                        joinY = joinY,
                        minX = (allXs.minOrNull() ?: refX) - CARD_W * 0.6f,
                        maxX = (allXs.maxOrNull() ?: refX) + CARD_W * 0.6f,
                        minY = minOf(refY, anchorPos.y) - CARD_H * 0.7f,
                        maxY = maxOf(maxChildTop, refY) + CARD_H * 0.6f
                    )
                )
            }
            deferredLinkedRefHitAreas.add(
                HitArea(refX, refY, MEDALLION_R + 14f * dp, "linkedRef:${spec.originPersonId}", w = CARD_W, h = CARD_H + 16f * dp)
            )
        }
        // Also register clickable "● Linked (N)" pill hit areas above primary origin cards in Gen 1..N!
        res.linkedRefCountByOriginId.forEach { (originId, count) ->
            if (count <= 0) return@forEach
            val pos = posMap[originId] ?: return@forEach
            val cached = cardDisplayCache[originId]
            val hasKinPill = showKinshipLabels && !cached?.shortKinshipLabel.isNullOrEmpty()
            val avatarCy = medallionCenterY(pos.y)
            val pillCy = if (hasKinPill) avatarCy - MEDALLION_R - 31f * dp else avatarCy - MEDALLION_R - 14f * dp
            val label = if (count == 1) "● Linked" else "● Linked ($count)"
            val pw = maxOf(50f * dp, pLinkedRefBadgeTxt.measureText(label) + 14f * dp)
            deferredLinkedRefHitAreas.add(
                HitArea(pos.x, pillCy, 14f * dp, "linkedOrigin:$originId", w = pw + 10f * dp, h = 20f * dp)
            )
        }

        // 1c. Unmarried Co-Parent Unions (BOTH bio parents visible, NO ♥ heart, ALWAYS shows "Unmarried" chip +
        // dedicated "+N"/"−" fold bubble under "Unmarried", sorted personal-space ports, and formal 90° lanes!)
        res.unmarriedCoParentUnions.forEach { uu ->
            val lPos = posMap[uu.leftParentId] ?: return@forEach
            val rPos = posMap[uu.rightParentId] ?: return@forEach
            val fPos = posMap[uu.fatherId] ?: lPos
            val mPos = posMap[uu.motherId] ?: rPos

            val lAy = medallionCenterY(lPos.y)
            val rAy = medallionCenterY(rPos.y)
            val chipCx = (lPos.x + rPos.x) / 2f
            val chipCy = (lAy + rAy) / 2f
            val chipW = maxOf(62f * dp, pUnmarriedChipText.measureText("Unmarried") + 16f * dp)
            val chipH = 17f * dp

            // Dedicated fold bubble ("+2" / "−") cleanly centered under the "Unmarried" chip (completely separate from solo kids!)
            if (uu.hasChildren && !isExportMode) {
                val fLabel = if (uu.isFolded) "+${uu.hiddenDescendantCount}" else "−"
                val fw = maxOf(22f * dp, pFoldBubbleText.measureText(fLabel) + 12f * dp)
                val fh = 18f * dp
                val fCy = chipCy + 23f * dp
                precomputedFoldBubbles.add(
                    PrecomputedFoldBubble(
                        unionKey = uu.unionKey,
                        label = fLabel,
                        cx = chipCx,
                        cy = fCy,
                        w = fw,
                        h = fh,
                        isFolded = uu.isFolded
                    )
                )
                deferredFoldHitAreas.add(HitArea(chipCx, fCy, 14f * dp, "fold:${uu.unionKey}", w = fw + 10f * dp, h = fh + 10f * dp))
            }

            val barMinX = minOf(lPos.x, rPos.x) + MEDALLION_R + 4f * dp
            val barMaxX = maxOf(lPos.x, rPos.x) - MEDALLION_R - 4f * dp
            val childPts = if (uu.isFolded) emptyList() else uu.childIds.mapNotNull { cid -> posMap[cid]?.let { cid to it } }
            if (uu.isFolded || childPts.isEmpty()) {
                precomputedUnmarriedUnions.add(
                    PrecomputedUnmarriedUnion(
                        pairKey = uu.pairKey,
                        fatherId = uu.fatherId,
                        motherId = uu.motherId,
                        childIds = emptyList(),
                        chipCx = chipCx,
                        chipCy = chipCy,
                        chipW = if (uu.isProhibitedConsanguineous) 20f * dp else chipW,
                        chipH = if (uu.isProhibitedConsanguineous) 20f * dp else chipH,
                        fatherPath = Path(),
                        motherPath = Path(),
                        childBusPath = null,
                        joinX = chipCx,
                        joinY = chipCy,
                        minX = minOf(lPos.x, rPos.x) - 16f * dp,
                        maxX = maxOf(lPos.x, rPos.x) + 16f * dp,
                        minY = chipCy - chipH - 8f * dp,
                        maxY = chipCy + 40f * dp,
                        isFolded = true,
                        isProhibitedConsanguineous = uu.isProhibitedConsanguineous,
                        isPedigreeCollapse = uu.isPedigreeCollapse,
                        barMinX = barMinX,
                        barMaxX = barMaxX
                    )
                )
                return@forEach
            }

            if (uu.isProhibitedConsanguineous) {
                // Adaptive Direction D NSGC Double Parallel Solid Red Bar (══(!)══) dropping cleanly from midpoint!
                val stemStartY = chipCy + 9.5f * dp
                val consOwner = "consang:unm:${uu.pairKey}"
                val consExcl = setOf(uu.fatherId, uu.motherId, "chip:unm:${uu.pairKey}") + uu.childIds
                val sortedKids = childPts.sortedBy { it.second.x }
                val descentPath = Path()
                var busMinX = chipCx
                var busMaxX = chipCx
                val maxTargetY = sortedKids.maxOf { (cid, cp) -> childTopEntryY(cid, cp) }
                if (sortedKids.size == 1) {
                    val (cid, cp) = sortedKids.first()
                    val ty = childTopEntryY(cid, cp)
                    if (kotlin.math.abs(chipCx - cp.x) < 2.5f * dp) {
                        descentPath.moveTo(chipCx, stemStartY)
                        descentPath.lineTo(cp.x, ty)
                        allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(consOwner, consOwner, chipCx, stemStartY, ty, excludeObstacleIds = consExcl))
                    } else {
                        val stepY = resolveUnifiedChannelY(uu.parentGenRow + 1, "unm:${uu.pairKey}")
                        val cPts = listOf(chipCx to stemStartY, chipCx to stepY, cp.x to stepY, cp.x to ty)
                        descentPath.addPath(buildCleanOrthogonalPath(cPts, cornerR = 0f))
                        TreeOrthogonalLineRouter.extractSegmentsFromPolyline(consOwner, consOwner, cPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = consExcl)
                        busMinX = minOf(chipCx, cp.x)
                        busMaxX = maxOf(chipCx, cp.x)
                    }
                } else {
                    val sibBusY = resolveUnifiedChannelY(uu.parentGenRow + 1, "unm:${uu.pairKey}")
                    busMinX = minOf(chipCx, sortedKids.first().second.x)
                    busMaxX = maxOf(chipCx, sortedKids.last().second.x)
                    descentPath.moveTo(chipCx, stemStartY)
                    descentPath.lineTo(chipCx, sibBusY)
                    descentPath.moveTo(busMinX, sibBusY)
                    descentPath.lineTo(busMaxX, sibBusY)
                    allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(consOwner, consOwner, chipCx, stemStartY, sibBusY, excludeObstacleIds = consExcl))
                    allBioHSegments.add(TreeOrthogonalLineRouter.HSegment(consOwner, consOwner, busMinX, busMaxX, sibBusY, excludeObstacleIds = consExcl))
                    sortedKids.forEach { (cid, cp) ->
                        val cTy = childTopEntryY(cid, cp)
                        descentPath.moveTo(cp.x, sibBusY)
                        descentPath.lineTo(cp.x, cTy)
                        allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(consOwner, consOwner, cp.x, sibBusY, cTy, excludeObstacleIds = consExcl))
                    }
                }
                precomputedUnmarriedUnions.add(
                    PrecomputedUnmarriedUnion(
                        pairKey = uu.pairKey,
                        fatherId = uu.fatherId,
                        motherId = uu.motherId,
                        childIds = uu.childIds,
                        chipCx = chipCx,
                        chipCy = chipCy,
                        chipW = 20f * dp,
                        chipH = 20f * dp,
                        fatherPath = descentPath,
                        motherPath = Path(),
                        childBusPath = null,
                        joinX = chipCx,
                        joinY = chipCy,
                        minX = minOf(lPos.x, rPos.x, busMinX) - 16f * dp,
                        maxX = maxOf(lPos.x, rPos.x, busMaxX) + 16f * dp,
                        minY = chipCy - 16f * dp,
                        maxY = maxTargetY + 10f * dp,
                        isFolded = false,
                        isProhibitedConsanguineous = true,
                        isPedigreeCollapse = uu.isPedigreeCollapse,
                        barMinX = barMinX,
                        barMaxX = barMaxX
                    )
                )
                return@forEach
            }

            // Sorted personal-space exit ports + Direction A Center-Anchored T-Brackets
            // (NEVER cross other stems, NEVER slice through rendered solo "−" bubbles, ZERO floating disconnected sticks!)
            val fStemX = exitPortX["unm:${uu.pairKey}:f"] ?: fPos.x
            val mStemX = exitPortX["unm:${uu.pairKey}:m"] ?: mPos.x

            val fStartY = captionBottomY(uu.fatherId, fPos.y) + 2.0f * dp
            val mStartY = captionBottomY(uu.motherId, mPos.y) + 2.0f * dp
            val joinY = resolveUnifiedChannelY(uu.parentGenRow + 1, "unm:${uu.pairKey}")
            val unmOwner = "unm:${uu.pairKey}"
            val unmExcl = setOf(uu.fatherId, uu.motherId) + uu.childIds

            if (childPts.size == 1) {
                val (onlyCid, onlyPos) = childPts.first()
                val targetY = childTopEntryY(onlyCid, onlyPos)
                val joinX = onlyPos.x
                val fPts = prependParentCenterTBracket(
                    parentId = uu.fatherId,
                    parentPos = fPos,
                    myPortId = "unm:${uu.pairKey}:f",
                    stemX = fStemX,
                    restOfDrop = listOf(fStemX to joinY, joinX to joinY, joinX to targetY)
                )
                val mPts = prependParentCenterTBracket(
                    parentId = uu.motherId,
                    parentPos = mPos,
                    myPortId = "unm:${uu.pairKey}:m",
                    stemX = mStemX,
                    restOfDrop = listOf(mStemX to joinY, joinX to joinY, joinX to targetY)
                )
                val fPath = buildCleanOrthogonalPath(fPts, cornerR = 0f)
                val mPath = buildCleanOrthogonalPath(mPts, cornerR = 0f)
                TreeOrthogonalLineRouter.extractSegmentsFromPolyline(unmOwner, unmOwner, fPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = unmExcl)
                TreeOrthogonalLineRouter.extractSegmentsFromPolyline(unmOwner, unmOwner, mPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = unmExcl)
                precomputedUnmarriedUnions.add(
                    PrecomputedUnmarriedUnion(
                        pairKey = uu.pairKey,
                        fatherId = uu.fatherId,
                        motherId = uu.motherId,
                        childIds = uu.childIds,
                        chipCx = chipCx,
                        chipCy = chipCy,
                        chipW = chipW,
                        chipH = chipH,
                        fatherPath = fPath,
                        motherPath = mPath,
                        childBusPath = null,
                        joinX = joinX,
                        joinY = joinY,
                        minX = minOf(fPos.x, mPos.x, fStemX, mStemX, joinX) - 16f * dp,
                        maxX = maxOf(fPos.x, mPos.x, fStemX, mStemX, joinX) + 16f * dp,
                        minY = minOf(chipCy - chipH, fStartY, mStartY) - 10f * dp,
                        maxY = targetY + 10f * dp,
                        isFolded = false
                    )
                )
            } else {
                val sortedKids = childPts.sortedBy { it.second.x }
                val snappedKidX = sortedKids.firstOrNull { kotlin.math.abs(it.second.x - chipCx) <= TreeOrthogonalLineRouter.AXIS_SNAP_THRESHOLD_DP * dp }?.second?.x
                val joinX = snappedKidX ?: chipCx
                val sibBusY = resolveUnifiedChannelY(uu.parentGenRow + 1, "unmSib:${uu.pairKey}")
                val fPts = prependParentCenterTBracket(
                    parentId = uu.fatherId,
                    parentPos = fPos,
                    myPortId = "unm:${uu.pairKey}:f",
                    stemX = fStemX,
                    restOfDrop = listOf(fStemX to joinY, joinX to joinY)
                )
                val mPts = prependParentCenterTBracket(
                    parentId = uu.motherId,
                    parentPos = mPos,
                    myPortId = "unm:${uu.pairKey}:m",
                    stemX = mStemX,
                    restOfDrop = listOf(mStemX to joinY, joinX to joinY)
                )
                val fPath = buildCleanOrthogonalPath(fPts, cornerR = 0f)
                val mPath = buildCleanOrthogonalPath(mPts, cornerR = 0f)
                val busPath = Path()
                val busMinX = minOf(joinX, sortedKids.first().second.x)
                val busMaxX = maxOf(joinX, sortedKids.last().second.x)
                busPath.moveTo(joinX, joinY)
                busPath.lineTo(joinX, sibBusY)
                busPath.moveTo(busMinX, sibBusY)
                busPath.lineTo(busMaxX, sibBusY)
                sortedKids.forEach { (cid, cp) ->
                    val cTy = childTopEntryY(cid, cp)
                    busPath.moveTo(cp.x, sibBusY)
                    busPath.lineTo(cp.x, cTy)
                    allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(unmOwner, unmOwner, cp.x, sibBusY, cTy, excludeObstacleIds = unmExcl))
                }
                TreeOrthogonalLineRouter.extractSegmentsFromPolyline(unmOwner, unmOwner, fPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = unmExcl)
                TreeOrthogonalLineRouter.extractSegmentsFromPolyline(unmOwner, unmOwner, mPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments, excludeObs = unmExcl)
                allBioVSegments.add(TreeOrthogonalLineRouter.VSegment(unmOwner, unmOwner, joinX, joinY, sibBusY, excludeObstacleIds = unmExcl))
                allBioHSegments.add(TreeOrthogonalLineRouter.HSegment(unmOwner, unmOwner, busMinX, busMaxX, sibBusY, excludeObstacleIds = unmExcl))
                val maxTargetY = sortedKids.maxOf { (cid, cp) -> childTopEntryY(cid, cp) }
                precomputedUnmarriedUnions.add(
                    PrecomputedUnmarriedUnion(
                        pairKey = uu.pairKey,
                        fatherId = uu.fatherId,
                        motherId = uu.motherId,
                        childIds = uu.childIds,
                        chipCx = chipCx,
                        chipCy = chipCy,
                        chipW = chipW,
                        chipH = chipH,
                        fatherPath = fPath,
                        motherPath = mPath,
                        childBusPath = busPath,
                        joinX = joinX,
                        joinY = joinY,
                        minX = minOf(fPos.x, mPos.x, fStemX, mStemX, busMinX) - 16f * dp,
                        maxX = maxOf(fPos.x, mPos.x, fStemX, mStemX, busMaxX) + 16f * dp,
                        minY = minOf(chipCy - chipH, fStartY, mStartY) - 10f * dp,
                        maxY = maxTargetY + 10f * dp,
                        isFolded = false
                    )
                )
            }
        }

        // (1d. Unified Smart 3-Highway Adoptive Routing + Complete Overpass Cutouts + Stage-6 Audit run after Step 5
        //  so ALL 7 connector families and EVERY standalone pill/chip obstacle are registered!)

        // Precompute Row-Aware 2-Box Venn Overlap clan polygon paths once (zero allocation inside onDraw!)
        val hasBothOpenClans = res.clanBoxes.any { it.attachSide == TreeGridLayoutEngine.WingSide.LEFT } &&
            res.clanBoxes.any { it.attachSide == TreeGridLayoutEngine.WingSide.RIGHT }
        val pagCtrlByKeyPrecomp = res.clanPaginationControls.associateBy { it.clanKey }
        res.clanBoxes.forEach { box ->
            val ctrl = pagCtrlByKeyPrecomp[box.clanKey]
            val headerText = if (ctrl != null && ctrl.totalMemberCount > ctrl.shownMemberCount) {
                "${box.label.uppercase()} (${ctrl.shownMemberCount}/${ctrl.totalMemberCount})"
            } else {
                box.label.uppercase()
            }
            precomputedClanBoxes.add(buildClanBoxDrawable(box, hasBothOpenClans, res, headerText))
        }

        // 2. Inline Upward Clan Action Buttons (Direction 1: solid Copper/Teal "Open Surname Tree (N) ▸" with crisp
        //    vector tree icon + zero-overlap dual-folded elbow offset; Unfolded: "− Fold" + ↑ Open Grandparents + Siblings!)
        val clanBoxByKey = res.clanBoxes.associateBy { it.clanKey }
        val foldButtonLeftByClanKey = mutableMapOf<String, Pair<Float, Float>>() // clanKey -> (leftX, cy)
        val deferredClanHitAreas = mutableListOf<HitArea>()

        // Detect married OR unmarried bridge pairs where BOTH partners have folded clan pills simultaneously
        // -> cleanly offset Left/Right of midX with crisp 90-degree dashed elbows so pills never collide over ♥!
        val dualFoldedMidByPersonId = mutableMapOf<String, Pair<Float, Boolean>>() // personId -> (midX, isLeft)
        res.unions.forEach { u ->
            if (u.leftPersonId == u.rightPersonId) return@forEach
            val lPill = res.nodeByPersonId[u.leftPersonId]?.clanPill
            val rPill = res.nodeByPersonId[u.rightPersonId]?.clanPill
            if (lPill != null && !lPill.isUnfolded && rPill != null && !rPill.isUnfolded) {
                val lPos = posMap[u.leftPersonId]
                val rPos = posMap[u.rightPersonId]
                if (lPos != null && rPos != null) {
                    val midX = (lPos.x + rPos.x) / 2f
                    dualFoldedMidByPersonId[u.leftPersonId] = midX to true
                    dualFoldedMidByPersonId[u.rightPersonId] = midX to false
                }
            }
        }
        res.unmarriedCoParentUnions.forEach { uu ->
            val lPill = res.nodeByPersonId[uu.leftParentId]?.clanPill
            val rPill = res.nodeByPersonId[uu.rightParentId]?.clanPill
            if (lPill != null && !lPill.isUnfolded && rPill != null && !rPill.isUnfolded) {
                val lPos = posMap[uu.leftParentId]
                val rPos = posMap[uu.rightParentId]
                if (lPos != null && rPos != null) {
                    val midX = (lPos.x + rPos.x) / 2f
                    dualFoldedMidByPersonId[uu.leftParentId] = midX to true
                    dualFoldedMidByPersonId[uu.rightParentId] = midX to false
                }
            }
        }

        res.nodes.forEach { gn ->
            val pos = posMap[gn.person.id] ?: return@forEach
            val pill = gn.clanPill ?: return@forEach
            if (isExportMode) return@forEach
            val isTeal = pill.attachSide != TreeGridLayoutEngine.WingSide.LEFT
            val pillTag = if (pill.isHomeClan) "homeClan:${pill.clanKey}" else "clan:${pill.clanKey}"

            if (!pill.isUnfolded) {
                val label = "Open ${pill.surname} Tree (${pill.memberCount}) ▸"
                val iconPad = 14f * dp
                val w = pClanCtaText.measureText(label) + 22f * dp + iconPad
                val h = 24f * dp
                val avatarTop = medallionCenterY(pos.y) - MEDALLION_R
                // Stop dashed stem cleanly ABOVE any kinship title pill ("Mother", etc.) and/or ● Linked badge
                val cached = cardDisplayCache[gn.person.id]
                val hasKinPill = showKinshipLabels && !cached?.shortKinshipLabel.isNullOrEmpty()
                val hasLinkedPill = (res.linkedRefCountByOriginId[gn.person.id] ?: 0) > 0
                val topBadgeClearance = when {
                    hasKinPill && hasLinkedPill -> 41f * dp
                    hasKinPill || hasLinkedPill -> 25f * dp
                    else -> 4f * dp
                }
                val stubBottom = avatarTop - topBadgeClearance
                val pillCy = minOf(avatarTop - 44f * dp, stubBottom - 26f * dp)
                val dualInfo = dualFoldedMidByPersonId[gn.person.id]
                val pillCx = if (dualInfo != null) {
                    val (midX, isLeft) = dualInfo
                    if (isLeft) minOf(pos.x, midX - 8f * dp - w / 2f)
                    else maxOf(pos.x, midX + 8f * dp + w / 2f)
                } else {
                    pos.x
                }
                val stubTop = pillCy + h / 2f
                val stubPath = if (kotlin.math.abs(pillCx - pos.x) > 2f * dp) {
                    val elbowY = (stubTop + stubBottom) / 2f
                    buildCleanOrthogonalPath(
                        listOf(
                            pillCx to stubTop,
                            pillCx to elbowY,
                            pos.x to elbowY,
                            pos.x to stubBottom
                        ),
                        cornerR = 5f * dp
                    )
                } else null
                precomputedClanPills.add(
                    PrecomputedClanPill(
                        clanKey = pill.clanKey,
                        label = label,
                        cx = pillCx,
                        cy = pillCy,
                        w = w,
                        h = h,
                        isUnfolded = false,
                        isTealSide = isTeal,
                        stubBottomY = if (stubPath == null) stubBottom else null,
                        stubPath = stubPath,
                        showTreeIcon = true,
                        tag = pillTag
                    )
                )
                deferredClanHitAreas.add(HitArea(pillCx, pillCy, 14f * dp, pillTag, w = w + 10f * dp, h = h + 10f * dp))
            } else {
                val box = clanBoxByKey[pill.clanKey]
                if (box != null) {
                    val (xMin, xMax) = clanBoxTopRowHorizontalBounds(box)
                    val yMin = genRowTopY(box.minGenRow) - 16f * dp
                    val foldLabel = "− Fold"
                    val fw = maxOf(52f * dp, pClanPillActiveText.measureText(foldLabel) + 16f * dp)
                    val fh = 18f * dp
                    val headerPaint = if (box.attachSide == TreeGridLayoutEngine.WingSide.LEFT) pClanBoxLeftLabel else pClanBoxLabel
                    val headerW = headerPaint.measureText(box.label.uppercase())
                    val fcx = xMax - fw / 2f - 8f * dp
                    val fcy = if (xMax - xMin < headerW + fw + 26f * dp) {
                        yMin - fh / 2f - 4f * dp
                    } else {
                        yMin + 13f * dp
                    }
                    foldButtonLeftByClanKey[pill.clanKey] = (fcx - fw / 2f) to fcy
                    precomputedClanPagerControls.add(
                        PrecomputedClanPagerControl(
                            clanKey = pill.clanKey,
                            tag = pillTag,
                            label = foldLabel,
                            cx = fcx,
                            cy = fcy,
                            w = fw,
                            h = fh,
                            isTealSide = isTeal,
                            isNeutralFold = true
                        )
                    )
                    deferredClanHitAreas.add(HitArea(fcx, fcy, 14f * dp, pillTag, w = fw + 10f * dp, h = fh + 10f * dp))
                } else {
                    val label = "− Fold ${pill.surname}"
                    val w = pClanPillText.measureText(label) + 18f * dp
                    val h = 20f * dp
                    val pillCy = medallionCenterY(pos.y) - MEDALLION_R - 17f * dp
                    precomputedClanPills.add(
                        PrecomputedClanPill(
                            clanKey = pill.clanKey,
                            label = label,
                            cx = pos.x,
                            cy = pillCy,
                            w = w,
                            h = h,
                            isUnfolded = true,
                            isTealSide = isTeal,
                            tag = pillTag
                        )
                    )
                    deferredClanHitAreas.add(HitArea(pos.x, pillCy, 14f * dp, pillTag, w = w + 8f * dp, h = h + 8f * dp))
                }
            }
        }

        // 2b. Direction 1 Progressive Clan Pagination Controls (↑ Open Grandparents & +N Siblings ▸ / Siblings X/Y ▸, − Fold)
        if (!isExportMode) {
            val busByUnitId = mutableMapOf<String, PrecomputedFamilyBus>()
            precomputedBuses.forEach { b ->
                res.nodeByPersonId[b.primaryId]?.unitId?.let { uId ->
                    busByUnitId.putIfAbsent(uId, b)
                }
            }

            res.clanPaginationControls.forEach { ctrl ->
                val isTeal = ctrl.attachSide != TreeGridLayoutEngine.WingSide.LEFT

                // Upward Ancestor Step Button (↑ Open Grandparents / ↑ Open Older Gens / ↓ Fewer Gens)
                // Placed cleanly ABOVE the dashed clan box border so it NEVER overlaps header text or Father/Mother badges!
                val topCol = ctrl.topAncestorCenterCol
                val topRow = ctrl.topAncestorGenRow
                if (topCol != null && topRow != null && (ctrl.hasMoreAncestors || ctrl.currentGenDepth > 1)) {
                    val topX = MARGIN + RULER_GUTTER_W + topCol * SLOT_PITCH_X
                    val boxTopY = genRowTopY(topRow) - 16f * dp
                    val h = 21f * dp
                    val pillCy = boxTopY - 17f * dp
                    val label = when {
                        ctrl.hasMoreAncestors && ctrl.currentGenDepth <= 1 -> "↑ Open Grandparents"
                        ctrl.hasMoreAncestors -> "↑ Open Older Gens"
                        else -> "↓ Fewer Gens"
                    }
                    val tag = if (ctrl.hasMoreAncestors) "clanGenUp:${ctrl.clanKey}" else "clanGenDown:${ctrl.clanKey}"
                    val w = maxOf(104f * dp, pClanPillText.measureText(label) + 18f * dp)
                    val stubPath = Path().apply {
                        moveTo(topX, pillCy + h / 2f)
                        lineTo(topX, boxTopY)
                    }
                    precomputedClanPagerControls.add(
                        PrecomputedClanPagerControl(
                            clanKey = ctrl.clanKey,
                            tag = tag,
                            label = label,
                            cx = topX,
                            cy = pillCy,
                            w = w,
                            h = h,
                            isTealSide = isTeal,
                            connectorPath = stubPath
                        )
                    )
                    deferredClanHitAreas.add(HitArea(topX, pillCy, 14f * dp, tag, w = w + 10f * dp, h = h + 10f * dp))
                }

                // Sideways Paginated Siblings Button
                val sibCol = ctrl.siblingPillCol
                val sibRow = ctrl.siblingPillGenRow
                if (ctrl.totalSiblings > 0 && sibCol != null && sibRow != null) {
                    val tag = "clanSibNext:${ctrl.clanKey}"
                    val label = when {
                        ctrl.currentSiblingPage <= 0 -> "+${ctrl.totalSiblings} ${if (ctrl.totalSiblings == 1) "Sibling" else "Siblings"} ▸"
                        ctrl.totalSiblingPages <= 1 -> "− Sibs"
                        else -> "Siblings ${ctrl.currentSiblingPage}/${ctrl.totalSiblingPages} ▸"
                    }
                    val h = if (ctrl.currentSiblingPage <= 0) 21f * dp else 18f * dp
                    val w = maxOf(72f * dp, pClanPillText.measureText(label) + 16f * dp)

                    val foldLeftAndCy = foldButtonLeftByClanKey[ctrl.clanKey]
                    var headerCursorLeftX = foldLeftAndCy?.first
                    if (ctrl.currentSiblingPage > 0 && foldLeftAndCy != null) {
                        val pillCx = foldLeftAndCy.first - 6f * dp - w / 2f
                        val pillCy = foldLeftAndCy.second
                        headerCursorLeftX = pillCx - w / 2f
                        precomputedClanPagerControls.add(
                            PrecomputedClanPagerControl(
                                clanKey = ctrl.clanKey,
                                tag = tag,
                                label = label,
                                cx = pillCx,
                                cy = pillCy,
                                w = w,
                                h = h,
                                isTealSide = isTeal,
                                connectorPath = null
                            )
                        )
                        deferredClanHitAreas.add(HitArea(pillCx, pillCy, 14f * dp, tag, w = w + 8f * dp, h = h + 10f * dp))
                    } else {
                        val sibX = MARGIN + RULER_GUTTER_W + sibCol * SLOT_PITCH_X
                        val sibNodeY = genRowNodeY(sibRow)
                        val pillCy = medallionCenterY(sibNodeY)

                        val anchorBus = ctrl.parentAnchorUnitId?.let { busByUnitId[it] }
                        val branchPath = if (ctrl.currentSiblingPage <= 0 && ctrl.parentAnchorCenterCol != null && ctrl.parentAnchorGenRow != null) {
                            val pX = anchorBus?.dropX ?: (MARGIN + RULER_GUTTER_W + ctrl.parentAnchorCenterCol * SLOT_PITCH_X)
                            val pBusY = anchorBus?.yBus ?: resolveUnifiedChannelY(ctrl.parentAnchorGenRow + 1, "clanSib:${ctrl.clanKey}")
                            val sibPts = listOf(pX to pBusY, sibX to pBusY, sibX to (pillCy - h / 2f))
                            val sibGroup = if (anchorBus != null) "bus:${res.unions.firstOrNull { it.leftPersonId == anchorBus.primaryId && (it.rightPersonId == anchorBus.spouseId || (anchorBus.spouseId == null && it.rightPersonId == it.leftPersonId)) }?.unionKey ?: ctrl.clanKey}" else "clanSib:${ctrl.clanKey}"
                            TreeOrthogonalLineRouter.extractSegmentsFromPolyline("clanSib:${ctrl.clanKey}", sibGroup, sibPts.map { TreeOrthogonalLineRouter.Point2D(it.first, it.second) }, allBioHSegments, allBioVSegments)
                            buildCleanOrthogonalPath(sibPts, cornerR = 0f)
                        } else null

                        precomputedClanPagerControls.add(
                            PrecomputedClanPagerControl(
                                clanKey = ctrl.clanKey,
                                tag = tag,
                                label = label,
                                cx = sibX,
                                cy = pillCy,
                                w = w,
                                h = h,
                                isTealSide = isTeal,
                                connectorPath = branchPath
                            )
                        )
                        deferredClanHitAreas.add(HitArea(sibX, pillCy, 14f * dp, tag, w = w + 10f * dp, h = h + 10f * dp))
                    }

                    // Show All (+N More ▸) / Compact toggle cleanly inside the clan box header (or right above the top
                    // border on compact 2-column boxes so it NEVER collides with "SANTOS CLAN (2/23)"!)
                    if (foldLeftAndCy != null && (ctrl.isFullExpanded || ctrl.hiddenSideMemberCount > 0)) {
                        val fullTag = "clanFullToggle:${ctrl.clanKey}"
                        val remaining = (ctrl.totalMemberCount - ctrl.shownMemberCount).coerceAtLeast(ctrl.hiddenSideMemberCount)
                        val fullLabel = if (ctrl.isFullExpanded) "Compact" else "+$remaining More ▸"
                        val fh = 18f * dp
                        val fw = maxOf(62f * dp, pClanPillText.measureText(fullLabel) + 14f * dp)
                        val anchorX = headerCursorLeftX ?: foldLeftAndCy.first
                        val box = clanBoxByKey[ctrl.clanKey]
                        val headerRightEdge = if (box != null) {
                            val (bMinX, _) = clanBoxTopRowHorizontalBounds(box)
                            val hText = if (ctrl.totalMemberCount > ctrl.shownMemberCount) {
                                "${box.label.uppercase()} (${ctrl.shownMemberCount}/${ctrl.totalMemberCount})"
                            } else box.label.uppercase()
                            val hPaint = if (box.attachSide == TreeGridLayoutEngine.WingSide.LEFT) pClanBoxLeftLabel else pClanBoxLabel
                            bMinX + 12f * dp + hPaint.measureText(hText) + 10f * dp
                        } else Float.NEGATIVE_INFINITY
                        val inlineCx = anchorX - 6f * dp - fw / 2f
                        val fitsInline = inlineCx - fw / 2f >= headerRightEdge
                        val (fullCx, fullCy) = if (fitsInline || box == null) {
                            inlineCx to foldLeftAndCy.second
                        } else {
                            val (_, bMaxX) = clanBoxTopRowHorizontalBounds(box)
                            val bTopY = genRowTopY(box.minGenRow) - 16f * dp
                            (bMaxX - fw / 2f - 8f * dp) to (bTopY - fh / 2f - 5f * dp)
                        }
                        precomputedClanPagerControls.add(
                            PrecomputedClanPagerControl(
                                clanKey = ctrl.clanKey,
                                tag = fullTag,
                                label = fullLabel,
                                cx = fullCx,
                                cy = fullCy,
                                w = fw,
                                h = fh,
                                isTealSide = isTeal,
                                connectorPath = null
                            )
                        )
                        deferredClanHitAreas.add(HitArea(fullCx, fullCy, 14f * dp, fullTag, w = fw + 8f * dp, h = fh + 10f * dp))
                    }
                } else {
                    // When clan has no direct siblings (or is currently in Full Expanded mode), still dock +N More ▸ / Compact cleanly!
                    val foldLeftAndCy = foldButtonLeftByClanKey[ctrl.clanKey]
                    if (foldLeftAndCy != null && (ctrl.isFullExpanded || ctrl.hiddenSideMemberCount > 0)) {
                        val fullTag = "clanFullToggle:${ctrl.clanKey}"
                        val remaining = (ctrl.totalMemberCount - ctrl.shownMemberCount).coerceAtLeast(ctrl.hiddenSideMemberCount)
                        val fullLabel = if (ctrl.isFullExpanded) "Compact" else "+$remaining More ▸"
                        val fh = 18f * dp
                        val fw = maxOf(62f * dp, pClanPillText.measureText(fullLabel) + 14f * dp)
                        val box = clanBoxByKey[ctrl.clanKey]
                        val headerRightEdge = if (box != null) {
                            val (bMinX, _) = clanBoxTopRowHorizontalBounds(box)
                            val hText = if (ctrl.totalMemberCount > ctrl.shownMemberCount) {
                                "${box.label.uppercase()} (${ctrl.shownMemberCount}/${ctrl.totalMemberCount})"
                            } else box.label.uppercase()
                            val hPaint = if (box.attachSide == TreeGridLayoutEngine.WingSide.LEFT) pClanBoxLeftLabel else pClanBoxLabel
                            bMinX + 12f * dp + hPaint.measureText(hText) + 10f * dp
                        } else Float.NEGATIVE_INFINITY
                        val inlineCx = foldLeftAndCy.first - 6f * dp - fw / 2f
                        val fitsInline = inlineCx - fw / 2f >= headerRightEdge
                        val (fullCx, fullCy) = if (fitsInline || box == null) {
                            inlineCx to foldLeftAndCy.second
                        } else {
                            val (_, bMaxX) = clanBoxTopRowHorizontalBounds(box)
                            val bTopY = genRowTopY(box.minGenRow) - 16f * dp
                            (bMaxX - fw / 2f - 8f * dp) to (bTopY - fh / 2f - 5f * dp)
                        }
                        precomputedClanPagerControls.add(
                            PrecomputedClanPagerControl(
                                clanKey = ctrl.clanKey,
                                tag = fullTag,
                                label = fullLabel,
                                cx = fullCx,
                                cy = fullCy,
                                w = fw,
                                h = fh,
                                isTealSide = isTeal,
                                connectorPath = null
                            )
                        )
                        deferredClanHitAreas.add(HitArea(fullCx, fullCy, 14f * dp, fullTag, w = fw + 8f * dp, h = fh + 10f * dp))
                    }
                }
            }

            // 2c. Scenario 5 Extra Unmarried Co-Parent Switcher Button (cleanly docked right under the "Unmarried" chip!)
            res.extraCoParentWings.forEach { wing ->
                val matchingUnion = precomputedUnmarriedUnions.firstOrNull { uu ->
                    uu.fatherId == wing.hubPersonId || uu.motherId == wing.hubPersonId
                } ?: return@forEach
                val tag = "coParentNext:${wing.hubPersonId}"
                val label = wing.pillLabel
                val w = maxOf(86f * dp, pClanPillTealText.measureText(label) + 16f * dp)
                val h = 19f * dp
                val cx = matchingUnion.chipCx
                val cy = matchingUnion.chipCy + 44f * dp
                precomputedClanPagerControls.add(
                    PrecomputedClanPagerControl(
                        clanKey = "coparent_${wing.hubPersonId}",
                        tag = tag,
                        label = label,
                        cx = cx,
                        cy = cy,
                        w = w,
                        h = h,
                        isTealSide = true,
                        connectorPath = null
                    )
                )
                deferredClanHitAreas.add(HitArea(cx, cy, 14f * dp, tag, w = w + 10f * dp, h = h + 10f * dp))
            }
        }

        // 3. Medallion Cards
        res.nodes.forEach { gn ->
            val p = gn.person
            val pos = posMap[p.id] ?: return@forEach
            hitAreas.add(HitArea(pos.x, pos.y, MEDALLION_R + 10f * dp, p.id, w = CARD_W, h = CARD_H))
        }
        // Register clan unfold, pagination pills, fold bubbles (+N / −), AND Linked Reference cards AFTER cards so tapping them ALWAYS wins cleanly!
        hitAreas.addAll(deferredFoldHitAreas)
        hitAreas.addAll(deferredClanHitAreas)
        hitAreas.addAll(deferredLinkedRefHitAreas)

        // 4. Portrait Rim Quick-Add Child Buttons (registered after cards so hitAreas.reversed() checks them first)
        if (mode == "MAIN" && (!isViewerMode) && !isExportMode) {
            res.nodes.forEach { gn ->
                val p = gn.person
                val pos = posMap[p.id] ?: return@forEach
                hitAreas.add(
                    HitArea(
                        addBtnCenterX(pos.x),
                        addBtnCenterY(pos.y),
                        ADD_BTN_R + 7f * dp,
                        "add:${p.id}"
                    )
                )
            }
        }

        // 5. Direction 1 Smart Former-Spouse Outer Wings & Collapsed Trigger Pills
        if (!isExportMode) {
            res.formerSpouseWings.forEach { wing ->
                val hubPos = posMap[wing.hubPersonId] ?: return@forEach
                val hubAy = medallionCenterY(hubPos.y)
                if (!wing.isExpanded) {
                    val label = wing.actionLabel
                    val w = maxOf(96f * dp, pClanPillText.measureText(label) + 18f * dp)
                    val h = 21f * dp
                    val stubLen = 10f * dp
                    val stubY = hubAy
                    val stubStartX: Float
                    val stubEndX: Float
                    val cx: Float
                    if (wing.side == TreeGridLayoutEngine.WingSide.LEFT) {
                        stubEndX = hubPos.x - MEDALLION_R - 2f * dp
                        stubStartX = stubEndX - stubLen
                        cx = stubStartX - w / 2f
                    } else {
                        stubStartX = hubPos.x + MEDALLION_R + 2f * dp
                        stubEndX = stubStartX + stubLen
                        cx = stubEndX + w / 2f
                    }
                    precomputedFormerCollapsedPills.add(
                        PrecomputedFormerCollapsedPill(
                            hubPersonId = wing.hubPersonId,
                            label = label,
                            cx = cx,
                            cy = stubY,
                            w = w,
                            h = h,
                            stubStartX = stubStartX,
                            stubEndX = stubEndX,
                            stubY = stubY
                        )
                    )
                    hitAreas.add(
                        HitArea(
                            cx = cx,
                            cy = stubY,
                            r = 14f * dp,
                            tag = "formerToggle:${wing.hubPersonId}",
                            w = w + 12f * dp,
                            h = h + 12f * dp
                        )
                    )
                } else {
                    val formerId = wing.activeFormerId ?: return@forEach
                    val formerPos = posMap[formerId] ?: return@forEach
                    val activeEntry = wing.entries.getOrNull(wing.activeIndex) ?: return@forEach
                    val hasPager = wing.entries.size > 1
                    val formerHasClanPill = res.nodeByPersonId[formerId]?.clanPill != null
                    val boxTop = if (formerHasClanPill) {
                        hubAy - MEDALLION_R - 42f * dp
                    } else {
                        hubAy - MEDALLION_R - 23f * dp
                    }
                    val boxLeft = formerPos.x - CARD_W * 0.50f
                    val boxRight = formerPos.x + CARD_W * 0.50f
                    val pagerW = 88f * dp
                    val pagerH = 20f * dp
                    val pagerCy = captionBottomY(formerId, formerPos.y) + 12f * dp
                    val boxBottom = if (hasPager) {
                        pagerCy + pagerH / 2f + 6f * dp
                    } else {
                        captionBottomY(formerId, formerPos.y) + 8f * dp
                    }
                    val hideCx = (formerPos.x + hubPos.x) / 2f
                    val hideCy = hubAy - 22f * dp
                    val hideW = 46f * dp
                    val hideH = 17f * dp
                    val pagerText = "${wing.activeIndex + 1} of ${wing.entries.size} ▾"

                    precomputedFormerExpandedWings.add(
                        PrecomputedFormerExpandedWing(
                            hubPersonId = wing.hubPersonId,
                            headerLabel = activeEntry.headerLabel,
                            boxLeft = boxLeft,
                            boxTop = boxTop,
                            boxRight = boxRight,
                            boxBottom = boxBottom,
                            hideCx = hideCx,
                            hideCy = hideCy,
                            hideW = hideW,
                            hideH = hideH,
                            showPager = hasPager,
                            pagerCx = formerPos.x,
                            pagerCy = pagerCy,
                            pagerW = pagerW,
                            pagerH = pagerH,
                            pagerText = pagerText
                        )
                    )
                    hitAreas.add(
                        HitArea(
                            cx = hideCx,
                            cy = hideCy,
                            r = 12f * dp,
                            tag = "formerToggle:${wing.hubPersonId}",
                            w = hideW + 8f * dp,
                            h = hideH + 8f * dp
                        )
                    )
                    if (hasPager) {
                        hitAreas.add(
                            HitArea(
                                cx = formerPos.x - 30f * dp,
                                cy = pagerCy,
                                r = 14f * dp,
                                tag = "formerPrev:${wing.hubPersonId}",
                                w = 28f * dp,
                                h = pagerH + 8f * dp
                            )
                        )
                        hitAreas.add(
                            HitArea(
                                cx = formerPos.x,
                                cy = pagerCy,
                                r = 14f * dp,
                                tag = "formerPick:${wing.hubPersonId}",
                                w = 32f * dp,
                                h = pagerH + 8f * dp
                            )
                        )
                        hitAreas.add(
                            HitArea(
                                cx = formerPos.x + 30f * dp,
                                cy = pagerCy,
                                r = 14f * dp,
                                tag = "formerNext:${wing.hubPersonId}",
                                w = 28f * dp,
                                h = pagerH + 8f * dp
                            )
                        )
                    }
                }
            }
        }

        // 6. Final Unified Smart 3-Highway Adoptive Router + Complete Overpass Cutouts + Stage-6 Zero-Overlap Audit!
        //    Runs AFTER all 7 connector families and ALL standalone pills/chips are computed so every obstacle is exact!
        val allHSegments = allBioHSegments.toMutableList()
        val allVSegments = allBioVSegments.toMutableList()
        val fullObstacles = mutableListOf<TreeOrthogonalLineRouter.ObstacleBox>()
        res.nodes.forEach { gn ->
            val p = posMap[gn.person.id] ?: return@forEach
            val cy = medallionCenterY(p.y)
            val cached = cardDisplayCache[gn.person.id]
            val capName = cached?.displayFullName ?: gn.person.firstName
            val yrStr = cached?.displayYear ?: ""
            val nameW = maxOf(
                pFirstName.measureText(capName),
                if (yrStr.isNotEmpty()) pYear.measureText(yrStr) else 0f,
                MEDALLION_R * 2f
            )
            val nameHalfW = (nameW / 2f + 4f * dp).coerceAtLeast(MEDALLION_R + 2f * dp)
            val hasFoldedClan = !isExportMode && gn.clanPill?.isUnfolded == false
            val topOver = cardTopOverhangPx(gn.person.id, hasFoldedClan)
            val botY = captionBottomY(gn.person.id, p.y, if (gn.person.id in expandedPagerPersonIds) 26f else 0f) + 1.5f * dp
            fullObstacles.add(
                TreeOrthogonalLineRouter.ObstacleBox(
                    id = gn.person.id,
                    left = p.x - maxOf(CARD_W * 0.48f, nameHalfW),
                    top = cy - MEDALLION_R - topOver,
                    right = p.x + maxOf(CARD_W * 0.48f, nameHalfW),
                    bottom = botY,
                    nameLeft = p.x - nameHalfW,
                    nameTop = cy + MEDALLION_R + 2f * dp,
                    nameRight = p.x + nameHalfW,
                    nameBottom = botY
                )
            )
        }
        precomputedLinkedRefs.forEach { lr ->
            val cy = medallionCenterY(lr.cy)
            val cached = cardDisplayCache[lr.originPerson.id]
            val capName = cached?.displayFullName ?: lr.originPerson.firstName
            val nameW = maxOf(pFirstName.measureText(capName), pYear.measureText("Same as Gen ${lr.spec.originGenNumber}"), MEDALLION_R * 2f)
            val nameHalfW = nameW / 2f + 4f * dp
            val botY = cy + MEDALLION_R + 34f * dp
            fullObstacles.add(
                TreeOrthogonalLineRouter.ObstacleBox(
                    id = lr.spec.refId,
                    left = lr.cx - maxOf(CARD_W * 0.48f, nameHalfW),
                    top = cy - MEDALLION_R - 24f * dp,
                    right = lr.cx + maxOf(CARD_W * 0.48f, nameHalfW),
                    bottom = botY,
                    nameLeft = lr.cx - nameHalfW,
                    nameTop = cy + MEDALLION_R + 2f * dp,
                    nameRight = lr.cx + nameHalfW,
                    nameBottom = botY
                )
            )
        }
        precomputedUnmarriedUnions.forEach { uu ->
            fullObstacles.add(
                TreeOrthogonalLineRouter.ObstacleBox(
                    id = "chip:unm:${uu.pairKey}",
                    left = uu.chipCx - uu.chipW / 2f - 4f * dp,
                    top = uu.chipCy - uu.chipH / 2f - 4f * dp,
                    right = uu.chipCx + uu.chipW / 2f + 4f * dp,
                    bottom = uu.chipCy + uu.chipH / 2f + 4f * dp
                )
            )
        }
        precomputedFormerCollapsedPills.forEach { fp ->
            fullObstacles.add(
                TreeOrthogonalLineRouter.ObstacleBox(
                    id = "pill:former:${fp.hubPersonId}",
                    left = fp.cx - fp.w / 2f - 4f * dp,
                    top = fp.cy - fp.h / 2f - 4f * dp,
                    right = fp.cx + fp.w / 2f + 4f * dp,
                    bottom = fp.cy + fp.h / 2f + 4f * dp
                )
            )
        }
        precomputedClanPills.forEach { cp ->
            fullObstacles.add(
                TreeOrthogonalLineRouter.ObstacleBox(
                    id = "pill:clan:${cp.clanKey}",
                    left = cp.cx - cp.w / 2f - 4f * dp,
                    top = cp.cy - cp.h / 2f - 4f * dp,
                    right = cp.cx + cp.w / 2f + 4f * dp,
                    bottom = cp.cy + cp.h / 2f + 4f * dp
                )
            )
        }

        val activeRowLayout = dynamicRowLayout
        // 6a. Route Adaptive Direction D Cross-Gen Gold ♥ Marriage Corridors FIRST so RA 11642 adoptive routes
        //     and Stage-5 overpass cutouts see EVERY gold marriage shaft and pill!
        if (crossGenMarriageRequests.isNotEmpty() && activeRowLayout != null) {
            val routedCrossGen = TreeOrthogonalLineRouter.routeCrossGenMarriageConnectorsUnified(
                requests = crossGenMarriageRequests,
                rowLayout = activeRowLayout,
                channelTrackYResolver = { chIdx, trackId -> resolveUnifiedChannelY(chIdx, trackId) },
                obstacles = fullObstacles,
                existingHoriz = allHSegments,
                existingVerts = allVSegments,
                existingPills = allPillBoxesForAudit,
                medallionRadiusPx = MEDALLION_R,
                dp = dp
            )
            routedCrossGen.forEach { routed ->
                val spec = crossGenSpecByReqId[routed.request.id] ?: return@forEach
                val mPath = buildCleanOrthogonalPath(routed.marriagePoints.map { it.x to it.y }, cornerR = 0f)
                val cPaths = routed.childDescentPolylines.map { poly ->
                    buildCleanOrthogonalPath(poly.map { it.x to it.y }, cornerR = 0f)
                }
                allPolylinesForAudit.add(routed.request.id to routed.marriagePoints)
                allBioHSegments.addAll(routed.horizontalSegments)
                allBioVSegments.addAll(routed.verticalSegments)
                allHSegments.addAll(routed.horizontalSegments)
                allVSegments.addAll(routed.verticalSegments)

                val pW = routed.request.pillWidthPx
                val pH = 18f * dp
                allPillBoxesForAudit.add(
                    TreeOrthogonalLineRouter.PillBox(
                        groupKey = routed.request.id,
                        left = routed.pillCenterX - pW / 2f,
                        top = routed.pillCenterY - pH / 2f,
                        right = routed.pillCenterX + pW / 2f,
                        bottom = routed.pillCenterY + pH / 2f
                    )
                )
                fullObstacles.add(
                    TreeOrthogonalLineRouter.ObstacleBox(
                        id = "pill:${routed.request.id}",
                        left = routed.pillCenterX - pW / 2f - 4f * dp,
                        top = routed.pillCenterY - pH / 2f - 4f * dp,
                        right = routed.pillCenterX + pW / 2f + 4f * dp,
                        bottom = routed.pillCenterY + pH / 2f + 4f * dp
                    )
                )
                // Anchor `+N` / `−` fold bubble neatly below the Gold ♥ badge when shared children exist or folded
                if (!spec.unionKey.isNullOrBlank() && !isExportMode && (spec.isFolded || spec.sharedChildIds.isNotEmpty())) {
                    val fLabel = if (spec.isFolded) "+${spec.hiddenDescendantCount}" else "−"
                    val fw = maxOf(22f * dp, pFoldBubbleText.measureText(fLabel) + 12f * dp)
                    val fh = 18f * dp
                    val fCy = routed.heartCenterY + 25f * dp
                    precomputedFoldBubbles.add(
                        PrecomputedFoldBubble(
                            unionKey = spec.unionKey,
                            label = fLabel,
                            cx = routed.heartCenterX,
                            cy = fCy,
                            w = fw,
                            h = fh,
                            isFolded = spec.isFolded
                        )
                    )
                    hitAreas.add(HitArea(routed.heartCenterX, fCy, 14f * dp, "fold:${spec.unionKey}", w = fw + 10f * dp, h = fh + 10f * dp))
                }

                val allPts = routed.marriagePoints + routed.childDescentPolylines.flatten()
                val minX = minOf(allPts.minOf { it.x }, routed.pillCenterX - pW / 2f, routed.heartCenterX - 14f * dp) - 12f * dp
                val maxX = maxOf(allPts.maxOf { it.x }, routed.pillCenterX + pW / 2f, routed.heartCenterX + 14f * dp) + 12f * dp
                val minY = minOf(allPts.minOf { it.y }, routed.pillCenterY - pH / 2f, routed.heartCenterY - 12f * dp) - 10f * dp
                val maxY = maxOf(allPts.maxOf { it.y }, routed.pillCenterY + pH / 2f, routed.heartCenterY + 12f * dp) + 10f * dp
                precomputedCrossGenMarriages.add(
                    PrecomputedCrossGenMarriage(
                        spec = spec,
                        marriagePath = mPath,
                        childDescentPaths = cPaths,
                        heartCenterX = routed.heartCenterX,
                        heartCenterY = routed.heartCenterY,
                        pillCenterX = routed.pillCenterX,
                        pillCenterY = routed.pillCenterY,
                        pillLabel = routed.request.pillLabel,
                        pillW = pW,
                        pillH = pH,
                        minX = minX,
                        maxX = maxX,
                        minY = minY,
                        maxY = maxY
                    )
                )
            }
        }
        if (mode == "MAIN" && adoptiveRequests.isNotEmpty() && activeRowLayout != null) {
            val routedAdoptives = TreeOrthogonalLineRouter.routeAdoptiveConnectorsUnified(
                requests = adoptiveRequests,
                maxGenRow = res.maxGenRow,
                hasChildrenBelowChildRow = false,
                rowLayout = activeRowLayout,
                channelTrackYResolver = { chIdx, trackId -> resolveUnifiedChannelY(chIdx, trackId) },
                obstacles = fullObstacles,
                bioHorizSegments = allBioHSegments,
                bioVertSegments = allBioVSegments,
                medallionRadiusPx = MEDALLION_R,
                dp = dp
            )

            routedAdoptives.forEach { routed ->
                val arc = arcByReqId[routed.request.id] ?: return@forEach
                val pPos = posMap[arc.primaryAdopterId]
                val coPos = arc.coAdopterId?.let { posMap[it] }
                val pts = routed.points
                val path = buildCleanOrthogonalPath(pts.map { it.x to it.y }, cornerR = 0f)
                val adoptExcl = setOfNotNull(arc.primaryAdopterId, arc.coAdopterId, arc.childId)
                allPolylinesForAudit.add(routed.request.id to pts)
                TreeOrthogonalLineRouter.extractSegmentsFromPolyline(
                    ownerKey = routed.request.id,
                    groupKey = routed.request.id,
                    points = pts,
                    horizOut = allHSegments,
                    vertOut = allVSegments,
                    isBadged = true,
                    excludeObs = adoptExcl,
                    pillY = routed.pillCenterY
                )
                val pillHalfW = maxOf(46f * dp, pAdoptiveArcPillTxt.measureText(arc.pillLabel) / 2f + 9f * dp)
                allPillBoxesForAudit.add(
                    TreeOrthogonalLineRouter.PillBox(
                        groupKey = routed.request.id,
                        left = routed.pillCenterX - pillHalfW,
                        top = routed.pillCenterY - 9f * dp,
                        right = routed.pillCenterX + pillHalfW,
                        bottom = routed.pillCenterY + 9f * dp
                    )
                )
                var jLeftX = 0f
                var jRightX = 0f
                var jY = 0f
                if (routed.request.isJointSameRow && pPos != null && coPos != null) {
                    val leftP = if (pPos.x <= coPos.x) pPos else coPos
                    val rightP = if (pPos.x <= coPos.x) coPos else pPos
                    jLeftX = leftP.x + MEDALLION_R + 2f * dp
                    jRightX = rightP.x - MEDALLION_R - 2f * dp
                    jY = medallionCenterY(pPos.y)
                }
                // Direction A Folded Bottom-Collar Anchor: if a bottom-departing adoptive route begins at
                // adopter's offset bottom port (e.g. +20dp beside solo "−" when +2 is folded), connect a crisp
                // solid parent collar bridge from adopter's center trunk straight into the adoptive start dot
                // so ZERO start dots ever float disconnected in blank air!
                var hasBottomCollar = false
                var collarFromX = 0f
                var collarY = 0f
                var collarNeedsStub = false
                var collarStubTopY = 0f
                if (!routed.request.isJointSameRow && pPos != null) {
                    val adopterExtra = if (arc.primaryAdopterId in expandedPagerPersonIds) 26f else 0f
                    val capBot = captionBottomY(arc.primaryAdopterId, pPos.y, adopterExtra)
                    val bracketY = capBot + 4.5f * dp
                    if (kotlin.math.abs(routed.startDot.y - bracketY) <= 2f * dp &&
                        kotlin.math.abs(routed.startDot.x - pPos.x) > 2f * dp
                    ) {
                        val portId = routed.request.id.replaceFirst("adopt:", "adoptPort:")
                        collarFromX = innerCollarAnchorX(arc.primaryAdopterId, pPos.x, portId, routed.startDot.x)
                        collarY = routed.startDot.y
                        hasBottomCollar = true
                        collarStubTopY = capBot + 2.0f * dp
                        collarNeedsStub = kotlin.math.abs(collarFromX - pPos.x) <= 1.5f * dp &&
                            arc.primaryAdopterId !in activeSoloStemPersonIds &&
                            emittedParentCollarStubIds.add(arc.primaryAdopterId)
                        allHSegments.add(
                            TreeOrthogonalLineRouter.HSegment(
                                ownerKey = "collar:${routed.request.id}",
                                groupKey = routed.request.id,
                                x1 = collarFromX,
                                x2 = routed.startDot.x,
                                y = collarY,
                                isBadged = false,
                                excludeObstacleIds = adoptExcl
                            )
                        )
                        if (collarNeedsStub) {
                            allVSegments.add(
                                TreeOrthogonalLineRouter.VSegment(
                                    ownerKey = "collar:${routed.request.id}",
                                    groupKey = routed.request.id,
                                    x = collarFromX,
                                    y1 = collarStubTopY,
                                    y2 = collarY,
                                    excludeObstacleIds = adoptExcl
                                )
                            )
                        }
                    }
                }
                val minX = minOf(pts.minOf { it.x }, routed.pillCenterX - pillHalfW, if (hasBottomCollar) collarFromX else Float.MAX_VALUE) - 16f * dp
                val maxX = maxOf(pts.maxOf { it.x }, routed.pillCenterX + pillHalfW, if (hasBottomCollar) collarFromX else Float.MIN_VALUE) + 16f * dp
                val minY = minOf(pts.minOf { it.y }, routed.pillCenterY - 14f * dp, if (hasBottomCollar) collarStubTopY else Float.MAX_VALUE) - 12f * dp
                val maxY = maxOf(pts.maxOf { it.y }, routed.pillCenterY + 14f * dp) + 12f * dp
                precomputedRoutedAdoptives.add(
                    PrecomputedRoutedAdoptive(
                        arc = arc,
                        path = path,
                        startDotX = routed.startDot.x,
                        startDotY = routed.startDot.y,
                        endDotX = routed.endDot.x,
                        endDotY = routed.endDot.y,
                        pillCenterX = routed.pillCenterX,
                        pillCenterY = routed.pillCenterY,
                        isJointSameRow = routed.request.isJointSameRow,
                        jointLeftAnchorX = jLeftX,
                        jointRightAnchorX = jRightX,
                        jointAnchorY = jY,
                        hasBottomCollar = hasBottomCollar,
                        collarFromX = collarFromX,
                        collarY = collarY,
                        collarNeedsCenterStub = collarNeedsStub,
                        collarStubTopY = collarStubTopY,
                        minX = minX,
                        maxX = maxX,
                        minY = minY,
                        maxY = maxY
                    )
                )
            }
        }

        val detectedGaps = TreeOrthogonalLineRouter.detectUnrelatedCrossings(allHSegments, allVSegments, dp)
        detectedGaps.forEach { gap ->
            precomputedCrossingGaps.add(
                PrecomputedCrossingGap(
                    x = gap.x,
                    y = gap.y,
                    isAdoptiveVertical = gap.verticalOwnerKey.startsWith("adopt:"),
                    isAdoptiveHorizontal = gap.horizontalOwnerKey.startsWith("adopt:"),
                    isConsangVertical = gap.verticalOwnerKey.startsWith("consang:"),
                    isCrossGenMarriageVertical = gap.verticalOwnerKey.startsWith("cgm:")
                )
            )
        }
        lastRoutingAuditReport = TreeOrthogonalLineRouter.verifyZeroOverlapInvariants(
            polylines = allPolylinesForAudit,
            horizontalSegments = allHSegments,
            verticalSegments = allVSegments,
            obstacles = fullObstacles,
            pillBoxes = allPillBoxesForAudit,
            crossingGaps = detectedGaps,
            dp = dp
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (allPersons.isEmpty()) {
            canvas.drawText("No family members yet", width / 2f, height / 2f - 20f * dp, pEmpty)
            if (isViewerMode) {
                canvas.drawText("Browse only · No editing permissions", width / 2f, height / 2f + 16f * dp, pEmptySub)
            } else {
                canvas.drawText("Tap + to add your first member", width / 2f, height / 2f + 16f * dp, pEmptySub)
                val fx = width - 48f * dp; val fy = height - 48f * dp
                canvas.drawCircle(fx, fy, 26f * dp, pFab)
                canvas.drawText("+", fx, fy + 8f * dp, pFabIcon)
            }
            return
        }

        val originX = offsetX + (width - canvasW) / 2f
        val originY = offsetY + MARGIN / 2f
        val pivotX = width / 2f
        val pivotY = height / 2f

        val visibleLeft   = (0f - pivotX) / scaleFactor + pivotX - originX
        val visibleRight  = (width.toFloat() - pivotX) / scaleFactor + pivotX - originX
        val visibleTop    = (0f - pivotY) / scaleFactor + pivotY - originY
        val visibleBottom = (height.toFloat() - pivotY) / scaleFactor + pivotY - originY

        val cullPad = 140f * dp
        val cullLeft   = visibleLeft - cullPad
        val cullRight  = visibleRight + cullPad
        val cullTop    = visibleTop - cullPad
        val cullBottom = visibleBottom + cullPad

        canvas.save()
        canvas.translate(pivotX, pivotY)
        canvas.scale(scaleFactor, scaleFactor)
        canvas.translate(-pivotX + originX, -pivotY + originY)

        val isTraceMode = mode == "TRACE_HIGHLIGHT" && (highlightIds.isNotEmpty() || mrcaPersonId != null || mrcaPersonIds.isNotEmpty())

        if (mode == "PEDIGREE") {
            stickyRulerHitRects.clear()
            drawHorizontalPedigree(canvas, cullLeft, cullRight, cullTop, cullBottom)
        } else {
            drawMainTree(canvas, isTraceMode, cullLeft, cullRight, cullTop, cullBottom)
        }

        canvas.restore()

        // Sticky Left Generation Ruler (stays pinned on left edge in Main / Trace mode)
        if (mode != "PEDIGREE" && !isExportMode) {
            stickyRulerHitRects.clear()
            val res = gridResult
            if (res != null) {
                val pillW = 54f * dp
                val pillH = 30f * dp
                val leftX = 8f * dp
                for (g in 0..res.maxGenRow) {
                    val worldY = genRowNodeY(g) - 10f * dp
                    val screenY = (worldY + originY - pivotY) * scaleFactor + pivotY
                    if (screenY < 16f * dp || screenY > height - 16f * dp) continue
                    val topY = screenY - pillH / 2f
                    tempRulerRect.set(leftX, topY, leftX + pillW, topY + pillH)
                    stickyRulerHitRects.add(g to RectF(tempRulerRect))
                    val cr = 8f * dp
                    canvas.drawRoundRect(tempRulerRect, cr, cr, pRulerBg)
                    canvas.drawRoundRect(tempRulerRect, cr, cr, pRulerBorder)
                    val era = res.generationEraLabels[g].orEmpty()
                    if (era.isNotBlank()) {
                        canvas.drawText("GEN ${g + 1}", leftX + pillW / 2f, topY + 13f * dp, pRulerTitle)
                        canvas.drawText(era, leftX + pillW / 2f, topY + 24f * dp, pRulerEra)
                    } else {
                        canvas.drawText("GEN ${g + 1}", leftX + pillW / 2f, topY + 19f * dp, pRulerTitle)
                    }
                }
            }

            // Floating Linked Reference Spotlight Banner (Jump to Gen N / Profile / Close)
            val linkedId = activeLinkedOriginId
            if (linkedId != null && !isTraceMode) {
                val originNode = res?.nodeByPersonId?.get(linkedId)
                val originPerson = originNode?.person ?: displayPersons.firstOrNull { it.id == linkedId }
                if (originPerson != null) {
                    val genNum = (originNode?.genRow ?: 0) + 1
                    val shortName = "${originPerson.firstName} ${originPerson.lastName}".trim().let {
                        if (it.length > 18) it.take(17) + "…" else it
                    }
                    val title = "↗ Gen $genNum · $shortName"
                    val jumpLabel = "Jump"
                    val profLabel = "Profile"
                    val closeW = 28f * dp
                    val jumpW = maxOf(46f * dp, pLinkedBannerBtnTxt.measureText(jumpLabel) + 14f * dp)
                    val profW = maxOf(52f * dp, pLinkedBannerBtnTxt.measureText(profLabel) + 14f * dp)
                    val textW = pLinkedBannerTxt.measureText(title)
                    val bannerW = minOf(width - 24f * dp, textW + jumpW + profW + closeW + 46f * dp)
                    val bannerH = 40f * dp
                    val bx = (width - bannerW) / 2f
                    val by = (height - 134f * dp).coerceAtLeast(16f * dp)
                    linkedBannerRect.set(bx, by, bx + bannerW, by + bannerH)
                    canvas.drawRoundRect(linkedBannerRect, bannerH / 2f, bannerH / 2f, pLinkedBannerBg)
                    canvas.drawRoundRect(linkedBannerRect, bannerH / 2f, bannerH / 2f, pLinkedBannerBorder)

                    val fmT = pLinkedBannerTxt.fontMetrics
                    val textY = by + bannerH / 2f - (fmT.ascent + fmT.descent) / 2f
                    canvas.drawText(title, bx + 14f * dp, textY, pLinkedBannerTxt)

                    val btnH = 26f * dp
                    val btnTop = by + (bannerH - btnH) / 2f
                    var cursorR = bx + bannerW - 8f * dp

                    // Close X
                    linkedCloseBtnRect.set(cursorR - closeW, btnTop, cursorR, btnTop + btnH)
                    val fmB = pLinkedBannerBtnTxt.fontMetrics
                    val btnTextY = btnTop + btnH / 2f - (fmB.ascent + fmB.descent) / 2f
                    pLinkedBannerTxt.textAlign = Paint.Align.CENTER
                    canvas.drawText("✕", linkedCloseBtnRect.centerX(), btnTextY, pLinkedBannerTxt)
                    pLinkedBannerTxt.textAlign = Paint.Align.LEFT
                    cursorR -= closeW + 4f * dp

                    // Profile button
                    linkedProfileBtnRect.set(cursorR - profW, btnTop, cursorR, btnTop + btnH)
                    canvas.drawRoundRect(linkedProfileBtnRect, btnH / 2f, btnH / 2f, pLinkedRefBadgeBg)
                    canvas.drawRoundRect(linkedProfileBtnRect, btnH / 2f, btnH / 2f, pLinkedRefBadgeBorder)
                    canvas.drawText(profLabel, linkedProfileBtnRect.centerX(), btnTextY, pLinkedRefBadgeTxt)
                    cursorR -= profW + 6f * dp

                    // Jump to Gen N primary button
                    linkedJumpBtnRect.set(cursorR - jumpW, btnTop, cursorR, btnTop + btnH)
                    canvas.drawRoundRect(linkedJumpBtnRect, btnH / 2f, btnH / 2f, pLinkedBannerBtnBg)
                    canvas.drawText(jumpLabel, linkedJumpBtnRect.centerX(), btnTextY, pLinkedBannerBtnTxt)
                } else {
                    linkedBannerRect.setEmpty()
                }
            } else {
                linkedBannerRect.setEmpty()
            }
        }
    }

    // ── Drawing: Horizontal Pedigree Tree (User Diagram Matching) ────
    private fun drawHorizontalPedigree(canvas: Canvas, cullLeft: Float, cullRight: Float, cullTop: Float, cullBottom: Float) {
        // 1. Draw Orthogonal Stepped Branch Connectors (Zero allocation with Frustum Culling!)
        for (i in 0 until precomputedPedigreeConnectors.size) {
            val c = precomputedPedigreeConnectors[i]
            val minCX = minOf(c.cX, c.pX)
            val maxCX = maxOf(c.cX, c.pX)
            val minCY = minOf(c.cY, c.pY)
            val maxCY = maxOf(c.cY, c.pY)
            if (maxCX < cullLeft || minCX > cullRight || maxCY < cullTop || minCY > cullBottom) continue

            sharedPedigreePath.reset()
            sharedPedigreePath.moveTo(c.cX, c.cY)
            sharedPedigreePath.lineTo(c.midX, c.cY)
            sharedPedigreePath.lineTo(c.midX, c.pY)
            sharedPedigreePath.lineTo(c.pX, c.pY)

            val linePaint = if (c.isFilled) pPedigreeLine else pPedigreeDashedLine
            canvas.drawPath(sharedPedigreePath, linePaint)
        }

        // 2. Draw Nodes with Frustum Culling
        for (i in 0 until pedigreeSlots.size) {
            val slot = pedigreeSlots[i]
            val cx = slot.cx
            val cy = slot.cy

            if (cx < cullLeft || cx > cullRight || cy < cullTop || cy > cullBottom) {
                continue
            }

            if (slot.person != null) {
                // Filled Person Node (Pedigree Ahnentafel layout)
                drawPedigreeNode(canvas, slot.person, cx, cy, slot.relationLabel)
            } else {
                // Dashed Unadded Ancestor Slot (matching reference image)
                canvas.drawCircle(cx, cy, NODE_RADIUS, pDashedCircle)
                if (!isViewerMode) {
                    canvas.drawText("+", cx, cy + pAddIcon.textSize / 3f, pDashedText)
                }

                // Labels
                canvas.drawText(slot.relationLabel, cx, cy + NODE_RADIUS + 34f, pDashedLabel)
                canvas.drawText("Name", cx, cy + NODE_RADIUS + 58f, pLastName)
            }
        }
    }

    // ── Drawing: Main Downward Tree & Concept A Medallions ────────────
    private fun drawMainTree(canvas: Canvas, isTraceMode: Boolean, cullLeft: Float, cullRight: Float, cullTop: Float, cullBottom: Float) {
        val res = gridResult

        // Precompute Linked Reference Focus Spotlight targets BEFORE drawing lines so unrelated branches softly dim!
        val linkedSpotlightOrigin = if (!isTraceMode && !isExportMode) activeLinkedOriginId else null
        val linkedTargetsMutable = mutableSetOf<String>()
        if (linkedSpotlightOrigin != null) {
            linkedTargetsMutable.add(linkedSpotlightOrigin)
            for (lr in precomputedLinkedRefs) {
                if (lr.spec.originPersonId == linkedSpotlightOrigin) {
                    linkedTargetsMutable.add(lr.spec.anchorParentId)
                    linkedTargetsMutable.addAll(lr.spec.childIds)
                }
            }
        }
        activeLinkedFocusTargets = linkedTargetsMutable
        val isLinkedSpotlightActive = linkedSpotlightOrigin != null && linkedTargetsMutable.isNotEmpty()

        // 0. Alternating Horizontal Generation Bands + Organize Mode Grid Column Guides
        if (res != null) {
            val bandLeft = minOf(0f, cullLeft)
            val bandRight = maxOf(canvasW, cullRight)
            for (g in 0..res.maxGenRow) {
                val bandTop = genRowTopY(g)
                val bandBot = bandTop + genRowHeight(g)
                if (bandBot < cullTop || bandTop > cullBottom) continue
                if (g % 2 == 1) {
                    canvas.drawRect(bandLeft, bandTop, bandRight, bandBot, pGenBandOdd)
                }
                canvas.drawLine(bandLeft, bandBot, bandRight, bandBot, pGenBandDivider)
            }

            if (isOrganizeMode && !isExportMode) {
                val maxSlot = (res.maxColSlot + 3f).toInt().coerceAtLeast(8)
                for (s in 0..maxSlot) {
                    val colX = MARGIN + RULER_GUTTER_W + (s + 0.5f) * SLOT_PITCH_X
                    if (colX < cullLeft || colX > cullRight) continue
                    canvas.drawLine(colX, maxOf(MARGIN, cullTop), colX, minOf(canvasH, cullBottom), pGridGuideLine)
                    canvas.drawText("C${s + 1}", colX, MARGIN - 8f * dp, pGridGuideText)
                }
            }

            // 0b. Row-Aware 2-Box Venn Overlap Highlight Frames Around Inline-Unfolded Merged Clans
            //     (Zero 3rd box! Gen-1 ancestors stay strictly disjoint while married bridge spouses & shared
            //      children naturally sit inside BOTH paternal & maternal boxes; unmarried partners stay outside!)
            for (bIdx in 0 until precomputedClanBoxes.size) {
                val cb = precomputedClanBoxes[bIdx]
                if (cb.maxX < cullLeft || cb.minX > cullRight || cb.maxY < cullTop || cb.minY > cullBottom) continue
                val isLeftSide = cb.box.attachSide == TreeGridLayoutEngine.WingSide.LEFT
                canvas.drawPath(cb.path, if (isLeftSide) pClanBoxLeftFill else pClanBoxFill)
                canvas.drawPath(cb.path, if (isLeftSide) pClanBoxLeftBorder else pClanBoxBorder)
                canvas.drawText(cb.headerText, cb.headerX, cb.headerY, if (isLeftSide) pClanBoxLeftLabel else pClanBoxLabel)
            }
        }

        // 0c. Outer Heritage Wing Frames Around Expanded Former / Late Spouses
        for (i in 0 until precomputedFormerExpandedWings.size) {
            val wing = precomputedFormerExpandedWings[i]
            if (wing.boxRight < cullLeft || wing.boxLeft > cullRight ||
                wing.boxBottom < cullTop || wing.boxTop > cullBottom
            ) {
                continue
            }
            tempWingRect.set(wing.boxLeft, wing.boxTop, wing.boxRight, wing.boxBottom)
            val cr = 14f * dp
            canvas.drawRoundRect(tempWingRect, cr, cr, pWingBoxFill)
            canvas.drawRoundRect(tempWingRect, cr, cr, pWingBoxBorder)
            canvas.drawText(
                wing.headerLabel,
                (wing.boxLeft + wing.boxRight) / 2f,
                wing.boxTop + 13f * dp,
                pWingHeaderText
            )
        }

        // 1. Marital Lines & Converging Union Hearts
        for (i in 0 until precomputedMaritalLines.size) {
            val m = precomputedMaritalLines[i]
            val minMY = minOf(m.leftY, m.rightY, m.archY ?: m.leftY) - 16f * dp
            val maxMY = maxOf(m.leftY, m.rightY) + 16f * dp
            if (m.rightX < cullLeft || m.leftX > cullRight || maxMY < cullTop || minMY > cullBottom) continue

            val isMaritalTrace = isTraceMode &&
                ((highlightIds.contains(m.primaryId) && highlightIds.contains(m.spouseId)) ||
                 (mrcaPersonIds.contains(m.primaryId) && mrcaPersonIds.contains(m.spouseId)))
            val isLensDimmedPair = !isTraceMode && activeBloodlineLens != "ALL" &&
                (cardDisplayCache[m.primaryId]?.isDimmedByLens == true) &&
                (cardDisplayCache[m.spouseId]?.isDimmedByLens == true)
            val isLinkedDimPair = isLinkedSpotlightActive &&
                m.primaryId !in activeLinkedFocusTargets &&
                m.spouseId !in activeLinkedFocusTargets

            val mPaint = when {
                isMaritalTrace -> pGoldPathLine
                (isTraceMode || isLensDimmedPair || isLinkedDimPair) && m.unionStyle == "WIDOWED" -> pSpouseLineWidowedDim
                (isTraceMode || isLensDimmedPair || isLinkedDimPair) && m.unionStyle == "ENDED" -> pSpouseLineEndedDim
                isTraceMode || isLensDimmedPair || isLinkedDimPair -> pSpouseLineDim
                m.unionStyle == "WIDOWED" -> pSpouseLineWidowed
                m.unionStyle == "ENDED" -> pSpouseLineEnded
                else -> pSpouseLine
            }

            if (m.archY != null) {
                sharedLinePath.reset()
                val startTop = m.leftY - MEDALLION_R - 2f * dp
                val endTop = m.rightY - MEDALLION_R - 2f * dp
                sharedLinePath.moveTo(m.leftX, startTop)
                sharedLinePath.lineTo(m.leftX, m.archY)
                sharedLinePath.lineTo(m.rightX, m.archY)
                sharedLinePath.lineTo(m.rightX, endTop)
                if (isMaritalTrace) canvas.drawPath(sharedLinePath, pGoldPathGlow)
                canvas.drawPath(sharedLinePath, mPaint)
            } else if (kotlin.math.abs(m.leftY - m.rightY) < 6f * dp) {
                if (isMaritalTrace) canvas.drawLine(m.leftX, m.y, m.rightX, m.y, pGoldPathGlow)
                canvas.drawLine(m.leftX, m.y, m.rightX, m.y, mPaint)
            } else {
                sharedLinePath.reset()
                sharedLinePath.moveTo(m.leftX, m.leftY)
                sharedLinePath.lineTo(m.pillMidX, m.leftY)
                sharedLinePath.lineTo(m.pillMidX, m.rightY)
                sharedLinePath.lineTo(m.rightX, m.rightY)
                if (isMaritalTrace) canvas.drawPath(sharedLinePath, pGoldPathGlow)
                canvas.drawPath(sharedLinePath, mPaint)
            }

            if (m.isMarried) {
                val mPillW = 24f * dp
                val mPillH = 18f * dp
                tempMaritalRect.set(m.pillMidX - mPillW / 2f, m.pillMidY - mPillH / 2f, m.pillMidX + mPillW / 2f, m.pillMidY + mPillH / 2f)
                val mBg = if ((isTraceMode && !isMaritalTrace) || isLensDimmedPair) pMaritalPillBgDim else pMaritalPillBg
                val mBorder = if (isMaritalTrace) pGoldHighlightBorder else if (isTraceMode || isLensDimmedPair) pMaritalPillBorderDim else pMaritalPillBorder
                val mTxt = if ((isTraceMode && !isMaritalTrace) || isLensDimmedPair) pMaritalPillTextDim else pMaritalPillText
                canvas.drawRoundRect(tempMaritalRect, mPillH / 2f, mPillH / 2f, mBg)
                canvas.drawRoundRect(tempMaritalRect, mPillH / 2f, mPillH / 2f, mBorder)
                if (m.unionStyle == "WIDOWED" || m.unionStyle == "ENDED") {
                    val pillGlyph = if (m.unionStyle == "WIDOWED") "†" else "×"
                    canvas.drawText(pillGlyph, m.pillMidX, m.pillMidY + 3.5f * dp, mTxt)
                } else {
                    val cx = m.pillMidX
                    val cy = m.pillMidY
                    val s = 4.5f * dp
                    sharedHeartPath.reset()
                    sharedHeartPath.moveTo(cx, cy + s * 0.92f)
                    sharedHeartPath.cubicTo(cx - s * 1.30f, cy + s * 0.12f, cx - s * 1.12f, cy - s * 1.05f, cx, cy - s * 0.35f)
                    sharedHeartPath.cubicTo(cx + s * 1.12f, cy - s * 1.05f, cx + s * 1.30f, cy + s * 0.12f, cx, cy + s * 0.92f)
                    sharedHeartPath.close()
                    pHeartFill.alpha = if ((isTraceMode && !isMaritalTrace) || isLensDimmedPair) 80 else 255
                    canvas.drawPath(sharedHeartPath, pHeartFill)
                }
            }
        }

        // 2. Orthogonal Parent Drop -> Horizontal Sibling Bus -> Child Medallion Drops & Genogram Twin V-Forks
        for (i in 0 until precomputedBuses.size) {
            val bus = precomputedBuses[i]
            val twinMinX = bus.twinForks.minOfOrNull { tf -> tf.childDrops.minOfOrNull { it.x } ?: tf.apexX } ?: bus.busLeft
            val twinMaxX = bus.twinForks.maxOfOrNull { tf -> tf.childDrops.maxOfOrNull { it.x } ?: tf.apexX } ?: bus.busRight
            val twinMaxY = bus.twinForks.maxOfOrNull { tf -> tf.childDrops.maxOfOrNull { it.targetY } ?: tf.apexY } ?: bus.yBus
            val minBusX = minOf(bus.dropX, bus.busLeft, bus.bridgeTargetX, twinMinX)
            val maxBusX = maxOf(bus.dropX, bus.busRight, bus.bridgeTargetX, twinMaxX)
            val minBusY = minOf(bus.dropStartY, bus.yBus, bus.bridgeStepY) - 22f * dp
            val maxBusY = maxOf(bus.dropStartY, bus.yBus, bus.bridgeStepY, bus.childDrops.maxOfOrNull { it.targetY } ?: bus.yBus, twinMaxY)
            if (maxBusX < cullLeft || minBusX > cullRight || maxBusY < cullTop || minBusY > cullBottom) continue

            val isParentOnTrace = isTraceMode && (
                highlightIds.contains(bus.primaryId) ||
                (bus.spouseId != null && highlightIds.contains(bus.spouseId)) ||
                bus.primaryId == mrcaPersonId ||
                bus.spouseId == mrcaPersonId ||
                mrcaPersonIds.contains(bus.primaryId) ||
                (bus.spouseId != null && mrcaPersonIds.contains(bus.spouseId))
            )
            val isParentDimmedByLens = !isTraceMode && activeBloodlineLens != "ALL" &&
                (cardDisplayCache[bus.primaryId]?.isDimmedByLens != false) &&
                (bus.spouseId == null || cardDisplayCache[bus.spouseId]?.isDimmedByLens != false)
            val allBusChildren = bus.childDrops + bus.twinForks.flatMap { it.childDrops }
            val allChildrenDimmedByLens = !isTraceMode && activeBloodlineLens != "ALL" &&
                allBusChildren.isNotEmpty() &&
                allBusChildren.all { cardDisplayCache[it.childId]?.isDimmedByLens == true }

            val isBusDimmedByLinked = isLinkedSpotlightActive &&
                bus.primaryId !in activeLinkedFocusTargets &&
                (bus.spouseId == null || bus.spouseId !in activeLinkedFocusTargets) &&
                allBusChildren.none { it.childId in activeLinkedFocusTargets }

            val busBasePaint = if (isTraceMode || isParentDimmedByLens || allChildrenDimmedByLens || isBusDimmedByLinked) pLineDim else pLine
            canvas.drawLine(bus.dropX, bus.dropStartY, bus.dropX, bus.yBus, busBasePaint)

            if (bus.busRight > bus.busLeft) {
                canvas.drawLine(bus.busLeft, bus.yBus, bus.busRight, bus.yBus, busBasePaint)
            }

            for (j in 0 until bus.childDrops.size) {
                val drop = bus.childDrops[j]
                val dropMinY = minOf(drop.yBus, drop.targetY)
                val dropMaxY = maxOf(drop.yBus, drop.targetY)
                if (drop.x < cullLeft || drop.x > cullRight || dropMaxY < cullTop || dropMinY > cullBottom) continue

                val isChildOnTrace = isTraceMode && (highlightIds.contains(drop.childId) || drop.childId == mrcaPersonId || mrcaPersonIds.contains(drop.childId))
                val isSegmentTrace = isParentOnTrace && isChildOnTrace
                val isChildLensDimmed = !isTraceMode && activeBloodlineLens != "ALL" &&
                    (cardDisplayCache[drop.childId]?.isDimmedByLens == true || isParentDimmedByLens)

                if (isSegmentTrace) {
                    sharedTracePath.reset()
                    sharedTracePath.moveTo(bus.dropX, bus.dropStartY)
                    sharedTracePath.lineTo(bus.dropX, bus.yBus)
                    sharedTracePath.lineTo(drop.x, bus.yBus)
                    sharedTracePath.lineTo(drop.x, drop.targetY)
                    canvas.drawPath(sharedTracePath, pGoldPathGlow)
                    canvas.drawPath(sharedTracePath, pGoldPathLine)
                } else {
                    val isDropDimmedByLinked = isLinkedSpotlightActive &&
                        drop.childId !in activeLinkedFocusTargets &&
                        bus.primaryId !in activeLinkedFocusTargets
                    val cLinePaint = when {
                        drop.isNonBiological -> if (isTraceMode || isChildLensDimmed || isDropDimmedByLinked) pLineAdoptiveDim else pLineAdoptive
                        isTraceMode || isChildLensDimmed || isDropDimmedByLinked -> pLineDim
                        else -> pLine
                    }
                    canvas.drawLine(drop.x, drop.yBus, drop.x, drop.targetY, cLinePaint)
                }
            }

            // Genogram Multiple-Birth V-Forks (/\ for Fraternal Twins/Triplets, A-crossbar for Identical Twins)
            for (tfIdx in 0 until bus.twinForks.size) {
                val tf = bus.twinForks[tfIdx]
                val allTwinsDimmed = isTraceMode || isParentDimmedByLens ||
                    (!isTraceMode && activeBloodlineLens != "ALL" && tf.childDrops.all { cardDisplayCache[it.childId]?.isDimmedByLens == true })
                val stemPaint = if (allTwinsDimmed) pTwinLineDim else pTwinLine

                // Shared stem from sibling bus down to the shared birth-event apex
                canvas.drawLine(tf.apexX, tf.yBus, tf.apexX, tf.apexY, stemPaint)

                // Diagonal diverging branches from shared apex to each twin/triplet medallion
                for (k in 0 until tf.childDrops.size) {
                    val drop = tf.childDrops[k]
                    val isChildOnTrace = isTraceMode && (highlightIds.contains(drop.childId) || drop.childId == mrcaPersonId || mrcaPersonIds.contains(drop.childId))
                    val isSegmentTrace = isParentOnTrace && isChildOnTrace
                    val isChildLensDimmed = !isTraceMode && activeBloodlineLens != "ALL" &&
                        (cardDisplayCache[drop.childId]?.isDimmedByLens == true || isParentDimmedByLens)

                    if (isSegmentTrace) {
                        sharedTracePath.reset()
                        sharedTracePath.moveTo(bus.dropX, bus.dropStartY)
                        sharedTracePath.lineTo(bus.dropX, bus.yBus)
                        sharedTracePath.lineTo(tf.apexX, tf.yBus)
                        sharedTracePath.lineTo(tf.apexX, tf.apexY)
                        sharedTracePath.lineTo(drop.x, drop.targetY)
                        canvas.drawPath(sharedTracePath, pGoldPathGlow)
                        canvas.drawPath(sharedTracePath, pGoldPathLine)
                    } else {
                        val branchPaint = if (isTraceMode || isChildLensDimmed) pTwinLineDim else pTwinLine
                        canvas.drawLine(tf.apexX, tf.apexY, drop.x, drop.targetY, branchPaint)
                    }
                }

                // Official Identical (Monozygotic) Twin Horizontal Crossbar connecting the outer V-fork legs
                if (tf.isIdentical && tf.childDrops.size >= 2) {
                    val leftDrop = tf.childDrops.first()
                    val rightDrop = tf.childDrops.last()
                    val frac = 0.50f
                    val crossLeftX = tf.apexX + (leftDrop.x - tf.apexX) * frac
                    val crossLeftY = tf.apexY + (leftDrop.targetY - tf.apexY) * frac
                    val crossRightX = tf.apexX + (rightDrop.x - tf.apexX) * frac
                    val crossRightY = tf.apexY + (rightDrop.targetY - tf.apexY) * frac
                    val crossY = (crossLeftY + crossRightY) / 2f
                    canvas.drawLine(crossLeftX, crossY, crossRightX, crossY, stemPaint)
                }

                // Shared Birth-Event Apex Dot
                val prevDotAlpha = pTwinApexDot.alpha
                pTwinApexDot.alpha = if (allTwinsDimmed) 85 else 255
                canvas.drawCircle(tf.apexX, tf.apexY, 4.0f * dp, pTwinApexDot)
                pTwinApexDot.alpha = prevDotAlpha

                // Restrained Twin / Identical Twins Pill neatly centered above the bus apex
                if (!allTwinsDimmed) {
                    val pillH = 14.5f * dp
                    val pillBot = tf.yBus - 4.5f * dp
                    val pillTop = pillBot - pillH
                    val halfW = maxOf(26f * dp, pTwinPillTxt.measureText(tf.label) / 2f + 6.5f * dp)
                    tempLensRect.set(tf.apexX - halfW, pillTop, tf.apexX + halfW, pillBot)
                    canvas.drawRoundRect(tempLensRect, pillH / 2f, pillH / 2f, pTwinPillBg)
                    canvas.drawRoundRect(tempLensRect, pillH / 2f, pillH / 2f, pTwinPillBorder)
                    val fm = pTwinPillTxt.fontMetrics
                    val txtY = (pillTop + pillBot) / 2f - (fm.ascent + fm.descent) / 2f
                    canvas.drawText(tf.label, tf.apexX, txtY, pTwinPillTxt)
                }
            }
        }

        // 2b. Official NSGC Double Parallel Solid Red Lines (══) for Pedigree Collapse / Prohibited Biological Unions
        val railHalfGapDraw = 2.4f * dp
        for (i in 0 until precomputedConsangUnions.size) {
            val cu = precomputedConsangUnions[i]
            if (cu.maxX < cullLeft || cu.minX > cullRight || cu.maxY < cullTop || cu.minY > cullBottom) continue

            val childOnTrace = isTraceMode && (highlightIds.contains(cu.childId) || cu.childId == mrcaPersonId || mrcaPersonIds.contains(cu.childId))
            val closeOnTrace = isTraceMode && (highlightIds.contains(cu.closeParentId) || cu.closeParentId == mrcaPersonId || mrcaPersonIds.contains(cu.closeParentId))
            val farOnTrace = isTraceMode && (highlightIds.contains(cu.farParentId) || cu.farParentId == mrcaPersonId || mrcaPersonIds.contains(cu.farParentId))
            val isUnionTrace = childOnTrace && (closeOnTrace || farOnTrace)
            val isLensDimmed = !isTraceMode && activeBloodlineLens != "ALL" &&
                (cardDisplayCache[cu.childId]?.isDimmedByLens == true) &&
                (cardDisplayCache[cu.closeParentId]?.isDimmedByLens == true) &&
                (cardDisplayCache[cu.farParentId]?.isDimmedByLens == true)
            val isDim = (isTraceMode && !isUnionTrace) || isLensDimmed

            val stemPaint = when {
                isUnionTrace -> pGoldPathLine
                isDim -> pLineConsangDim
                else -> pLineConsang
            }
            val railPaint = when {
                isUnionTrace -> pGoldPathLine
                isDim -> pLineConsangDim
                else -> pLineConsangRail
            }
            val glowPaint = if (isUnionTrace) pGoldPathGlow else pLineConsangGlow

            if (!cu.isHorizontalAdjacent) {
                // Crisp schematic overpass bridge cutout where the vertical red shaft glides over a horizontal family bus
                for (oi in 0 until cu.overpassCrossings.size) {
                    val (ox, oy) = cu.overpassCrossings[oi]
                    canvas.drawLine(ox, oy - 4.5f * dp, ox, oy + 4.5f * dp, pLineOverpassGap)
                    val rowAtCross = genRowAtY(oy)
                    if (rowAtCross >= 0 && (rowAtCross and 1) == 1) {
                        canvas.drawRect(ox - 5f * dp, oy - 4.5f * dp, ox + 5f * dp, oy + 4.5f * dp, pGenBandOdd)
                    }
                }
                if (!isDim) canvas.drawPath(cu.farDropPath, glowPaint)
                canvas.drawPath(cu.farDropPath, stemPaint)
                if (!isDim) canvas.drawPath(cu.closeDropPath, glowPaint)
                canvas.drawPath(cu.closeDropPath, stemPaint)
            }
            // Official NSGC Double Parallel Solid Red Bar (══) ONLY for true blood Pedigree Collapse;
            // 0%-blood Art. 38 statutory bars render a SINGLE solid red line (─) so ══ always means shared blood!
            if (cu.barMaxX > cu.barMinX + 1f) {
                if (!isDim) canvas.drawLine(cu.barMinX, cu.barY, cu.barMaxX, cu.barY, glowPaint)
                if (cu.isPedigreeCollapse) {
                    canvas.drawLine(cu.barMinX, cu.barY, cu.barMaxX, cu.barY, pLineConsangClear)
                    canvas.drawLine(cu.barMinX, cu.barY - railHalfGapDraw, cu.barMaxX, cu.barY - railHalfGapDraw, railPaint)
                    canvas.drawLine(cu.barMinX, cu.barY + railHalfGapDraw, cu.barMaxX, cu.barY + railHalfGapDraw, railPaint)
                } else {
                    canvas.drawLine(cu.barMinX, cu.barY, cu.barMaxX, cu.barY, stemPaint)
                }
            }
            // Single Solid Red Descent Stem dropping straight into child
            if (!isDim) canvas.drawPath(cu.descentPath, glowPaint)
            canvas.drawPath(cu.descentPath, stemPaint)
            // Mid-shaft origin pill (`Juan (Gen 1) ↓`) on compact direct 90° NSGC bloodline corridors
            val tagText = cu.originTagLabel
            if (!tagText.isNullOrBlank() && !isDim) {
                val tagH = 16.5f * dp
                val tagW = maxOf(64f * dp, pBioWarningBadgeTxt.measureText(tagText) + 14f * dp)
                tempClanPillRect.set(
                    cu.originTagX - tagW / 2f,
                    cu.originTagY - tagH / 2f,
                    cu.originTagX + tagW / 2f,
                    cu.originTagY + tagH / 2f
                )
                canvas.drawRoundRect(tempClanPillRect, tagH / 2f, tagH / 2f, pBioWarningBadgeBg)
                canvas.drawRoundRect(tempClanPillRect, tagH / 2f, tagH / 2f, pBioWarningBadgeBorder)
                val fmT = pBioWarningBadgeTxt.fontMetrics
                canvas.drawText(tagText, cu.originTagX, cu.originTagY - (fmT.ascent + fmT.descent) / 2f, pBioWarningBadgeTxt)
            }
        }

        // 2c. Secondary Solid Biological Co-Parent Connectors (unmarried / separated co-parents)
        for (i in 0 until precomputedSecondaryBioConnectors.size) {
            val sec = precomputedSecondaryBioConnectors[i]
            if (sec.maxX < cullLeft || sec.minX > cullRight || sec.maxY < cullTop || sec.minY > cullBottom) continue
            val isSecTrace = isTraceMode &&
                (highlightIds.contains(sec.parentId) || sec.parentId == mrcaPersonId || mrcaPersonIds.contains(sec.parentId)) &&
                (highlightIds.contains(sec.childId) || sec.childId == mrcaPersonId || mrcaPersonIds.contains(sec.childId))
            val isSecLensDim = !isTraceMode && activeBloodlineLens != "ALL" &&
                (cardDisplayCache[sec.childId]?.isDimmedByLens == true || cardDisplayCache[sec.parentId]?.isDimmedByLens == true)
            for (oi in 0 until sec.overpassCrossings.size) {
                val (ox, oy) = sec.overpassCrossings[oi]
                canvas.drawLine(ox, oy - 4.5f * dp, ox, oy + 4.5f * dp, pLineOverpassGap)
                val rowAtCross = genRowAtY(oy)
                if (rowAtCross >= 0 && (rowAtCross and 1) == 1) {
                    canvas.drawRect(ox - 5f * dp, oy - 4.5f * dp, ox + 5f * dp, oy + 4.5f * dp, pGenBandOdd)
                }
            }
            when {
                isSecTrace -> {
                    canvas.drawPath(sec.path, pGoldPathGlow)
                    canvas.drawPath(sec.path, pGoldPathLine)
                }
                sec.isProhibitedUnmarried -> {
                    if (!isTraceMode && !isSecLensDim) canvas.drawPath(sec.path, pLineConsangGlow)
                    canvas.drawPath(sec.path, if (isTraceMode || isSecLensDim) pLineConsangDim else pLineConsang)
                }
                else -> {
                    canvas.drawPath(sec.path, if (isTraceMode || isSecLensDim) pLineDim else pLine)
                }
            }
        }

        // 2d. Unmarried Co-Parent Unions (Prototype v3: NO ♥ heart, subtle "Unmarried" chip + Father Copper & Mother Teal drops!)
        for (i in 0 until precomputedUnmarriedUnions.size) {
            val uu = precomputedUnmarriedUnions[i]
            if (uu.maxX < cullLeft || uu.minX > cullRight || uu.maxY < cullTop || uu.minY > cullBottom) continue

            val fatherOnTrace = isTraceMode && (highlightIds.contains(uu.fatherId) || uu.fatherId == mrcaPersonId || mrcaPersonIds.contains(uu.fatherId))
            val motherOnTrace = isTraceMode && (highlightIds.contains(uu.motherId) || uu.motherId == mrcaPersonId || mrcaPersonIds.contains(uu.motherId))
            val anyChildOnTrace = isTraceMode && uu.childIds.any { highlightIds.contains(it) || it == mrcaPersonId || mrcaPersonIds.contains(it) }
            val fatherTrace = fatherOnTrace && anyChildOnTrace
            val motherTrace = motherOnTrace && anyChildOnTrace
            val isFatherLensDim = !isTraceMode && activeBloodlineLens != "ALL" &&
                cardDisplayCache[uu.fatherId]?.isDimmedByLens == true
            val isMotherLensDim = !isTraceMode && activeBloodlineLens != "ALL" &&
                cardDisplayCache[uu.motherId]?.isDimmedByLens == true

            if (uu.isProhibitedConsanguineous) {
                // Official NSGC Double Parallel Solid Red Bar (══) + Crimson (!) Badge + Red Descent Stem
                val isProhTrace = fatherTrace || motherTrace
                val isProhDim = (isTraceMode && !isProhTrace) ||
                    (isFatherLensDim && isMotherLensDim) ||
                    (isLinkedSpotlightActive && uu.fatherId !in activeLinkedFocusTargets && uu.motherId !in activeLinkedFocusTargets)
                val railP = when {
                    isProhTrace -> pGoldPathLine
                    isProhDim -> pLineConsangDim
                    else -> pLineConsangRail
                }
                val stemP = when {
                    isProhTrace -> pGoldPathLine
                    isProhDim -> pLineConsangDim
                    else -> pLineConsang
                }
                val glowP = if (isProhTrace) pGoldPathGlow else pLineConsangGlow
                if (uu.barMaxX > uu.barMinX + 1f) {
                    if (!isProhDim) canvas.drawLine(uu.barMinX, uu.chipCy, uu.barMaxX, uu.chipCy, glowP)
                    if (uu.isPedigreeCollapse) {
                        canvas.drawLine(uu.barMinX, uu.chipCy, uu.barMaxX, uu.chipCy, pLineConsangClear)
                        canvas.drawLine(uu.barMinX, uu.chipCy - railHalfGapDraw, uu.barMaxX, uu.chipCy - railHalfGapDraw, railP)
                        canvas.drawLine(uu.barMinX, uu.chipCy + railHalfGapDraw, uu.barMaxX, uu.chipCy + railHalfGapDraw, railP)
                    } else {
                        canvas.drawLine(uu.barMinX, uu.chipCy, uu.barMaxX, uu.chipCy, stemP)
                    }
                }
                if (!uu.isFolded) {
                    if (!isProhDim) canvas.drawPath(uu.fatherPath, glowP)
                    canvas.drawPath(uu.fatherPath, stemP)
                }
                val badgeR = 9.5f * dp
                val prevBgA = pBioWarningBadgeBg.alpha
                val prevBdA = pBioWarningBadgeBorder.alpha
                val prevTxA = pBioWarningBadgeTxt.alpha
                if (isProhDim) {
                    pBioWarningBadgeBg.alpha = 90
                    pBioWarningBadgeBorder.alpha = 90
                    pBioWarningBadgeTxt.alpha = 90
                }
                canvas.drawCircle(uu.chipCx, uu.chipCy, badgeR, pBioWarningBadgeBg)
                canvas.drawCircle(uu.chipCx, uu.chipCy, badgeR, pBioWarningBadgeBorder)
                val fmW = pBioWarningBadgeTxt.fontMetrics
                canvas.drawText("!", uu.chipCx, uu.chipCy - (fmW.ascent + fmW.descent) / 2f, pBioWarningBadgeTxt)
                pBioWarningBadgeBg.alpha = prevBgA
                pBioWarningBadgeBorder.alpha = prevBdA
                pBioWarningBadgeTxt.alpha = prevTxA
                continue
            }

            if (!uu.isFolded) {
                // Father's biological drop (Warm Copper)
                when {
                    fatherTrace -> {
                        canvas.drawPath(uu.fatherPath, pGoldPathGlow)
                        canvas.drawPath(uu.fatherPath, pGoldPathLine)
                    }
                    isTraceMode || isFatherLensDim -> canvas.drawPath(uu.fatherPath, pLineDim)
                    else -> canvas.drawPath(uu.fatherPath, pUnmarriedFatherLine)
                }

                // Mother's biological drop (Heritage Teal)
                when {
                    motherTrace -> {
                        canvas.drawPath(uu.motherPath, pGoldPathGlow)
                        canvas.drawPath(uu.motherPath, pGoldPathLine)
                    }
                    isTraceMode || isMotherLensDim -> canvas.drawPath(uu.motherPath, pLineDim)
                    else -> canvas.drawPath(uu.motherPath, pUnmarriedMotherLine)
                }

                // Multi-child sibling bus below junction dot (if parents share 2+ children)
                uu.childBusPath?.let { busP ->
                    when {
                        fatherTrace || motherTrace -> {
                            canvas.drawPath(busP, pGoldPathGlow)
                            canvas.drawPath(busP, pGoldPathLine)
                        }
                        isTraceMode || (isFatherLensDim && isMotherLensDim) -> canvas.drawPath(busP, pLineDim)
                        else -> canvas.drawPath(busP, pLine)
                    }
                }

                // Gold convergence pip at the biological junction
                if (!isTraceMode || fatherTrace || motherTrace) {
                    canvas.drawCircle(uu.joinX, uu.joinY, 3.6f * dp, pUnmarriedDotFill)
                }
            }

            // Subtle "Unmarried" chip centered between the two parents (ZERO ♥ heart, ZERO marriage line!)
            tempClanPillRect.set(
                uu.chipCx - uu.chipW / 2f,
                uu.chipCy - uu.chipH / 2f,
                uu.chipCx + uu.chipW / 2f,
                uu.chipCy + uu.chipH / 2f
            )
            val prevChipBgAlpha = pUnmarriedChipBg.alpha
            val prevChipBorderAlpha = pUnmarriedChipBorder.alpha
            val prevChipTextAlpha = pUnmarriedChipText.alpha
            if ((isTraceMode && !fatherTrace && !motherTrace) ||
                (isLinkedSpotlightActive && uu.fatherId !in activeLinkedFocusTargets && uu.motherId !in activeLinkedFocusTargets)
            ) {
                pUnmarriedChipBg.alpha = 90
                pUnmarriedChipBorder.alpha = 90
                pUnmarriedChipText.alpha = 90
            }
            val cr = uu.chipH / 2f
            canvas.drawRoundRect(tempClanPillRect, cr, cr, pUnmarriedChipBg)
            canvas.drawRoundRect(tempClanPillRect, cr, cr, pUnmarriedChipBorder)
            canvas.drawText("Unmarried", uu.chipCx, uu.chipCy + 3.0f * dp, pUnmarriedChipText)
            pUnmarriedChipBg.alpha = prevChipBgAlpha
            pUnmarriedChipBorder.alpha = prevChipBorderAlpha
            pUnmarriedChipText.alpha = prevChipTextAlpha
        }

        // 2e. Zero-Crossing Linked Reference Connectors (NSGC Horizontal Double Solid Red Bar ══ OR Unmarried Biological Pair)
        for (i in 0 until precomputedLinkedRefs.size) {
            val lr = precomputedLinkedRefs[i]
            if (lr.maxX < cullLeft || lr.minX > cullRight || lr.maxY < cullTop || lr.minY > cullBottom) continue

            val originOnTrace = isTraceMode && (highlightIds.contains(lr.spec.originPersonId) || lr.spec.originPersonId == mrcaPersonId || mrcaPersonIds.contains(lr.spec.originPersonId))
            val anchorOnTrace = isTraceMode && (highlightIds.contains(lr.spec.anchorParentId) || lr.spec.anchorParentId == mrcaPersonId || mrcaPersonIds.contains(lr.spec.anchorParentId))
            val anyChildOnTrace = isTraceMode && lr.spec.childIds.any { highlightIds.contains(it) || it == mrcaPersonId || mrcaPersonIds.contains(it) }
            val isRefTrace = anyChildOnTrace && (originOnTrace || anchorOnTrace)
            val isRefLensDim = !isTraceMode && activeBloodlineLens != "ALL" &&
                (cardDisplayCache[lr.spec.originPersonId]?.isDimmedByLens == true) &&
                (cardDisplayCache[lr.spec.anchorParentId]?.isDimmedByLens == true)
            val isRefLinkedDim = isLinkedSpotlightActive && lr.spec.originPersonId != linkedSpotlightOrigin
            val isDim = (isTraceMode && !isRefTrace) || isRefLensDim || isRefLinkedDim

            val isMarriedPartnerRef = lr.spec.isPartnerMarriageRef && lr.spec.partnerMarriageStatus != "UNMARRIED"
            if (lr.spec.isConsanguineous) {
                val stemPaint = when {
                    isRefTrace -> pGoldPathLine
                    isDim -> pLineConsangDim
                    else -> pLineConsang
                }
                val railPaint = when {
                    isRefTrace -> pGoldPathLine
                    isDim -> pLineConsangDim
                    else -> pLineConsangRail
                }
                val glowPaint = if (isRefTrace) pGoldPathGlow else pLineConsangGlow
                if (lr.barMaxX > lr.barMinX + 1f) {
                    if (!isDim) canvas.drawLine(lr.barMinX, lr.barY, lr.barMaxX, lr.barY, glowPaint)
                    if (lr.spec.isPedigreeCollapse) {
                        canvas.drawLine(lr.barMinX, lr.barY, lr.barMaxX, lr.barY, pLineConsangClear)
                        canvas.drawLine(lr.barMinX, lr.barY - railHalfGapDraw, lr.barMaxX, lr.barY - railHalfGapDraw, railPaint)
                        canvas.drawLine(lr.barMinX, lr.barY + railHalfGapDraw, lr.barMaxX, lr.barY + railHalfGapDraw, railPaint)
                    } else {
                        canvas.drawLine(lr.barMinX, lr.barY, lr.barMaxX, lr.barY, stemPaint)
                    }
                }
                if (!isDim) canvas.drawPath(lr.descentPath, glowPaint)
                canvas.drawPath(lr.descentPath, stemPaint)
            } else if (isMarriedPartnerRef) {
                // Intact dense-tree Partner Reference Marriage Bar (`[Son 2 ♥ Wife 2 (↗ G1)]`)
                val mStyle = lr.spec.partnerMarriageStatus
                val mPaint = when {
                    isRefTrace -> pGoldPathLine
                    isDim && mStyle == "WIDOWED" -> pSpouseLineWidowedDim
                    isDim && mStyle == "ENDED" -> pSpouseLineEndedDim
                    isDim -> pSpouseLineDim
                    mStyle == "WIDOWED" -> pSpouseLineWidowed
                    mStyle == "ENDED" -> pSpouseLineEnded
                    else -> pSpouseLine
                }
                if (lr.barMaxX > lr.barMinX + 1f) {
                    if (isRefTrace) canvas.drawLine(lr.barMinX, lr.barY, lr.barMaxX, lr.barY, pGoldPathGlow)
                    canvas.drawLine(lr.barMinX, lr.barY, lr.barMaxX, lr.barY, mPaint)
                }
                val bioDropPaint = if (isRefTrace) pGoldPathLine else if (isDim) pLineDim else pLine
                if (isRefTrace) canvas.drawPath(lr.descentPath, pGoldPathGlow)
                canvas.drawPath(lr.descentPath, bioDropPaint)

                // Gold ♥ (or †/×) marital pill centered cleanly between interior spouse & Partner Reference Card
                val mPillW = 24f * dp
                val mPillH = 18f * dp
                tempMaritalRect.set(lr.chipCx - mPillW / 2f, lr.chipCy - mPillH / 2f, lr.chipCx + mPillW / 2f, lr.chipCy + mPillH / 2f)
                val mBg = if (isDim) pMaritalPillBgDim else pMaritalPillBg
                val mBorder = if (isRefTrace) pGoldHighlightBorder else if (isDim) pMaritalPillBorderDim else pMaritalPillBorder
                val mTxt = if (isDim) pMaritalPillTextDim else pMaritalPillText
                canvas.drawRoundRect(tempMaritalRect, mPillH / 2f, mPillH / 2f, mBg)
                canvas.drawRoundRect(tempMaritalRect, mPillH / 2f, mPillH / 2f, mBorder)
                if (mStyle == "WIDOWED" || mStyle == "ENDED") {
                    canvas.drawText(if (mStyle == "WIDOWED") "†" else "×", lr.chipCx, lr.chipCy + 3.5f * dp, mTxt)
                } else {
                    val hx = lr.chipCx
                    val hy = lr.chipCy
                    val hs = 4.5f * dp
                    sharedHeartPath.reset()
                    sharedHeartPath.moveTo(hx, hy + hs * 0.92f)
                    sharedHeartPath.cubicTo(hx - hs * 1.30f, hy + hs * 0.12f, hx - hs * 1.12f, hy - hs * 1.05f, hx, hy - hs * 0.35f)
                    sharedHeartPath.cubicTo(hx + hs * 1.12f, hy - hs * 1.05f, hx + hs * 1.30f, hy + hs * 0.12f, hx, hy + hs * 0.92f)
                    sharedHeartPath.close()
                    pHeartFill.alpha = if (isDim) 80 else 255
                    canvas.drawPath(sharedHeartPath, pHeartFill)
                }
            } else {
                // Non-consanguineous unmarried co-parent pair: subtle dotted tether + "Unmarried" chip + official solid bio lines
                if (lr.barMaxX > lr.barMinX + 1f) {
                    val prevTA = pLinkedUnmarriedTether.alpha
                    if (isDim) pLinkedUnmarriedTether.alpha = 55
                    canvas.drawLine(lr.barMinX, lr.barY, lr.barMaxX, lr.barY, pLinkedUnmarriedTether)
                    pLinkedUnmarriedTether.alpha = prevTA
                }
                if (lr.spec.childIds.isNotEmpty() && !lr.spec.isFolded) {
                    val bioPaint = when {
                        isRefTrace -> pGoldPathLine
                        isDim -> pLineDim
                        else -> pUnmarriedFatherLine
                    }
                    if (isRefTrace) {
                        canvas.drawPath(lr.anchorDropPath, pGoldPathGlow)
                        canvas.drawPath(lr.refDropPath, pGoldPathGlow)
                    }
                    canvas.drawPath(lr.anchorDropPath, bioPaint)
                    canvas.drawPath(lr.refDropPath, bioPaint)
                    lr.childBusPath?.let { bp ->
                        if (isRefTrace) canvas.drawPath(bp, pGoldPathGlow)
                        canvas.drawPath(bp, bioPaint)
                    }
                    if (!isDim) {
                        canvas.drawCircle(lr.joinX, lr.joinY, 3.6f * dp, pUnmarriedDotFill)
                    }
                }
                if (lr.chipW > 1f) {
                    tempClanPillRect.set(
                        lr.chipCx - lr.chipW / 2f,
                        lr.chipCy - lr.chipH / 2f,
                        lr.chipCx + lr.chipW / 2f,
                        lr.chipCy + lr.chipH / 2f
                    )
                    val prevBg = pUnmarriedChipBg.alpha
                    val prevBd = pUnmarriedChipBorder.alpha
                    val prevTx = pUnmarriedChipText.alpha
                    if (isDim) {
                        pUnmarriedChipBg.alpha = 85
                        pUnmarriedChipBorder.alpha = 85
                        pUnmarriedChipText.alpha = 85
                    }
                    val cr = lr.chipH / 2f
                    canvas.drawRoundRect(tempClanPillRect, cr, cr, pUnmarriedChipBg)
                    canvas.drawRoundRect(tempClanPillRect, cr, cr, pUnmarriedChipBorder)
                    canvas.drawText("Unmarried", lr.chipCx, lr.chipCy + 3.0f * dp, pUnmarriedChipText)
                    pUnmarriedChipBg.alpha = prevBg
                    pUnmarriedChipBorder.alpha = prevBd
                    pUnmarriedChipText.alpha = prevTx
                }
            }
        }

        // 2e-cgm. Adaptive Direction D Compact Cross-Gen Gold ♥ Marriage Corridors (Zero-Clone 90° Orthogonal)
        for (i in 0 until precomputedCrossGenMarriages.size) {
            val cgm = precomputedCrossGenMarriages[i]
            if (cgm.maxX < cullLeft || cgm.minX > cullRight || cgm.maxY < cullTop || cgm.minY > cullBottom) continue
            val uTrace = isTraceMode && (highlightIds.contains(cgm.spec.upperSpouseId) || cgm.spec.upperSpouseId == mrcaPersonId || mrcaPersonIds.contains(cgm.spec.upperSpouseId))
            val lTrace = isTraceMode && (highlightIds.contains(cgm.spec.lowerSpouseId) || cgm.spec.lowerSpouseId == mrcaPersonId || mrcaPersonIds.contains(cgm.spec.lowerSpouseId))
            val anyKidTrace = isTraceMode && cgm.spec.sharedChildIds.any { highlightIds.contains(it) || it == mrcaPersonId || mrcaPersonIds.contains(it) }
            val isCgmTrace = (uTrace && lTrace) || (anyKidTrace && (uTrace || lTrace))
            val isLensDim = !isTraceMode && activeBloodlineLens != "ALL" &&
                cardDisplayCache[cgm.spec.upperSpouseId]?.isDimmedByLens == true &&
                cardDisplayCache[cgm.spec.lowerSpouseId]?.isDimmedByLens == true
            val isDim = (isTraceMode && !isCgmTrace) || isLensDim ||
                (isLinkedSpotlightActive && cgm.spec.upperSpouseId !in activeLinkedFocusTargets && cgm.spec.lowerSpouseId !in activeLinkedFocusTargets)

            val mStyle = cgm.spec.marriageStatus
            val mPaint = when {
                isCgmTrace -> pGoldPathLine
                isDim && mStyle == "WIDOWED" -> pSpouseLineWidowedDim
                isDim && mStyle == "ENDED" -> pSpouseLineEndedDim
                isDim -> pSpouseLineDim
                mStyle == "WIDOWED" -> pSpouseLineWidowed
                mStyle == "ENDED" -> pSpouseLineEnded
                else -> pSpouseLine
            }
            if (isCgmTrace) canvas.drawPath(cgm.marriagePath, pGoldPathGlow)
            canvas.drawPath(cgm.marriagePath, mPaint)

            val kidPaint = if (isCgmTrace) pGoldPathLine else if (isDim) pLineDim else pLine
            for (kPath in cgm.childDescentPaths) {
                if (isCgmTrace) canvas.drawPath(kPath, pGoldPathGlow)
                canvas.drawPath(kPath, kidPaint)
            }

            // Gold ♥ (or †/×) badge beside lowerSpouse (Pedro / Carlo)
            if (cgm.spec.isLegallyMarried) {
                val mPillW = 24f * dp
                val mPillH = 18f * dp
                tempMaritalRect.set(
                    cgm.heartCenterX - mPillW / 2f,
                    cgm.heartCenterY - mPillH / 2f,
                    cgm.heartCenterX + mPillW / 2f,
                    cgm.heartCenterY + mPillH / 2f
                )
                val mBg = if (isDim) pMaritalPillBgDim else pMaritalPillBg
                val mBorder = if (isCgmTrace) pGoldHighlightBorder else if (isDim) pMaritalPillBorderDim else pMaritalPillBorder
                val mTxt = if (isDim) pMaritalPillTextDim else pMaritalPillText
                canvas.drawRoundRect(tempMaritalRect, mPillH / 2f, mPillH / 2f, mBg)
                canvas.drawRoundRect(tempMaritalRect, mPillH / 2f, mPillH / 2f, mBorder)
                if (mStyle == "WIDOWED" || mStyle == "ENDED") {
                    canvas.drawText(if (mStyle == "WIDOWED") "†" else "×", cgm.heartCenterX, cgm.heartCenterY + 3.5f * dp, mTxt)
                } else {
                    val hx = cgm.heartCenterX
                    val hy = cgm.heartCenterY
                    val hs = 4.5f * dp
                    sharedHeartPath.reset()
                    sharedHeartPath.moveTo(hx, hy + hs * 0.92f)
                    sharedHeartPath.cubicTo(hx - hs * 1.30f, hy + hs * 0.12f, hx - hs * 1.12f, hy - hs * 1.05f, hx, hy - hs * 0.35f)
                    sharedHeartPath.cubicTo(hx + hs * 1.12f, hy - hs * 1.05f, hx + hs * 1.30f, hy + hs * 0.12f, hx, hy + hs * 0.92f)
                    sharedHeartPath.close()
                    pHeartFill.alpha = if (isDim) 80 else 255
                    canvas.drawPath(sharedHeartPath, pHeartFill)
                }
            }

            // Crisp unpierced "♥ Married to Pedro (G2)" pill along horizontal corridor track
            tempClanPillRect.set(
                cgm.pillCenterX - cgm.pillW / 2f,
                cgm.pillCenterY - cgm.pillH / 2f,
                cgm.pillCenterX + cgm.pillW / 2f,
                cgm.pillCenterY + cgm.pillH / 2f
            )
            val prevBgA = pLinkedRefBadgeBg.alpha
            val prevBdA = pLinkedRefBadgeBorder.alpha
            val prevTxA = pLinkedRefBadgeTxt.alpha
            if (isDim) {
                pLinkedRefBadgeBg.alpha = 85
                pLinkedRefBadgeBorder.alpha = 85
                pLinkedRefBadgeTxt.alpha = 85
            }
            val cr = cgm.pillH / 2f
            canvas.drawRoundRect(tempClanPillRect, cr, cr, pLinkedRefBadgeBg)
            canvas.drawRoundRect(tempClanPillRect, cr, cr, pLinkedRefBadgeBorder)
            val fmCgm = pLinkedRefBadgeTxt.fontMetrics
            val txtBaseline = cgm.pillCenterY - (fmCgm.ascent + fmCgm.descent) / 2f
            if (cgm.spec.isLegallyMarried) {
                val txtW = pLinkedRefBadgeTxt.measureText(cgm.pillLabel)
                val iconGap = 5f * dp
                val iconW = 7f * dp
                val contentStartX = cgm.pillCenterX - (iconW + iconGap + txtW) / 2f
                val hx = contentStartX + iconW / 2f
                val hy = cgm.pillCenterY
                val hs = 3.2f * dp
                sharedHeartPath.reset()
                sharedHeartPath.moveTo(hx, hy + hs * 0.92f)
                sharedHeartPath.cubicTo(hx - hs * 1.30f, hy + hs * 0.12f, hx - hs * 1.12f, hy - hs * 1.05f, hx, hy - hs * 0.35f)
                sharedHeartPath.cubicTo(hx + hs * 1.12f, hy - hs * 1.05f, hx + hs * 1.30f, hy + hs * 0.12f, hx, hy + hs * 0.92f)
                sharedHeartPath.close()
                pHeartFill.alpha = if (isDim) 85 else 255
                canvas.drawPath(sharedHeartPath, pHeartFill)
                canvas.drawText(cgm.pillLabel, contentStartX + iconW + iconGap + txtW / 2f, txtBaseline, pLinkedRefBadgeTxt)
            } else {
                canvas.drawText(cgm.pillLabel, cgm.pillCenterX, txtBaseline, pLinkedRefBadgeTxt)
            }
            pLinkedRefBadgeBg.alpha = prevBgA
            pLinkedRefBadgeBorder.alpha = prevBdA
            pLinkedRefBadgeTxt.alpha = prevTxA
        }

        // 2f. Formal 90° Stepped Legal Adoptive (RA 11642) Paths (drawn BEFORE nodes & unified cutouts so opaque
        //     kinship pills sit cleanly above departing shoulder stems and ALL 4 crossing combos get crisp cutouts!)
        val focusId = adoptiveFocusPersonId
        if (mode == "MAIN" && precomputedRoutedAdoptives.isNotEmpty() && !isTraceMode) {
            val prevArcAlpha = pAdoptiveFocusArc.alpha
            val prevGlowAlpha = pAdoptiveFocusArcGlow.alpha
            for (i in 0 until precomputedRoutedAdoptives.size) {
                val ra = precomputedRoutedAdoptives[i]
                if (ra.maxX < cullLeft || ra.minX > cullRight || ra.maxY < cullTop || ra.minY > cullBottom) continue
                val arc = ra.arc
                val isFocusedArc = focusId != null && (
                    arc.primaryAdopterId == focusId ||
                        arc.coAdopterId == focusId ||
                        arc.childId == focusId
                    )
                val isDimmedArc = focusId != null && !isFocusedArc
                if (isFocusedArc) {
                    pAdoptiveFocusArcGlow.alpha = prevGlowAlpha
                    pAdoptiveFocusArc.alpha = 255
                    canvas.drawPath(ra.path, pAdoptiveFocusArcGlow)
                } else if (isDimmedArc) {
                    pAdoptiveFocusArc.alpha = 70
                } else {
                    pAdoptiveFocusArc.alpha = 230
                }
                if (ra.hasBottomCollar) {
                    val collarPaint = if (isDimmedArc) pLineDim else pLine
                    if (ra.collarNeedsCenterStub) {
                        canvas.drawLine(ra.collarFromX, ra.collarStubTopY, ra.collarFromX, ra.collarY, collarPaint)
                    }
                    canvas.drawLine(ra.collarFromX, ra.collarY, ra.startDotX, ra.collarY, collarPaint)
                }
                canvas.drawPath(ra.path, pAdoptiveFocusArc)
            }
            pAdoptiveFocusArc.alpha = prevArcAlpha
            pAdoptiveFocusArcGlow.alpha = prevGlowAlpha
        }

        // 2g. Unified Crisp "Not Connected" Overpass Cutouts across ALL 4 Crossing Combinations
        //     (Bio×Bio, BioH×AdoptV, AdoptH×BioV, AND AdoptH×AdoptV!)
        if (!isTraceMode) {
            for (gi in 0 until precomputedCrossingGaps.size) {
                val gap = precomputedCrossingGaps[gi]
                if (gap.x + 8f * dp < cullLeft || gap.x - 8f * dp > cullRight ||
                    gap.y + 8f * dp < cullTop || gap.y - 8f * dp > cullBottom
                ) continue
                val rowAtCross = genRowAtY(gap.y)
                canvas.drawLine(gap.x - 5.5f * dp, gap.y, gap.x + 5.5f * dp, gap.y, pLineOverpassGap)
                if (rowAtCross >= 0 && (rowAtCross and 1) == 1) {
                    canvas.drawRect(gap.x - 5.5f * dp, gap.y - 5.0f * dp, gap.x + 5.5f * dp, gap.y + 5.0f * dp, pGenBandOdd)
                }
                val vertPaint = when {
                    gap.isAdoptiveVertical -> pAdoptiveVerticalBridge
                    gap.isConsangVertical -> pLineConsang
                    gap.isCrossGenMarriageVertical -> pSpouseLine
                    else -> pLine
                }
                canvas.drawLine(gap.x, gap.y - 5.2f * dp, gap.x, gap.y + 5.2f * dp, vertPaint)
            }
        }

        if (isOrganizeMode) {
            for (handle in waypointHandles) {
                canvas.drawCircle(handle.x, handle.y, 11f * dp, pWaypointGlow)
                canvas.drawCircle(handle.x, handle.y, 7f * dp, pWaypointInner)
                canvas.drawCircle(handle.x, handle.y, 7f * dp, pWaypointBorder)
                canvas.drawCircle(handle.x, handle.y, 2.5f * dp, pWaypointPip)
            }
        }

        // 3. Downward Branch Collapse (+N / -) Toggles
        for (i in 0 until precomputedFoldBubbles.size) {
            val fb = precomputedFoldBubbles[i]
            if (fb.cx + fb.w < cullLeft || fb.cx - fb.w > cullRight || fb.cy + fb.h < cullTop || fb.cy - fb.h > cullBottom) continue
            tempFoldRect.set(fb.cx - fb.w / 2f, fb.cy - fb.h / 2f, fb.cx + fb.w / 2f, fb.cy + fb.h / 2f)
            val cr = fb.h / 2f
            canvas.drawRoundRect(tempFoldRect, cr, cr, if (fb.isFolded) pFoldBubbleBg else pFoldBubbleOpenBg)
            canvas.drawRoundRect(tempFoldRect, cr, cr, if (fb.isFolded) pFoldBubbleBorder else pFoldBubbleOpenBorder)
            canvas.drawText(fb.label, fb.cx, fb.cy + 3.2f * dp, if (fb.isFolded) pFoldBubbleText else pFoldBubbleOpenText)
        }

        // Precompute Guardrail 1 Focused Arc participants before rendering nodes
        val adoptiveArcPairs = mutableListOf<Pair<String, String>>()
        val focusTargetsMutable = mutableSetOf<String>()
        if (mode == "MAIN" && focusId != null && !isTraceMode) {
            val focusPerson = displayPersons.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, focusId) }
            if (focusPerson != null) {
                focusPerson.allAdoptiveParentIds().forEach { apId ->
                    if (posMap.containsKey(apId)) {
                        adoptiveArcPairs.add(apId to focusPerson.id)
                        focusTargetsMutable.add(apId)
                        focusTargetsMutable.add(focusPerson.id)
                        focusTargetsMutable.addAll(focusPerson.allBiologicalParentIds())
                    }
                }
                displayPersons.forEach { child ->
                    if (child.hasAdoptiveParent(focusPerson.id) && posMap.containsKey(child.id)) {
                        adoptiveArcPairs.add(focusPerson.id to child.id)
                        focusTargetsMutable.add(focusPerson.id)
                        focusTargetsMutable.add(child.id)
                        focusTargetsMutable.addAll(child.allBiologicalParentIds())
                    }
                }
            }
        }
        activeAdoptiveFocusTargets = focusTargetsMutable

        // 4. Heritage Medallions & Captions (strict Viewport Culling)
        if (res != null) {
            for (i in 0 until res.nodes.size) {
                val gn = res.nodes[i]
                val p = gn.person
                val pos = posMap[p.id] ?: continue
                if (pos.x + CARD_W < cullLeft || pos.x - CARD_W > cullRight ||
                    pos.y + CARD_H < cullTop || pos.y - CARD_H > cullBottom
                ) {
                    continue
                }
                val isMrca = p.id == mrcaPersonId || mrcaPersonIds.contains(p.id)
                val isOnPath = highlightIds.contains(p.id) || isMrca
                drawPersonCard(canvas, p, pos.x, pos.y, isTraceMode, isOnPath, isMrca, gn.colorRole)

                if (mode == "MAIN" && (!isTraceMode || isOnPath) && !isExportMode && !isViewerMode) {
                    val btnX = addBtnCenterX(pos.x)
                    val btnY = addBtnCenterY(pos.y)
                    val isNodeDimmed = (isTraceMode && !isOnPath) ||
                        (!isTraceMode && cardDisplayCache[p.id]?.isDimmedByLens == true)
                    val prevBtnAlpha = pAddBtn.alpha
                    val prevBorderAlpha = pAddBtnBorder.alpha
                    val prevIconAlpha = pAddIcon.alpha
                    if (isNodeDimmed) {
                        pAddBtn.alpha = 90
                        pAddBtnBorder.alpha = 190
                        pAddIcon.alpha = 160
                    }
                    canvas.drawCircle(btnX, btnY, ADD_BTN_R, pAddBtn)
                    canvas.drawCircle(btnX, btnY, ADD_BTN_R, pAddBtnBorder)
                    canvas.drawText("+", btnX, btnY + 3.8f * dp, pAddIcon)
                    pAddBtn.alpha = prevBtnAlpha
                    pAddBtnBorder.alpha = prevBorderAlpha
                    pAddIcon.alpha = prevIconAlpha
                }
            }
        }

        // 4b. Zero-Crossing Linked Reference Medallions (Dashed Ring + "↗ Gen N" Pill Badge)
        for (i in 0 until precomputedLinkedRefs.size) {
            val lr = precomputedLinkedRefs[i]
            if (lr.cx + CARD_W < cullLeft || lr.cx - CARD_W > cullRight ||
                lr.cy + CARD_H < cullTop || lr.cy - CARD_H > cullBottom
            ) continue
            drawLinkedReferenceCard(canvas, lr, isTraceMode, linkedSpotlightOrigin)
        }

        // 4c. Direction 1: Clean Obstacle-Free Tap-to-Trace Solid Glowing Gold Arc (ONLY when spotlight active!)
        if (linkedSpotlightOrigin != null && !isTraceMode && !isExportMode) {
            drawCleanLinkedTraceArcs(canvas, linkedSpotlightOrigin)
        }

        // 4d. Crisp Legal Adoptive (RA 11642) Rim Anchor Dots & Unpierced Channel Pills (drawn on top of rims!)
        if (mode == "MAIN" && precomputedRoutedAdoptives.isNotEmpty() && !isTraceMode) {
            val prevDotAlpha = pAdoptiveAnchorDot.alpha
            val prevPillBgAlpha = pAdoptiveArcPillBg.alpha
            val prevPillBorderAlpha = pAdoptiveArcPillBorder.alpha
            val prevPillTxtAlpha = pAdoptiveArcPillTxt.alpha

            for (i in 0 until precomputedRoutedAdoptives.size) {
                val ra = precomputedRoutedAdoptives[i]
                if (ra.maxX < cullLeft || ra.minX > cullRight || ra.maxY < cullTop || ra.minY > cullBottom) continue
                val arc = ra.arc
                val isFocusedArc = focusId != null && (
                    arc.primaryAdopterId == focusId ||
                        arc.coAdopterId == focusId ||
                        arc.childId == focusId
                    )
                val isDimmedArc = focusId != null && !isFocusedArc

                if (isFocusedArc) {
                    pAdoptiveAnchorDot.alpha = 255
                    pAdoptiveArcPillBg.alpha = 255
                    pAdoptiveArcPillBorder.alpha = 255
                    pAdoptiveArcPillTxt.alpha = 255
                } else if (isDimmedArc) {
                    pAdoptiveAnchorDot.alpha = 80
                    pAdoptiveArcPillBg.alpha = 100
                    pAdoptiveArcPillBorder.alpha = 85
                    pAdoptiveArcPillTxt.alpha = 100
                } else {
                    pAdoptiveAnchorDot.alpha = 235
                    pAdoptiveArcPillBg.alpha = 245
                    pAdoptiveArcPillBorder.alpha = 230
                    pAdoptiveArcPillTxt.alpha = 250
                }

                val dotR = (if (isFocusedArc) 4.0f else 3.3f) * dp
                if (ra.isJointSameRow) {
                    canvas.drawCircle(ra.jointLeftAnchorX, ra.jointAnchorY, dotR, pAdoptiveAnchorDot)
                    canvas.drawCircle(ra.jointRightAnchorX, ra.jointAnchorY, dotR, pAdoptiveAnchorDot)
                }
                canvas.drawCircle(ra.startDotX, ra.startDotY, dotR, pAdoptiveAnchorDot)
                canvas.drawCircle(ra.endDotX, ra.endDotY, dotR, pAdoptiveAnchorDot)

                if (!isDimmedArc) {
                    val arcLabel = arc.pillLabel
                    val pillHalfW = maxOf(46f * dp, pAdoptiveArcPillTxt.measureText(arcLabel) / 2f + 9f * dp)
                    val pillHalfH = 9.0f * dp
                    tempAdoptivePillRect.set(
                        ra.pillCenterX - pillHalfW,
                        ra.pillCenterY - pillHalfH,
                        ra.pillCenterX + pillHalfW,
                        ra.pillCenterY + pillHalfH
                    )
                    canvas.drawRoundRect(tempAdoptivePillRect, pillHalfH, pillHalfH, pAdoptiveArcPillBg)
                    canvas.drawRoundRect(tempAdoptivePillRect, pillHalfH, pillHalfH, pAdoptiveArcPillBorder)
                    canvas.drawText(arcLabel, ra.pillCenterX, ra.pillCenterY + 3.1f * dp, pAdoptiveArcPillTxt)
                }
            }

            pAdoptiveAnchorDot.alpha = prevDotAlpha
            pAdoptiveArcPillBg.alpha = prevPillBgAlpha
            pAdoptiveArcPillBorder.alpha = prevPillBorderAlpha
            pAdoptiveArcPillTxt.alpha = prevPillTxtAlpha
        }

        // 5. Inline Upward Clan Action Buttons (Direction 1 solid Copper/Teal CTA with crisp vector tree icon!)
        for (i in 0 until precomputedClanPills.size) {
            val cp = precomputedClanPills[i]
            if (cp.cx + cp.w / 2f + 24f * dp < cullLeft || cp.cx - cp.w / 2f - 24f * dp > cullRight ||
                cp.cy + cp.h / 2f + 72f * dp < cullTop || cp.cy - cp.h / 2f - 12f * dp > cullBottom
            ) {
                continue
            }
            val stubPaint = if (cp.isTealSide) pClanStubTeal else pClanStubCopper
            if (cp.stubPath != null) {
                canvas.drawPath(cp.stubPath, stubPaint)
            } else {
                cp.stubBottomY?.let { bottomY ->
                    canvas.drawLine(cp.cx, cp.cy + cp.h / 2f, cp.cx, bottomY, stubPaint)
                }
            }
            tempClanPillRect.set(cp.cx - cp.w / 2f, cp.cy - cp.h / 2f, cp.cx + cp.w / 2f, cp.cy + cp.h / 2f)
            val cr = cp.h / 2f
            if (!cp.isUnfolded) {
                val ctaBg = if (cp.isTealSide) pClanCtaTealBg else pClanCtaCopperBg
                canvas.drawRoundRect(tempClanPillRect, cr, cr, ctaBg)
                if (cp.showTreeIcon) {
                    val iconX = tempClanPillRect.left + 14f * dp
                    val iconCy = cp.cy
                    // Crisp pure-white miniature family-tree icon (trunk + 3 canopy leaves)
                    canvas.drawLine(iconX, iconCy + 4.8f * dp, iconX, iconCy + 0.5f * dp, pClanCtaIconStroke)
                    canvas.drawCircle(iconX, iconCy - 2.6f * dp, 2.4f * dp, pClanCtaIcon)
                    canvas.drawCircle(iconX - 2.4f * dp, iconCy + 0.2f * dp, 2.0f * dp, pClanCtaIcon)
                    canvas.drawCircle(iconX + 2.4f * dp, iconCy + 0.2f * dp, 2.0f * dp, pClanCtaIcon)
                    canvas.drawText(cp.label, cp.cx + 7f * dp, cp.cy + 3.3f * dp, pClanCtaText)
                } else {
                    canvas.drawText(cp.label, cp.cx, cp.cy + 3.3f * dp, pClanCtaText)
                }
            } else {
                canvas.drawRoundRect(tempClanPillRect, cr, cr, pClanPillActiveBg)
                canvas.drawRoundRect(tempClanPillRect, cr, cr, pClanPillActiveBorder)
                canvas.drawText(cp.label, cp.cx, cp.cy + 3.2f * dp, pClanPillActiveText)
            }
        }

        // 5b. Direction 1 Progressive Clan Pagination Controls (↑ +1 Gen (Elders), +N Siblings › / Siblings X/Y ▶, − Fold)
        for (i in 0 until precomputedClanPagerControls.size) {
            val ctrl = precomputedClanPagerControls[i]
            if (ctrl.cx + ctrl.w / 2f + 16f * dp < cullLeft || ctrl.cx - ctrl.w / 2f - 16f * dp > cullRight ||
                ctrl.cy + ctrl.h / 2f + 24f * dp < cullTop || ctrl.cy - ctrl.h / 2f - 24f * dp > cullBottom
            ) {
                continue
            }
            ctrl.connectorPath?.let { path ->
                canvas.drawPath(path, if (ctrl.isTealSide) pClanStubTeal else pClanStubCopper)
            }
            tempClanPillRect.set(ctrl.cx - ctrl.w / 2f, ctrl.cy - ctrl.h / 2f, ctrl.cx + ctrl.w / 2f, ctrl.cy + ctrl.h / 2f)
            val cr = ctrl.h / 2f
            val bgP = when {
                ctrl.isNeutralFold -> pClanPillActiveBg
                ctrl.isTealSide -> pClanPillTealBg
                else -> pClanPillBg
            }
            val borderP = when {
                ctrl.isNeutralFold -> pClanPillActiveBorder
                ctrl.isTealSide -> pClanPillTealBorder
                else -> pClanPillBorder
            }
            val textP = when {
                ctrl.isNeutralFold -> pClanPillActiveText
                ctrl.isTealSide -> pClanPillTealText
                else -> pClanPillText
            }
            canvas.drawRoundRect(tempClanPillRect, cr, cr, bgP)
            canvas.drawRoundRect(tempClanPillRect, cr, cr, borderP)
            canvas.drawText(ctrl.label, ctrl.cx, ctrl.cy + 3.1f * dp, textP)
        }

        // 6. Direction 1 Smart Former-Spouse Trigger Pills & Expanded Hide / Pager Controls
        for (i in 0 until precomputedFormerCollapsedPills.size) {
            val fp = precomputedFormerCollapsedPills[i]
            if (maxOf(fp.cx + fp.w / 2f, fp.stubEndX) < cullLeft ||
                minOf(fp.cx - fp.w / 2f, fp.stubStartX) > cullRight ||
                fp.cy + fp.h / 2f < cullTop ||
                fp.cy - fp.h / 2f > cullBottom
            ) {
                continue
            }
            canvas.drawLine(fp.stubStartX, fp.stubY, fp.stubEndX, fp.stubY, pFormerStubLine)
            tempFormerPillRect.set(fp.cx - fp.w / 2f, fp.cy - fp.h / 2f, fp.cx + fp.w / 2f, fp.cy + fp.h / 2f)
            val cr = fp.h / 2f
            canvas.drawRoundRect(tempFormerPillRect, cr, cr, pClanPillBg)
            canvas.drawRoundRect(tempFormerPillRect, cr, cr, pClanPillBorder)
            canvas.drawText(fp.label, fp.cx, fp.cy + 3.2f * dp, pClanPillText)
        }

        for (i in 0 until precomputedFormerExpandedWings.size) {
            val wing = precomputedFormerExpandedWings[i]
            if (wing.boxRight < cullLeft || wing.boxLeft > cullRight ||
                wing.boxBottom < cullTop || wing.boxTop > cullBottom
            ) {
                continue
            }
            tempFormerPillRect.set(
                wing.hideCx - wing.hideW / 2f,
                wing.hideCy - wing.hideH / 2f,
                wing.hideCx + wing.hideW / 2f,
                wing.hideCy + wing.hideH / 2f
            )
            val hideCr = wing.hideH / 2f
            canvas.drawRoundRect(tempFormerPillRect, hideCr, hideCr, pFoldBubbleOpenBg)
            canvas.drawRoundRect(tempFormerPillRect, hideCr, hideCr, pFoldBubbleOpenBorder)
            canvas.drawText("Hide ×", wing.hideCx, wing.hideCy + 3.2f * dp, pFoldBubbleOpenText)

            if (wing.showPager) {
                tempFormerPillRect.set(
                    wing.pagerCx - wing.pagerW / 2f,
                    wing.pagerCy - wing.pagerH / 2f,
                    wing.pagerCx + wing.pagerW / 2f,
                    wing.pagerCy + wing.pagerH / 2f
                )
                val pagerCr = wing.pagerH / 2f
                canvas.drawRoundRect(tempFormerPillRect, pagerCr, pagerCr, pFormerPagerBg)
                canvas.drawRoundRect(tempFormerPillRect, pagerCr, pagerCr, pFormerPagerBorder)
                canvas.drawText("‹", wing.pagerCx - 31f * dp, wing.pagerCy + 3.8f * dp, pFormerArrowText)
                canvas.drawText(wing.pagerText, wing.pagerCx, wing.pagerCy + 3.1f * dp, pFormerPagerText)
                canvas.drawText("›", wing.pagerCx + 31f * dp, wing.pagerCy + 3.8f * dp, pFormerArrowText)
            }
        }

        if (!focalPersonId.isNullOrEmpty() && focalBeaconStartTime > 0L) {
            val elapsed = System.currentTimeMillis() - focalBeaconStartTime
            if (elapsed < 3600L) {
                postInvalidateOnAnimation()
            }
        }
    }

    private fun resolveGenderNodePaints(
        p: Person,
        colorRole: TreeGridLayoutEngine.NodeColorRole,
        shouldDim: Boolean
    ): Array<Paint?> {
        val g = p.gender.trim()
        val isFemale = g.equals("Female", ignoreCase = true)
        val isMale = g.equals("Male", ignoreCase = true)
        val hideVital = isViewerMode && treePrivacy.hideDeceasedStatus
        val isDead = !hideVital && (colorRole == TreeGridLayoutEngine.NodeColorRole.DECEASED || !p.isLiving)

        val ringPaint = when {
            shouldDim -> pRingDim
            isDead -> when {
                isFemale -> pRingDecFemale
                isMale -> pRingDecMale
                else -> pRingDecNeutral
            }
            isFemale -> pRingFemale
            isMale -> pRingMale
            else -> pRingNeutral
        }
        val fillPaint = when {
            shouldDim -> pFillDim
            isDead -> pFillDecMed
            isFemale -> pFillFemale
            isMale -> pFillMale
            else -> pFillNeutral
        }
        val monoPaint = when {
            shouldDim -> pMonoDeceased
            isDead -> pMonoDecMed
            isFemale -> pMonoFemale
            isMale -> pMonoMale
            else -> pMonoNeutral
        }
        val hairPaint = when {
            shouldDim || isDead -> null
            isFemale -> pHairFemale
            isMale -> pHairMale
            else -> pHairNeutral
        }
        return arrayOf(ringPaint, fillPaint, monoPaint, hairPaint)
    }

    // ── Concept A Heritage Medallion Renderer (Zero GC Allocation) ─────
    private fun drawPersonCard(
        canvas: Canvas,
        p: Person,
        cx: Float,
        cy: Float,
        isTraceMode: Boolean,
        isOnPath: Boolean,
        isMrca: Boolean,
        colorRole: TreeGridLayoutEngine.NodeColorRole = TreeGridLayoutEngine.NodeColorRole.PRIMARY_CLAN
    ) {
        val isFocal = p.id == focalPersonId
        val cached = cardDisplayCache[p.id]
        val isDimmedByAdoptiveFocus = !isTraceMode && activeAdoptiveFocusTargets.isNotEmpty() && p.id !in activeAdoptiveFocusTargets
        val isDimmedByLinkedFocus = !isTraceMode && activeLinkedFocusTargets.isNotEmpty() && p.id !in activeLinkedFocusTargets
        val isLinkedHotOrigin = !isTraceMode && activeLinkedOriginId == p.id
        val shouldDim = (isTraceMode && !isOnPath) || (!isTraceMode && (cached?.isDimmedByLens == true || isDimmedByAdoptiveFocus || isDimmedByLinkedFocus))
        val avatarCy = medallionCenterY(cy)
        val r = MEDALLION_R

        val paints = resolveGenderNodePaints(p, colorRole, shouldDim)
        val ringPaint = paints[0]!!
        val fillPaint = paints[1]!!
        val monoPaint = paints[2]!!
        val hairPaint = paints[3]

        // Soft Drop Shadow under Medallion
        canvas.drawCircle(cx, avatarCy + 2.5f * dp, r + 1.5f * dp, pNodeShadow)

        // Outer Crimson Halo for Pedigree Collapse / Prohibited Biological Birth (when not overridden by gold focal/trace halo)
        if (cached?.isVerifiedConsanguineousBirth == true && !shouldDim && !isMrca && !(isOnPath && isTraceMode)) {
            canvas.drawCircle(cx, avatarCy, r + 4.0f * dp, pConsangRing)
        }

        // Outer Gold Halo Rings (Focal / Shared Ancestor / Trace Path / Active Linked Spotlight) keeping Male/Female inner ring clear
        if (isLinkedHotOrigin) {
            canvas.drawCircle(cx, avatarCy, r + 5.2f * dp, pMrcaGoldHalo)
        } else if (isMrca) {
            canvas.drawCircle(cx, avatarCy, r + 4.5f * dp, pMrcaGoldHalo)
        } else if (isOnPath && isTraceMode) {
            canvas.drawCircle(cx, avatarCy, r + 3.6f * dp, pGoldHighlightBorder)
        } else if (isFocal) {
            canvas.drawCircle(cx, avatarCy, r + 3.6f * dp, pFocalRestingBorder)
            val (beaconAlpha, throb) = getFocalBeaconMetrics()
            if (beaconAlpha > 0.01f) {
                val expand = 4.2f * dp + 3f * dp * ((throb + 1f) / 2f)
                val alpha = (beaconAlpha * (0.6f + 0.4f * ((throb + 1f) / 2f)) * 255).toInt().coerceIn(0, 255)
                pFocalGoldBeaconHalo.alpha = alpha
                pFocalGoldBeaconHalo.strokeWidth = 2.8f * dp + 1.5f * dp * ((throb + 1f) / 2f)
                canvas.drawCircle(cx, avatarCy, r + expand, pFocalGoldBeaconHalo)
            }
        }

        val roleForMask = if (isViewerMode) {
            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
        } else {
            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR
        }
        val hideVital = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, roleForMask)
        val hideBirth = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(p, treePrivacy, roleForMask)
        val hideDocs = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideDocuments(p, treePrivacy, roleForMask)
        val hideIdentity = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideIdentity(p, treePrivacy, roleForMask)

        val photoBitmap = if (hideIdentity) null else avatarBitmapCache[p.id]?.takeIf { !it.isRecycled }
        if (photoBitmap != null) {
            canvas.drawCircle(cx, avatarCy, r, fillPaint)
            val bmpPaint = when {
                !p.isLiving && !hideVital && shouldDim -> pBmpDeceasedDim
                !p.isLiving && !hideVital -> pBmpDeceasedNormal
                shouldDim -> pBmpDim
                else -> pBmpNormal
            }
            val inset = 1.5f * dp
            tempBitmapRect.set(cx - r + inset, avatarCy - r + inset, cx + r - inset, avatarCy + r - inset)
            canvas.drawBitmap(photoBitmap, null, tempBitmapRect, bmpPaint)
            if (!shouldDim) {
                canvas.drawCircle(cx, avatarCy, r - inset, pPhotoSepRing)
            }
        } else {
            canvas.drawCircle(cx, avatarCy, r, fillPaint)
            if (hairPaint != null) {
                canvas.drawCircle(cx, avatarCy, r - 3.6f * dp, hairPaint)
            }
            val initials = cached?.initials ?: if (hideIdentity) "PR" else p.avatarMonogram
            val prevAlpha = monoPaint.alpha
            val prevTextSize = monoPaint.textSize
            if (shouldDim) monoPaint.alpha = 110
            if (initials.length >= 3) monoPaint.textSize = prevTextSize * 0.86f
            canvas.drawText(initials, cx, avatarCy + monoPaint.textSize * 0.34f, monoPaint)
            monoPaint.textSize = prevTextSize
            monoPaint.alpha = prevAlpha
        }

        canvas.drawCircle(cx, avatarCy, r, ringPaint)

        // Subtle Non-Emoji Corner Indicators († Late / ✓ Document / ♪ Audio / Candle)
        if (!p.isLiving && !hideVital && !shouldDim) {
            val bx = cx - r * 0.72f
            val by = avatarCy - r * 0.72f
            canvas.drawCircle(bx, by, 7.5f * dp, pMemBg)
            canvas.drawText("†", bx, by + 3f * dp, pMemTxt)
        }
        if (p.documents.isNotEmpty() && !hideDocs && !shouldDim) {
            val bx = cx + r * 0.72f
            val by = avatarCy - r * 0.72f
            canvas.drawCircle(bx, by, 7.5f * dp, pCheckBg)
            canvas.drawText("✓", bx, by + 3f * dp, pCheckTxt)
        }
        if (p.voiceCapsules.isNotEmpty() && !hideIdentity && !shouldDim) {
            val bx = cx - r * 0.72f
            val by = avatarCy + r * 0.72f
            canvas.drawCircle(bx, by, 7.5f * dp, pVoiceBadgeBg)
            canvas.drawText("♪", bx, by + 3f * dp, pVoiceBadgeTxt)
        }
        val hasCandleLit = !hideVital && (p.id in litCandlePersonIds)
        val isBirthdayToday = p.isLiving && !hideBirth && (p.id in todayBirthdayPersonIds)
        if ((hasCandleLit || isBirthdayToday) && !shouldDim) {
            val bx = cx
            val by = avatarCy - r - 3f * dp
            if (hasCandleLit) {
                canvas.drawCircle(bx, by, 6.5f * dp, pCandleBadgeBg)
                canvas.drawCircle(bx, by, 6.5f * dp, pCandleBadgeBorder)
                canvas.drawText("*", bx, by + 3f * dp, pCandleBadgeTxt)
            } else {
                canvas.drawCircle(bx, by, 6.5f * dp, pBirthdayBadgeBg)
                canvas.drawCircle(bx, by, 6.5f * dp, pBirthdayBadgeBorder)
                canvas.drawText("★", bx, by + 3f * dp, pBirthdayBadgeTxt)
            }
        }

        // Crisp 2-Line Caption Below Medallion (Zero Allocation from CardDisplayCache)
        val displayLast = cached?.displayLastName ?: p.lastName
        val yrStr = cached?.displayYear ?: ""
        val firstPaint = if (shouldDim) pFirstNameDim else pFirstName
        val lastPaint = if (shouldDim) pLastNameDim else pLastName
        val yearPaint = when {
            !p.isLiving && shouldDim -> pYearDeceasedDim
            !p.isLiving -> pYearDeceased
            shouldDim -> pYearDim
            else -> pYear
        }
        val capName = cached?.displayFullName ?: p.firstName
        canvas.drawText(capName, cx, avatarCy + r + 15f * dp, firstPaint)
        if (yrStr.isNotEmpty()) {
            canvas.drawText(yrStr, cx, avatarCy + r + 28f * dp, yearPaint)
        } else if (displayLast.isNotBlank()) {
            canvas.drawText(displayLast, cx, avatarCy + r + 28f * dp, lastPaint)
        }

        // Top Trace Role or Concept 1 Floating Relationship Pill
        val mrcaLabel = if (isAffinityTraceMode) "MARRIAGE BRIDGE" else "COMMON ANCESTOR"
        val roleY = avatarCy - r - 6f * dp
        val shortLabel = cached?.shortKinshipLabel.orEmpty()
        val hasTraceRoleAbove = (isTraceMode && isOnPath) || isMrca
        if (isTraceMode && isOnPath) {
            when {
                isMrca -> canvas.drawText(mrcaLabel, cx, roleY, pMrcaBadge)
                p.id == tracePersonAId -> canvas.drawText("PERSON A", cx, roleY, pPersonABadge)
                p.id == tracePersonBId -> canvas.drawText("PERSON B", cx, roleY, pPersonBBadge)
                else -> canvas.drawText("BLOODLINE", cx, roleY, pBloodlineBadge)
            }
        } else if (isMrca) {
            canvas.drawText(mrcaLabel, cx, roleY, pMrcaBadge)
        } else if (showKinshipLabels && shortLabel.isNotEmpty()) {
            val zoomAlpha = com.example.btproject2.utils.KinshipNodeLabelHelper.computeZoomFadeAlpha(
                scaleFactor = scaleFactor,
                isFocal = isFocal,
                isExportPass = isExportMode
            )
            if (zoomAlpha > 0) {
                val finalAlpha = if (shouldDim) (zoomAlpha * 0.38f).toInt().coerceIn(0, 255) else zoomAlpha
                val isFemale = p.gender.trim().equals("Female", ignoreCase = true)
                val isMale = p.gender.trim().equals("Male", ignoreCase = true)
                val bgPaint: Paint
                val borderPaint: Paint
                val txtPaint: Paint
                when {
                    isFocal -> {
                        bgPaint = pKinshipYouBg
                        borderPaint = pKinshipYouBorder
                        txtPaint = pKinshipYouTxt
                    }
                    isFemale -> {
                        bgPaint = pKinshipFemaleBg
                        borderPaint = pKinshipFemaleBorder
                        txtPaint = pKinshipFemaleTxt
                    }
                    isMale -> {
                        bgPaint = pKinshipMaleBg
                        borderPaint = pKinshipMaleBorder
                        txtPaint = pKinshipMaleTxt
                    }
                    else -> {
                        bgPaint = pKinshipNeutralBg
                        borderPaint = pKinshipNeutralBorder
                        txtPaint = pKinshipNeutralTxt
                    }
                }
                val hasUnfoldedOverlayPill = precomputedClanPills.any {
                    it.isUnfolded && kotlin.math.abs(it.cx - cx) < 2f && kotlin.math.abs(it.cy - (avatarCy - r - 17f * dp)) < 16f * dp
                }
                val pillHeight = 15.5f * dp
                val pillBottom = if (hasUnfoldedOverlayPill) avatarCy - r - 28f * dp else avatarCy - r - 6.5f * dp
                val pillTop = pillBottom - pillHeight
                val halfW = maxOf(18f * dp, txtPaint.measureText(shortLabel) / 2f + 6.5f * dp)
                tempKinshipPillRect.set(cx - halfW, pillTop, cx + halfW, pillBottom)

                val prevBgAlpha = bgPaint.alpha
                val prevBorderAlpha = borderPaint.alpha
                val prevTxtAlpha = txtPaint.alpha
                bgPaint.alpha = finalAlpha
                borderPaint.alpha = finalAlpha
                txtPaint.alpha = finalAlpha

                canvas.drawRoundRect(tempKinshipPillRect, pillHeight / 2f, pillHeight / 2f, bgPaint)
                canvas.drawRoundRect(tempKinshipPillRect, pillHeight / 2f, pillHeight / 2f, borderPaint)
                val fm = txtPaint.fontMetrics
                val textY = (pillTop + pillBottom) / 2f - (fm.ascent + fm.descent) / 2f
                canvas.drawText(shortLabel, cx, textY, txtPaint)

                bgPaint.alpha = prevBgAlpha
                borderPaint.alpha = prevBorderAlpha
                txtPaint.alpha = prevTxtAlpha
            }
        } else if (isFocal && !hasTraceRoleAbove && precomputedClanPills.none { kotlin.math.abs(it.cx - cx) < 2f }) {
            val (beaconAlpha, _) = getFocalBeaconMetrics()
            if (beaconAlpha > 0.05f) {
                val prevAlpha = pMrcaBadge.alpha
                pMrcaBadge.alpha = (beaconAlpha * 255).toInt()
                canvas.drawText("FOCAL", cx, roleY, pMrcaBadge)
                pMrcaBadge.alpha = prevAlpha
            }
        }

        // Pure Bloodline Lens Metric Pill
        val badgeText = cached?.bloodBadgeText
        var lensPillBottom = avatarCy + r + 35f * dp
        var drewLensPill = false
        if (!badgeText.isNullOrEmpty() && !shouldDim && activeBloodlineLens != "ALL") {
            val pillTop = avatarCy + r + 35f * dp
            val pillBottom = pillTop + 14.5f * dp
            val halfW = maxOf(34f * dp, pLensBadgeTxt.measureText(badgeText) / 2f + 7f * dp)
            tempLensRect.set(cx - halfW, pillTop, cx + halfW, pillBottom)
            canvas.drawRoundRect(tempLensRect, 7.25f * dp, 7.25f * dp, pLensBadgeBg)
            canvas.drawRoundRect(tempLensRect, 7.25f * dp, 7.25f * dp, pLensBadgeBorder)
            canvas.drawText(badgeText, cx, pillBottom - 3.6f * dp, pLensBadgeTxt)
            lensPillBottom = pillBottom
            drewLensPill = true
        }

        // Official Pedigree Collapse / Prohibited Biological Union Badge (Crimson Pill)
        if (cached?.isVerifiedConsanguineousBirth == true && !shouldDim) {
            val badgeLabel = cached.prohibitedBirthBadgeText.ifBlank { "PEDIGREE COLLAPSE" }
            val wTop = if (drewLensPill) lensPillBottom + 3f * dp else avatarCy + r + 35f * dp
            val wBot = wTop + 14.5f * dp
            val wHalfW = maxOf(52f * dp, pBioWarningBadgeTxt.measureText(badgeLabel) / 2f + 7f * dp)
            tempLensRect.set(cx - wHalfW, wTop, cx + wHalfW, wBot)
            canvas.drawRoundRect(tempLensRect, 7.25f * dp, 7.25f * dp, pBioWarningBadgeBg)
            canvas.drawRoundRect(tempLensRect, 7.25f * dp, 7.25f * dp, pBioWarningBadgeBorder)
            canvas.drawText(badgeLabel, cx, wBot - 3.6f * dp, pBioWarningBadgeTxt)
        }

        // Guardrail 1: Compact gold Adoptive badge on child node card
        var nextBadgeTop = when {
            cached?.isVerifiedConsanguineousBirth == true -> (if (drewLensPill) lensPillBottom + 20f * dp else avatarCy + r + 52f * dp)
            drewLensPill -> lensPillBottom + 3f * dp
            else -> avatarCy + r + 35f * dp
        }
        if ((p.hasDualAdoptiveParentage() || p.effectiveAdoptiveFatherId() != null || p.effectiveAdoptiveMotherId() != null) && !shouldDim) {
            val badgeText = cached?.adoptiveNodeBadgeText?.takeIf { it.isNotBlank() } ?: "ADOPTIVE"
            val aBot = nextBadgeTop + 15f * dp
            val aHalfW = maxOf(34f * dp, pAdoptiveNodeBadgeTxt.measureText(badgeText) / 2f + 7f * dp)
            tempAdoptivePillRect.set(cx - aHalfW, nextBadgeTop, cx + aHalfW, aBot)
            canvas.drawRoundRect(tempAdoptivePillRect, 7.5f * dp, 7.5f * dp, pAdoptiveNodeBadgeBg)
            canvas.drawRoundRect(tempAdoptivePillRect, 7.5f * dp, 7.5f * dp, pAdoptiveNodeBadgeBorder)
            canvas.drawText(badgeText, cx, aBot - 4.2f * dp, pAdoptiveNodeBadgeTxt)
            nextBadgeTop = aBot + 3f * dp
        }

        // Direction 1 Toggleable Birth Order Rank Chip (1st · Eldest, 2nd, Twin 1, Twin 2)
        val birthOrderText = cached?.birthOrderBadgeText
        if (showBirthOrderChips && !birthOrderText.isNullOrEmpty() && !shouldDim) {
            val boH = 14.5f * dp
            val boBot = nextBadgeTop + boH
            val boHalfW = maxOf(24f * dp, pBirthOrderPillTxt.measureText(birthOrderText) / 2f + 6.5f * dp)
            tempLensRect.set(cx - boHalfW, nextBadgeTop, cx + boHalfW, boBot)
            canvas.drawRoundRect(tempLensRect, boH / 2f, boH / 2f, pBirthOrderPillBg)
            canvas.drawRoundRect(tempLensRect, boH / 2f, boH / 2f, pBirthOrderPillBorder)
            val fm = pBirthOrderPillTxt.fontMetrics
            val txtY = (nextBadgeTop + boBot) / 2f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(birthOrderText, cx, txtY, pBirthOrderPillTxt)
        }

        // Clickable "● Linked (N)" badge above primary origin cards that also appear as Linked Reference Cards below
        val linkedCount = gridResult?.linkedRefCountByOriginId?.get(p.id) ?: 0
        if (linkedCount > 0 && !isTraceMode) {
            val label = if (linkedCount == 1) "● Linked" else "● Linked ($linkedCount)"
            val hasKinAbove = showKinshipLabels && shortLabel.isNotEmpty()
            val pillCy = if (hasKinAbove) avatarCy - r - 31f * dp else avatarCy - r - 14f * dp
            val pillH = 14.5f * dp
            val halfW = maxOf(25f * dp, pLinkedRefBadgeTxt.measureText(label) / 2f + 7f * dp)
            tempLensRect.set(cx - halfW, pillCy - pillH / 2f, cx + halfW, pillCy + pillH / 2f)
            val isHot = activeLinkedOriginId == p.id
            val bgP = if (isHot) pLinkedRefBadgeActiveBg else pLinkedRefBadgeBg
            val txtP = if (isHot) pLinkedRefBadgeActiveTxt else pLinkedRefBadgeTxt
            val prevBgA = bgP.alpha; val prevBdA = pLinkedRefBadgeBorder.alpha; val prevTxA = txtP.alpha
            if (shouldDim && !isHot) {
                bgP.alpha = 90; pLinkedRefBadgeBorder.alpha = 90; txtP.alpha = 90
            }
            canvas.drawRoundRect(tempLensRect, pillH / 2f, pillH / 2f, bgP)
            if (!isHot) canvas.drawRoundRect(tempLensRect, pillH / 2f, pillH / 2f, pLinkedRefBadgeBorder)
            val fmL = txtP.fontMetrics
            canvas.drawText(label, cx, pillCy - (fmL.ascent + fmL.descent) / 2f, txtP)
            bgP.alpha = prevBgA; pLinkedRefBadgeBorder.alpha = prevBdA; txtP.alpha = prevTxA
        }
    }

    private fun drawLinkedReferenceCard(
        canvas: Canvas,
        lr: PrecomputedLinkedReference,
        isTraceMode: Boolean,
        linkedSpotlightOrigin: String?
    ) {
        val p = lr.originPerson
        val cached = cardDisplayCache[p.id]
        val isHot = linkedSpotlightOrigin == p.id
        val isOnTrace = isTraceMode && (highlightIds.contains(p.id) || p.id == mrcaPersonId || mrcaPersonIds.contains(p.id))
        val shouldDim = (isTraceMode && !isOnTrace) ||
            (!isTraceMode && cached?.isDimmedByLens == true) ||
            (linkedSpotlightOrigin != null && !isHot)
        val cx = lr.cx
        val avatarCy = medallionCenterY(lr.cy)
        val r = MEDALLION_R - 1.5f * dp

        val paints = resolveGenderNodePaints(p, TreeGridLayoutEngine.NodeColorRole.PRIMARY_CLAN, shouldDim)
        val baseRingPaint = paints[0]!!
        val fillPaint = paints[1]!!
        val monoPaint = paints[2]!!

        canvas.drawCircle(cx, avatarCy + 2.0f * dp, r + 1.0f * dp, pNodeShadow)
        if (isHot) {
            canvas.drawCircle(cx, avatarCy, r + 5.2f * dp, pMrcaGoldHalo)
        } else if (isOnTrace) {
            canvas.drawCircle(cx, avatarCy, r + 3.6f * dp, pGoldHighlightBorder)
        }

        canvas.drawCircle(cx, avatarCy, r, fillPaint)
        val photoBitmap = avatarBitmapCache[p.id]?.takeIf { !it.isRecycled }
        if (photoBitmap != null) {
            val bmpPaint = when {
                !p.isLiving && shouldDim -> pBmpDeceasedDim
                !p.isLiving -> pBmpDeceasedNormal
                shouldDim -> pBmpDim
                else -> pBmpNormal
            }
            val inset = 1.5f * dp
            tempBitmapRect.set(cx - r + inset, avatarCy - r + inset, cx + r - inset, avatarCy + r - inset)
            val prevBmpAlpha = bmpPaint.alpha
            bmpPaint.alpha = if (shouldDim) 115 else 215
            canvas.drawBitmap(photoBitmap, null, tempBitmapRect, bmpPaint)
            bmpPaint.alpha = prevBmpAlpha
            if (!shouldDim) {
                canvas.drawCircle(cx, avatarCy, r - inset, pPhotoSepRing)
            }
        } else {
            val initials = cached?.initials ?: p.avatarMonogram
            val prevA = monoPaint.alpha; val prevSz = monoPaint.textSize
            if (shouldDim) monoPaint.alpha = 100
            if (initials.length >= 3) monoPaint.textSize = prevSz * 0.85f
            canvas.drawText(initials, cx, avatarCy + monoPaint.textSize * 0.34f, monoPaint)
            monoPaint.textSize = prevSz; monoPaint.alpha = prevA
        }

        pLinkedRefDashRing.color = baseRingPaint.color
        pLinkedRefDashRing.alpha = if (shouldDim) 105 else 255
        canvas.drawCircle(cx, avatarCy, r, pLinkedRefDashRing)

        // Crisp "↗ Gen N" jump-link badge directly above reference medallion
        val genLabel = "↗ Gen ${lr.spec.originGenNumber}"
        val pillCy = avatarCy - r - 13.5f * dp
        val pillH = 14.5f * dp
        val halfW = maxOf(25f * dp, pLinkedRefBadgeTxt.measureText(genLabel) / 2f + 7f * dp)
        tempLensRect.set(cx - halfW, pillCy - pillH / 2f, cx + halfW, pillCy + pillH / 2f)
        val bgP = if (isHot) pLinkedRefBadgeActiveBg else pLinkedRefBadgeBg
        val txtP = if (isHot) pLinkedRefBadgeActiveTxt else pLinkedRefBadgeTxt
        val prevBgA = bgP.alpha; val prevBdA = pLinkedRefBadgeBorder.alpha; val prevTxA = txtP.alpha
        if (shouldDim) {
            bgP.alpha = 90; pLinkedRefBadgeBorder.alpha = 90; txtP.alpha = 90
        }
        canvas.drawRoundRect(tempLensRect, pillH / 2f, pillH / 2f, bgP)
        if (!isHot) canvas.drawRoundRect(tempLensRect, pillH / 2f, pillH / 2f, pLinkedRefBadgeBorder)
        val fmL = txtP.fontMetrics
        canvas.drawText(genLabel, cx, pillCy - (fmL.ascent + fmL.descent) / 2f, txtP)
        bgP.alpha = prevBgA; pLinkedRefBadgeBorder.alpha = prevBdA; txtP.alpha = prevTxA

        val capName = cached?.displayFullName ?: p.firstName
        val firstP = if (shouldDim) pFirstNameDim else pFirstName
        val yearP = if (shouldDim) pYearDim else pYear
        canvas.drawText(capName, cx, avatarCy + r + 15f * dp, firstP)
        canvas.drawText("Same as Gen ${lr.spec.originGenNumber}", cx, avatarCy + r + 27f * dp, yearP)
    }

    /**
     * Direction 1 Tap-to-Trace Glowing Gold Arc:
     * Routes cleanly around the open outer left/right margin of the intermediate tree rows (with
     * staggered lanes if an origin has 2+ linked refs) so the glowing golden link NEVER slices
     * across intermediate circles, captions, or busy horizontal family buses!
     */
    private fun drawCleanLinkedTraceArcs(canvas: Canvas, originId: String) {
        val originPos = posMap[originId] ?: return
        val matchingRefs = precomputedLinkedRefs.filter { it.spec.originPersonId == originId }
        if (matchingRefs.isEmpty()) return

        val origAy = medallionCenterY(originPos.y)
        val rimOff = MEDALLION_R + 5f * dp
        val crownClearY = MEDALLION_R + 24f * dp

        // Compute true global canvas bounds across ALL real nodes + linked ref cards
        var globalMinX = originPos.x
        var globalMaxX = originPos.x
        var globalMinY = origAy
        var globalMaxY = origAy
        for ((_, nPos) in posMap) {
            val nAy = medallionCenterY(nPos.y)
            if (nPos.x < globalMinX) globalMinX = nPos.x
            if (nPos.x > globalMaxX) globalMaxX = nPos.x
            if (nAy < globalMinY) globalMinY = nAy
            if (nAy > globalMaxY) globalMaxY = nAy
        }
        for (otherRef in precomputedLinkedRefs) {
            val rAy = medallionCenterY(otherRef.cy)
            if (otherRef.cx < globalMinX) globalMinX = otherRef.cx
            if (otherRef.cx > globalMaxX) globalMaxX = otherRef.cx
            if (rAy < globalMinY) globalMinY = rAy
            if (rAy > globalMaxY) globalMaxY = rAy
        }

        data class ArcCandidate(
            val path: Path,
            val sx: Float,
            val sy: Float,
            val ex: Float,
            val ey: Float,
            val preferencePenalty: Float = 0f
        )

        val samplePt = FloatArray(2)
        val pathMeasure = android.graphics.PathMeasure()

        matchingRefs.forEachIndexed { laneIdx, lr ->
            val refAy = medallionCenterY(lr.cy)
            val laneOff = laneIdx * 18f * dp
            val skyY = globalMinY - CARD_H * 0.62f - laneOff
            val floorY = globalMaxY + CARD_H * 0.72f + laneOff
            val outerRightX = globalMaxX + CARD_W * 0.92f + laneOff
            val outerLeftX = globalMinX - CARD_W * 0.92f - laneOff

            // Obstacles: every real node and linked ref except our exact start (originId) and end (lr.spec.refId)
            val obstacles = ArrayList<Pair<Float, Float>>(posMap.size + precomputedLinkedRefs.size)
            for ((nid, nPos) in posMap) {
                if (nid != originId) obstacles.add(nPos.x to medallionCenterY(nPos.y))
            }
            for (otherRef in precomputedLinkedRefs) {
                if (otherRef.spec.refId != lr.spec.refId) {
                    obstacles.add(otherRef.cx to medallionCenterY(otherRef.cy))
                }
            }

            fun scoreCandidate(cand: ArcCandidate): Double {
                pathMeasure.setPath(cand.path, false)
                val totalLen = pathMeasure.length
                if (totalLen <= 1f) return Double.MAX_VALUE
                var hits = 0
                val samples = 44
                val rxPad = MEDALLION_R + 20f * dp
                val ryTopPad = MEDALLION_R + 22f * dp
                val ryBotPad = MEDALLION_R + 30f * dp
                for (i in 3..(samples - 3)) {
                    val dist = totalLen * (i.toFloat() / samples.toFloat())
                    if (pathMeasure.getPosTan(dist, samplePt, null)) {
                        val px = samplePt[0]
                        val py = samplePt[1]
                        for (o in obstacles) {
                            if (kotlin.math.abs(px - o.first) < rxPad &&
                                py >= o.second - ryTopPad &&
                                py <= o.second + ryBotPad
                            ) {
                                hits++
                                break
                            }
                        }
                    }
                }
                return hits * 1_000_000.0 + totalLen.toDouble() + cand.preferencePenalty.toDouble()
            }

            val candidates = mutableListOf<ArcCandidate>()

            // Candidate 1: Open Sky Arch (TOP of origin -> open sky above Gen 1 -> TOP of ref card)
            run {
                val sx = originPos.x
                val sy = origAy - crownClearY
                val ex = lr.cx
                val ey = refAy - crownClearY
                val archY = minOf(sy, ey, skyY) - 18f * dp
                val p = Path().apply {
                    moveTo(sx, sy)
                    cubicTo(sx, archY, ex, archY, ex, ey)
                }
                candidates.add(ArcCandidate(p, sx, sy, ex, ey, preferencePenalty = 0f))
            }

            // Candidate 2: Open Interior Valley S-Curve (through widest clear X-corridor between intermediate rows)
            val minYMid = minOf(origAy, refAy) + MEDALLION_R
            val maxYMid = maxOf(origAy, refAy) - MEDALLION_R
            if (maxYMid > minYMid + 10f * dp) {
                val midRowXs = obstacles
                    .filter { (_, oy) -> oy in (minYMid - 20f * dp)..(maxYMid + 20f * dp) }
                    .map { it.first }
                    .sorted()
                val valleyMidXs = mutableListOf<Float>()
                for (i in 0 until midRowXs.size - 1) {
                    if (midRowXs[i + 1] - midRowXs[i] >= CARD_W * 1.15f) {
                        valleyMidXs.add((midRowXs[i] + midRowXs[i + 1]) / 2f)
                    }
                }
                val pairMidX = (originPos.x + lr.cx) / 2f
                valleyMidXs.sortedBy { kotlin.math.abs(it - pairMidX) }.take(2).forEach { vx ->
                    val goRight = vx >= originPos.x
                    val sx = originPos.x + (if (goRight) rimOff else -rimOff)
                    val sy = origAy
                    val ex = lr.cx
                    val ey = refAy - crownClearY
                    val midY = (origAy + refAy) / 2f
                    val p = Path().apply {
                        moveTo(sx, sy)
                        cubicTo(vx, sy, vx, sy + (midY - sy) * 0.45f, vx, midY)
                        cubicTo(vx, ey - (ey - midY) * 0.25f, ex, ey - 32f * dp, ex, ey)
                    }
                    candidates.add(ArcCandidate(p, sx, sy, ex, ey, preferencePenalty = 10f))
                }
            }

            // Candidate 3: Wide Outer-Right Perimeter Sweep (TOP -> sky -> past globalMaxX -> right rim of ref)
            run {
                val sx = originPos.x + MEDALLION_R * 0.42f
                val sy = origAy - MEDALLION_R * 0.92f
                val ex = lr.cx + rimOff
                val ey = refAy
                val turnY = minOf(sy - 26f * dp, skyY)
                val p = Path().apply {
                    moveTo(sx, sy)
                    cubicTo(sx, turnY, outerRightX, turnY, outerRightX, (turnY + ey) * 0.5f)
                    cubicTo(outerRightX, ey, ex + 48f * dp, ey, ex, ey)
                }
                candidates.add(ArcCandidate(p, sx, sy, ex, ey, preferencePenalty = 25f))
            }

            // Candidate 4: Wide Outer-Left Perimeter Sweep (TOP -> sky -> past globalMinX -> left rim of ref)
            run {
                val sx = originPos.x - MEDALLION_R * 0.42f
                val sy = origAy - MEDALLION_R * 0.92f
                val ex = lr.cx - rimOff
                val ey = refAy
                val turnY = minOf(sy - 26f * dp, skyY)
                val p = Path().apply {
                    moveTo(sx, sy)
                    cubicTo(sx, turnY, outerLeftX, turnY, outerLeftX, (turnY + ey) * 0.5f)
                    cubicTo(outerLeftX, ey, ex - 48f * dp, ey, ex, ey)
                }
                candidates.add(ArcCandidate(p, sx, sy, ex, ey, preferencePenalty = 25f))
            }

            // Candidate 5: Outer Perimeter + Bottom Corridor (guaranteed zero-hit fallback for buried inner targets)
            run {
                val useRight = (outerRightX - lr.cx) <= (lr.cx - outerLeftX)
                val flankX = if (useRight) outerRightX else outerLeftX
                val sx = originPos.x + (if (useRight) MEDALLION_R * 0.42f else -MEDALLION_R * 0.42f)
                val sy = origAy - MEDALLION_R * 0.92f
                val ex = lr.cx
                val ey = refAy + MEDALLION_R + 34f * dp
                val turnY = minOf(sy - 26f * dp, skyY)
                val botY = maxOf(ey + 24f * dp, floorY)
                val p = Path().apply {
                    moveTo(sx, sy)
                    cubicTo(sx, turnY, flankX, turnY, flankX, (turnY + botY) * 0.5f)
                    cubicTo(flankX, botY, ex, botY, ex, ey)
                }
                candidates.add(ArcCandidate(p, sx, sy, ex, ey, preferencePenalty = 120f))
            }

            val best = candidates.minByOrNull { scoreCandidate(it) } ?: candidates.first()
            canvas.drawPath(best.path, pLinkedTraceArcGlow)
            canvas.drawPath(best.path, pLinkedTraceArc)
            canvas.drawCircle(best.sx, best.sy, 4.2f * dp, pLinkedTraceDot)
            canvas.drawCircle(best.ex, best.ey, 4.2f * dp, pLinkedTraceDot)
        }
    }

    // ── Helper: Render Pedigree Circular Node ─────────────────────────
    private fun drawPedigreeNode(canvas: Canvas, p: Person, cx: Float, cy: Float, relationLabel: String) {
        val role = if (!p.isLiving) TreeGridLayoutEngine.NodeColorRole.DECEASED else TreeGridLayoutEngine.NodeColorRole.PRIMARY_CLAN
        val paints = resolveGenderNodePaints(p, role, shouldDim = false)
        val borderPaint = paints[0]!!
        val basePaint = paints[1]!!
        val monoPaint = paints[2]!!
        val hairPaint = paints[3]

        canvas.drawCircle(cx, cy + 4f, NODE_RADIUS + 2f, pNodeShadow)
        if (p.id == focalPersonId) {
            canvas.drawCircle(cx, cy, NODE_RADIUS + 4f * dp, pFocalRestingBorder)
            val (beaconAlpha, throb) = getFocalBeaconMetrics()
            if (beaconAlpha > 0.01f) {
                val nodeExpand = 4.5f * dp + 3f * ((throb + 1f) / 2f)
                val alpha = (beaconAlpha * (0.6f + 0.4f * ((throb + 1f) / 2f)) * 255).toInt().coerceIn(0, 255)
                pFocalGoldBeaconHalo.alpha = alpha
                pFocalGoldBeaconHalo.strokeWidth = 3.5f + 1.5f * ((throb + 1f) / 2f)
                canvas.drawCircle(cx, cy, NODE_RADIUS + nodeExpand, pFocalGoldBeaconHalo)
            }
        }

        val photoBitmap = avatarBitmapCache[p.id]?.takeIf { !it.isRecycled }
        if (photoBitmap != null) {
            val bmpPaint = if (!p.isLiving) pBmpDeceasedNormal else pBmpNormal
            val inset = 1.8f * dp
            tempBitmapRect.set(cx - NODE_RADIUS + inset, cy - NODE_RADIUS + inset, cx + NODE_RADIUS - inset, cy + NODE_RADIUS - inset)
            canvas.drawCircle(cx, cy, NODE_RADIUS, basePaint)
            canvas.drawBitmap(photoBitmap, null, tempBitmapRect, bmpPaint)
            canvas.drawCircle(cx, cy, NODE_RADIUS - inset, pPhotoSepRing)
        } else {
            canvas.drawCircle(cx, cy, NODE_RADIUS, basePaint)
            if (hairPaint != null) {
                canvas.drawCircle(cx, cy, NODE_RADIUS - 4f * dp, hairPaint)
            }
            val initials = cardDisplayCache[p.id]?.initials ?: p.avatarMonogram
            val prevTextSize = monoPaint.textSize
            if (initials.length >= 3) monoPaint.textSize = prevTextSize * 0.86f
            canvas.drawText(initials, cx, cy + monoPaint.textSize / 3f, monoPaint)
            monoPaint.textSize = prevTextSize
        }
        canvas.drawCircle(cx, cy, NODE_RADIUS, borderPaint)

        // Deceased Memorial Symbol (†)
        if (!p.isLiving) {
            val badgeX = cx - NODE_RADIUS * 0.7f
            val badgeY = cy - NODE_RADIUS * 0.7f
            canvas.drawCircle(badgeX, badgeY, 13f, pMemBg)
            canvas.drawText("†", badgeX, badgeY + 4f, pMemTxt)
        }
        // Verified ✓
        if (p.documents.isNotEmpty()) {
            val badgeX = cx + NODE_RADIUS * 0.7f
            val badgeY = cy - NODE_RADIUS * 0.7f
            canvas.drawCircle(badgeX, badgeY, 13f, pCheckBg)
            canvas.drawText("✓", badgeX, badgeY + 4.5f, pCheckTxt)
        }
        // Voice Capsule 🎙
        if (p.voiceCapsules.isNotEmpty()) {
            val badgeX = cx + NODE_RADIUS * 0.7f
            val badgeY = cy + NODE_RADIUS * 0.7f
            canvas.drawCircle(badgeX, badgeY, 13f, pVoiceBadgeBg)
            canvas.drawText("🎙", badgeX, badgeY + 4f, pVoiceBadgeTxt)
        }

        // Labels
        if (showKinshipLabels) {
            canvas.drawText(relationLabel, cx, cy + NODE_RADIUS + 34f, pDashedLabel)
        }
        val fullName = "${p.firstName} ${p.lastName}".trim()
        val displayPedigreeName = cardDisplayCache[p.id]?.displayFullName ?: fullName
        canvas.drawText(displayPedigreeName, cx, cy + NODE_RADIUS + (if (showKinshipLabels) 58f else 36f), pFirstName)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isOrganizeMode && !isViewerMode && mode != "PEDIGREE") {
            val canvasX = toCanvasX(event.x)
            val canvasY = toCanvasY(event.y)

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val hitHandle = waypointHandles.find { h ->
                        val dx = canvasX - h.x
                        val dy = canvasY - h.y
                        kotlin.math.sqrt(dx * dx + dy * dy) <= 28f * dp
                    }
                    if (hitHandle != null) {
                        draggedHandle = hitHandle
                        dragStartTouchX = canvasX
                        dragStartTouchY = canvasY
                        dragStartBusY = hitHandle.y
                        dragStartOffsetDp = (hitHandle.y - hitHandle.defaultY) / dp
                        dragStartDropX = hitHandle.x
                        isDraggingInOrganize = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }

                    val hitCard = hitAreas.reversed().find { h ->
                        !h.tag.startsWith("add:") &&
                            !h.tag.startsWith("ancestor:") &&
                            !h.tag.startsWith("clan:") &&
                            !h.tag.startsWith("homeClan:") &&
                            !h.tag.startsWith("coParentNext:") &&
                            !h.tag.startsWith("clanGenUp:") &&
                            !h.tag.startsWith("clanGenDown:") &&
                            !h.tag.startsWith("clanSibNext:") &&
                            !h.tag.startsWith("fold:") &&
                            !h.tag.startsWith("former") &&
                            kotlin.math.abs(canvasX - h.cx) <= CARD_W / 2f &&
                            kotlin.math.abs(canvasY - h.cy) <= CARD_H / 2f
                    }
                    if (hitCard != null) {
                        draggedCardPersonId = hitCard.tag
                        dragStartColSlotOffset = customNodePositions[hitCard.tag]?.colSlotOffset ?: 0f
                        dragLockedGenRow = gridResult?.nodeByPersonId?.get(hitCard.tag)?.genRow ?: 0
                        dragStartTouchX = canvasX
                        dragStartTouchY = canvasY
                        isDraggingInOrganize = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    if (isDraggingInOrganize) {
                        val dx = canvasX - dragStartTouchX
                        val dy = canvasY - dragStartTouchY

                        if (draggedHandle != null) {
                            val handle = draggedHandle!!
                            val newY = (dragStartBusY + dy).coerceIn(handle.minY, handle.maxY)
                            val offsetDp = (newY - handle.defaultY) / dp
                            handle.y = newY
                            customBusOffsets[handle.busId] = CustomBusOffset(
                                busId = handle.busId,
                                yBus = newY,
                                dropX = handle.x,
                                offsetDp = offsetDp
                            )
                            precomputeMainTreeConnectorsAndHitAreas()
                            invalidate()
                            return true
                        }

                        if (draggedCardPersonId != null) {
                            val pid = draggedCardPersonId!!
                            val deltaSlots = dx / SLOT_PITCH_X
                            val snappedOffset = kotlin.math.round((dragStartColSlotOffset + deltaSlots) * 2f) / 2f
                            val prevOffset = customNodePositions[pid]?.colSlotOffset ?: 0f
                            if (kotlin.math.abs(snappedOffset - prevOffset) > 0.01f) {
                                if (kotlin.math.abs(snappedOffset) < 0.01f) {
                                    customNodePositions.remove(pid)
                                } else {
                                    customNodePositions[pid] = CustomNodePosition(
                                        x = 0f,
                                        y = 0f,
                                        colSlotOffset = snappedOffset,
                                        lockedGenRow = dragLockedGenRow
                                    )
                                }
                                computeMainDownwardLayout()
                                invalidate()
                            }
                            return true
                        }
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDraggingInOrganize) {
                        if (draggedHandle != null) {
                            val handle = draggedHandle!!
                            if (kotlin.math.abs(handle.y - dragStartBusY) > 3f) {
                                val newOffsetDp = (handle.y - handle.defaultY) / dp
                                undoStack.push(
                                    LayoutHistoryAction.BendLine(
                                        busId = handle.busId,
                                        prevYBus = dragStartBusY,
                                        newYBus = handle.y,
                                        prevDropX = dragStartDropX,
                                        newDropX = handle.x,
                                        prevOffsetDp = dragStartOffsetDp,
                                        newOffsetDp = newOffsetDp
                                    )
                                )
                                onUndoStackChanged?.invoke(undoStack.size)
                                onLayoutModified?.invoke()
                            }
                        } else if (draggedCardPersonId != null) {
                            val pid = draggedCardPersonId!!
                            val endOffset = customNodePositions[pid]?.colSlotOffset ?: 0f
                            if (kotlin.math.abs(endOffset - dragStartColSlotOffset) > 0.01f) {
                                undoStack.push(
                                    LayoutHistoryAction.MoveNode(
                                        personId = pid,
                                        spouseId = null,
                                        prevX = dragStartColSlotOffset,
                                        prevY = dragLockedGenRow.toFloat(),
                                        newX = endOffset,
                                        newY = dragLockedGenRow.toFloat()
                                    )
                                )
                                onUndoStackChanged?.invoke(undoStack.size)
                                onLayoutModified?.invoke()
                            }
                        }

                        draggedHandle = null
                        draggedCardPersonId = null
                        draggedSpouseId = null
                        isDraggingInOrganize = false
                        parent?.requestDisallowInterceptTouchEvent(false)
                        return true
                    }
                }
            }
        }

        val action = event.actionMasked
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                hadMultiTouchInGesture = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                hadMultiTouchInGesture = true
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                lastPinchEndMs = SystemClock.uptimeMillis()
            }
        }

        scaleDetector.onTouchEvent(event)
        // Always forward to GestureDetector so its internal pointer anchor stays continuously
        // synchronized across pointer add/lift while onScroll/tap guards suppress drag during pinch.
        gestureDetector.onTouchEvent(event)

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            isPinchScaling = false
            hadMultiTouchInGesture = false
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    fun undoLastAction() {
        if (undoStack.isEmpty()) return
        when (val action = undoStack.pop()) {
            is LayoutHistoryAction.MoveNode -> {
                if (kotlin.math.abs(action.prevX) < 0.01f) {
                    customNodePositions.remove(action.personId)
                } else {
                    customNodePositions[action.personId] = CustomNodePosition(
                        x = 0f,
                        y = 0f,
                        colSlotOffset = action.prevX,
                        lockedGenRow = action.prevY.toInt()
                    )
                }
                computeMainDownwardLayout()
            }
            is LayoutHistoryAction.BendLine -> {
                val handle = waypointHandles.find { it.busId == action.busId }
                val restoredY = if (handle != null && action.prevOffsetDp != null) {
                    (handle.defaultY + action.prevOffsetDp * dp).coerceIn(handle.minY, handle.maxY)
                } else {
                    action.prevYBus
                }
                handle?.y = restoredY
                if (action.prevOffsetDp != null && kotlin.math.abs(action.prevOffsetDp) < 0.05f) {
                    customBusOffsets.remove(action.busId)
                } else {
                    customBusOffsets[action.busId] = CustomBusOffset(
                        busId = action.busId,
                        yBus = restoredY,
                        dropX = action.prevDropX,
                        offsetDp = action.prevOffsetDp
                    )
                }
                precomputeMainTreeConnectorsAndHitAreas()
            }
        }
        invalidate()
        onUndoStackChanged?.invoke(undoStack.size)
        onLayoutModified?.invoke()
    }

    fun resetCustomLayout() {
        customNodePositions.clear()
        customBusOffsets.clear()
        undoStack.clear()
        computeLayout()
        invalidate()
        onUndoStackChanged?.invoke(0)
        onLayoutModified?.invoke()
    }

    fun exportCustomLayout(treeId: String): CustomTreeLayout {
        return CustomTreeLayout(
            treeId = treeId,
            nodePositions = customNodePositions.toMap(),
            busOffsets = customBusOffsets.toMap(),
            updatedAt = System.currentTimeMillis()
        )
    }

    fun applyCustomLayout(layout: CustomTreeLayout) {
        val clean = CustomTreeLayout.sanitize(layout)
        customNodePositions.clear()
        customNodePositions.putAll(clean.nodePositions)
        customBusOffsets.clear()
        customBusOffsets.putAll(clean.busOffsets)
        computeLayout()
        invalidate()
    }

    fun toCanvasX(screenX: Float): Float {
        val originX = offsetX + (width - canvasW) / 2f
        val pivotX = width / 2f
        return (screenX - pivotX) / scaleFactor + pivotX - originX
    }

    fun toCanvasY(screenY: Float): Float {
        val originY = offsetY + MARGIN / 2f
        val pivotY = height / 2f
        return (screenY - pivotY) / scaleFactor + pivotY - originY
    }

    private fun handleTap(screenX: Float, screenY: Float) {
        if (allPersons.isEmpty()) {
            if (!isViewerMode) {
                val fx = width - 48f * dp; val fy = height - 48f * dp
                val dx = screenX - fx; val dy = screenY - fy
                if (sqrt(dx * dx + dy * dy) <= 32f * dp) { onAddFirst() }
            }
            return
        }

        if (mode != "PEDIGREE" && !isExportMode) {
            // Check Floating Linked Reference Spotlight Banner buttons first (screen space!)
            val activeOrigin = activeLinkedOriginId
            if (activeOrigin != null && !linkedBannerRect.isEmpty && linkedBannerRect.contains(screenX, screenY)) {
                when {
                    linkedJumpBtnRect.contains(screenX, screenY) -> {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        centerOnPerson(activeOrigin, animate = true, updateFocal = false)
                    }
                    linkedProfileBtnRect.contains(screenX, screenY) -> {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        activeLinkedOriginId = null
                        invalidate()
                        onOpenPerson(activeOrigin)
                    }
                    linkedCloseBtnRect.contains(screenX, screenY) -> {
                        activeLinkedOriginId = null
                        invalidate()
                    }
                }
                return
            }
            val rulerHit = stickyRulerHitRects.firstOrNull { (_, rect) -> rect.contains(screenX, screenY) }
            if (rulerHit != null) {
                scrollToGeneration(rulerHit.first)
                return
            }
        }

        val originX = offsetX + (width - canvasW) / 2f
        val originY = offsetY + MARGIN / 2f
        val pivotX = width / 2f
        val pivotY = height / 2f

        val cx = (screenX - pivotX) / scaleFactor + pivotX - originX
        val cy = (screenY - pivotY) / scaleFactor + pivotY - originY

        hitAreas.reversed().forEach { h ->
            val dx = cx - h.cx
            val dy = cy - h.cy
            val isInside = if (h.w > 0f && h.h > 0f) {
                abs(dx) <= h.w / 2f && abs(dy) <= h.h / 2f
            } else {
                sqrt(dx * dx + dy * dy) <= h.r
            }
            if (isInside) {
                when {
                    h.tag.startsWith("linkedRef:") -> {
                        val originId = h.tag.removePrefix("linkedRef:")
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        activeLinkedOriginId = if (activeLinkedOriginId == originId) null else originId
                        invalidate()
                    }
                    h.tag.startsWith("linkedOrigin:") -> {
                        val originId = h.tag.removePrefix("linkedOrigin:")
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        activeLinkedOriginId = if (activeLinkedOriginId == originId) null else originId
                        invalidate()
                    }
                    h.tag.startsWith("homeClan:") -> {
                        val homeKey = h.tag.removePrefix("homeClan:")
                        if (!foldedHomeClanKeys.remove(homeKey)) {
                            foldedHomeClanKeys.add(homeKey)
                        }
                        hasInitializedAutoFold = true
                        computeMainDownwardLayout()
                        resetView()
                    }
                    h.tag.startsWith("coParentNext:") -> {
                        val hubId = h.tag.removePrefix("coParentNext:")
                        val wing = gridResult?.extraCoParentWings?.firstOrNull { it.hubPersonId == hubId }
                        if (wing != null && wing.entries.size >= 2) {
                            if (wing.entries.size == 2) {
                                activeCoParentIndexByHub[hubId] = (wing.activeIndex + 1) % 2
                                hasInitializedAutoFold = true
                                computeMainDownwardLayout()
                                invalidate()
                            } else {
                                onOpenExtraCoParentPicker?.invoke(wing)
                            }
                        }
                    }
                    h.tag.startsWith("clan:") -> {
                        val clanKey = h.tag.removePrefix("clan:")
                        val unfolding = clanKey !in unfoldedClanKeys
                        if (unfolding) {
                            if (isFocusFoldEnabled) {
                                unfoldedClanKeys.clear()
                                fullExpandedClanKeys.clear()
                                clanGenDepthByKey.clear()
                                clanSiblingPageByKey.clear()
                            }
                            unfoldedClanKeys.add(clanKey)
                            fullExpandedClanKeys.remove(clanKey)
                            clanGenDepthByKey[clanKey] = 1
                            clanSiblingPageByKey[clanKey] = 0
                        } else {
                            unfoldedClanKeys.remove(clanKey)
                            fullExpandedClanKeys.remove(clanKey)
                            clanGenDepthByKey.remove(clanKey)
                            clanSiblingPageByKey.remove(clanKey)
                        }
                        hasInitializedAutoFold = true
                        computeMainDownwardLayout()
                        resetView()
                    }
                    h.tag.startsWith("clanFullToggle:") -> {
                        val clanKey = h.tag.removePrefix("clanFullToggle:")
                        unfoldedClanKeys.add(clanKey)
                        if (!fullExpandedClanKeys.add(clanKey)) {
                            fullExpandedClanKeys.remove(clanKey)
                        }
                        hasInitializedAutoFold = true
                        computeMainDownwardLayout()
                        resetView()
                    }
                    h.tag.startsWith("clanGenUp:") -> {
                        val clanKey = h.tag.removePrefix("clanGenUp:")
                        unfoldedClanKeys.add(clanKey)
                        val ctrl = gridResult?.clanPaginationControls?.firstOrNull { it.clanKey == clanKey }
                        val curDepth = clanGenDepthByKey[clanKey] ?: ctrl?.currentGenDepth ?: 1
                        val maxDepth = ctrl?.maxGenDepth ?: (curDepth + 1)
                        clanGenDepthByKey[clanKey] = (curDepth + 1).coerceAtMost(maxDepth.coerceAtLeast(1))
                        hasInitializedAutoFold = true
                        computeMainDownwardLayout()
                        invalidate()
                    }
                    h.tag.startsWith("clanGenDown:") -> {
                        val clanKey = h.tag.removePrefix("clanGenDown:")
                        clanGenDepthByKey[clanKey] = 1
                        hasInitializedAutoFold = true
                        computeMainDownwardLayout()
                        invalidate()
                    }
                    h.tag.startsWith("clanSibNext:") -> {
                        val clanKey = h.tag.removePrefix("clanSibNext:")
                        unfoldedClanKeys.add(clanKey)
                        val ctrl = gridResult?.clanPaginationControls?.firstOrNull { it.clanKey == clanKey }
                        val curPage = clanSiblingPageByKey[clanKey] ?: ctrl?.currentSiblingPage ?: 0
                        val totalPages = ctrl?.totalSiblingPages ?: 1
                        clanSiblingPageByKey[clanKey] = if (curPage >= totalPages) 0 else curPage + 1
                        hasInitializedAutoFold = true
                        computeMainDownwardLayout()
                        invalidate()
                    }
                    h.tag.startsWith("fold:") -> {
                        val uKey = h.tag.removePrefix("fold:")
                        val wasAutoFoldedByClanPagination = gridResult?.activeFoldedUnions?.contains(uKey) == true &&
                            uKey !in foldedUnionIds
                        if (wasAutoFoldedByClanPagination) {
                            unfoldedPaginatedChildUnions.add(uKey)
                        } else if (uKey in unfoldedPaginatedChildUnions && uKey !in foldedUnionIds) {
                            unfoldedPaginatedChildUnions.remove(uKey)
                        } else if (isFocusFoldEnabled) {
                            val next = TreeGridLayoutEngine.applyFocusFoldToggle(displayPersons, uKey, foldedUnionIds, focalPersonId)
                            foldedUnionIds.clear()
                            foldedUnionIds.addAll(next)
                        } else {
                            if (!foldedUnionIds.add(uKey)) foldedUnionIds.remove(uKey)
                        }
                        hasInitializedAutoFold = true
                        computeMainDownwardLayout()
                        invalidate()
                    }
                    h.tag.startsWith("add:") -> {
                        val isTraceMode = mode == "TRACE_HIGHLIGHT" && (highlightIds.isNotEmpty() || mrcaPersonId != null)
                        val targetId = h.tag.removePrefix("add:")
                        if (!isTraceMode || highlightIds.contains(targetId) || targetId == mrcaPersonId) {
                            onAddChild(targetId)
                        }
                    }
                    h.tag.startsWith("ancestor:") -> {
                        val parts = h.tag.removePrefix("ancestor:").split(":")
                        val childId = parts.getOrNull(0).orEmpty()
                        val isFather = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: true
                        onAddAncestor(childId, isFather)
                    }
                    h.tag.startsWith("inlaw:") -> {
                        val parentId = h.tag.removePrefix("inlaw:")
                        centerOnPerson(parentId, animate = true)
                    }
                    h.tag.startsWith("formerToggle:") -> {
                        val hubId = h.tag.removePrefix("formerToggle:")
                        if (!expandedFormerWingHubIds.add(hubId)) {
                            expandedFormerWingHubIds.remove(hubId)
                        }
                        computeMainDownwardLayout()
                        invalidate()
                    }
                    h.tag.startsWith("formerPrev:") -> {
                        val hubId = h.tag.removePrefix("formerPrev:")
                        val wing = gridResult?.formerSpouseWings?.firstOrNull { it.hubPersonId == hubId }
                        if (wing != null && wing.entries.isNotEmpty()) {
                            val total = wing.entries.size
                            val cur = activeFormerIndexByHub[hubId] ?: wing.activeIndex
                            activeFormerIndexByHub[hubId] = (cur - 1 + total) % total
                            expandedFormerWingHubIds.add(hubId)
                            computeMainDownwardLayout()
                            invalidate()
                        }
                    }
                    h.tag.startsWith("formerNext:") -> {
                        val hubId = h.tag.removePrefix("formerNext:")
                        val wing = gridResult?.formerSpouseWings?.firstOrNull { it.hubPersonId == hubId }
                        if (wing != null && wing.entries.isNotEmpty()) {
                            val total = wing.entries.size
                            val cur = activeFormerIndexByHub[hubId] ?: wing.activeIndex
                            activeFormerIndexByHub[hubId] = (cur + 1) % total
                            expandedFormerWingHubIds.add(hubId)
                            computeMainDownwardLayout()
                            invalidate()
                        }
                    }
                    h.tag.startsWith("formerPick:") -> {
                        val hubId = h.tag.removePrefix("formerPick:")
                        val wing = gridResult?.formerSpouseWings?.firstOrNull { it.hubPersonId == hubId }
                        if (wing != null) {
                            onOpenFormerSpousePicker?.invoke(wing)
                        }
                    }
                    else -> {
                        setAdoptiveFocusPerson(h.tag)
                        onOpenPerson(h.tag)
                    }
                }
                return
            }
        }
        if (activeLinkedOriginId != null) {
            activeLinkedOriginId = null
            invalidate()
        }
        if (adoptiveFocusPersonId != null) {
            setAdoptiveFocusPerson(null)
        }
    }

    /**
     * Renders a crisp dual-theme (Light Parchment or Dark Forest) visual bitmap of the family tree
     * with optional relationship legend for PNG exports.
     */
    fun exportToBitmap(
        persons: List<Person>,
        treeName: String = "Family Tree",
        customLayout: CustomTreeLayout? = null,
        isDarkMode: Boolean = false,
        showLegend: Boolean = true,
        scopeLabel: String = "",
        privacyNotice: String = ""
    ): Bitmap {
        isExportMode = true
        val prevMode = mode
        val prevFocal = focalPersonId
        val prevPersons = allPersons
        val prevCustomNodes = customNodePositions.toMap()
        val prevCustomBuses = customBusOffsets.toMap()
        val wasDark = ThemePreferences.isDarkTheme(context)

        try {
            if (isDarkMode) applyDarkPalette() else applyLightPalette()
            mode = "MAIN"
            focalPersonId = null
            allPersons = persons
            if (customLayout != null) {
                val clean = CustomTreeLayout.sanitize(customLayout)
                customNodePositions.clear()
                customNodePositions.putAll(clean.nodePositions)
                customBusOffsets.clear()
                customBusOffsets.putAll(clean.busOffsets)
            }

            val diameter = (NODE_RADIUS * 2).toInt().coerceAtLeast(96)
            persons.forEach { p ->
                val sig = com.example.btproject2.utils.GenderMedallionPalette.photoSignature(p.photoBase64)
                if (sig.isEmpty()) {
                    avatarBitmapCache.remove(p.id)
                    avatarPhotoSignatureCache.remove(p.id)
                } else if (avatarPhotoSignatureCache[p.id] != sig || avatarBitmapCache[p.id]?.isRecycled != false) {
                    val raw = DocumentHelper.decodeBase64Bitmap(p.photoBase64, targetSize = diameter)
                    if (raw != null) {
                        val circ = DocumentHelper.getCircularBitmap(raw, diameter)
                        if (raw != circ && !raw.isRecycled) {
                            raw.recycle()
                        }
                        avatarBitmapCache[p.id] = circ
                        avatarPhotoSignatureCache[p.id] = sig
                    }
                }
            }

            updateDisplayPersons()

            var minX = Float.MAX_VALUE; var maxX = 0f
            var minY = Float.MAX_VALUE; var maxY = 0f
            if (posMap.isEmpty()) {
                minX = 0f; maxX = 1200f
                minY = 0f; maxY = 800f
            } else {
                posMap.values.forEach {
                    minX = minOf(minX, it.x - CARD_W * 0.7f)
                    maxX = maxOf(maxX, it.x + CARD_W * 0.7f)
                    minY = minOf(minY, it.y - CARD_H * 0.7f)
                    maxY = maxOf(maxY, it.y + CARD_H * 0.7f)
                }
                precomputedLinkedRefs.forEach { lr ->
                    minX = minOf(minX, lr.cx - CARD_W * 0.72f)
                    maxX = maxOf(maxX, lr.cx + CARD_W * 0.72f)
                    minY = minOf(minY, lr.cy - CARD_H * 0.72f)
                    maxY = maxOf(maxY, lr.cy + CARD_H * 0.72f)
                }
                precomputedRoutedAdoptives.forEach { ra ->
                    minX = minOf(minX, ra.minX)
                    maxX = maxOf(maxX, ra.maxX)
                    minY = minOf(minY, ra.minY)
                    maxY = maxOf(maxY, ra.maxY)
                }
                precomputedCrossGenMarriages.forEach { cgm ->
                    minX = minOf(minX, cgm.minX)
                    maxX = maxOf(maxX, cgm.maxX)
                    minY = minOf(minY, cgm.minY)
                    maxY = maxOf(maxY, cgm.maxY)
                }
            }
            val treeW = (maxX - minX).coerceAtLeast(800f)
            val treeH = (maxY - minY).coerceAtLeast(600f)

            val padding = 84f
            val headerScale = (treeW / 1400f).coerceIn(1.0f, 1.8f)
            val headerH = 138f * headerScale
            val footerLegendH = if (showLegend) 96f * headerScale else 44f

            val bmpW = (treeW + padding * 2).toInt().coerceAtLeast(1400)
            val bmpH = (treeH + headerH + footerLegendH + padding * 2).toInt().coerceAtLeast(940)

            val maxDim = 4096f
            val scale = if (bmpW > maxDim || bmpH > maxDim) {
                minOf(maxDim / bmpW, maxDim / bmpH)
            } else {
                1.0f
            }

            val finalW = (bmpW * scale).toInt()
            val finalH = (bmpH * scale).toInt()

            val bmp = Bitmap.createBitmap(finalW, finalH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            if (scale != 1.0f) {
                canvas.scale(scale, scale)
            }

            val bgColor = if (isDarkMode) Color.parseColor("#11100E") else Color.parseColor("#F7F3EA")
            val cardColor = if (isDarkMode) Color.parseColor("#1A1816") else Color.parseColor("#FFFDF8")
            val borderColor = if (isDarkMode) Color.parseColor("#D98A4E") else Color.parseColor("#A94D0B")
            val titleColor = if (isDarkMode) Color.parseColor("#F2EDE6") else Color.parseColor("#221B15")
            val subColor = if (isDarkMode) Color.parseColor("#D98A4E") else Color.parseColor("#A94D0B")
            val metaColor = if (isDarkMode) Color.parseColor("#A89F94") else Color.parseColor("#5A5045")
            val legDivider = if (isDarkMode) Color.parseColor("#2E2A25") else Color.parseColor("#DDD2BE")

            canvas.drawColor(bgColor)

            val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor; style = Paint.Style.FILL }
            val headerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = borderColor; style = Paint.Style.STROKE; strokeWidth = 2.2f * headerScale
            }
            val headerRect = RectF(padding, padding * 0.55f, bmpW - padding, headerH + padding * 0.55f)
            canvas.drawRoundRect(headerRect, 18f * headerScale, 18f * headerScale, headerPaint)
            canvas.drawRoundRect(headerRect, 18f * headerScale, 18f * headerScale, headerBorderPaint)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = titleColor; textSize = 30f * headerScale; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = subColor; textSize = 14.5f * headerScale; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = metaColor; textSize = 13.5f * headerScale
            }

            val dateStr = java.text.SimpleDateFormat("MMMM d, yyyy", java.util.Locale.getDefault()).format(java.util.Date())
            val livingCount = persons.count { it.isLiving }
            val deceasedCount = persons.size - livingCount
            val scopeTag = if (scopeLabel.isNotBlank()) "  ·  $scopeLabel" else ""
            val privTag = if (privacyNotice.isNotBlank()) "   |   $privacyNotice" else ""
            val hideVitalStats = isViewerMode && treePrivacy.hideDeceasedStatus

            canvas.drawText("$treeName — Lineage Poster", padding + 26f * headerScale, padding * 0.55f + 46f * headerScale, titlePaint)
            canvas.drawText("KINTRACE ARCHIVAL GENEALOGICAL CHART$scopeTag", padding + 26f * headerScale, padding * 0.55f + 78f * headerScale, subPaint)
            val statsLine = if (hideVitalStats) {
                "Total Kinfolk: ${persons.size}   |   Vital Status Protected   |   Exported: $dateStr$privTag"
            } else {
                "Total Kinfolk: ${persons.size}   |   Living: $livingCount   |   Memorial (†): $deceasedCount   |   Exported: $dateStr$privTag"
            }
            canvas.drawText(
                statsLine,
                padding + 26f * headerScale,
                padding * 0.55f + 108f * headerScale,
                metaPaint
            )

            canvas.save()
            val originX = padding - minX
            val originY = headerH + padding * 0.9f - minY
            canvas.translate(originX, originY)
            drawMainTree(
                canvas = canvas,
                isTraceMode = false,
                cullLeft = -100000f,
                cullRight = 100000f,
                cullTop = -100000f,
                cullBottom = 100000f
            )
            canvas.restore()

            val footerBaseY = bmpH - padding * 0.55f
            val rulePaint = Paint().apply { color = legDivider; strokeWidth = 1.5f * headerScale }
            canvas.drawLine(padding, footerBaseY - footerLegendH + 14f, bmpW - padding, footerBaseY - footerLegendH + 14f, rulePaint)

            if (showLegend) {
                drawExportRelationshipLegend(canvas, padding, footerBaseY - footerLegendH * 0.48f, headerScale, isDarkMode, metaColor, borderColor)
            }

            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = metaColor; textSize = 13f * headerScale; textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("KinTrace Certified Archive  ·  $dateStr", bmpW - padding, footerBaseY - 10f, footerPaint)
            return bmp
        } finally {
            isExportMode = false
            mode = prevMode
            focalPersonId = prevFocal
            allPersons = prevPersons
            customNodePositions.clear()
            customNodePositions.putAll(prevCustomNodes)
            customBusOffsets.clear()
            customBusOffsets.putAll(prevCustomBuses)
            if (wasDark) applyDarkPalette() else applyLightPalette()
            if (allPersons.isNotEmpty()) {
                updateDisplayPersons()
            }
        }
    }

    private fun drawExportRelationshipLegend(
        canvas: Canvas,
        startX: Float,
        centerY: Float,
        scale: Float,
        isDarkMode: Boolean,
        textColor: Int,
        bioColor: Int
    ) {
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            textSize = 13.5f * scale
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val solidLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMode) Color.parseColor("#6B6257") else bioColor
            strokeWidth = 3f * scale
        }
        val adoptLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMode) Color.parseColor("#D4A359") else Color.parseColor("#B45309")
            strokeWidth = 2.6f * scale
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f * scale, 5f * scale), 0f)
        }
        val marriageLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMode) Color.parseColor("#D4A359") else Color.parseColor("#B4496D")
            strokeWidth = 3f * scale
        }

        var x = startX
        val seg = 28f * scale
        canvas.drawLine(x, centerY - 4f * scale, x + seg, centerY - 4f * scale, solidLine)
        canvas.drawText("Biological", x + seg + 8f * scale, centerY, labelPaint)
        x += seg + labelPaint.measureText("Biological") + 30f * scale

        canvas.drawLine(x, centerY - 4f * scale, x + seg, centerY - 4f * scale, adoptLine)
        canvas.drawText("Adoptive Link", x + seg + 8f * scale, centerY, labelPaint)
        x += seg + labelPaint.measureText("Adoptive Link") + 30f * scale

        canvas.drawLine(x, centerY - 4f * scale, x + seg, centerY - 4f * scale, marriageLine)
        canvas.drawText("Marriage / Remarriage", x + seg + 8f * scale, centerY, labelPaint)
        x += seg + labelPaint.measureText("Marriage / Remarriage") + 30f * scale

        canvas.drawText("† Memorial Record", x, centerY, labelPaint)
    }

    /**
     * Draws the full family tree directly as pure vector paths onto a PDF Canvas inside [targetRect]
     * without allocating an intermediate pixel bitmap.
     */
    fun renderVectorTreeOnPdfCanvas(
        canvas: Canvas,
        targetRect: RectF,
        persons: List<Person>,
        customLayout: CustomTreeLayout? = null,
        isDarkMode: Boolean = false
    ) {
        isExportMode = true
        val prevMode = mode
        val prevFocal = focalPersonId
        val prevPersons = allPersons
        val prevCustomNodes = customNodePositions.toMap()
        val prevCustomBuses = customBusOffsets.toMap()
        val wasDark = ThemePreferences.isDarkTheme(context)

        try {
            if (isDarkMode) applyDarkPalette() else applyLightPalette()
            mode = "MAIN"
            focalPersonId = null
            allPersons = persons
            if (customLayout != null) {
                val clean = CustomTreeLayout.sanitize(customLayout)
                customNodePositions.clear()
                customNodePositions.putAll(clean.nodePositions)
                customBusOffsets.clear()
                customBusOffsets.putAll(clean.busOffsets)
            }
            updateDisplayPersons()

            val (minX, minY, maxX, maxY) = computeExportWorldBounds()
            val worldW = (maxX - minX).coerceAtLeast(400f)
            val worldH = (maxY - minY).coerceAtLeast(300f)
            val pad = 12f
            val availW = (targetRect.width() - pad * 2f).coerceAtLeast(100f)
            val availH = (targetRect.height() - pad * 2f).coerceAtLeast(100f)
            val fitScale = minOf(availW / worldW, availH / worldH)
            val drawLeft = targetRect.left + pad + (availW - worldW * fitScale) * 0.5f
            val drawTop = targetRect.top + pad + (availH - worldH * fitScale) * 0.5f

            canvas.save()
            canvas.clipRect(targetRect)
            canvas.translate(drawLeft, drawTop)
            canvas.scale(fitScale, fitScale)
            canvas.translate(-minX, -minY)
            drawMainTree(
                canvas = canvas,
                isTraceMode = false,
                cullLeft = -100000f,
                cullRight = 100000f,
                cullTop = -100000f,
                cullBottom = 100000f
            )
            canvas.restore()
        } finally {
            isExportMode = false
            mode = prevMode
            focalPersonId = prevFocal
            allPersons = prevPersons
            customNodePositions.clear()
            customNodePositions.putAll(prevCustomNodes)
            customBusOffsets.clear()
            customBusOffsets.putAll(prevCustomBuses)
            if (wasDark) applyDarkPalette() else applyLightPalette()
            if (allPersons.isNotEmpty()) {
                updateDisplayPersons()
            }
        }
    }

    /**
     * Slices wide multi-generation trees across Landscape A4 (`842 x 595 pt`) tiled wall pages
     * with subtle crop guides and sheet coordinates (`Sheet 1 of N · R1 C1`). Returns pages added.
     */
    fun renderTiledTreePagesToPdf(
        pdfDoc: android.graphics.pdf.PdfDocument,
        startPageNumber: Int,
        persons: List<Person>,
        treeName: String,
        customLayout: CustomTreeLayout? = null,
        isDarkMode: Boolean = false
    ): Int {
        isExportMode = true
        val prevMode = mode
        val prevFocal = focalPersonId
        val prevPersons = allPersons
        val prevCustomNodes = customNodePositions.toMap()
        val prevCustomBuses = customBusOffsets.toMap()
        val wasDark = ThemePreferences.isDarkTheme(context)

        var pagesAdded = 0
        try {
            if (isDarkMode) applyDarkPalette() else applyLightPalette()
            mode = "MAIN"
            focalPersonId = null
            allPersons = persons
            if (customLayout != null) {
                val clean = CustomTreeLayout.sanitize(customLayout)
                customNodePositions.clear()
                customNodePositions.putAll(clean.nodePositions)
                customBusOffsets.clear()
                customBusOffsets.putAll(clean.busOffsets)
            }
            updateDisplayPersons()

            val (minX, minY, maxX, maxY) = computeExportWorldBounds()
            val worldW = (maxX - minX).coerceAtLeast(600f)
            val worldH = (maxY - minY).coerceAtLeast(400f)

            val cols = when {
                worldW > 4200f -> 3
                worldW > 1800f -> 2
                else -> 1
            }
            val rows = if (worldH > 2200f) 2 else 1

            val pageW = 842
            val pageH = 595
            val margin = 32f
            val headerH = 38f
            val footerH = 22f
            val tileRect = RectF(margin, margin + headerH, pageW - margin, pageH - margin - footerH)

            val paperBg = if (isDarkMode) Color.parseColor("#11100E") else Color.parseColor("#FAF7F0")
            val accent = if (isDarkMode) Color.parseColor("#D98A4E") else Color.parseColor("#A94D0B")
            val ink = if (isDarkMode) Color.parseColor("#F2EDE6") else Color.parseColor("#221B15")
            val muted = if (isDarkMode) Color.parseColor("#A89F94") else Color.parseColor("#665B4F")
            val border = if (isDarkMode) Color.parseColor("#2E2A25") else Color.parseColor("#DDD2BE")

            val tileWWorld = worldW / cols.toFloat()
            val tileHWorld = worldH / rows.toFloat()

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val pageNum = startPageNumber + pagesAdded
                    val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create()
                    val page = pdfDoc.startPage(pageInfo)
                    val canvas = page.canvas

                    canvas.drawColor(paperBg)
                    val pHead = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = ink; textSize = 13f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                    }
                    val pBadge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = accent; textSize = 9.5f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT
                    }
                    val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 8.5f }
                    val pRule = Paint().apply { color = border; strokeWidth = 1f }

                    canvas.drawText("$treeName — Printable Tiled Wall Chart", margin, margin + 15f, pHead)
                    canvas.drawText("Align dashed borders when tiling prints  ·  Row ${r + 1} of $rows, Col ${c + 1} of $cols", margin, margin + 28f, pSub)
                    canvas.drawText("SHEET R${r + 1}·C${c + 1}", pageW - margin, margin + 16f, pBadge)
                    canvas.drawLine(margin, tileRect.top - 4f, pageW - margin, tileRect.top - 4f, pRule)

                    val tileLeftW = minX + c * tileWWorld
                    val tileTopW = minY + r * tileHWorld
                    val scaleFit = minOf(tileRect.width() / tileWWorld, tileRect.height() / tileHWorld)
                    val offX = tileRect.left + (tileRect.width() - tileWWorld * scaleFit) * 0.5f
                    val offY = tileRect.top + (tileRect.height() - tileHWorld * scaleFit) * 0.5f

                    canvas.save()
                    canvas.clipRect(tileRect)
                    canvas.translate(offX, offY)
                    canvas.scale(scaleFit, scaleFit)
                    canvas.translate(-tileLeftW, -tileTopW)
                    drawMainTree(
                        canvas = canvas,
                        isTraceMode = false,
                        cullLeft = tileLeftW - CARD_W,
                        cullRight = tileLeftW + tileWWorld + CARD_W,
                        cullTop = tileTopW - CARD_H,
                        cullBottom = tileTopW + tileHWorld + CARD_H
                    )
                    canvas.restore()

                    val pCrop = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = border
                        style = Paint.Style.STROKE
                        strokeWidth = 0.8f
                        pathEffect = android.graphics.DashPathEffect(floatArrayOf(5f, 4f), 0f)
                    }
                    canvas.drawRect(tileRect, pCrop)
                    canvas.drawText("KinTrace Tiled Wall Poster  ·  Page $pageNum", margin, pageH - 14f, pSub)

                    pdfDoc.finishPage(page)
                    pagesAdded++
                }
            }
        } finally {
            isExportMode = false
            mode = prevMode
            focalPersonId = prevFocal
            allPersons = prevPersons
            customNodePositions.clear()
            customNodePositions.putAll(prevCustomNodes)
            customBusOffsets.clear()
            customBusOffsets.putAll(prevCustomBuses)
            if (wasDark) applyDarkPalette() else applyLightPalette()
            if (allPersons.isNotEmpty()) {
                updateDisplayPersons()
            }
        }
        return pagesAdded
    }

    private fun computeExportWorldBounds(): FloatArray {
        var minX = Float.MAX_VALUE
        var maxX = 0f
        var minY = Float.MAX_VALUE
        var maxY = 0f
        if (posMap.isEmpty()) {
            return floatArrayOf(0f, 0f, 1200f, 800f)
        }
        posMap.values.forEach {
            minX = minOf(minX, it.x - CARD_W * 0.72f)
            maxX = maxOf(maxX, it.x + CARD_W * 0.72f)
            minY = minOf(minY, it.y - CARD_H * 0.72f)
            maxY = maxOf(maxY, it.y + CARD_H * 0.72f)
        }
        precomputedLinkedRefs.forEach { lr ->
            minX = minOf(minX, lr.cx - CARD_W * 0.72f)
            maxX = maxOf(maxX, lr.cx + CARD_W * 0.72f)
            minY = minOf(minY, lr.cy - CARD_H * 0.72f)
            maxY = maxOf(maxY, lr.cy + CARD_H * 0.72f)
        }
        precomputedRoutedAdoptives.forEach { ra ->
            minX = minOf(minX, ra.minX)
            maxX = maxOf(maxX, ra.maxX)
            minY = minOf(minY, ra.minY)
            maxY = maxOf(maxY, ra.maxY)
        }
        precomputedCrossGenMarriages.forEach { cgm ->
            minX = minOf(minX, cgm.minX)
            maxX = maxOf(maxX, cgm.maxX)
            minY = minOf(minY, cgm.minY)
            maxY = maxOf(maxY, cgm.maxY)
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }

    fun getNodeScreenBounds(personId: String): RectF? {
        val h = hitAreas.find { it.tag == personId } ?: return null
        val originX = offsetX + (width - canvasW) / 2f
        val originY = offsetY + MARGIN / 2f
        val pivotX = width / 2f
        val pivotY = height / 2f

        val halfW = if (h.w > 0f) h.w / 2f else h.r
        val halfH = if (h.h > 0f) h.h / 2f else h.r

        val screenLeft = (h.cx - halfW + originX - pivotX) * scaleFactor + pivotX
        val screenTop = (h.cy - halfH + originY - pivotY) * scaleFactor + pivotY
        val screenRight = (h.cx + halfW + originX - pivotX) * scaleFactor + pivotX
        val screenBottom = (h.cy + halfH + originY - pivotY) * scaleFactor + pivotY

        val loc = IntArray(2)
        getLocationOnScreen(loc)
        return RectF(
            screenLeft + loc[0],
            screenTop + loc[1],
            screenRight + loc[0],
            screenBottom + loc[1]
        )
    }

    fun getFirstVisiblePersonId(): String? {
        return hitAreas.firstOrNull { !it.tag.startsWith("add:") && !it.tag.startsWith("ancestor:") }?.tag
    }
}