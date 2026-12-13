package com.example.btproject2.ui.activities

import android.animation.ObjectAnimator
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.example.btproject2.R
import com.example.btproject2.education.EducationalContentRepository
import com.example.btproject2.engine.FanChartLayoutEngine.FanColorLens
import com.example.btproject2.engine.FanChartLayoutEngine.FanMode
import com.example.btproject2.engine.FanChartLayoutEngine.FanShape
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.ui.dialogs.HeritagePassBottomSheetDialog
import com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet
import com.example.btproject2.ui.views.ArchiveSealProgressView
import com.example.btproject2.ui.views.ExportSpecimenPreviewView
import com.example.btproject2.ui.views.ExportSpecimenPreviewView.FormatType
import com.example.btproject2.ui.views.ExportSpecimenPreviewView.SpecimenState
import com.example.btproject2.ui.views.FanChartView
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.CsvExporter
import com.example.btproject2.utils.ExportPrivacySanitizer
import com.example.btproject2.utils.ExportPrivacySanitizer.ExportTreeScope
import com.example.btproject2.utils.GedcomExporter
import com.example.btproject2.utils.HeirloomPdfBookGenerator
import com.example.btproject2.utils.HeirloomPdfBookGenerator.PdfBookOptions
import com.example.btproject2.utils.HeirloomPdfBookGenerator.PdfChartMode
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.KinTraceSpotlightManager
import com.example.btproject2.utils.ThemePreferences
import com.example.btproject2.utils.TreePreferences
import com.example.btproject2.utils.TreePrivacyPolicyEngine
import com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Redesigned Direction 1 Archival Folio Studio for exporting KinTrace genealogical records:
 * - True vector PDF Heirloom Book (Portrait Cover + Landscape Fan/Tree/Tiled Chart + Family Group Sheets + Wrapped Registry + Surname Index)
 * - Dual-Theme Tree Chart PNG (Light Parchment & Dark Forest + Scope + Relationship Legend)
 * - Circular Fan Chart Poster PNG (180°/250°/360° + Whole Clan / Ancestor Wheel + 4 Color Lenses)
 * - Strict GEDCOM 5.5.1 Archive & 39-Column Excel-Safe CSV
 * - Unified RA 10173 Living Member Privacy Shield across every export
 */
class ExportTreeActivity : AppCompatActivity() {

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()
    private var treeId = ""
    private var treeName = "Family Tree"
    private var currentTree: FamilyTree? = null
    private var treePrivacy: PrivacySettings = PrivacySettings()
    private var persons: List<Person> = emptyList()
    private var isStrictOwner = false
    private var effectiveRole: EffectiveTreeRole = EffectiveTreeRole.VIEWER
    private var isRoleResolved: Boolean = false

    // Export Options State
    private var selectedFormat: FormatType = FormatType.PDF
    private var isDarkPaper: Boolean = false
    private var protectLiving: Boolean = true
    private var pdfChartMode: PdfChartMode = PdfChartMode.AUTO
    private var pdfIncludeFamilySheets: Boolean = true
    private var pdfIncludeSurnameIndex: Boolean = true
    private var pngScope: ExportTreeScope = ExportTreeScope.FULL_CLAN
    private var pngIncludeLegend: Boolean = true
    private var fanShape: FanShape = FanShape.FULL_WHEEL_360
    private var fanMode: FanMode = FanMode.ALL_CLAN
    private var fanLens: FanColorLens = FanColorLens.GENERATION
    private var fanFocalPersonId: String? = null
    private var csvIncludeBio: Boolean = true
    private var isExporting: Boolean = false

    // UI Views
    private lateinit var tvExportHeading: TextView
    private lateinit var tvTreePillBadge: TextView
    private lateinit var tvSpecimenKicker: TextView
    private lateinit var tvSpecimenBadge: TextView
    private lateinit var tvSpecimenFileName: TextView
    private lateinit var tvSpecimenSpecs: TextView
    private lateinit var exportSpecimenView: ExportSpecimenPreviewView

    private lateinit var layoutFormatRail: FrameLayout
    private lateinit var viewRailIndicator: View
    private lateinit var tabFormats: List<Triple<FormatType, ImageView, TextView>>

    private lateinit var tvSmartNote: TextView
    private lateinit var layoutConfigLedger: ViewGroup
    private lateinit var rowPaperStyle: View
    private lateinit var tvPaperStyleSub: TextView
    private lateinit var btnPaperLight: TextView
    private lateinit var btnPaperDark: TextView

    private lateinit var sectionPdfOptions: View
    private lateinit var sectionPngOptions: View
    private lateinit var sectionFanOptions: View
    private lateinit var sectionGedcomOptions: View
    private lateinit var sectionCsvOptions: View
    private lateinit var dividerPrivacyRow: View

    private lateinit var chipPdfChartAuto: TextView
    private lateinit var chipPdfChartFan: TextView
    private lateinit var chipPdfChartTiled: TextView
    private lateinit var switchPdfFamilySheets: Switch
    private lateinit var switchPdfSurnameIndex: Switch

    private lateinit var chipPngFull: TextView
    private lateinit var chipPngBranch: TextView
    private lateinit var chipPngTop4: TextView
    private lateinit var switchPngLegend: Switch

    private lateinit var btnFan180: TextView
    private lateinit var btnFan250: TextView
    private lateinit var btnFan360: TextView
    private lateinit var btnFanModeClan: TextView
    private lateinit var btnFanModeAncestor: TextView
    private lateinit var tvFanFocalSub: TextView
    private lateinit var chipLensGen: TextView
    private lateinit var chipLensBranch: TextView
    private lateinit var chipLensVital: TextView
    private lateinit var chipLensBlood: TextView

    private lateinit var switchCsvBio: Switch
    private lateinit var switchPrivacyProtect: Switch
    private lateinit var tvPrivacyProtectSub: TextView

    private lateinit var tvCtaMetaLeft: TextView
    private lateinit var tvCtaMetaRight: TextView
    private lateinit var btnExport: View
    private lateinit var tvBtnExportText: TextView

    // Seal Ceremony Overlay
    private lateinit var overlayExportCeremony: View
    private lateinit var cardCeremonySheet: View
    private lateinit var archiveSealView: ArchiveSealProgressView
    private lateinit var tvCeremonyKicker: TextView
    private lateinit var tvCeremonyTitle: TextView
    private lateinit var tvCeremonySub: TextView
    private lateinit var stepLabels: List<TextView>
    private lateinit var layoutCeremonyActions: View
    private lateinit var btnCeremonyDone: TextView
    private lateinit var btnCeremonyShare: TextView
    private lateinit var btnCeremonyOpen: TextView

    private var lastSavedUri: Uri? = null
    private var lastSavedMime: String = "application/pdf"
    private var lastSavedFileName: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_export_tree)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)

        treeName = intent.getStringExtra("TREE_NAME")
            ?: intent.getStringExtra("treeName")
            ?: TreePreferences.getActiveTreeName(this).ifBlank { "Family Tree" }

        isDarkPaper = false // Default PDF & Chart exports to ink-saving Light Parchment

        bindViews()
        setupListeners()

        val initialFmt = if (intent.getBooleanExtra("PREFER_FAN_EXPORT", false)) FormatType.FAN else FormatType.PDF
        selectFormat(initialFmt, animate = false)
        layoutFormatRail.post { positionRailThumb(initialFmt, animate = false) }

        loadData()
        refreshAllUi()
    }

    private val accessGuard = com.example.btproject2.sync.ActiveTreeAccessGuard()

    override fun onStart() {
        super.onStart()
        val effectiveTreeId = treeId.ifBlank { TreePreferences.getActiveTreeId(this) }
        accessGuard.attach(this, effectiveTreeId) { loadData() }
    }

    override fun onStop() {
        accessGuard.detach()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        KinTraceSpotlightManager.showTutorialIfNotSeen(
            this,
            KinTraceSpotlightManager.TutorialFeatureKey.EXPORT_TREE,
            treeId = treeId
        )
    }

    private fun bindViews() {
        tvExportHeading = findViewById(R.id.tvExportHeading)
        AdaptiveLayoutHelper.applySerifHeading(tvExportHeading)

        tvTreePillBadge = findViewById(R.id.tvTreePillBadge)
        tvSpecimenKicker = findViewById(R.id.tvSpecimenKicker)
        tvSpecimenBadge = findViewById(R.id.tvSpecimenBadge)
        tvSpecimenFileName = findViewById(R.id.tvSpecimenFileName)
        tvSpecimenSpecs = findViewById(R.id.tvSpecimenSpecs)
        exportSpecimenView = findViewById(R.id.exportSpecimenView)

        layoutFormatRail = findViewById(R.id.layoutFormatRail)
        viewRailIndicator = findViewById(R.id.viewRailIndicator)
        tabFormats = listOf(
            Triple(FormatType.PDF, findViewById(R.id.ivTabPdf), findViewById(R.id.tvTabPdf)),
            Triple(FormatType.PNG, findViewById(R.id.ivTabPng), findViewById(R.id.tvTabPng)),
            Triple(FormatType.FAN, findViewById(R.id.ivTabFan), findViewById(R.id.tvTabFan)),
            Triple(FormatType.GEDCOM, findViewById(R.id.ivTabGedcom), findViewById(R.id.tvTabGedcom)),
            Triple(FormatType.CSV, findViewById(R.id.ivTabCsv), findViewById(R.id.tvTabCsv))
        )

        tvSmartNote = findViewById(R.id.tvSmartNote)
        layoutConfigLedger = findViewById(R.id.layoutConfigLedger)
        rowPaperStyle = findViewById(R.id.rowPaperStyle)
        tvPaperStyleSub = findViewById(R.id.tvPaperStyleSub)
        btnPaperLight = findViewById(R.id.btnPaperLight)
        btnPaperDark = findViewById(R.id.btnPaperDark)

        sectionPdfOptions = findViewById(R.id.sectionPdfOptions)
        sectionPngOptions = findViewById(R.id.sectionPngOptions)
        sectionFanOptions = findViewById(R.id.sectionFanOptions)
        sectionGedcomOptions = findViewById(R.id.sectionGedcomOptions)
        sectionCsvOptions = findViewById(R.id.sectionCsvOptions)
        dividerPrivacyRow = findViewById(R.id.dividerPrivacyRow)

        chipPdfChartAuto = findViewById(R.id.chipPdfChartAuto)
        chipPdfChartFan = findViewById(R.id.chipPdfChartFan)
        chipPdfChartTiled = findViewById(R.id.chipPdfChartTiled)
        switchPdfFamilySheets = findViewById(R.id.switchPdfFamilySheets)
        switchPdfSurnameIndex = findViewById(R.id.switchPdfSurnameIndex)

        chipPngFull = findViewById(R.id.chipPngFull)
        chipPngBranch = findViewById(R.id.chipPngBranch)
        chipPngTop4 = findViewById(R.id.chipPngTop4)
        switchPngLegend = findViewById(R.id.switchPngLegend)

        btnFan180 = findViewById(R.id.btnFan180)
        btnFan250 = findViewById(R.id.btnFan250)
        btnFan360 = findViewById(R.id.btnFan360)
        btnFanModeClan = findViewById(R.id.btnFanModeClan)
        btnFanModeAncestor = findViewById(R.id.btnFanModeAncestor)
        tvFanFocalSub = findViewById(R.id.tvFanFocalSub)
        chipLensGen = findViewById(R.id.chipLensGen)
        chipLensBranch = findViewById(R.id.chipLensBranch)
        chipLensVital = findViewById(R.id.chipLensVital)
        chipLensBlood = findViewById(R.id.chipLensBlood)

        switchCsvBio = findViewById(R.id.switchCsvBio)
        switchPrivacyProtect = findViewById(R.id.switchPrivacyProtect)
        tvPrivacyProtectSub = findViewById(R.id.tvPrivacyProtectSub)

        tvCtaMetaLeft = findViewById(R.id.tvCtaMetaLeft)
        tvCtaMetaRight = findViewById(R.id.tvCtaMetaRight)
        btnExport = findViewById(R.id.btnExport)
        tvBtnExportText = findViewById(R.id.tvBtnExportText)

        overlayExportCeremony = findViewById(R.id.overlayExportCeremony)
        cardCeremonySheet = findViewById(R.id.cardCeremonySheet)
        archiveSealView = findViewById(R.id.archiveSealView)
        tvCeremonyKicker = findViewById(R.id.tvCeremonyKicker)
        tvCeremonyTitle = findViewById(R.id.tvCeremonyTitle)
        tvCeremonySub = findViewById(R.id.tvCeremonySub)
        stepLabels = listOf(
            findViewById(R.id.tvCeremonyStep1),
            findViewById(R.id.tvCeremonyStep2),
            findViewById(R.id.tvCeremonyStep3),
            findViewById(R.id.tvCeremonyStep4)
        )
        layoutCeremonyActions = findViewById(R.id.layoutCeremonyActions)
        btnCeremonyDone = findViewById(R.id.btnCeremonyDone)
        btnCeremonyShare = findViewById(R.id.btnCeremonyShare)
        btnCeremonyOpen = findViewById(R.id.btnCeremonyOpen)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnQuickAssistExport).setOnClickListener {
            KinTraceQuickAssistBottomSheet.newInstance(
                EducationalContentRepository.QuickAssistContext.EXPORT_TREE
            ).show(supportFragmentManager, "QuickAssistExport")
        }

        findViewById<View>(R.id.cardPdf).setOnClickListener { selectFormat(FormatType.PDF) }
        findViewById<View>(R.id.cardPng).setOnClickListener { selectFormat(FormatType.PNG) }
        findViewById<View>(R.id.cardFanPng).setOnClickListener { selectFormat(FormatType.FAN) }
        findViewById<View>(R.id.cardGedcom).setOnClickListener { selectFormat(FormatType.GEDCOM) }
        findViewById<View>(R.id.cardCsv).setOnClickListener { selectFormat(FormatType.CSV) }

        btnPaperLight.setOnClickListener { isDarkPaper = false; refreshAllUi() }
        btnPaperDark.setOnClickListener { isDarkPaper = true; refreshAllUi() }

        chipPdfChartAuto.setOnClickListener { pdfChartMode = PdfChartMode.AUTO; refreshAllUi() }
        chipPdfChartFan.setOnClickListener { pdfChartMode = PdfChartMode.FAN_360; refreshAllUi() }
        chipPdfChartTiled.setOnClickListener { pdfChartMode = PdfChartMode.TILED_WALL; refreshAllUi() }

        switchPdfFamilySheets.setOnCheckedChangeListener { _, checked ->
            pdfIncludeFamilySheets = checked
            refreshFooterAndSpecimen(animate = false)
        }
        switchPdfSurnameIndex.setOnCheckedChangeListener { _, checked ->
            pdfIncludeSurnameIndex = checked
            refreshFooterAndSpecimen(animate = false)
        }

        chipPngFull.setOnClickListener { pngScope = ExportTreeScope.FULL_CLAN; refreshAllUi() }
        chipPngBranch.setOnClickListener { pngScope = ExportTreeScope.DIRECT_BRANCH; refreshAllUi() }
        chipPngTop4.setOnClickListener { pngScope = ExportTreeScope.TOP_4_GENS; refreshAllUi() }
        switchPngLegend.setOnCheckedChangeListener { _, checked ->
            pngIncludeLegend = checked
            refreshFooterAndSpecimen(animate = true)
        }

        btnFan180.setOnClickListener { fanShape = FanShape.HALF_180; refreshAllUi() }
        btnFan250.setOnClickListener { fanShape = FanShape.HORSESHOE_250; refreshAllUi() }
        btnFan360.setOnClickListener { fanShape = FanShape.FULL_WHEEL_360; refreshAllUi() }

        btnFanModeClan.setOnClickListener {
            fanMode = FanMode.ALL_CLAN
            refreshAllUi()
        }
        btnFanModeAncestor.setOnClickListener {
            if (persons.isEmpty()) {
                fanMode = FanMode.ANCESTOR_WHEEL
                refreshAllUi()
            } else {
                promptAncestorWheelPerson()
            }
        }

        chipLensGen.setOnClickListener { fanLens = FanColorLens.GENERATION; refreshAllUi() }
        chipLensBranch.setOnClickListener { fanLens = FanColorLens.FAMILY_BRANCH; refreshAllUi() }
        chipLensVital.setOnClickListener { fanLens = FanColorLens.VITAL_STATUS; refreshAllUi() }
        chipLensBlood.setOnClickListener { fanLens = FanColorLens.BLOODLINE; refreshAllUi() }

        switchCsvBio.setOnCheckedChangeListener { _, checked ->
            csvIncludeBio = checked
            refreshFooterAndSpecimen(animate = false)
        }

        switchPrivacyProtect.setOnCheckedChangeListener { _, checked ->
            val resolved = ExportPrivacySanitizer.resolvePolicy(treePrivacy, isStrictOwner, checked)
            if (resolved.lockedByOwner && !checked) {
                switchPrivacyProtect.isChecked = true
                KinTraceAlert.show(this, "Tree owner privacy rules require living member protection.")
                return@setOnCheckedChangeListener
            }
            protectLiving = checked
            refreshFooterAndSpecimen(animate = true)
        }

        // Tactile press-scale animation on Primary Export CTA
        btnExport.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90L).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
            }
            false
        }
        btnExport.setOnClickListener { handleExportClick() }

        btnCeremonyDone.setOnClickListener { dismissCeremony() }
        btnCeremonyShare.setOnClickListener {
            dismissCeremony()
            lastSavedUri?.let { shareExportedFile(it, lastSavedMime, lastSavedFileName) }
        }
        btnCeremonyOpen.setOnClickListener {
            dismissCeremony()
            lastSavedUri?.let { openExportedFile(it, lastSavedMime, lastSavedFileName) }
        }
    }

    private fun loadData() {
        val currentUid = authHelper.getCurrentUser()?.uid.orEmpty()
        btnExport.isEnabled = false
        isRoleResolved = false

        if (treeId.isNotBlank()) {
            firestoreHelper.getPrivacySettings(
                treeId,
                onSuccess = { settings ->
                    treePrivacy = settings
                    syncPrivacyToggleState()
                    refreshAllUi()
                },
                onFailure = {
                    treePrivacy = PrivacySettings(treeId = treeId, isPrivateTree = true, protectLivingRelatives = true)
                    syncPrivacyToggleState()
                }
            )
            firestoreHelper.getTree(
                treeId,
                onSuccess = { tree ->
                    currentTree = tree
                    if (tree != null && tree.name.isNotBlank()) {
                        treeName = tree.name
                    }
                    firestoreHelper.getUserMembership(
                        userId = currentUid,
                        treeId = treeId,
                        onSuccess = { membership ->
                            effectiveRole = TreePrivacyPolicyEngine.resolveEffectiveRole(
                                currentUserId = currentUid,
                                tree = tree,
                                member = membership,
                                privacy = treePrivacy,
                                networkFailed = false
                            )
                            isStrictOwner = effectiveRole.isOwnerOrCoOwner
                            isRoleResolved = true
                            syncPrivacyToggleState()
                            refreshAllUi()
                        },
                        onFailure = {
                            effectiveRole = EffectiveTreeRole.VIEWER
                            isStrictOwner = false
                            isRoleResolved = true
                            syncPrivacyToggleState()
                            refreshAllUi()
                        }
                    )
                },
                onFailure = {
                    effectiveRole = EffectiveTreeRole.VIEWER
                    isStrictOwner = false
                    isRoleResolved = true
                    syncPrivacyToggleState()
                    refreshAllUi()
                }
            )
        } else {
            effectiveRole = EffectiveTreeRole.VIEWER
            isStrictOwner = false
            isRoleResolved = true
            syncPrivacyToggleState()
        }

        firestoreHelper.getPersonsByTree(
            treeId,
            onSuccess = { rawList ->
                val list = com.example.btproject2.engine.TreeValidationIntegrityGuard.sanitizeForTreePlotting(rawList)
                persons = list
                if (fanFocalPersonId == null) {
                    fanFocalPersonId = GenerationHierarchyEngine.findBestPedigreeFocalMember(list)?.id
                        ?: list.firstOrNull()?.id
                }
                refreshAllUi()
            },
            onFailure = {
                toast("Failed to load family members: ${it.message}")
            }
        )
    }

    private fun syncPrivacyToggleState() {
        val policy = ExportPrivacySanitizer.resolvePolicy(treePrivacy, isStrictOwner, protectLiving)
        if (policy.lockedByOwner) {
            protectLiving = true
            switchPrivacyProtect.isChecked = true
            switchPrivacyProtect.isEnabled = false
            tvPrivacyProtectSub.text = "Enforced by Tree Owner privacy settings (RA 10173)"
        } else {
            switchPrivacyProtect.isEnabled = true
            tvPrivacyProtectSub.text = "Hides living birth dates & private profiles (RA 10173)"
        }
        enforceRoleExportPermissions()
    }

    private fun enforceRoleExportPermissions() {
        val caps = TreePrivacyPolicyEngine.capabilitiesFor(effectiveRole, treePrivacy)
        val rawFormat = selectedFormat == FormatType.CSV || selectedFormat == FormatType.GEDCOM
        val allowedForCurrentSelection = when {
            !isRoleResolved -> false
            !caps.hasActiveRoleOrKeepsake(rawFormat) -> false
            else -> true
        }
        btnExport.isEnabled = allowedForCurrentSelection
        btnExport.alpha = if (allowedForCurrentSelection) 1f else 0.48f
    }

    private fun TreePrivacyPolicyEngine.RoleCapabilities.hasActiveRoleOrKeepsake(isRawBackup: Boolean): Boolean {
        if (!canViewTree) return false
        return if (isRawBackup) canExportRawBackup else canExportKeepsake
    }

    private fun promptAncestorWheelPerson() {
        val candidates = persons.sortedWith(compareBy<Person> { it.lastName }.thenBy { it.firstName })
        if (candidates.isEmpty()) return
        val names = candidates.map { person ->
            val vLabel = TreePrivacyPolicyEngine.displayVitalStatusLabel(person, treePrivacy, effectiveRole)
            val dName = TreePrivacyPolicyEngine.displayNameFor(person, treePrivacy, effectiveRole)
            "$dName ($vLabel)"
        }.toTypedArray()
        KinTraceModalDialog.Builder(this)
            .setKicker("ANCESTOR WHEEL CENTER")
            .setTitle("Center Chart On Relative")
            .setItems(names) { _, which ->
                fanFocalPersonId = candidates[which].id
                fanMode = FanMode.ANCESTOR_WHEEL
                refreshAllUi()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun selectFormat(format: FormatType, animate: Boolean = true) {
        selectedFormat = format
        positionRailThumb(format, animate)

        if (animate) {
            val trans = AutoTransition().apply {
                duration = 210L
                interpolator = DecelerateInterpolator()
            }
            TransitionManager.beginDelayedTransition(layoutConfigLedger, trans)
        }
        refreshAllUi(animateSpecimen = animate)
    }

    private fun positionRailThumb(format: FormatType, animate: Boolean) {
        val trackW = layoutFormatRail.width - layoutFormatRail.paddingStart - layoutFormatRail.paddingEnd
        if (trackW <= 0) return
        val tabW = trackW / 5f
        val lp = viewRailIndicator.layoutParams
        lp.width = tabW.toInt()
        viewRailIndicator.layoutParams = lp

        val idx = FormatType.entries.indexOf(format).coerceAtLeast(0)
        val targetX = idx * tabW
        if (animate) {
            ObjectAnimator.ofFloat(viewRailIndicator, View.TRANSLATION_X, targetX).apply {
                duration = 260L
                interpolator = DecelerateInterpolator()
                start()
            }
        } else {
            viewRailIndicator.translationX = targetX
        }
    }

    private fun refreshAllUi(animateSpecimen: Boolean = false) {
        val accentCol = getColor(R.color.pillar_accent)
        val mutedCol = getColor(R.color.pillar_ink_3)
        tabFormats.forEach { (fmt, icon, label) ->
            val col = if (fmt == selectedFormat) accentCol else mutedCol
            icon.imageTintList = ColorStateList.valueOf(col)
            label.setTextColor(col)
        }

        // Section visibility per format
        val showPaper = selectedFormat == FormatType.PDF || selectedFormat == FormatType.PNG || selectedFormat == FormatType.FAN
        rowPaperStyle.visibility = if (showPaper) View.VISIBLE else View.GONE
        sectionPdfOptions.visibility = if (selectedFormat == FormatType.PDF) View.VISIBLE else View.GONE
        sectionPngOptions.visibility = if (selectedFormat == FormatType.PNG) View.VISIBLE else View.GONE
        sectionFanOptions.visibility = if (selectedFormat == FormatType.FAN) View.VISIBLE else View.GONE
        sectionGedcomOptions.visibility = if (selectedFormat == FormatType.GEDCOM) View.VISIBLE else View.GONE
        sectionCsvOptions.visibility = if (selectedFormat == FormatType.CSV) View.VISIBLE else View.GONE
        dividerPrivacyRow.visibility = if (selectedFormat == FormatType.GEDCOM || selectedFormat == FormatType.CSV) View.VISIBLE else View.VISIBLE

        btnPaperLight.text = if (selectedFormat == FormatType.FAN) "Linen" else "Parchment"
        tvPaperStyleSub.text = if (isDarkPaper) "Dark Emerald & Gold edition" else "Light Parchment saves printer ink"
        updateSegPair(btnPaperLight, btnPaperDark, !isDarkPaper)

        // PDF chips
        chipPdfChartAuto.text = if (persons.size >= 25) "Auto (Fan Chart)" else "Auto (Vector Tree)"
        updateChipGroup(
            listOf(
                chipPdfChartAuto to (pdfChartMode == PdfChartMode.AUTO),
                chipPdfChartFan to (pdfChartMode == PdfChartMode.FAN_360),
                chipPdfChartTiled to (pdfChartMode == PdfChartMode.TILED_WALL)
            )
        )

        // PNG chips
        updateChipGroup(
            listOf(
                chipPngFull to (pngScope == ExportTreeScope.FULL_CLAN),
                chipPngBranch to (pngScope == ExportTreeScope.DIRECT_BRANCH),
                chipPngTop4 to (pngScope == ExportTreeScope.TOP_4_GENS)
            )
        )

        // Fan controls
        updateThreeSeg(btnFan180, btnFan250, btnFan360, when (fanShape) {
            FanShape.HALF_180 -> 0
            FanShape.HORSESHOE_250 -> 1
            FanShape.FULL_WHEEL_360 -> 2
        })
        updateSegPair(btnFanModeClan, btnFanModeAncestor, fanMode == FanMode.ALL_CLAN)
        val focalName = persons.firstOrNull { it.id == fanFocalPersonId }?.firstName
        tvFanFocalSub.text = if (fanMode == FanMode.ANCESTOR_WHEEL && !focalName.isNullOrBlank()) {
            "Centered on $focalName (tap Ancestor to switch)"
        } else {
            "Whole Clan or centered Ancestor Wheel"
        }
        updateChipGroup(
            listOf(
                chipLensGen to (fanLens == FanColorLens.GENERATION),
                chipLensBranch to (fanLens == FanColorLens.FAMILY_BRANCH),
                chipLensVital to (fanLens == FanColorLens.VITAL_STATUS),
                chipLensBlood to (fanLens == FanColorLens.BLOODLINE)
            )
        )

        refreshFooterAndSpecimen(animateSpecimen)
    }

    private fun updateSegPair(left: TextView, right: TextView, isLeftActive: Boolean) {
        val activeCol = getColor(R.color.pillar_accent)
        val idleCol = getColor(R.color.pillar_ink_2)
        if (isLeftActive) {
            left.setBackgroundResource(R.drawable.bg_export_seg_active)
            left.setTextColor(activeCol)
            right.background = null
            right.setTextColor(idleCol)
        } else {
            left.background = null
            left.setTextColor(idleCol)
            right.setBackgroundResource(R.drawable.bg_export_seg_active)
            right.setTextColor(activeCol)
        }
    }

    private fun updateThreeSeg(b0: TextView, b1: TextView, b2: TextView, activeIdx: Int) {
        val activeCol = getColor(R.color.pillar_accent)
        val idleCol = getColor(R.color.pillar_ink_2)
        listOf(b0, b1, b2).forEachIndexed { idx, tv ->
            if (idx == activeIdx) {
                tv.setBackgroundResource(R.drawable.bg_export_seg_active)
                tv.setTextColor(activeCol)
            } else {
                tv.background = null
                tv.setTextColor(idleCol)
            }
        }
    }

    private fun updateChipGroup(pairs: List<Pair<TextView, Boolean>>) {
        val activeCol = getColor(R.color.pillar_accent)
        val idleCol = getColor(R.color.pillar_ink_2)
        pairs.forEach { (tv, active) ->
            tv.setBackgroundResource(if (active) R.drawable.bg_export_chip_on else R.drawable.bg_export_chip_off)
            tv.setTextColor(if (active) activeCol else idleCol)
        }
    }

    private fun refreshFooterAndSpecimen(animate: Boolean) {
        val cleanName = if (treeName.isNotBlank() && treeName != "Family") treeName else "Family Tree"
        tvTreePillBadge.text = "$cleanName · ${persons.size}"

        val livingCount = persons.count { it.isLiving }
        val genMap = GenerationHierarchyEngine.computeGenerations1Based(persons)
        val genCount = persons.maxOfOrNull { GenerationHierarchyEngine.getGeneration(genMap, it.id) ?: 1 } ?: 1
        val marriageCount = computeUniqueMarriageUnionsCount(persons)

        val caps = TreePrivacyPolicyEngine.capabilitiesFor(effectiveRole, treePrivacy)
        val rawFormat = selectedFormat == FormatType.CSV || selectedFormat == FormatType.GEDCOM
        val effectiveLivingCount = if (!isStrictOwner && treePrivacy.hideDeceasedStatus) 0 else livingCount

        val (kicker, badge, ext, ctaTitle) = when (selectedFormat) {
            FormatType.PDF -> arrayOf("LIVE SPECIMEN · PDF HEIRLOOM BOOK", "Vector Print", "Heritage_Book.pdf", "Export PDF Book")
            FormatType.PNG -> arrayOf("LIVE SPECIMEN · TREE CHART PNG", "300 DPI", "Tree_Chart.png", "Export Tree PNG")
            FormatType.FAN -> arrayOf("LIVE SPECIMEN · FAN CHART POSTER", "Framing Ready", "Fan_Poster.png", "Export Fan Poster")
            FormatType.GEDCOM -> arrayOf("LIVE SPECIMEN · GEDCOM 5.5.1 ARCHIVE", "Owner Backup", "Lineage.ged", "Export GEDCOM")
            FormatType.CSV -> arrayOf("LIVE SPECIMEN · CSV SPREADSHEET", "Owner Backup", "Directory.csv", "Export CSV Sheet")
        }
        tvSpecimenKicker.text = kicker
        tvSpecimenBadge.text = badge
        tvSpecimenFileName.text = getSafeTreeFileName(ext)
        tvSpecimenSpecs.text = if (persons.size == 1) "1 Member" else "${persons.size} Members"
        tvBtnExportText.text = when {
            !isRoleResolved -> "Verifying access..."
            rawFormat && !caps.canExportRawBackup -> "Owner Backup Only"
            !caps.canExportKeepsake -> "Viewer Exports Locked"
            else -> ctaTitle
        }

        tvSmartNote.text = when {
            !isRoleResolved ->
                "Checking your tree permissions and privacy settings..."
            rawFormat && !caps.canExportRawBackup ->
                "Raw CSV spreadsheets and GEDCOM backups are restricted to the Tree Owner only."
            !caps.canExportKeepsake ->
                "The Tree Owner currently keeps exports turned off for read-only Viewers."
            selectedFormat == FormatType.PDF && persons.size >= 25 ->
                "Smart Chart: ${persons.size} members detected — Page 2 uses a crisp vector 360° Fan Chart so zero names are squished."
            selectedFormat == FormatType.PNG && persons.size >= 80 && pngScope == ExportTreeScope.FULL_CLAN ->
                "Tip for ${persons.size} members: Try Direct Branch or Fan Poster to keep every card razor-sharp when printed."
            selectedFormat == FormatType.GEDCOM ->
                "Strict GEDCOM 5.5.1: Validated for FamilySearch, Ancestry & MyHeritage with DD MMM YYYY dates and wrapped notes."
            else ->
                "All exports honor your latest remarriages, adoptive ties, voice counts, and living-member privacy rules."
        }

        val leftSummary = when (selectedFormat) {
            FormatType.PDF -> {
                val secs = 3 + (if (pdfIncludeFamilySheets) 1 else 0) + (if (pdfIncludeSurnameIndex) 1 else 0)
                "PDF Heirloom Book · $secs sections"
            }
            FormatType.PNG -> "Tree PNG · ${pngScope.label} · ${if (isDarkPaper) "Forest" else "Parchment"}"
            FormatType.FAN -> "${fanShape.degrees.toInt()}° Fan Poster · ${fanLens.label} lens"
            FormatType.GEDCOM -> "GEDCOM 5.5.1 · ${persons.size} INDI · $marriageCount FAM"
            FormatType.CSV -> "CSV Register · ${persons.size} rows · 39 cols"
        }
        tvCtaMetaLeft.text = leftSummary
        tvCtaMetaRight.text = if (protectLiving) "Living Protected" else "Full Unredacted"

        exportSpecimenView.updateSpec(
            SpecimenState(
                format = selectedFormat,
                treeName = cleanName,
                memberCount = persons.size,
                livingCount = effectiveLivingCount,
                generationCount = genCount,
                marriageCount = marriageCount,
                isDarkPaper = isDarkPaper,
                protectLiving = protectLiving,
                pdfChartMode = pdfChartMode,
                pngLegend = pngIncludeLegend,
                pngScopeLabel = pngScope.label,
                fanShape = fanShape,
                fanMode = fanMode,
                fanLens = fanLens
            ),
            animate = animate
        )
        enforceRoleExportPermissions()
    }

    private fun effectivePolicy(): ExportPrivacySanitizer.ExportPrivacyPolicy {
        return ExportPrivacySanitizer.resolvePolicy(treePrivacy, isStrictOwner, protectLiving)
    }

    private fun handleExportClick() {
        if (isExporting) return
        val caps = TreePrivacyPolicyEngine.capabilitiesFor(effectiveRole, treePrivacy)
        val rawFormat = selectedFormat == FormatType.CSV || selectedFormat == FormatType.GEDCOM
        if (!isRoleResolved) {
            toast("Verifying your access permissions...")
            return
        }
        if (rawFormat && !caps.canExportRawBackup) {
            toast("Only the Tree Owner can export raw GEDCOM or CSV backups.")
            return
        }
        if (!caps.canExportKeepsake) {
            toast("The Tree Owner has disabled Viewer exports for this family tree.")
            return
        }
        if (persons.isEmpty()) {
            toast("No family members to export yet.")
            return
        }

        val isPrem = currentTree?.isPremium == true || (currentTree?.effectiveQuota ?: 50) >= 200
        if (!isPrem && (selectedFormat == FormatType.PNG || selectedFormat == FormatType.FAN)) {
            val sheet = HeritagePassBottomSheetDialog.newInstance(
                treeId = treeId,
                treeName = treeName,
                currentQuota = currentTree?.effectiveQuota ?: 50,
                currentCount = persons.size,
                isPremium = false
            )
            sheet.onPassUnlocked = {
                currentTree?.isPremium = true
                runSelectedExport()
            }
            sheet.show(supportFragmentManager, "ExportPassGatekeeper")
            return
        }

        runSelectedExport()
    }

    private fun runSelectedExport() {
        when (selectedFormat) {
            FormatType.PDF -> {
                firestoreHelper.logUserPlatformTrail("EXPORT_PDF_REPORT", "EXPORTS", "User {user} exported an official PDF bloodline report.")
                exportPdfBook()
            }
            FormatType.PNG -> {
                firestoreHelper.logUserPlatformTrail("EXPORT_PNG", "EXPORTS", "User {user} exported a family tree PNG image.")
                exportTreePng()
            }
            FormatType.FAN -> {
                firestoreHelper.logUserPlatformTrail("EXPORT_PNG", "EXPORTS", "User {user} exported a radial fan chart PNG poster.")
                exportFanPosterPng()
            }
            FormatType.GEDCOM -> {
                firestoreHelper.logUserPlatformTrail("EXPORT_GEDCOM", "EXPORTS", "User {user} exported a GEDCOM genealogy archive.")
                exportGedcomFile()
            }
            FormatType.CSV -> {
                firestoreHelper.logUserPlatformTrail("EXPORT_CSV", "EXPORTS", "User {user} exported a CSV family directory.")
                exportCsvFile()
            }
        }
    }

    // ── Animated Archival Seal Ceremony Helpers ───────────────────────────

    private fun showCeremonyStart(title: String, steps: List<String>) {
        isExporting = true
        btnExport.isEnabled = false
        layoutCeremonyActions.visibility = View.GONE
        tvCeremonyKicker.text = "ARCHIVING LINEAGE"
        tvCeremonyTitle.text = title
        tvCeremonySub.text = "Preparing ${persons.size} records from $treeName…"
        steps.forEachIndexed { idx, txt ->
            stepLabels.getOrNull(idx)?.text = "${idx + 1}. $txt"
        }
        updateCeremonyProgress(1)
        overlayExportCeremony.visibility = View.VISIBLE
        archiveSealView.startCompiling()
        cardCeremonySheet.translationY = 120f
        cardCeremonySheet.alpha = 0f
        cardCeremonySheet.animate().translationY(0f).alpha(1f).setDuration(260L).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun updateCeremonyProgress(completedCount: Int) {
        val ink = getColor(R.color.pillar_ink)
        val sage = getColor(R.color.pillar_sage)
        val muted = getColor(R.color.pillar_ink_3)
        stepLabels.forEachIndexed { idx, tv ->
            when {
                idx < completedCount -> tv.setTextColor(sage)
                idx == completedCount -> tv.setTextColor(ink)
                else -> tv.setTextColor(muted)
            }
        }
    }

    private fun showCeremonySealed(fileName: String, mimeType: String, savedUri: Uri) {
        isExporting = false
        btnExport.isEnabled = true
        lastSavedUri = savedUri
        lastSavedMime = mimeType
        lastSavedFileName = fileName

        updateCeremonyProgress(4)
        archiveSealView.markSealed()
        tvCeremonyKicker.text = "ARCHIVE SEALED"
        tvCeremonyTitle.text = "${selectedFormat.name} Saved"
        tvCeremonySub.text = "Saved cleanly to Downloads as $fileName."
        layoutCeremonyActions.visibility = View.VISIBLE

        val actorUid = authHelper.getCurrentUserId().orEmpty()
        val actorName = authHelper.getCurrentUser()?.displayName?.ifBlank { authHelper.getCurrentUser()?.email.orEmpty() }
            ?: "Member"
        if (treeId.isNotBlank() && actorUid.isNotBlank()) {
            firestoreHelper.logSecurityEvent(
                treeId = treeId,
                actorUid = actorUid,
                actorName = actorName,
                action = "Archive Exported (${selectedFormat.name})",
                detail = "Saved $fileName as ${effectiveRole.name.lowercase()} (${persons.size} records).",
                severity = "info"
            )
        }
    }

    private fun showCeremonyError(message: String) {
        isExporting = false
        btnExport.isEnabled = true
        overlayExportCeremony.visibility = View.GONE
        toast(message)
    }

    private fun dismissCeremony() {
        overlayExportCeremony.visibility = View.GONE
    }

    // ── 5 Upgraded Export Engines ─────────────────────────────────────────

    private fun exportPdfBook() {
        val snapshot = persons.toList()
        val policy = effectivePolicy()
        val savedLayout = FirestoreHelper.getCachedCustomLayout(treeId)
        val fileName = getSafeTreeFileName("Heritage_Book.pdf")
        // Create Android View helpers on the main UI thread (GestureDetector requires a Looper).
        val treeView = FamilyTreeView(this).apply {
            isViewerMode = !isStrictOwner
            treePrivacy = this@ExportTreeActivity.treePrivacy
        }
        val fanView = FanChartView(this).apply {
            isViewerPrivacyMode = !isStrictOwner
            hideDeceasedStatus = policy.hideDeceasedStatus
            hideBirthDates = policy.hideBirthDates || policy.hideAllBirthDates
        }
        val options = PdfBookOptions(
            treeId = treeId,
            treeName = treeName,
            isDarkPaper = isDarkPaper,
            chartMode = pdfChartMode,
            includeFamilySheets = pdfIncludeFamilySheets,
            includeSurnameIndex = pdfIncludeSurnameIndex,
            customLayout = savedLayout,
            privacyPolicy = policy
        )

        showCeremonyStart(
            "Binding PDF Heirloom Book",
            listOf(
                "Applying living-member privacy filter",
                "Drawing Landscape vector visual chart",
                "Typesetting family sheets & wrapped registry",
                "Sealing PDF volume into Downloads"
            )
        )

        Thread {
            try {
                val uri = saveFile(fileName, "application/pdf") { out ->
                    HeirloomPdfBookGenerator.generateBookToStream(
                        context = this,
                        rawPersons = snapshot,
                        options = options,
                        out = out,
                        onStep = { step ->
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) updateCeremonyProgress(step)
                            }
                        },
                        preBuiltTreeView = treeView,
                        preBuiltFanView = fanView
                    )
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (uri != null) {
                        showCeremonySealed(fileName, "application/pdf", uri)
                    } else {
                        showCeremonyError("Could not create PDF file in Downloads.")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) showCeremonyError("PDF export failed: ${e.message}")
                }
            }
        }.start()
    }

    private fun exportTreePng() {
        val policy = effectivePolicy()
        val sanitized = ExportPrivacySanitizer.sanitizePersons(persons.toList(), policy)
        val scoped = ExportPrivacySanitizer.filterByScope(sanitized, pngScope, fanFocalPersonId)
        val savedLayout = FirestoreHelper.getCachedCustomLayout(treeId)
        val fileName = getSafeTreeFileName("Tree_Chart.png")
        val treeView = FamilyTreeView(this).apply {
            isViewerMode = !isStrictOwner
            treePrivacy = this@ExportTreeActivity.treePrivacy
        }
        val darkCopy = isDarkPaper
        val legendCopy = pngIncludeLegend
        val scopeCopy = pngScope.label
        val privNotice = if (policy.protectLiving) "Living Privacy Active (RA 10173)" else ""

        showCeremonyStart(
            "Rendering Tree Poster PNG",
            listOf(
                "Applying living-member privacy filter",
                "Filtering ${scoped.size} scoped records",
                "Drawing dual-theme poster & legend",
                "Saving 300 DPI PNG to Downloads"
            )
        )

        Thread {
            try {
                runOnUiThread { updateCeremonyProgress(2) }
                val bmp = treeView.exportToBitmap(
                    persons = scoped,
                    treeName = treeName,
                    customLayout = savedLayout,
                    isDarkMode = darkCopy,
                    showLegend = legendCopy,
                    scopeLabel = scopeCopy,
                    privacyNotice = privNotice
                )
                runOnUiThread { updateCeremonyProgress(3) }
                val uri = saveFile(fileName, "image/png") { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                if (!bmp.isRecycled) bmp.recycle()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (uri != null) showCeremonySealed(fileName, "image/png", uri)
                    else showCeremonyError("Could not save PNG image.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) showCeremonyError("PNG export failed: ${e.message}")
                }
            }
        }.start()
    }

    private fun exportFanPosterPng() {
        val policy = effectivePolicy()
        val sanitized = ExportPrivacySanitizer.sanitizePersons(persons.toList(), policy)
        val fileName = getSafeTreeFileName("Fan_Poster.png")
        val fanView = FanChartView(this).apply {
            isViewerPrivacyMode = !isStrictOwner
            hideDeceasedStatus = policy.hideDeceasedStatus
            hideBirthDates = policy.hideBirthDates || policy.hideAllBirthDates
        }
        val modeCopy = fanMode
        val focalCopy = if (modeCopy == FanMode.ANCESTOR_WHEEL) fanFocalPersonId else null
        val shapeCopy = fanShape
        val lensCopy = fanLens
        val darkCopy = isDarkPaper
        val privNotice = if (policy.protectLiving) "Living Privacy Active (RA 10173)" else ""

        showCeremonyStart(
            "Rendering Fan Chart Poster",
            listOf(
                "Applying living-member privacy filter",
                "Computing ${shapeCopy.degrees.toInt()}° proportional arcs",
                "Painting ${lensCopy.label} color lens rings",
                "Saving poster PNG to Downloads"
            )
        )

        Thread {
            try {
                runOnUiThread { updateCeremonyProgress(2) }
                val bmp = fanView.exportToBitmap(
                    persons = sanitized,
                    treeName = treeName,
                    mode = modeCopy,
                    focalPersonId = focalCopy,
                    shape = shapeCopy,
                    lens = lensCopy,
                    isDarkMode = darkCopy,
                    privacyNotice = privNotice
                )
                runOnUiThread { updateCeremonyProgress(3) }
                val uri = saveFile(fileName, "image/png") { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                if (!bmp.isRecycled) bmp.recycle()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (uri != null) showCeremonySealed(fileName, "image/png", uri)
                    else showCeremonyError("Could not save Fan Poster PNG.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) showCeremonyError("Fan export failed: ${e.message}")
                }
            }
        }.start()
    }

    private fun exportGedcomFile() {
        val snapshot = persons.toList()
        val policy = effectivePolicy()
        val fileName = getSafeTreeFileName("Lineage.ged")
        val submitter = authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() }
            ?: "Clan Archivist (KinTrace)"

        showCeremonyStart(
            "Compiling GEDCOM 5.5.1 Archive",
            listOf(
                "Applying living-member privacy filter",
                "Formatting DD MMM YYYY dates & maiden names",
                "Linking remarriages, DIV/ANUL & PEDI tags",
                "Validating 255-char notes & saving to Downloads"
            )
        )

        Thread {
            try {
                runOnUiThread { updateCeremonyProgress(2) }
                val gedcom = GedcomExporter.buildGedcom(
                    persons = snapshot,
                    treeName = treeName,
                    submitterName = submitter,
                    fileName = fileName,
                    policy = policy
                )
                runOnUiThread { updateCeremonyProgress(3) }
                val uri = saveFile(fileName, "application/octet-stream") { out ->
                    out.write(gedcom.toByteArray(Charsets.UTF_8))
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (uri != null) showCeremonySealed(fileName, "text/plain", uri)
                    else showCeremonyError("Could not save GEDCOM archive.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) showCeremonyError("GEDCOM export failed: ${e.message}")
                }
            }
        }.start()
    }

    private fun exportCsvFile() {
        val snapshot = persons.toList()
        val policy = effectivePolicy()
        val includeBioCopy = csvIncludeBio
        val fileName = getSafeTreeFileName("Directory.csv")

        showCeremonyStart(
            "Compiling CSV Spreadsheet",
            listOf(
                "Applying living-member privacy filter",
                "Ordering members by generation & surname",
                "Serializing 39 columns + Excel formula guard",
                "Saving UTF-8 BOM CSV to Downloads"
            )
        )

        Thread {
            try {
                runOnUiThread { updateCeremonyProgress(2) }
                val csv = CsvExporter.buildCsv(
                    persons = snapshot,
                    treeId = treeId,
                    includeBiography = includeBioCopy,
                    policy = policy
                )
                runOnUiThread { updateCeremonyProgress(3) }
                val uri = saveFile(fileName, "text/csv") { out ->
                    out.write(csv.toByteArray(Charsets.UTF_8))
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (uri != null) showCeremonySealed(fileName, "text/csv", uri)
                    else showCeremonyError("Could not save CSV spreadsheet.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) showCeremonyError("CSV export failed: ${e.message}")
                }
            }
        }.start()
    }

    // ── File Saving & Sharing ─────────────────────────────────────────────

    private fun getSafeTreeFileName(suffix: String): String {
        val safe = treeName.replace(Regex("[^a-zA-Z0-9_]"), "_").trim('_').take(30).ifBlank { "FamilyTree" }
        return "${safe}_$suffix"
    }

    private fun saveFile(fileName: String, mimeType: String, write: (OutputStream) -> Unit): Uri? {
        var pendingUri: Uri? = null
        try {
            var savedUri: Uri? = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                pendingUri = uri
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { write(it) }
                    savedUri = uri
                }
            }
            if (savedUri == null) {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
                val file = File(dir, fileName)
                FileOutputStream(file).use { write(it) }
                val reportsDir = File(cacheDir, "reports").apply { mkdirs() }
                val cacheFile = File(reportsDir, fileName)
                file.copyTo(cacheFile, overwrite = true)
                savedUri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", cacheFile)
            }
            return savedUri
        } catch (e: Exception) {
            if (pendingUri != null) {
                try {
                    contentResolver.delete(pendingUri, null, null)
                } catch (_: Exception) {
                }
            }
            android.util.Log.e("ExportTreeActivity", "Failed to save $fileName", e)
            return null
        }
    }

    private fun openExportedFile(uri: Uri, mimeType: String, fileName: String) {
        try {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(Intent.createChooser(viewIntent, "Open $fileName"))
        } catch (e: Exception) {
            shareExportedFile(uri, mimeType, fileName)
        }
    }

    private fun shareExportedFile(uri: Uri, mimeType: String, fileName: String) {
        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "KinTrace Export: $fileName")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "Share $fileName via"))
        } catch (e: Exception) {
            toast("Could not share file: ${e.message}")
        }
    }

    private fun toast(msg: String) = KinTraceAlert.show(this, msg)

    companion object {
        fun buildGedcomContent(persons: List<Person>): String {
            return GedcomExporter.buildGedcom(persons)
        }

        fun computeUniqueMarriageUnionsCount(persons: List<Person>): Int {
            if (persons.isEmpty()) return 0
            val uniqueSpousePairs = mutableSetOf<Pair<String, String>>()
            for (p in persons) {
                val pid = p.id.trim()
                if (pid.isEmpty()) continue
                for (sid in p.allSpouseIds()) {
                    val cleanSid = sid.trim()
                    if (cleanSid.isNotEmpty() && cleanSid != pid) {
                        val pair = if (pid < cleanSid) pid to cleanSid else cleanSid to pid
                        uniqueSpousePairs.add(pair)
                    }
                }
            }
            return uniqueSpousePairs.size
        }
    }
}
