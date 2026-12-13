package com.example.btproject2.ui.activities

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import com.example.btproject2.R
import com.example.btproject2.engine.ChildLinkingEligibilityEngine
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.engine.MemberFormLiveValidator.FieldValidationIssue
import com.example.btproject2.engine.MemberFormLiveValidator.FixActionType
import com.example.btproject2.engine.MemberFormLiveValidator.MemberFormDraft
import com.example.btproject2.engine.MemberFormLiveValidator.MemberFormValidationSummary
import com.example.btproject2.engine.MemberLinkingEligibilityEngine
import com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.AttachedDocument
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.Person
import com.example.btproject2.service.FamilyRelationshipService
import com.example.btproject2.sync.AddMemberSyncCoordinator
import com.example.btproject2.ui.dialogs.ChildPickerBottomSheet
import com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet
import com.example.btproject2.ui.dialogs.LinkIntegrityShieldDialogs
import com.example.btproject2.ui.dialogs.MemberPickerBottomSheet
import com.example.btproject2.ui.views.BranchWaxSealOverlayView
import com.example.btproject2.ui.views.GrowingBranchStepperView
import com.example.btproject2.utils.AddChildBiologicalParentDialogHelper
import com.example.btproject2.utils.BotanicalRoleFlashManager
import com.example.btproject2.utils.BotanicalRolePolicy
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.KinTraceSpotlightManager
import com.example.btproject2.utils.LiveGuardMotionHelper
import com.example.btproject2.utils.MemberFormGuardBinder
import com.example.btproject2.utils.MemberFormUiHelper
import com.example.btproject2.utils.NotificationHelper
import com.example.btproject2.utils.PhilippineNameRules
import com.example.btproject2.utils.SpouseValidationMessageHelper
import com.example.btproject2.utils.TreePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AddMemberActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FROM_MERGE_BRIDGE = "EXTRA_FROM_MERGE_BRIDGE"
        const val EXTRA_MERGE_BRIDGE_TARGET_TREE_NAME = "EXTRA_MERGE_BRIDGE_TARGET_TREE_NAME"
        const val EXTRA_CREATED_PERSON_ID = "EXTRA_CREATED_PERSON_ID"
    }

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()
    private val familyRelationshipService = FamilyRelationshipService()

    private var allMembers = listOf<Person>()
    private var treeId = ""

    internal val syncCoordinator by lazy {
        AddMemberSyncCoordinator(
            treeId = treeId,
            listenerKey = "AddMemberActivity@${System.identityHashCode(this)}",
            allMembersList = allMembers,
            selectedChildrenList = selectedChildren,
            onCandidatesUpdated = { updatedAll, _, _, _ ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    mergeLocalMembers(updatedAll)
                    refreshQuotaBadge(treeId, allMembers.size)
                    refreshCandidateLists()
                    runLiveValidation()
                }
            },
            onChildRemovedFromSelection = { _ ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    selectedChildLinks.retainAll { sel ->
                        selectedChildren.any { FamilyLinkValidator.isSameId(it.id, sel.child.id) }
                    }
                    updateSelectedChildrenText()
                    runLiveValidation()
                }
            }
        )
    }

    override fun onStart() {
        super.onStart()
        syncCoordinator.register()
    }

    override fun onResume() {
        super.onResume()
        KinTraceSpotlightManager.showTutorialIfNotSeen(
            this,
            KinTraceSpotlightManager.TutorialFeatureKey.ADD_MEMBER,
            treeId = treeId
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        syncCoordinator.unregister()
    }

    private var presetParentId: String? = null
    private var presetOtherParentId: String? = null
    private var stagedOtherParentDraft: Person? = null
    private var coParentChoice: String? = null
    private var hasPromptedOtherParentDialog: Boolean = false
    private var presetSpouseId: String? = null
    private var isChildSpouseMode: Boolean = false
    private var inLawParentId: String? = null
    private var isFromMergeBridge: Boolean = false
    private var mergeBridgeTargetTreeName: String = ""

    private var selectedDate = ""
    private var selectedDeathDate = ""
    private var selectedMarriageDate = ""

    private var maleMembers = listOf<Person>()
    private var femaleMembers = listOf<Person>()
    private var eligibleSpouses = listOf<Person>()

    private var selectedFather: Person? = null
    private var selectedMother: Person? = null
    private var selectedAdoptiveFather: Person? = null
    private var selectedAdoptiveMother: Person? = null
    private var selectedSpouse: Person? = null
    private var fatherRelationshipType: String = "Biological"
    private var motherRelationshipType: String = "Biological"
    private var selectedGender: String = "Male"
    private var selectedCivilStatus: String = "Single"
    private var selectedSurnameStyle: PhilippineNameRules.SurnameStyle = PhilippineNameRules.SurnameStyle.STANDARD_PH

    private var isProgrammaticNameUpdate = false
    private var isProgrammaticSuffixUpdate = false
    private var isLawBasisExpanded = false
    private var isSaving = false

    // Top Passport & Banners
    private lateinit var tvPassportInitials: TextView
    private lateinit var ivPassportAvatar: ImageView
    private lateinit var tvPassportFullName: TextView
    private lateinit var tvPassportMeta: TextView
    private lateinit var tvPassportLineagePill: TextView
    private lateinit var layoutParentContextBanner: View
    private lateinit var tvParentBannerText: TextView

    // Card 1: Name & Suffix
    private lateinit var layoutSurnamePreference: View
    private lateinit var chipStyleStandardPh: TextView
    private lateinit var chipStyleFatherOnly: TextView
    private lateinit var chipStyleMotherOnly: TextView
    private lateinit var chipStyleCustom: TextView
    private lateinit var etFirstName: EditText
    private lateinit var etMiddleName: EditText
    private lateinit var etLastName: EditText
    private lateinit var etSuffix: EditText
    private lateinit var layoutMaidenName: View
    private lateinit var etMaidenName: EditText
    private lateinit var chipSuffixNone: TextView
    private lateinit var chipSuffixJr: TextView
    private lateinit var chipSuffixSr: TextView
    private lateinit var chipSuffixII: TextView
    private lateinit var chipSuffixIII: TextView
    private lateinit var chipSuffixIV: TextView
    private lateinit var tvSuffixNotice: TextView

    // Card 2: Connections
    private lateinit var layoutFreshAccountBanner: View
    private lateinit var btnQuickAddFather: TextView
    private lateinit var btnQuickAddMother: TextView
    private lateinit var layoutParentSelectors: View
    private var tvConnectionsCardTitle: TextView? = null
    private var layoutBiologicalParentsSection: View? = null
    private var btnToggleBirthParents: View? = null
    private var tvToggleBirthParentsLabel: TextView? = null
    private var tvToggleBirthParentsChevron: TextView? = null
    private var layoutBiologicalParentsBody: View? = null
    private var tvFatherRowLabel: TextView? = null
    private var tvMotherRowLabel: TextView? = null
    private lateinit var rowFatherSelector: View
    private lateinit var tvFatherSelected: TextView
    private lateinit var pillFatherRelType: TextView
    private lateinit var rowMotherSelector: View
    private lateinit var tvMotherSelected: TextView
    private lateinit var pillMotherRelType: TextView
    private var layoutAdoptiveParentsSection: View? = null
    private var btnToggleAdoptiveParents: View? = null
    private var tvToggleAdoptiveLabel: TextView? = null
    private var tvAdoptiveToggleCounter: TextView? = null
    private var layoutAdoptiveParentsBody: View? = null
    private var layoutAdoptiveHeaderRow: View? = null
    private var tvAdoptiveHeaderTitle: TextView? = null
    private var rowAdoptiveFatherSelector: View? = null
    private var tvAdoptiveFatherSelected: TextView? = null
    private var rowAdoptiveMotherSelector: View? = null
    private var tvAdoptiveMotherSelected: TextView? = null
    private var tvParentSlotCounter: TextView? = null
    private var tvChildModeLinksNote: TextView? = null
    private var layoutSmartCoParentBanner: View? = null
    private var tvSmartCoParentTitle: TextView? = null
    private var tvSmartCoParentSubtitle: TextView? = null
    private var chipCoParentBio: TextView? = null
    private var chipCoParentStep: TextView? = null
    private var chipCoParentAdoptive: TextView? = null
    private var chipCoParentOther: TextView? = null
    private var tvSmartCoParentStatusNote: TextView? = null
    private var activeCoParentAssistMode: String = "BIO"
    private var primarySelectedParentRole: String? = null
    private var presetChildMode: String? = null
    private var isAdoptiveDrawerExpanded: Boolean = false
    private var isBirthParentsDrawerExpanded: Boolean = true
    private var hasAppliedInitialParentOrder: Boolean = false

    // Card 3: Timeline & Civil Status
    private lateinit var btnGenderMale: TextView
    private lateinit var btnGenderFemale: TextView
    private lateinit var etBirthDate: EditText
    private lateinit var etBirthPlace: EditText
    private lateinit var switchIsLiving: Switch
    private lateinit var tvVitalStatusDesc: TextView
    private lateinit var layoutDeathDetails: View
    private lateinit var etDeathDate: EditText
    private lateinit var etDeathPlace: EditText
    private lateinit var chipCivilSingle: TextView
    private lateinit var chipCivilMarried: TextView
    private lateinit var chipCivilWidowed: TextView
    private lateinit var chipCivilSeparated: TextView
    private lateinit var chipCivilAnnulled: TextView
    private lateinit var chipCivilDivorced: TextView
    private lateinit var layoutLegalSeparationNotice: View
    private lateinit var rowSpouseSelector: View
    private lateinit var tvSpouseSelected: TextView
    private lateinit var etMarriageDate: EditText
    private lateinit var btnToggleLawBasis: TextView
    private lateinit var tvLawBasisBody: TextView

    // 3-Step Heritage Folio Navigation
    private var currentStepIndex: Int = 0
    private lateinit var tvAddSubtitleHeader: TextView
    private lateinit var tvStepIndicator: TextView
    private lateinit var branchStepper: GrowingBranchStepperView
    private lateinit var paneStepIdentity: ScrollView
    private lateinit var paneStepLinks: ScrollView
    private lateinit var paneStepTimeline: ScrollView
    private lateinit var btnStepPrev: TextView
    private lateinit var btnStepNext: Button

    // Card 4: Photo, Records, Children & Bio
    private lateinit var layoutChildrenSection: View
    private lateinit var btnSelectChildren: View
    private lateinit var tvSelectedChildren: TextView
    private val selectedChildren = mutableListOf<Person>()
    private val selectedChildLinks = mutableListOf<ChildLinkingEligibilityEngine.ChildLinkSelection>()
    private var selectedChildrenRelationshipType: String = "Biological"
    private var presetIsAdoptive: Boolean = false
    private lateinit var etBiography: EditText

    private lateinit var btnSave: Button
    private lateinit var branchWaxSealOverlay: BranchWaxSealOverlayView
    private lateinit var guardBinder: MemberFormGuardBinder
    private lateinit var birthOrderBinder: com.example.btproject2.utils.BirthOrderFormBinder
    private lateinit var psaFormBinder: com.example.btproject2.utils.PsaFormSectionBinder
    private val psaScanner by lazy { com.example.btproject2.ui.dialogs.PsaBirthCertScannerController(this) }
    private val touchedFields = mutableSetOf<String>()
    private var latestValidationSummary = MemberFormValidationSummary(emptyMap())
    private var wasStepNextBlocked = false
    private var wasSaveCtaBlocked = false

    private var attachedPhotoUri: String = ""
    private var attachedPhotoBase64: String = ""
    private val attachedDocumentsList = mutableListOf<AttachedDocument>()
    private lateinit var tvAttachedPhotoStatus: TextView
    private lateinit var tvAttachedDocStatus: TextView

    private var currentTreeQuota: Int = FamilyTree.DEFAULT_FREEMIUM_QUOTA
    private var isQuotaExpansionRequested: Boolean = false
    private var currentTreeName: String = "Family Tree"

    private val photoCropperLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val isRemoved = result.data?.getBooleanExtra(PhotoCropperActivity.RESULT_PHOTO_REMOVED, false) == true
            val returnedUri = result.data?.getStringExtra(PhotoCropperActivity.RESULT_PHOTO_URI).orEmpty()
            val returnedBase64 = result.data?.getStringExtra(PhotoCropperActivity.RESULT_PHOTO_BASE64).orEmpty()
            if (isRemoved) {
                attachedPhotoUri = ""
                attachedPhotoBase64 = ""
                tvAttachedPhotoStatus.text = "Attach Profile Photo (Optional)"
                tvAttachedPhotoStatus.setTextColor(ContextCompat.getColor(this, R.color.text_hint))
                ivPassportAvatar.visibility = View.GONE
                tvPassportInitials.visibility = View.VISIBLE
            } else if (returnedBase64.isNotBlank() || returnedUri.isNotBlank()) {
                attachedPhotoUri = returnedUri
                attachedPhotoBase64 = returnedBase64
                tvAttachedPhotoStatus.text = "Profile Photo Cropped & Ready"
                tvAttachedPhotoStatus.setTextColor(ContextCompat.getColor(this, R.color.gold_accent))
                val bmp = DocumentHelper.getCachedCircularAvatar(returnedBase64, 54)
                if (bmp != null) {
                    ivPassportAvatar.setImageBitmap(bmp)
                    ivPassportAvatar.visibility = View.VISIBLE
                    tvPassportInitials.visibility = View.GONE
                }
            }
        }
    }

    private val addDocPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val appCtx = applicationContext
            val tempId = "temp_${System.currentTimeMillis()}"
            tvAttachedDocStatus.text = "Attaching document..."
            Thread {
                val doc = DocumentHelper.saveDocumentToInternal(appCtx, uri, tempId)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (doc != null) {
                        attachedDocumentsList.add(doc)
                        tvAttachedDocStatus.text = "${doc.name} Attached"
                        tvAttachedDocStatus.setTextColor(ContextCompat.getColor(this, R.color.gold_accent))
                    } else {
                        tvAttachedDocStatus.text = "Failed to attach document"
                    }
                }
            }.start()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_member)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)
        presetParentId = intent.getStringExtra("presetParentId") ?: intent.getStringExtra("parentId")
        presetOtherParentId = intent.getStringExtra("presetOtherParentId")
        stagedOtherParentDraft = AddChildBiologicalParentDialogHelper.extractStagedOtherParentDraft(intent)?.also { draft ->
            if (presetOtherParentId.isNullOrBlank()) presetOtherParentId = draft.id
            allMembers = (allMembers.filterNot { it.id == draft.id } + draft).distinctBy { it.id.trim().lowercase() }
        }
        coParentChoice = intent.getStringExtra("coParentChoice")
        presetIsAdoptive = intent.getBooleanExtra("presetIsAdoptive", false) ||
            coParentChoice?.startsWith("ADOPTIVE", ignoreCase = true) == true
        presetChildMode = intent.getStringExtra(AddChildBiologicalParentDialogHelper.EXTRA_CHILD_MODE)
            ?: when {
                presetIsAdoptive -> AddChildBiologicalParentDialogHelper.CHILD_MODE_ADOPTIVE
                !presetParentId.isNullOrBlank() -> AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
                else -> null
            }
        presetSpouseId = intent.getStringExtra("presetSpouseId")
        isChildSpouseMode = intent.getBooleanExtra("isChildSpouseMode", false)
        inLawParentId = intent.getStringExtra("inLawParentId")
        isFromMergeBridge = intent.getBooleanExtra(EXTRA_FROM_MERGE_BRIDGE, false)
        mergeBridgeTargetTreeName = intent.getStringExtra(EXTRA_MERGE_BRIDGE_TARGET_TREE_NAME).orEmpty()
        val initialPlan = AddChildBiologicalParentDialogHelper.resolveParentFormUiPlan(
            childModeExtra = presetChildMode,
            presetIsAdoptive = presetIsAdoptive
        )
        isAdoptiveDrawerExpanded = initialPlan.expandAdoptiveByDefault
        isBirthParentsDrawerExpanded = initialPlan.expandBirthParentsByDefault
        if (coParentChoice == "UNKNOWN") activeCoParentAssistMode = "STEP" else if (coParentChoice == "ANOTHER_PERSON") activeCoParentAssistMode = "OTHER"

        bindViews()
        setupListeners()
        goToStep(0, animate = false)
        checkEditorPermissionAndQuota()
        updateGenderUi()
        updateCivilStatusUi()
        updateSuffixChipUi()
        updateSurnamePreferenceUi()
        updateAdaptiveConnectionUi()
        updatePassportPreview()
        loadFamilyMembers()
    }

    private fun bindViews() {
        tvAddSubtitleHeader = findViewById(R.id.tvAddSubtitleHeader)
        tvStepIndicator = findViewById(R.id.tvStepIndicator)
        branchStepper = findViewById(R.id.branchStepper)
        paneStepIdentity = findViewById(R.id.paneStepIdentity)
        paneStepLinks = findViewById(R.id.paneStepLinks)
        paneStepTimeline = findViewById(R.id.paneStepTimeline)
        btnStepPrev = findViewById(R.id.btnStepPrev)
        btnStepNext = findViewById(R.id.btnStepNext)

        tvPassportInitials = findViewById(R.id.tvPassportInitials)
        ivPassportAvatar = findViewById(R.id.ivPassportAvatar)
        tvPassportFullName = findViewById(R.id.tvPassportFullName)
        tvPassportMeta = findViewById(R.id.tvPassportMeta)
        tvPassportLineagePill = findViewById(R.id.tvPassportLineagePill)
        layoutParentContextBanner = findViewById(R.id.layoutParentContextBanner)
        tvParentBannerText = findViewById(R.id.tvParentBannerText)

        layoutSurnamePreference = findViewById(R.id.layoutSurnamePreference)
        chipStyleStandardPh = findViewById(R.id.chipStyleStandardPh)
        chipStyleFatherOnly = findViewById(R.id.chipStyleFatherOnly)
        chipStyleMotherOnly = findViewById(R.id.chipStyleMotherOnly)
        chipStyleCustom = findViewById(R.id.chipStyleCustom)
        etFirstName = findViewById(R.id.etFirstName)
        etMiddleName = findViewById(R.id.etMiddleName)
        etLastName = findViewById(R.id.etLastName)
        etSuffix = findViewById(R.id.etSuffix)
        layoutMaidenName = findViewById(R.id.layoutMaidenName)
        etMaidenName = findViewById(R.id.etMaidenName)
        chipSuffixNone = findViewById(R.id.chipSuffixNone)
        chipSuffixJr = findViewById(R.id.chipSuffixJr)
        chipSuffixSr = findViewById(R.id.chipSuffixSr)
        chipSuffixII = findViewById(R.id.chipSuffixII)
        chipSuffixIII = findViewById(R.id.chipSuffixIII)
        chipSuffixIV = findViewById(R.id.chipSuffixIV)
        tvSuffixNotice = findViewById(R.id.tvSuffixNotice)

        layoutFreshAccountBanner = findViewById(R.id.layoutFreshAccountBanner)
        btnQuickAddFather = findViewById(R.id.btnQuickAddFather)
        btnQuickAddMother = findViewById(R.id.btnQuickAddMother)
        layoutParentSelectors = findViewById(R.id.layoutParentSelectors)
        tvConnectionsCardTitle = findViewById(R.id.tvConnectionsCardTitle)
        layoutBiologicalParentsSection = findViewById(R.id.layoutBiologicalParentsSection)
        btnToggleBirthParents = findViewById(R.id.btnToggleBirthParents)
        tvToggleBirthParentsLabel = findViewById(R.id.tvToggleBirthParentsLabel)
        tvToggleBirthParentsChevron = findViewById(R.id.tvToggleBirthParentsChevron)
        layoutBiologicalParentsBody = findViewById(R.id.layoutBiologicalParentsBody)
        tvFatherRowLabel = findViewById(R.id.tvFatherRowLabel)
        tvMotherRowLabel = findViewById(R.id.tvMotherRowLabel)
        rowFatherSelector = findViewById(R.id.rowFatherSelector)
        tvFatherSelected = findViewById(R.id.tvFatherSelected)
        pillFatherRelType = findViewById(R.id.pillFatherRelType)
        rowMotherSelector = findViewById(R.id.rowMotherSelector)
        tvMotherSelected = findViewById(R.id.tvMotherSelected)
        pillMotherRelType = findViewById(R.id.pillMotherRelType)
        layoutAdoptiveParentsSection = findViewById(R.id.layoutAdoptiveParentsSection)
        btnToggleAdoptiveParents = findViewById(R.id.btnToggleAdoptiveParents)
        tvToggleAdoptiveLabel = findViewById(R.id.tvToggleAdoptiveLabel)
        tvAdoptiveToggleCounter = findViewById(R.id.tvAdoptiveToggleCounter)
        layoutAdoptiveParentsBody = findViewById(R.id.layoutAdoptiveParentsBody)
        layoutAdoptiveHeaderRow = findViewById(R.id.layoutAdoptiveHeaderRow)
        tvAdoptiveHeaderTitle = findViewById(R.id.tvAdoptiveHeaderTitle)
        rowAdoptiveFatherSelector = findViewById(R.id.rowAdoptiveFatherSelector)
        tvAdoptiveFatherSelected = findViewById(R.id.tvAdoptiveFatherSelected)
        rowAdoptiveMotherSelector = findViewById(R.id.rowAdoptiveMotherSelector)
        tvAdoptiveMotherSelected = findViewById(R.id.tvAdoptiveMotherSelected)
        tvParentSlotCounter = findViewById(R.id.tvParentSlotCounter)
        tvChildModeLinksNote = findViewById(R.id.tvChildModeLinksNote)
        layoutSmartCoParentBanner = findViewById(R.id.layoutSmartCoParentBanner)
        tvSmartCoParentTitle = findViewById(R.id.tvSmartCoParentTitle)
        tvSmartCoParentSubtitle = findViewById(R.id.tvSmartCoParentSubtitle)
        chipCoParentBio = findViewById(R.id.chipCoParentBio)
        chipCoParentStep = findViewById(R.id.chipCoParentStep)
        chipCoParentAdoptive = findViewById(R.id.chipCoParentAdoptive)
        chipCoParentOther = findViewById(R.id.chipCoParentOther)
        tvSmartCoParentStatusNote = findViewById(R.id.tvSmartCoParentStatusNote)

        btnGenderMale = findViewById(R.id.btnGenderMale)
        btnGenderFemale = findViewById(R.id.btnGenderFemale)
        etBirthDate = findViewById(R.id.etBirthDate)
        etBirthPlace = findViewById(R.id.etBirthPlace)
        switchIsLiving = findViewById(R.id.switchIsLiving)
        tvVitalStatusDesc = findViewById(R.id.tvVitalStatusDesc)
        layoutDeathDetails = findViewById(R.id.layoutDeathDetails)
        etDeathDate = findViewById(R.id.etDeathDate)
        etDeathPlace = findViewById(R.id.etDeathPlace)
        chipCivilSingle = findViewById(R.id.chipCivilSingle)
        chipCivilMarried = findViewById(R.id.chipCivilMarried)
        chipCivilWidowed = findViewById(R.id.chipCivilWidowed)
        chipCivilSeparated = findViewById(R.id.chipCivilSeparated)
        chipCivilAnnulled = findViewById(R.id.chipCivilAnnulled)
        chipCivilDivorced = findViewById(R.id.chipCivilDivorced)
        layoutLegalSeparationNotice = findViewById(R.id.layoutLegalSeparationNotice)
        rowSpouseSelector = findViewById(R.id.rowSpouseSelector)
        tvSpouseSelected = findViewById(R.id.tvSpouseSelected)
        etMarriageDate = findViewById(R.id.etMarriageDate)
        btnToggleLawBasis = findViewById(R.id.btnToggleLawBasis)
        tvLawBasisBody = findViewById(R.id.tvLawBasisBody)
        tvLawBasisBody.text = MemberFormUiHelper.buildPhilippineLawBasisSummary()

        layoutChildrenSection = findViewById(R.id.layoutChildrenSection)
        btnSelectChildren = findViewById(R.id.btnSelectChildren)
        tvSelectedChildren = findViewById(R.id.tvSelectedChildren)
        tvAttachedPhotoStatus = findViewById(R.id.tvAttachedPhotoStatus)
        tvAttachedDocStatus = findViewById(R.id.tvAttachedDocStatus)
        etBiography = findViewById(R.id.etBiography)
        btnSave = findViewById(R.id.btnSaveMember)
        branchWaxSealOverlay = findViewById(R.id.branchWaxSealOverlay)
        guardBinder = MemberFormGuardBinder(this)
        birthOrderBinder = com.example.btproject2.utils.BirthOrderFormBinder(this)
        // Eagerly initialize ActivityResultLaunchers before lifecycle reaches STARTED
        psaScanner.hashCode()
        psaFormBinder = com.example.btproject2.utils.PsaFormSectionBinder(this) {
            openPsaBirthCertHelper(allowRegularFile = false)
        }
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnQuickAssistAddMember)?.setOnClickListener {
            KinTraceQuickAssistBottomSheet.newInstance(
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.ADD_MEMBER
            ).show(supportFragmentManager, "QuickAssistAddMember")
        }

        findViewById<View>(R.id.btnAttachPhoto)?.setOnClickListener {
            val fullName = buildDraftPerson().standardDisplayName.ifBlank { "New Member" }
            photoCropperLauncher.launch(
                PhotoCropperActivity.createIntent(
                    context = this,
                    entityId = "temp_${System.currentTimeMillis()}",
                    title = "Frame & Crop Photo of $fullName",
                    currentPhotoBase64 = attachedPhotoBase64.takeIf { it.isNotBlank() }
                )
            )
        }
        findViewById<View>(R.id.btnAttachDocument)?.setOnClickListener {
            openPsaBirthCertHelper(allowRegularFile = true)
        }
        btnSelectChildren.setOnClickListener { showChildrenSelectionDialog() }

        // Name & Manual-Edit Guard Listeners
        etFirstName.doOnTextChanged { _, _, _, _ ->
            updatePassportPreview()
            runLiveValidation()
        }
        etFirstName.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                touchedFields.add(MemberFormLiveValidator.FIELD_FIRST_NAME)
                runLiveValidation()
            }
        }
        etMiddleName.doOnTextChanged { _, _, _, _ ->
            if (!isProgrammaticNameUpdate) {
                selectedSurnameStyle = PhilippineNameRules.SurnameStyle.CUSTOM
                updateSurnamePreferenceUi()
            }
            updatePassportPreview()
            runLiveValidation()
        }
        etLastName.doOnTextChanged { _, _, _, _ ->
            if (!isProgrammaticNameUpdate) {
                selectedSurnameStyle = PhilippineNameRules.SurnameStyle.CUSTOM
                updateSurnamePreferenceUi()
            }
            updatePassportPreview()
            runLiveValidation()
        }
        etLastName.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                touchedFields.add(MemberFormLiveValidator.FIELD_LAST_NAME)
                runLiveValidation()
            }
        }
        etMaidenName.doOnTextChanged { _, _, _, _ ->
            updatePassportPreview()
            runLiveValidation()
        }
        etSuffix.doOnTextChanged { _, _, _, _ ->
            if (!isProgrammaticSuffixUpdate) {
                updateSuffixChipUi()
            }
            updatePassportPreview()
            runLiveValidation()
        }

        // Surname Preference Chips
        chipStyleStandardPh.setOnClickListener { applySurnameStyle(PhilippineNameRules.SurnameStyle.STANDARD_PH) }
        chipStyleFatherOnly.setOnClickListener { applySurnameStyle(PhilippineNameRules.SurnameStyle.FATHER_ONLY) }
        chipStyleMotherOnly.setOnClickListener { applySurnameStyle(PhilippineNameRules.SurnameStyle.MOTHER_ONLY) }
        chipStyleCustom.setOnClickListener { applySurnameStyle(PhilippineNameRules.SurnameStyle.CUSTOM) }

        // Suffix Chips
        val suffixChipPairs = listOf(
            chipSuffixNone to "",
            chipSuffixJr to "Jr.",
            chipSuffixSr to "Sr.",
            chipSuffixII to "II",
            chipSuffixIII to "III",
            chipSuffixIV to "IV"
        )
        for ((chip, valStr) in suffixChipPairs) {
            chip.setOnClickListener {
                isProgrammaticSuffixUpdate = true
                etSuffix.setText(valStr)
                isProgrammaticSuffixUpdate = false
                updateSuffixChipUi()
                updatePassportPreview()
                runLiveValidation()
            }
        }

        // Quick-Add Parent Buttons (Fresh Account) & Searchable Selectors
        btnQuickAddFather.setOnClickListener { openFatherPicker(startInQuickCreate = true) }
        btnQuickAddMother.setOnClickListener { openMotherPicker(startInQuickCreate = true) }
        rowFatherSelector.setOnClickListener { openFatherPicker(startInQuickCreate = false) }
        rowMotherSelector.setOnClickListener { openMotherPicker(startInQuickCreate = false) }
        btnToggleAdoptiveParents?.setOnClickListener {
            isAdoptiveDrawerExpanded = !isAdoptiveDrawerExpanded
            updateParentModeVisibilityUi()
        }
        btnToggleBirthParents?.setOnClickListener {
            isBirthParentsDrawerExpanded = !isBirthParentsDrawerExpanded
            updateParentModeVisibilityUi()
        }
        rowAdoptiveFatherSelector?.setOnClickListener { openAdoptiveParentPicker(isMother = false) }
        rowAdoptiveMotherSelector?.setOnClickListener { openAdoptiveParentPicker(isMother = true) }
        rowSpouseSelector.setOnClickListener { openSpousePicker() }

        pillFatherRelType.setOnClickListener {
            val plan = currentParentFormUiPlan()
            if (plan.lockBiologicalRelTypePills || !fatherRelationshipType.equals("Adoptive", ignoreCase = true)) {
                openFatherPicker(startInQuickCreate = false)
                return@setOnClickListener
            }
            fatherRelationshipType = "Biological"
            updateParentSelectorTextUi()
            updateSmartCoParentBannerUI()
            runLiveValidation()
        }
        pillMotherRelType.setOnClickListener {
            val plan = currentParentFormUiPlan()
            if (plan.lockBiologicalRelTypePills || !motherRelationshipType.equals("Adoptive", ignoreCase = true)) {
                openMotherPicker(startInQuickCreate = false)
                return@setOnClickListener
            }
            motherRelationshipType = "Biological"
            updateParentSelectorTextUi()
            updateSmartCoParentBannerUI()
            runLiveValidation()
        }

        // Gender Pills
        btnGenderMale.setOnClickListener { setGenderSelection("Male") }
        btnGenderFemale.setOnClickListener { setGenderSelection("Female") }

        // Birth, Death & Marriage Date Pickers (with Year-Only support)
        etBirthDate.setOnClickListener {
            MemberFormUiHelper.showDateOrYearPickerDialog(this, "Birthdate", selectedDate, maxToday = true) { raw, disp ->
                selectedDate = raw
                etBirthDate.setText(disp)
                refreshCandidateLists()
                updatePassportPreview()
                runLiveValidation()
            }
        }
        etDeathDate.setOnClickListener {
            MemberFormUiHelper.showDateOrYearPickerDialog(this, "Date of Passing", selectedDeathDate, maxToday = true) { raw, disp ->
                selectedDeathDate = raw
                etDeathDate.setText(disp)
                updatePassportPreview()
                runLiveValidation()
            }
        }
        etMarriageDate.setOnClickListener {
            MemberFormUiHelper.showDateOrYearPickerDialog(this, "Marriage Date", selectedMarriageDate, maxToday = true) { raw, disp ->
                selectedMarriageDate = raw
                etMarriageDate.setText(disp)
                runLiveValidation()
            }
        }

        switchIsLiving.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                tvVitalStatusDesc.text = "Person is currently living"
                layoutDeathDetails.visibility = View.GONE
                selectedDeathDate = ""
                etDeathDate.text?.clear()
                etDeathPlace.text?.clear()
            } else {
                tvVitalStatusDesc.text = "Person is deceased"
                layoutDeathDetails.visibility = View.VISIBLE
            }
            updatePassportPreview()
            runLiveValidation()
        }

        // Civil Status Chips
        listOf(
            chipCivilSingle to "Single",
            chipCivilMarried to "Married",
            chipCivilWidowed to "Widowed",
            chipCivilSeparated to "Separated",
            chipCivilAnnulled to "Annulled",
            chipCivilDivorced to "Divorced"
        ).forEach { (chip, status) ->
            chip.setOnClickListener {
                selectedCivilStatus = status
                updateCivilStatusUi()
                updatePassportPreview()
                runLiveValidation()
            }
        }

        btnToggleLawBasis.setOnClickListener {
            isLawBasisExpanded = !isLawBasisExpanded
            tvLawBasisBody.visibility = if (isLawBasisExpanded) View.VISIBLE else View.GONE
            btnToggleLawBasis.text = if (isLawBasisExpanded) "Philippine Law Basis (Hide Guide)" else "Philippine Law Basis (Show Guide)"
        }

        branchStepper.onStepSelected = { step -> goToStep(step, animate = true) }
        btnStepPrev.setOnClickListener { if (currentStepIndex > 0) goToStep(currentStepIndex - 1, animate = true) }
        btnStepNext.setOnClickListener {
            if (currentStepIndex == 0) {
                touchedFields.add(MemberFormLiveValidator.FIELD_FIRST_NAME)
                touchedFields.add(MemberFormLiveValidator.FIELD_LAST_NAME)
            }
            val summary = runLiveValidation(enforceStep = currentStepIndex)
            val stepIssue = summary.blockingForStep(currentStepIndex).firstOrNull()
            if (stepIssue != null) {
                runLiveValidation(enforceStep = currentStepIndex, forceRecoilFieldKey = stepIssue.fieldKey)
                guardBinder.scrollToIssue(stepIssue, listOf(paneStepIdentity, paneStepLinks, paneStepTimeline))
                return@setOnClickListener
            }
            if (currentStepIndex < 2) goToStep(currentStepIndex + 1, animate = true)
        }
        btnSave.setOnClickListener { onSaveClicked() }
    }

    private fun checkEditorPermissionAndQuota() {
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.getTree(
            treeId,
            onSuccess = { tree ->
                if (tree == null) {
                    if (!isFinishing && !isDestroyed) {
                        KinTraceModalDialog.Builder(this)
                            .setTitle("Access Unavailable")
                            .setMessage("Could not verify your editing permissions on this family tree.")
                            .setPositiveButton("OK") { _, _ -> if (!isFinishing && !isDestroyed) finish() }
                            .show()
                    }
                    return@getTree
                }
                currentTreeQuota = tree.effectiveQuota
                isQuotaExpansionRequested = tree.quotaExpansionRequested
                currentTreeName = tree.name.ifBlank { "Family Tree" }

                firestoreHelper.getPrivacySettings(
                    treeId,
                    onSuccess = { privacy ->
                        val evaluateRole: (com.example.btproject2.models.TreeMember?) -> Unit = { member ->
                            val effective = com.example.btproject2.utils.TreePrivacyPolicyEngine.resolveEffectiveRole(
                                currentUserId = currentUserId,
                                tree = tree,
                                member = member,
                                privacy = privacy
                            )
                            val caps = com.example.btproject2.utils.TreePrivacyPolicyEngine.capabilitiesFor(effective, privacy)
                            if (privacy.isTreeLocked && !effective.isOwnerOrCoOwner) {
                                if (!isFinishing && !isDestroyed) {
                                    KinTraceModalDialog.Builder(this)
                                        .setTitle("Tree Edits Paused")
                                        .setMessage("The owner temporarily locked changes on '$currentTreeName'.")
                                        .setPositiveButton("OK") { _, _ -> if (!isFinishing && !isDestroyed) finish() }
                                        .show()
                                }
                            } else if (!caps.canAddRelative) {
                                BotanicalRoleFlashManager.showRestrictedActionFlash(
                                    activity = this,
                                    rawRole = if (effective.hasActiveAccess) "Viewer" else "Restricted",
                                    isTreeOwner = false,
                                    featureTitle = "Add Family Members",
                                    requiredTier = BotanicalRolePolicy.BotanicalTier.BRANCH_EDITOR,
                                    treeId = treeId,
                                    treeName = currentTreeName,
                                    ownerId = tree.ownerId,
                                    onDismiss = {
                                        if (!isFinishing && !isDestroyed) finish()
                                    }
                                )
                            }
                        }

                        if (tree.isOwnedBy(currentUserId)) {
                            evaluateRole(null)
                        } else {
                            firestoreHelper.getUserMembership(
                                currentUserId,
                                treeId,
                                onSuccess = { member -> evaluateRole(member) },
                                onFailure = {
                                    if (!isFinishing && !isDestroyed) finish()
                                }
                            )
                        }
                    },
                    onFailure = {
                        if (!isFinishing && !isDestroyed) finish()
                    }
                )
            },
            onFailure = {
                if (!isFinishing && !isDestroyed) {
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Connection Required")
                        .setMessage("Unable to verify editing permission while offline.")
                        .setPositiveButton("OK") { _, _ -> if (!isFinishing && !isDestroyed) finish() }
                        .show()
                }
            }
        )
    }

    private fun mergeLocalMembers(incoming: List<Person>) {
        allMembers = incoming.distinctBy { it.id.trim().lowercase() }
        selectedFather?.let { curF ->
            allMembers.find { FamilyLinkValidator.isSameId(it.id, curF.id) }?.let { selectedFather = it }
        }
        selectedMother?.let { curM ->
            allMembers.find { FamilyLinkValidator.isSameId(it.id, curM.id) }?.let { selectedMother = it }
        }
        selectedSpouse?.let { curS ->
            allMembers.find { FamilyLinkValidator.isSameId(it.id, curS.id) }?.let { selectedSpouse = it }
        }
    }

    fun navigateToSpotlightStep(stepIndex: Int) {
        goToStep(stepIndex, animate = false)
    }

    private fun goToStep(targetStep: Int, animate: Boolean = true) {
        val clamped = targetStep.coerceIn(0, 2)
        val panes = listOf(paneStepIdentity, paneStepLinks, paneStepTimeline)
        val previous = currentStepIndex
        currentStepIndex = clamped

        tvStepIndicator.text = "Step ${clamped + 1} of 3"
        branchStepper.setStep(clamped, animate = animate)

        btnStepPrev.visibility = if (clamped == 0) View.GONE else View.VISIBLE
        when (clamped) {
            0 -> {
                btnStepNext.visibility = View.VISIBLE
                btnStepNext.text = "Continue: Family Links"
                btnSave.visibility = View.GONE
            }
            1 -> {
                btnStepNext.visibility = View.VISIBLE
                btnStepNext.text = "Continue: Timeline"
                btnSave.visibility = View.GONE
            }
            else -> {
                btnStepNext.visibility = View.GONE
                btnSave.visibility = View.VISIBLE
            }
        }
        updateActionButtonsLockState(latestValidationSummary)

        if (!animate || previous == clamped || panes[previous].width == 0) {
            panes.forEachIndexed { idx, view ->
                view.animate().cancel()
                view.translationX = 0f
                view.alpha = 1f
                view.visibility = if (idx == clamped) View.VISIBLE else View.GONE
            }
            return
        }

        val dir = if (clamped > previous) 1f else -1f
        val outView = panes[previous]
        val inView = panes[clamped]
        val width = (outView.width.takeIf { it > 0 } ?: 400).toFloat()

        outView.animate().cancel()
        inView.animate().cancel()

        inView.visibility = View.VISIBLE
        inView.translationX = dir * width * 0.25f
        inView.alpha = 0f
        inView.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(230L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        outView.animate()
            .translationX(-dir * width * 0.18f)
            .alpha(0f)
            .setDuration(190L)
            .withEndAction {
                if (currentStepIndex != previous) {
                    outView.visibility = View.GONE
                }
                outView.translationX = 0f
                outView.alpha = 1f
            }
            .start()
    }

    private fun syncSelectedChildrenFromLinks() {
        selectedChildren.clear()
        val effective = getEffectiveTreeMembers()
        selectedChildLinks.forEach { sel ->
            val person = effective.find { FamilyLinkValidator.isSameId(it.id, sel.child.id) } ?: sel.child
            if (selectedChildren.none { FamilyLinkValidator.isSameId(it.id, person.id) }) {
                selectedChildren.add(person)
            }
        }
    }

    private fun setGenderSelection(gender: String) {
        selectedGender = gender
        updateGenderUi()
        if (selectedChildLinks.isNotEmpty()) {
            val effectiveMembers = getEffectiveTreeMembers()
            val hasAdoptiveLink = selectedChildLinks.any { it.relationshipType.equals("Adoptive", ignoreCase = true) }
            val eval = ChildLinkingEligibilityEngine.evaluateCandidates(
                parent = buildDraftPerson(),
                allMembers = effectiveMembers,
                includeDualAdoptiveCandidates = hasAdoptiveLink
            )
            val eligibleIds = eval.eligible.map { it.person.id }.toSet()
            val removed = selectedChildLinks.filter { sel -> eligibleIds.none { FamilyLinkValidator.isSameId(it, sel.child.id) } }
            if (removed.isNotEmpty()) {
                selectedChildLinks.removeAll(removed.toSet())
                syncSelectedChildrenFromLinks()
                updateSelectedChildrenText()
            }
        } else if (selectedChildren.isNotEmpty()) {
            val effectiveMembers = getEffectiveTreeMembers()
            val tempP = Person(id = "temp_parent_gender_check", gender = selectedGender, birthDate = selectedDate)
            val invalidKids = selectedChildren.filter { !validateCandidateAsChild(tempP, it, effectiveMembers, selectedChildrenRelationshipType).isValid }
            if (invalidKids.isNotEmpty()) {
                selectedChildren.removeAll(invalidKids.toSet())
                updateSelectedChildrenText()
            }
        }
        refreshCandidateLists()
        updatePassportPreview()
        runLiveValidation()
    }

    private fun updateGenderUi() {
        val isFemale = selectedGender.equals("Female", ignoreCase = true)
        styleSegmentedOption(btnGenderMale, !isFemale)
        styleSegmentedOption(btnGenderFemale, isFemale)
        layoutMaidenName.visibility = if (isFemale) View.VISIBLE else View.GONE
    }

    private fun styleSegmentedOption(view: TextView, isActive: Boolean) {
        if (isActive) {
            view.setBackgroundResource(R.drawable.bg_ledger_seg_thumb)
            view.setTextColor(ContextCompat.getColor(this, R.color.gold_accent))
            view.setTypeface(null, android.graphics.Typeface.BOLD)
        } else {
            view.background = null
            view.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            view.setTypeface(null, android.graphics.Typeface.NORMAL)
        }
    }

    private fun updateCivilStatusUi() {
        MemberFormUiHelper.styleSelectableChip(chipCivilSingle, selectedCivilStatus.equals("Single", true))
        MemberFormUiHelper.styleSelectableChip(chipCivilMarried, selectedCivilStatus.equals("Married", true))
        MemberFormUiHelper.styleSelectableChip(chipCivilWidowed, selectedCivilStatus.equals("Widowed", true))
        MemberFormUiHelper.styleSelectableChip(chipCivilSeparated, selectedCivilStatus.equals("Separated", true))
        MemberFormUiHelper.styleSelectableChip(chipCivilAnnulled, selectedCivilStatus.equals("Annulled", true))
        MemberFormUiHelper.styleSelectableChip(chipCivilDivorced, selectedCivilStatus.equals("Divorced", true))
        layoutLegalSeparationNotice.visibility = if (selectedCivilStatus.equals("Separated", true)) View.VISIBLE else View.GONE
        val showMarriageRow = selectedSpouse != null || !selectedCivilStatus.equals("Single", ignoreCase = true)
        etMarriageDate.visibility = if (showMarriageRow) View.VISIBLE else View.GONE
    }

    private fun updateSuffixChipUi() {
        val normalized = PhilippineNameRules.normalizeSuffix(etSuffix.text?.toString().orEmpty())
        MemberFormUiHelper.styleSelectableChip(chipSuffixNone, normalized.isBlank())
        MemberFormUiHelper.styleSelectableChip(chipSuffixJr, normalized == "Jr.")
        MemberFormUiHelper.styleSelectableChip(chipSuffixSr, normalized == "Sr.")
        MemberFormUiHelper.styleSelectableChip(chipSuffixII, normalized == "II")
        MemberFormUiHelper.styleSelectableChip(chipSuffixIII, normalized == "III")
        MemberFormUiHelper.styleSelectableChip(chipSuffixIV, normalized == "IV")
    }

    private fun applySurnameStyle(style: PhilippineNameRules.SurnameStyle) {
        selectedSurnameStyle = style
        updateSurnamePreferenceUi()
        if (style == PhilippineNameRules.SurnameStyle.CUSTOM) return
        val fatherForSuggestion = selectedFather?.let { f ->
            if (fatherRelationshipType.equals("Adoptive", ignoreCase = true)) {
                f
            } else f
        }
        val (suggestedMid, suggestedLast) = PhilippineNameRules.suggestChildNames(
            father = fatherForSuggestion,
            mother = selectedMother,
            style = style
        )
        isProgrammaticNameUpdate = true
        if (suggestedMid.isNotBlank() || style == PhilippineNameRules.SurnameStyle.FATHER_ONLY || style == PhilippineNameRules.SurnameStyle.MOTHER_ONLY) {
            etMiddleName.setText(suggestedMid)
        }
        if (suggestedLast.isNotBlank()) {
            etLastName.setText(suggestedLast)
        }
        isProgrammaticNameUpdate = false
        updatePassportPreview()
    }

    private fun updateSurnamePreferenceUi() {
        val hasParent = selectedFather != null || selectedMother != null
        layoutSurnamePreference.visibility = if (hasParent) View.VISIBLE else View.GONE
        MemberFormUiHelper.styleSelectableChip(chipStyleStandardPh, selectedSurnameStyle == PhilippineNameRules.SurnameStyle.STANDARD_PH)
        MemberFormUiHelper.styleSelectableChip(chipStyleFatherOnly, selectedSurnameStyle == PhilippineNameRules.SurnameStyle.FATHER_ONLY)
        MemberFormUiHelper.styleSelectableChip(chipStyleMotherOnly, selectedSurnameStyle == PhilippineNameRules.SurnameStyle.MOTHER_ONLY)
        MemberFormUiHelper.styleSelectableChip(chipStyleCustom, selectedSurnameStyle == PhilippineNameRules.SurnameStyle.CUSTOM)
    }

    private fun currentParentFormUiPlan(): AddChildBiologicalParentDialogHelper.ParentFormUiPlan {
        return AddChildBiologicalParentDialogHelper.resolveParentFormUiPlan(
            childModeExtra = presetChildMode,
            presetIsAdoptive = presetIsAdoptive,
            hasExistingAdoptiveParent = selectedAdoptiveFather != null || selectedAdoptiveMother != null,
            hasExistingBirthParent = selectedFather != null || selectedMother != null
        )
    }

    private fun updateParentModeVisibilityUi() {
        val plan = currentParentFormUiPlan()
        val parentContainer = layoutParentSelectors as? android.widget.LinearLayout
        val bioSection = layoutBiologicalParentsSection
        val adoptSection = layoutAdoptiveParentsSection

        if (!hasAppliedInitialParentOrder && parentContainer != null && adoptSection != null &&
            plan.mode == AddChildBiologicalParentDialogHelper.ParentFormVisibilityMode.LEGAL_ADOPTIVE
        ) {
            if (parentContainer.indexOfChild(adoptSection) > 0) {
                parentContainer.removeView(adoptSection)
                parentContainer.addView(adoptSection, 0)
            }
            hasAppliedInitialParentOrder = true
        }

        when (plan.mode) {
            AddChildBiologicalParentDialogHelper.ParentFormVisibilityMode.STRICT_BIOLOGICAL -> {
                tvConnectionsCardTitle?.text = "BIOLOGICAL PARENTS, SPOUSE & CHILDREN"
                tvConnectionsCardTitle?.setTextColor(ContextCompat.getColor(this, R.color.gold_accent))
                tvFatherRowLabel?.text = "BIOLOGICAL FATHER"
                tvMotherRowLabel?.text = "BIOLOGICAL MOTHER"
                btnToggleBirthParents?.visibility = View.GONE
                layoutBiologicalParentsBody?.visibility = View.VISIBLE
                adoptSection?.visibility = View.GONE
                tvChildModeLinksNote?.visibility = View.VISIBLE
                tvChildModeLinksNote?.text =
                    "Biological child mode — legal adoptive parents are hidden here and can be added anytime later in Edit Profile."
            }
            AddChildBiologicalParentDialogHelper.ParentFormVisibilityMode.LEGAL_ADOPTIVE -> {
                tvConnectionsCardTitle?.text = "ADOPTIVE PARENTS, SPOUSE & CHILDREN"
                tvConnectionsCardTitle?.setTextColor(ContextCompat.getColor(this, R.color.psa_sage))
                tvAdoptiveHeaderTitle?.text = "Assigned Legal Parents (RA 11642)"
                tvFatherRowLabel?.text = "BIRTH FATHER (OPTIONAL)"
                tvMotherRowLabel?.text = "BIRTH MOTHER (OPTIONAL)"
                adoptSection?.visibility = View.VISIBLE
                btnToggleAdoptiveParents?.visibility = View.GONE
                layoutAdoptiveHeaderRow?.visibility = View.VISIBLE
                layoutAdoptiveParentsBody?.visibility = View.VISIBLE
                btnToggleBirthParents?.visibility = View.VISIBLE
                val showBirth = isBirthParentsDrawerExpanded || selectedFather != null || selectedMother != null
                layoutBiologicalParentsBody?.visibility = if (showBirth) View.VISIBLE else View.GONE
                tvToggleBirthParentsLabel?.text = if (showBirth) {
                    "− Hide Known Birth Parents (RA 11642 Dual Parentage)"
                } else {
                    "+ Link Known Birth Parents (Optional · Keeps Bloodline)"
                }
                tvToggleBirthParentsChevron?.text = if (showBirth) "▴" else "▾"
                tvChildModeLinksNote?.visibility = View.VISIBLE
                tvChildModeLinksNote?.text =
                    "Legal adoption links with a dashed line (0% biological bloodline). Birth parents remain optional to keep bloodline history intact."
            }
            AddChildBiologicalParentDialogHelper.ParentFormVisibilityMode.GENERAL -> {
                tvConnectionsCardTitle?.text = "BIOLOGICAL PARENTS, SPOUSE & CHILDREN"
                tvConnectionsCardTitle?.setTextColor(ContextCompat.getColor(this, R.color.gold_accent))
                tvFatherRowLabel?.text = "BIOLOGICAL FATHER"
                tvMotherRowLabel?.text = "BIOLOGICAL MOTHER"
                btnToggleBirthParents?.visibility = View.GONE
                layoutBiologicalParentsBody?.visibility = View.VISIBLE
                adoptSection?.visibility = View.VISIBLE
                btnToggleAdoptiveParents?.visibility = View.VISIBLE
                layoutAdoptiveHeaderRow?.visibility = View.GONE
                val showAdopt = isAdoptiveDrawerExpanded || selectedAdoptiveFather != null || selectedAdoptiveMother != null
                layoutAdoptiveParentsBody?.visibility = if (showAdopt) View.VISIBLE else View.GONE
                tvToggleAdoptiveLabel?.text = if (showAdopt) {
                    "− Hide Legal Adoptive Parents"
                } else {
                    "+ Add Legal Adoptive Parents (Optional)"
                }
                tvChildModeLinksNote?.visibility = View.GONE
            }
        }
        bioSection?.visibility = View.VISIBLE
    }

    private fun updateAdaptiveConnectionUi() {
        val isFresh = getEffectiveTreeMembers().isEmpty()
        layoutFreshAccountBanner.visibility = if (isFresh) View.VISIBLE else View.GONE
        layoutParentSelectors.visibility = if (isFresh) View.GONE else View.VISIBLE
        layoutChildrenSection.visibility = if (isFresh) View.GONE else View.VISIBLE
        if (!isFresh) {
            updateParentModeVisibilityUi()
        } else {
            tvChildModeLinksNote?.visibility = View.GONE
        }
        if (!isSaving) {
            updateActionButtonsLockState(latestValidationSummary)
        }
        updateParentSelectorTextUi()
        updateSurnamePreferenceUi()
    }

    private fun updateParentSelectorTextUi() {
        val f = selectedFather
        if (f != null) {
            tvFatherSelected.text = f.standardDisplayName
            tvFatherSelected.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            pillFatherRelType.visibility = View.VISIBLE
            pillFatherRelType.text = fatherRelationshipType.ifBlank { "Biological" }
        } else {
            tvFatherSelected.text = "None (Tap to search or quick-create)"
            tvFatherSelected.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            pillFatherRelType.visibility = View.GONE
        }

        val m = selectedMother
        if (m != null) {
            tvMotherSelected.text = m.standardDisplayName
            tvMotherSelected.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            pillMotherRelType.visibility = View.VISIBLE
            pillMotherRelType.text = motherRelationshipType.ifBlank { "Biological" }
        } else {
            tvMotherSelected.text = "None (Tap to search or quick-create)"
            tvMotherSelected.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            pillMotherRelType.visibility = View.GONE
        }

        val af = selectedAdoptiveFather
        if (af != null) {
            tvAdoptiveFatherSelected?.text = "${af.standardDisplayName} (Adoptive)"
            tvAdoptiveFatherSelected?.setTextColor(ContextCompat.getColor(this, R.color.psa_sage))
            rowAdoptiveFatherSelector?.setBackgroundResource(R.drawable.bg_psa_guard_sage)
        } else {
            tvAdoptiveFatherSelected?.text = if (presetIsAdoptive) {
                "None (Tap to search or add co-adopter)"
            } else {
                "None (Optional · Keeps Birth Father)"
            }
            tvAdoptiveFatherSelected?.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            rowAdoptiveFatherSelector?.setBackgroundResource(R.drawable.input_bg)
        }

        val am = selectedAdoptiveMother
        if (am != null) {
            tvAdoptiveMotherSelected?.text = "${am.standardDisplayName} (Adoptive)"
            tvAdoptiveMotherSelected?.setTextColor(ContextCompat.getColor(this, R.color.psa_sage))
            rowAdoptiveMotherSelector?.setBackgroundResource(R.drawable.bg_psa_guard_sage)
        } else {
            tvAdoptiveMotherSelected?.text = if (presetIsAdoptive) {
                "None (Tap to search or add co-adopter)"
            } else {
                "None (Optional · Keeps Birth Mother)"
            }
            tvAdoptiveMotherSelected?.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            rowAdoptiveMotherSelector?.setBackgroundResource(R.drawable.input_bg)
        }

        val filledSlotCount = listOfNotNull(selectedFather?.id, selectedMother?.id, af?.id, am?.id)
            .map { it.trim().lowercase() }
            .distinct()
            .size
        val bioFilledCount = listOfNotNull(selectedFather?.id, selectedMother?.id)
            .map { it.trim().lowercase() }
            .distinct()
            .size
        val isStrictBioMode = currentParentFormUiPlan().mode ==
            AddChildBiologicalParentDialogHelper.ParentFormVisibilityMode.STRICT_BIOLOGICAL
        val slotText = if (isStrictBioMode) {
            "$bioFilledCount / 2 Biological Parents"
        } else {
            "$filledSlotCount / 4 Parents"
        }
        tvParentSlotCounter?.text = slotText
        tvAdoptiveToggleCounter?.text = "$filledSlotCount / 4 Parents"

        val sp = selectedSpouse
        if (sp != null) {
            tvSpouseSelected.text = sp.standardDisplayName
            tvSpouseSelected.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        } else {
            tvSpouseSelected.text = if (selectedCivilStatus.equals("Separated", true)) {
                "None (Art. 63(1) blocks remarriage to a new spouse)"
            } else {
                "None (Tap to search or quick-create)"
            }
            tvSpouseSelected.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        }
    }

    private fun updatePassportPreview() {
        val draft = buildDraftPerson()
        val fullName = draft.standardDisplayName.ifBlank { "New Family Member" }
        tvPassportFullName.text = fullName

        tvPassportInitials.text = draft.avatarMonogram.takeIf { it != "?" } ?: "KT"

        val vitalLabel = if (draft.isLiving) "Living" else "Late"
        val yr = FamilyLinkValidator.extractYear(draft.birthDate)?.toString()
        val metaParts = buildList {
            add(selectedGender)
            add(vitalLabel)
            add(selectedCivilStatus)
            if (yr != null) add("b. $yr")
        }
        tvPassportMeta.text = metaParts.joinToString(" · ")

        val curFather = selectedFather
        val curMother = selectedMother
        val curAdoptF = selectedAdoptiveFather
        val curAdoptM = selectedAdoptiveMother
        val isFresh = getEffectiveTreeMembers().isEmpty()
        tvPassportLineagePill.text = when {
            isFresh -> "Starting 1st Clan Member"
            curFather != null && curMother != null ->
                "Child of ${curFather.firstName} & ${curMother.firstName}"
            curFather != null -> "Child of ${curFather.standardDisplayName}"
            curMother != null -> "Child of ${curMother.standardDisplayName}"
            curAdoptF != null && curAdoptM != null ->
                "Adoptive Child of ${curAdoptF.firstName} & ${curAdoptM.firstName}"
            curAdoptF != null -> "Adoptive Child of ${curAdoptF.standardDisplayName}"
            curAdoptM != null -> "Adoptive Child of ${curAdoptM.standardDisplayName}"
            else -> "Unlinked Branch"
        }

        tvSuffixNotice.visibility = View.GONE
    }

    private fun buildDraftPerson(): Person {
        val firstName = PhilippineNameRules.toTitleCaseName(etFirstName.text?.toString()?.trim().orEmpty())
        val middleName = PhilippineNameRules.toTitleCaseName(etMiddleName.text?.toString()?.trim().orEmpty())
        val lastName = PhilippineNameRules.toTitleCaseName(etLastName.text?.toString()?.trim().orEmpty())
        val suffix = PhilippineNameRules.normalizeSuffix(etSuffix.text?.toString().orEmpty())
        val maiden = if (selectedGender.equals("Female", ignoreCase = true)) {
            PhilippineNameRules.toTitleCaseName(etMaidenName.text?.toString()?.trim().orEmpty())
        } else ""
        val isLiving = switchIsLiving.isChecked
        val deathDate = if (!isLiving) selectedDeathDate else ""
        val enteredMarriageDate = etMarriageDate.text?.toString()?.trim().orEmpty()
        val effectiveMarriageDate = if (selectedSpouse != null) {
            selectedMarriageDate.ifBlank { enteredMarriageDate }
        } else ""
        val effectiveMembers = getEffectiveTreeMembers()
        val spObj = selectedSpouse?.let { sp -> effectiveMembers.find { FamilyLinkValidator.isSameId(it.id, sp.id) } ?: sp }
        val resolvedMarital = if (spObj != null) {
            when {
                (!spObj.isLiving || spObj.deathDate.isNotBlank()) && isLiving -> "Widowed"
                selectedCivilStatus.equals("Separated", true) -> "Separated"
                selectedCivilStatus.equals("Annulled", true) -> "Annulled"
                selectedCivilStatus.equals("Divorced", true) -> "Divorced"
                else -> "Married"
            }
        } else selectedCivilStatus

        val baseDraft = Person(
            id = "__draft_new_member__",
            firstName = firstName,
            middleName = middleName,
            lastName = lastName,
            maidenName = maiden,
            suffix = suffix,
            gender = selectedGender,
            birthDate = selectedDate,
            birthPlace = etBirthPlace.text?.toString()?.trim().orEmpty(),
            isLiving = isLiving,
            deathDate = deathDate,
            deathPlace = if (!isLiving) etDeathPlace.text?.toString()?.trim().orEmpty() else "",
            maritalStatus = resolvedMarital,
            marriageDate = effectiveMarriageDate,
            motherId = selectedMother?.id,
            motherRelationshipType = if (selectedMother != null) motherRelationshipType else "Biological",
            fatherId = selectedFather?.id,
            fatherRelationshipType = if (selectedFather != null) fatherRelationshipType else "Biological",
            adoptiveFatherId = selectedAdoptiveFather?.id,
            adoptiveMotherId = selectedAdoptiveMother?.id,
            spouseId = spObj?.id,
            biography = etBiography.text?.toString()?.trim().orEmpty(),
            treeId = treeId,
            createdBy = authHelper.getCurrentUserId() ?: "",
            photoUri = attachedPhotoUri,
            photoBase64 = attachedPhotoBase64,
            documents = attachedDocumentsList.toList()
        )
        val withBirthOrder = if (::birthOrderBinder.isInitialized) birthOrderBinder.applyTo(baseDraft) else baseDraft
        return if (::psaFormBinder.isInitialized) psaFormBinder.applyTo(withBirthOrder) else withBirthOrder
    }

    private fun openPsaBirthCertHelper(allowRegularFile: Boolean) {
        psaScanner.open(
            com.example.btproject2.ui.dialogs.PsaBirthCertScannerController.ScanRequest(
                personIdForStorage = "temp_${System.currentTimeMillis()}",
                treeFirstName = etFirstName.text?.toString()?.trim().orEmpty(),
                treeLastName = etLastName.text?.toString()?.trim().orEmpty(),
                treeSex = selectedGender,
                treeBirthDate = selectedDate,
                allowRegularFileOption = allowRegularFile,
                onAttachRegularFile = { addDocPickerLauncher.launch("*/*") },
                onCompleted = { result ->
                    handlePsaScanResult(result)
                }
            )
        )
    }

    private fun handlePsaScanResult(result: com.example.btproject2.ui.dialogs.PsaBirthCertScannerController.PsaScanResult) {
        if (::psaFormBinder.isInitialized) {
            psaFormBinder.applyScanResult(result)
        }
        val parsed = result.parsed
        val isPartialReadable = result.verificationStatus == "PARTIAL_UNVERIFIED"
        val verifiedOrAuto = result.verificationStatus.startsWith("VERIFIED")
        if (!verifiedOrAuto && !isPartialReadable) {
            return
        }

        val animatedViews = mutableListOf<View>()
        isProgrammaticNameUpdate = true
        if (result.adoptedFirstName != null) {
            etFirstName.setText(result.adoptedFirstName)
            animatedViews.add(etFirstName)
        } else if (etFirstName.text.isNullOrBlank() && parsed.childFirstName.isNotBlank()) {
            etFirstName.setText(parsed.childFirstName)
            animatedViews.add(etFirstName)
        }

        if (etMiddleName.text.isNullOrBlank() && parsed.childMiddleName.isNotBlank()) {
            etMiddleName.setText(parsed.childMiddleName)
            animatedViews.add(etMiddleName)
        }

        if (result.adoptedLastName != null) {
            etLastName.setText(result.adoptedLastName)
            animatedViews.add(etLastName)
        } else if (etLastName.text.isNullOrBlank() && parsed.childLastName.isNotBlank()) {
            etLastName.setText(parsed.childLastName)
            animatedViews.add(etLastName)
        }
        isProgrammaticNameUpdate = false

        if (etSuffix.text.isNullOrBlank() && parsed.childSuffix.isNotBlank()) {
            isProgrammaticSuffixUpdate = true
            etSuffix.setText(parsed.childSuffix)
            isProgrammaticSuffixUpdate = false
            updateSuffixChipUi()
        }

        if (parsed.sex.isNotBlank() && result.isAutoFillMode) {
            setGenderSelection(parsed.sex)
        }

        if (selectedDate.isBlank() && parsed.birthDateIso.isNotBlank()) {
            selectedDate = parsed.birthDateIso
            etBirthDate.setText(MemberFormUiHelper.formatDisplayDate(parsed.birthDateIso))
            animatedViews.add(etBirthDate)
        }

        if (etBirthPlace.text.isNullOrBlank() && parsed.birthPlace.isNotBlank()) {
            etBirthPlace.setText(parsed.birthPlace)
            animatedViews.add(etBirthPlace)
        }

        // Seamless Milestone 1 bridge: auto-fill Birth Order / Twin fields if Form 102 Items 5a-5c were detected
        if (::birthOrderBinder.isInitialized && (parsed.birthOrder != null || !parsed.birthType.equals("Single", true))) {
            birthOrderBinder.populateFromPerson(
                Person(
                    birthOrder = parsed.birthOrder,
                    birthType = parsed.birthType,
                    multipleBirthOrder = parsed.multipleBirthOrder
                )
            )
        }

        // Suggest matching existing Father / Mother from current family tree on Step 2
        val suggested = com.example.btproject2.engine.PsaBirthCertificateEngine.matchExistingParents(
            parsed = parsed,
            allPersons = getEffectiveTreeMembers()
        )
        if (selectedFather == null && suggested.father != null) {
            selectedFather = suggested.father
            isBirthParentsDrawerExpanded = true
        }
        if (selectedMother == null && suggested.mother != null) {
            selectedMother = suggested.mother
            isBirthParentsDrawerExpanded = true
        }
        updateAdaptiveConnectionUi()

        result.attachedDocument?.let { doc ->
            attachedDocumentsList.add(doc)
        }

        if (animatedViews.isNotEmpty()) {
            com.example.btproject2.utils.PsaFormFieldAnimator.animateAutoFillCascade(animatedViews)
        }
        updatePassportPreview()
        runLiveValidation()

        val toastDetail = when {
            isPartialReadable ->
                "Filled readable details offline. Name was redacted/faint, so record stays Self-Entered."
            result.verificationStatus == "VERIFIED_TYPO_KEPT" ->
                "Kept unified family spelling; RA 9048 spelling note saved privately."
            result.keepPhotoCopy ->
                "Read Form 102 offline and queued copy for Proof Documents."
            else ->
                "Read Form 102 offline — zero photo stored (Privacy Mode)."
        }
        KinTraceAlert.show(this, toastDetail)
    }

    private fun openFatherPicker(startInQuickCreate: Boolean) {
        refreshCandidateLists()
        val effectiveMembers = getEffectiveTreeMembers()
        val draftForEval = buildCurrentFormDraft().toDraftPerson().copy(id = "__draft_new_member__")
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.FATHER,
            draftPerson = draftForEval,
            allMembers = effectiveMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedFather?.id,
            otherParent = selectedMother,
            preferredOtherParentId = presetOtherParentId,
            allowConsanguineousCoParentsForReview = true
        )
        val subs = maleMembers.associate { cand ->
            cand.id to formatFatherOptionLabel(cand, selectedMother, effectiveMembers)
        }
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = MemberPickerBottomSheet.RoleKind.FATHER,
            treeId = treeId,
            selectedPersonId = selectedFather?.id,
            defaultLastName = etLastName.text?.toString()?.trim().orEmpty(),
            startInQuickCreate = startInQuickCreate || MemberPickerBottomSheet.isDraftPersonId(selectedFather?.id)
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = effectiveMembers
        sheet.draftSubjectPerson = draftForEval
        sheet.deferPersistence = true
        sheet.initialDraftPerson = selectedFather?.takeIf { MemberPickerBottomSheet.isDraftPersonId(it.id) }
        sheet.candidates = maleMembers
        sheet.optionSubtitles = subs
        sheet.skipButtonLabel = if (selectedFather != null) "Clear Father" else "Skip / Add Later"
        sheet.onMemberPicked = { picked -> onFatherPicked(picked) }
        sheet.onQuickCreated = { created ->
            allMembers = (allMembers.filterNot { it.id == created.id } + created).distinctBy { it.id.trim().lowercase() }
            refreshQuotaBadge(treeId, allMembers.size)
            refreshCandidateLists()
            onFatherPicked(created)
        }
        sheet.show(supportFragmentManager, MemberPickerBottomSheet.TAG)
    }

    private fun openAdoptiveParentPicker(isMother: Boolean) {
        refreshCandidateLists()
        val effectiveMembers = getEffectiveTreeMembers()
        val draftForEval = buildCurrentFormDraft().toDraftPerson().copy(id = "__draft_new_member__")
        val role = if (isMother) LinkRole.ADOPTIVE_MOTHER else LinkRole.ADOPTIVE_FATHER
        val currentSel = if (isMother) selectedAdoptiveMother else selectedAdoptiveFather
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = role,
            draftPerson = draftForEval,
            allMembers = effectiveMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = currentSel?.id,
            otherParent = if (isMother) selectedAdoptiveFather else selectedAdoptiveMother
        )
        val candidates = partition.eligible.map { it.person }
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = if (isMother) MemberPickerBottomSheet.RoleKind.ADOPTIVE_MOTHER else MemberPickerBottomSheet.RoleKind.ADOPTIVE_FATHER,
            treeId = treeId,
            selectedPersonId = currentSel?.id,
            startInQuickCreate = MemberPickerBottomSheet.isDraftPersonId(currentSel?.id)
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = effectiveMembers
        sheet.draftSubjectPerson = draftForEval
        sheet.deferPersistence = true
        sheet.initialDraftPerson = currentSel?.takeIf { MemberPickerBottomSheet.isDraftPersonId(it.id) }
        sheet.candidates = candidates
        sheet.optionSubtitles = emptyMap()
        sheet.skipButtonLabel = if (currentSel != null) {
            if (isMother) "Clear Adoptive Mother" else "Clear Adoptive Father"
        } else {
            "None / Skip"
        }
        val applyPicked: (Person?) -> Unit = { chosen ->
            if (chosen != null) {
                val alreadyInOtherSlot = FamilyLinkValidator.isSameId(chosen.id, selectedFather?.id) ||
                    FamilyLinkValidator.isSameId(chosen.id, selectedMother?.id) ||
                    (if (isMother) FamilyLinkValidator.isSameId(chosen.id, selectedAdoptiveFather?.id) else FamilyLinkValidator.isSameId(chosen.id, selectedAdoptiveMother?.id))
                if (alreadyInOtherSlot) {
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Already Linked as Parent")
                        .setMessage("${chosen.standardDisplayName} is already selected in another parent slot for this member.")
                        .setPositiveButton("Understood", null)
                        .show()
                } else {
                    if (isMother) selectedAdoptiveMother = chosen else selectedAdoptiveFather = chosen
                    val jointSpouse = com.example.btproject2.engine.RelativeAdoptionRuleEngine
                        .findMandatoryJointSpouse(chosen, draftForEval, effectiveMembers)
                    if (jointSpouse != null &&
                        !FamilyLinkValidator.isSameId(jointSpouse.id, selectedFather?.id) &&
                        !FamilyLinkValidator.isSameId(jointSpouse.id, selectedMother?.id)
                    ) {
                        if (isMother && selectedAdoptiveFather == null && !jointSpouse.gender.equals("Female", true)) {
                            selectedAdoptiveFather = jointSpouse
                            KinTraceAlert.show(this, "RA 11642 Sec. 21: Auto-linked ${jointSpouse.firstName} as Joint Adoptive Father")
                        } else if (!isMother && selectedAdoptiveMother == null && jointSpouse.gender.equals("Female", true)) {
                            selectedAdoptiveMother = jointSpouse
                            KinTraceAlert.show(this, "RA 11642 Sec. 21: Auto-linked ${jointSpouse.firstName} as Joint Adoptive Mother")
                        }
                    }
                    isAdoptiveDrawerExpanded = true
                    updateAdaptiveConnectionUi()
                    updatePassportPreview()
                    runLiveValidation()
                }
            } else {
                if (isMother) selectedAdoptiveMother = null else selectedAdoptiveFather = null
                updateAdaptiveConnectionUi()
                updatePassportPreview()
                runLiveValidation()
            }
        }
        sheet.onMemberPicked = { picked ->
            if (picked != null && currentSel != null && !FamilyLinkValidator.isSameId(picked.id, currentSel.id)) {
                val roleTitle = if (isMother) "Adoptive Mother" else "Adoptive Father"
                KinTraceModalDialog.Builder(this)
                    .setTitle("Replace $roleTitle?")
                    .setMessage("Replace ${currentSel.standardDisplayName} with ${picked.standardDisplayName} as $roleTitle? Recorded birth parents stay intact (max 4 parents total).")
                    .setPositiveButton("Replace") { _, _ -> applyPicked(picked) }
                    .setNegativeButton("Keep Existing", null)
                    .show()
            } else {
                applyPicked(picked)
            }
        }
        sheet.onQuickCreated = { created ->
            allMembers = (allMembers.filterNot { it.id == created.id } + created).distinctBy { it.id.trim().lowercase() }
            refreshCandidateLists()
            applyPicked(created)
        }
        sheet.show(supportFragmentManager, MemberPickerBottomSheet.TAG)
    }

    private fun openMotherPicker(startInQuickCreate: Boolean) {
        refreshCandidateLists()
        val effectiveMembers = getEffectiveTreeMembers()
        val draftForEval = buildCurrentFormDraft().toDraftPerson().copy(id = "__draft_new_member__")
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = draftForEval,
            allMembers = effectiveMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedMother?.id,
            otherParent = selectedFather,
            preferredOtherParentId = presetOtherParentId,
            allowConsanguineousCoParentsForReview = true
        )
        val subs = femaleMembers.associate { cand ->
            cand.id to formatMotherOptionLabel(cand, selectedFather, effectiveMembers)
        }
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = MemberPickerBottomSheet.RoleKind.MOTHER,
            treeId = treeId,
            selectedPersonId = selectedMother?.id,
            startInQuickCreate = startInQuickCreate || MemberPickerBottomSheet.isDraftPersonId(selectedMother?.id)
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = effectiveMembers
        sheet.draftSubjectPerson = draftForEval
        sheet.deferPersistence = true
        sheet.initialDraftPerson = selectedMother?.takeIf { MemberPickerBottomSheet.isDraftPersonId(it.id) }
        sheet.candidates = femaleMembers
        sheet.optionSubtitles = subs
        sheet.skipButtonLabel = if (selectedMother != null) "Clear Mother" else "Skip / Add Later"
        sheet.onMemberPicked = { picked -> onMotherPicked(picked) }
        sheet.onQuickCreated = { created ->
            allMembers = (allMembers.filterNot { it.id == created.id } + created).distinctBy { it.id.trim().lowercase() }
            refreshQuotaBadge(treeId, allMembers.size)
            refreshCandidateLists()
            onMotherPicked(created)
        }
        sheet.show(supportFragmentManager, MemberPickerBottomSheet.TAG)
    }

    private fun openSpousePicker() {
        refreshCandidateLists()
        val effectiveMembers = getEffectiveTreeMembers()
        val draftForEval = buildCurrentFormDraft().toDraftPerson().copy(id = "__draft_new_member__")
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.SPOUSE,
            draftPerson = draftForEval,
            allMembers = effectiveMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedSpouse?.id
        )
        val defaultOpposite = if (selectedGender.equals("Male", ignoreCase = true)) "Female" else "Male"
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = MemberPickerBottomSheet.RoleKind.SPOUSE,
            treeId = treeId,
            selectedPersonId = selectedSpouse?.id,
            defaultSpouseGender = defaultOpposite,
            startInQuickCreate = MemberPickerBottomSheet.isDraftPersonId(selectedSpouse?.id)
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = effectiveMembers
        sheet.draftSubjectPerson = draftForEval
        sheet.deferPersistence = true
        sheet.initialDraftPerson = selectedSpouse?.takeIf { MemberPickerBottomSheet.isDraftPersonId(it.id) }
        sheet.candidates = eligibleSpouses
        sheet.skipButtonLabel = if (selectedSpouse != null) "Clear Spouse" else "Skip / Add Later"
        sheet.onMemberPicked = { picked -> onSpousePicked(picked) }
        sheet.onQuickCreated = { created ->
            allMembers = (allMembers.filterNot { it.id == created.id } + created).distinctBy { it.id.trim().lowercase() }
            refreshQuotaBadge(treeId, allMembers.size)
            refreshCandidateLists()
            onSpousePicked(created)
        }
        sheet.show(supportFragmentManager, MemberPickerBottomSheet.TAG)
    }

    private fun onFatherPicked(picked: Person?) {
        val effectiveMembers = getEffectiveTreeMembers()
        selectedFather = picked
        if (picked != null && selectedMother == null) {
            primarySelectedParentRole = "FATHER"
        } else if (picked == null && selectedMother != null) {
            primarySelectedParentRole = "MOTHER"
        }

        if (picked == null) {
            fatherRelationshipType = "Biological"
        }

        refreshCandidateLists()
        val linkedSpouse = FamilyLinkValidator.findLinkedSpouse(picked, effectiveMembers)
        if (picked != null && selectedMother == null && linkedSpouse != null &&
            coParentChoice != "UNKNOWN" && activeCoParentAssistMode != "STEP" && activeCoParentAssistMode != "OTHER"
        ) {
            if (femaleMembers.any { FamilyLinkValidator.isSameId(it.id, linkedSpouse.id) }) {
                selectedMother = linkedSpouse
            }
        } else if (picked != null && selectedMother != null &&
            femaleMembers.none { FamilyLinkValidator.isSameId(it.id, selectedMother!!.id) }
        ) {
            val coCheck = FamilyLinkValidator.validateCoParents(picked, selectedMother!!, effectiveMembers, skipDeepTraces = false)
            val isOverrideEligible = coCheck.isValid || FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck)
            if (!isOverrideEligible) {
                val removedName = selectedMother!!.standardDisplayName
                selectedMother = null
                KinTraceAlert.warning(this, "Rule Blocked", "$removedName removed as mother (${coCheck.errors.firstOrNull()?.title ?: "incompatible parent link"})")
            }
        }

        if (selectedSurnameStyle != PhilippineNameRules.SurnameStyle.CUSTOM) {
            applySurnameStyle(selectedSurnameStyle)
        }
        updateAdaptiveConnectionUi()
        updateSmartCoParentBannerUI()
        updatePassportPreview()
        runLiveValidation()
    }

    private fun onMotherPicked(picked: Person?) {
        val effectiveMembers = getEffectiveTreeMembers()
        selectedMother = picked
        if (picked != null && selectedFather == null) {
            primarySelectedParentRole = "MOTHER"
        } else if (picked == null && selectedFather != null) {
            primarySelectedParentRole = "FATHER"
        }

        if (picked == null) {
            motherRelationshipType = "Biological"
        }

        refreshCandidateLists()
        val linkedSpouse = FamilyLinkValidator.findLinkedSpouse(picked, effectiveMembers)
        if (picked != null && selectedFather == null && linkedSpouse != null &&
            coParentChoice != "UNKNOWN" && activeCoParentAssistMode != "STEP" && activeCoParentAssistMode != "OTHER"
        ) {
            if (maleMembers.any { FamilyLinkValidator.isSameId(it.id, linkedSpouse.id) }) {
                selectedFather = linkedSpouse
            }
        } else if (picked != null && selectedFather != null &&
            maleMembers.none { FamilyLinkValidator.isSameId(it.id, selectedFather!!.id) }
        ) {
            val coCheck = FamilyLinkValidator.validateCoParents(selectedFather!!, picked, effectiveMembers, skipDeepTraces = false)
            val isOverrideEligible = coCheck.isValid || FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck)
            if (!isOverrideEligible) {
                val removedName = selectedFather!!.standardDisplayName
                selectedFather = null
                KinTraceAlert.warning(this, "Rule Blocked", "$removedName removed as father (${coCheck.errors.firstOrNull()?.title ?: "incompatible parent link"})")
            }
        }

        if (selectedSurnameStyle != PhilippineNameRules.SurnameStyle.CUSTOM) {
            applySurnameStyle(selectedSurnameStyle)
        }
        updateAdaptiveConnectionUi()
        updateSmartCoParentBannerUI()
        updatePassportPreview()
        runLiveValidation()
    }

    private fun onSpousePicked(picked: Person?) {
        selectedSpouse = picked
        if (picked != null) {
            val targetStatus = if ((!picked.isLiving || picked.deathDate.isNotBlank()) && switchIsLiving.isChecked) {
                "Widowed"
            } else {
                "Married"
            }
            if (selectedCivilStatus.equals("Single", ignoreCase = true)) {
                selectedCivilStatus = targetStatus
            }
        } else if (selectedCivilStatus.equals("Married", ignoreCase = true)) {
            selectedCivilStatus = "Single"
        }
        updateParentSelectorTextUi()
        updateCivilStatusUi()
        updatePassportPreview()
        runLiveValidation()
    }

    private fun loadFamilyMembers() {
        val effectiveTreeId = treeId.ifBlank { TreePreferences.getActiveTreeId(this) }
        treeId = effectiveTreeId
        syncCoordinator.treeId = effectiveTreeId

        val handlePersons: (List<Person>) -> Unit = { persons ->
            val treeFiltered = if (effectiveTreeId.isEmpty()) {
                emptyList()
            } else if (effectiveTreeId == "default_tree") {
                persons.filter { it.treeId.isEmpty() || it.treeId == "default_tree" }
            } else {
                persons.filter { it.treeId == effectiveTreeId }
            }
            mergeLocalMembers(treeFiltered)
            syncCoordinator.allMembersList = allMembers
            refreshQuotaBadge(effectiveTreeId, allMembers.size)

            val presetChildId = intent.getStringExtra("presetChildId")
            val presetGender = intent.getStringExtra("presetGender")
            val starterLinkRole = intent.getStringExtra("STARTER_LINK_ROLE")
            val starterLinkTarget = intent.getStringExtra("STARTER_LINK_TARGET_NAME")
            if (!presetGender.isNullOrEmpty()) {
                selectedGender = if (presetGender.equals("Female", ignoreCase = true)) "Female" else "Male"
                updateGenderUi()
            }
            if (!presetChildId.isNullOrEmpty()) {
                val child = allMembers.find { it.id == presetChildId }
                if (child != null) {
                    val existingParents = FamilyLinkValidator.getExistingParentsInfo(child, allMembers)
                    if (presetGender.isNullOrEmpty() && !existingParents.hasTwoParents) {
                        selectedGender = when {
                            existingParents.father == null && existingParents.mother != null -> "Male"
                            existingParents.father != null && existingParents.mother == null -> "Female"
                            else -> "Female"
                        }
                        updateGenderUi()
                    }
                    val isMale = selectedGender.equals("Male", ignoreCase = true)
                    val hasSlotFilled = if (isMale) existingParents.father != null else existingParents.mother != null
                    if (existingParents.hasTwoParents || hasSlotFilled) {
                        val childName = child.standardDisplayName
                        val msg = if (existingParents.hasTwoParents) {
                            "It’s not possible to add another parent to $childName.\n\n$childName already has parents defined in this family tree: ${existingParents.fatherName} and ${existingParents.motherName}."
                        } else {
                            val role = if (isMale) "father" else "mother"
                            val existingName = if (isMale) existingParents.fatherName else existingParents.motherName
                            "It’s not possible to add another $role to $childName.\n\n$childName already has a $role defined: $existingName."
                        }
                        KinTraceModalDialog.Builder(this)
                            .setTitle("Cannot Add Parent")
                            .setMessage(msg)
                            .setPositiveButton("Understood") { _, _ -> finish() }
                            .setCancelable(false)
                            .show()
                    } else if (selectedChildren.none { it.id == child.id }) {
                        selectedChildLinks.add(
                            ChildLinkingEligibilityEngine.ChildLinkSelection(
                                child = child,
                                relationshipType = selectedChildrenRelationshipType
                            )
                        )
                        syncSelectedChildrenFromLinks()
                        updateSelectedChildrenText()
                        layoutParentContextBanner.visibility = View.VISIBLE
                        val targetLabel = starterLinkTarget?.takeIf { it.isNotBlank() } ?: child.standardDisplayName
                        val parentBannerMsg = if (starterLinkRole.equals("Parent", ignoreCase = true)) {
                            "Automatically Connected to You — Will appear above you as Parent of $targetLabel"
                        } else {
                            "Adding Parent to ${child.standardDisplayName}"
                        }
                        tvParentBannerText.text = parentBannerMsg
                        findViewById<View?>(R.id.layoutStarterIdentityBanner)?.visibility = View.VISIBLE
                        findViewById<TextView?>(R.id.tvStarterIdentityBannerText)?.text = parentBannerMsg
                    }
                }
            }

            applyPresetSelections()
            if (!starterLinkRole.isNullOrBlank()) {
                val targetLabel = starterLinkTarget?.takeIf { it.isNotBlank() } ?: "You"
                val step1Banner = findViewById<View?>(R.id.layoutStarterIdentityBanner)
                val step1Text = findViewById<TextView?>(R.id.tvStarterIdentityBannerText)
                when {
                    starterLinkRole.equals("Spouse", ignoreCase = true) -> {
                        val msg = "Automatically Connected to You — Will appear beside you as Spouse of $targetLabel"
                        layoutParentContextBanner.visibility = View.VISIBLE
                        tvParentBannerText.text = msg
                        step1Banner?.visibility = View.VISIBLE
                        step1Text?.text = msg
                    }
                    starterLinkRole.equals("Child", ignoreCase = true) -> {
                        val msg = "Automatically Connected to You — Will appear below you as Child of $targetLabel"
                        layoutParentContextBanner.visibility = View.VISIBLE
                        tvParentBannerText.text = msg
                        step1Banner?.visibility = View.VISIBLE
                        step1Text?.text = msg
                    }
                }
            }
            refreshCandidateLists()
            updateAdaptiveConnectionUi()
            updateSmartCoParentBannerUI()
            updateCivilStatusUi()
            updatePassportPreview()
            runLiveValidation()
        }

        if (effectiveTreeId.isNotBlank()) {
            firestoreHelper.getPersonsByTree(
                effectiveTreeId,
                onSuccess = handlePersons,
                onFailure = {
                    firestoreHelper.getAllPersons(handlePersons) {
                        showMessage("Error", "Failed to load existing members.")
                    }
                }
            )
        } else {
            firestoreHelper.getAllPersons(handlePersons) {
                showMessage("Error", "Failed to load existing members.")
            }
        }
    }

    private fun applyPresetSelections() {
        val effectiveMembers = getEffectiveTreeMembers()
        val presetParent = presetParentId?.let { pid -> effectiveMembers.find { FamilyLinkValidator.isSameId(it.id, pid) } }
        val presetIsMother = presetParent?.gender.equals("female", ignoreCase = true)

        if (presetParent != null && !presetIsAdoptive &&
            !presetChildMode.equals(AddChildBiologicalParentDialogHelper.CHILD_MODE_ADOPTIVE, ignoreCase = true) &&
            (presetParent.allSpouseIds().isNotEmpty() || FamilyLinkValidator.findLinkedSpouses(presetParent, effectiveMembers).isNotEmpty()) &&
            coParentChoice == null && !hasPromptedOtherParentDialog
        ) {
            hasPromptedOtherParentDialog = true
            AddChildBiologicalParentDialogHelper.showIdentifyOtherParentDialog(
                context = this,
                parent = presetParent,
                allMembers = effectiveMembers,
                onResult = { result ->
                    coParentChoice = result.choice.name
                    presetOtherParentId = result.otherParent?.id
                    result.otherParent?.takeIf { MemberPickerBottomSheet.isDraftPersonId(it.id) }?.let { draftOp ->
                        stagedOtherParentDraft = draftOp
                        allMembers = (allMembers.filterNot { it.id == draftOp.id } + draftOp)
                            .distinctBy { it.id.trim().lowercase() }
                    }
                    presetIsAdoptive = result.isAdoptive || result.choice.name.startsWith("ADOPTIVE")
                    presetChildMode = if (presetIsAdoptive) {
                        AddChildBiologicalParentDialogHelper.CHILD_MODE_ADOPTIVE
                    } else {
                        AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
                    }
                    activeCoParentAssistMode = when {
                        presetIsAdoptive -> "ADOPTIVE"
                        result.choice.name == "UNKNOWN" -> "STEP"
                        result.choice.name == "ANOTHER_PERSON" -> "OTHER"
                        else -> "BIO"
                    }
                    runOnUiThread {
                        applyPresetSelections()
                        refreshCandidateLists()
                        updateAdaptiveConnectionUi()
                        updateSmartCoParentBannerUI()
                        if (selectedSurnameStyle != PhilippineNameRules.SurnameStyle.CUSTOM) {
                            applySurnameStyle(selectedSurnameStyle)
                        }
                    }
                }
            )
        }

        if (presetParent != null) {
            layoutParentContextBanner.visibility = View.VISIBLE
            val otherParentObj = presetOtherParentId?.let { opid -> effectiveMembers.find { FamilyLinkValidator.isSameId(it.id, opid) } }
            val spouseObj = presetParent.spouseId?.let { sid -> effectiveMembers.find { FamilyLinkValidator.isSameId(it.id, sid) } }
            val role = if (presetIsMother) "Mother" else "Father"

            val slotPlan = AddChildBiologicalParentDialogHelper.resolvePresetParentSlots(
                primaryParent = presetParent,
                otherParent = otherParentObj,
                coParentChoice = coParentChoice,
                childModeExtra = presetChildMode,
                presetIsAdoptive = presetIsAdoptive
            )

            if (slotPlan.isAdoptiveMode) {
                layoutParentContextBanner.setBackgroundResource(R.drawable.bg_psa_guard_sage)
                tvParentBannerText.setTextColor(ContextCompat.getColor(this, R.color.psa_sage))
                tvParentBannerText.text = when {
                    otherParentObj != null && coParentChoice == "ADOPTIVE_WITH_SPOUSE" ->
                        "Adding Legal Adoptive Child of ${presetParent.firstName} and ${otherParentObj.firstName} (RA 11642)"
                    else ->
                        "Adding Legal Adoptive Child to Adoptive $role: ${presetParent.standardDisplayName}"
                }
                selectedFather = null
                selectedMother = null
                fatherRelationshipType = "Biological"
                motherRelationshipType = "Biological"
                selectedAdoptiveFather = slotPlan.adoptiveFatherId?.let { id ->
                    effectiveMembers.find { FamilyLinkValidator.isSameId(it.id, id) }
                }
                selectedAdoptiveMother = slotPlan.adoptiveMotherId?.let { id ->
                    effectiveMembers.find { FamilyLinkValidator.isSameId(it.id, id) }
                }
                isAdoptiveDrawerExpanded = true
            } else {
                layoutParentContextBanner.setBackgroundResource(R.drawable.bg_ledger_editorial_note)
                tvParentBannerText.setTextColor(ContextCompat.getColor(this, R.color.beacon_chip_text))
                tvParentBannerText.text = when (coParentChoice) {
                    "CURRENT_SPOUSE", "FORMER_SPOUSE" -> {
                        val spouseName = (otherParentObj ?: spouseObj)?.standardDisplayName ?: "Spouse"
                        "Adding Biological Child of ${presetParent.firstName} and $spouseName (Both biological parents)"
                    }
                    "ANOTHER_PERSON" -> {
                        val otherName = otherParentObj?.standardDisplayName ?: "Other Parent"
                        val stepNote = if (spouseObj != null) " (${spouseObj.firstName} is step-parent)" else ""
                        "Adding Biological Child of ${presetParent.firstName} and $otherName$stepNote"
                    }
                    "UNKNOWN" -> {
                        val stepNote = if (spouseObj != null) " (${spouseObj.firstName} is step-parent)" else ""
                        "Adding Biological Child to $role: ${presetParent.standardDisplayName}$stepNote"
                    }
                    else -> "Adding Biological Child to $role: ${presetParent.standardDisplayName}"
                }
                selectedFather = slotPlan.bioFatherId?.let { id ->
                    effectiveMembers.find { FamilyLinkValidator.isSameId(it.id, id) }
                }
                selectedMother = slotPlan.bioMotherId?.let { id ->
                    effectiveMembers.find { FamilyLinkValidator.isSameId(it.id, id) }
                }
                fatherRelationshipType = "Biological"
                motherRelationshipType = "Biological"
                selectedAdoptiveFather = null
                selectedAdoptiveMother = null
            }

            if (selectedSurnameStyle != PhilippineNameRules.SurnameStyle.CUSTOM) {
                applySurnameStyle(selectedSurnameStyle)
            }
        }

        presetSpouseId?.let { sid ->
            val sp = effectiveMembers.find { FamilyLinkValidator.isSameId(it.id, sid) }
            if (sp != null) {
                selectedSpouse = sp
                selectedCivilStatus = if (!sp.isLiving || sp.deathDate.isNotBlank()) "Widowed" else "Married"
                if (isFromMergeBridge) {
                    val spouseGender = sp.gender.trim()
                    if (spouseGender.equals("Male", ignoreCase = true)) {
                        selectedGender = "Female"
                    } else if (spouseGender.equals("Female", ignoreCase = true)) {
                        selectedGender = "Male"
                    }
                    updateGenderUi()
                    val bridgeNote = if (mergeBridgeTargetTreeName.isNotBlank()) {
                        "Creating Spouse of ${sp.standardDisplayName} · Your Merge Bridge with $mergeBridgeTargetTreeName stays open with no expiration and returns right back after saving."
                    } else {
                        "Creating Spouse of ${sp.standardDisplayName} · Your Merge Bridge link stays open with no expiration and returns right back after saving."
                    }
                    tvAddSubtitleHeader.text = "Adding Spouse · Bridge Link Active (No Expiry)"
                    layoutParentContextBanner.visibility = View.VISIBLE
                    layoutParentContextBanner.setBackgroundResource(R.drawable.bg_psa_guard_sage)
                    tvParentBannerText.setTextColor(ContextCompat.getColor(this, R.color.psa_sage))
                    tvParentBannerText.text = bridgeNote
                    findViewById<View?>(R.id.layoutStarterIdentityBanner)?.visibility = View.VISIBLE
                    findViewById<TextView?>(R.id.tvStarterIdentityBannerText)?.text = bridgeNote
                }
            }
            if (isChildSpouseMode) {
                val childName = sp?.standardDisplayName ?: "existing child"
                val inLawName = inLawParentId?.let { pid -> effectiveMembers.find { it.id == pid }?.standardDisplayName } ?: "Parent"
                layoutParentContextBanner.visibility = View.VISIBLE
                tvParentBannerText.text = "Adding Spouse of $childName (In-Law of $inLawName). Connected by affinity, never as biological child."
            }
        }
    }

    private fun refreshCandidateLists() {
        val tempPerson = Person(
            id = "__draft_new_member__",
            firstName = etFirstName.text?.toString()?.trim().orEmpty(),
            lastName = etLastName.text?.toString()?.trim().orEmpty(),
            gender = selectedGender,
            birthDate = selectedDate,
            fatherRelationshipType = fatherRelationshipType,
            motherRelationshipType = motherRelationshipType,
            maritalStatus = selectedCivilStatus,
            treeId = treeId,
            createdBy = authHelper.getCurrentUserId() ?: ""
        )
        val effectiveMembers = getEffectiveTreeMembers()
        val fPart = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.FATHER,
            draftPerson = tempPerson.copy(motherId = selectedMother?.id),
            allMembers = effectiveMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedFather?.id,
            otherParent = selectedMother,
            preferredOtherParentId = presetOtherParentId,
            allowConsanguineousCoParentsForReview = true
        )
        maleMembers = fPart.eligible.map { it.person }

        val mPart = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = tempPerson.copy(fatherId = selectedFather?.id),
            allMembers = effectiveMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedMother?.id,
            otherParent = selectedFather,
            preferredOtherParentId = presetOtherParentId,
            allowConsanguineousCoParentsForReview = true
        )
        femaleMembers = mPart.eligible.map { it.person }

        if (isChildSpouseMode && !presetSpouseId.isNullOrEmpty()) {
            val child = effectiveMembers.find { it.id == presetSpouseId }
            val inLawIds = setOfNotNull(inLawParentId, child?.fatherId, child?.motherId)
            maleMembers = maleMembers.filter { it.id !in inLawIds }
            femaleMembers = femaleMembers.filter { it.id !in inLawIds }
        }
        eligibleSpouses = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.SPOUSE,
            draftPerson = tempPerson.copy(fatherId = selectedFather?.id, motherId = selectedMother?.id),
            allMembers = effectiveMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedSpouse?.id
        ).eligible.map { it.person }
    }

    private fun updateSmartCoParentBannerUI() {
        val banner = layoutSmartCoParentBanner ?: return
        val effectiveMembers = getEffectiveTreeMembers()
        val curFather = selectedFather
        val curMother = selectedMother
        val fSpouse = FamilyLinkValidator.findLinkedSpouse(curFather, effectiveMembers)
        val mSpouse = FamilyLinkValidator.findLinkedSpouse(curMother, effectiveMembers)

        val anchorParent: Person
        val spouseOfAnchor: Person
        val isAnchorFather: Boolean

        when {
            primarySelectedParentRole == "FATHER" && curFather != null && fSpouse != null -> {
                anchorParent = curFather; spouseOfAnchor = fSpouse; isAnchorFather = true
            }
            primarySelectedParentRole == "MOTHER" && curMother != null && mSpouse != null -> {
                anchorParent = curMother; spouseOfAnchor = mSpouse; isAnchorFather = false
            }
            curFather != null && fSpouse != null -> {
                anchorParent = curFather; spouseOfAnchor = fSpouse; isAnchorFather = true
                primarySelectedParentRole = "FATHER"
            }
            curMother != null && mSpouse != null -> {
                anchorParent = curMother; spouseOfAnchor = mSpouse; isAnchorFather = false
                primarySelectedParentRole = "MOTHER"
            }
            else -> {
                banner.visibility = View.GONE
                return
            }
        }

        banner.visibility = View.VISIBLE
        val anchorName = anchorParent.standardDisplayName
        val spouseName = spouseOfAnchor.standardDisplayName
        val stepRoleWord = if (isAnchorFather) "Step-Mother" else "Step-Father"
        tvSmartCoParentTitle?.text = "$anchorName is married to $spouseName"
        tvSmartCoParentSubtitle?.text = "How is $spouseName related to this member?"

        val otherSelected = if (isAnchorFather) curMother else curFather
        val otherRelType = if (isAnchorFather) motherRelationshipType else fatherRelationshipType

        activeCoParentAssistMode = when {
            otherSelected == null -> if (activeCoParentAssistMode == "OTHER") "OTHER" else "STEP"
            FamilyLinkValidator.isSameId(otherSelected.id, spouseOfAnchor.id) -> when {
                otherRelType.equals("Adoptive", ignoreCase = true) -> "ADOPTIVE"
                else -> "BIO"
            }
            else -> "OTHER"
        }

        MemberFormUiHelper.styleSelectableChip(chipCoParentBio, activeCoParentAssistMode == "BIO")
        MemberFormUiHelper.styleSelectableChip(chipCoParentStep, activeCoParentAssistMode == "STEP")
        chipCoParentAdoptive?.visibility = View.GONE
        MemberFormUiHelper.styleSelectableChip(chipCoParentOther, activeCoParentAssistMode == "OTHER")

        val secondaryColor = ContextCompat.getColor(this, R.color.text_secondary)
        val goldColor = ContextCompat.getColor(this, R.color.gold_accent)
        when (activeCoParentAssistMode) {
            "BIO" -> {
                tvSmartCoParentStatusNote?.text = "Both ${anchorParent.firstName} and ${spouseOfAnchor.firstName} will be connected as Biological parents."
                tvSmartCoParentStatusNote?.setTextColor(secondaryColor)
            }
            "STEP" -> {
                tvSmartCoParentStatusNote?.text = "Only ${anchorParent.firstName} is connected as direct parent. $spouseName will automatically be recognized as $stepRoleWord through marriage."
                tvSmartCoParentStatusNote?.setTextColor(goldColor)
            }
            "OTHER" -> {
                val chosenOther = otherSelected?.standardDisplayName ?: "None / Another person"
                tvSmartCoParentStatusNote?.text = "Co-parent unlocked ($chosenOther). $spouseName is recognized as $stepRoleWord by marriage."
                tvSmartCoParentStatusNote?.setTextColor(secondaryColor)
            }
        }

        chipCoParentBio?.setOnClickListener {
            activeCoParentAssistMode = "BIO"
            coParentChoice = "CURRENT_SPOUSE"
            if (isAnchorFather) {
                selectedMother = spouseOfAnchor
                motherRelationshipType = "Biological"
            } else {
                selectedFather = spouseOfAnchor
                fatherRelationshipType = "Biological"
            }
            updateAdaptiveConnectionUi()
            updateSmartCoParentBannerUI()
            updatePassportPreview()
            runLiveValidation()
        }

        chipCoParentStep?.setOnClickListener {
            activeCoParentAssistMode = "STEP"
            coParentChoice = "UNKNOWN"
            if (isAnchorFather) {
                selectedMother = null
                motherRelationshipType = "Biological"
            } else {
                selectedFather = null
                fatherRelationshipType = "Biological"
            }
            updateAdaptiveConnectionUi()
            updateSmartCoParentBannerUI()
            updatePassportPreview()
            runLiveValidation()
        }

        chipCoParentOther?.setOnClickListener {
            activeCoParentAssistMode = "OTHER"
            coParentChoice = "ANOTHER_PERSON"
            if (isAnchorFather && selectedMother != null && FamilyLinkValidator.isSameId(selectedMother!!.id, spouseOfAnchor.id)) {
                selectedMother = null
            } else if (!isAnchorFather && selectedFather != null && FamilyLinkValidator.isSameId(selectedFather!!.id, spouseOfAnchor.id)) {
                selectedFather = null
            }
            updateAdaptiveConnectionUi()
            updateSmartCoParentBannerUI()
            runLiveValidation()
            if (isAnchorFather) openMotherPicker(false) else openFatherPicker(false)
        }
    }

    private fun buildCurrentFormDraft(): MemberFormDraft {
        val enteredMarriage = etMarriageDate.text?.toString()?.trim().orEmpty()
        return MemberFormDraft(
            existingPersonId = "__draft_new_member__",
            treeId = treeId,
            firstName = etFirstName.text?.toString().orEmpty(),
            middleName = etMiddleName.text?.toString().orEmpty(),
            lastName = etLastName.text?.toString().orEmpty(),
            suffix = etSuffix.text?.toString().orEmpty(),
            maidenName = etMaidenName.text?.toString().orEmpty(),
            gender = selectedGender,
            birthDate = selectedDate,
            isLiving = switchIsLiving.isChecked,
            deathDate = if (switchIsLiving.isChecked) "" else selectedDeathDate,
            maritalStatus = selectedCivilStatus,
            marriageDate = if (selectedSpouse != null) selectedMarriageDate.ifBlank { enteredMarriage } else "",
            father = selectedFather,
            mother = selectedMother,
            adoptiveFather = selectedAdoptiveFather,
            adoptiveMother = selectedAdoptiveMother,
            spouse = selectedSpouse,
            fatherRelationshipType = fatherRelationshipType,
            motherRelationshipType = motherRelationshipType,
            selectedChildren = selectedChildLinks.toList()
        )
    }

    private fun runLiveValidation(
        enforceStep: Int? = null,
        forceRecoilFieldKey: String? = null
    ): MemberFormValidationSummary {
        val summary = MemberFormLiveValidator.validateMemberFormLive(
            draft = buildCurrentFormDraft(),
            allMembers = getEffectiveTreeMembers(),
            touchedFields = touchedFields,
            enforceAllRequiredOnStep = enforceStep
        )
        latestValidationSummary = summary
        if (summary.issueFor(MemberFormLiveValidator.FIELD_ADOPTIVE_FATHER) != null ||
            summary.issueFor(MemberFormLiveValidator.FIELD_ADOPTIVE_MOTHER) != null
        ) {
            isAdoptiveDrawerExpanded = true
            updateParentModeVisibilityUi()
        }
        if (summary.issueFor(MemberFormLiveValidator.FIELD_FATHER) != null ||
            summary.issueFor(MemberFormLiveValidator.FIELD_MOTHER) != null
        ) {
            isBirthParentsDrawerExpanded = true
            updateParentModeVisibilityUi()
        }
        guardBinder.applySummary(summary, forceRecoilFieldKey) { issue ->
            applyLiveFix(issue)
        }
        branchStepper.setErrorSteps(summary.errorSteps)
        updateActionButtonsLockState(summary)
        return summary
    }

    private fun updateActionButtonsLockState(summary: MemberFormValidationSummary) {
        if (currentStepIndex < 2) {
            val stepCount = summary.blockingForStep(currentStepIndex).size
            val normalLabel = if (currentStepIndex == 0) "Continue: Family Links" else "Continue: Timeline"
            val blockedLabel = if (stepCount == 1) "Review 1 Issue" else "Review $stepCount Issues"
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                button = btnStepNext,
                isBlocked = stepCount > 0,
                normalLabel = normalLabel,
                blockedLabel = blockedLabel,
                wasBlockedBefore = wasStepNextBlocked
            )
            wasStepNextBlocked = stepCount > 0
        }
        if (!isSaving) {
            val totalCount = summary.blockingIssues.size
            val isFresh = getEffectiveTreeMembers().isEmpty()
            val normalSave = if (isFresh) "Create First Member" else "Save Member"
            val blockedSave = if (totalCount == 1) "Review 1 Issue" else "Review $totalCount Issues"
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                button = btnSave,
                isBlocked = totalCount > 0,
                normalLabel = normalSave,
                blockedLabel = blockedSave,
                wasBlockedBefore = wasSaveCtaBlocked
            )
            wasSaveCtaBlocked = totalCount > 0
        }
    }

    private fun applyLiveFix(issue: FieldValidationIssue) {
        when (issue.fixType) {
            FixActionType.CLEAN_NAME -> {
                val cleaned = issue.fixPayload ?: return
                isProgrammaticNameUpdate = true
                when (issue.fieldKey) {
                    MemberFormLiveValidator.FIELD_FIRST_NAME -> {
                        etFirstName.setText(cleaned)
                        etFirstName.setSelection(cleaned.length)
                    }
                    MemberFormLiveValidator.FIELD_MIDDLE_NAME -> {
                        etMiddleName.setText(cleaned)
                        etMiddleName.setSelection(cleaned.length)
                    }
                    MemberFormLiveValidator.FIELD_LAST_NAME -> {
                        etLastName.setText(cleaned)
                        etLastName.setSelection(cleaned.length)
                    }
                    MemberFormLiveValidator.FIELD_MAIDEN_NAME -> {
                        etMaidenName.setText(cleaned)
                        etMaidenName.setSelection(cleaned.length)
                    }
                    MemberFormLiveValidator.FIELD_SUFFIX -> {
                        etSuffix.setText(cleaned)
                        etSuffix.setSelection(cleaned.length)
                    }
                }
                isProgrammaticNameUpdate = false
                updatePassportPreview()
                runLiveValidation()
            }
            FixActionType.CLEAR_FATHER -> onFatherPicked(null)
            FixActionType.CLEAR_MOTHER -> onMotherPicked(null)
            FixActionType.CLEAR_ADOPTIVE_FATHER -> {
                selectedAdoptiveFather = null
                updateParentSelectorTextUi()
                runLiveValidation()
            }
            FixActionType.CLEAR_ADOPTIVE_MOTHER -> {
                selectedAdoptiveMother = null
                updateParentSelectorTextUi()
                runLiveValidation()
            }
            FixActionType.CLEAR_SPOUSE -> onSpousePicked(null)
            FixActionType.REMOVE_CONFLICTING_CHILD -> {
                val cid = issue.fixPayload ?: return
                selectedChildLinks.removeAll { FamilyLinkValidator.isSameId(it.child.id, cid) }
                syncSelectedChildrenFromLinks()
                updateSelectedChildrenText()
                updatePassportPreview()
                runLiveValidation()
            }
            FixActionType.SWITCH_TO_ADOPTIVE -> {
                val cid = issue.fixPayload ?: return
                for (i in selectedChildLinks.indices) {
                    if (FamilyLinkValidator.isSameId(selectedChildLinks[i].child.id, cid)) {
                        selectedChildLinks[i] = selectedChildLinks[i].copy(relationshipType = "Adoptive")
                    }
                }
                updateSelectedChildrenText()
                runLiveValidation()
            }
            FixActionType.MARK_DECEASED -> {
                switchIsLiving.isChecked = false
            }
            FixActionType.SET_MARITAL_MARRIED -> {
                selectedCivilStatus = "Married"
                updateCivilStatusUi()
                updatePassportPreview()
                runLiveValidation()
            }
            FixActionType.SET_MARITAL_WIDOWED -> {
                selectedCivilStatus = "Widowed"
                updateCivilStatusUi()
                updatePassportPreview()
                runLiveValidation()
            }
            FixActionType.CLEAR_DEATH_DATE -> {
                selectedDeathDate = ""
                etDeathDate.text?.clear()
                updatePassportPreview()
                runLiveValidation()
            }
            FixActionType.CLEAR_MARRIAGE_DATE -> {
                selectedMarriageDate = ""
                etMarriageDate.text?.clear()
                runLiveValidation()
            }
            FixActionType.MATCH_FATHER_NAME_FOR_JR -> {
                val father = selectedFather ?: return
                isProgrammaticNameUpdate = true
                val fFirst = father.firstName.trim()
                val fLast = father.lastName.trim()
                if (fFirst.isNotBlank()) {
                    etFirstName.setText(fFirst)
                    etFirstName.setSelection(fFirst.length)
                }
                if (fLast.isNotBlank()) {
                    etLastName.setText(fLast)
                    etLastName.setSelection(fLast.length)
                }
                isProgrammaticNameUpdate = false
                selectedSurnameStyle = PhilippineNameRules.SurnameStyle.CUSTOM
                updateSurnamePreferenceUi()
                updatePassportPreview()
                runLiveValidation()
                KinTraceAlert.show(this, "Matched father's first and last name.")
            }
            FixActionType.CLEAR_SUFFIX -> {
                isProgrammaticSuffixUpdate = true
                etSuffix.setText("")
                isProgrammaticSuffixUpdate = false
                updateSuffixChipUi()
                updatePassportPreview()
                runLiveValidation()
            }
            FixActionType.NONE -> Unit
        }
    }

    private fun onSaveClicked() {
        if (isSaving) return
        touchedFields.add(MemberFormLiveValidator.FIELD_FIRST_NAME)
        touchedFields.add(MemberFormLiveValidator.FIELD_LAST_NAME)
        val liveSummary = runLiveValidation(enforceStep = -1)
        val firstBlocking = liveSummary.blockingIssues.firstOrNull()
        if (firstBlocking != null) {
            if (firstBlocking.stepIndex != currentStepIndex) {
                goToStep(firstBlocking.stepIndex, animate = true)
            }
            runLiveValidation(enforceStep = -1, forceRecoilFieldKey = firstBlocking.fieldKey)
            guardBinder.scrollToIssue(firstBlocking, listOf(paneStepIdentity, paneStepLinks, paneStepTimeline))
            return
        }
        val firstRaw = etFirstName.text?.toString()?.trim().orEmpty()
        val lastRaw = etLastName.text?.toString()?.trim().orEmpty()
        val middleRaw = etMiddleName.text?.toString()?.trim().orEmpty()
        val suffixRaw = etSuffix.text?.toString()?.trim().orEmpty()

        val firstErr = PhilippineNameRules.validateNameField(firstRaw, "First name", required = true)
        val lastErr = PhilippineNameRules.validateNameField(lastRaw, "Last name", required = true)
        val midErr = PhilippineNameRules.validateNameField(middleRaw, "Middle name", required = false)
        if (firstErr != null || lastErr != null || midErr != null) {
            goToStep(0, animate = true)
            when {
                firstErr != null -> etFirstName.requestFocus()
                lastErr != null -> etLastName.requestFocus()
                else -> etMiddleName.requestFocus()
            }
            showMessage("Check Name", firstErr ?: lastErr ?: midErr ?: "Please check the name fields.")
            return
        }
        if (suffixRaw.length > 10) {
            showMessage("Check Suffix", "Suffix must be 10 characters or fewer.")
            return
        }

        val tempPerson = buildDraftPerson()
        val effectiveMembers = getEffectiveTreeMembers()

        if (isChildSpouseMode && !presetSpouseId.isNullOrEmpty()) {
            val child = effectiveMembers.find { it.id == presetSpouseId }
            val inLawIds = setOfNotNull(inLawParentId, child?.fatherId, child?.motherId)
            if (tempPerson.fatherId in inLawIds || tempPerson.motherId in inLawIds) {
                KinTraceModalDialog.Builder(this)
                    .setTitle("Invalid In-Law Connection")
                    .setMessage("A son-in-law or daughter-in-law must be connected as the spouse of an existing child, never as a biological child of the parent-in-law.")
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }
        }

        val fatherObj = FamilyLinkValidator.findPersonInList(tempPerson.fatherId, effectiveMembers)
        val motherObj = FamilyLinkValidator.findPersonInList(tempPerson.motherId, effectiveMembers)
        val bothBioCoParents = (tempPerson.fatherRelationshipType.isBlank() || tempPerson.fatherRelationshipType.equals("Biological", true)) &&
            (tempPerson.motherRelationshipType.isBlank() || tempPerson.motherRelationshipType.equals("Biological", true))
        if (fatherObj != null && motherObj != null && bothBioCoParents) {
            val coParentCheck = FamilyLinkValidator.validateCoParents(fatherObj, motherObj, effectiveMembers)
            if (!coParentCheck.isValid) {
                val firstError = coParentCheck.errors.first()
                if (FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coParentCheck)) {
                    val relSummary = FamilyLinkValidator.resolveConsanguineousRelationshipSummary(
                        father = fatherObj,
                        mother = motherObj,
                        allPersons = effectiveMembers,
                        fallbackTitle = firstError.title
                    )
                    val isBloodRel = FamilyLinkValidator.areCoParentsBloodRelated(fatherObj, motherObj, effectiveMembers)
                    val tagTitle = if (isBloodRel) "Pedigree Collapse" else "Non-Marital · Art. 38"
                    val promptMsg = FamilyLinkValidator.buildPlainEnglishConsanguineousParentagePrompt(
                        father = fatherObj,
                        mother = motherObj,
                        relationshipSummary = relSummary,
                        isBloodRelated = isBloodRel
                    )
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Legally Unacceptable Union · $tagTitle")
                        .setMessage(promptMsg)
                        .setPositiveButton("Yes, Record Child") { _, _ ->
                            val confirmed = tempPerson.copy(
                                isVerifiedConsanguineousBirth = true,
                                consanguineousParentageNote = "Legally unacceptable biological union confirmed without marriage ($relSummary)"
                            )
                            continueAddMemberSaveValidation(confirmed, effectiveMembers, selectedChildren)
                        }
                        .setNegativeButton("Go Back & Fix Parents", null)
                        .show()
                    return
                } else {
                    val allErrors = coParentCheck.errors.joinToString("\n\n") { it.message }
                    firestoreHelper.addNotification(
                        NotificationHelper.createValidationConflictNotification(
                            treeId = treeId,
                            userId = authHelper.getCurrentUserId().orEmpty(),
                            memberName = tempPerson.standardDisplayName.ifEmpty { "New Member" },
                            conflictDetails = "Prohibited Co-Parents: ${firstError.message}"
                        )
                    )
                    KinTraceModalDialog.Builder(this)
                        .setTitle(firstError.title)
                        .setMessage(allErrors)
                        .setPositiveButton("Understood", null)
                        .show()
                    return
                }
            }
        }

        continueAddMemberSaveValidation(tempPerson, effectiveMembers, selectedChildren)
    }

    private fun continueAddMemberSaveValidation(
        tempPerson: Person,
        effectiveMembers: List<Person>,
        selectedChildren: List<Person>
    ) {
        val fatherId = tempPerson.fatherId
        val motherId = tempPerson.motherId
        val spouseId = tempPerson.spouseId
        val treeMap = effectiveMembers.associateBy { it.id }.toMutableMap()
        treeMap[tempPerson.id] = tempPerson
        val allowCoParents = !fatherId.isNullOrBlank() && !motherId.isNullOrBlank()

        if (fatherId != null) {
            val fType = if (tempPerson.fatherRelationshipType.equals("Adoptive", ignoreCase = true))
                FamilyRelationshipService.ProposedRelationshipType.ADOPTIVE_PARENT
            else FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT
            val fValidation = familyRelationshipService.checkProposedRelationship(
                type = fType,
                primaryPersonId = tempPerson.id,
                secondaryPersonId = fatherId,
                tree = treeMap,
                role = FamilyRelationshipService.ParentRole.FATHER,
                allowSpouseCoParent = allowCoParents
            )
            if (!fValidation.isAllowed) {
                KinTraceModalDialog.Builder(this)
                    .setTitle("Cannot Link Father")
                    .setMessage("${fValidation.reason}\n\n${fValidation.legalBasis}")
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }
        }

        if (motherId != null) {
            val mType = if (tempPerson.motherRelationshipType.equals("Adoptive", ignoreCase = true))
                FamilyRelationshipService.ProposedRelationshipType.ADOPTIVE_PARENT
            else FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT
            val mValidation = familyRelationshipService.checkProposedRelationship(
                type = mType,
                primaryPersonId = tempPerson.id,
                secondaryPersonId = motherId,
                tree = treeMap,
                role = FamilyRelationshipService.ParentRole.MOTHER,
                allowSpouseCoParent = allowCoParents
            )
            if (!mValidation.isAllowed) {
                KinTraceModalDialog.Builder(this)
                    .setTitle("Cannot Link Mother")
                    .setMessage("${mValidation.reason}\n\n${mValidation.legalBasis}")
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }
        }

        if (spouseId != null) {
            val rawSpouseCandidate = effectiveMembers.find { FamilyLinkValidator.isSameId(it.id, spouseId) } ?: Person(id = spouseId)
            val effMDateForCheck = FamilyLinkValidator.resolveEffectiveMarriageDateForSpouseProposal(
                subject = tempPerson,
                candidate = rawSpouseCandidate,
                explicitMarriageDate = tempPerson.marriageDate.takeIf { it.isNotBlank() }
            )
            val spouseCheckTreeMap = treeMap.toMutableMap().apply {
                put(tempPerson.id, FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(tempPerson, spouseId, effMDateForCheck))
                put(rawSpouseCandidate.id, FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(rawSpouseCandidate, tempPerson.id, effMDateForCheck))
            }
            val sValidation = familyRelationshipService.checkProposedRelationship(
                type = FamilyRelationshipService.ProposedRelationshipType.SPOUSE,
                primaryPersonId = tempPerson.id,
                secondaryPersonId = spouseId,
                tree = spouseCheckTreeMap
            )
            if (!sValidation.isAllowed) {
                val errorMsg = SpouseValidationMessageHelper.formatErrorMessage(tempPerson, rawSpouseCandidate, sValidation)
                KinTraceModalDialog.Builder(this)
                    .setTitle("Cannot Link Spouse")
                    .setMessage(errorMsg)
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }
            val spouseObj = FamilyLinkValidator.findPersonInList(spouseId, effectiveMembers)
            val spouseCheck = FamilyLinkValidator.validateSpouse(
                tempPerson,
                spouseObj,
                effectiveMembers,
                marriageDate = tempPerson.marriageDate.takeIf { it.isNotBlank() }
            )
            if (!spouseCheck.isValid) {
                val firstError = spouseCheck.errors.first()
                firestoreHelper.addNotification(
                    NotificationHelper.createValidationConflictNotification(
                        treeId = treeId,
                        userId = authHelper.getCurrentUserId().orEmpty(),
                        memberName = tempPerson.standardDisplayName,
                        conflictDetails = "Prohibited Spouse: ${firstError.message}"
                    )
                )
                KinTraceModalDialog.Builder(this)
                    .setTitle(firstError.title)
                    .setMessage(spouseCheck.errors.joinToString("\n\n") { it.message })
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }
        }

        val selectionsToValidate = if (selectedChildLinks.isNotEmpty()) {
            selectedChildLinks.toList()
        } else {
            selectedChildren.map {
                ChildLinkingEligibilityEngine.ChildLinkSelection(it, selectedChildrenRelationshipType)
            }
        }
        for (sel in selectionsToValidate) {
            val baseChild = selectedChildren.find { FamilyLinkValidator.isSameId(it.id, sel.child.id) } ?: sel.child
            val child = if (sel.isVerifiedConsanguineousBirth) {
                baseChild.copy(
                    isVerifiedConsanguineousBirth = true,
                    consanguineousParentageNote = sel.consanguineousParentageNote.ifBlank { baseChild.consanguineousParentageNote }
                )
            } else {
                baseChild
            }
            treeMap[child.id] = child
            val proposedType = if (sel.relationshipType.equals("Adoptive", ignoreCase = true)) {
                FamilyRelationshipService.ProposedRelationshipType.ADOPTIVE_CHILD
            } else {
                FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_CHILD
            }
            val cValidation = familyRelationshipService.checkProposedRelationship(
                type = proposedType,
                primaryPersonId = tempPerson.id,
                secondaryPersonId = child.id,
                tree = treeMap,
                allowSpouseCoParent = sel.allowSpouseCoParent
            )
            if (!cValidation.isAllowed) {
                KinTraceModalDialog.Builder(this)
                    .setTitle("Cannot Link Child (${child.firstName})")
                    .setMessage(cValidation.reason)
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }
        }

        val confirmedChildrenForValidation = selectedChildren.map { child ->
            val sel = selectionsToValidate.firstOrNull { FamilyLinkValidator.isSameId(it.child.id, child.id) }
            if (sel != null && sel.isVerifiedConsanguineousBirth) {
                child.copy(
                    isVerifiedConsanguineousBirth = true,
                    consanguineousParentageNote = sel.consanguineousParentageNote.ifBlank { child.consanguineousParentageNote }
                )
            } else {
                child
            }
        }
        val linkResult = FamilyLinkValidator.validatePersonComprehensive(
            person = tempPerson,
            allPersons = effectiveMembers,
            linkedChildren = confirmedChildrenForValidation,
            linkedChildSelections = selectionsToValidate
        )
        val isBirthDateConflictText: (String) -> Boolean = { txt ->
            val lower = txt.lowercase()
            lower.contains("birth") || lower.contains("date") || lower.contains("age") ||
                lower.contains("older") || lower.contains("younger") || lower.contains("year") ||
                lower.contains("future") || lower.contains("timeline") || lower.contains("posthumous") ||
                lower.contains("passing") || lower.contains("gap")
        }
        val jumpToEditBirthDate: () -> Unit = {
            etBirthDate.requestFocus()
            etBirthDate.parent?.requestChildFocus(etBirthDate, etBirthDate)
            etBirthDate.post { etBirthDate.performClick() }
        }

        if (!linkResult.isValid) {
            val firstError = linkResult.errors.first()
            val fullMsg = linkResult.errors.joinToString("\n\n") { it.message }
            firestoreHelper.addNotification(
                NotificationHelper.createValidationConflictNotification(
                    treeId = treeId,
                    userId = authHelper.getCurrentUserId().orEmpty(),
                    memberName = tempPerson.standardDisplayName,
                    conflictDetails = "Genealogical Conflict: ${firstError.message}"
                )
            )
            val dlg = KinTraceModalDialog.Builder(this)
                .setTitle(firstError.title)
                .setMessage("$fullMsg\n\nAll other fields you entered are preserved—no erroneous record was added to the bloodline.")
            if (isBirthDateConflictText("${firstError.title} $fullMsg")) {
                dlg.setPositiveButton("✏️ Edit Birthdate") { _, _ -> jumpToEditBirthDate() }
                    .setNegativeButton("Close", null)
            } else {
                dlg.setPositiveButton("Understood", null)
            }
            dlg.show()
            return
        }

        val localResult = validatePerson(tempPerson)
        if (!localResult.isValid) {
            val fullLocalMsg = localResult.errors.joinToString("\n\n") { it.message }
            val dlg = KinTraceModalDialog.Builder(this)
                .setTitle("Cannot Save Member")
                .setMessage("$fullLocalMsg\n\nAll other fields you entered are preserved—no erroneous record was added to the bloodline.")
            if (isBirthDateConflictText(fullLocalMsg)) {
                dlg.setPositiveButton("✏️ Edit Birthdate") { _, _ -> jumpToEditBirthDate() }
                    .setNegativeButton("Close", null)
            } else {
                dlg.setPositiveButton("Understood", null)
            }
            dlg.show()
            return
        }

        val existingMatch = com.example.btproject2.utils.DuplicateDetector()
            .findPossibleDuplicates(tempPerson, allMembers, threshold = 0.90)
            .firstOrNull { cand ->
                selectedDate.isBlank() || cand.birthDate.isBlank() ||
                    FamilyLinkValidator.extractYear(cand.birthDate) == FamilyLinkValidator.extractYear(selectedDate)
            }

        val combinedWarnings = (linkResult.warnings.map { it.message } + localResult.warnings.map { it.message }).distinct()
        val proceedWithWarningsAndSave: () -> Unit = {
            if (combinedWarnings.isNotEmpty()) {
                val warningText = combinedWarnings.joinToString("\n") { "• $it" }
                // Hard-block erroneous birth-date / timeline / age-gap conflicts so no bad data enters the bloodline
                val hasDateOrTimelineIssue = combinedWarnings.any { isBirthDateConflictText(it) } ||
                    linkResult.warnings.any { isBirthDateConflictText("${it.title} ${it.message}") }
                if (hasDateOrTimelineIssue) {
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Birthdate / Timeline Error")
                        .setMessage("$warningText\n\nErroneous date data cannot be created in the bloodline. All other fields you entered remain intact.")
                        .setPositiveButton("✏️ Edit Birthdate") { _, _ -> jumpToEditBirthDate() }
                        .setNegativeButton("Close", null)
                        .show()
                } else {
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Review Notice")
                        .setMessage("$warningText\n\nPlease fix this before saving, or confirm if this non-date notice is intentional.")
                        .setPositiveButton("Confirm & Save") { _, _ ->
                            startSaveProcess(tempPerson)
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            } else {
                startSaveProcess(tempPerson)
            }
        }

        if (existingMatch != null) {
            showDuplicateCompareDialog(tempPerson, existingMatch, onConfirmAddAnyway = proceedWithWarningsAndSave)
            return
        }
        proceedWithWarningsAndSave()
    }

    private fun startSaveProcess(person: Person) {
        if (isSaving) return
        val liveCount = getEffectiveTreeMembers().size
        setSavingState(true)

        if (treeId.isNotBlank() && liveCount >= currentTreeQuota) {
            firestoreHelper.getTree(
                treeId,
                onSuccess = { latestTree ->
                    if (latestTree != null) {
                        currentTreeQuota = latestTree.effectiveQuota
                        isQuotaExpansionRequested = latestTree.quotaExpansionRequested
                        currentTreeName = latestTree.name.ifBlank { currentTreeName }
                    }
                    if (liveCount >= currentTreeQuota) {
                        setSavingState(false)
                        showFreemiumCapDialog(liveCount, currentTreeQuota)
                    } else {
                        savePerson(person, liveCount == 0)
                    }
                },
                onFailure = {
                    setSavingState(false)
                    showFreemiumCapDialog(liveCount, currentTreeQuota)
                }
            )
            return
        }
        savePerson(person, liveCount == 0)
    }

    private fun commitStagedDraftRelativesThen(
        person: Person,
        onReady: (Person) -> Unit,
        onError: (Exception) -> Unit
    ) {
        val draftIds = listOfNotNull(
            person.fatherId,
            person.motherId,
            person.adoptiveFatherId,
            person.adoptiveMotherId,
            person.spouseId
        ).filter { MemberPickerBottomSheet.isDraftPersonId(it) }.distinct()

        if (draftIds.isEmpty()) {
            onReady(person)
            return
        }

        val draftPool = getEffectiveTreeMembers()
        val draftQueue = draftIds.mapNotNull { dId -> draftPool.find { it.id == dId } }
        if (draftQueue.isEmpty()) {
            onReady(person)
            return
        }

        val resolvedIdMap = mutableMapOf<String, String>()
        fun persistNext(idx: Int) {
            if (idx >= draftQueue.size) {
                fun swapId(id: String?): String? = id?.let { resolvedIdMap[it] ?: it }
                stagedOtherParentDraft = stagedOtherParentDraft?.let { st ->
                    if (st.id in resolvedIdMap) null else st
                }
                selectedFather = selectedFather?.let { f -> resolvedIdMap[f.id]?.let { f.copy(id = it) } ?: f }
                selectedMother = selectedMother?.let { m -> resolvedIdMap[m.id]?.let { m.copy(id = it) } ?: m }
                selectedAdoptiveFather = selectedAdoptiveFather?.let { af -> resolvedIdMap[af.id]?.let { af.copy(id = it) } ?: af }
                selectedAdoptiveMother = selectedAdoptiveMother?.let { am -> resolvedIdMap[am.id]?.let { am.copy(id = it) } ?: am }
                selectedSpouse = selectedSpouse?.let { s -> resolvedIdMap[s.id]?.let { s.copy(id = it) } ?: s }
                val updatedPerson = person.copy(
                    fatherId = swapId(person.fatherId),
                    motherId = swapId(person.motherId),
                    adoptiveFatherId = swapId(person.adoptiveFatherId),
                    adoptiveMotherId = swapId(person.adoptiveMotherId),
                    spouseId = swapId(person.spouseId)
                )
                onReady(updatedPerson)
                return
            }
            val draft = draftQueue[idx]
            firestoreHelper.addPerson(
                draft.copy(id = ""),
                onSuccess = { realId ->
                    resolvedIdMap[draft.id] = realId
                    allMembers = allMembers.map { if (it.id == draft.id) draft.copy(id = realId) else it }
                    persistNext(idx + 1)
                },
                onFailure = { ex -> onError(ex) }
            )
        }
        persistNext(0)
    }

    private fun savePerson(person: Person, wasEmptyTree: Boolean) {
        val cleanBase = if (person.id == "__draft_new_member__") person.copy(id = "") else person
        commitStagedDraftRelativesThen(
            person = cleanBase,
            onReady = { resolvedPerson ->
                savePersonInternal(resolvedPerson, wasEmptyTree)
            },
            onError = { err ->
                setSavingState(false)
                showMessage("Error", "Could not save linked relative draft: ${err.message}")
            }
        )
    }

    private fun savePersonInternal(cleanPerson: Person, wasEmptyTree: Boolean) {
        // Pre-validate every selected child against freshest tree records BEFORE writing the new member
        // to Cloud Firestore so a failing child age-gap or legal rule never leaves an unlinked member behind.
        val preCheckLinks = if (selectedChildLinks.isNotEmpty()) {
            selectedChildLinks.toList()
        } else {
            selectedChildren.map {
                ChildLinkingEligibilityEngine.ChildLinkSelection(it, selectedChildrenRelationshipType)
            }
        }
        if (preCheckLinks.isNotEmpty()) {
            val freshMembers = getEffectiveTreeMembers()
            val virtualParent = cleanPerson.copy(id = cleanPerson.id.ifBlank { "__precheck_parent__" })
            val virtualAll = freshMembers + virtualParent
            val isFemaleParent = virtualParent.gender.equals("Female", ignoreCase = true)
            for (sel in preCheckLinks) {
                val freshChild = freshMembers.find { FamilyLinkValidator.isSameId(it.id, sel.child.id) } ?: sel.child
                val isAdoptiveChild = sel.relationshipType.equals("Adoptive", ignoreCase = true)
                val checkRes = if (isAdoptiveChild) {
                    FamilyLinkValidator.validateAdoptiveParentSlot(
                        adopter = virtualParent,
                        child = freshChild,
                        role = if (isFemaleParent) "adoptive mother" else "adoptive father",
                        allPersons = virtualAll
                    )
                } else {
                    FamilyLinkValidator.validateParentChild(
                        parent = virtualParent,
                        child = freshChild,
                        role = if (isFemaleParent) "mother" else "father",
                        allPersons = virtualAll,
                        checkCoParents = !sel.isVerifiedConsanguineousBirth,
                        incomingRelationshipType = sel.relationshipType,
                        allowConsanguineousParentageReview = sel.isVerifiedConsanguineousBirth
                    )
                }
                if (!checkRes.isValid) {
                    setSavingState(false)
                    val firstErr = checkRes.errors.first()
                    showMessage(firstErr.title, firstErr.message)
                    return
                }
            }
        }

        firestoreHelper.addPerson(
            cleanPerson,
            onSuccess = { savedId ->
                val savedPerson = cleanPerson.copy(id = savedId)
                val currentUserId = authHelper.getCurrentUserId() ?: ""
                val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"

                firestoreHelper.logActivity(
                    treeId = treeId,
                    userId = currentUserId,
                    userName = currentUserName,
                    type = "CREATE",
                    description = "Added family member: ${savedPerson.standardDisplayName}",
                    targetId = savedId,
                    targetName = savedPerson.standardDisplayName
                )
                firestoreHelper.addNotification(
                    treeId = treeId,
                    userId = currentUserId,
                    title = "New Member Added",
                    message = "${savedPerson.standardDisplayName} was added to the family tree.",
                    type = "RECORDS",
                    targetId = savedId
                )

                val onComplete = {
                    setSavingState(false)
                    val birthYear = FamilyLinkValidator.extractYear(savedPerson.birthDate)?.toString()
                    val meta = buildList {
                        add(savedPerson.gender)
                        add(if (savedPerson.isLiving) "Living" else "Late")
                        if (birthYear != null) add("b. $birthYear")
                    }.joinToString(" · ")
                    val lineage = when {
                        wasEmptyTree -> "Planted as your 1st Clan Member"
                        savedPerson.fatherId != null && savedPerson.motherId != null ->
                            "Linked to ${selectedFather?.firstName ?: "Father"} & ${selectedMother?.firstName ?: "Mother"}"
                        selectedFather != null -> "Linked to ${selectedFather?.standardDisplayName ?: "Father"}"
                        selectedMother != null -> "Linked to ${selectedMother?.standardDisplayName ?: "Mother"}"
                        selectedAdoptiveFather != null && selectedAdoptiveMother != null ->
                            "Legally adopted by ${selectedAdoptiveFather?.firstName ?: "Adoptive Father"} & ${selectedAdoptiveMother?.firstName ?: "Adoptive Mother"}"
                        selectedAdoptiveFather != null -> "Legally adopted by ${selectedAdoptiveFather?.standardDisplayName ?: "Adoptive Father"}"
                        selectedAdoptiveMother != null -> "Legally adopted by ${selectedAdoptiveMother?.standardDisplayName ?: "Adoptive Mother"}"
                        selectedSpouse != null -> "United with ${selectedSpouse?.standardDisplayName ?: "Spouse"}"
                        else -> "Added to $currentTreeName"
                    }
                    branchWaxSealOverlay.playCelebration(
                        fullName = savedPerson.standardDisplayName,
                        metaLine = meta,
                        lineageNote = lineage,
                        isUpdate = false
                    ) {
                        setResult(
                            RESULT_OK,
                            Intent().apply {
                                putExtra(EXTRA_CREATED_PERSON_ID, savedId)
                                putExtra("TREE_ID", treeId)
                            }
                        )
                        finish()
                    }
                }

                val linksToApply = if (selectedChildLinks.isNotEmpty()) {
                    selectedChildLinks.toList()
                } else {
                    selectedChildren.map {
                        ChildLinkingEligibilityEngine.ChildLinkSelection(it, selectedChildrenRelationshipType)
                    }
                }
                var pendingOps = 0
                if (!savedPerson.spouseId.isNullOrEmpty()) pendingOps++
                pendingOps += linksToApply.size

                if (pendingOps == 0) {
                    onComplete()
                } else {
                    var concurrentConflictMessage: String? = null
                    var generalErrorMessage: String? = null
                    fun opDone(error: Exception? = null) {
                        if (error is FirestoreHelper.ConcurrentLinkConflictException && concurrentConflictMessage == null) {
                            concurrentConflictMessage = error.message.orEmpty()
                        } else if (error != null && generalErrorMessage == null) {
                            generalErrorMessage = error.message ?: "Failed to save a child relationship."
                        }
                        pendingOps--
                        if (pendingOps <= 0) {
                            val conflictMsg = concurrentConflictMessage
                            val otherErr = generalErrorMessage
                            when {
                                conflictMsg != null -> {
                                    setSavingState(false)
                                    LinkIntegrityShieldDialogs.showConcurrentConflictSheet(this, conflictMsg) {
                                        loadFamilyMembers()
                                    }
                                }
                                otherErr != null -> {
                                    setSavingState(false)
                                    showMessage(
                                        "Child Link Notice",
                                        "${savedPerson.standardDisplayName} was saved, but one child link could not be completed:\n\n$otherErr"
                                    )
                                }
                                else -> onComplete()
                            }
                        }
                    }

                    if (!savedPerson.spouseId.isNullOrEmpty()) {
                        firestoreHelper.updateSpouse(
                            personId = savedPerson.id,
                            spouseId = savedPerson.spouseId,
                            maritalStatus = savedPerson.maritalStatus.ifBlank { "Married" },
                            marriageDate = savedPerson.marriageDate,
                            onSuccess = { opDone() },
                            onFailure = { err -> opDone(err) }
                        )
                    }

                    linksToApply.forEach { sel ->
                        val optFill = sel.optFillMiddleName?.trim()?.takeIf { it.isNotBlank() }
                        firestoreHelper.setChildParent(
                            childId = sel.child.id,
                            parentId = savedId,
                            parentGender = savedPerson.gender,
                            relationshipType = sel.relationshipType,
                            allowSpouseCoParent = sel.allowSpouseCoParent,
                            optFillMiddleName = optFill,
                            isVerifiedConsanguineousBirth = sel.isVerifiedConsanguineousBirth,
                            consanguineousParentageNote = sel.consanguineousParentageNote,
                            jointSpouseId = sel.jointSpouseId,
                            onSuccess = { opDone() },
                            onFailure = { err -> opDone(err) }
                        )
                    }
                }
            },
            onFailure = { error ->
                setSavingState(false)
                if (error is FirestoreHelper.ConcurrentLinkConflictException) {
                    LinkIntegrityShieldDialogs.showConcurrentConflictSheet(this, error.message.orEmpty()) {
                        loadFamilyMembers()
                    }
                } else {
                    showMessage("Error", "Failed to save: ${error.message}")
                }
            }
        )
    }

    private fun setSavingState(saving: Boolean) {
        isSaving = saving
        btnSave.isEnabled = !saving
        if (saving) {
            btnSave.text = "Saving..."
        } else {
            updateActionButtonsLockState(latestValidationSummary)
        }
    }

    private fun getEffectiveTreeMembers(): List<Person> {
        val effectiveTree = treeId.ifBlank { TreePreferences.getActiveTreeId(this) }
        val cachedForTree = if (effectiveTree.isNotBlank()) FirestoreHelper.getCachedPersons(effectiveTree).orEmpty() else emptyList()
        val stagedList = listOfNotNull(stagedOtherParentDraft)
        return (allMembers + cachedForTree + stagedList)
            .filter { person ->
                if (effectiveTree.isNotBlank()) {
                    if (effectiveTree == "default_tree") person.treeId.isBlank() || person.treeId == "default_tree"
                    else person.treeId == effectiveTree
                } else true
            }
            .distinctBy { it.id.trim().lowercase() }
    }

    private fun refreshQuotaBadge(effectiveTreeId: String, currentCount: Int) {
        val tvBadge = findViewById<TextView>(R.id.tvAddMemberQuotaBadge) ?: return
        if (effectiveTreeId.isBlank() || effectiveTreeId == "default_tree") {
            tvBadge.text = "$currentCount / 50 Members"
            return
        }
        firestoreHelper.getTree(
            effectiveTreeId,
            onSuccess = { tree ->
                if (isFinishing || isDestroyed) return@getTree
                val maxCap = tree?.effectiveQuota ?: 50
                val requested = tree?.quotaExpansionRequested == true
                val uid = authHelper.getCurrentUserId().orEmpty()
                val isOwner = tree != null && tree.isOwnedBy(uid)
                if (tree != null) {
                    currentTreeQuota = maxCap
                    isQuotaExpansionRequested = requested
                    currentTreeName = tree.name.ifBlank { currentTreeName }
                    tvAddSubtitleHeader.text = "$currentTreeName · Living Branch Record"
                }
                val actionSuffix = when {
                    !isOwner -> ""
                    requested -> " · Queued"
                    else -> " · Boost ›"
                }
                tvBadge.text = "$currentCount / $maxCap$actionSuffix"
                if (isOwner) {
                    tvBadge.isClickable = true
                    tvBadge.setOnClickListener { showFreemiumCapDialog(currentCount, maxCap) }
                } else {
                    tvBadge.setOnClickListener(null)
                    tvBadge.isClickable = false
                }
                val colorRes = when {
                    currentCount >= maxCap -> R.color.danger
                    currentCount >= maxCap - 5 -> R.color.warning
                    else -> R.color.gold_accent
                }
                tvBadge.setTextColor(ContextCompat.getColor(this, colorRes))
            },
            onFailure = {
                if (!isFinishing && !isDestroyed) tvBadge.text = "$currentCount / 50 Members"
            }
        )
    }

    private fun showFreemiumCapDialog(liveCount: Int, quota: Int) {
        val isPrem = quota >= 200
        val sheet = com.example.btproject2.ui.dialogs.HeritagePassBottomSheetDialog.newInstance(
            treeId = treeId,
            treeName = currentTreeName,
            currentQuota = quota,
            currentCount = liveCount,
            isPremium = isPrem
        )
        sheet.onPassUnlocked = { newQuota ->
            currentTreeQuota = newQuota
            isQuotaExpansionRequested = false
            refreshQuotaBadge(treeId, liveCount)
            KinTraceAlert.security(
                this,
                if (isPrem) "Clan Capacity Boosted" else "Heritage Pass Activated",
                "Quota expanded to $newQuota members!",
                "VERIFIED"
            )
        }
        sheet.show(supportFragmentManager, "HeritagePassBottomSheetDialog")
    }

    private fun formatMotherOptionLabel(candidate: Person, selectedFather: Person?, allMembers: List<Person>): String {
        if (selectedFather == null) return ""
        val relCheck = FamilyLinkValidator.validateCoParents(selectedFather, candidate, allMembers, skipDeepTraces = true)
        val relatedSuffix = if (!relCheck.isValid && FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(relCheck)) {
            if (FamilyLinkValidator.areCoParentsBloodRelated(selectedFather, candidate, allMembers)) {
                "⚠ Legally Unacceptable · Pedigree Collapse"
            } else {
                "⚠ Legally Unacceptable"
            }
        } else ""
        return when {
            FamilyLinkValidator.isSameId(candidate.id, selectedFather.spouseId) -> "Spouse of ${selectedFather.firstName}"
            selectedFather.formerSpouseIds.any { FamilyLinkValidator.isSameId(candidate.id, it) } ||
                FamilyLinkValidator.findLinkedSpouses(selectedFather, allMembers).any { FamilyLinkValidator.isSameId(candidate.id, it.id) } ->
                "Prior Spouse of ${selectedFather.firstName}"
            else -> relatedSuffix
        }
    }

    private fun formatFatherOptionLabel(candidate: Person, selectedMother: Person?, allMembers: List<Person>): String {
        if (selectedMother == null) return ""
        val relCheck = FamilyLinkValidator.validateCoParents(candidate, selectedMother, allMembers, skipDeepTraces = true)
        val relatedSuffix = if (!relCheck.isValid && FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(relCheck)) {
            if (FamilyLinkValidator.areCoParentsBloodRelated(candidate, selectedMother, allMembers)) {
                "⚠ Legally Unacceptable · Pedigree Collapse"
            } else {
                "⚠ Legally Unacceptable"
            }
        } else ""
        return when {
            FamilyLinkValidator.isSameId(candidate.id, selectedMother.spouseId) -> "Spouse of ${selectedMother.firstName}"
            selectedMother.formerSpouseIds.any { FamilyLinkValidator.isSameId(candidate.id, it) } ||
                FamilyLinkValidator.findLinkedSpouses(selectedMother, allMembers).any { FamilyLinkValidator.isSameId(candidate.id, it.id) } ->
                "Prior Spouse of ${selectedMother.firstName}"
            else -> relatedSuffix
        }
    }

    private fun showChildrenSelectionDialog() {
        val draftParent = buildDraftPerson()
        val effectiveMembers = getEffectiveTreeMembers()
        val pickerScope = if (currentParentFormUiPlan().mode ==
            AddChildBiologicalParentDialogHelper.ParentFormVisibilityMode.STRICT_BIOLOGICAL
        ) {
            ChildLinkingEligibilityEngine.PickerScope.BIOLOGICAL_ONLY
        } else {
            ChildLinkingEligibilityEngine.PickerScope.GENERAL_MIXED
        }
        val sheet = ChildPickerBottomSheet.newInstance(
            parentPerson = draftParent,
            allMembers = effectiveMembers,
            initialSelections = selectedChildLinks,
            alreadyLinkedIds = emptySet(),
            isManageMode = false,
            pickerScope = pickerScope
        )
        sheet.onCreateNewChildRequested = null
        sheet.onSelectionConfirmed = { selections ->
            selectedChildLinks.clear()
            selectedChildLinks.addAll(selections)
            syncSelectedChildrenFromLinks()
            updateSelectedChildrenText()
            updatePassportPreview()
            runLiveValidation()
        }
        sheet.show(supportFragmentManager, ChildPickerBottomSheet.TAG)
    }

    private data class CandidateChildCheckResult(val isValid: Boolean, val errorTitle: String = "", val errorMessage: String = "")

    private fun validateCandidateAsChild(
        parent: Person,
        child: Person,
        allPersons: List<Person>,
        relationshipType: String = "Biological"
    ): CandidateChildCheckResult {
        val childName = child.standardDisplayName
        val existingParents = FamilyLinkValidator.getExistingParentsInfo(child, allPersons)
        val isAdoptive = relationshipType.equals("Adoptive", ignoreCase = true)
        val isFather = parent.gender.equals("male", ignoreCase = true)
        if (!isAdoptive) {
            if (existingParents.hasTwoParents) {
                return CandidateChildCheckResult(
                    false,
                    "Cannot Add Child: Already Has Two Parents",
                    "$childName already has parents defined (${existingParents.fatherName} and ${existingParents.motherName})."
                )
            }
            if (isFather && existingParents.father != null) {
                return CandidateChildCheckResult(false, "Cannot Add Child: Father Already Defined", "$childName already has a father (${existingParents.fatherName}).")
            }
            if (!isFather && existingParents.mother != null) {
                return CandidateChildCheckResult(false, "Cannot Add Child: Mother Already Defined", "$childName already has a mother (${existingParents.motherName}).")
            }
        }
        val otherParent = if (isFather) existingParents.mother else existingParents.father
        val coCheck = if (otherParent != null) {
            FamilyLinkValidator.validateCoParents(
                if (isFather) parent else otherParent,
                if (isFather) otherParent else parent,
                allPersons
            )
        } else null
        val isConsangOverride = coCheck != null &&
            !coCheck.isValid &&
            FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck)
        val role = if (isFather) "father" else "mother"
        val pcCheck = FamilyLinkValidator.validateParentChild(
            parent = parent,
            child = if (isFather) child.copy(fatherRelationshipType = relationshipType) else child.copy(motherRelationshipType = relationshipType),
            role = role,
            allPersons = allPersons,
            checkCoParents = !isConsangOverride && !child.isVerifiedConsanguineousBirth,
            incomingRelationshipType = relationshipType,
            allowConsanguineousParentageReview = isConsangOverride || child.isVerifiedConsanguineousBirth
        )
        if (!pcCheck.isValid) {
            val err = pcCheck.errors.first()
            return CandidateChildCheckResult(false, err.title, err.message)
        }
        if (coCheck != null && !coCheck.isValid && !isConsangOverride && !child.isVerifiedConsanguineousBirth) {
            val err = coCheck.errors.first()
            return CandidateChildCheckResult(false, err.title, err.message)
        }
        return CandidateChildCheckResult(true)
    }

    private fun updateSelectedChildrenText() {
        if (selectedChildren.isEmpty()) {
            tvSelectedChildren.text = "None linked (Optional)"
            tvSelectedChildren.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        } else {
            tvSelectedChildren.text = selectedChildren.joinToString(", ") { child ->
                val rel = selectedChildLinks.find { FamilyLinkValidator.isSameId(it.child.id, child.id) }?.relationshipType
                if (rel.equals("Adoptive", true)) "${child.standardDisplayName} (Adoptive)" else child.standardDisplayName
            }
            tvSelectedChildren.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }
    }

    private fun validatePerson(person: Person): ValidationSummary {
        val errors = mutableListOf<ValidationIssue>()
        val warnings = mutableListOf<ValidationIssue>()
        val father = allMembers.firstOrNull { it.id == person.fatherId }
        val mother = allMembers.firstOrNull { it.id == person.motherId }
        val spouse = allMembers.firstOrNull { it.id == person.spouseId }

        if (father != null) {
            if (wouldCreateCycle(person.id, father.id)) {
                errors.add(ValidationIssue("fatherId", "This father assignment would create a circular ancestry loop."))
            }
            val pc = validateParentChild(father, person, "father")
            errors.addAll(pc.errors); warnings.addAll(pc.warnings)
        }
        if (mother != null) {
            if (wouldCreateCycle(person.id, mother.id)) {
                errors.add(ValidationIssue("motherId", "This mother assignment would create a circular ancestry loop."))
            }
            val pc = validateParentChild(mother, person, "mother")
            errors.addAll(pc.errors); warnings.addAll(pc.warnings)
        }
        if (spouse != null) {
            if (isAncestorOf(spouse.id, person.id) || isAncestorOf(person.id, spouse.id)) {
                errors.add(ValidationIssue("spouseId", "A person cannot be assigned as spouse to their ancestor or descendant."))
            }
            if (person.birthDate.isNotBlank() && spouse.birthDate.isNotBlank()) {
                val gap = kotlin.math.abs(yearDiff(person.birthDate, spouse.birthDate))
                if (gap > 40) warnings.add(ValidationIssue("spouseId", "Large age gap detected between spouses."))
            }
        }
        if (person.maritalStatus.equals("Single", ignoreCase = true) && !person.spouseId.isNullOrEmpty()) {
            warnings.add(ValidationIssue("maritalStatus", "This member is marked Single but has a spouse selected."))
        }
        if (person.maritalStatus.equals("Married", ignoreCase = true) && person.spouseId.isNullOrEmpty()) {
            warnings.add(ValidationIssue("maritalStatus", "This member is marked Married but no spouse is selected."))
        }
        return ValidationSummary(errors, warnings)
    }

    private fun validateParentChild(parent: Person, child: Person, parentLabel: String): ValidationSummary {
        val errors = mutableListOf<ValidationIssue>()
        val warnings = mutableListOf<ValidationIssue>()
        if (parent.birthDate.isBlank() || child.birthDate.isBlank()) return ValidationSummary(errors, warnings)
        val cmp = FamilyLinkValidator.compareDatesChronologically(parent.birthDate, child.birthDate)
        if (cmp != null && cmp >= 0) {
            errors.add(ValidationIssue(parentLabel, "The $parentLabel must be older than the child."))
            return ValidationSummary(errors, warnings)
        }
        val ageAtBirth = yearDiff(parent.birthDate, child.birthDate)
        val isAdoptive = (parentLabel.equals("father", true) && child.fatherRelationshipType.equals("Adoptive", true)) ||
            (parentLabel.equals("mother", true) && child.motherRelationshipType.equals("Adoptive", true))
        if (!isAdoptive) {
            if (ageAtBirth < 12) {
                errors.add(ValidationIssue(parentLabel, "The $parentLabel would be only $ageAtBirth years old at the child's birth."))
            } else if (ageAtBirth < 16) {
                warnings.add(ValidationIssue(parentLabel, "The $parentLabel would be only $ageAtBirth years old at the child's birth."))
            }
            if (parent.gender.equals("Female", true) && ageAtBirth > 55) {
                warnings.add(ValidationIssue(parentLabel, "The mother would be $ageAtBirth years old at childbirth."))
            }
            if (parent.gender.equals("Male", true) && ageAtBirth > 80) {
                warnings.add(ValidationIssue(parentLabel, "The father would be $ageAtBirth years old at childbirth."))
            }
        }
        return ValidationSummary(errors, warnings)
    }

    private fun wouldCreateCycle(childId: String, proposedParentId: String): Boolean =
        childId.isNotBlank() && proposedParentId.isNotBlank() && isAncestorOf(childId, proposedParentId)

    private fun isAncestorOf(ancestorId: String, personId: String): Boolean {
        if (ancestorId.isBlank() || personId.isBlank()) return false
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<String>().apply { add(personId) }
        while (queue.isNotEmpty()) {
            val curId = queue.removeFirst()
            if (!visited.add(curId)) continue
            val current = allMembers.firstOrNull { it.id == curId } ?: continue
            listOfNotNull(current.fatherId, current.motherId).forEach { pid ->
                if (pid == ancestorId) return true
                queue.add(pid)
            }
        }
        return false
    }

    private fun yearDiff(earlierDate: String, laterDate: String): Int =
        FamilyLinkValidator.yearsBetweenDates(earlierDate, laterDate) ?: 25

    private fun showDuplicateCompareDialog(newPerson: Person, existing: Person, onConfirmAddAnyway: (() -> Unit)? = null) {
        firestoreHelper.addNotification(
            NotificationHelper.createDuplicateAlertNotification(
                treeId = treeId,
                userId = authHelper.getCurrentUserId().orEmpty(),
                memberName = newPerson.standardDisplayName,
                existingId = existing.id
            )
        )
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_duplicate_compare, null)
        val dialog = KinTraceModalDialog.Builder(this).setView(dialogView).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        dialogView.findViewById<TextView>(R.id.tvNewName).text = newPerson.standardDisplayName
        dialogView.findViewById<TextView>(R.id.tvNewGenderCivil).text = "${newPerson.gender} · ${newPerson.maritalStatus}"
        dialogView.findViewById<TextView>(R.id.tvNewBirthDate).text = newPerson.birthDate.ifBlank { "Not specified" }
        val newParents = listOfNotNull(
            allMembers.find { it.id == newPerson.fatherId }?.standardDisplayName,
            allMembers.find { it.id == newPerson.motherId }?.standardDisplayName
        ).joinToString(", ").ifEmpty { "None" }
        dialogView.findViewById<TextView>(R.id.tvNewParents).text = newParents
        dialogView.findViewById<TextView>(R.id.tvNewSpouse).text =
            allMembers.find { it.id == newPerson.spouseId }?.standardDisplayName ?: "None"

        dialogView.findViewById<TextView>(R.id.tvExistingName).text = existing.standardDisplayName
        dialogView.findViewById<TextView>(R.id.tvExistingGenderCivil).text = "${existing.gender} · ${existing.maritalStatus}"
        dialogView.findViewById<TextView>(R.id.tvExistingBirthDate).text = existing.birthDate.ifBlank { "Not specified" }
        val exParents = listOfNotNull(
            allMembers.find { it.id == existing.fatherId }?.standardDisplayName,
            allMembers.find { it.id == existing.motherId }?.standardDisplayName
        ).joinToString(", ").ifEmpty { "None" }
        dialogView.findViewById<TextView>(R.id.tvExistingParents).text = exParents
        dialogView.findViewById<TextView>(R.id.tvExistingSpouse).text =
            allMembers.find { it.id == existing.spouseId }?.standardDisplayName ?: "None"

        dialogView.findViewById<Button>(R.id.btnUseExisting).setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(this, MemberDetailActivity::class.java).apply {
                putExtra("personId", existing.id)
                putExtra("TREE_ID", treeId)
                putExtra("treeId", treeId)
            })
        }
        dialogView.findViewById<Button>(R.id.btnAddAnyway).setOnClickListener {
            dialog.dismiss()
            onConfirmAddAnyway?.invoke() ?: startSaveProcess(newPerson)
        }
        dialogView.findViewById<TextView>(R.id.btnCancelCompare).setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    private fun showMessage(title: String, message: String, onDismiss: (() -> Unit)? = null) {
        KinTraceModalDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK") { d, _ ->
                d.dismiss()
                onDismiss?.invoke()
            }
            .show()
    }
}

private data class ValidationIssue(val field: String, val message: String)

private data class ValidationSummary(
    val errors: List<ValidationIssue> = emptyList(),
    val warnings: List<ValidationIssue> = emptyList()
) {
    val isValid: Boolean get() = errors.isEmpty()
    val hasWarnings: Boolean get() = warnings.isNotEmpty()
}
