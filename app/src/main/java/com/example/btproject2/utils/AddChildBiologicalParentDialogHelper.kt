package com.example.btproject2.utils

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.Person
import com.example.btproject2.ui.activities.AddMemberActivity
import com.example.btproject2.ui.views.LiveFieldGuardView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Central dialog helper for the Philippine Family Tree Application's "Add Child" flow.
 *
 * Implements the mandatory architectural requirement:
 * When adding a child to a family member who has a spouse or partner, ask the user to identify
 * the child’s other biological parent:
 * 1. Unknown or not recorded
 * 2. The member’s current spouse or partner
 * 3. Another person (select existing person or create new person)
 *
 * Enforces:
 * - Current spouse is NOT automatically connected as biological parent when "Unknown" or "Another person" is selected.
 * - The spouse of a child's biological parent is treated as a step-parent.
 * - Central relationship-validation service and central synchronization process are respected.
 */
object AddChildBiologicalParentDialogHelper {

    enum class CoParentChoice {
        UNKNOWN,
        CURRENT_SPOUSE,
        FORMER_SPOUSE,
        ANOTHER_PERSON,
        ADOPTIVE_WITH_SPOUSE,
        ADOPTIVE_SINGLE
    }

    data class BiologicalParentSelectionResult(
        val choice: CoParentChoice,
        val primaryParent: Person,
        val otherParent: Person? = null,
        val isNewPersonCreated: Boolean = false,
        val isAdoptive: Boolean = false
    )

    /**
     * Prompts the user to identify the other biological or adoptive parent if [parent] has a spouse, former/late spouse, or partner.
     * If [parent] has no spouse, prompts whether the child is Biological or Adoptive.
     */
    fun showIdentifyOtherParentDialog(
        context: Context,
        parent: Person,
        allMembers: List<Person>,
        onResult: (BiologicalParentSelectionResult) -> Unit,
        onCancel: (() -> Unit)? = null
    ) {
        val linkedSpouses = FamilyLinkValidator.findLinkedSpouses(parent, allMembers)
        val currentSpouse = parent.spouseId?.let { sId ->
            allMembers.find { FamilyLinkValidator.isSameId(it.id, sId) }
        } ?: linkedSpouses.firstOrNull()

        val parentName = "${parent.firstName} ${parent.lastName}".trim()

        // Option A (Strict Biological Scope): choose Biological child of primary parent, or select/create the other biological parent
        if (currentSpouse == null && linkedSpouses.isEmpty()) {
            val singleLabels = arrayOf(
                "1. Biological child of $parentName\n   (Other parent unknown or not recorded)",
                "2. Select or create the other biological parent\n   (Connect $parentName + another person)"
            )
            com.example.btproject2.utils.KinTraceModalDialog.Builder(context)
                .setTitle("Add Child to $parentName")
                .setMessage("How is this child related to $parentName?")
                .setItems(singleLabels) { _, which ->
                    when (which) {
                        0 -> onResult(
                            BiologicalParentSelectionResult(
                                choice = CoParentChoice.UNKNOWN,
                                primaryParent = parent,
                                otherParent = null,
                                isAdoptive = false
                            )
                        )
                        1 -> showSelectOrCreateOtherParentDialog(
                            context = context,
                            parent = parent,
                            spouse = null,
                            allMembers = allMembers,
                            onResult = onResult,
                            onCancel = onCancel
                        )
                    }
                }
                .setNegativeButton("Cancel") { _, _ -> onCancel?.invoke() }
                .show()
            return
        }

        val formerSpouses = linkedSpouses.filter { !FamilyLinkValidator.isSameId(it.id, currentSpouse?.id) }
        val primarySpouseName = currentSpouse?.let { "${it.firstName} ${it.lastName}".trim() } ?: "Spouse"
        val currentSpouseRecord = currentSpouse?.let { parent.marriageRecordFor(it.id) ?: it.marriageRecordFor(parent.id) }
        val isCurrentLegalSpouse = currentSpouse != null &&
            !currentSpouseRecord?.status.equals("Annulled", ignoreCase = true) &&
            !parent.maritalStatus.equals("Annulled", ignoreCase = true) &&
            !parent.maritalStatus.equals("Single", ignoreCase = true)
        val stepRoleWord = if (currentSpouse?.gender.equals("female", ignoreCase = true)) "Step-Mother" else "Step-Father"

        val choiceLabels = mutableListOf<String>()
        val choiceActions = mutableListOf<() -> Unit>()

        // Choice 1: Only primaryParent (Spouse is Step-Parent / Other parent unknown)
        val stepNote = when {
            isCurrentLegalSpouse -> "Connect only $parentName — $primarySpouseName is recognized as $stepRoleWord"
            currentSpouse != null -> "Connect only $parentName (Other parent not listed as spouse)"
            else -> "Connect only $parentName as biological parent"
        }
        val option1Title = if (isCurrentLegalSpouse) {
            "1. Only $parentName (Step-Parent / Single Parent)\n   ($stepNote)"
        } else {
            "1. Only $parentName (Single Parent / Other Parent Separate)\n   ($stepNote)"
        }
        choiceLabels.add(option1Title)
        choiceActions.add {
            onResult(
                BiologicalParentSelectionResult(
                    choice = CoParentChoice.UNKNOWN,
                    primaryParent = parent,
                    otherParent = null,
                    isAdoptive = false
                )
            )
        }

        var nextOptionNumber = 2

        // Choice 2: Current spouse or partner (if present)
        if (currentSpouse != null) {
            val spouseName = "${currentSpouse.firstName} ${currentSpouse.lastName}".trim()
            val statusLabel = when {
                !currentSpouse.isLiving || currentSpouse.deathDate.isNotBlank() ->
                    "Late spouse (Widowed): $spouseName"
                currentSpouseRecord?.status.equals("Annulled", ignoreCase = true) ||
                    parent.maritalStatus.equals("Annulled", ignoreCase = true) ->
                    "Former spouse (Annulled): $spouseName"
                isCurrentLegalSpouse -> "Current spouse: $spouseName"
                else -> "Recorded partner / co-parent: $spouseName"
            }
            choiceLabels.add("$nextOptionNumber. $statusLabel\n   (Connect both as biological parents)")
            choiceActions.add {
                onResult(
                    BiologicalParentSelectionResult(
                        choice = CoParentChoice.CURRENT_SPOUSE,
                        primaryParent = parent,
                        otherParent = currentSpouse,
                        isAdoptive = false
                    )
                )
            }
            nextOptionNumber++
        }

        // Choice 3b+: Any Former / Late Spouses from prior marriage(s)
        formerSpouses.forEach { formerSpouse ->
            val fName = "${formerSpouse.firstName} ${formerSpouse.lastName}".trim()
            val fRec = parent.marriageRecordFor(formerSpouse.id) ?: formerSpouse.marriageRecordFor(parent.id)
            val fTag = when {
                !formerSpouse.isLiving || formerSpouse.deathDate.isNotBlank() -> "Late spouse (Widowed)"
                fRec?.status.equals("Annulled", ignoreCase = true) ||
                    parent.maritalStatus.equals("Annulled", ignoreCase = true) -> "Former spouse (Annulled)"
                else -> "Former spouse (Prior union)"
            }
            choiceLabels.add("$nextOptionNumber. $fTag: $fName\n   (Connect both as biological parents)")
            choiceActions.add {
                onResult(
                    BiologicalParentSelectionResult(
                        choice = CoParentChoice.FORMER_SPOUSE,
                        primaryParent = parent,
                        otherParent = formerSpouse,
                        isAdoptive = false
                    )
                )
            }
            nextOptionNumber++
        }

        // Final Choice: Another person
        val fallbackSpouseForExclusion = currentSpouse ?: linkedSpouses.firstOrNull()
        choiceLabels.add("$nextOptionNumber. Another person\n   (Select existing person or create new person)")
        choiceActions.add {
            showSelectOrCreateOtherParentDialog(
                context = context,
                parent = parent,
                spouse = fallbackSpouseForExclusion,
                allMembers = allMembers,
                onResult = onResult,
                onCancel = onCancel
            )
        }

        val spouseSummary = linkedSpouses.joinToString(", ") { "${it.firstName} ${it.lastName}".trim() }

        com.example.btproject2.utils.KinTraceModalDialog.Builder(context)
            .setTitle("Identify Child's Parents")
            .setMessage("$parentName is linked with spouse(s): $spouseSummary.\n\nHow should this child be connected in the family tree?")
            .setItems(choiceLabels.toTypedArray()) { _, which ->
                choiceActions.getOrNull(which)?.invoke()
            }
            .setNegativeButton("Cancel") { _, _ -> onCancel?.invoke() }
            .show()
    }

    /**
     * Sub-dialog for Choice: Allows selecting an existing person or creating a new person.
     */
    private fun showSelectOrCreateOtherParentDialog(
        context: Context,
        parent: Person,
        spouse: Person?,
        allMembers: List<Person>,
        onResult: (BiologicalParentSelectionResult) -> Unit,
        onCancel: (() -> Unit)?
    ) {
        val parentName = "${parent.firstName} ${parent.lastName}".trim()
        val isParentMale = parent.gender.equals("male", ignoreCase = true)

        // Filter eligible candidate co-parents:
        // Must not be the primary parent, must not be current spouse, and either pass co-parent validation
        // or qualify for explicit Policy 1 consanguineous birth confirmation.
        val candidates = allMembers.filter { candidate ->
            if (FamilyLinkValidator.isSameId(candidate.id, parent.id)) return@filter false
            if (spouse != null && FamilyLinkValidator.isSameId(candidate.id, spouse.id)) return@filter false
            val genderMatches = if (isParentMale) candidate.gender.equals("female", ignoreCase = true)
            else candidate.gender.equals("male", ignoreCase = true)
            if (!genderMatches) return@filter false
            val f = if (isParentMale) parent else candidate
            val m = if (isParentMale) candidate else parent
            val coParentCheck = FamilyLinkValidator.validateCoParents(f, m, allMembers)
            coParentCheck.isValid || FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coParentCheck)
        }

        val options = mutableListOf("+ Create New Person")
        options.addAll(candidates.map { "${it.firstName} ${it.lastName}" })

        com.example.btproject2.utils.KinTraceModalDialog.Builder(context)
            .setTitle("Select Second Biological Parent")
            .setMessage("Select the other biological parent of $parentName's child:")
            .setItems(options.toTypedArray()) { _, which ->
                if (which == 0) {
                    // Option: Create New Person
                    showCreateOtherParentDialog(
                        context = context,
                        parent = parent,
                        onCreated = { newPerson ->
                            onResult(
                                BiologicalParentSelectionResult(
                                    choice = CoParentChoice.ANOTHER_PERSON,
                                    primaryParent = parent,
                                    otherParent = newPerson,
                                    isNewPersonCreated = true
                                )
                            )
                        },
                        onCancel = onCancel
                    )
                } else {
                    // Option: Select Existing Candidate
                    val selected = candidates[which - 1]
                    onResult(
                        BiologicalParentSelectionResult(
                            choice = CoParentChoice.ANOTHER_PERSON,
                            primaryParent = parent,
                            otherParent = selected
                        )
                    )
                }
            }
            .setNegativeButton("Cancel") { _, _ -> onCancel?.invoke() }
            .show()
    }

    /**
     * Dialog to quickly create a new person to act as the second biological parent.
     */
    private fun showCreateOtherParentDialog(
        context: Context,
        parent: Person,
        onCreated: (Person) -> Unit,
        onCancel: (() -> Unit)?
    ) {
        val isParentMale = parent.gender.equals("male", ignoreCase = true)
        val defaultGender = if (isParentMale) "Female" else "Male"
        val roleLabel = if (isParentMale) "Mother" else "Father"

        val view = LayoutInflater.from(context).inflate(R.layout.dialog_quick_add_person, null)
        val etFirst = view.findViewById<EditText>(R.id.etQuickFirstName)
        val etLast = view.findViewById<EditText>(R.id.etQuickLastName)
        val guardNames = view.findViewById<LiveFieldGuardView?>(R.id.guardQuickAddNames)
        val spinnerGender = view.findViewById<Spinner>(R.id.spinnerQuickGender)
        val etBirthDate = view.findViewById<EditText>(R.id.etQuickBirthDate)
        val guardBirthDate = view.findViewById<LiveFieldGuardView?>(R.id.guardQuickAddBirthDate)
        val tvHeader = view.findViewById<TextView>(R.id.tvQuickAddHeader)

        tvHeader.text = "Add $roleLabel (Second Biological Parent)"
        if (!isParentMale) {
            // Biological father being added alongside an existing mother: convenient surname hint
            etLast.hint = "Last Name *"
        } else {
            // Biological mother being added alongside an existing father: NEVER pre-fill the father's surname!
            etLast.setText("")
            etLast.hint = "Birth / Maiden Surname *"
        }

        val genderOptions = if (isParentMale) listOf("Female", "Male") else listOf("Male", "Female")
        spinnerGender.setDarkAdapter(context, genderOptions)

        var selectedBirthDate = ""
        var firstTouched = false
        var lastTouched = false
        var wasSaveBlocked = false
        var isCreating = false
        var isProgrammaticNameChange = false
        var positiveButtonRef: TextView? = null

        fun validateQuickParentLive(
            enforceRequired: Boolean = false,
            forcePulse: Boolean = false
        ): Boolean {
            val fRaw = etFirst.text?.toString().orEmpty()
            val lRaw = etLast.text?.toString().orEmpty()

            val firstIssue = MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_FIRST_NAME,
                value = fRaw,
                fieldLabel = "First Name",
                required = true,
                enforceRequired = enforceRequired || firstTouched
            )
            val lastIssue = MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_LAST_NAME,
                value = lRaw,
                fieldLabel = "Last Name",
                required = true,
                enforceRequired = enforceRequired || lastTouched
            )

            val nameIssue = firstIssue ?: lastIssue
            val nameTarget = if (firstIssue != null) etFirst else etLast
            if (nameIssue != null) {
                guardNames?.showIssue(nameIssue, targetFieldView = nameTarget, forcePulse = forcePulse) {
                    val cleaned = nameIssue.fixPayload ?: return@showIssue
                    isProgrammaticNameChange = true
                    if (nameIssue.fieldKey == MemberFormLiveValidator.FIELD_FIRST_NAME) {
                        etFirst.setText(cleaned)
                        etFirst.setSelection(cleaned.length)
                    } else {
                        etLast.setText(cleaned)
                        etLast.setSelection(cleaned.length)
                    }
                    isProgrammaticNameChange = false
                    validateQuickParentLive(enforceRequired = enforceRequired)
                }
            } else if (fRaw.isNotBlank() && lRaw.isNotBlank()) {
                guardNames?.showVerifiedAndCollapse("Names Verified", "Ready to connect as biological $roleLabel.", nameTarget)
            } else {
                guardNames?.clearQuietly(etFirst)
                LiveGuardMotionHelper.restoreFieldBackground(etLast)
            }

            var dateIssue: MemberFormLiveValidator.FieldValidationIssue? = null
            if (selectedBirthDate.isNotBlank()) {
                if (FamilyLinkValidator.isDateInFuture(selectedBirthDate)) {
                    dateIssue = MemberFormLiveValidator.FieldValidationIssue(
                        fieldKey = MemberFormLiveValidator.FIELD_BIRTH_DATE,
                        stepIndex = 2,
                        severity = MemberFormLiveValidator.GuardSeverity.BLOCKING,
                        title = "Future Birthdate",
                        badge = "Blocked",
                        message = "Birthdate cannot be in the future.",
                        fixLabel = "Clear Date",
                        fixType = MemberFormLiveValidator.FixActionType.NONE
                    )
                } else {
                    val age = FamilyLinkValidator.calculateAgeYears(selectedBirthDate)
                    if (age != null && age > 130) {
                        dateIssue = MemberFormLiveValidator.FieldValidationIssue(
                            fieldKey = MemberFormLiveValidator.FIELD_BIRTH_DATE,
                            stepIndex = 2,
                            severity = MemberFormLiveValidator.GuardSeverity.BLOCKING,
                            title = "Unrealistic Living Age ($age yrs)",
                            badge = "Blocked",
                            message = "Recorded age ($age yrs) exceeds 130 years. Clear or update birthdate if historical.",
                            fixLabel = "Clear Date",
                            fixType = MemberFormLiveValidator.FixActionType.NONE
                        )
                    }
                }
            }

            if (dateIssue != null) {
                guardBirthDate?.showIssue(dateIssue, targetFieldView = etBirthDate, forcePulse = forcePulse) {
                    selectedBirthDate = ""
                    etBirthDate.text?.clear()
                    validateQuickParentLive(enforceRequired = enforceRequired)
                }
            } else if (selectedBirthDate.isNotBlank()) {
                guardBirthDate?.showVerifiedAndCollapse("Birthdate Verified", "Chronology looks good.", etBirthDate)
            } else {
                guardBirthDate?.clearQuietly(etBirthDate)
            }

            val blockingCount = listOfNotNull(
                MemberFormLiveValidator.validatePersonalNameLive(
                    MemberFormLiveValidator.FIELD_FIRST_NAME, fRaw, "First Name", required = true, enforceRequired = true
                ),
                MemberFormLiveValidator.validatePersonalNameLive(
                    MemberFormLiveValidator.FIELD_LAST_NAME, lRaw, "Last Name", required = true, enforceRequired = true
                ),
                dateIssue
            ).size

            // Keep Submit enabled visually & calm while typing valid partial text; only show warning state if an actual rule failed
            val showLockState = nameIssue != null || dateIssue != null || (enforceRequired && blockingCount > 0)
            positiveButtonRef?.let { btn ->
                if (!isCreating) {
                    LiveGuardMotionHelper.setPrimaryCtaBlocked(
                        button = btn,
                        isBlocked = showLockState,
                        normalLabel = "Create & Connect",
                        blockedLabel = "Fix Issue Above",
                        wasBlockedBefore = wasSaveBlocked
                    )
                }
            }
            wasSaveBlocked = showLockState
            return blockingCount == 0
        }

        etFirst.doOnTextChanged { _, _, _, _ ->
            if (!isProgrammaticNameChange) validateQuickParentLive()
        }
        etLast.doOnTextChanged { _, _, _, _ ->
            if (!isProgrammaticNameChange) validateQuickParentLive()
        }
        etFirst.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                firstTouched = true
                validateQuickParentLive()
            }
        }
        etLast.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                lastTouched = true
                validateQuickParentLive()
            }
        }

        etBirthDate.setOnClickListener {
            MemberFormUiHelper.showDateOrYearPickerDialog(
                context = context,
                title = "$roleLabel Birthdate",
                initialDateRaw = selectedBirthDate.ifBlank { etBirthDate.text?.toString().orEmpty() },
                maxToday = true
            ) { raw, display ->
                selectedBirthDate = raw
                etBirthDate.setText(display)
                validateQuickParentLive()
            }
        }

        val dialog = com.example.btproject2.utils.KinTraceModalDialog.Builder(context)
            .setTitle("Create Second Biological Parent")
            .setView(view)
            .setPositiveButton("Create & Connect", null)
            .setNegativeButton("Cancel") { _, _ -> onCancel?.invoke() }
            .setOnCancelListener { onCancel?.invoke() }
            .create()

        dialog.setOnShowListener {
            val posBtn = (dialog.findViewById<TextView>(R.id.btnModalPositive)
                ?: dialog.getButton(AlertDialog.BUTTON_POSITIVE))
            positiveButtonRef = posBtn
            validateQuickParentLive(enforceRequired = false)

            posBtn?.setOnClickListener {
                if (isCreating) return@setOnClickListener
                firstTouched = true
                lastTouched = true
                if (!validateQuickParentLive(enforceRequired = true, forcePulse = true)) {
                    return@setOnClickListener
                }

                val fName = etFirst.text.toString().trim()
                val lName = etLast.text.toString().trim()
                val gender = spinnerGender.selectedItem?.toString() ?: defaultGender

                val firestoreHelper = FirestoreHelper()
                val authHelper = com.example.btproject2.firebase.AuthHelper()
                val cleanFirst = PhilippineNameRules.toTitleCaseName(fName)
                val cleanLast = PhilippineNameRules.toTitleCaseName(lName)
                val newPerson = Person(
                    firstName = cleanFirst,
                    lastName = cleanLast,
                    maidenName = if (gender.equals("Female", ignoreCase = true)) cleanLast else "",
                    gender = gender,
                    birthDate = selectedBirthDate,
                    treeId = parent.treeId.ifEmpty { TreePreferences.getActiveTreeId(context) },
                    createdBy = authHelper.getCurrentUserId() ?: ""
                )

                isCreating = true
                posBtn.isEnabled = false
                posBtn.text = "Creating..."

                firestoreHelper.addPerson(
                    person = newPerson,
                    onSuccess = { savedId ->
                        isCreating = false
                        val savedPerson = newPerson.copy(id = savedId)
                        dialog.dismiss()
                        KinTraceAlert.show(context, "$cleanFirst $cleanLast created successfully")
                        onCreated(savedPerson)
                    },
                    onFailure = { err ->
                        isCreating = false
                        posBtn.isEnabled = true
                        validateQuickParentLive(enforceRequired = true)
                        KinTraceAlert.warning(context, "Creation Failed", "Failed to create person: ${err.message}")
                    }
                )
            }
        }
        dialog.show()
    }

    /**
     * Helper to start [AddMemberActivity] with the appropriate biological parent parameters.
     */
    fun startAddMemberActivity(
        context: Context,
        result: BiologicalParentSelectionResult,
        treeId: String,
        launcher: ActivityResultLauncher<Intent>? = null
    ) {
        val isAdoptiveFlag = result.isAdoptive ||
            result.choice == CoParentChoice.ADOPTIVE_WITH_SPOUSE ||
            result.choice == CoParentChoice.ADOPTIVE_SINGLE
        val intent = Intent(context, AddMemberActivity::class.java).apply {
            putExtra("presetParentId", result.primaryParent.id)
            putExtra("coParentChoice", result.choice.name)
            putExtra("presetIsAdoptive", isAdoptiveFlag)
            result.otherParent?.id?.let { putExtra("presetOtherParentId", it) }
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
        }

        if (launcher != null) {
            launcher.launch(intent)
        } else {
            context.startActivity(intent)
        }
    }
}

