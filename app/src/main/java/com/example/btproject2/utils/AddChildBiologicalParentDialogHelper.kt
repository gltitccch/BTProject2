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

    const val EXTRA_CHILD_MODE = "presetChildMode"
    const val CHILD_MODE_BIOLOGICAL = "BIOLOGICAL"
    const val CHILD_MODE_ADOPTIVE = "ADOPTIVE"

    private const val EXTRA_STAGED_OTHER_ID = "stagedOtherParentId"
    private const val EXTRA_STAGED_OTHER_FIRST = "stagedOtherParentFirst"
    private const val EXTRA_STAGED_OTHER_LAST = "stagedOtherParentLast"
    private const val EXTRA_STAGED_OTHER_MAIDEN = "stagedOtherParentMaiden"
    private const val EXTRA_STAGED_OTHER_GENDER = "stagedOtherParentGender"
    private const val EXTRA_STAGED_OTHER_BIRTH = "stagedOtherParentBirth"
    private const val EXTRA_STAGED_OTHER_TREE_ID = "stagedOtherParentTreeId"
    private const val EXTRA_STAGED_OTHER_CREATED_BY = "stagedOtherParentCreatedBy"

    fun extractStagedOtherParentDraft(intent: Intent?): Person? {
        val draftId = intent?.getStringExtra(EXTRA_STAGED_OTHER_ID)?.trim().orEmpty()
        if (!com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.isDraftPersonId(draftId)) return null
        val first = intent?.getStringExtra(EXTRA_STAGED_OTHER_FIRST)?.trim().orEmpty()
        val last = intent?.getStringExtra(EXTRA_STAGED_OTHER_LAST)?.trim().orEmpty()
        if (first.isBlank() || last.isBlank()) return null
        return Person(
            id = draftId,
            firstName = first,
            lastName = last,
            maidenName = intent?.getStringExtra(EXTRA_STAGED_OTHER_MAIDEN)?.trim().orEmpty(),
            gender = intent?.getStringExtra(EXTRA_STAGED_OTHER_GENDER)?.trim().orEmpty().ifBlank { "Female" },
            birthDate = intent?.getStringExtra(EXTRA_STAGED_OTHER_BIRTH)?.trim().orEmpty(),
            treeId = intent?.getStringExtra(EXTRA_STAGED_OTHER_TREE_ID)?.trim().orEmpty(),
            createdBy = intent?.getStringExtra(EXTRA_STAGED_OTHER_CREATED_BY)?.trim().orEmpty()
        )
    }

    enum class ParentFormVisibilityMode {
        STRICT_BIOLOGICAL,
        LEGAL_ADOPTIVE,
        GENERAL
    }

    data class ParentFormUiPlan(
        val mode: ParentFormVisibilityMode,
        val showAdoptiveSection: Boolean,
        val expandAdoptiveByDefault: Boolean,
        val showBirthParentsToggle: Boolean,
        val expandBirthParentsByDefault: Boolean,
        val lockBiologicalRelTypePills: Boolean
    )

    data class PresetSlotAssignment(
        val bioFatherId: String?,
        val bioMotherId: String?,
        val adoptiveFatherId: String?,
        val adoptiveMotherId: String?,
        val isAdoptiveMode: Boolean
    )

    enum class CoParentChoice {
        UNKNOWN,
        CURRENT_SPOUSE,
        FORMER_SPOUSE,
        ANOTHER_PERSON,
        ADOPTIVE_WITH_SPOUSE,
        ADOPTIVE_SINGLE
    }

    /**
     * Single source of truth for Step 2 (Family Links) visibility across AddMemberActivity and EditMemberActivity.
     * - STRICT_BIOLOGICAL: Completely hides the Adoptive Parents section (zero clutter when adding a biological child).
     * - LEGAL_ADOPTIVE: Shows Legal Adoptive Parents expanded at the top, with optional collapsible Birth Parents (RA 11642).
     * - GENERAL: Shows Biological Parents normally and tucks Legal Adoptive Parents behind a 1-line toggle unless already filled.
     */
    fun resolveParentFormUiPlan(
        childModeExtra: String?,
        presetIsAdoptive: Boolean,
        hasExistingAdoptiveParent: Boolean = false,
        hasExistingBirthParent: Boolean = false
    ): ParentFormUiPlan {
        val normalized = childModeExtra?.trim()?.uppercase(Locale.ROOT)
        val mode = when {
            normalized == CHILD_MODE_ADOPTIVE || presetIsAdoptive -> ParentFormVisibilityMode.LEGAL_ADOPTIVE
            normalized == CHILD_MODE_BIOLOGICAL -> ParentFormVisibilityMode.STRICT_BIOLOGICAL
            else -> ParentFormVisibilityMode.GENERAL
        }
        return when (mode) {
            ParentFormVisibilityMode.STRICT_BIOLOGICAL -> ParentFormUiPlan(
                mode = mode,
                showAdoptiveSection = false,
                expandAdoptiveByDefault = false,
                showBirthParentsToggle = false,
                expandBirthParentsByDefault = true,
                lockBiologicalRelTypePills = true
            )
            ParentFormVisibilityMode.LEGAL_ADOPTIVE -> ParentFormUiPlan(
                mode = mode,
                showAdoptiveSection = true,
                expandAdoptiveByDefault = true,
                showBirthParentsToggle = true,
                expandBirthParentsByDefault = hasExistingBirthParent,
                lockBiologicalRelTypePills = true
            )
            ParentFormVisibilityMode.GENERAL -> ParentFormUiPlan(
                mode = mode,
                showAdoptiveSection = true,
                expandAdoptiveByDefault = hasExistingAdoptiveParent,
                showBirthParentsToggle = false,
                expandBirthParentsByDefault = true,
                lockBiologicalRelTypePills = false
            )
        }
    }

    /**
     * Single source of truth mapping a quick-add parent preset into either Biological (`fatherId`/`motherId`)
     * or RA 11642 Legal Adoptive (`adoptiveFatherId`/`adoptiveMotherId`) slots without cross-contaminating bloodlines.
     */
    fun resolvePresetParentSlots(
        primaryParent: Person,
        otherParent: Person?,
        coParentChoice: String?,
        childModeExtra: String?,
        presetIsAdoptive: Boolean
    ): PresetSlotAssignment {
        val isAdoptive = presetIsAdoptive ||
            childModeExtra.equals(CHILD_MODE_ADOPTIVE, ignoreCase = true) ||
            coParentChoice?.startsWith("ADOPTIVE", ignoreCase = true) == true
        val primaryIsMother = primaryParent.gender.equals("female", ignoreCase = true)
        val primaryIsFather = primaryParent.gender.equals("male", ignoreCase = true) || !primaryIsMother

        val includeOther = when (coParentChoice?.uppercase(Locale.ROOT)) {
            "CURRENT_SPOUSE", "FORMER_SPOUSE", "ANOTHER_PERSON", "ADOPTIVE_WITH_SPOUSE" -> otherParent != null
            "UNKNOWN", "ADOPTIVE_SINGLE" -> false
            else -> otherParent != null
        }
        val effectiveOther = if (includeOther) otherParent else null

        if (isAdoptive) {
            return if (primaryIsFather) {
                PresetSlotAssignment(
                    bioFatherId = null,
                    bioMotherId = null,
                    adoptiveFatherId = primaryParent.id,
                    adoptiveMotherId = effectiveOther?.id,
                    isAdoptiveMode = true
                )
            } else {
                PresetSlotAssignment(
                    bioFatherId = null,
                    bioMotherId = null,
                    adoptiveFatherId = effectiveOther?.id,
                    adoptiveMotherId = primaryParent.id,
                    isAdoptiveMode = true
                )
            }
        }

        return if (primaryIsFather) {
            PresetSlotAssignment(
                bioFatherId = primaryParent.id,
                bioMotherId = effectiveOther?.id,
                adoptiveFatherId = null,
                adoptiveMotherId = null,
                isAdoptiveMode = false
            )
        } else {
            PresetSlotAssignment(
                bioFatherId = effectiveOther?.id,
                bioMotherId = primaryParent.id,
                adoptiveFatherId = null,
                adoptiveMotherId = null,
                isAdoptiveMode = false
            )
        }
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
        options.addAll(
            candidates.map { candidate ->
                val f = if (isParentMale) parent else candidate
                val m = if (isParentMale) candidate else parent
                val coCheck = FamilyLinkValidator.validateCoParents(f, m, allMembers)
                val baseName = "${candidate.firstName} ${candidate.lastName}".trim()
                if (!coCheck.isValid && FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck)) {
                    val tag = if (FamilyLinkValidator.areCoParentsBloodRelated(f, m, allMembers)) {
                        "Pedigree Collapse"
                    } else {
                        "Family Code Art. 38"
                    }
                    "$baseName\n   (⚠ Legally Unacceptable · $tag)"
                } else {
                    baseName
                }
            }
        )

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
                    if (age != null && age < 12) {
                        dateIssue = MemberFormLiveValidator.FieldValidationIssue(
                            fieldKey = MemberFormLiveValidator.FIELD_BIRTH_DATE,
                            stepIndex = 2,
                            severity = MemberFormLiveValidator.GuardSeverity.BLOCKING,
                            title = "Parent Too Young ($age yrs old)",
                            badge = "Blocked",
                            message = "A biological parent must be at least 12 years old. Adjust the birthdate before continuing.",
                            fixLabel = "Clear Date",
                            fixType = MemberFormLiveValidator.FixActionType.NONE,
                            cutoffHint = MemberFormLiveValidator.buildMinBiologicalParentAgeCutoffHint()
                        )
                    } else if (age != null && age > 130) {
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

                val authHelper = com.example.btproject2.firebase.AuthHelper()
                val cleanFirst = PhilippineNameRules.toTitleCaseName(fName)
                val cleanLast = PhilippineNameRules.toTitleCaseName(lName)
                val draftId = "${com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.DRAFT_ID_PREFIX}${java.util.UUID.randomUUID()}"
                val stagedDraftPerson = Person(
                    id = draftId,
                    firstName = cleanFirst,
                    lastName = cleanLast,
                    maidenName = if (gender.equals("Female", ignoreCase = true)) cleanLast else "",
                    gender = gender,
                    birthDate = selectedBirthDate,
                    treeId = parent.treeId.ifEmpty { TreePreferences.getActiveTreeId(context) },
                    createdBy = authHelper.getCurrentUserId() ?: ""
                )

                // Zero-leak draft staging: do NOT persist to Cloud Firestore until the child form
                // passes every 12-year biological and legal validation check on Save!
                dialog.dismiss()
                KinTraceAlert.show(context, "$cleanFirst $cleanLast staged as Draft (saves when child is saved)")
                onCreated(stagedDraftPerson)
            }
        }
        dialog.show()
    }

    /**
     * Unified Direction 1 "Add Child Connection" dialog shared across Interactive Tree, Member Detail,
     * Family Records, and Ancestor Pedigree so Biological Child and Legal Adoptive Child never collide.
     */
    fun showAddChildConnectionDialog(
        context: Context,
        parent: Person,
        allMembers: List<Person>,
        treeId: String,
        launcher: ActivityResultLauncher<Intent>? = null,
        onAddSpouseOfExistingChild: (() -> Unit)? = null,
        onAdoptExistingRelative: ((Person) -> Unit)? = null
    ) {
        val parentName = parent.standardDisplayName.takeIf { it.isNotBlank() } ?: "this member"
        val choices = mutableListOf(
            "1. Add a biological child\n   (Biological parentage only · zero adoptive clutter)",
            "2. Legal adoptive child (RA 11642)\n   (Adopt an existing relative in this tree or add a new child)"
        )
        if (onAddSpouseOfExistingChild != null) {
            choices.add("3. Add the spouse of an existing child\n   (Connect son-in-law or daughter-in-law)")
        }

        com.example.btproject2.utils.KinTraceModalDialog.Builder(context)
            .setTitle("Add Child Connection ($parentName)")
            .setItems(choices.toTypedArray()) { _, which ->
                when (which) {
                    0 -> startBiologicalChildFlow(
                        context = context,
                        parent = parent,
                        allMembers = allMembers,
                        treeId = treeId,
                        launcher = launcher
                    )
                    1 -> startAdoptiveChildFlow(
                        context = context,
                        parent = parent,
                        allMembers = allMembers,
                        treeId = treeId,
                        launcher = launcher,
                        onAdoptExistingRelative = onAdoptExistingRelative
                    )
                    2 -> onAddSpouseOfExistingChild?.invoke()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /**
     * Starts the dedicated Biological Child flow (zero adoptive clutter on Step 2).
     */
    fun startBiologicalChildFlow(
        context: Context,
        parent: Person,
        allMembers: List<Person>,
        treeId: String,
        launcher: ActivityResultLauncher<Intent>? = null
    ) {
        val hasLinkedSpouse = parent.allSpouseIds().isNotEmpty() ||
            FamilyLinkValidator.findLinkedSpouses(parent, allMembers).isNotEmpty()
        if (hasLinkedSpouse) {
            showIdentifyOtherParentDialog(
                context = context,
                parent = parent,
                allMembers = allMembers,
                onResult = { result ->
                    startAddMemberActivity(
                        context = context,
                        result = result.copy(isAdoptive = false),
                        treeId = treeId,
                        launcher = launcher
                    )
                }
            )
        } else {
            val intent = Intent(context, AddMemberActivity::class.java).apply {
                putExtra("presetParentId", parent.id)
                putExtra("parentId", parent.id)
                putExtra("coParentChoice", CoParentChoice.UNKNOWN.name)
                putExtra("presetIsAdoptive", false)
                putExtra(EXTRA_CHILD_MODE, CHILD_MODE_BIOLOGICAL)
                putExtra("TREE_ID", treeId)
                putExtra("treeId", treeId)
            }
            if (launcher != null) launcher.launch(intent) else context.startActivity(intent)
        }
    }

    /**
     * Starts the dedicated RA 11642 Legal Adoptive Child flow:
     * - Offers adopting an existing relative/member in this tree (nephew, niece, cousin's child, grandchild,
     *   or step-child) while keeping biological parents & DNA % intact, OR adding a brand-new adopted child.
     * - Enforces RA 11642 Sec. 21 mandatory joint adoption when an active living married spouse is present.
     */
    fun startAdoptiveChildFlow(
        context: Context,
        parent: Person,
        allMembers: List<Person>,
        treeId: String,
        launcher: ActivityResultLauncher<Intent>? = null,
        onAdoptExistingRelative: ((Person) -> Unit)? = null
    ) {
        val parentName = parent.standardDisplayName.ifBlank { "${parent.firstName} ${parent.lastName}".trim() }

        fun launchNewAdoptedChildForm() {
            val mandatorySpouse = com.example.btproject2.engine.RelativeAdoptionRuleEngine
                .findMandatoryJointSpouse(parent, child = null, allPersons = allMembers)
            if (mandatorySpouse != null) {
                val spouseName = mandatorySpouse.standardDisplayName.ifBlank {
                    "${mandatorySpouse.firstName} ${mandatorySpouse.lastName}".trim()
                }
                com.example.btproject2.utils.KinTraceModalDialog.Builder(context)
                    .setTitle("Joint Legal Adoption (RA 11642 Sec. 21)")
                    .setMessage(
                        "Under Philippine Law (RA 11642 Sec. 21), actively married spouses must adopt jointly.\n\n" +
                            "Both $parentName and $spouseName will be recorded as Legal Adoptive Parents (both must be 25+ years old and at least 16 years older than the child)."
                    )
                    .setPositiveButton("Continue Joint Adoption") { _, _ ->
                        startAddMemberActivity(
                            context = context,
                            result = BiologicalParentSelectionResult(
                                choice = CoParentChoice.ADOPTIVE_WITH_SPOUSE,
                                primaryParent = parent,
                                otherParent = mandatorySpouse,
                                isAdoptive = true
                            ),
                            treeId = treeId,
                            launcher = launcher
                        )
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            } else {
                startAddMemberActivity(
                    context = context,
                    result = BiologicalParentSelectionResult(
                        choice = CoParentChoice.ADOPTIVE_SINGLE,
                        primaryParent = parent,
                        otherParent = null,
                        isAdoptive = true
                    ),
                    treeId = treeId,
                    launcher = launcher
                )
            }
        }

        if (onAdoptExistingRelative != null) {
            val mandatorySpouse = com.example.btproject2.engine.RelativeAdoptionRuleEngine
                .findMandatoryJointSpouse(parent, child = null, allPersons = allMembers)
            val spouseHint = if (mandatorySpouse != null) {
                "Married spouses ($parentName & ${mandatorySpouse.firstName}) adopt jointly under RA 11642 Sec. 21 (except step-parent adoption)."
            } else {
                "RA 11642 Sec. 21(a): Adopter must be 25+ years old and at least 16 years older (waived only for step-parent adoption)."
            }
            val options = arrayOf(
                "1. Adopt an Existing Relative / Member in This Tree\n   (Nephew, niece, cousin's child, grandchild, or step-child · Keeps biological parents & bloodline %)",
                "2. Add a Brand-New Adopted Child\n   (Create a new member linked in the Legal Adoptive slot · RA 11642)"
            )
            com.example.btproject2.utils.KinTraceModalDialog.Builder(context)
                .setTitle("Legal Adoption · $parentName")
                .setMessage(spouseHint)
                .setItems(options) { _, which ->
                    when (which) {
                        0 -> onAdoptExistingRelative(parent)
                        1 -> launchNewAdoptedChildForm()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            launchNewAdoptedChildForm()
        }
    }

    internal fun findLivingAdoptiveCoSpouse(parent: Person, allMembers: List<Person>): Person? {
        val currentSpouse = parent.spouseId?.let { sId ->
            allMembers.find { FamilyLinkValidator.isSameId(it.id, sId) }
        } ?: FamilyLinkValidator.findLinkedSpouse(parent, allMembers) ?: return null
        if (!currentSpouse.isLiving || currentSpouse.deathDate.isNotBlank()) return null
        val rec = parent.marriageRecordFor(currentSpouse.id) ?: currentSpouse.marriageRecordFor(parent.id)
        if (rec?.status.equals("Annulled", ignoreCase = true) ||
            rec?.status.equals("Divorced", ignoreCase = true) ||
            parent.maritalStatus.equals("Annulled", ignoreCase = true) ||
            parent.maritalStatus.equals("Divorced", ignoreCase = true)
        ) return null
        if (parent.gender.isNotBlank() && currentSpouse.gender.equals(parent.gender, ignoreCase = true)) {
            return null
        }
        return currentSpouse
    }

    /**
     * Helper to start [AddMemberActivity] with the appropriate biological or adoptive parent parameters.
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
            putExtra("parentId", result.primaryParent.id)
            putExtra("coParentChoice", result.choice.name)
            putExtra("presetIsAdoptive", isAdoptiveFlag)
            putExtra(EXTRA_CHILD_MODE, if (isAdoptiveFlag) CHILD_MODE_ADOPTIVE else CHILD_MODE_BIOLOGICAL)
            result.otherParent?.let { op ->
                putExtra("presetOtherParentId", op.id)
                if (com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.isDraftPersonId(op.id)) {
                    putExtra(EXTRA_STAGED_OTHER_ID, op.id)
                    putExtra(EXTRA_STAGED_OTHER_FIRST, op.firstName)
                    putExtra(EXTRA_STAGED_OTHER_LAST, op.lastName)
                    putExtra(EXTRA_STAGED_OTHER_MAIDEN, op.maidenName)
                    putExtra(EXTRA_STAGED_OTHER_GENDER, op.gender)
                    putExtra(EXTRA_STAGED_OTHER_BIRTH, op.birthDate)
                    putExtra(EXTRA_STAGED_OTHER_TREE_ID, op.treeId)
                    putExtra(EXTRA_STAGED_OTHER_CREATED_BY, op.createdBy)
                }
            }
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
        }

        if (launcher != null) {
            launcher.launch(intent)
        } else {
            context.startActivity(intent)
        }
    }

    /**
     * Unified Direction 1 Heritage Ledger Sheet for adopting an existing relative/member in this tree
     * (nephew, niece, cousin's child, grandchild, or step-child) under RA 11642.
     * Enforces mandatory joint adoption by married spouses (Sec. 21) and writes strictly to dedicated
     * `adoptiveFatherId` / `adoptiveMotherId` slots without touching biological parents or bloodline %.
     */
    fun openAdoptExistingRelativeSheet(
        activity: androidx.appcompat.app.AppCompatActivity,
        adopter: Person,
        allMembers: List<Person>,
        treeId: String,
        firestoreHelper: FirestoreHelper = FirestoreHelper(),
        onUpdated: () -> Unit
    ) {
        val sheet = com.example.btproject2.ui.dialogs.ChildPickerBottomSheet.newInstance(
            parentPerson = adopter,
            allMembers = allMembers,
            initialSelections = emptyList(),
            alreadyLinkedIds = emptySet(),
            isManageMode = false,
            pickerScope = com.example.btproject2.engine.ChildLinkingEligibilityEngine.PickerScope.ADOPTIVE_ONLY
        )
        sheet.onCreateNewChildRequested = null
        sheet.onSelectionConfirmed = confirm@{ selections ->
            if (selections.isEmpty()) return@confirm
            val authHelper = com.example.btproject2.firebase.AuthHelper()
            val currentUserId = authHelper.getCurrentUserId().orEmpty()
            val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
            val isFemaleAdopter = adopter.gender.equals("Female", ignoreCase = true)

            var pending = selections.size
            var firstError: String? = null
            var linkedCount = 0

            fun oneDone(err: Exception? = null) {
                if (err != null && firstError == null) {
                    firstError = err.message ?: "Failed to record legal adoption."
                } else if (err == null) {
                    linkedCount++
                }
                pending--
                if (pending <= 0) {
                    if (firstError != null) {
                        com.example.btproject2.utils.KinTraceModalDialog.Builder(activity)
                            .setTitle("Legal Adoption Notice")
                            .setMessage(firstError!!)
                            .setPositiveButton("Understood") { _, _ -> onUpdated() }
                            .show()
                    } else if (linkedCount > 0) {
                        val jointNames = selections.mapNotNull { sel ->
                            sel.jointSpouseId?.let { spId ->
                                allMembers.find { FamilyLinkValidator.isSameId(it.id, spId) }?.firstName
                            }
                        }.distinct()
                        val msg = if (jointNames.isNotEmpty()) {
                            "Joint legal adoption recorded with ${jointNames.first()} (RA 11642 Sec. 21 · birth parents preserved)"
                        } else {
                            "Legal adoption recorded under RA 11642 (birth parents & bloodline % preserved)"
                        }
                        KinTraceAlert.show(activity, msg)
                        onUpdated()
                    }
                }
            }

            selections.forEach { sel ->
                val child = allMembers.find { FamilyLinkValidator.isSameId(it.id, sel.child.id) } ?: sel.child
                val jointSpouseId = sel.jointSpouseId?.trim()?.takeIf { it.isNotEmpty() }
                val afId = if (isFemaleAdopter) jointSpouseId else adopter.id
                val amId = if (isFemaleAdopter) adopter.id else jointSpouseId

                firestoreHelper.linkLegalAdoptiveParents(
                    childId = child.id,
                    adoptiveFatherId = afId,
                    adoptiveMotherId = amId,
                    sourceScreen = "AdoptExistingRelativeSheet",
                    onSuccess = {
                        firestoreHelper.logActivity(
                            treeId = treeId,
                            userId = currentUserId,
                            userName = currentUserName,
                            type = "LINK",
                            description = "Recorded RA 11642 legal adoption of ${child.standardDisplayName} by ${adopter.standardDisplayName}",
                            targetId = child.id,
                            targetName = child.standardDisplayName
                        )
                        oneDone()
                    },
                    onFailure = { err -> oneDone(err) }
                )
            }
        }
        sheet.show(activity.supportFragmentManager, com.example.btproject2.ui.dialogs.ChildPickerBottomSheet.TAG)
    }

    /**
     * Unified Direction 1 Heritage Ledger Sheet for linking or managing Legal Adoptive Parent(s)
     * from a child's node (`+ Add Parent` or Member Profile card) under RA 11642.
     */
    fun openLinkAdoptiveParentForChildSheet(
        activity: androidx.appcompat.app.AppCompatActivity,
        child: Person,
        allMembers: List<Person>,
        treeId: String,
        preferMotherSlot: Boolean? = null,
        firestoreHelper: FirestoreHelper = FirestoreHelper(),
        currentTree: com.example.btproject2.models.FamilyTree? = null,
        onUpdated: () -> Unit
    ) {
        fun withResolvedTree(action: (com.example.btproject2.models.FamilyTree?) -> Unit) {
            if (currentTree != null) {
                action(currentTree)
            } else if (treeId.isNotBlank()) {
                firestoreHelper.getTree(
                    treeId = treeId,
                    onSuccess = { fetched -> action(fetched) },
                    onFailure = { action(null) }
                )
            } else {
                action(null)
            }
        }
        val af = FamilyLinkValidator.findPersonInList(child.effectiveAdoptiveFatherId(), allMembers)
        val am = FamilyLinkValidator.findPersonInList(child.effectiveAdoptiveMotherId(), allMembers)
        val assignedSummary = listOfNotNull(
            af?.standardDisplayName?.takeIf { it.isNotBlank() },
            am?.standardDisplayName?.takeIf { it.isNotBlank() }
        ).joinToString(" & ").ifBlank { null }

        fun openSlotPicker(isMotherSlot: Boolean) {
            val role = if (isMotherSlot) {
                com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole.ADOPTIVE_MOTHER
            } else {
                com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole.ADOPTIVE_FATHER
            }
            val currentSel = if (isMotherSlot) am else af
            val otherSel = if (isMotherSlot) af else am
            val partition = com.example.btproject2.engine.MemberLinkingEligibilityEngine.evaluateCandidates(
                role = role,
                draftPerson = child,
                allMembers = allMembers,
                currentSelectedId = currentSel?.id,
                otherParent = otherSel
            )
            val sheet = com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.newInstance(
                roleKind = if (isMotherSlot) {
                    com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.RoleKind.ADOPTIVE_MOTHER
                } else {
                    com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.RoleKind.ADOPTIVE_FATHER
                },
                treeId = treeId,
                selectedPersonId = currentSel?.id
            )
            sheet.eligibilityPartition = partition
            sheet.allTreeMembers = allMembers
            sheet.candidates = partition.eligible.map { it.person }
            sheet.draftSubjectPerson = child
            sheet.deferPersistence = true
            sheet.validateBeforeImmediateCommit = true
            sheet.currentAssignedAdoptiveSummary = assignedSummary
            sheet.skipButtonLabel = if (currentSel != null) {
                if (isMotherSlot) "Clear Adoptive Mother" else "Clear Adoptive Father"
            } else {
                "Cancel / Skip"
            }

            val authHelper = com.example.btproject2.firebase.AuthHelper()
            val currentUserId = authHelper.getCurrentUserId().orEmpty()
            val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"

            sheet.onClearAllAdoptiveRequested = {
                withResolvedTree { resolvedTree ->
                    val bridgeBreak = com.example.btproject2.engine.MasterClanBridgeGuard.checkClearAllAdoptiveParents(
                        tree = resolvedTree,
                        currentMembers = allMembers,
                        childId = child.id
                    )
                    if (bridgeBreak != null) {
                        com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                            activity = activity,
                            result = bridgeBreak,
                            firestoreHelper = firestoreHelper
                        )
                        return@withResolvedTree
                    }
                    firestoreHelper.linkLegalAdoptiveParents(
                        childId = child.id,
                        clearAdoptiveFather = true,
                        clearAdoptiveMother = true,
                        sourceScreen = "LinkAdoptiveParentSheet",
                        onSuccess = {
                            firestoreHelper.logActivity(
                                treeId = treeId,
                                userId = currentUserId,
                                userName = currentUserName,
                                type = "LINK",
                                description = "Cleared legal adoptive parent links for ${child.standardDisplayName}",
                                targetId = child.id,
                                targetName = child.standardDisplayName
                            )
                            KinTraceAlert.show(activity, "Cleared legal adoptive parent links for ${child.firstName}")
                            onUpdated()
                        },
                        onFailure = { err ->
                            KinTraceAlert.warning(activity, "Update Failed", err.message ?: "Could not clear adoptive parents.")
                        }
                    )
                }
            }

            fun savePickedAdopter(picked: Person?) {
                withResolvedTree { resolvedTree ->
                    val bridgeBreak = com.example.btproject2.engine.MasterClanBridgeGuard.checkChangeParentSlot(
                        tree = resolvedTree,
                        currentMembers = allMembers,
                        childId = child.id,
                        isMother = isMotherSlot,
                        isAdoptive = true,
                        newParentId = picked?.id
                    )
                    if (bridgeBreak != null) {
                        com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                            activity = activity,
                            result = bridgeBreak,
                            firestoreHelper = firestoreHelper
                        )
                        return@withResolvedTree
                    }
                    if (picked == null) {
                        if (currentSel == null) return@withResolvedTree
                        firestoreHelper.linkLegalAdoptiveParents(
                            childId = child.id,
                            clearAdoptiveFather = !isMotherSlot,
                            clearAdoptiveMother = isMotherSlot,
                            sourceScreen = "LinkAdoptiveParentSheet",
                            onSuccess = {
                                KinTraceAlert.show(activity, "Removed legal adoptive parent link")
                                onUpdated()
                            },
                            onFailure = { err ->
                                KinTraceAlert.warning(activity, "Update Failed", err.message ?: "Failed to update adoptive link.")
                            }
                        )
                        return@withResolvedTree
                    }

                    val evalContext = (allMembers.filterNot { it.id == picked.id } + picked)
                    val adoptPreCheck = FamilyLinkValidator.validateAdoptiveParentSlot(
                        adopter = picked,
                        child = child,
                        role = if (isMotherSlot) "adoptive mother" else "adoptive father",
                        allPersons = evalContext
                    )
                    if (!adoptPreCheck.isValid) {
                        val err = adoptPreCheck.errors.first()
                        com.example.btproject2.utils.KinTraceModalDialog.Builder(activity)
                            .setTitle(err.title)
                            .setMessage(err.message)
                            .setPositiveButton("Understood", null)
                            .show()
                        return@withResolvedTree
                    }

                    val commitAdoptiveLink: (Person) -> Unit = { persistedAdopter ->
                        val mandatorySpouse = com.example.btproject2.engine.RelativeAdoptionRuleEngine
                            .findMandatoryJointSpouse(persistedAdopter, child, allMembers)
                        val targetAfId = when {
                            !isMotherSlot -> persistedAdopter.id
                            mandatorySpouse != null -> mandatorySpouse.id
                            else -> null
                        }
                        val targetAmId = when {
                            isMotherSlot -> persistedAdopter.id
                            mandatorySpouse != null -> mandatorySpouse.id
                            else -> null
                        }

                        firestoreHelper.linkLegalAdoptiveParents(
                            childId = child.id,
                            adoptiveFatherId = targetAfId,
                            adoptiveMotherId = targetAmId,
                            sourceScreen = "LinkAdoptiveParentSheet",
                            onSuccess = {
                                firestoreHelper.logActivity(
                                    treeId = treeId,
                                    userId = currentUserId,
                                    userName = currentUserName,
                                    type = "LINK",
                                    description = if (mandatorySpouse != null) {
                                        "Linked ${persistedAdopter.standardDisplayName} & ${mandatorySpouse.standardDisplayName} jointly as Legal Adoptive Parents of ${child.standardDisplayName} (RA 11642 Sec. 21)"
                                    } else {
                                        "Linked ${persistedAdopter.standardDisplayName} as Legal Adoptive Parent of ${child.standardDisplayName} (RA 11642)"
                                    },
                                    targetId = child.id,
                                    targetName = child.standardDisplayName
                                )
                                val toastMsg = if (mandatorySpouse != null) {
                                    "Jointly linked ${persistedAdopter.firstName} & ${mandatorySpouse.firstName} as Legal Adoptive Parents (RA 11642 Sec. 21)"
                                } else {
                                    "Linked ${persistedAdopter.firstName} as Legal Adoptive Parent (birth parents preserved)"
                                }
                                KinTraceAlert.show(activity, toastMsg)
                                onUpdated()
                            },
                            onFailure = { err ->
                                com.example.btproject2.utils.KinTraceModalDialog.Builder(activity)
                                    .setTitle("Cannot Link Legal Adoptive Parent")
                                    .setMessage(err.message ?: "Failed to link adoptive parent.")
                                    .setPositiveButton("Understood", null)
                                    .show()
                            }
                        )
                    }

                    if (com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.isDraftPersonId(picked.id)) {
                        firestoreHelper.addPerson(
                            picked.copy(id = ""),
                            onSuccess = { savedId ->
                                commitAdoptiveLink(picked.copy(id = savedId))
                            },
                            onFailure = { err ->
                                com.example.btproject2.utils.KinTraceModalDialog.Builder(activity)
                                    .setTitle("Cannot Create Adoptive Parent")
                                    .setMessage(err.message ?: "Failed to save adoptive parent.")
                                    .setPositiveButton("Understood", null)
                                    .show()
                            }
                        )
                    } else {
                        commitAdoptiveLink(picked)
                    }
                }
            }

            sheet.onMemberPicked = { picked -> savePickedAdopter(picked) }
            sheet.onQuickCreated = { created -> savePickedAdopter(created) }
            sheet.show(activity.supportFragmentManager, com.example.btproject2.ui.dialogs.MemberPickerBottomSheet.TAG)
        }

        if (preferMotherSlot != null) {
            openSlotPicker(preferMotherSlot)
            return
        }

        val childName = child.standardDisplayName.ifBlank { child.firstName }
        val options = mutableListOf(
            "1. Select Legal Adoptive Father (Male)\n   ${af?.let { "Current: ${it.standardDisplayName}" } ?: "Tap to choose eligible male relative or adopter"}",
            "2. Select Legal Adoptive Mother (Female)\n   ${am?.let { "Current: ${it.standardDisplayName}" } ?: "Tap to choose eligible female relative or adopter"}"
        )
        if (assignedSummary != null) {
            options.add("3. Clear All Legal Adoptive Parents\n   (Removes $assignedSummary; birth parents stay intact)")
        }

        com.example.btproject2.utils.KinTraceModalDialog.Builder(activity)
            .setTitle("Legal Adoptive Parents · $childName")
            .setMessage("RA 11642 · Biological parents & bloodline % stay untouched. Selecting a married relative auto-links their spouse jointly (Sec. 21).")
            .setItems(options.toTypedArray()) { _, which ->
                when (which) {
                    0 -> openSlotPicker(isMotherSlot = false)
                    1 -> openSlotPicker(isMotherSlot = true)
                    2 -> {
                        withResolvedTree { resolvedTree ->
                            val bridgeBreak = com.example.btproject2.engine.MasterClanBridgeGuard.checkClearAllAdoptiveParents(
                                tree = resolvedTree,
                                currentMembers = allMembers,
                                childId = child.id
                            )
                            if (bridgeBreak != null) {
                                com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                                    activity = activity,
                                    result = bridgeBreak,
                                    firestoreHelper = firestoreHelper
                                )
                                return@withResolvedTree
                            }
                            firestoreHelper.linkLegalAdoptiveParents(
                                childId = child.id,
                                clearAdoptiveFather = true,
                                clearAdoptiveMother = true,
                                sourceScreen = "LinkAdoptiveParentDialog",
                                onSuccess = {
                                    KinTraceAlert.show(activity, "Cleared legal adoptive parent links for ${child.firstName}")
                                    onUpdated()
                                },
                                onFailure = { err ->
                                    KinTraceAlert.warning(activity, "Update Failed", err.message ?: "Failed to clear adoptive parents.")
                                }
                            )
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

