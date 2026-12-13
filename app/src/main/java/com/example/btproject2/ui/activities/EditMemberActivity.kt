package com.example.btproject2.ui.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R
import com.example.btproject2.engine.BloodlineTracer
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
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import com.example.btproject2.service.FamilyRelationshipService
import com.example.btproject2.ui.dialogs.ActionRestrictedDialog
import com.example.btproject2.ui.dialogs.ChildPickerBottomSheet
import com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet
import com.example.btproject2.ui.dialogs.LinkIntegrityShieldDialogs
import com.example.btproject2.ui.dialogs.MemberPickerBottomSheet
import com.example.btproject2.ui.views.BranchWaxSealOverlayView
import com.example.btproject2.ui.views.GrowingBranchStepperView
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.LiveGuardMotionHelper
import com.example.btproject2.utils.MemberFormGuardBinder
import com.example.btproject2.utils.MemberFormUiHelper
import com.example.btproject2.utils.NotificationHelper
import com.example.btproject2.utils.PhilippineNameRules
import com.example.btproject2.utils.SpouseValidationMessageHelper
import com.example.btproject2.utils.TreePreferences

class EditMemberActivity : AppCompatActivity() {

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()
    private val familyRelationshipService = FamilyRelationshipService()

    private var personId: String = ""
    private var currentPerson: Person? = null
    private var allMembers: List<Person> = emptyList()

    private var maleMembers: List<Person> = emptyList()
    private var femaleMembers: List<Person> = emptyList()
    private var eligibleSpouses: List<Person> = emptyList()

    private var selectedFather: Person? = null
    private var selectedMother: Person? = null
    private var selectedAdoptiveFather: Person? = null
    private var selectedAdoptiveMother: Person? = null
    private var lockingAdoptedChildren: List<Person> = emptyList()
    private var selectedSpouse: Person? = null
    private var fatherRelationshipType: String = "Biological"
    private var motherRelationshipType: String = "Biological"
    private var selectedGender: String = "Male"
    private var selectedCivilStatus: String = "Single"
    private var selectedSurnameStyle: PhilippineNameRules.SurnameStyle = PhilippineNameRules.SurnameStyle.CUSTOM

    private var selectedBirthDate = ""
    private var selectedDeathDate = ""
    private var selectedMarriageDate = ""
    private var isSaving = false
    private var isViewer = true
    private var isProgrammaticNameUpdate = false
    private var isProgrammaticSuffixUpdate = false
    private var isLawBasisExpanded = false
    private var currentTreeName = "Family Tree"
    private var currentFamilyTree: com.example.btproject2.models.FamilyTree? = null

    // 3-Step Heritage Folio Navigation & Children Management
    private var currentStepIndex: Int = 0
    private lateinit var tvEditSubtitleHeader: TextView
    private lateinit var tvStepIndicator: TextView
    private lateinit var branchStepper: GrowingBranchStepperView
    private lateinit var paneStepIdentity: ScrollView
    private lateinit var paneStepLinks: ScrollView
    private lateinit var paneStepTimeline: ScrollView
    private lateinit var btnStepPrev: TextView
    private lateinit var btnStepNext: TextView
    private lateinit var btnEditSelectChildren: View
    private lateinit var tvEditSelectedChildren: TextView
    private var initialChildLinksById: Map<String, ChildLinkingEligibilityEngine.ChildLinkSelection> = emptyMap()
    private val selectedChildLinks = mutableListOf<ChildLinkingEligibilityEngine.ChildLinkSelection>()

    // Passport Hero & Form Views
    private lateinit var tvPassportInitials: TextView
    private lateinit var ivPassportAvatar: ImageView
    private lateinit var tvPassportFullName: TextView
    private lateinit var tvPassportMeta: TextView
    private lateinit var tvPassportLineagePill: TextView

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
    private var rowAdoptiveFatherSelector: View? = null
    private var tvAdoptiveFatherSelected: TextView? = null
    private var rowAdoptiveMotherSelector: View? = null
    private var tvAdoptiveMotherSelected: TextView? = null
    private var tvParentSlotCounter: TextView? = null
    private var isAdoptiveDrawerExpanded: Boolean = false
    private var editChildModeExtra: String? = null
    private var layoutGenderLockBanner: View? = null
    private var tvGenderLockMessage: TextView? = null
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
    private lateinit var layoutEditMarriageHistory: View
    private lateinit var layoutEditMarriageHistoryItems: LinearLayout
    private lateinit var btnToggleLawBasis: TextView
    private lateinit var tvLawBasisBody: TextView

    private lateinit var etBiography: EditText
    private lateinit var btnSave: Button
    private lateinit var branchWaxSealOverlay: BranchWaxSealOverlayView
    private lateinit var guardBinder: MemberFormGuardBinder
    private lateinit var birthOrderBinder: com.example.btproject2.utils.BirthOrderFormBinder
    private lateinit var psaFormBinder: com.example.btproject2.utils.PsaFormSectionBinder
    private val psaScanner by lazy { com.example.btproject2.ui.dialogs.PsaBirthCertScannerController(this) }
    private val newlyAttachedPsaDocs = mutableListOf<com.example.btproject2.models.AttachedDocument>()
    private val touchedFields = mutableSetOf<String>()
    private var latestValidationSummary = MemberFormValidationSummary(emptyMap())
    private var wasStepNextBlocked = false
    private var wasSaveCtaBlocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_edit_member)

        personId = intent.getStringExtra("personId") ?: intent.getStringExtra("PERSON_ID") ?: run {
            KinTraceAlert.warning(this, "Selection Notice", "No member selected")
            finish()
            return
        }
        editChildModeExtra = intent.getStringExtra(
            com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.EXTRA_CHILD_MODE
        )

        if (intent.getBooleanExtra("isViewer", false)) {
            isViewer = true
            interceptViewerAccess()
            return
        }

        checkViewerPermissions()
        bindViews()
        setupListeners()
        goToStep(0, animate = false)
        loadMemberData()
    }

    private fun bindViews() {
        tvEditSubtitleHeader = findViewById(R.id.tvEditSubtitleHeader)
        tvStepIndicator = findViewById(R.id.tvStepIndicator)
        branchStepper = findViewById(R.id.branchStepper)
        paneStepIdentity = findViewById(R.id.paneStepIdentity)
        paneStepLinks = findViewById(R.id.paneStepLinks)
        paneStepTimeline = findViewById(R.id.paneStepTimeline)
        btnStepPrev = findViewById(R.id.btnStepPrev)
        btnStepNext = findViewById(R.id.btnStepNext)
        btnEditSelectChildren = findViewById(R.id.btnEditSelectChildren)
        tvEditSelectedChildren = findViewById(R.id.tvEditSelectedChildren)

        tvPassportInitials = findViewById(R.id.tvPassportInitials)
        ivPassportAvatar = findViewById(R.id.ivPassportAvatar)
        tvPassportFullName = findViewById(R.id.tvPassportFullName)
        tvPassportMeta = findViewById(R.id.tvPassportMeta)
        tvPassportLineagePill = findViewById(R.id.tvPassportLineagePill)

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
        rowAdoptiveFatherSelector = findViewById(R.id.rowAdoptiveFatherSelector)
        tvAdoptiveFatherSelected = findViewById(R.id.tvAdoptiveFatherSelected)
        rowAdoptiveMotherSelector = findViewById(R.id.rowAdoptiveMotherSelector)
        tvAdoptiveMotherSelected = findViewById(R.id.tvAdoptiveMotherSelected)
        tvParentSlotCounter = findViewById(R.id.tvParentSlotCounter)
        layoutGenderLockBanner = findViewById(R.id.layoutGenderLockBanner)
        tvGenderLockMessage = findViewById(R.id.tvGenderLockMessage)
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
        layoutEditMarriageHistory = findViewById(R.id.layoutEditMarriageHistory)
        layoutEditMarriageHistoryItems = findViewById(R.id.layoutEditMarriageHistoryItems)
        btnToggleLawBasis = findViewById(R.id.btnToggleLawBasis)
        tvLawBasisBody = findViewById(R.id.tvLawBasisBody)
        tvLawBasisBody.text = MemberFormUiHelper.buildPhilippineLawBasisSummary()

        etBiography = findViewById(R.id.etBiography)
        btnSave = findViewById(R.id.btnSaveMember)
        branchWaxSealOverlay = findViewById(R.id.branchWaxSealOverlay)
        guardBinder = MemberFormGuardBinder(this)
        birthOrderBinder = com.example.btproject2.utils.BirthOrderFormBinder(this)
        psaScanner.hashCode()
        psaFormBinder = com.example.btproject2.utils.PsaFormSectionBinder(this) {
            openPsaBirthCertHelper()
        }
        findViewById<View>(R.id.btnAttachDocument)?.setOnClickListener {
            openPsaBirthCertHelper()
        }
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnQuickAssistEditMember)?.setOnClickListener {
            KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.EDIT_MEMBER
            )
        }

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
            if (!isProgrammaticSuffixUpdate) updateSuffixChipUi()
            updatePassportPreview()
            runLiveValidation()
        }

        chipStyleStandardPh.setOnClickListener { applySurnameStyle(PhilippineNameRules.SurnameStyle.STANDARD_PH) }
        chipStyleFatherOnly.setOnClickListener { applySurnameStyle(PhilippineNameRules.SurnameStyle.FATHER_ONLY) }
        chipStyleMotherOnly.setOnClickListener { applySurnameStyle(PhilippineNameRules.SurnameStyle.MOTHER_ONLY) }
        chipStyleCustom.setOnClickListener { applySurnameStyle(PhilippineNameRules.SurnameStyle.CUSTOM) }

        listOf(
            chipSuffixNone to "",
            chipSuffixJr to "Jr.",
            chipSuffixSr to "Sr.",
            chipSuffixII to "II",
            chipSuffixIII to "III",
            chipSuffixIV to "IV"
        ).forEach { (chip, valStr) ->
            chip.setOnClickListener {
                isProgrammaticSuffixUpdate = true
                etSuffix.setText(valStr)
                isProgrammaticSuffixUpdate = false
                updateSuffixChipUi()
                updatePassportPreview()
                runLiveValidation()
            }
        }

        rowFatherSelector.setOnClickListener { openFatherPicker() }
        rowMotherSelector.setOnClickListener { openMotherPicker() }
        btnToggleAdoptiveParents?.setOnClickListener {
            isAdoptiveDrawerExpanded = !isAdoptiveDrawerExpanded
            updateAdoptiveDrawerVisibilityUi()
        }
        rowAdoptiveFatherSelector?.setOnClickListener { openAdoptiveParentPicker(isMother = false) }
        rowAdoptiveMotherSelector?.setOnClickListener { openAdoptiveParentPicker(isMother = true) }
        rowSpouseSelector.setOnClickListener { openSpousePicker() }
        btnEditSelectChildren.setOnClickListener { openChildrenPicker() }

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

        pillFatherRelType.setOnClickListener {
            val orig = currentPerson
            val isLegacyLocked = orig != null && orig.fatherId == selectedFather?.id &&
                orig.fatherRelationshipType.equals("Step", true)
            if (isLegacyLocked) return@setOnClickListener
            if (!fatherRelationshipType.equals("Adoptive", true)) {
                openFatherPicker()
                return@setOnClickListener
            }
            fatherRelationshipType = "Biological"
            updateParentSelectorTextUi()
            updateSmartCoParentBannerUI()
            runLiveValidation()
        }
        pillMotherRelType.setOnClickListener {
            val orig = currentPerson
            val isLegacyLocked = orig != null && orig.motherId == selectedMother?.id &&
                orig.motherRelationshipType.equals("Step", true)
            if (isLegacyLocked) return@setOnClickListener
            if (!motherRelationshipType.equals("Adoptive", true)) {
                openMotherPicker()
                return@setOnClickListener
            }
            motherRelationshipType = "Biological"
            updateParentSelectorTextUi()
            updateSmartCoParentBannerUI()
            runLiveValidation()
        }

        btnGenderMale.setOnClickListener {
            if (lockingAdoptedChildren.isNotEmpty() && !selectedGender.equals("Male", ignoreCase = true)) {
                KinTraceAlert.warning(this, "Gender Locked", "Unlink legal adoptive child records before switching gender.")
                return@setOnClickListener
            }
            selectedGender = "Male"
            updateGenderUi()
            refreshCandidateLists()
            updatePassportPreview()
            runLiveValidation()
        }
        btnGenderFemale.setOnClickListener {
            if (lockingAdoptedChildren.isNotEmpty() && !selectedGender.equals("Female", ignoreCase = true)) {
                KinTraceAlert.warning(this, "Gender Locked", "Unlink legal adoptive child records before switching gender.")
                return@setOnClickListener
            }
            selectedGender = "Female"
            updateGenderUi()
            refreshCandidateLists()
            updatePassportPreview()
            runLiveValidation()
        }

        etBirthDate.setOnClickListener {
            MemberFormUiHelper.showDateOrYearPickerDialog(this, "Birthdate", selectedBirthDate, maxToday = true) { raw, disp ->
                selectedBirthDate = raw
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
                updateParentSelectorTextUi()
                updatePassportPreview()
                runLiveValidation()
            }
        }

        btnToggleLawBasis.setOnClickListener {
            isLawBasisExpanded = !isLawBasisExpanded
            tvLawBasisBody.visibility = if (isLawBasisExpanded) View.VISIBLE else View.GONE
            btnToggleLawBasis.text = if (isLawBasisExpanded) "Philippine Law Basis (Hide Guide)" else "Philippine Law Basis (Show Guide)"
        }

        btnSave.setOnClickListener { onSaveClicked() }
    }

    private fun loadMemberData() {
        val preferredTreeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)

        val processMembers: (List<Person>) -> Unit = { rawMembers ->
            val sanitized = FirestoreHelper.sanitizeTreeRecords(rawMembers)
            val target = sanitized.find { FamilyLinkValidator.isSameId(it.id, personId) }
                ?: FirestoreHelper.getCachedPersons(preferredTreeId.ifBlank { null })?.find { FamilyLinkValidator.isSameId(it.id, personId) }
            if (target == null) {
                KinTraceAlert.warning(this, "Not Found", "Member not found")
                finish()
            } else {
                val effectiveTreeId = target.treeId.ifBlank { preferredTreeId }
                allMembers = if (effectiveTreeId.isNotBlank()) {
                    if (effectiveTreeId == "default_tree") sanitized.filter { it.treeId.isBlank() || it.treeId == "default_tree" }
                    else sanitized.filter { it.treeId == effectiveTreeId }
                } else sanitized

                val resolvedSpouseId = target.spouseId?.ifEmpty { null }
                    ?: allMembers.find { FamilyLinkValidator.isSameId(it.spouseId, target.id) }?.id
                val effectiveTarget = if (resolvedSpouseId != null && target.spouseId.isNullOrEmpty()) {
                    val preserved = setOf("separated", "widowed", "annulled", "divorced")
                    val targetStatus = if (target.maritalStatus.trim().lowercase() in preserved) target.maritalStatus else "Married"
                    target.copy(spouseId = resolvedSpouseId, maritalStatus = targetStatus)
                } else target

                currentPerson = effectiveTarget
                populateFields(effectiveTarget)
                refreshCandidateLists()
                updateParentSelectorTextUi()
                updateSmartCoParentBannerUI()
                updateSurnamePreferenceUi()
                updatePassportPreview()
                renderMarriageHistory(effectiveTarget)
                runLiveValidation()
            }
        }

        if (preferredTreeId.isNotBlank()) {
            firestoreHelper.getPersonsByTree(
                treeId = preferredTreeId,
                onSuccess = { members ->
                    if (members.any { FamilyLinkValidator.isSameId(it.id, personId) }) {
                        processMembers(members)
                    } else {
                        firestoreHelper.getAllPersons(processMembers) {
                            KinTraceAlert.warning(this, "Load Error", "Failed to load member data")
                            finish()
                        }
                    }
                },
                onFailure = {
                    firestoreHelper.getAllPersons(processMembers) {
                        KinTraceAlert.warning(this, "Load Error", "Failed to load member data")
                        finish()
                    }
                }
            )
        } else {
            firestoreHelper.getAllPersons(processMembers) {
                KinTraceAlert.warning(this, "Load Error", "Failed to load member data")
                finish()
            }
        }
    }

    private fun populateFields(p: Person) {
        selectedSurnameStyle = PhilippineNameRules.SurnameStyle.CUSTOM
        isProgrammaticNameUpdate = true
        etFirstName.setText(p.firstName)
        etMiddleName.setText(p.middleName)
        etLastName.setText(p.lastName)
        etMaidenName.setText(p.maidenName)
        isProgrammaticNameUpdate = false

        isProgrammaticSuffixUpdate = true
        etSuffix.setText(p.suffix)
        isProgrammaticSuffixUpdate = false
        updateSuffixChipUi()

        if (p.photoBase64.isNotBlank()) {
            val bmp = DocumentHelper.getCachedCircularAvatar(p.photoBase64, 54)
            if (bmp != null) {
                ivPassportAvatar.setImageBitmap(bmp)
                ivPassportAvatar.visibility = View.VISIBLE
                tvPassportInitials.visibility = View.GONE
            }
        }

        selectedGender = if (p.gender.equals("Female", ignoreCase = true)) "Female" else "Male"
        updateGenderUi()

        val supportedStatuses = listOf("Single", "Married", "Widowed", "Separated", "Annulled", "Divorced")
        selectedCivilStatus = supportedStatuses.firstOrNull { it.equals(p.maritalStatus, ignoreCase = true) } ?: "Single"

        switchIsLiving.isChecked = p.isLiving
        if (p.isLiving) {
            tvVitalStatusDesc.text = "Person is currently living"
            layoutDeathDetails.visibility = View.GONE
        } else {
            tvVitalStatusDesc.text = "Person is deceased"
            layoutDeathDetails.visibility = View.VISIBLE
        }

        selectedBirthDate = p.birthDate
        etBirthDate.setText(MemberFormUiHelper.formatDisplayDate(p.birthDate))
        etBirthPlace.setText(p.birthPlace)
        if (::birthOrderBinder.isInitialized) {
            birthOrderBinder.populateFromPerson(p)
        }
        if (::psaFormBinder.isInitialized) {
            psaFormBinder.populateFromPerson(p)
        }

        selectedDeathDate = p.deathDate
        etDeathDate.setText(MemberFormUiHelper.formatDisplayDate(p.deathDate))
        etDeathPlace.setText(p.deathPlace)

        selectedMarriageDate = p.marriageDate
        etMarriageDate.setText(MemberFormUiHelper.formatDisplayDate(p.marriageDate))

        selectedFather = allMembers.find { FamilyLinkValidator.isSameId(it.id, p.fatherId) }
        fatherRelationshipType = p.fatherRelationshipType.ifBlank { "Biological" }
        selectedMother = allMembers.find { FamilyLinkValidator.isSameId(it.id, p.motherId) }
        motherRelationshipType = p.motherRelationshipType.ifBlank { "Biological" }
        selectedAdoptiveFather = allMembers.find { FamilyLinkValidator.isSameId(it.id, p.adoptiveFatherId) }
        selectedAdoptiveMother = allMembers.find { FamilyLinkValidator.isSameId(it.id, p.adoptiveMotherId) }
        isAdoptiveDrawerExpanded = selectedAdoptiveFather != null || selectedAdoptiveMother != null
        updateAdoptiveDrawerVisibilityUi()
        selectedSpouse = allMembers.find { FamilyLinkValidator.isSameId(it.id, p.spouseId) }
        if (selectedSpouse == null && selectedCivilStatus.equals("Single", ignoreCase = true) && p.formerSpouseIds.isEmpty()) {
            selectedMarriageDate = ""
            etMarriageDate.setText("")
        }
        lockingAdoptedChildren = FamilyLinkValidator.findAdoptiveChildrenLockingGender(p.id, allMembers).map { it.first }
        updateGenderUi()

        val linkedChildren = allMembers.filter { child -> child.hasAnyParent(p.id) }
        val initMap = linkedChildren.associate { child ->
            val relType = if (child.hasAdoptiveParent(p.id)) "Adoptive" else "Biological"
            child.id to ChildLinkingEligibilityEngine.ChildLinkSelection(
                child = child,
                relationshipType = relType
            )
        }
        initialChildLinksById = initMap
        selectedChildLinks.clear()
        selectedChildLinks.addAll(initMap.values)
        updateSelectedChildrenText()

        etBiography.setText(p.biography)
        updateCivilStatusUi()
        renderMasterClanKeystoneBadges()
    }

    private fun renderMasterClanKeystoneBadges() {
        val tree = currentFamilyTree ?: return
        val person = currentPerson ?: return
        if (!tree.isMergedClan() || allMembers.isEmpty()) return
        val info = com.example.btproject2.engine.MasterClanBridgeGuard.getKeystoneBadgeInfoForMember(
            tree = tree,
            members = allMembers,
            personId = person.id
        )
        val dp = resources.displayMetrics.density
        fun attachOrRemoveBadge(anchorRow: View?, show: Boolean, label: String = "★ Original Clan Union") {
            val parent = anchorRow?.parent as? android.view.ViewGroup ?: return
            val existingTag = "${com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.KEYSTONE_BADGE_TAG}_${anchorRow.id}"
            val existing = parent.findViewWithTag<View>(existingTag)
            if (!show) {
                if (existing != null) parent.removeView(existing)
                return
            }
            if (existing != null) return
            val idx = parent.indexOfChild(anchorRow)
            val badge = com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.createKeystoneBadge(this, label).apply {
                tag = existingTag
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (5 * dp).toInt()
                    bottomMargin = (4 * dp).toInt()
                }
            }
            parent.addView(badge, idx + 1)
        }

        attachOrRemoveBadge(rowSpouseSelector, info.bridgedSpouseIds.isNotEmpty(), "★ Original Clan Union · Marriage")
        attachOrRemoveBadge(rowFatherSelector, info.bridgedFatherIds.isNotEmpty(), "★ Original Clan Union · Father")
        attachOrRemoveBadge(rowMotherSelector, info.bridgedMotherIds.isNotEmpty(), "★ Original Clan Union · Mother")
        attachOrRemoveBadge(rowAdoptiveFatherSelector, info.bridgedAdoptiveFatherIds.isNotEmpty(), "★ Original Clan Union · Adoptive Father")
        attachOrRemoveBadge(rowAdoptiveMotherSelector, info.bridgedAdoptiveMotherIds.isNotEmpty(), "★ Original Clan Union · Adoptive Mother")
        attachOrRemoveBadge(btnEditSelectChildren, info.bridgedChildIds.isNotEmpty(), "★ Original Clan Union · Child")
        if (info.isSharedRelativeAnchor) {
            attachOrRemoveBadge(tvPassportLineagePill, true, "★ Original Shared Relative Anchor")
        }
    }

    private fun renderMarriageHistory(p: Person) {
        val spouseIds = (listOfNotNull(p.spouseId?.takeIf { it.isNotBlank() }) +
            p.formerSpouseIds +
            p.marriageRecords.map { it.spouseId })
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }

        if (spouseIds.isEmpty()) {
            layoutEditMarriageHistory.visibility = View.GONE
            return
        }

        layoutEditMarriageHistory.visibility = View.VISIBLE
        layoutEditMarriageHistoryItems.removeAllViews()
        for (sid in spouseIds) {
            val partner = allMembers.find { FamilyLinkValidator.isSameId(it.id, sid) } ?: continue
            val rec = p.marriageRecordFor(sid)
            val isPrimary = FamilyLinkValidator.isSameId(p.spouseId, sid)
            val rawStatus = when {
                rec != null && rec.status.isNotBlank() -> rec.status
                isPrimary && p.maritalStatus.equals("Separated", true) -> "Separated"
                !partner.isLiving || partner.deathDate.isNotBlank() -> "Widowed"
                isPrimary -> "Active"
                p.maritalStatus.equals("Annulled", true) -> "Annulled"
                p.maritalStatus.equals("Divorced", true) -> "Divorced"
                else -> "Former"
            }
            val mDate = rec?.startDate?.takeIf { it.isNotBlank() }
                ?: if (isPrimary) p.marriageDate else ""
            val dateNote = if (mDate.isNotBlank()) " · m. ${MemberFormUiHelper.formatDisplayDate(mDate)}" else ""
            val rowTv = TextView(this).apply {
                text = "${partner.standardDisplayName} · $rawStatus$dateNote"
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@EditMemberActivity, R.color.text_primary))
                setPadding(0, 4, 0, 4)
            }
            layoutEditMarriageHistoryItems.addView(rowTv)
        }
    }

    private fun refreshCandidateLists() {
        val draft = buildCurrentFormDraft().toDraftPerson()
        val fPart = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.FATHER,
            draftPerson = draft,
            allMembers = allMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedFather?.id,
            otherParent = selectedMother,
            preferredOtherParentId = currentPerson?.fatherId,
            allowConsanguineousCoParentsForReview = true
        )
        maleMembers = fPart.eligible.map { it.person }

        val mPart = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = draft,
            allMembers = allMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedMother?.id,
            otherParent = selectedFather,
            preferredOtherParentId = currentPerson?.motherId,
            allowConsanguineousCoParentsForReview = true
        )
        femaleMembers = mPart.eligible.map { it.person }

        eligibleSpouses = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.SPOUSE,
            draftPerson = draft,
            allMembers = allMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedSpouse?.id
        ).eligible.map { it.person }
    }

    private fun openFatherPicker() {
        refreshCandidateLists()
        val draft = buildCurrentFormDraft().toDraftPerson()
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.FATHER,
            draftPerson = draft,
            allMembers = allMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedFather?.id,
            otherParent = selectedMother,
            preferredOtherParentId = currentPerson?.fatherId,
            allowConsanguineousCoParentsForReview = true
        )
        val subs = maleMembers.associate { it.id to formatFatherOptionLabel(it, selectedMother, allMembers) }
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = MemberPickerBottomSheet.RoleKind.FATHER,
            treeId = currentPerson?.treeId.orEmpty().ifBlank { TreePreferences.getActiveTreeId(this) },
            selectedPersonId = selectedFather?.id,
            defaultLastName = etLastName.text?.toString()?.trim().orEmpty(),
            startInQuickCreate = MemberPickerBottomSheet.isDraftPersonId(selectedFather?.id)
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = allMembers
        sheet.draftSubjectPerson = buildDraftEditedPerson()
        sheet.deferPersistence = true
        sheet.initialDraftPerson = selectedFather?.takeIf { MemberPickerBottomSheet.isDraftPersonId(it.id) }
        sheet.candidates = maleMembers
        sheet.optionSubtitles = subs
        sheet.skipButtonLabel = if (selectedFather != null) "Clear Father" else "Skip / Add Later"
        sheet.onMemberPicked = { picked -> onFatherPicked(picked) }
        sheet.onQuickCreated = { created ->
            allMembers = (allMembers.filterNot { it.id == created.id } + created).distinctBy { it.id.trim().lowercase() }
            refreshCandidateLists()
            onFatherPicked(created)
        }
        sheet.show(supportFragmentManager, MemberPickerBottomSheet.TAG)
    }

    private fun openAdoptiveParentPicker(isMother: Boolean) {
        refreshCandidateLists()
        val effectiveMembers = allMembers
        val draft = buildDraftEditedPerson()
        val role = if (isMother) LinkRole.ADOPTIVE_MOTHER else LinkRole.ADOPTIVE_FATHER
        val currentSel = if (isMother) selectedAdoptiveMother else selectedAdoptiveFather
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = role,
            draftPerson = draft,
            allMembers = effectiveMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = currentSel?.id,
            otherParent = if (isMother) selectedAdoptiveFather else selectedAdoptiveMother
        )
        val candidates = partition.eligible.map { it.person }
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = if (isMother) MemberPickerBottomSheet.RoleKind.ADOPTIVE_MOTHER else MemberPickerBottomSheet.RoleKind.ADOPTIVE_FATHER,
            treeId = draft.treeId,
            selectedPersonId = currentSel?.id,
            startInQuickCreate = MemberPickerBottomSheet.isDraftPersonId(currentSel?.id)
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = effectiveMembers
        sheet.draftSubjectPerson = draft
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
                        .findMandatoryJointSpouse(chosen, draft, effectiveMembers)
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
                    updateAdoptiveDrawerVisibilityUi()
                    updateParentSelectorTextUi()
                    runLiveValidation()
                }
            } else {
                if (isMother) selectedAdoptiveMother = null else selectedAdoptiveFather = null
                updateAdoptiveDrawerVisibilityUi()
                updateParentSelectorTextUi()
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

    private fun openMotherPicker() {
        refreshCandidateLists()
        val draft = buildCurrentFormDraft().toDraftPerson()
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = draft,
            allMembers = allMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedMother?.id,
            otherParent = selectedFather,
            preferredOtherParentId = currentPerson?.motherId,
            allowConsanguineousCoParentsForReview = true
        )
        val subs = femaleMembers.associate { it.id to formatMotherOptionLabel(it, selectedFather, allMembers) }
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = MemberPickerBottomSheet.RoleKind.MOTHER,
            treeId = currentPerson?.treeId.orEmpty().ifBlank { TreePreferences.getActiveTreeId(this) },
            selectedPersonId = selectedMother?.id,
            startInQuickCreate = MemberPickerBottomSheet.isDraftPersonId(selectedMother?.id)
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = allMembers
        sheet.draftSubjectPerson = buildDraftEditedPerson()
        sheet.deferPersistence = true
        sheet.initialDraftPerson = selectedMother?.takeIf { MemberPickerBottomSheet.isDraftPersonId(it.id) }
        sheet.candidates = femaleMembers
        sheet.optionSubtitles = subs
        sheet.skipButtonLabel = if (selectedMother != null) "Clear Mother" else "Skip / Add Later"
        sheet.onMemberPicked = { picked -> onMotherPicked(picked) }
        sheet.onQuickCreated = { created ->
            allMembers = (allMembers.filterNot { it.id == created.id } + created).distinctBy { it.id.trim().lowercase() }
            refreshCandidateLists()
            onMotherPicked(created)
        }
        sheet.show(supportFragmentManager, MemberPickerBottomSheet.TAG)
    }

    private fun openSpousePicker() {
        val orig = currentPerson
        if (selectedCivilStatus.equals("Separated", ignoreCase = true) && !orig?.spouseId.isNullOrBlank()) {
            KinTraceModalDialog.Builder(this)
                .setTitle("Legal Separation Active (Art. 63(1))")
                .setMessage("Legal separation separates spouses without dissolving marriage bonds. Change Civil Status to Annulled, Divorced, or Widowed if legally ended before linking a new spouse.")
                .setPositiveButton("Understood", null)
                .show()
            return
        }
        refreshCandidateLists()
        val draft = buildCurrentFormDraft().toDraftPerson()
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.SPOUSE,
            draftPerson = draft,
            allMembers = allMembers,
            selectedChildLinks = selectedChildLinks,
            currentSelectedId = selectedSpouse?.id
        )
        val defaultOpposite = if (selectedGender.equals("Male", ignoreCase = true)) "Female" else "Male"
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = MemberPickerBottomSheet.RoleKind.SPOUSE,
            treeId = currentPerson?.treeId.orEmpty().ifBlank { TreePreferences.getActiveTreeId(this) },
            selectedPersonId = selectedSpouse?.id,
            defaultSpouseGender = defaultOpposite,
            startInQuickCreate = MemberPickerBottomSheet.isDraftPersonId(selectedSpouse?.id)
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = allMembers
        sheet.draftSubjectPerson = draft
        sheet.deferPersistence = true
        sheet.initialDraftPerson = selectedSpouse?.takeIf { MemberPickerBottomSheet.isDraftPersonId(it.id) }
        sheet.candidates = eligibleSpouses
        sheet.skipButtonLabel = if (selectedSpouse != null) "Clear Spouse" else "Skip / Add Later"
        sheet.onMemberPicked = { picked -> onSpousePicked(picked) }
        sheet.onRecordBiologicalChildInstead = { otherPartner ->
            val primarySubject = currentPerson ?: draft
            val effectiveTreeId = primarySubject.treeId.ifBlank { TreePreferences.getActiveTreeId(this) }
            com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.startAddMemberActivity(
                context = this,
                result = com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.BiologicalParentSelectionResult(
                    choice = com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CoParentChoice.ANOTHER_PERSON,
                    primaryParent = primarySubject,
                    otherParent = otherPartner,
                    isAdoptive = false
                ),
                treeId = effectiveTreeId,
                launcher = null
            )
        }
        sheet.onQuickCreated = { created ->
            allMembers = (allMembers.filterNot { it.id == created.id } + created).distinctBy { it.id.trim().lowercase() }
            refreshCandidateLists()
            onSpousePicked(created)
        }
        sheet.show(supportFragmentManager, MemberPickerBottomSheet.TAG)
    }

    private fun onFatherPicked(picked: Person?) {
        selectedFather = picked
        if (picked != null && selectedMother == null) primarySelectedParentRole = "FATHER"
        else if (picked == null && selectedMother != null) primarySelectedParentRole = "MOTHER"
        if (picked == null) fatherRelationshipType = "Biological"
        refreshCandidateLists()
        val linkedSpouse = FamilyLinkValidator.findLinkedSpouse(picked, allMembers)
        if (picked != null && selectedMother == null && linkedSpouse != null && activeCoParentAssistMode != "STEP" && activeCoParentAssistMode != "OTHER") {
            if (femaleMembers.any { FamilyLinkValidator.isSameId(it.id, linkedSpouse.id) }) {
                selectedMother = linkedSpouse
            }
        } else if (picked != null && selectedMother != null &&
            femaleMembers.none { FamilyLinkValidator.isSameId(it.id, selectedMother!!.id) }
        ) {
            val coCheck = FamilyLinkValidator.validateCoParents(picked, selectedMother, allMembers)
            if (!coCheck.isValid && !FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck)) {
                val removed = selectedMother!!.standardDisplayName
                selectedMother = null
                KinTraceAlert.warning(this, "Rule Blocked", "$removed removed as mother (co-parenting prohibited)")
            }
        }
        if (selectedSurnameStyle != PhilippineNameRules.SurnameStyle.CUSTOM) applySurnameStyle(selectedSurnameStyle)
        updateSurnamePreferenceUi()
        updateParentSelectorTextUi()
        updateSmartCoParentBannerUI()
        updatePassportPreview()
        runLiveValidation()
    }

    private fun onMotherPicked(picked: Person?) {
        selectedMother = picked
        if (picked != null && selectedFather == null) primarySelectedParentRole = "MOTHER"
        else if (picked == null && selectedFather != null) primarySelectedParentRole = "FATHER"
        if (picked == null) motherRelationshipType = "Biological"
        refreshCandidateLists()
        val linkedSpouse = FamilyLinkValidator.findLinkedSpouse(picked, allMembers)
        if (picked != null && selectedFather == null && linkedSpouse != null && activeCoParentAssistMode != "STEP" && activeCoParentAssistMode != "OTHER") {
            if (maleMembers.any { FamilyLinkValidator.isSameId(it.id, linkedSpouse.id) }) {
                selectedFather = linkedSpouse
            }
        } else if (picked != null && selectedFather != null &&
            maleMembers.none { FamilyLinkValidator.isSameId(it.id, selectedFather!!.id) }
        ) {
            val coCheck = FamilyLinkValidator.validateCoParents(selectedFather, picked, allMembers)
            if (!coCheck.isValid && !FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck)) {
                val removed = selectedFather!!.standardDisplayName
                selectedFather = null
                KinTraceAlert.warning(this, "Rule Blocked", "$removed removed as father (co-parenting prohibited)")
            }
        }
        if (selectedSurnameStyle != PhilippineNameRules.SurnameStyle.CUSTOM) applySurnameStyle(selectedSurnameStyle)
        updateSurnamePreferenceUi()
        updateParentSelectorTextUi()
        updateSmartCoParentBannerUI()
        updatePassportPreview()
        runLiveValidation()
    }

    private fun onSpousePicked(picked: Person?) {
        val orig = currentPerson
        if (picked != null && selectedCivilStatus.equals("Separated", true) &&
            orig?.spouseId != null && !FamilyLinkValidator.isSameId(picked.id, orig.spouseId)
        ) {
            KinTraceModalDialog.Builder(this)
                .setTitle("Legal Separation Active (Art. 63(1))")
                .setMessage("Cannot replace spouse with a new partner while legally Separated.")
                .setPositiveButton("Understood", null)
                .show()
            return
        }
        selectedSpouse = picked
        if (picked != null) {
            val targetStatus = if ((!picked.isLiving || picked.deathDate.isNotBlank()) && switchIsLiving.isChecked) "Widowed" else "Married"
            if (selectedCivilStatus.equals("Single", true)) selectedCivilStatus = targetStatus
        } else if (selectedCivilStatus.equals("Married", true)) {
            selectedCivilStatus = "Single"
        }
        updateParentSelectorTextUi()
        updateCivilStatusUi()
        updatePassportPreview()
        runLiveValidation()
    }

    private fun goToStep(targetStep: Int, animate: Boolean = true) {
        val clamped = targetStep.coerceIn(0, 2)
        val panes = listOf(paneStepIdentity, paneStepLinks, paneStepTimeline)
        val previous = currentStepIndex
        currentStepIndex = clamped

        tvStepIndicator.text = "Step ${clamped + 1} of 3"
        branchStepper.setStep(clamped, animate = animate)

        btnStepPrev.visibility = if (clamped == 0) View.GONE else View.VISIBLE
        btnStepNext.visibility = if (clamped < 2) View.VISIBLE else View.GONE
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

    private fun buildDraftEditedPerson(): Person {
        val base = currentPerson ?: Person(id = personId)
        val isLiving = switchIsLiving.isChecked
        val effDeathDate = if (!isLiving) selectedDeathDate.ifBlank { etDeathDate.text?.toString()?.trim().orEmpty() } else ""
        return base.copy(
            firstName = PhilippineNameRules.toTitleCaseName(etFirstName.text?.toString()?.trim().orEmpty()),
            middleName = PhilippineNameRules.toTitleCaseName(etMiddleName.text?.toString()?.trim().orEmpty()),
            lastName = PhilippineNameRules.toTitleCaseName(etLastName.text?.toString()?.trim().orEmpty()),
            maidenName = if (selectedGender.equals("Female", true)) {
                PhilippineNameRules.toTitleCaseName(etMaidenName.text?.toString()?.trim().orEmpty())
            } else "",
            suffix = PhilippineNameRules.normalizeSuffix(etSuffix.text?.toString().orEmpty()),
            gender = selectedGender,
            birthDate = selectedBirthDate,
            isLiving = isLiving,
            deathDate = effDeathDate,
            maritalStatus = selectedCivilStatus,
            fatherId = selectedFather?.id,
            fatherRelationshipType = if (selectedFather != null) fatherRelationshipType else "Biological",
            motherId = selectedMother?.id,
            motherRelationshipType = if (selectedMother != null) motherRelationshipType else "Biological",
            adoptiveFatherId = selectedAdoptiveFather?.id,
            adoptiveMotherId = selectedAdoptiveMother?.id,
            spouseId = selectedSpouse?.id
        )
    }

    private fun openChildrenPicker() {
        val pickerScope = if (isStrictBiologicalEditMode()) {
            ChildLinkingEligibilityEngine.PickerScope.BIOLOGICAL_ONLY
        } else {
            ChildLinkingEligibilityEngine.PickerScope.GENERAL_MIXED
        }
        val sheet = ChildPickerBottomSheet.newInstance(
            parentPerson = buildDraftEditedPerson(),
            allMembers = allMembers,
            initialSelections = selectedChildLinks,
            alreadyLinkedIds = initialChildLinksById.keys,
            isManageMode = true,
            pickerScope = pickerScope
        )
        sheet.onCreateNewChildRequested = null
        sheet.onSelectionConfirmed = { selections ->
            selectedChildLinks.clear()
            selectedChildLinks.addAll(selections)
            updateSelectedChildrenText()
            runLiveValidation()
        }
        sheet.show(supportFragmentManager, ChildPickerBottomSheet.TAG)
    }

    private fun updateSelectedChildrenText() {
        if (selectedChildLinks.isEmpty()) {
            tvEditSelectedChildren.text = "None linked (Tap to manage)"
            tvEditSelectedChildren.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        } else {
            val names = selectedChildLinks.mapNotNull { sel ->
                val child = allMembers.find { FamilyLinkValidator.isSameId(it.id, sel.child.id) } ?: sel.child
                if (sel.relationshipType.equals("Adoptive", true)) "${child.standardDisplayName} (Adoptive)" else child.standardDisplayName
            }
            tvEditSelectedChildren.text = names.ifEmpty { listOf("${selectedChildLinks.size} selected") }.joinToString(", ")
            tvEditSelectedChildren.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }
    }

    private fun updateGenderUi() {
        val isFemale = selectedGender.equals("Female", ignoreCase = true)
        styleSegmentedOption(btnGenderMale, !isFemale)
        val isLocked = lockingAdoptedChildren.isNotEmpty()
        btnGenderMale.alpha = if (isLocked && isFemale) 0.45f else 1f
        btnGenderFemale.alpha = if (isLocked && !isFemale) 0.45f else 1f
        if (isLocked) {
            layoutGenderLockBanner?.visibility = View.VISIBLE
            val roleLabel = if (isFemale) "Adoptive Mother" else "Adoptive Father"
            val names = lockingAdoptedChildren.joinToString(", ") { it.standardDisplayName.ifBlank { it.firstName } }
            tvGenderLockMessage?.text = "Gender locked: Recorded as Legal $roleLabel of $names. Unlink adoptive parentage first to change gender."
        } else {
            layoutGenderLockBanner?.visibility = View.GONE
        }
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
        val showMarriageDate = selectedSpouse != null || !selectedCivilStatus.equals("Single", true)
        etMarriageDate.visibility = if (showMarriageDate) View.VISIBLE else View.GONE
        if (!showMarriageDate && currentPerson?.formerSpouseIds.isNullOrEmpty()) {
            selectedMarriageDate = ""
            etMarriageDate.setText("")
        }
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
        val (suggestedMid, suggestedLast) = PhilippineNameRules.suggestChildNames(selectedFather, selectedMother, style)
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

    private fun isStrictBiologicalEditMode(): Boolean {
        return com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.resolveParentFormUiPlan(
            childModeExtra = editChildModeExtra,
            presetIsAdoptive = false,
            hasExistingAdoptiveParent = selectedAdoptiveFather != null || selectedAdoptiveMother != null,
            hasExistingBirthParent = selectedFather != null || selectedMother != null
        ).mode == com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.ParentFormVisibilityMode.STRICT_BIOLOGICAL
    }

    private fun updateAdoptiveDrawerVisibilityUi() {
        if (isStrictBiologicalEditMode()) {
            layoutAdoptiveParentsSection?.visibility = View.GONE
            btnToggleAdoptiveParents?.visibility = View.GONE
            layoutAdoptiveParentsBody?.visibility = View.GONE
            return
        }
        layoutAdoptiveParentsSection?.visibility = View.VISIBLE
        btnToggleAdoptiveParents?.visibility = View.VISIBLE
        val showAdopt = isAdoptiveDrawerExpanded || selectedAdoptiveFather != null || selectedAdoptiveMother != null
        layoutAdoptiveParentsBody?.visibility = if (showAdopt) View.VISIBLE else View.GONE
        tvToggleAdoptiveLabel?.text = if (showAdopt) {
            "− Hide Legal Adoptive Parents"
        } else {
            "+ Add Legal Adoptive Parents (Optional)"
        }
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
            tvAdoptiveFatherSelected?.text = "None (Optional · Keeps Birth Father)"
            tvAdoptiveFatherSelected?.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            rowAdoptiveFatherSelector?.setBackgroundResource(R.drawable.input_bg)
        }

        val am = selectedAdoptiveMother
        if (am != null) {
            tvAdoptiveMotherSelected?.text = "${am.standardDisplayName} (Adoptive)"
            tvAdoptiveMotherSelected?.setTextColor(ContextCompat.getColor(this, R.color.psa_sage))
            rowAdoptiveMotherSelector?.setBackgroundResource(R.drawable.bg_psa_guard_sage)
        } else {
            tvAdoptiveMotherSelected?.text = "None (Optional · Keeps Birth Mother)"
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
        val slotText = if (isStrictBiologicalEditMode()) {
            "$bioFilledCount / 2 Biological Parents"
        } else {
            "$filledSlotCount / 4 Parents"
        }
        tvParentSlotCounter?.text = slotText
        tvAdoptiveToggleCounter?.text = "$filledSlotCount / 4 Parents"
        updateAdoptiveDrawerVisibilityUi()

        val sp = selectedSpouse
        if (sp != null) {
            tvSpouseSelected.text = sp.standardDisplayName
            tvSpouseSelected.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        } else {
            tvSpouseSelected.text = "None (Tap to search or quick-create)"
            tvSpouseSelected.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        }
    }

    private fun updateSmartCoParentBannerUI() {
        val banner = layoutSmartCoParentBanner ?: return
        val curFather = selectedFather
        val curMother = selectedMother
        val fSpouse = FamilyLinkValidator.findLinkedSpouse(curFather, allMembers)
        val mSpouse = FamilyLinkValidator.findLinkedSpouse(curMother, allMembers)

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
        activeCoParentAssistMode = when {
            otherSelected == null -> if (activeCoParentAssistMode == "OTHER") "OTHER" else "STEP"
            FamilyLinkValidator.isSameId(otherSelected.id, spouseOfAnchor.id) -> "BIO"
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
                tvSmartCoParentStatusNote?.text = "Only ${anchorParent.firstName} is connected as direct parent. $spouseName is recognized as $stepRoleWord."
                tvSmartCoParentStatusNote?.setTextColor(goldColor)
            }
            "OTHER" -> {
                val chosenOther = otherSelected?.standardDisplayName ?: "None / Another person"
                tvSmartCoParentStatusNote?.text = "Co-parent unlocked ($chosenOther). $spouseName is recognized as $stepRoleWord."
                tvSmartCoParentStatusNote?.setTextColor(secondaryColor)
            }
        }

        chipCoParentBio?.setOnClickListener {
            activeCoParentAssistMode = "BIO"
            if (isAnchorFather) {
                selectedMother = spouseOfAnchor; motherRelationshipType = "Biological"
            } else {
                selectedFather = spouseOfAnchor; fatherRelationshipType = "Biological"
            }
            updateParentSelectorTextUi(); updateSmartCoParentBannerUI(); updatePassportPreview(); runLiveValidation()
        }
        chipCoParentStep?.setOnClickListener {
            activeCoParentAssistMode = "STEP"
            if (isAnchorFather) selectedMother = null else selectedFather = null
            updateParentSelectorTextUi(); updateSmartCoParentBannerUI(); updatePassportPreview(); runLiveValidation()
        }
        chipCoParentOther?.setOnClickListener {
            activeCoParentAssistMode = "OTHER"
            if (isAnchorFather && selectedMother != null && FamilyLinkValidator.isSameId(selectedMother!!.id, spouseOfAnchor.id)) {
                selectedMother = null
            } else if (!isAnchorFather && selectedFather != null && FamilyLinkValidator.isSameId(selectedFather!!.id, spouseOfAnchor.id)) {
                selectedFather = null
            }
            updateParentSelectorTextUi(); updateSmartCoParentBannerUI(); runLiveValidation()
            if (isAnchorFather) openMotherPicker() else openFatherPicker()
        }
    }

    private fun buildCurrentFormDraft(): MemberFormDraft {
        val orig = currentPerson
        val enteredMarriage = etMarriageDate.text?.toString()?.trim().orEmpty()
        return MemberFormDraft(
            existingPersonId = personId,
            treeId = orig?.treeId.orEmpty().ifBlank { TreePreferences.getActiveTreeId(this) },
            firstName = etFirstName.text?.toString().orEmpty(),
            middleName = etMiddleName.text?.toString().orEmpty(),
            lastName = etLastName.text?.toString().orEmpty(),
            suffix = etSuffix.text?.toString().orEmpty(),
            maidenName = etMaidenName.text?.toString().orEmpty(),
            gender = selectedGender,
            birthDate = selectedBirthDate,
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
            selectedChildren = selectedChildLinks.toList(),
            isVerifiedConsanguineousBirth = orig?.isVerifiedConsanguineousBirth == true,
            formerSpouseIds = orig?.formerSpouseIds.orEmpty(),
            marriageRecords = orig?.marriageRecords.orEmpty(),
            lineageRole = orig?.lineageRole.orEmpty()
        )
    }

    private fun runLiveValidation(
        enforceStep: Int? = null,
        forceRecoilFieldKey: String? = null
    ): MemberFormValidationSummary {
        val summary = MemberFormLiveValidator.validateMemberFormLive(
            draft = buildCurrentFormDraft(),
            allMembers = allMembers,
            touchedFields = touchedFields,
            enforceAllRequiredOnStep = enforceStep
        )
        latestValidationSummary = summary
        if (summary.issueFor(MemberFormLiveValidator.FIELD_ADOPTIVE_FATHER) != null ||
            summary.issueFor(MemberFormLiveValidator.FIELD_ADOPTIVE_MOTHER) != null
        ) {
            isAdoptiveDrawerExpanded = true
            updateAdoptiveDrawerVisibilityUi()
        }
        guardBinder.applySummary(summary, forceRecoilFieldKey) { issue ->
            applyLiveFix(issue)
        }
        branchStepper.setErrorSteps(summary.errorSteps)
        updateActionButtonsLockState(summary)
        return summary
    }

    private fun updateActionButtonsLockState(summary: MemberFormValidationSummary) {
        val stepCount = summary.blockingForStep(currentStepIndex).size
        val totalCount = summary.blockingIssues.size

        // Direction 3 (Focused Swiss Utility): Eliminate conflicting "Fix 1 Issue" vs "Resolve 2 Issues"
        // counts by collapsing Next when blocking issues exist and showing one clear padded CTA.
        if (currentStepIndex < 2 && totalCount == 0) {
            btnStepNext.visibility = View.VISIBLE
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                button = btnStepNext,
                isBlocked = false,
                normalLabel = "Next",
                blockedLabel = "Next",
                wasBlockedBefore = wasStepNextBlocked
            )
            wasStepNextBlocked = false
        } else {
            btnStepNext.visibility = View.GONE
            wasStepNextBlocked = stepCount > 0
        }

        if (!isSaving) {
            val blockedSaveLabel = if (totalCount == 0) {
                "Update Member"
            } else if (stepCount > 0) {
                if (totalCount == 1) "Review 1 Issue" else "Review $totalCount Issues"
            } else {
                if (totalCount == 1) "Fix 1 Issue" else "Fix $totalCount Issues"
            }
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                button = btnSave,
                isBlocked = totalCount > 0,
                normalLabel = "Update Member",
                blockedLabel = blockedSaveLabel,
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
                        etFirstName.setText(cleaned); etFirstName.setSelection(cleaned.length)
                    }
                    MemberFormLiveValidator.FIELD_MIDDLE_NAME -> {
                        etMiddleName.setText(cleaned); etMiddleName.setSelection(cleaned.length)
                    }
                    MemberFormLiveValidator.FIELD_LAST_NAME -> {
                        etLastName.setText(cleaned); etLastName.setSelection(cleaned.length)
                    }
                    MemberFormLiveValidator.FIELD_MAIDEN_NAME -> {
                        etMaidenName.setText(cleaned); etMaidenName.setSelection(cleaned.length)
                    }
                    MemberFormLiveValidator.FIELD_SUFFIX -> {
                        etSuffix.setText(cleaned); etSuffix.setSelection(cleaned.length)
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
            FixActionType.MARK_DECEASED -> switchIsLiving.isChecked = false
            FixActionType.SET_MARITAL_MARRIED -> {
                selectedCivilStatus = "Married"
                updateCivilStatusUi()
                updateParentSelectorTextUi()
                updatePassportPreview()
                runLiveValidation()
            }
            FixActionType.SET_MARITAL_WIDOWED -> {
                selectedCivilStatus = "Widowed"
                updateCivilStatusUi()
                updateParentSelectorTextUi()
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

    private fun updatePassportPreview() {
        val base = currentPerson ?: Person(id = personId)
        val draft = base.copy(
            firstName = PhilippineNameRules.toTitleCaseName(etFirstName.text?.toString()?.trim().orEmpty()),
            middleName = PhilippineNameRules.toTitleCaseName(etMiddleName.text?.toString()?.trim().orEmpty()),
            lastName = PhilippineNameRules.toTitleCaseName(etLastName.text?.toString()?.trim().orEmpty()),
            maidenName = if (selectedGender.equals("Female", true)) PhilippineNameRules.toTitleCaseName(etMaidenName.text?.toString()?.trim().orEmpty()) else "",
            suffix = PhilippineNameRules.normalizeSuffix(etSuffix.text?.toString().orEmpty()),
            gender = selectedGender,
            birthDate = selectedBirthDate,
            isLiving = switchIsLiving.isChecked,
            maritalStatus = selectedCivilStatus
        )
        tvPassportFullName.text = draft.standardDisplayName.ifBlank { "Edit Family Member" }
        tvPassportInitials.text = draft.avatarMonogram.takeIf { it != "?" } ?: "KT"

        val vital = if (draft.isLiving) "Living" else "Late"
        val yr = FamilyLinkValidator.extractYear(draft.birthDate)?.toString()
        tvPassportMeta.text = buildList {
            add(selectedGender); add(vital); add(selectedCivilStatus)
            if (yr != null) add("b. $yr")
        }.joinToString(" · ")

        val curFather = selectedFather
        val curMother = selectedMother
        tvPassportLineagePill.text = when {
            curFather != null && curMother != null ->
                "Child of ${curFather.firstName} & ${curMother.firstName}"
            curFather != null -> "Child of ${curFather.standardDisplayName}"
            curMother != null -> "Child of ${curMother.standardDisplayName}"
            else -> "Clan Anchor / Root"
        }

        tvSuffixNotice.visibility = View.GONE
    }

    private fun onSaveClicked() {
        if (isViewer) {
            interceptViewerAccess()
            return
        }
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
        val middleRaw = etMiddleName.text?.toString()?.trim().orEmpty()
        val lastRaw = etLastName.text?.toString()?.trim().orEmpty()
        val suffixRaw = etSuffix.text?.toString()?.trim().orEmpty()
        val maidenRaw = etMaidenName.text?.toString()?.trim().orEmpty()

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
            showMessage("Check Name", firstErr ?: lastErr ?: midErr ?: "First and last name are required.")
            return
        }
        if (suffixRaw.length > 10) {
            showMessage("Validation Error", "Suffix must be 10 characters or fewer.")
            return
        }

        val originalPerson = currentPerson ?: return
        val firstName = PhilippineNameRules.toTitleCaseName(firstRaw)
        val middleName = PhilippineNameRules.toTitleCaseName(middleRaw)
        val lastName = PhilippineNameRules.toTitleCaseName(lastRaw)
        val suffix = PhilippineNameRules.normalizeSuffix(suffixRaw)
        val maidenName = if (selectedGender.equals("Female", ignoreCase = true)) PhilippineNameRules.toTitleCaseName(maidenRaw) else ""
        val birthPlace = etBirthPlace.text?.toString()?.trim().orEmpty()
        val isLiving = switchIsLiving.isChecked
        val bio = etBiography.text?.toString()?.trim().orEmpty()
        val deathPlace = etDeathPlace.text?.toString()?.trim().orEmpty()
        val effectiveDeathDate = if (!isLiving) selectedDeathDate.ifBlank { etDeathDate.text?.toString()?.trim().orEmpty() } else ""

        if (!isLiving && selectedBirthDate.isNotBlank() && effectiveDeathDate.isNotBlank()) {
            val cmp = FamilyLinkValidator.compareDatesChronologically(effectiveDeathDate, selectedBirthDate)
            if (cmp != null && cmp < 0) {
                showMessage("Invalid Date", "Date of passing cannot be earlier than birthdate.")
                return
            }
        }

        val effectiveTree = originalPerson.treeId.ifBlank {
            intent.getStringExtra("TREE_ID") ?: intent.getStringExtra("treeId") ?: TreePreferences.getActiveTreeId(this)
        }
        val cachedForTree = if (effectiveTree.isNotBlank()) FirestoreHelper.getCachedPersons(effectiveTree).orEmpty() else emptyList()
        val effectiveMembers = (allMembers + cachedForTree)
            .filter { p ->
                if (effectiveTree.isNotBlank()) {
                    if (effectiveTree == "default_tree") p.treeId.isBlank() || p.treeId == "default_tree"
                    else p.treeId == effectiveTree
                } else true
            }
            .distinctBy { it.id.trim().lowercase() }

        if (!selectedGender.equals(originalPerson.gender, ignoreCase = true)) {
            val linkedInSlot = if (originalPerson.gender.equals("Male", ignoreCase = true)) {
                effectiveMembers.filter { FamilyLinkValidator.isSameId(it.fatherId, originalPerson.id) }
            } else {
                effectiveMembers.filter { FamilyLinkValidator.isSameId(it.motherId, originalPerson.id) }
            }
            if (linkedInSlot.isNotEmpty()) {
                val slotName = if (originalPerson.gender.equals("Male", true)) "Father" else "Mother"
                val childNames = linkedInSlot.take(3).joinToString(", ") { it.standardDisplayName }
                KinTraceModalDialog.Builder(this)
                    .setTitle("Cannot Change Gender Yet")
                    .setMessage("${originalPerson.firstName} is currently listed in the $slotName slot for $childNames.\n\nUpdate or unlink those parent connections first before changing gender.")
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }
        }

        val fatherId = selectedFather?.id
        val motherId = selectedMother?.id
        val spouseId = selectedSpouse?.id
        val effectiveMarriageDate = if (!spouseId.isNullOrEmpty()) {
            selectedMarriageDate.ifBlank { etMarriageDate.text?.toString()?.trim().orEmpty() }
        } else ""
        val selectedSpouseObj = spouseId?.let { sid -> effectiveMembers.find { it.id == sid } ?: selectedSpouse }
        val resolvedMaritalStatus = if (!spouseId.isNullOrEmpty()) {
            if (selectedSpouseObj != null && (!selectedSpouseObj.isLiving || selectedSpouseObj.deathDate.isNotBlank()) && isLiving) {
                "Widowed"
            } else if (selectedCivilStatus.equals("Separated", true) ||
                selectedCivilStatus.equals("Annulled", true) ||
                selectedCivilStatus.equals("Divorced", true)
            ) {
                selectedCivilStatus
            } else {
                "Married"
            }
        } else selectedCivilStatus

        val parentsChanged = !FamilyLinkValidator.isSameId(fatherId, originalPerson.fatherId) ||
            !FamilyLinkValidator.isSameId(motherId, originalPerson.motherId)

        val baseUpdated = originalPerson.copy(
            firstName = firstName,
            middleName = middleName,
            lastName = lastName,
            maidenName = maidenName,
            suffix = suffix,
            gender = selectedGender,
            birthDate = selectedBirthDate,
            birthPlace = birthPlace,
            isLiving = isLiving,
            deathDate = effectiveDeathDate,
            deathPlace = if (!isLiving) deathPlace else "",
            maritalStatus = resolvedMaritalStatus,
            marriageDate = effectiveMarriageDate,
            fatherId = fatherId,
            fatherRelationshipType = if (fatherId != null) fatherRelationshipType else "Biological",
            motherId = motherId,
            motherRelationshipType = if (motherId != null) motherRelationshipType else "Biological",
            adoptiveFatherId = selectedAdoptiveFather?.id?.takeIf { !FamilyLinkValidator.isSameId(it, fatherId) && !FamilyLinkValidator.isSameId(it, motherId) },
            adoptiveMotherId = selectedAdoptiveMother?.id?.takeIf { !FamilyLinkValidator.isSameId(it, fatherId) && !FamilyLinkValidator.isSameId(it, motherId) && !FamilyLinkValidator.isSameId(it, selectedAdoptiveFather?.id) },
            spouseId = spouseId,
            biography = bio,
            isVerifiedConsanguineousBirth = if (parentsChanged || fatherId == null || motherId == null) false else originalPerson.isVerifiedConsanguineousBirth,
            consanguineousParentageNote = if (parentsChanged || fatherId == null || motherId == null) "" else originalPerson.consanguineousParentageNote
        )
        val withBirthOrder = if (::birthOrderBinder.isInitialized) birthOrderBinder.applyTo(baseUpdated) else baseUpdated
        val withDocs = if (newlyAttachedPsaDocs.isNotEmpty()) {
            withBirthOrder.copy(documents = originalPerson.documents + newlyAttachedPsaDocs)
        } else {
            withBirthOrder
        }
        val updated = if (::psaFormBinder.isInitialized) psaFormBinder.applyTo(withDocs) else withDocs

        val fatherObj = FamilyLinkValidator.findPersonInList(fatherId, effectiveMembers)
        val motherObj = FamilyLinkValidator.findPersonInList(motherId, effectiveMembers)
        val bothBioCoParents = (updated.fatherRelationshipType.isBlank() || updated.fatherRelationshipType.equals("Biological", true)) &&
            (updated.motherRelationshipType.isBlank() || updated.motherRelationshipType.equals("Biological", true))
        if (fatherObj != null && motherObj != null && bothBioCoParents && !updated.isVerifiedConsanguineousBirth) {
            val coParentCheck = FamilyLinkValidator.validateCoParents(fatherObj, motherObj, effectiveMembers)
            if (!coParentCheck.isValid) {
                val firstError = coParentCheck.errors.first()
                if (FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coParentCheck)) {
                    val relSummary = FamilyLinkValidator.resolveConsanguineousRelationshipSummary(
                        fatherObj,
                        motherObj,
                        effectiveMembers,
                        coParentCheck.errors.firstOrNull()?.title.orEmpty()
                    )
                    val isBloodRel = FamilyLinkValidator.areCoParentsBloodRelated(fatherObj, motherObj, effectiveMembers)
                    val tagTitle = if (isBloodRel) "Pedigree Collapse" else "Non-Marital · Art. 38"
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Legally Unacceptable Union · $tagTitle")
                        .setMessage(
                            FamilyLinkValidator.buildPlainEnglishConsanguineousParentagePrompt(
                                father = fatherObj,
                                mother = motherObj,
                                relationshipSummary = relSummary,
                                isBloodRelated = isBloodRel
                            )
                        )
                        .setPositiveButton("Yes, Record Child") { _, _ ->
                            val confirmed = updated.copy(
                                isVerifiedConsanguineousBirth = true,
                                consanguineousParentageNote = "Legally unacceptable union ($relSummary) — biological child confirmed without marriage"
                            )
                            continueEditMemberSaveValidation(confirmed, originalPerson, effectiveMembers)
                        }
                        .setNegativeButton("Go Back & Fix Names", null)
                        .show()
                    return
                } else {
                    firestoreHelper.addNotification(
                        NotificationHelper.createValidationConflictNotification(
                            treeId = updated.treeId.ifEmpty { TreePreferences.getActiveTreeId(this) },
                            userId = authHelper.getCurrentUserId().orEmpty(),
                            memberName = updated.standardDisplayName,
                            conflictDetails = "Prohibited Co-Parents: ${firstError.message}"
                        )
                    )
                    KinTraceModalDialog.Builder(this)
                        .setTitle(firstError.title)
                        .setMessage(coParentCheck.errors.joinToString("\n\n") { it.message })
                        .setPositiveButton("Understood", null)
                        .show()
                    return
                }
            }
        }

        continueEditMemberSaveValidation(updated, originalPerson, effectiveMembers)
    }

    private fun continueEditMemberSaveValidation(
        updated: Person,
        originalPerson: Person,
        effectiveMembers: List<Person>
    ) {
        val fatherId = updated.fatherId
        val motherId = updated.motherId
        val spouseId = updated.spouseId
        val allowCoParents = !fatherId.isNullOrBlank() && !motherId.isNullOrBlank()
        val treeMap = effectiveMembers.associateBy { it.id }.toMutableMap()
        treeMap[updated.id] = updated.copy(spouseId = originalPerson.spouseId, maritalStatus = originalPerson.maritalStatus)

        if (fatherId != null) {
            val fType = if (updated.fatherRelationshipType.equals("Adoptive", ignoreCase = true))
                FamilyRelationshipService.ProposedRelationshipType.ADOPTIVE_PARENT
            else FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT
            val fValidation = familyRelationshipService.checkProposedRelationship(
                type = fType,
                primaryPersonId = updated.id,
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
            val mType = if (updated.motherRelationshipType.equals("Adoptive", ignoreCase = true))
                FamilyRelationshipService.ProposedRelationshipType.ADOPTIVE_PARENT
            else FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_PARENT
            val mValidation = familyRelationshipService.checkProposedRelationship(
                type = mType,
                primaryPersonId = updated.id,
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
            val effectiveMDateForCheck = FamilyLinkValidator.resolveEffectiveMarriageDateForSpouseProposal(
                subject = updated,
                candidate = rawSpouseCandidate,
                explicitMarriageDate = updated.marriageDate.takeIf { it.isNotBlank() }
            )
            val spouseCheckTreeMap = treeMap.toMutableMap().apply {
                put(
                    updated.id,
                    FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(
                        person = updated.copy(spouseId = originalPerson.spouseId, maritalStatus = originalPerson.maritalStatus),
                        otherId = spouseId,
                        effectiveMarriageDate = effectiveMDateForCheck
                    )
                )
                put(
                    rawSpouseCandidate.id,
                    FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(
                        person = rawSpouseCandidate,
                        otherId = updated.id,
                        effectiveMarriageDate = effectiveMDateForCheck
                    )
                )
            }
            val sValidation = familyRelationshipService.checkProposedRelationship(
                type = FamilyRelationshipService.ProposedRelationshipType.SPOUSE,
                primaryPersonId = updated.id,
                secondaryPersonId = spouseId,
                tree = spouseCheckTreeMap
            )
            if (!sValidation.isAllowed) {
                KinTraceModalDialog.Builder(this)
                    .setTitle("Cannot Link Spouse")
                    .setMessage(SpouseValidationMessageHelper.formatErrorMessage(updated, rawSpouseCandidate, sValidation))
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }
            val spouseObj = FamilyLinkValidator.findPersonInList(spouseId, effectiveMembers)
            val spouseCheck = FamilyLinkValidator.validateSpouse(
                updated,
                spouseObj,
                effectiveMembers,
                marriageDate = updated.marriageDate.takeIf { it.isNotBlank() }
            )
            if (!spouseCheck.isValid) {
                val firstError = spouseCheck.errors.first()
                firestoreHelper.addNotification(
                    NotificationHelper.createValidationConflictNotification(
                        treeId = updated.treeId.ifEmpty { TreePreferences.getActiveTreeId(this) },
                        userId = authHelper.getCurrentUserId().orEmpty(),
                        memberName = updated.standardDisplayName,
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

        for (sel in selectedChildLinks) {
            val child = if (sel.isVerifiedConsanguineousBirth) {
                sel.child.copy(
                    isVerifiedConsanguineousBirth = true,
                    consanguineousParentageNote = sel.consanguineousParentageNote.ifBlank { sel.child.consanguineousParentageNote }
                )
            } else {
                sel.child
            }
            treeMap[child.id] = child
            val proposedType = if (sel.relationshipType.equals("Adoptive", ignoreCase = true)) {
                FamilyRelationshipService.ProposedRelationshipType.ADOPTIVE_CHILD
            } else {
                FamilyRelationshipService.ProposedRelationshipType.BIOLOGICAL_CHILD
            }
            val cValidation = familyRelationshipService.checkProposedRelationship(
                type = proposedType,
                primaryPersonId = updated.id,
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

        val confirmedChildrenForValidation = selectedChildLinks.map { sel ->
            if (sel.isVerifiedConsanguineousBirth) {
                sel.child.copy(
                    isVerifiedConsanguineousBirth = true,
                    consanguineousParentageNote = sel.consanguineousParentageNote.ifBlank { sel.child.consanguineousParentageNote }
                )
            } else {
                sel.child
            }
        }
        val linkResult = FamilyLinkValidator.validatePersonComprehensive(
            person = updated,
            allPersons = effectiveMembers,
            linkedChildren = confirmedChildrenForValidation,
            linkedChildSelections = selectedChildLinks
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
                    treeId = updated.treeId.ifEmpty { TreePreferences.getActiveTreeId(this) },
                    userId = authHelper.getCurrentUserId().orEmpty(),
                    memberName = updated.standardDisplayName,
                    conflictDetails = "Genealogical Conflict: ${firstError.message}"
                )
            )
            val dlg = KinTraceModalDialog.Builder(this)
                .setTitle(firstError.title)
                .setMessage("$fullMsg\n\nAll other fields you edited are preserved—no erroneous change was saved to the bloodline.")
            if (isBirthDateConflictText("${firstError.title} $fullMsg")) {
                dlg.setPositiveButton("✏️ Edit Birthdate") { _, _ -> jumpToEditBirthDate() }
                    .setNegativeButton("Close", null)
            } else {
                dlg.setPositiveButton("Understood", null)
            }
            dlg.show()
            return
        }

        val validatedUpdated = if (!spouseId.isNullOrEmpty()) {
            val linked = originalPerson.withLinkedSpouse(spouseId, updated.maritalStatus)
            val recordStatus = when {
                updated.maritalStatus.equals("Annulled", true) -> "Annulled"
                updated.maritalStatus.equals("Divorced", true) -> "Divorced"
                updated.maritalStatus.equals("Widowed", true) -> "Widowed"
                updated.maritalStatus.equals("Separated", true) -> "Separated"
                else -> "Active"
            }
            val existingRec = linked.marriageRecordFor(spouseId)
            val withDates = linked.withUpdatedMarriageRecord(
                MarriageRecord(
                    spouseId = spouseId,
                    startDate = updated.marriageDate.ifBlank { existingRec?.startDate.orEmpty() },
                    endDate = existingRec?.endDate.orEmpty(),
                    status = recordStatus
                )
            )
            updated.copy(
                formerSpouseIds = withDates.formerSpouseIds,
                marriageRecords = withDates.marriageRecords
            )
        } else {
            updated
        }

        if (linkResult.hasWarnings) {
            val warningText = linkResult.warnings.joinToString("\n") { "• ${it.message}" }
            val hasDateOrTimelineIssue = linkResult.warnings.any { isBirthDateConflictText("${it.title} ${it.message}") }
            if (hasDateOrTimelineIssue) {
                KinTraceModalDialog.Builder(this)
                    .setTitle("Birthdate / Timeline Error")
                    .setMessage("$warningText\n\nErroneous date data cannot be saved to the bloodline. All other fields you edited remain intact.")
                    .setPositiveButton("✏️ Edit Birthdate") { _, _ -> jumpToEditBirthDate() }
                    .setNegativeButton("Close", null)
                    .show()
            } else {
                KinTraceModalDialog.Builder(this)
                    .setTitle("Review Notice")
                    .setMessage("$warningText\n\nPlease review before saving.")
                    .setPositiveButton("Confirm & Save") { _, _ ->
                        saveUpdatedMember(validatedUpdated, originalPerson)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            return
        }

        saveUpdatedMember(validatedUpdated, originalPerson)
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

        val draftQueue = draftIds.mapNotNull { dId -> allMembers.find { it.id == dId } }
        if (draftQueue.isEmpty()) {
            onReady(person)
            return
        }

        val resolvedIdMap = mutableMapOf<String, String>()
        fun persistNext(idx: Int) {
            if (idx >= draftQueue.size) {
                fun swapId(id: String?): String? = id?.let { resolvedIdMap[it] ?: it }
                selectedFather = selectedFather?.let { f -> resolvedIdMap[f.id]?.let { f.copy(id = it) } ?: f }
                selectedMother = selectedMother?.let { m -> resolvedIdMap[m.id]?.let { m.copy(id = it) } ?: m }
                selectedAdoptiveFather = selectedAdoptiveFather?.let { af -> resolvedIdMap[af.id]?.let { af.copy(id = it) } ?: af }
                selectedAdoptiveMother = selectedAdoptiveMother?.let { am -> resolvedIdMap[am.id]?.let { am.copy(id = it) } ?: am }
                selectedSpouse = selectedSpouse?.let { s -> resolvedIdMap[s.id]?.let { s.copy(id = it) } ?: s }
                val updatedRecords = person.marriageRecords.map { rec ->
                    val mapped = resolvedIdMap[rec.spouseId]
                    if (mapped != null) rec.copy(spouseId = mapped) else rec
                }
                val updatedFormers = person.formerSpouseIds.map { resolvedIdMap[it] ?: it }
                val resolvedPerson = person.copy(
                    fatherId = swapId(person.fatherId),
                    motherId = swapId(person.motherId),
                    adoptiveFatherId = swapId(person.adoptiveFatherId),
                    adoptiveMotherId = swapId(person.adoptiveMotherId),
                    spouseId = swapId(person.spouseId),
                    formerSpouseIds = updatedFormers,
                    marriageRecords = updatedRecords
                )
                onReady(resolvedPerson)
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

    private fun saveUpdatedMember(updatedPerson: Person, originalPerson: Person) {
        commitStagedDraftRelativesThen(
            person = updatedPerson,
            onReady = { resolvedPerson ->
                saveUpdatedMemberInternal(resolvedPerson, originalPerson)
            },
            onError = { err ->
                showMessage("Error", "Could not save linked relative draft: ${err.message}")
            }
        )
    }

    private fun saveUpdatedMemberInternal(updatedPerson: Person, originalPerson: Person) {
        val selectedByIdPreview = selectedChildLinks.associateBy { it.child.id.trim() }
        val removedChildIdsPreview = initialChildLinksById.keys.filter { initId ->
            selectedByIdPreview.keys.none { FamilyLinkValidator.isSameId(it, initId) }
        }.toSet()
        val origSpouseObj = originalPerson.spouseId?.let { sId ->
            allMembers.find { FamilyLinkValidator.isSameId(it.id, sId) }
        }
        val preservesExSpouseAsFormer = !updatedPerson.spouseId.isNullOrBlank() && (
            selectedCivilStatus.equals("Widowed", ignoreCase = true) ||
                selectedCivilStatus.equals("Annulled", ignoreCase = true) ||
                selectedCivilStatus.equals("Divorced", ignoreCase = true) ||
                (origSpouseObj != null && (!origSpouseObj.isLiving || origSpouseObj.deathDate.isNotBlank()))
            )
        val bridgeBreak = com.example.btproject2.engine.MasterClanBridgeGuard.checkEditMemberSave(
            tree = currentFamilyTree,
            currentMembers = allMembers,
            originalPerson = originalPerson,
            proposedPerson = updatedPerson,
            removedChildIds = removedChildIdsPreview,
            preservesExSpouseAsFormer = preservesExSpouseAsFormer
        )
        if (bridgeBreak != null) {
            com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                activity = this,
                result = bridgeBreak,
                firestoreHelper = firestoreHelper
            )
            return
        }

        setSavingState(true)

        val onSaveCompleted = {
            val currentUserId = authHelper.getCurrentUserId() ?: ""
            val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
            val effectiveTree = updatedPerson.treeId.ifEmpty { TreePreferences.getActiveTreeId(this) }

            firestoreHelper.logActivity(
                treeId = effectiveTree,
                userId = currentUserId,
                userName = currentUserName,
                type = "UPDATE",
                description = "Updated details for ${updatedPerson.standardDisplayName}",
                targetId = updatedPerson.id,
                targetName = updatedPerson.standardDisplayName
            )
            firestoreHelper.addNotification(
                treeId = effectiveTree,
                userId = currentUserId,
                title = "Member Record Updated",
                message = "${updatedPerson.standardDisplayName}'s information was updated.",
                type = "RECORDS",
                targetId = updatedPerson.id
            )

            setSavingState(false)
            val birthYear = FamilyLinkValidator.extractYear(updatedPerson.birthDate)?.toString()
            val meta = buildList {
                add(updatedPerson.gender)
                add(if (updatedPerson.isLiving) "Living" else "Late")
                if (birthYear != null) add("b. $birthYear")
            }.joinToString(" · ")

            branchWaxSealOverlay.playCelebration(
                fullName = updatedPerson.standardDisplayName,
                metaLine = meta,
                lineageNote = "Heritage record updated & synced",
                isUpdate = true
            ) {
                setResult(RESULT_OK, Intent().apply { putExtra("updatedPersonId", updatedPerson.id) })
                finish()
            }
        }

        val vitalStatusChanged = updatedPerson.isLiving != originalPerson.isLiving ||
            updatedPerson.deathDate != originalPerson.deathDate ||
            updatedPerson.deathPlace != originalPerson.deathPlace

        val applyChildLinkDiffs: () -> Unit = {
            val selectedById = selectedChildLinks.associateBy { it.child.id.trim() }
            val toRemoveIds = initialChildLinksById.keys.filter { initId ->
                selectedById.keys.none { FamilyLinkValidator.isSameId(it, initId) }
            }
            val toUpsert = selectedChildLinks.filter { sel ->
                val initEntry = initialChildLinksById.entries.firstOrNull {
                    FamilyLinkValidator.isSameId(it.key, sel.child.id)
                }?.value
                initEntry == null ||
                    !initEntry.relationshipType.equals(sel.relationshipType, ignoreCase = true) ||
                    !sel.optFillMiddleName.isNullOrBlank()
            }

            if (toRemoveIds.isEmpty() && toUpsert.isEmpty()) {
                onSaveCompleted()
            } else {
                var pendingOps = toUpsert.size + toRemoveIds.sumOf { cid ->
                    val child = allMembers.find { FamilyLinkValidator.isSameId(it.id, cid) }
                    val matchesF = child != null && FamilyLinkValidator.isSameId(child.fatherId, updatedPerson.id)
                    val matchesM = child != null && FamilyLinkValidator.isSameId(child.motherId, updatedPerson.id)
                    val matchesAF = child != null && FamilyLinkValidator.isSameId(child.adoptiveFatherId, updatedPerson.id)
                    val matchesAM = child != null && FamilyLinkValidator.isSameId(child.adoptiveMotherId, updatedPerson.id)
                    ((if (matchesF) 1 else 0) + (if (matchesM) 1 else 0) + (if (matchesAF) 1 else 0) + (if (matchesAM) 1 else 0)).coerceAtLeast(1)
                }
                var concurrentConflictMsg: String? = null
                var generalErrorMsg: String? = null

                fun checkChildOpDone(error: Exception? = null) {
                    if (error is FirestoreHelper.ConcurrentLinkConflictException && concurrentConflictMsg == null) {
                        concurrentConflictMsg = error.message.orEmpty()
                    } else if (error != null && generalErrorMsg == null) {
                        generalErrorMsg = error.message ?: "Failed to update a child relationship."
                    }
                    pendingOps--
                    if (pendingOps <= 0) {
                        val conflict = concurrentConflictMsg
                        val otherErr = generalErrorMsg
                        when {
                            conflict != null -> {
                                setSavingState(false)
                                LinkIntegrityShieldDialogs.showConcurrentConflictSheet(this, conflict) {
                                    loadMemberData()
                                }
                            }
                            otherErr != null -> {
                                setSavingState(false)
                                showMessage(
                                    "Child Link Notice",
                                    "${updatedPerson.standardDisplayName}'s details were saved, but one child link could not be updated:\n\n$otherErr"
                                )
                            }
                            else -> onSaveCompleted()
                        }
                    }
                }

                val effectiveTree = updatedPerson.treeId.ifEmpty { TreePreferences.getActiveTreeId(this) }
                val currentUserId = authHelper.getCurrentUserId().orEmpty()
                val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"

                toRemoveIds.forEach { cid ->
                    val child = allMembers.find { FamilyLinkValidator.isSameId(it.id, cid) }
                    if (child != null) {
                        firestoreHelper.logActivity(
                            treeId = effectiveTree,
                            userId = currentUserId,
                            userName = currentUserName,
                            type = "LINK",
                            description = "Removed ${child.standardDisplayName} as child of ${updatedPerson.standardDisplayName}",
                            targetId = child.id,
                            targetName = child.standardDisplayName
                        )
                    }
                    val matchedFather = child != null && FamilyLinkValidator.isSameId(child.fatherId, updatedPerson.id)
                    val matchedMother = child != null && FamilyLinkValidator.isSameId(child.motherId, updatedPerson.id)
                    val matchedAdoptFather = child != null && FamilyLinkValidator.isSameId(child.adoptiveFatherId, updatedPerson.id)
                    val matchedAdoptMother = child != null && FamilyLinkValidator.isSameId(child.adoptiveMotherId, updatedPerson.id)
                    if (matchedFather) {
                        firestoreHelper.updateFather(cid, null, onSuccess = { checkChildOpDone() }, onFailure = { err -> checkChildOpDone(err) })
                    }
                    if (matchedMother) {
                        firestoreHelper.updateMother(cid, null, onSuccess = { checkChildOpDone() }, onFailure = { err -> checkChildOpDone(err) })
                    }
                    if (matchedAdoptFather) {
                        firestoreHelper.updateAdoptiveParent(cid, null, isFemaleParent = false, onSuccess = { checkChildOpDone() }, onFailure = { err -> checkChildOpDone(err) })
                    }
                    if (matchedAdoptMother) {
                        firestoreHelper.updateAdoptiveParent(cid, null, isFemaleParent = true, onSuccess = { checkChildOpDone() }, onFailure = { err -> checkChildOpDone(err) })
                    }
                    if (!matchedFather && !matchedMother && !matchedAdoptFather && !matchedAdoptMother) {
                        checkChildOpDone()
                    }
                }

                toUpsert.forEach { sel ->
                    val child = allMembers.find { FamilyLinkValidator.isSameId(it.id, sel.child.id) } ?: sel.child
                    firestoreHelper.logActivity(
                        treeId = effectiveTree,
                        userId = currentUserId,
                        userName = currentUserName,
                        type = "LINK",
                        description = "Linked ${child.standardDisplayName} (${sel.relationshipType}) as child of ${updatedPerson.standardDisplayName}",
                        targetId = child.id,
                        targetName = child.standardDisplayName
                    )
                    val optFill = sel.optFillMiddleName?.trim()?.takeIf { it.isNotBlank() }
                    firestoreHelper.setChildParent(
                        childId = sel.child.id,
                        parentId = updatedPerson.id,
                        parentGender = updatedPerson.gender,
                        relationshipType = sel.relationshipType,
                        allowSpouseCoParent = sel.allowSpouseCoParent,
                        optFillMiddleName = optFill,
                        isVerifiedConsanguineousBirth = sel.isVerifiedConsanguineousBirth,
                        consanguineousParentageNote = sel.consanguineousParentageNote,
                        jointSpouseId = sel.jointSpouseId,
                        onSuccess = { checkChildOpDone() },
                        onFailure = { err -> checkChildOpDone(err) }
                    )
                }
            }
        }

        val proceedWithUpdatePerson = {
            firestoreHelper.updatePerson(
                updatedPerson,
                onSuccess = { applyChildLinkDiffs() },
                onFailure = { error ->
                    setSavingState(false)
                    if (error is FirestoreHelper.ConcurrentLinkConflictException) {
                        LinkIntegrityShieldDialogs.showConcurrentConflictSheet(this, error.message.orEmpty()) {
                            loadMemberData()
                        }
                    } else {
                        showMessage("Error", "Failed to update member: ${error.message}")
                    }
                }
            )
        }

        if (vitalStatusChanged) {
            firestoreHelper.updateVitalStatus(
                personId = updatedPerson.id,
                isLiving = updatedPerson.isLiving,
                deathDate = updatedPerson.deathDate,
                deathPlace = updatedPerson.deathPlace,
                hasTimelineConflict = updatedPerson.hasTimelineConflict,
                onSuccess = { proceedWithUpdatePerson() },
                onFailure = { error ->
                    setSavingState(false)
                    showMessage("Error", "Failed to update vital status: ${error.message}")
                }
            )
        } else {
            proceedWithUpdatePerson()
        }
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

    private fun setSavingState(saving: Boolean) {
        isSaving = saving
        btnSave.isEnabled = !saving
        if (saving) {
            btnSave.text = "Saving..."
        } else {
            updateActionButtonsLockState(latestValidationSummary)
        }
    }

    private fun showMessage(title: String, message: String) {
        KinTraceModalDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun interceptViewerAccess() {
        val effectiveTree = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)
        val dialog = ActionRestrictedDialog.newInstance(
            treeId = effectiveTree,
            treeName = currentTreeName,
            actionAttempted = "Edit Member Record"
        )
        dialog.onDismissAction = { if (!isFinishing) finish() }
        dialog.show(supportFragmentManager, ActionRestrictedDialog.TAG)
    }

    private fun checkViewerPermissions() {
        val effectiveTree = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        if (effectiveTree.isBlank() || currentUserId.isBlank()) {
            isViewer = true
            interceptViewerAccess()
            return
        }

        firestoreHelper.getTree(
            effectiveTree,
            onSuccess = { tree ->
                if (tree == null) {
                    isViewer = true
                    interceptViewerAccess()
                    return@getTree
                }
                currentFamilyTree = tree
                currentTreeName = tree.name.ifBlank { "Family Tree" }
                if (!isFinishing && !isDestroyed) {
                    tvEditSubtitleHeader.text = "$currentTreeName · Living Branch Record"
                    renderMasterClanKeystoneBadges()
                }
                firestoreHelper.getPrivacySettings(
                    effectiveTree,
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
                                isViewer = true
                                if (!isFinishing && !isDestroyed) {
                                    KinTraceModalDialog.Builder(this)
                                        .setTitle("Tree Edits Paused")
                                        .setMessage("The owner temporarily locked changes on '$currentTreeName'.")
                                        .setPositiveButton("OK") { _, _ -> if (!isFinishing && !isDestroyed) finish() }
                                        .show()
                                }
                            } else if (!caps.canEditProfile) {
                                isViewer = true
                                interceptViewerAccess()
                            } else {
                                isViewer = false
                            }
                        }
                        if (tree.isOwnedBy(currentUserId)) {
                            evaluateRole(null)
                        } else {
                            firestoreHelper.getUserMembership(
                                currentUserId,
                                effectiveTree,
                                onSuccess = { member -> evaluateRole(member) },
                                onFailure = {
                                    isViewer = true
                                    interceptViewerAccess()
                                }
                            )
                        }
                    },
                    onFailure = {
                        isViewer = true
                        interceptViewerAccess()
                    }
                )
            },
            onFailure = {
                isViewer = true
                interceptViewerAccess()
            }
        )
    }

    private fun openPsaBirthCertHelper() {
        psaScanner.open(
            com.example.btproject2.ui.dialogs.PsaBirthCertScannerController.ScanRequest(
                personIdForStorage = currentPerson?.id ?: personId,
                treeFirstName = etFirstName.text?.toString()?.trim().orEmpty(),
                treeLastName = etLastName.text?.toString()?.trim().orEmpty(),
                treeSex = selectedGender,
                treeBirthDate = selectedBirthDate,
                allowRegularFileOption = false,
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
        if (!result.verificationStatus.startsWith("VERIFIED")) return

        val animatedViews = mutableListOf<View>()
        isProgrammaticNameUpdate = true
        if (result.adoptedFirstName != null) {
            etFirstName.setText(result.adoptedFirstName)
            animatedViews.add(etFirstName)
        }
        if (etMiddleName.text.isNullOrBlank() && parsed.childMiddleName.isNotBlank()) {
            etMiddleName.setText(parsed.childMiddleName)
            animatedViews.add(etMiddleName)
        }
        if (result.adoptedLastName != null) {
            etLastName.setText(result.adoptedLastName)
            animatedViews.add(etLastName)
        }
        isProgrammaticNameUpdate = false

        if (selectedBirthDate.isBlank() && parsed.birthDateIso.isNotBlank()) {
            selectedBirthDate = parsed.birthDateIso
            etBirthDate.setText(MemberFormUiHelper.formatDisplayDate(parsed.birthDateIso))
            animatedViews.add(etBirthDate)
        }
        if (etBirthPlace.text.isNullOrBlank() && parsed.birthPlace.isNotBlank()) {
            etBirthPlace.setText(parsed.birthPlace)
            animatedViews.add(etBirthPlace)
        }
        if (::birthOrderBinder.isInitialized && (parsed.birthOrder != null || !parsed.birthType.equals("Single", true))) {
            birthOrderBinder.populateFromPerson(
                Person(
                    birthOrder = parsed.birthOrder,
                    birthType = parsed.birthType,
                    multipleBirthOrder = parsed.multipleBirthOrder
                )
            )
        }
        result.attachedDocument?.let { doc ->
            newlyAttachedPsaDocs.add(doc)
        }
        if (animatedViews.isNotEmpty()) {
            com.example.btproject2.utils.PsaFormFieldAnimator.animateAutoFillCascade(animatedViews)
        }
        updatePassportPreview()
        runLiveValidation()

        val toastDetail = when {
            result.verificationStatus == "VERIFIED_TYPO_KEPT" ->
                "Kept family spelling; RA 9048 spelling note ready to save."
            result.keepPhotoCopy ->
                "Verified offline and queued archival copy for Proof Documents."
            else ->
                "Verified offline — zero photo stored (Privacy Mode)."
        }
        KinTraceAlert.show(this, toastDetail)
    }
}
