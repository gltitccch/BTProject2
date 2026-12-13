package com.example.btproject2.ui.dialogs

import android.animation.ObjectAnimator
import android.app.Dialog
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R
import com.example.btproject2.engine.ChildLinkingEligibilityEngine
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.engine.MemberLinkingEligibilityEngine
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.Person
import com.example.btproject2.ui.views.LiveFieldGuardView
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.LiveGuardMotionHelper
import com.example.btproject2.utils.MemberFormUiHelper
import com.example.btproject2.utils.PhilippineNameRules
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java.util.Locale

/**
 * Searchable member selector BottomSheet with Eligible / Restricted tabs, Motion 01 locked-row
 * recoil, and inline "+ Create New Father / Mother / Spouse" Quick-Create mini-form featuring
 * live on-the-spot field & date validation.
 */
class MemberPickerBottomSheet : BottomSheetDialogFragment() {

    enum class RoleKind {
        FATHER,
        MOTHER,
        ADOPTIVE_FATHER,
        ADOPTIVE_MOTHER,
        SPOUSE
    }

    var candidates: List<Person> = emptyList()
    var optionSubtitles: Map<String, String> = emptyMap()
    var eligibilityPartition: MemberLinkingEligibilityEngine.LinkEligibilityPartition? = null
    var allTreeMembers: List<Person> = emptyList()
    var draftSubjectPerson: Person? = null
    /** When true, Quick-Create stages a local Draft Person without writing to Firestore until parent form saves. */
    var deferPersistence: Boolean = false
    /**
     * When true alongside [deferPersistence], keeps the "Save & Link" button label and skips the
     * "staged as Draft" toast because the caller validates & commits immediately right after dismiss.
     */
    var validateBeforeImmediateCommit: Boolean = false
    /** Optional existing Draft Person to pre-fill when editing a staged Quick-Create parent/spouse inline. */
    var initialDraftPerson: Person? = null
    var skipButtonLabel: String? = null
    var currentAssignedAdoptiveSummary: String? = null
    var onClearAllAdoptiveRequested: (() -> Unit)? = null
    var onMemberPicked: ((Person?) -> Unit)? = null
    var onQuickCreated: ((Person) -> Unit)? = null
    var onRecordBiologicalChildInstead: ((Person) -> Unit)? = null

    private var roleKind: RoleKind = RoleKind.FATHER
    private var treeId: String = ""
    private var selectedPersonId: String? = null
    private var defaultLastName: String = ""
    private var defaultSpouseGender: String = "Female"
    private var startInQuickCreate: Boolean = false
    private var quickGender: String = "Male"
    private var quickBirthRaw: String = ""
    private var quickDeathRaw: String = ""
    private var isSavingQuick: Boolean = false
    private var showingRestrictedTab: Boolean = false

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()

    companion object {
        const val TAG = "MemberPickerBottomSheet"
        const val DRAFT_ID_PREFIX = "draft_quick_"
        fun isDraftPersonId(id: String?): Boolean = !id.isNullOrBlank() && id.startsWith(DRAFT_ID_PREFIX)
        private const val ARG_ROLE = "arg_role"
        private const val ARG_TREE_ID = "arg_tree_id"
        private const val ARG_SELECTED_ID = "arg_selected_id"
        private const val ARG_DEFAULT_LAST = "arg_default_last"
        private const val ARG_DEFAULT_GENDER = "arg_default_gender"
        private const val ARG_START_QUICK = "arg_start_quick"

        fun newInstance(
            roleKind: RoleKind,
            treeId: String,
            selectedPersonId: String? = null,
            defaultLastName: String = "",
            defaultSpouseGender: String = "Female",
            startInQuickCreate: Boolean = false
        ): MemberPickerBottomSheet = MemberPickerBottomSheet().apply {
            arguments = Bundle().apply {
                putString(ARG_ROLE, roleKind.name)
                putString(ARG_TREE_ID, treeId)
                putString(ARG_SELECTED_ID, selectedPersonId.orEmpty())
                putString(ARG_DEFAULT_LAST, defaultLastName)
                putString(ARG_DEFAULT_GENDER, defaultSpouseGender)
                putBoolean(ARG_START_QUICK, startInQuickCreate)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        roleKind = arguments?.getString(ARG_ROLE)?.let {
            runCatching { RoleKind.valueOf(it) }.getOrNull()
        } ?: RoleKind.FATHER
        treeId = arguments?.getString(ARG_TREE_ID).orEmpty()
        selectedPersonId = arguments?.getString(ARG_SELECTED_ID)?.takeIf { it.isNotBlank() }
        defaultLastName = arguments?.getString(ARG_DEFAULT_LAST).orEmpty()
        defaultSpouseGender = arguments?.getString(ARG_DEFAULT_GENDER).orEmpty().ifBlank { "Female" }
        startInQuickCreate = arguments?.getBoolean(ARG_START_QUICK, false) == true
        quickGender = when (roleKind) {
            RoleKind.FATHER, RoleKind.ADOPTIVE_FATHER -> "Male"
            RoleKind.MOTHER, RoleKind.ADOPTIVE_MOTHER -> "Female"
            RoleKind.SPOUSE -> defaultSpouseGender
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener { d ->
            val bottomSheet = (d as? BottomSheetDialog)
                ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.let { sheet ->
                sheet.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                BottomSheetBehavior.from(sheet).apply {
                    state = BottomSheetBehavior.STATE_EXPANDED
                    skipCollapsed = true
                }
            }
        }
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.dialog_member_picker_bottom_sheet, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val roleLabel = when (roleKind) {
            RoleKind.FATHER -> "Father"
            RoleKind.MOTHER -> "Mother"
            RoleKind.ADOPTIVE_FATHER -> "Adoptive Father"
            RoleKind.ADOPTIVE_MOTHER -> "Adoptive Mother"
            RoleKind.SPOUSE -> "Spouse"
        }

        val tvTitle = view.findViewById<TextView>(R.id.tvPickerTitle)
        val tvSubtitle = view.findViewById<TextView>(R.id.tvPickerSubtitle)
        val btnClose = view.findViewById<View>(R.id.btnPickerClose)

        val layoutListMode = view.findViewById<View>(R.id.layoutPickerListMode)
        val layoutQuickMode = view.findViewById<View>(R.id.layoutPickerQuickCreate)
        val tvAdoptiveRuleBanner = view.findViewById<TextView?>(R.id.tvPickerAdoptiveRuleBanner)
        val layoutAssignedAdoptiveBar = view.findViewById<View?>(R.id.layoutPickerAssignedAdoptiveBar)
        val tvAssignedAdoptiveText = view.findViewById<TextView?>(R.id.tvPickerAssignedAdoptiveText)
        val btnClearAllAdoptive = view.findViewById<View?>(R.id.btnPickerClearAllAdoptive)

        val isAdoptiveRole = roleKind == RoleKind.ADOPTIVE_FATHER || roleKind == RoleKind.ADOPTIVE_MOTHER
        tvAdoptiveRuleBanner?.visibility = if (isAdoptiveRole) View.VISIBLE else View.GONE
        if (isAdoptiveRole && !currentAssignedAdoptiveSummary.isNullOrBlank()) {
            layoutAssignedAdoptiveBar?.visibility = View.VISIBLE
            tvAssignedAdoptiveText?.text = "Currently Assigned: $currentAssignedAdoptiveSummary"
            btnClearAllAdoptive?.visibility = if (onClearAllAdoptiveRequested != null) View.VISIBLE else View.GONE
            btnClearAllAdoptive?.setOnClickListener {
                dismiss()
                onClearAllAdoptiveRequested?.invoke()
            }
        } else {
            layoutAssignedAdoptiveBar?.visibility = View.GONE
        }

        val etSearch = view.findViewById<EditText>(R.id.etPickerSearch)
        val btnQuickCreate = view.findViewById<TextView>(R.id.btnPickerQuickCreate)
        val btnSkip = view.findViewById<TextView>(R.id.btnPickerSkip)
        val flSegTrack = view.findViewById<FrameLayout?>(R.id.flMemberPickerSegTrack)
        val viewSegThumb = view.findViewById<View?>(R.id.viewMemberSegThumb)
        val btnTabEligible = view.findViewById<TextView?>(R.id.btnMemberTabEligible)
        val btnTabRestricted = view.findViewById<TextView?>(R.id.btnMemberTabRestricted)
        val itemsContainer = view.findViewById<LinearLayout>(R.id.layoutPickerItems)
        val tvEmpty = view.findViewById<TextView>(R.id.tvPickerEmptyState)

        val btnBackToList = view.findViewById<View>(R.id.btnQuickCreateBackToList)
        val layoutQuickGender = view.findViewById<View>(R.id.layoutQuickGenderToggle)
        val btnQuickMale = view.findViewById<TextView>(R.id.btnQuickGenderMale)
        val btnQuickFemale = view.findViewById<TextView>(R.id.btnQuickGenderFemale)
        val etQuickFirst = view.findViewById<EditText>(R.id.etQuickFirstName)
        val etQuickMiddle = view.findViewById<EditText>(R.id.etQuickMiddleName)
        val etQuickLast = view.findViewById<EditText>(R.id.etQuickLastName)
        val etQuickMaiden = view.findViewById<EditText>(R.id.etQuickMaidenName)
        val guardQuickFirstLast = view.findViewById<LiveFieldGuardView?>(R.id.guardQuickFirstLast)
        val guardQuickMiddleMaiden = view.findViewById<LiveFieldGuardView?>(R.id.guardQuickMiddleMaiden)
        val etQuickBirth = view.findViewById<EditText>(R.id.etQuickBirthDate)
        val btnQuickBirthCal = view.findViewById<View>(R.id.btnQuickBirthCalendar)
        val switchQuickLiving = view.findViewById<Switch>(R.id.switchQuickIsLiving)
        val tvQuickVital = view.findViewById<TextView>(R.id.tvQuickVitalLabel)
        val etQuickDeath = view.findViewById<EditText>(R.id.etQuickDeathDate)
        val guardQuickDates = view.findViewById<LiveFieldGuardView?>(R.id.guardQuickDates)
        val btnQuickSave = view.findViewById<Button>(R.id.btnQuickCreateSave)

        val partition = eligibilityPartition
        val hasPartition = partition != null
        val totalMembersInList = if (partition != null) {
            partition.eligible.size + partition.restricted.size
        } else {
            candidates.size
        }

        tvTitle.text = if (startInQuickCreate) "Create New $roleLabel" else "Select $roleLabel"
        tvSubtitle.text = when (roleKind) {
            RoleKind.FATHER -> if (hasPartition) {
                "Showing eligible male ancestors. Impossible links are pre-locked in Restricted."
            } else {
                "Search existing male members or create a father record without losing your form"
            }
            RoleKind.MOTHER -> if (hasPartition) {
                "Showing eligible female ancestors. Impossible links are pre-locked in Restricted."
            } else {
                "Search existing female members or create a mother record without losing your form"
            }
            RoleKind.ADOPTIVE_FATHER -> if (hasPartition) {
                "Showing eligible male legal adopters. Biological father stays preserved."
            } else {
                "Search existing male members or create an adoptive father without changing biological parentage"
            }
            RoleKind.ADOPTIVE_MOTHER -> if (hasPartition) {
                "Showing eligible female legal adopters. Biological mother stays preserved."
            } else {
                "Search existing female members or create an adoptive mother without changing biological parentage"
            }
            RoleKind.SPOUSE -> if (hasPartition) {
                "Showing eligible partners. Prohibited or circular links are pre-locked in Restricted."
            } else {
                "Search eligible members or create a spouse record without losing your form"
            }
        }
        btnQuickCreate.text = "+ Create New $roleLabel"
        val normalQuickSaveLabel = if (deferPersistence && !validateBeforeImmediateCommit) {
            "Save Draft $roleLabel"
        } else {
            "Save & Link $roleLabel"
        }
        btnQuickSave.text = normalQuickSaveLabel
        skipButtonLabel?.takeIf { it.isNotBlank() }?.let { btnSkip.text = it }

        flSegTrack?.visibility = if (hasPartition) View.VISIBLE else View.GONE

        // Auto-default spouse Quick-Create gender to opposite of draftSubjectPerson when known
        if (roleKind == RoleKind.SPOUSE) {
            val subjGender = draftSubjectPerson?.gender.orEmpty().trim()
            if (subjGender.equals("Male", ignoreCase = true)) {
                quickGender = "Female"
            } else if (subjGender.equals("Female", ignoreCase = true)) {
                quickGender = "Male"
            }
        }

        // Pre-fill existing staged draft if user is editing a Draft inline
        initialDraftPerson?.let { initDraft ->
            if (initDraft.firstName.isNotBlank()) etQuickFirst.setText(initDraft.firstName)
            if (initDraft.middleName.isNotBlank()) etQuickMiddle.setText(initDraft.middleName)
            if (initDraft.lastName.isNotBlank()) etQuickLast.setText(initDraft.lastName)
            if (initDraft.maidenName.isNotBlank()) etQuickMaiden.setText(initDraft.maidenName)
            if (initDraft.birthDate.isNotBlank()) {
                quickBirthRaw = initDraft.birthDate
                etQuickBirth.setText(MemberFormUiHelper.formatDisplayDate(initDraft.birthDate))
            }
            if (initDraft.gender.isNotBlank() && roleKind == RoleKind.SPOUSE) {
                quickGender = initDraft.gender
            }
            switchQuickLiving.isChecked = initDraft.isLiving
            if (!initDraft.isLiving && initDraft.deathDate.isNotBlank()) {
                quickDeathRaw = initDraft.deathDate
                etQuickDeath.setText(MemberFormUiHelper.formatDisplayDate(initDraft.deathDate))
            }
        } ?: run {
            if (defaultLastName.isNotBlank() && roleKind == RoleKind.FATHER) {
                etQuickLast.setText(defaultLastName)
            }
        }

        fun updateQuickGenderUi() {
            layoutQuickGender.visibility = if (roleKind == RoleKind.SPOUSE) View.VISIBLE else View.GONE
            MemberFormUiHelper.styleSelectableChip(btnQuickMale, quickGender.equals("Male", ignoreCase = true))
            MemberFormUiHelper.styleSelectableChip(btnQuickFemale, quickGender.equals("Female", ignoreCase = true))
            etQuickMaiden.visibility = if (quickGender.equals("Female", ignoreCase = true)) View.VISIBLE else View.GONE
        }

        fun buildQuickDraftPerson(): Person {
            val firstRaw = etQuickFirst.text?.toString()?.trim().orEmpty()
            val middleRaw = etQuickMiddle.text?.toString()?.trim().orEmpty()
            val lastRaw = etQuickLast.text?.toString()?.trim().orEmpty()
            val maidenRaw = etQuickMaiden.text?.toString()?.trim().orEmpty()
            val typedBirth = etQuickBirth.text?.toString()?.trim().orEmpty()
            val effectiveBirth = when {
                typedBirth.isBlank() -> ""
                quickBirthRaw.isNotBlank() && MemberFormUiHelper.formatDisplayDate(quickBirthRaw) == typedBirth -> quickBirthRaw
                else -> typedBirth
            }
            val isLiving = switchQuickLiving.isChecked
            val typedDeath = etQuickDeath.text?.toString()?.trim().orEmpty()
            val effectiveDeath = if (isLiving) "" else when {
                typedDeath.isBlank() -> ""
                quickDeathRaw.isNotBlank() && MemberFormUiHelper.formatDisplayDate(quickDeathRaw) == typedDeath -> quickDeathRaw
                else -> typedDeath
            }
            return Person(
                id = "",
                firstName = PhilippineNameRules.toTitleCaseName(firstRaw),
                middleName = PhilippineNameRules.toTitleCaseName(middleRaw),
                lastName = PhilippineNameRules.toTitleCaseName(lastRaw),
                maidenName = if (quickGender.equals("Female", ignoreCase = true)) {
                    PhilippineNameRules.toTitleCaseName(maidenRaw)
                } else "",
                gender = quickGender,
                birthDate = effectiveBirth,
                isLiving = isLiving,
                deathDate = effectiveDeath,
                maritalStatus = "Single",
                treeId = treeId,
                createdBy = authHelper.getCurrentUserId().orEmpty()
            )
        }

        val touchedQuickFields = mutableSetOf<String>()
        var wasQuickBlocked = false

        fun runQuickLiveValidation(enforceAll: Boolean = false): Boolean {
            val firstRaw = etQuickFirst.text?.toString().orEmpty()
            val lastRaw = etQuickLast.text?.toString().orEmpty()
            val middleRaw = etQuickMiddle.text?.toString().orEmpty()
            val maidenRaw = etQuickMaiden.text?.toString().orEmpty()

            val firstIssue = MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_FIRST_NAME,
                value = firstRaw,
                fieldLabel = "First Name",
                required = true,
                enforceRequired = enforceAll || "first" in touchedQuickFields
            )
            val lastIssue = MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_LAST_NAME,
                value = lastRaw,
                fieldLabel = "Last Name",
                required = true,
                enforceRequired = enforceAll || "last" in touchedQuickFields
            )

            val primaryNameIssue = firstIssue ?: lastIssue
            if (primaryNameIssue != null) {
                val targetView = if (firstIssue != null) etQuickFirst else etQuickLast
                val otherView = if (firstIssue != null) etQuickLast else etQuickFirst
                LiveGuardMotionHelper.restoreFieldBackground(otherView)
                guardQuickFirstLast?.showIssue(
                    issue = primaryNameIssue,
                    targetFieldView = targetView,
                    forcePulse = enforceAll
                ) {
                    val cleaned = primaryNameIssue.fixPayload
                    if (!cleaned.isNullOrBlank()) {
                        if (firstIssue != null) etQuickFirst.setText(cleaned) else etQuickLast.setText(cleaned)
                    }
                }
            } else {
                LiveGuardMotionHelper.restoreFieldBackground(etQuickFirst)
                LiveGuardMotionHelper.restoreFieldBackground(etQuickLast)
                guardQuickFirstLast?.showVerifiedAndCollapse("Names Verified", "\"${firstRaw.trim()} ${lastRaw.trim()}\" is valid.")
            }

            val middleIssue = MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_MIDDLE_NAME,
                value = middleRaw,
                fieldLabel = "Middle Name",
                required = false,
                enforceRequired = false
            )
            val maidenIssue = if (quickGender.equals("Female", ignoreCase = true)) {
                MemberFormLiveValidator.validatePersonalNameLive(
                    fieldKey = MemberFormLiveValidator.FIELD_MAIDEN_NAME,
                    value = maidenRaw,
                    fieldLabel = "Maiden Surname",
                    required = false,
                    enforceRequired = false
                )
            } else null
            val optNameIssue = middleIssue ?: maidenIssue
            if (optNameIssue != null) {
                val targetOpt = if (middleIssue != null) etQuickMiddle else etQuickMaiden
                val otherOpt = if (middleIssue != null) etQuickMaiden else etQuickMiddle
                LiveGuardMotionHelper.restoreFieldBackground(otherOpt)
                guardQuickMiddleMaiden?.showIssue(
                    issue = optNameIssue,
                    targetFieldView = targetOpt,
                    forcePulse = enforceAll
                ) {
                    val cleaned = optNameIssue.fixPayload
                    if (!cleaned.isNullOrBlank()) {
                        if (middleIssue != null) etQuickMiddle.setText(cleaned) else etQuickMaiden.setText(cleaned)
                    }
                }
            } else {
                LiveGuardMotionHelper.restoreFieldBackground(etQuickMiddle)
                LiveGuardMotionHelper.restoreFieldBackground(etQuickMaiden)
                guardQuickMiddleMaiden?.showVerifiedAndCollapse("Name Verified")
            }

            // Dates live check (future birth/death, passing before birth, >130y living)
            val draftPerson = buildQuickDraftPerson()
            val memberContext = allTreeMembers.ifEmpty { candidates }
            var dateIssue: MemberFormLiveValidator.FieldValidationIssue? = null
            var dateTargetView: View = etQuickBirth

            if (draftPerson.birthDate.isNotBlank() && FamilyLinkValidator.isDateInFuture(draftPerson.birthDate)) {
                dateIssue = MemberFormLiveValidator.FieldValidationIssue(
                    fieldKey = MemberFormLiveValidator.FIELD_BIRTH_DATE,
                    stepIndex = 2,
                    severity = MemberFormLiveValidator.GuardSeverity.BLOCKING,
                    title = "Birthdate Cannot Be in the Future",
                    badge = "Blocked",
                    message = "Birthdate (${draftPerson.birthDate}) is after today."
                )
                dateTargetView = etQuickBirth
            } else if (draftPerson.isLiving && draftPerson.birthDate.isNotBlank()) {
                val age = FamilyLinkValidator.calculateAgeYears(draftPerson.birthDate)
                if (age != null && age > 130) {
                    dateIssue = MemberFormLiveValidator.FieldValidationIssue(
                        fieldKey = MemberFormLiveValidator.FIELD_BIRTH_DATE,
                        stepIndex = 2,
                        severity = MemberFormLiveValidator.GuardSeverity.BLOCKING,
                        title = "Age Limit Exceeded ($age yrs)",
                        badge = "Blocked",
                        message = "Recorded age ($age yrs) exceeds 130 years for a living person. Switch Vital Status to Deceased or adjust birthdate.",
                        fixLabel = "Mark Deceased",
                        fixType = MemberFormLiveValidator.FixActionType.MARK_DECEASED
                    )
                    dateTargetView = etQuickBirth
                }
            }

            if (dateIssue == null && !draftPerson.isLiving && draftPerson.deathDate.isNotBlank()) {
                dateIssue = MemberFormLiveValidator.validatePassingDateLive(
                    person = draftPerson,
                    proposedDeathDate = draftPerson.deathDate,
                    allMembers = memberContext
                )
                if (dateIssue != null) dateTargetView = etQuickDeath
            }

            // Live role compatibility check (stops parent/spouse birthdate & gender conflicts immediately!)
            var isGenderIssue = false
            val subjectLive = draftSubjectPerson
            if (dateIssue == null && subjectLive != null && (draftPerson.birthDate.isNotBlank() || roleKind == RoleKind.SPOUSE)) {
                val roleResLive = when (roleKind) {
                    RoleKind.FATHER -> FamilyLinkValidator.validateParentChild(draftPerson, subjectLive, "father", memberContext)
                    RoleKind.MOTHER -> FamilyLinkValidator.validateParentChild(draftPerson, subjectLive, "mother", memberContext)
                    RoleKind.ADOPTIVE_FATHER -> FamilyLinkValidator.validateAdoptiveParentSlot(draftPerson, subjectLive, "adoptive father", memberContext)
                    RoleKind.ADOPTIVE_MOTHER -> FamilyLinkValidator.validateAdoptiveParentSlot(draftPerson, subjectLive, "adoptive mother", memberContext)
                    RoleKind.SPOUSE -> FamilyLinkValidator.validateSpouse(subjectLive, draftPerson, memberContext)
                }
                if (!roleResLive.isValid) {
                    val err = roleResLive.errors.first()
                    val errTextLower = "${err.title} ${err.message}".lowercase()
                    isGenderIssue = errTextLower.contains("gender") || errTextLower.contains("same-sex")
                    val isAdoptiveRole = roleKind == RoleKind.ADOPTIVE_FATHER || roleKind == RoleKind.ADOPTIVE_MOTHER
                    val isParentRole = roleKind == RoleKind.FATHER || roleKind == RoleKind.MOTHER || isAdoptiveRole
                    val smartCutoff = if (!isGenderIssue && isParentRole) {
                        MemberFormLiveValidator.buildParentBirthYearCutoffHint(subjectLive, isAdoptive = isAdoptiveRole)
                    } else null
                    dateIssue = MemberFormLiveValidator.FieldValidationIssue(
                        fieldKey = if (isGenderIssue) "gender" else MemberFormLiveValidator.FIELD_BIRTH_DATE,
                        stepIndex = 2,
                        severity = MemberFormLiveValidator.GuardSeverity.BLOCKING,
                        title = err.title,
                        badge = "Blocked",
                        message = err.message,
                        cutoffHint = smartCutoff
                    )
                    dateTargetView = if (isGenderIssue) layoutQuickGender else etQuickBirth
                }
            }

            if (dateIssue != null) {
                val isLivingFix = dateIssue.fixType == MemberFormLiveValidator.FixActionType.MARK_DECEASED
                val isDeathClearFix = dateIssue.fixType == MemberFormLiveValidator.FixActionType.CLEAR_DEATH_DATE
                if (isGenderIssue) {
                    // Never flash red on the birthdate field when the error is a gender rule!
                    LiveGuardMotionHelper.restoreFieldBackground(etQuickBirth)
                    LiveGuardMotionHelper.restoreFieldBackground(etQuickDeath)
                }
                guardQuickDates?.showIssue(
                    issue = dateIssue,
                    targetFieldView = if (isGenderIssue) null else dateTargetView,
                    forcePulse = enforceAll
                ) {
                    when {
                        isLivingFix -> switchQuickLiving.isChecked = false
                        isDeathClearFix -> {
                            quickDeathRaw = ""
                            etQuickDeath.text?.clear()
                        }
                    }
                }
            } else {
                LiveGuardMotionHelper.restoreFieldBackground(etQuickBirth)
                LiveGuardMotionHelper.restoreFieldBackground(etQuickDeath)
                guardQuickDates?.showVerifiedAndCollapse("Timeline Verified")
            }

            val blockingCount = listOfNotNull(primaryNameIssue, optNameIssue, dateIssue).size
            val isBlockedNow = blockingCount > 0
            if (!isSavingQuick) {
                LiveGuardMotionHelper.setPrimaryCtaBlocked(
                    button = btnQuickSave,
                    isBlocked = isBlockedNow,
                    normalLabel = normalQuickSaveLabel,
                    blockedLabel = if (blockingCount == 1) "Resolve 1 Issue to Save" else "Resolve $blockingCount Issues to Save",
                    wasBlockedBefore = wasQuickBlocked
                )
            }
            wasQuickBlocked = isBlockedNow
            return !isBlockedNow
        }

        btnQuickMale.setOnClickListener {
            quickGender = "Male"
            updateQuickGenderUi()
            runQuickLiveValidation()
        }
        btnQuickFemale.setOnClickListener {
            quickGender = "Female"
            updateQuickGenderUi()
            runQuickLiveValidation()
        }
        updateQuickGenderUi()

        fun showListMode() {
            tvTitle.text = "Select $roleLabel"
            layoutListMode.visibility = View.VISIBLE
            layoutQuickMode.visibility = View.GONE
        }

        fun showQuickCreateMode() {
            tvTitle.text = "Create New $roleLabel"
            layoutListMode.visibility = View.GONE
            layoutQuickMode.visibility = View.VISIBLE
            runQuickLiveValidation(enforceAll = false)
        }

        if (startInQuickCreate || totalMembersInList == 0) {
            showQuickCreateMode()
        } else {
            showListMode()
        }

        fun updateSegmentThumb(animate: Boolean) {
            if (!hasPartition) return
            val track = flSegTrack ?: return
            val thumb = viewSegThumb ?: return
            track.post {
                val innerW = (track.width - track.paddingLeft - track.paddingRight).coerceAtLeast(0)
                val halfW = innerW / 2
                if (thumb.layoutParams.width != halfW) {
                    thumb.layoutParams = thumb.layoutParams.apply { width = halfW }
                }
                val targetX = if (showingRestrictedTab) halfW.toFloat() else 0f
                if (animate) {
                    ObjectAnimator.ofFloat(thumb, "translationX", thumb.translationX, targetX).apply {
                        duration = 240L
                        interpolator = DecelerateInterpolator(1.5f)
                        start()
                    }
                } else {
                    thumb.translationX = targetX
                }
            }
            val ctx = requireContext()
            btnTabEligible?.setTextColor(
                ContextCompat.getColor(ctx, if (!showingRestrictedTab) R.color.text_primary else R.color.text_secondary)
            )
            btnTabEligible?.setTypeface(null, if (!showingRestrictedTab) Typeface.BOLD else Typeface.NORMAL)
            btnTabRestricted?.setTextColor(
                ContextCompat.getColor(ctx, if (showingRestrictedTab) R.color.text_primary else R.color.text_secondary)
            )
            btnTabRestricted?.setTypeface(null, if (showingRestrictedTab) Typeface.BOLD else Typeface.NORMAL)
        }

        fun bindCommonAvatarAndName(row: View, person: Person): Pair<TextView, View> {
            val tvAv = row.findViewById<TextView>(R.id.tvPickerRowAvatar)
            val tvName = row.findViewById<TextView>(R.id.tvPickerRowName)
            com.example.btproject2.utils.GenderMedallionPalette.bindAvatarMedallion(
                context = requireContext(),
                textView = tvAv,
                photoView = null,
                person = person,
                sizeDp = 38,
                strokeDp = 2.0f
            )
            tvName.text = person.formalFullName.ifBlank { person.standardDisplayName }
            val contentWrap = row.findViewById<View>(R.id.layoutPickerRowContent) ?: row
            return tvAv to contentWrap
        }

        fun renderCandidates(query: String) {
            itemsContainer.removeAllViews()
            val inflater = LayoutInflater.from(requireContext())
            val q = query.trim()

            if (partition != null) {
                val filteredEligible = if (q.isEmpty()) partition.eligible else partition.eligible.filter {
                    ChildLinkingEligibilityEngine.matchesSearchQuery(it.person, q)
                }
                val filteredRestricted = if (q.isEmpty()) partition.restricted else partition.restricted.filter { cand ->
                    ChildLinkingEligibilityEngine.matchesSearchQuery(cand.person, q) ||
                        cand.reason.contains(q, ignoreCase = true)
                }

                btnTabEligible?.text = "Eligible (${filteredEligible.size})"
                btnTabRestricted?.text = if (isAdoptiveRole) {
                    "Restricted · RA 11642 (${filteredRestricted.size})"
                } else {
                    "Restricted (${filteredRestricted.size})"
                }

                if (!showingRestrictedTab) {
                    if (filteredEligible.isEmpty()) {
                        tvEmpty.visibility = View.VISIBLE
                        tvEmpty.text = if (partition.eligible.isEmpty()) {
                            "No eligible $roleLabel candidates right now. Tap Restricted above to see why other members are locked, or + Create New $roleLabel."
                        } else {
                            "No eligible relatives match \"$q\"."
                        }
                    } else {
                        tvEmpty.visibility = View.GONE
                        for (cand in filteredEligible) {
                            val person = cand.person
                            val row = inflater.inflate(R.layout.item_member_picker_row, itemsContainer, false)
                            val (tvAv, contentWrap) = bindCommonAvatarAndName(row, person)
                            val tvMeta = row.findViewById<TextView>(R.id.tvPickerRowMeta)
                            val tvSelected = row.findViewById<TextView>(R.id.tvPickerRowSelected)

                            val bYear = FamilyLinkValidator.extractYear(person.birthDate)?.toString()
                            val metaParts = buildList {
                                if (bYear != null) add("b. $bYear")
                                if (!person.isLiving) add("Late")
                                if (person.maidenName.isNotBlank() && !person.maidenName.equals(person.lastName, ignoreCase = true)) {
                                    add("Maiden: ${person.maidenName}")
                                }
                                if (cand.subtitle.isNotBlank()) add(cand.subtitle)
                                if (isAdoptiveRole && !cand.jointSpouseBadgeLabel.isNullOrBlank() &&
                                    !cand.subtitle.contains(cand.jointSpouseBadgeLabel, ignoreCase = true)
                                ) {
                                    add(cand.jointSpouseBadgeLabel)
                                }
                            }
                            tvMeta.text = metaParts.joinToString(" · ").ifBlank { person.gender.ifBlank { "Family Member" } }
                            tvMeta.setTextColor(
                                ContextCompat.getColor(
                                    requireContext(),
                                    if (cand.isLegallyUnacceptableReview) R.color.audit_critical_text else R.color.text_secondary
                                )
                            )

                            val isCurrent = cand.isCurrentlySelected ||
                                (!selectedPersonId.isNullOrBlank() && FamilyLinkValidator.isSameId(selectedPersonId, person.id))
                            if (isCurrent) {
                                tvSelected.visibility = View.VISIBLE
                                tvSelected.text = "Selected"
                                tvSelected.setTextColor(ContextCompat.getColor(requireContext(), R.color.gold_accent))
                                tvSelected.setBackgroundResource(R.drawable.bg_passport_banner_soft)
                                contentWrap.setBackgroundResource(R.drawable.bg_passport_banner_soft)
                            } else if (cand.isLegallyUnacceptableReview) {
                                tvSelected.visibility = View.VISIBLE
                                tvSelected.text = cand.legalWarningBadge ?: "PEDIGREE COLLAPSE"
                                tvSelected.setTextColor(ContextCompat.getColor(requireContext(), R.color.audit_critical_text))
                                tvSelected.setBackgroundResource(R.drawable.bg_live_guard_badge_error)
                                contentWrap.setBackgroundResource(0)
                            } else if (isAdoptiveRole && !cand.adoptionBadgeLabel.isNullOrBlank()) {
                                tvSelected.visibility = View.VISIBLE
                                tvSelected.text = cand.adoptionBadgeLabel
                                tvSelected.setTextColor(ContextCompat.getColor(requireContext(), R.color.gold_accent))
                                tvSelected.setBackgroundResource(R.drawable.bg_passport_banner_soft)
                                contentWrap.setBackgroundResource(0)
                            } else {
                                tvSelected.visibility = View.GONE
                                contentWrap.setBackgroundResource(0)
                            }

                            row.setOnClickListener {
                                onMemberPicked?.invoke(person)
                                dismiss()
                            }
                            itemsContainer.addView(row)
                        }
                    }
                } else {
                    if (filteredRestricted.isEmpty()) {
                        tvEmpty.visibility = View.VISIBLE
                        tvEmpty.text = if (partition.restricted.isEmpty()) {
                            "No restricted relatives for this slot."
                        } else {
                            "No restricted relatives match \"$q\"."
                        }
                    } else {
                        tvEmpty.visibility = View.GONE
                        for (locked in filteredRestricted) {
                            val person = locked.person
                            val row = inflater.inflate(R.layout.item_member_picker_row, itemsContainer, false)
                            val (tvAv, contentWrap) = bindCommonAvatarAndName(row, person)
                            val tvMeta = row.findViewById<TextView>(R.id.tvPickerRowMeta)
                            val tvBadge = row.findViewById<TextView>(R.id.tvPickerRowSelected)

                            val bYear = FamilyLinkValidator.extractYear(person.birthDate)?.toString()
                            tvMeta.text = buildString {
                                if (bYear != null) append("b. $bYear · ")
                                append(locked.reason)
                            }
                            tvMeta.setTextColor(ContextCompat.getColor(requireContext(), R.color.audit_critical_text))

                            tvBadge.visibility = View.VISIBLE
                            tvBadge.text = "Restricted"
                            tvBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.audit_critical_text))
                            tvBadge.setBackgroundResource(R.drawable.bg_live_guard_badge_error)

                            tvAv.setBackgroundResource(R.drawable.bg_ledger_circle_error)
                            tvAv.setTextColor(ContextCompat.getColor(requireContext(), R.color.audit_critical_text))
                            contentWrap.alpha = 0.80f

                            row.setOnClickListener {
                                val subj = draftSubjectPerson
                                val canRedirectBioChild = roleKind == RoleKind.SPOUSE &&
                                    onRecordBiologicalChildInstead != null &&
                                    subj != null &&
                                    subj.gender.isNotBlank() &&
                                    person.gender.isNotBlank() &&
                                    !subj.gender.equals(person.gender, ignoreCase = true) &&
                                    run {
                                        val f = if (subj.gender.equals("Male", ignoreCase = true)) subj else person
                                        val m = if (subj.gender.equals("Male", ignoreCase = true)) person else subj
                                        val coCheck = FamilyLinkValidator.validateCoParents(f, m, allTreeMembers, skipDeepTraces = false)
                                        !coCheck.isValid && FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck)
                                    }
                                if (canRedirectBioChild && subj != null) {
                                    val f = if (subj.gender.equals("Male", ignoreCase = true)) subj else person
                                    val m = if (subj.gender.equals("Male", ignoreCase = true)) person else subj
                                    val relSummary = FamilyLinkValidator.resolveConsanguineousRelationshipSummary(f, m, allTreeMembers)
                                    val isBloodRel = FamilyLinkValidator.areCoParentsBloodRelated(f, m, allTreeMembers)
                                    val tagLabel = if (isBloodRel) "PEDIGREE COLLAPSE" else "NON-MARITAL · ART. 38"
                                    com.example.btproject2.utils.KinTraceModalDialog.Builder(requireContext())
                                        .setTitle("Legal Marriage Blocked (Art. 37 / 38)")
                                        .setMessage(
                                            "${subj.standardDisplayName} and ${person.standardDisplayName} cannot be legally married ($relSummary).\n\n" +
                                                "${locked.reason}\n\n" +
                                                "Did they have a real biological child together? You can record the biological child without a marriage link — tagged as Legally Unacceptable ($tagLabel) with double solid red lines (══)."
                                        )
                                        .setPositiveButton("Record Biological Child Instead") { _, _ ->
                                            dismiss()
                                            onRecordBiologicalChildInstead?.invoke(person)
                                        }
                                        .setNegativeButton("Keep Blocked", null)
                                        .show()
                                } else {
                                    LiveGuardMotionHelper.playRecoil(row)
                                }
                            }
                            itemsContainer.addView(row)
                        }
                    }
                }
                return
            }

            // Legacy fallback mode when caller supplied flat `candidates`
            val qLow = q.lowercase(Locale.ROOT)
            val filtered = if (qLow.isEmpty()) {
                candidates
            } else {
                candidates.filter { p -> ChildLinkingEligibilityEngine.matchesSearchQuery(p, query) }
            }
            tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
            for (person in filtered) {
                val row = inflater.inflate(R.layout.item_member_picker_row, itemsContainer, false)
                val (tvAv, contentWrap) = bindCommonAvatarAndName(row, person)
                val tvMeta = row.findViewById<TextView>(R.id.tvPickerRowMeta)
                val tvSelected = row.findViewById<TextView>(R.id.tvPickerRowSelected)

                val extraNote = optionSubtitles[person.id]
                val bYear = FamilyLinkValidator.extractYear(person.birthDate)?.toString()
                val metaParts = buildList {
                    if (bYear != null) add("b. $bYear")
                    if (!person.isLiving) add("Late")
                    if (person.maidenName.isNotBlank() && !person.maidenName.equals(person.lastName, ignoreCase = true)) {
                        add("Maiden: ${person.maidenName}")
                    }
                    if (!extraNote.isNullOrBlank()) add(extraNote)
                }
                tvMeta.text = metaParts.joinToString(" · ").ifBlank { person.gender.ifBlank { "Family Member" } }

                val isCurrent = !selectedPersonId.isNullOrBlank() &&
                    FamilyLinkValidator.isSameId(selectedPersonId, person.id)
                tvSelected.visibility = if (isCurrent) View.VISIBLE else View.GONE
                contentWrap.setBackgroundResource(if (isCurrent) R.drawable.bg_passport_banner_soft else 0)

                row.setOnClickListener {
                    onMemberPicked?.invoke(person)
                    dismiss()
                }
                itemsContainer.addView(row)
            }
        }

        if (hasPartition) {
            updateSegmentThumb(animate = false)
            btnTabEligible?.setOnClickListener {
                if (showingRestrictedTab) {
                    showingRestrictedTab = false
                    updateSegmentThumb(animate = true)
                    renderCandidates(etSearch.text?.toString().orEmpty())
                }
            }
            btnTabRestricted?.setOnClickListener {
                if (!showingRestrictedTab) {
                    showingRestrictedTab = true
                    updateSegmentThumb(animate = true)
                    renderCandidates(etSearch.text?.toString().orEmpty())
                }
            }
        }

        renderCandidates("")
        etSearch.doOnTextChanged { text, _, _, _ ->
            renderCandidates(text?.toString().orEmpty())
        }

        btnClose.setOnClickListener { dismiss() }
        btnSkip.setOnClickListener {
            onMemberPicked?.invoke(null)
            dismiss()
        }
        btnQuickCreate.setOnClickListener { showQuickCreateMode() }
        btnBackToList.setOnClickListener {
            if (totalMembersInList == 0) {
                dismiss()
            } else {
                showListMode()
            }
        }

        // Live validation listeners inside Quick-Create mode
        etQuickFirst.doOnTextChanged { _, _, _, _ -> runQuickLiveValidation() }
        etQuickLast.doOnTextChanged { _, _, _, _ -> runQuickLiveValidation() }
        etQuickMiddle.doOnTextChanged { _, _, _, _ -> runQuickLiveValidation() }
        etQuickMaiden.doOnTextChanged { _, _, _, _ -> runQuickLiveValidation() }
        etQuickBirth.doOnTextChanged { _, _, _, _ -> runQuickLiveValidation() }
        etQuickDeath.doOnTextChanged { _, _, _, _ -> runQuickLiveValidation() }

        etQuickFirst.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                touchedQuickFields.add("first")
                runQuickLiveValidation()
            }
        }
        etQuickLast.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                touchedQuickFields.add("last")
                runQuickLiveValidation()
            }
        }

        btnQuickBirthCal.setOnClickListener {
            MemberFormUiHelper.showDateOrYearPickerDialog(
                context = requireContext(),
                title = "$roleLabel Birthdate",
                initialDateRaw = etQuickBirth.text?.toString().orEmpty(),
                maxToday = true
            ) { raw, display ->
                quickBirthRaw = raw
                etQuickBirth.setText(display)
                runQuickLiveValidation()
            }
        }

        switchQuickLiving.setOnCheckedChangeListener { _, isChecked ->
            tvQuickVital.text = if (isChecked) "Living" else "Deceased"
            etQuickDeath.visibility = if (isChecked) View.GONE else View.VISIBLE
            if (isChecked) {
                quickDeathRaw = ""
                etQuickDeath.text?.clear()
            }
            runQuickLiveValidation()
        }

        btnQuickSave.setOnClickListener {
            if (isSavingQuick) return@setOnClickListener
            touchedQuickFields.addAll(listOf("first", "last"))
            if (!runQuickLiveValidation(enforceAll = true)) {
                return@setOnClickListener
            }

            val newPerson = buildQuickDraftPerson()
            val memberList = allTreeMembers.ifEmpty { candidates }
            val sanity = FamilyLinkValidator.validatePersonComprehensive(newPerson, memberList)
            if (!sanity.isValid) {
                val err = sanity.errors.first()
                guardQuickDates?.showIssue(
                    issue = MemberFormLiveValidator.FieldValidationIssue(
                        fieldKey = MemberFormLiveValidator.FIELD_BIRTH_DATE,
                        stepIndex = 2,
                        severity = MemberFormLiveValidator.GuardSeverity.BLOCKING,
                        title = err.title,
                        badge = "Blocked",
                        message = err.message
                    ),
                    targetFieldView = etQuickBirth,
                    forcePulse = true
                )
                return@setOnClickListener
            }

            // Role compatibility pre-validation when caller provides the draft subject member
            val subject = draftSubjectPerson
            if (subject != null) {
                val roleRes = when (roleKind) {
                    RoleKind.FATHER -> FamilyLinkValidator.validateParentChild(newPerson, subject, "father", memberList)
                    RoleKind.MOTHER -> FamilyLinkValidator.validateParentChild(newPerson, subject, "mother", memberList)
                    RoleKind.ADOPTIVE_FATHER -> FamilyLinkValidator.validateAdoptiveParentSlot(newPerson, subject, "adoptive father", memberList)
                    RoleKind.ADOPTIVE_MOTHER -> FamilyLinkValidator.validateAdoptiveParentSlot(newPerson, subject, "adoptive mother", memberList)
                    RoleKind.SPOUSE -> FamilyLinkValidator.validateSpouse(subject, newPerson, memberList)
                }
                if (!roleRes.isValid) {
                    val err = roleRes.errors.first()
                    val errLower = "${err.title} ${err.message}".lowercase()
                    val isGenderErr = errLower.contains("gender") || errLower.contains("same-sex")
                    if (isGenderErr) {
                        LiveGuardMotionHelper.restoreFieldBackground(etQuickBirth)
                        LiveGuardMotionHelper.restoreFieldBackground(etQuickDeath)
                    }
                    val isAdoptiveRole = roleKind == RoleKind.ADOPTIVE_FATHER || roleKind == RoleKind.ADOPTIVE_MOTHER
                    val isParentRole = roleKind == RoleKind.FATHER || roleKind == RoleKind.MOTHER || isAdoptiveRole
                    val smartCutoff = if (!isGenderErr && isParentRole) {
                        MemberFormLiveValidator.buildParentBirthYearCutoffHint(subject, isAdoptive = isAdoptiveRole)
                    } else null
                    guardQuickDates?.showIssue(
                        issue = MemberFormLiveValidator.FieldValidationIssue(
                            fieldKey = if (isGenderErr) "gender" else MemberFormLiveValidator.FIELD_BIRTH_DATE,
                            stepIndex = 2,
                            severity = MemberFormLiveValidator.GuardSeverity.BLOCKING,
                            title = err.title,
                            badge = "Blocked",
                            message = err.message,
                            cutoffHint = smartCutoff
                        ),
                        targetFieldView = if (isGenderErr) null else etQuickBirth,
                        forcePulse = true
                    )
                    return@setOnClickListener
                }
            }

            fun persistQuickCreatedPerson() {
                if (deferPersistence) {
                    val draftId = initialDraftPerson?.id?.takeIf { isDraftPersonId(it) }
                        ?: "${DRAFT_ID_PREFIX}${java.util.UUID.randomUUID()}"
                    val staged = newPerson.copy(id = draftId)
                    if (!validateBeforeImmediateCommit) {
                        KinTraceAlert.show(requireContext(), "${staged.standardDisplayName} staged as Draft (saves when you finish)")
                    }
                    onQuickCreated?.invoke(staged)
                    dismiss()
                    return
                }
                isSavingQuick = true
                btnQuickSave.isEnabled = false
                btnQuickSave.text = "Saving..."

                firestoreHelper.addPerson(
                    newPerson,
                    onSuccess = { savedId ->
                        if (!isAdded) return@addPerson
                        val saved = newPerson.copy(id = savedId)
                        KinTraceAlert.show(requireContext(), "${saved.standardDisplayName} created & linked")
                        onQuickCreated?.invoke(saved)
                        dismiss()
                    },
                    onFailure = { err ->
                        if (!isAdded) return@addPerson
                        isSavingQuick = false
                        btnQuickSave.isEnabled = true
                        btnQuickSave.text = normalQuickSaveLabel
                        KinTraceAlert.warning(requireContext(), "Could Not Create", err.message ?: "Unable to save record.")
                    }
                )
            }

            val possibleDupes = com.example.btproject2.utils.DuplicateDetector()
                .findPossibleDuplicates(newPerson, memberList, threshold = 0.90)
            val dupMatch = possibleDupes.firstOrNull()
            if (dupMatch != null) {
                com.example.btproject2.utils.KinTraceModalDialog.Builder(requireContext())
                    .setTitle("Possible Existing Member Found")
                    .setMessage(
                        "${newPerson.standardDisplayName} closely matches ${dupMatch.standardDisplayName} already in this family tree.\n\nUse the existing profile or create a separate record?"
                    )
                    .setPositiveButton("Use Existing Profile") { _, _ ->
                        onMemberPicked?.invoke(dupMatch)
                        dismiss()
                    }
                    .setNegativeButton("Create New Anyway") { _, _ ->
                        persistQuickCreatedPerson()
                    }
                    .show()
                return@setOnClickListener
            }

            persistQuickCreatedPerson()
        }
    }
}
