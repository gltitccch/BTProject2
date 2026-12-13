package com.example.btproject2.engine

import com.example.btproject2.engine.ChildLinkingEligibilityEngine.ChildLinkSelection
import com.example.btproject2.models.MarriageRecord
import com.example.btproject2.models.Person
import com.example.btproject2.utils.PhilippineNameRules
import com.example.btproject2.utils.RegistrationValidator
import java.util.Locale

/**
 * Pure-Kotlin live on-the-spot form validation engine shared across every KinTrace input module.
 *
 * Evaluates fields, family links, dates, passing records, and account/tree setup inputs in real
 * time without side effects or notification writes, returning structured [FieldValidationIssue]s
 * with plain-English explanations and optional safe 1-tap fixes.
 */
object MemberFormLiveValidator {

    enum class GuardSeverity {
        BLOCKING,
        SOFT_HINT
    }

    enum class FixActionType {
        NONE,
        CLEAN_NAME,
        REMOVE_CONFLICTING_CHILD,
        CLEAR_FATHER,
        CLEAR_MOTHER,
        CLEAR_ADOPTIVE_FATHER,
        CLEAR_ADOPTIVE_MOTHER,
        CLEAR_SPOUSE,
        SWITCH_TO_ADOPTIVE,
        MARK_DECEASED,
        SET_MARITAL_MARRIED,
        SET_MARITAL_WIDOWED,
        CLEAR_DEATH_DATE,
        CLEAR_MARRIAGE_DATE,
        MATCH_FATHER_NAME_FOR_JR,
        CLEAR_SUFFIX
    }

    data class FieldValidationIssue(
        val fieldKey: String,
        val stepIndex: Int, // 0 = Identity, 1 = Family Links, 2 = Timeline & Save
        val severity: GuardSeverity,
        val title: String,
        val badge: String,
        val message: String,
        val fixLabel: String? = null,
        val fixType: FixActionType = FixActionType.NONE,
        val fixPayload: String? = null,
        val cutoffHint: String? = null
    )

    data class MemberFormValidationSummary(
        val issuesByField: Map<String, FieldValidationIssue>
    ) {
        val blockingIssues: List<FieldValidationIssue>
            get() = issuesByField.values.filter { it.severity == GuardSeverity.BLOCKING }

        val errorSteps: Set<Int>
            get() = blockingIssues.map { it.stepIndex }.toSet()

        fun blockingForStep(stepIndex: Int): List<FieldValidationIssue> =
            blockingIssues.filter { it.stepIndex == stepIndex }

        fun issueFor(fieldKey: String): FieldValidationIssue? = issuesByField[fieldKey]

        val hasBlockingErrors: Boolean get() = blockingIssues.isNotEmpty()
    }

    data class MemberFormDraft(
        val existingPersonId: String = "",
        val treeId: String = "",
        val firstName: String = "",
        val middleName: String = "",
        val lastName: String = "",
        val suffix: String = "",
        val maidenName: String = "",
        val gender: String = "Male",
        val birthDate: String = "",
        val isLiving: Boolean = true,
        val deathDate: String = "",
        val maritalStatus: String = "Single",
        val marriageDate: String = "",
        val father: Person? = null,
        val mother: Person? = null,
        val adoptiveFather: Person? = null,
        val adoptiveMother: Person? = null,
        val spouse: Person? = null,
        val fatherRelationshipType: String = "Biological",
        val motherRelationshipType: String = "Biological",
        val selectedChildren: List<ChildLinkSelection> = emptyList(),
        val isVerifiedConsanguineousBirth: Boolean = false,
        val formerSpouseIds: List<String> = emptyList(),
        val marriageRecords: List<MarriageRecord> = emptyList(),
        val lineageRole: String = ""
    ) {
        fun toDraftPerson(): Person = Person(
            id = existingPersonId,
            firstName = firstName.trim(),
            middleName = middleName.trim(),
            lastName = lastName.trim(),
            suffix = PhilippineNameRules.normalizeSuffix(suffix),
            maidenName = if (gender.equals("Female", ignoreCase = true)) maidenName.trim() else "",
            gender = gender,
            birthDate = birthDate.trim(),
            isLiving = isLiving,
            deathDate = if (isLiving) "" else deathDate.trim(),
            maritalStatus = maritalStatus,
            marriageDate = marriageDate.trim(),
            fatherId = father?.id,
            motherId = mother?.id,
            adoptiveFatherId = adoptiveFather?.id,
            adoptiveMotherId = adoptiveMother?.id,
            spouseId = spouse?.id,
            formerSpouseIds = formerSpouseIds,
            marriageRecords = marriageRecords,
            lineageRole = lineageRole,
            fatherRelationshipType = fatherRelationshipType.ifBlank { "Biological" },
            motherRelationshipType = motherRelationshipType.ifBlank { "Biological" },
            treeId = treeId,
            isVerifiedConsanguineousBirth = isVerifiedConsanguineousBirth
        )
    }

    const val FIELD_FIRST_NAME = "firstName"
    const val FIELD_MIDDLE_NAME = "middleName"
    const val FIELD_LAST_NAME = "lastName"
    const val FIELD_SUFFIX = "suffix"
    const val FIELD_MAIDEN_NAME = "maidenName"
    const val FIELD_FATHER = "father"
    const val FIELD_MOTHER = "mother"
    const val FIELD_ADOPTIVE_FATHER = "adoptiveFather"
    const val FIELD_ADOPTIVE_MOTHER = "adoptiveMother"
    const val FIELD_SPOUSE = "spouse"
    const val FIELD_CHILDREN = "children"
    const val FIELD_CIVIL_STATUS = "civilStatus"
    const val FIELD_BIRTH_DATE = "birthDate"
    const val FIELD_DEATH_DATE = "deathDate"
    const val FIELD_MARRIAGE_DATE = "marriageDate"

    private val CLEANABLE_NAME_CHAR_REGEX = Regex("[^A-Za-zÀ-ÖØ-öø-ÿ.'\\- ]")

    /**
     * Style 3 Smart Valid-Year Cutoff Hint for a parent being created/edited relative to a known [child].
     * Computes the exact latest allowed birth year so the user never has to do mental math.
     */
    fun buildParentBirthYearCutoffHint(child: Person, isAdoptive: Boolean): String? {
        val childYear = FamilyLinkValidator.extractYear(child.birthDate) ?: return null
        val minGap = if (isAdoptive) 16 else 12
        val maxParentYear = childYear - minGap
        val childLabel = child.firstName.trim().ifBlank { "the child" }
        return if (isAdoptive) {
            "Tip: Must be born in $maxParentYear or earlier (at least 16 years older than $childLabel, b. $childYear, under RA 11642)."
        } else {
            "Tip: Must be born in $maxParentYear or earlier (at least 12 years older than $childLabel, b. $childYear)."
        }
    }

    /**
     * Style 3 Smart Valid-Year Cutoff Hint for a child being created/edited relative to a known [parent].
     */
    fun buildChildBirthYearCutoffHint(parent: Person, isAdoptive: Boolean): String? {
        val parentYear = FamilyLinkValidator.extractYear(parent.birthDate) ?: return null
        val minGap = if (isAdoptive) 16 else 12
        val minChildYear = parentYear + minGap
        val parentLabel = parent.firstName.trim().ifBlank { "the parent" }
        return if (isAdoptive) {
            "Tip: Must be born in $minChildYear or later (at least 16 years younger than $parentLabel, b. $parentYear, under RA 11642)."
        } else {
            "Tip: Must be born in $minChildYear or later (at least 12 years younger than $parentLabel, b. $parentYear)."
        }
    }

    /**
     * Style 3 Smart Valid-Year Cutoff Hint when creating a standalone biological parent (e.g., second parent
     * staged before the child form is filled).
     */
    fun buildMinBiologicalParentAgeCutoffHint(
        currentYear: Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    ): String {
        val maxYear = currentYear - 12
        return "Tip: Must be born in $maxYear or earlier (a biological parent must be at least 12 years old)."
    }

    /**
     * Produces a safe cleaned name suggestion by stripping illegal digits/symbols and collapsing spaces.
     */
    fun suggestCleanName(raw: String): String? {
        val stripped = raw.replace(CLEANABLE_NAME_CHAR_REGEX, "")
            .trim()
            .replace("\\s+".toRegex(), " ")
        if (stripped.none { it.isLetter() }) return null
        return PhilippineNameRules.toTitleCaseName(stripped)
    }

    /**
     * Live validation for any personal name field (First, Middle, Last, Maiden, or Suffix).
     * Calm when untouched and blank; flags numbers/symbols on the spot as soon as typed.
     */
    fun validatePersonalNameLive(
        fieldKey: String,
        value: String,
        fieldLabel: String,
        required: Boolean,
        enforceRequired: Boolean,
        stepIndex: Int = 0
    ): FieldValidationIssue? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            if (required && enforceRequired) {
                return FieldValidationIssue(
                    fieldKey = fieldKey,
                    stepIndex = stepIndex,
                    severity = GuardSeverity.BLOCKING,
                    title = "$fieldLabel Required",
                    badge = "Required",
                    message = "Please enter a valid $fieldLabel to continue."
                )
            }
            return null
        }

        if (fieldKey == FIELD_SUFFIX) {
            val normalized = PhilippineNameRules.normalizeSuffix(trimmed)
            val suffixValid = normalized.isEmpty() ||
                normalized in setOf("Jr.", "Sr.", "I", "II", "III", "IV", "V", "VI", "Esq.") ||
                PhilippineNameRules.validateNameField(normalized, fieldLabel, required = false) == null
            if (!suffixValid) {
                return FieldValidationIssue(
                    fieldKey = fieldKey,
                    stepIndex = stepIndex,
                    severity = GuardSeverity.BLOCKING,
                    title = "Invalid Suffix Format",
                    badge = "Blocked",
                    message = "\"$trimmed\" is not a recognized suffix. Use Jr., Sr., II, III, IV, or leave blank."
                )
            }
            return null
        }

        val err = PhilippineNameRules.validateNameField(trimmed, fieldLabel, required = required)
            ?: return null

        val hasDigit = trimmed.any { it.isDigit() }
        val title = if (hasDigit) "Numbers Not Allowed in $fieldLabel" else "Invalid Symbols in $fieldLabel"
        val cleaned = suggestCleanName(trimmed)
        return FieldValidationIssue(
            fieldKey = fieldKey,
            stepIndex = stepIndex,
            severity = GuardSeverity.BLOCKING,
            title = title,
            badge = "Blocked",
            message = err,
            fixLabel = cleaned?.let { "Clean to \"$it\"" },
            fixType = if (cleaned != null) FixActionType.CLEAN_NAME else FixActionType.NONE,
            fixPayload = cleaned
        )
    }

    /**
     * Evaluates the entire Add/Edit Member draft live and maps every active blocking conflict to the
     * exact field key and Heritage Folio step index (0 = Identity, 1 = Links, 2 = Timeline & Civil Status).
     */
    fun validateMemberFormLive(
        draft: MemberFormDraft,
        allMembers: List<Person>,
        touchedFields: Set<String> = emptySet(),
        enforceAllRequiredOnStep: Int? = null
    ): MemberFormValidationSummary {
        val issues = linkedMapOf<String, FieldValidationIssue>()

        // ─── STEP 0: IDENTITY & NAMES ───────────────────────────────────────
        val enforceStep0 = enforceAllRequiredOnStep == 0 || enforceAllRequiredOnStep == -1
        validatePersonalNameLive(
            fieldKey = FIELD_FIRST_NAME,
            value = draft.firstName,
            fieldLabel = "First Name",
            required = true,
            enforceRequired = enforceStep0 || FIELD_FIRST_NAME in touchedFields,
            stepIndex = 0
        )?.let { issues[FIELD_FIRST_NAME] = it }

        validatePersonalNameLive(
            fieldKey = FIELD_MIDDLE_NAME,
            value = draft.middleName,
            fieldLabel = "Middle Name",
            required = false,
            enforceRequired = false,
            stepIndex = 0
        )?.let { issues[FIELD_MIDDLE_NAME] = it }

        validatePersonalNameLive(
            fieldKey = FIELD_LAST_NAME,
            value = draft.lastName,
            fieldLabel = "Last Name",
            required = true,
            enforceRequired = enforceStep0 || FIELD_LAST_NAME in touchedFields,
            stepIndex = 0
        )?.let { issues[FIELD_LAST_NAME] = it }

        validatePersonalNameLive(
            fieldKey = FIELD_SUFFIX,
            value = draft.suffix,
            fieldLabel = "Suffix",
            required = false,
            enforceRequired = false,
            stepIndex = 0
        )?.let { issues[FIELD_SUFFIX] = it }

        if (draft.gender.equals("Female", ignoreCase = true)) {
            validatePersonalNameLive(
                fieldKey = FIELD_MAIDEN_NAME,
                value = draft.maidenName,
                fieldLabel = "Maiden Surname",
                required = false,
                enforceRequired = false,
                stepIndex = 0
            )?.let { issues[FIELD_MAIDEN_NAME] = it }
        }

        // Virtual snapshot including unsaved child links
        val rawDraftPerson = draft.toDraftPerson()
        val (effectiveDraft, virtualList) = MemberLinkingEligibilityEngine.buildVirtualTreeSnapshot(
            draftPerson = rawDraftPerson,
            allMembers = allMembers,
            selectedChildLinks = draft.selectedChildren
        )
        val normalizedMap = FamilyLinkValidator.normalizePersonMap(virtualList)
        val subjectLabel = draft.firstName.trim().ifBlank { "This member" }
        val selectedChildById = draft.selectedChildren.associateBy { it.child.id.trim().lowercase(Locale.ROOT) }

        // ─── STEP 1: FAMILY LINKS & CROSS-LINK LOOP GUARDS ──────────────────
        val father = draft.father
        val mother = draft.mother
        val spouse = draft.spouse

        if (father != null && mother != null && FamilyLinkValidator.isSameId(father.id, mother.id)) {
            issues[FIELD_MOTHER] = FieldValidationIssue(
                fieldKey = FIELD_MOTHER,
                stepIndex = 1,
                severity = GuardSeverity.BLOCKING,
                title = "Same Person Selected Twice",
                badge = "Blocked",
                message = "${mother.standardDisplayName} cannot be listed as both Father and Mother.",
                fixLabel = "Clear Mother",
                fixType = FixActionType.CLEAR_MOTHER
            )
        }

        val bothBioCoParents = !draft.fatherRelationshipType.equals("Adoptive", ignoreCase = true) &&
            !draft.fatherRelationshipType.equals("Step", ignoreCase = true) &&
            !draft.motherRelationshipType.equals("Adoptive", ignoreCase = true) &&
            !draft.motherRelationshipType.equals("Step", ignoreCase = true)
        val liveCoParentCheck = if (father != null && mother != null && bothBioCoParents) {
            FamilyLinkValidator.validateCoParents(father, mother, virtualList, skipDeepTraces = false)
        } else {
            null
        }
        val isConsanguineousCoParentReview = liveCoParentCheck != null &&
            !liveCoParentCheck.isValid &&
            FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(liveCoParentCheck)
        val allowConsanguineousReview = draft.isVerifiedConsanguineousBirth || isConsanguineousCoParentReview

        if (father != null) {
            val fKey = father.id.trim().lowercase(Locale.ROOT)
            val conflictChild = selectedChildById[fKey]?.child
                ?: virtualList.find {
                    FamilyLinkValidator.isSameId(it.id, father.id) &&
                        (FamilyLinkValidator.isSameId(it.fatherId, effectiveDraft.id) ||
                            FamilyLinkValidator.isSameId(it.motherId, effectiveDraft.id))
                }
            if (conflictChild != null || FamilyLinkValidator.isDescendantOf(father.id, effectiveDraft.id, virtualList)) {
                issues[FIELD_FATHER] = FieldValidationIssue(
                    fieldKey = FIELD_FATHER,
                    stepIndex = 1,
                    severity = GuardSeverity.BLOCKING,
                    title = "Circular Parent / Child Loop",
                    badge = "Blocked",
                    message = "${father.firstName} is already linked as $subjectLabel's child or descendant. A child cannot also be their own parent's father.",
                    fixLabel = "Clear Father",
                    fixType = FixActionType.CLEAR_FATHER
                )
            } else {
                val pCheck = FamilyLinkValidator.validateParentChild(
                    parent = father,
                    child = effectiveDraft,
                    role = "father",
                    allPersons = virtualList,
                    checkCoParents = false,
                    incomingRelationshipType = draft.fatherRelationshipType,
                    allowConsanguineousParentageReview = allowConsanguineousReview
                )
                if (!pCheck.isValid) {
                    val err = pCheck.errors.first()
                    val isDateConflict = isBirthDateTriggeredError(err.title, err.message) && draft.birthDate.isNotBlank()
                    val targetKey = if (isDateConflict) FIELD_BIRTH_DATE else FIELD_FATHER
                    val targetStep = if (isDateConflict) 2 else 1
                    val isAdoptFather = draft.fatherRelationshipType.equals("Adoptive", ignoreCase = true)
                    val smartCutoff = if (isDateConflict) buildChildBirthYearCutoffHint(father, isAdoptFather) else null
                    issues.putIfAbsent(
                        targetKey,
                        FieldValidationIssue(
                            fieldKey = targetKey,
                            stepIndex = targetStep,
                            severity = GuardSeverity.BLOCKING,
                            title = err.title,
                            badge = "Blocked",
                            message = err.message,
                            fixLabel = if (targetKey == FIELD_FATHER) "Clear Father" else null,
                            fixType = if (targetKey == FIELD_FATHER) FixActionType.CLEAR_FATHER else FixActionType.NONE,
                            cutoffHint = smartCutoff
                        )
                    )
                }
            }
        }

        if (mother != null && FIELD_MOTHER !in issues) {
            val mKey = mother.id.trim().lowercase(Locale.ROOT)
            val conflictChild = selectedChildById[mKey]?.child
                ?: virtualList.find {
                    FamilyLinkValidator.isSameId(it.id, mother.id) &&
                        (FamilyLinkValidator.isSameId(it.fatherId, effectiveDraft.id) ||
                            FamilyLinkValidator.isSameId(it.motherId, effectiveDraft.id))
                }
            if (conflictChild != null || FamilyLinkValidator.isDescendantOf(mother.id, effectiveDraft.id, virtualList)) {
                issues[FIELD_MOTHER] = FieldValidationIssue(
                    fieldKey = FIELD_MOTHER,
                    stepIndex = 1,
                    severity = GuardSeverity.BLOCKING,
                    title = "Circular Parent / Child Loop",
                    badge = "Blocked",
                    message = "${mother.firstName} is already linked as $subjectLabel's child or descendant. A child cannot also be their own parent's mother.",
                    fixLabel = "Clear Mother",
                    fixType = FixActionType.CLEAR_MOTHER
                )
            } else {
                val pCheck = FamilyLinkValidator.validateParentChild(
                    parent = mother,
                    child = effectiveDraft,
                    role = "mother",
                    allPersons = virtualList,
                    checkCoParents = false,
                    incomingRelationshipType = draft.motherRelationshipType,
                    allowConsanguineousParentageReview = allowConsanguineousReview
                )
                if (!pCheck.isValid) {
                    val err = pCheck.errors.first()
                    val isDateConflict = isBirthDateTriggeredError(err.title, err.message) && draft.birthDate.isNotBlank()
                    val targetKey = if (isDateConflict) FIELD_BIRTH_DATE else FIELD_MOTHER
                    val targetStep = if (isDateConflict) 2 else 1
                    val isAdoptMother = draft.motherRelationshipType.equals("Adoptive", ignoreCase = true)
                    val smartCutoff = if (isDateConflict) buildChildBirthYearCutoffHint(mother, isAdoptMother) else null
                    issues.putIfAbsent(
                        targetKey,
                        FieldValidationIssue(
                            fieldKey = targetKey,
                            stepIndex = targetStep,
                            severity = GuardSeverity.BLOCKING,
                            title = err.title,
                            badge = "Blocked",
                            message = err.message,
                            fixLabel = if (targetKey == FIELD_MOTHER) "Clear Mother" else null,
                            fixType = if (targetKey == FIELD_MOTHER) FixActionType.CLEAR_MOTHER else FixActionType.NONE,
                            cutoffHint = smartCutoff
                        )
                    )
                }
            }
        }

        if (father != null && mother != null && bothBioCoParents && FIELD_MOTHER !in issues && !draft.isVerifiedConsanguineousBirth) {
            val coCheck = liveCoParentCheck ?: FamilyLinkValidator.validateCoParents(father, mother, virtualList, skipDeepTraces = false)
            if (!coCheck.isValid && !FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck)) {
                val err = coCheck.errors.first()
                issues[FIELD_MOTHER] = FieldValidationIssue(
                    fieldKey = FIELD_MOTHER,
                    stepIndex = 1,
                    severity = GuardSeverity.BLOCKING,
                    title = err.title,
                    badge = "Blocked",
                    message = err.message,
                    fixLabel = "Clear Mother",
                    fixType = FixActionType.CLEAR_MOTHER
                )
            } else if (isConsanguineousCoParentReview) {
                val relSummary = FamilyLinkValidator.resolveConsanguineousRelationshipSummary(
                    father = father,
                    mother = mother,
                    allPersons = virtualList,
                    fallbackTitle = coCheck.errors.firstOrNull()?.title.orEmpty()
                )
                val isBloodRel = FamilyLinkValidator.areCoParentsBloodRelated(father, mother, virtualList)
                val badgeTag = if (isBloodRel) "Pedigree Collapse" else "Non-Marital"
                issues[FIELD_MOTHER] = FieldValidationIssue(
                    fieldKey = FIELD_MOTHER,
                    stepIndex = 1,
                    severity = GuardSeverity.SOFT_HINT,
                    title = "Legally Unacceptable Union · $badgeTag",
                    badge = badgeTag,
                    message = "${father.firstName} and ${mother.firstName} are recorded as close relatives ($relSummary). Marriage stays blocked under Philippine law, but tapping Save still lets you record their real biological child tagged as $badgeTag with double solid red lines.",
                    fixLabel = "Clear Mother",
                    fixType = FixActionType.CLEAR_MOTHER
                )
            }
        }

        val adoptiveFather = draft.adoptiveFather
        if (adoptiveFather != null && FIELD_ADOPTIVE_FATHER !in issues) {
            val afCheck = FamilyLinkValidator.validateAdoptiveParentSlot(
                adopter = adoptiveFather,
                child = effectiveDraft,
                role = "adoptive father",
                allPersons = virtualList
            )
            if (!afCheck.isValid) {
                val err = afCheck.errors.first()
                val isDateConflict = isBirthDateTriggeredError(err.title, err.message) && draft.birthDate.isNotBlank()
                issues[FIELD_ADOPTIVE_FATHER] = FieldValidationIssue(
                    fieldKey = FIELD_ADOPTIVE_FATHER,
                    stepIndex = 1,
                    severity = GuardSeverity.BLOCKING,
                    title = err.title,
                    badge = "Blocked",
                    message = err.message,
                    fixLabel = "Clear adoptive father",
                    fixType = FixActionType.CLEAR_ADOPTIVE_FATHER,
                    cutoffHint = if (isDateConflict) buildChildBirthYearCutoffHint(adoptiveFather, isAdoptive = true) else null
                )
            }
        }

        val adoptiveMother = draft.adoptiveMother
        if (adoptiveMother != null && FIELD_ADOPTIVE_MOTHER !in issues) {
            val amCheck = FamilyLinkValidator.validateAdoptiveParentSlot(
                adopter = adoptiveMother,
                child = effectiveDraft,
                role = "adoptive mother",
                allPersons = virtualList
            )
            if (!amCheck.isValid) {
                val err = amCheck.errors.first()
                val isDateConflict = isBirthDateTriggeredError(err.title, err.message) && draft.birthDate.isNotBlank()
                issues[FIELD_ADOPTIVE_MOTHER] = FieldValidationIssue(
                    fieldKey = FIELD_ADOPTIVE_MOTHER,
                    stepIndex = 1,
                    severity = GuardSeverity.BLOCKING,
                    title = err.title,
                    badge = "Blocked",
                    message = err.message,
                    fixLabel = "Clear adoptive mother",
                    fixType = FixActionType.CLEAR_ADOPTIVE_MOTHER,
                    cutoffHint = if (isDateConflict) buildChildBirthYearCutoffHint(adoptiveMother, isAdoptive = true) else null
                )
            }
        }

        if (spouse != null) {
            val sKey = spouse.id.trim().lowercase(Locale.ROOT)
            val isSelectedChild = sKey in selectedChildById
            val isSelectedParent = (father != null && FamilyLinkValidator.isSameId(father.id, spouse.id)) ||
                (mother != null && FamilyLinkValidator.isSameId(mother.id, spouse.id))
            if (isSelectedChild || isSelectedParent) {
                issues[FIELD_SPOUSE] = FieldValidationIssue(
                    fieldKey = FIELD_SPOUSE,
                    stepIndex = 1,
                    severity = GuardSeverity.BLOCKING,
                    title = "Parent / Child Cannot Be Spouse",
                    badge = "Blocked",
                    message = "${spouse.firstName} is already linked as a parent or child of $subjectLabel and cannot also be listed as a spouse.",
                    fixLabel = "Clear Spouse",
                    fixType = FixActionType.CLEAR_SPOUSE
                )
            } else {
                val spouseRes = FamilyLinkValidator.validateSpouse(effectiveDraft, spouse, virtualList, draft.marriageDate)
                if (!spouseRes.isValid) {
                    val err = spouseRes.errors.first()
                    val isMarriageDateIssue = err.field.equals("marriageDate", ignoreCase = true) ||
                        err.title.contains("Marriage Date", ignoreCase = true)
                    val targetKey = if (isMarriageDateIssue && draft.marriageDate.isNotBlank()) FIELD_MARRIAGE_DATE else FIELD_SPOUSE
                    val targetStep = if (targetKey == FIELD_MARRIAGE_DATE) 2 else 1
                    issues.putIfAbsent(
                        targetKey,
                        FieldValidationIssue(
                            fieldKey = targetKey,
                            stepIndex = targetStep,
                            severity = GuardSeverity.BLOCKING,
                            title = err.title,
                            badge = "Blocked",
                            message = err.message,
                            fixLabel = if (targetKey == FIELD_SPOUSE) "Clear Spouse" else "Clear Marriage Date",
                            fixType = if (targetKey == FIELD_SPOUSE) FixActionType.CLEAR_SPOUSE else FixActionType.CLEAR_MARRIAGE_DATE
                        )
                    )
                }
            }
        }

        // Civil Status UI lives on Step 2 (Timeline & Civil Status)
        if (spouse != null && draft.maritalStatus.equals("Single", ignoreCase = true)) {
            val isSpouseDeceased = !spouse.isLiving || spouse.deathDate.isNotBlank()
            issues[FIELD_CIVIL_STATUS] = FieldValidationIssue(
                fieldKey = FIELD_CIVIL_STATUS,
                stepIndex = 2,
                severity = GuardSeverity.BLOCKING,
                title = "Status Conflicts With Linked Spouse",
                badge = "Mismatch",
                message = if (isSpouseDeceased) {
                    "${spouse.firstName} has passed away, so Civil Status cannot stay \"Single\" — switch to Widowed."
                } else {
                    "${spouse.firstName} is linked as spouse, so Civil Status cannot stay \"Single\"."
                },
                fixLabel = if (isSpouseDeceased) "Switch to Widowed" else "Switch to Married",
                fixType = if (isSpouseDeceased) FixActionType.SET_MARITAL_WIDOWED else FixActionType.SET_MARITAL_MARRIED
            )
        }

        // Existing / Selected Children cross-validation
        val isFemale = draft.gender.equals("Female", ignoreCase = true)
        val parentRole = if (isFemale) "mother" else "father"
        val allChildrenToCheck = buildList {
            for (sel in draft.selectedChildren) {
                val relType = sel.relationshipType.ifBlank { "Biological" }
                val isAdoptSel = relType.equals("Adoptive", ignoreCase = true) ||
                    relType.equals("Adopted", ignoreCase = true)
                val wired = if (isAdoptSel) {
                    if (isFemale) {
                        sel.child.copy(adoptiveMotherId = effectiveDraft.id)
                    } else {
                        sel.child.copy(adoptiveFatherId = effectiveDraft.id)
                    }
                } else if (isFemale) {
                    sel.child.copy(
                        motherId = effectiveDraft.id,
                        motherRelationshipType = relType,
                        isVerifiedConsanguineousBirth = sel.child.isVerifiedConsanguineousBirth || sel.isVerifiedConsanguineousBirth,
                        consanguineousParentageNote = sel.consanguineousParentageNote.ifBlank { sel.child.consanguineousParentageNote }
                    )
                } else {
                    sel.child.copy(
                        fatherId = effectiveDraft.id,
                        fatherRelationshipType = relType,
                        isVerifiedConsanguineousBirth = sel.child.isVerifiedConsanguineousBirth || sel.isVerifiedConsanguineousBirth,
                        consanguineousParentageNote = sel.consanguineousParentageNote.ifBlank { sel.child.consanguineousParentageNote }
                    )
                }
                add(Triple(wired, true, isAdoptSel))
            }
            if (draft.existingPersonId.isNotBlank()) {
                for (existing in allMembers) {
                    val alreadyListed = draft.selectedChildren.any { FamilyLinkValidator.isSameId(it.child.id, existing.id) }
                    if (!alreadyListed &&
                        (FamilyLinkValidator.isSameId(existing.fatherId, draft.existingPersonId) ||
                            FamilyLinkValidator.isSameId(existing.motherId, draft.existingPersonId) ||
                            FamilyLinkValidator.isSameId(existing.adoptiveFatherId, draft.existingPersonId) ||
                            FamilyLinkValidator.isSameId(existing.adoptiveMotherId, draft.existingPersonId))
                    ) {
                        val isAdoptExisting = existing.hasAdoptiveParent(draft.existingPersonId) &&
                            !existing.hasBiologicalParent(draft.existingPersonId)
                        add(Triple(existing, false, isAdoptExisting))
                    }
                }
            }
        }

        for ((child, isInSelectedList, isAdoptiveLink) in allChildrenToCheck) {
            val isCircularAncestor = (father != null && FamilyLinkValidator.isSameId(child.id, father.id)) ||
                (mother != null && FamilyLinkValidator.isSameId(child.id, mother.id)) ||
                FamilyLinkValidator.isAncestorInCombinedGraph(child.id, effectiveDraft.id, normalizedMap)
            if (isCircularAncestor) {
                issues.putIfAbsent(
                    FIELD_CHILDREN,
                    FieldValidationIssue(
                        fieldKey = FIELD_CHILDREN,
                        stepIndex = 1,
                        severity = GuardSeverity.BLOCKING,
                        title = "Circular Ancestry Loop (${child.firstName})",
                        badge = "Blocked",
                        message = "${child.firstName} is already registered as an ancestor of $subjectLabel. Linking $subjectLabel as parent of ${child.firstName} creates an impossible loop.",
                        fixLabel = if (isInSelectedList) "Unlink ${child.firstName}" else null,
                        fixType = if (isInSelectedList) FixActionType.REMOVE_CONFLICTING_CHILD else FixActionType.NONE,
                        fixPayload = child.id
                    )
                )
                continue
            }

            val childCheck = if (isAdoptiveLink) {
                val adoptEval = RelativeAdoptionRuleEngine.evaluateAdoption(
                    primaryAdopter = effectiveDraft,
                    child = child,
                    allPersons = virtualList,
                    expectedRole = if (isFemale) "adoptive mother" else "adoptive father",
                    enforceJointSpouse = isInSelectedList,
                    checkSlotOccupancy = false
                )
                FamilyLinkValidator.ValidationResult(adoptEval.blockingIssues)
            } else {
                val otherExistingParentId = if (isFemale) child.effectiveBiologicalFatherId() else child.effectiveBiologicalMotherId()
                val otherExistingParent = FamilyLinkValidator.findPersonInList(otherExistingParentId, virtualList)
                val childAllowsConsangReview = child.isVerifiedConsanguineousBirth || (
                    otherExistingParent != null &&
                        !FamilyLinkValidator.isSameId(otherExistingParent.id, effectiveDraft.id) &&
                        FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(
                            FamilyLinkValidator.validateCoParents(
                                if (isFemale) otherExistingParent else effectiveDraft,
                                if (isFemale) effectiveDraft else otherExistingParent,
                                virtualList,
                                skipDeepTraces = false
                            )
                        )
                    )
                FamilyLinkValidator.validateParentChild(
                    parent = effectiveDraft,
                    child = child,
                    role = parentRole,
                    allPersons = virtualList,
                    checkCoParents = false,
                    allowConsanguineousParentageReview = childAllowsConsangReview
                )
            }
            if (!childCheck.isValid) {
                val err = childCheck.errors.first()
                val titleLow = err.title.lowercase(Locale.ROOT)
                val msgLow = err.message.lowercase(Locale.ROOT)
                val isDeathIssue = !draft.isLiving && draft.deathDate.isNotBlank() &&
                    ("passing" in msgLow || "death" in titleLow || "deceased" in msgLow || "died" in msgLow)
                val isBirthIssue = draft.birthDate.isNotBlank() &&
                    ("age" in titleLow || "gap" in titleLow || "younger" in msgLow || "older" in msgLow || "12" in msgLow || "born" in msgLow)

                when {
                    isDeathIssue -> {
                        issues.putIfAbsent(
                            FIELD_DEATH_DATE,
                            FieldValidationIssue(
                                fieldKey = FIELD_DEATH_DATE,
                                stepIndex = 2,
                                severity = GuardSeverity.BLOCKING,
                                title = "Passing Date Conflicts With ${child.firstName}",
                                badge = "Blocked",
                                message = err.message,
                                fixLabel = "Clear Passing Date",
                                fixType = FixActionType.CLEAR_DEATH_DATE
                            )
                        )
                    }
                    isBirthIssue -> {
                        val originalChildForAdoptiveCheck = selectedChildById[child.id.trim().lowercase(Locale.ROOT)]?.child ?: child
                        val canSwitchAdoptive = isInSelectedList &&
                            !isAdoptiveLink &&
                            RelativeAdoptionRuleEngine.evaluateAdoption(
                                primaryAdopter = effectiveDraft,
                                child = originalChildForAdoptiveCheck,
                                allPersons = virtualList,
                                expectedRole = if (isFemale) "adoptive mother" else "adoptive father",
                                enforceJointSpouse = true,
                                checkSlotOccupancy = false
                            ).isAllowed
                        issues.putIfAbsent(
                            FIELD_BIRTH_DATE,
                            FieldValidationIssue(
                                fieldKey = FIELD_BIRTH_DATE,
                                stepIndex = 2,
                                severity = GuardSeverity.BLOCKING,
                                title = err.title,
                                badge = "Blocked",
                                message = err.message,
                                fixLabel = if (canSwitchAdoptive) "Mark ${child.firstName} as Adoptive" else null,
                                fixType = if (canSwitchAdoptive) FixActionType.SWITCH_TO_ADOPTIVE else FixActionType.NONE,
                                fixPayload = if (canSwitchAdoptive) child.id else null,
                                cutoffHint = buildParentBirthYearCutoffHint(child, isAdoptiveLink)
                            )
                        )
                    }
                    else -> {
                        issues.putIfAbsent(
                            FIELD_CHILDREN,
                            FieldValidationIssue(
                                fieldKey = FIELD_CHILDREN,
                                stepIndex = 1,
                                severity = GuardSeverity.BLOCKING,
                                title = "Cannot Link ${child.firstName}",
                                badge = "Blocked",
                                message = err.message,
                                fixLabel = if (isInSelectedList) "Unlink ${child.firstName}" else null,
                                fixType = if (isInSelectedList) FixActionType.REMOVE_CONFLICTING_CHILD else FixActionType.NONE,
                                fixPayload = child.id
                            )
                        )
                    }
                }
            }
        }

        // ─── STEP 2: TIMELINE DATES (BIRTH, PASSING, MARRIAGE) ──────────────
        if (draft.birthDate.isNotBlank()) {
            if (FamilyLinkValidator.isDateInFuture(draft.birthDate)) {
                issues[FIELD_BIRTH_DATE] = FieldValidationIssue(
                    fieldKey = FIELD_BIRTH_DATE,
                    stepIndex = 2,
                    severity = GuardSeverity.BLOCKING,
                    title = "Birthdate Cannot Be in the Future",
                    badge = "Blocked",
                    message = "Birthdate (${draft.birthDate}) is after today. Please pick a valid past or current date."
                )
            } else if (draft.isLiving) {
                val age = FamilyLinkValidator.calculateAgeYears(draft.birthDate)
                if (age != null && age > 130) {
                    issues.putIfAbsent(
                        FIELD_BIRTH_DATE,
                        FieldValidationIssue(
                            fieldKey = FIELD_BIRTH_DATE,
                            stepIndex = 2,
                            severity = GuardSeverity.BLOCKING,
                            title = "Age Limit Exceeded ($age yrs)",
                            badge = "Blocked",
                            message = "$subjectLabel cannot still be marked Living at age $age (maximum 130 years). Mark as Deceased or adjust the birth year.",
                            fixLabel = "Mark as Deceased",
                            fixType = FixActionType.MARK_DECEASED
                        )
                    )
                }
            }
        }

        if (!draft.isLiving && draft.deathDate.isNotBlank()) {
            val passingIssue = validatePassingDateLive(
                person = effectiveDraft,
                proposedDeathDate = draft.deathDate,
                allMembers = virtualList
            )
            if (passingIssue != null) {
                issues[FIELD_DEATH_DATE] = passingIssue
            }
        }

        if (draft.marriageDate.isNotBlank()) {
            val marriageIssue = validateMarriageDateLive(
                person = effectiveDraft,
                spouse = spouse,
                proposedMarriageDate = draft.marriageDate
            )
            if (marriageIssue != null) {
                issues[FIELD_MARRIAGE_DATE] = marriageIssue
            }
        }

        if (FIELD_BIRTH_DATE !in issues &&
            (draft.lineageRole.equals("PATRIARCH", ignoreCase = true) ||
                draft.lineageRole.equals("MATRIARCH", ignoreCase = true))
        ) {
            val roleCheck = FamilyLinkValidator.validateLineageRole(effectiveDraft)
            if (!roleCheck.isValid) {
                val err = roleCheck.errors.first()
                issues[FIELD_BIRTH_DATE] = FieldValidationIssue(
                    fieldKey = FIELD_BIRTH_DATE,
                    stepIndex = 2,
                    severity = GuardSeverity.BLOCKING,
                    title = err.title,
                    badge = "Blocked",
                    message = err.message
                )
            }
        }

        validatePsaSuffixConsistency(draft, issues)

        return MemberFormValidationSummary(issues)
    }

    private fun normalizeNameToken(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    private fun validatePsaSuffixConsistency(
        draft: MemberFormDraft,
        issues: MutableMap<String, FieldValidationIssue>
    ) {
        val normalizedSuffix = PhilippineNameRules.normalizeSuffix(draft.suffix)
        if (normalizedSuffix.isBlank()) return

        if (draft.gender.equals("Female", ignoreCase = true) &&
            (normalizedSuffix == "Jr." || normalizedSuffix == "Sr.")
        ) {
            if (FIELD_SUFFIX !in issues) {
                issues[FIELD_SUFFIX] = FieldValidationIssue(
                    fieldKey = FIELD_SUFFIX,
                    stepIndex = 0,
                    severity = GuardSeverity.SOFT_HINT,
                    title = "Double-Check Suffix",
                    badge = "Naming Tip",
                    message = "\"$normalizedSuffix\" is usually used for male family members. You can clear the suffix in one tap, or keep it if that is what appears on her official birth certificate.",
                    fixLabel = "Clear Suffix",
                    fixType = FixActionType.CLEAR_SUFFIX
                )
            }
            return
        }

        val father = draft.father
        if (normalizedSuffix == "Jr." && father != null) {
            val childFirst = normalizeNameToken(draft.firstName)
            val childLast = normalizeNameToken(draft.lastName)
            val fatherFirst = normalizeNameToken(father.firstName)
            val fatherLast = normalizeNameToken(father.lastName)
            if (fatherFirst.isBlank() && fatherLast.isBlank()) return
            if (childFirst.isBlank() && childLast.isBlank()) return

            // Philippine middle names normally come from the mother's maiden surname, so only First + Last must align.
            val sameFirst = fatherFirst.isBlank() || childFirst.isBlank() || childFirst == fatherFirst
            val sameLast = fatherLast.isBlank() || childLast.isBlank() || childLast == fatherLast
            if (!sameFirst || !sameLast) {
                val fatherDisplay = listOf(father.firstName.trim(), father.lastName.trim())
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                    .ifBlank { "the father" }
                val tipMessage = "Usually, \"Jr.\" is only used when a son has the exact same first and last name as his father ($fatherDisplay). If he was named after a grandfather or uncle instead, use \"II\". You can still save as-is if this is what appears on his birth certificate."

                if (FIELD_SUFFIX !in issues) {
                    issues[FIELD_SUFFIX] = FieldValidationIssue(
                        fieldKey = FIELD_SUFFIX,
                        stepIndex = 0,
                        severity = GuardSeverity.SOFT_HINT,
                        title = "Name Differs From Father",
                        badge = "Naming Tip",
                        message = tipMessage,
                        fixLabel = "Match Father's Name",
                        fixType = FixActionType.MATCH_FATHER_NAME_FOR_JR
                    )
                }
                if (FIELD_FATHER !in issues) {
                    issues[FIELD_FATHER] = FieldValidationIssue(
                        fieldKey = FIELD_FATHER,
                        stepIndex = 1,
                        severity = GuardSeverity.SOFT_HINT,
                        title = "Name Differs From Father",
                        badge = "Naming Tip",
                        message = tipMessage,
                        fixLabel = "Match Father's Name",
                        fixType = FixActionType.MATCH_FATHER_NAME_FOR_JR
                    )
                }
            }
        }
    }

    /**
     * Live validation for a member's passing date — shared across Add Member, Edit Member,
     * Member Detail ("Mark Deceased"), and Interactive Tree ("Mark Deceased").
     */
    fun validatePassingDateLive(
        person: Person,
        proposedDeathDate: String,
        allMembers: List<Person>
    ): FieldValidationIssue? {
        val cleanDate = proposedDeathDate.trim()
        if (cleanDate.isEmpty()) return null

        if (FamilyLinkValidator.isDateInFuture(cleanDate)) {
            return FieldValidationIssue(
                fieldKey = FIELD_DEATH_DATE,
                stepIndex = 2,
                severity = GuardSeverity.BLOCKING,
                title = "Future Date of Passing",
                badge = "Blocked",
                message = "Date of passing ($cleanDate) cannot be in the future.",
                fixLabel = "Clear Passing Date",
                fixType = FixActionType.CLEAR_DEATH_DATE
            )
        }

        if (person.birthDate.isNotBlank()) {
            val cmpBirth = FamilyLinkValidator.compareDatesChronologically(cleanDate, person.birthDate)
            if (cmpBirth != null && cmpBirth < 0) {
                return FieldValidationIssue(
                    fieldKey = FIELD_DEATH_DATE,
                    stepIndex = 2,
                    severity = GuardSeverity.BLOCKING,
                    title = "Passing Before Birthdate",
                    badge = "Blocked",
                    message = "Date of passing ($cleanDate) cannot be earlier than birthdate (${person.birthDate}).",
                    fixLabel = "Clear Passing Date",
                    fixType = FixActionType.CLEAR_DEATH_DATE
                )
            }
        }

        if (person.marriageDate.isNotBlank()) {
            val cmpMarriage = FamilyLinkValidator.compareDatesChronologically(cleanDate, person.marriageDate)
            if (cmpMarriage != null && cmpMarriage < 0) {
                return FieldValidationIssue(
                    fieldKey = FIELD_DEATH_DATE,
                    stepIndex = 2,
                    severity = GuardSeverity.BLOCKING,
                    title = "Passing Before Marriage Date",
                    badge = "Blocked",
                    message = "Date of passing ($cleanDate) cannot be earlier than marriage date (${person.marriageDate}).",
                    fixLabel = "Clear Passing Date",
                    fixType = FixActionType.CLEAR_DEATH_DATE
                )
            }
        }

        if (person.id.isNotBlank()) {
            val personWithDeath = person.copy(isLiving = false, deathDate = cleanDate)
            val maternalChildren = allMembers.filter {
                FamilyLinkValidator.isSameId(it.motherId, person.id) &&
                    (it.motherRelationshipType.isBlank() || it.motherRelationshipType.equals("Biological", ignoreCase = true))
            }
            for (child in maternalChildren) {
                val chrono = FamilyLinkValidator.validateParentDeathChronology(personWithDeath, child, "mother")
                if (!chrono.isAllowed) {
                    return FieldValidationIssue(
                        fieldKey = FIELD_DEATH_DATE,
                        stepIndex = 2,
                        severity = GuardSeverity.BLOCKING,
                        title = "Conflicts With Child ${child.firstName}",
                        badge = "Blocked",
                        message = "Date of passing ($cleanDate) cannot be earlier than biological child ${child.firstName}'s birthdate (${child.birthDate}).",
                        fixLabel = "Clear Passing Date",
                        fixType = FixActionType.CLEAR_DEATH_DATE
                    )
                }
            }

            val paternalChildren = allMembers.filter {
                FamilyLinkValidator.isSameId(it.fatherId, person.id) &&
                    (it.fatherRelationshipType.isBlank() || it.fatherRelationshipType.equals("Biological", ignoreCase = true))
            }
            for (child in paternalChildren) {
                val chrono = FamilyLinkValidator.validateParentDeathChronology(personWithDeath, child, "father")
                if (!chrono.isAllowed) {
                    return FieldValidationIssue(
                        fieldKey = FIELD_DEATH_DATE,
                        stepIndex = 2,
                        severity = GuardSeverity.BLOCKING,
                        title = "Conflicts With Child ${child.firstName}",
                        badge = "Blocked",
                        message = "${child.firstName}'s birthdate (${child.birthDate}) conflicts with this passing date: ${chrono.message}",
                        fixLabel = "Clear Passing Date",
                        fixType = FixActionType.CLEAR_DEATH_DATE
                    )
                }
            }

            val adoptiveChildren = allMembers.filter {
                it.hasAdoptiveParent(person.id)
            }
            for (child in adoptiveChildren) {
                val adoptChrono = FamilyLinkValidator.validateAdoptiveParentDeathChronology(personWithDeath, child, "adoptive parent")
                if (!adoptChrono.isAllowed) {
                    return FieldValidationIssue(
                        fieldKey = FIELD_DEATH_DATE,
                        stepIndex = 2,
                        severity = GuardSeverity.BLOCKING,
                        title = "Conflicts With Adopted Child ${child.firstName}",
                        badge = "Blocked",
                        message = "Date of passing ($cleanDate) cannot be earlier than adopted child ${child.firstName}'s birthdate (${child.birthDate}).",
                        fixLabel = "Clear Passing Date",
                        fixType = FixActionType.CLEAR_DEATH_DATE
                    )
                }
            }
        }

        return null
    }

    /**
     * Checks whether a feasible passing date triggers the soft posthumous father confirmation
     * dialog (301..450 days after passing) so existing legal edge warnings remain preserved.
     */
    fun checkPaternalPosthumousWarning(
        person: Person,
        proposedDeathDate: String,
        allMembers: List<Person>
    ): Pair<Person, String>? {
        val cleanDate = proposedDeathDate.trim()
        if (cleanDate.isEmpty() || person.id.isBlank()) return null
        val personWithDeath = person.copy(isLiving = false, deathDate = cleanDate)
        val paternalChildren = allMembers.filter {
            FamilyLinkValidator.isSameId(it.fatherId, person.id) &&
                (it.fatherRelationshipType.isBlank() || it.fatherRelationshipType.equals("Biological", ignoreCase = true))
        }
        for (child in paternalChildren) {
            val chrono = FamilyLinkValidator.validateParentDeathChronology(personWithDeath, child, "father")
            if (chrono.isAllowed && chrono.isPosthumousWarning) {
                return child to chrono.message
            }
        }
        return null
    }

    /**
     * Live validation for a marriage date against today, birthdates, and passing dates of both spouses.
     */
    fun validateMarriageDateLive(
        person: Person,
        spouse: Person?,
        proposedMarriageDate: String
    ): FieldValidationIssue? {
        val cleanDate = proposedMarriageDate.trim()
        if (cleanDate.isEmpty()) return null

        if (FamilyLinkValidator.isDateInFuture(cleanDate)) {
            return FieldValidationIssue(
                fieldKey = FIELD_MARRIAGE_DATE,
                stepIndex = 2,
                severity = GuardSeverity.BLOCKING,
                title = "Future Marriage Date",
                badge = "Blocked",
                message = "Marriage date ($cleanDate) cannot be in the future.",
                fixLabel = "Clear Marriage Date",
                fixType = FixActionType.CLEAR_MARRIAGE_DATE
            )
        }

        if (person.birthDate.isNotBlank()) {
            val cmpBirth = FamilyLinkValidator.compareDatesChronologically(cleanDate, person.birthDate)
            if (cmpBirth != null && cmpBirth < 0) {
                return FieldValidationIssue(
                    fieldKey = FIELD_MARRIAGE_DATE,
                    stepIndex = 2,
                    severity = GuardSeverity.BLOCKING,
                    title = "Marriage Before Birthdate",
                    badge = "Blocked",
                    message = "Marriage date ($cleanDate) cannot be earlier than birthdate (${person.birthDate}).",
                    fixLabel = "Clear Marriage Date",
                    fixType = FixActionType.CLEAR_MARRIAGE_DATE
                )
            }
            val cal = FamilyLinkValidator.parseDateToCalendar(cleanDate)
            val ageAtMarriage = cal?.let { MarriageValidationEngine.calculateAgeOnEventDate(person.birthDate, it) }
            if (ageAtMarriage != null && ageAtMarriage < MarriageValidationEngine.DEFAULT_MINIMUM_SPOUSE_AGE) {
                return FieldValidationIssue(
                    fieldKey = FIELD_MARRIAGE_DATE,
                    stepIndex = 2,
                    severity = GuardSeverity.BLOCKING,
                    title = "Underage at Marriage Date",
                    badge = "Blocked",
                    message = "${person.firstName.ifBlank { "Member" }} would only be $ageAtMarriage years old on $cleanDate (minimum legal marriage age is ${MarriageValidationEngine.DEFAULT_MINIMUM_SPOUSE_AGE}).",
                    fixLabel = "Clear Marriage Date",
                    fixType = FixActionType.CLEAR_MARRIAGE_DATE
                )
            }
        }

        if (!person.isLiving && person.deathDate.isNotBlank()) {
            val cmpDeath = FamilyLinkValidator.compareDatesChronologically(cleanDate, person.deathDate)
            if (cmpDeath != null && cmpDeath > 0) {
                return FieldValidationIssue(
                    fieldKey = FIELD_MARRIAGE_DATE,
                    stepIndex = 2,
                    severity = GuardSeverity.BLOCKING,
                    title = "Marriage After Passing",
                    badge = "Blocked",
                    message = "Marriage date ($cleanDate) cannot occur after the date of passing (${person.deathDate}).",
                    fixLabel = "Clear Marriage Date",
                    fixType = FixActionType.CLEAR_MARRIAGE_DATE
                )
            }
        }

        if (spouse != null) {
            val spouseChrono = FamilyLinkValidator.validateMarriageDeathChronology(person, spouse, cleanDate)
            if (!spouseChrono.isValid) {
                val err = spouseChrono.errors.first()
                return FieldValidationIssue(
                    fieldKey = FIELD_MARRIAGE_DATE,
                    stepIndex = 2,
                    severity = GuardSeverity.BLOCKING,
                    title = err.title,
                    badge = "Blocked",
                    message = err.message,
                    fixLabel = "Clear Marriage Date",
                    fixType = FixActionType.CLEAR_MARRIAGE_DATE
                )
            }
            if (spouse.birthDate.isNotBlank()) {
                val cal = FamilyLinkValidator.parseDateToCalendar(cleanDate)
                val spouseAge = cal?.let { MarriageValidationEngine.calculateAgeOnEventDate(spouse.birthDate, it) }
                if (spouseAge != null && spouseAge < MarriageValidationEngine.DEFAULT_MINIMUM_SPOUSE_AGE) {
                    return FieldValidationIssue(
                        fieldKey = FIELD_MARRIAGE_DATE,
                        stepIndex = 2,
                        severity = GuardSeverity.BLOCKING,
                        title = "Spouse Underage at Marriage Date",
                        badge = "Blocked",
                        message = "${spouse.firstName} would only be $spouseAge years old on $cleanDate (minimum legal marriage age is ${MarriageValidationEngine.DEFAULT_MINIMUM_SPOUSE_AGE}).",
                        fixLabel = "Clear Marriage Date",
                        fixType = FixActionType.CLEAR_MARRIAGE_DATE
                    )
                }
            }
        }

        return null
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ACCOUNT & TREE SETUP LIVE VALIDATORS
    // ═══════════════════════════════════════════════════════════════════════

    fun validateEmailLive(
        email: String,
        enforceRequired: Boolean,
        checkDisposable: Boolean = false
    ): FieldValidationIssue? {
        val trimmed = email.trim()
        if (trimmed.isEmpty()) {
            return if (enforceRequired) {
                FieldValidationIssue(
                    fieldKey = "email",
                    stepIndex = 0,
                    severity = GuardSeverity.BLOCKING,
                    title = "Email Required",
                    badge = "Required",
                    message = "Please enter your email address."
                )
            } else null
        }

        val res = RegistrationValidator.validateEmail(trimmed)
        if (res is RegistrationValidator.FieldResult.Invalid) {
            val isDisposable = res.errorMessage.contains("Disposable", ignoreCase = true)
            if (isDisposable && !checkDisposable) return null
            return FieldValidationIssue(
                fieldKey = "email",
                stepIndex = 0,
                severity = GuardSeverity.BLOCKING,
                title = if (isDisposable) "Disposable Email Blocked" else "Invalid Email Format",
                badge = "Blocked",
                message = res.errorMessage
            )
        }
        return null
    }

    fun validateTreeNameLive(
        treeName: String,
        enforceRequired: Boolean
    ): FieldValidationIssue? {
        val trimmed = treeName.trim()
        if (trimmed.isEmpty()) {
            return if (enforceRequired) {
                FieldValidationIssue(
                    fieldKey = "treeName",
                    stepIndex = 0,
                    severity = GuardSeverity.BLOCKING,
                    title = "Family Tree Name Required",
                    badge = "Required",
                    message = "Enter a name for your family tree (for example, Santos Family)."
                )
            } else null
        }
        if (trimmed.length < 2) {
            return FieldValidationIssue(
                fieldKey = "treeName",
                stepIndex = 0,
                severity = GuardSeverity.BLOCKING,
                title = "Tree Name Too Short",
                badge = "Blocked",
                message = "Family tree name must be at least 2 characters long."
            )
        }
        return null
    }

    /**
     * Validates Founder Birthdate in CreateTreeActivity.
     * Note: When age < 18, CreateTreeActivity adapts founderRole to "Member" (Youth),
     * so 18+ restriction ONLY fires when founderRole is Patriarch or Matriarch.
     */
    fun validateFounderBirthdateLive(
        birthDate: String,
        founderRole: String = "Patriarch",
        enforceRequired: Boolean
    ): FieldValidationIssue? {
        val isFounderLineageRole = founderRole.equals("Patriarch", ignoreCase = true) ||
            founderRole.equals("Matriarch", ignoreCase = true)
        val trimmed = birthDate.trim()
        if (trimmed.isEmpty()) {
            return if (enforceRequired && isFounderLineageRole) {
                FieldValidationIssue(
                    fieldKey = "founderBirthDate",
                    stepIndex = 0,
                    severity = GuardSeverity.BLOCKING,
                    title = "Birthdate Required",
                    badge = "Required",
                    message = "Select your birthdate so KinTrace can verify 18+ eligibility for $founderRole."
                )
            } else null
        }
        if (FamilyLinkValidator.isDateInFuture(trimmed)) {
            return FieldValidationIssue(
                fieldKey = "founderBirthDate",
                stepIndex = 0,
                severity = GuardSeverity.BLOCKING,
                title = "Future Birthdate",
                badge = "Blocked",
                message = "Birthdate cannot be in the future."
            )
        }
        if (isFounderLineageRole) {
            val age = FamilyLinkValidator.calculateAgeYears(trimmed)
            if (age != null && age < 18) {
                return FieldValidationIssue(
                    fieldKey = "founderBirthDate",
                    stepIndex = 0,
                    severity = GuardSeverity.BLOCKING,
                    title = "Founder Age Below 18",
                    badge = "Restricted",
                    message = "A member must be at least 18 years old to hold the $founderRole title (current age: $age)."
                )
            }
        }
        return null
    }

    fun validateInviteCodeLive(
        code: String,
        enforceRequired: Boolean
    ): FieldValidationIssue? {
        val clean = code.trim().uppercase(Locale.ROOT)
        if (clean.isEmpty()) {
            return if (enforceRequired) {
                FieldValidationIssue(
                    fieldKey = "inviteCode",
                    stepIndex = 0,
                    severity = GuardSeverity.BLOCKING,
                    title = "Invite Code Required",
                    badge = "Required",
                    message = "Enter the 6-character invite code shared by your family tree owner."
                )
            } else null
        }
        if (clean.any { !it.isLetterOrDigit() }) {
            return FieldValidationIssue(
                fieldKey = "inviteCode",
                stepIndex = 0,
                severity = GuardSeverity.BLOCKING,
                title = "Letters & Numbers Only",
                badge = "Blocked",
                message = "Invite codes only contain letters and numbers (no spaces or symbols)."
            )
        }
        if (clean.length != 6) {
            return FieldValidationIssue(
                fieldKey = "inviteCode",
                stepIndex = 0,
                severity = GuardSeverity.BLOCKING,
                title = "Must Be 6 Characters",
                badge = "${clean.length}/6",
                message = if (clean.length < 6) {
                    "Keep typing — invite codes are exactly 6 characters (${6 - clean.length} more needed)."
                } else {
                    "Invite code is too long — use exactly 6 characters."
                }
            )
        }
        return null
    }

    private fun isBirthDateTriggeredError(title: String, message: String): Boolean {
        val t = title.lowercase(Locale.ROOT)
        val m = message.lowercase(Locale.ROOT)
        return "age" in t || "gap" in t || "12" in m || "younger" in m || "older" in m || "chronolog" in m
    }
}
