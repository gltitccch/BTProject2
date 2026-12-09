package com.example.btproject2.engine

import com.example.btproject2.models.Person

/**
 * ConflictScanner — Scans entire tree for inconsistencies and broken links,
 * producing warm, everyday "Friendly Question" guidance and dynamic multi-choice
 * resolution options for the Step-by-Step Family Helper.
 */
class ConflictScanner {

    enum class ResolutionActionType {
        UNLINK,
        SET_ADOPTIVE,
        CONFIRM_PEDIGREE_COLLAPSE,
        RECIPROCATE_MARRIAGE,
        SYNC_STATUS,
        CLEAR_MARRIAGE_DATE,
        BREAK_LOOP,
        EDIT_PROFILE,
        INSPECT_PATH
    }

    data class ResolutionOption(
        val id: String,
        val title: String,
        val tag: String,
        val tagType: String, // "safe", "legal", "edit"
        val description: String,
        val actionType: ResolutionActionType = ResolutionActionType.UNLINK,
        val targetField: String = "",
        val targetValue: String = ""
    )

    data class Conflict(
        val type: String,      // "broken_link", "non_reciprocal", "cycle", "age_conflict", "status_mismatch", "prohibited_coparents", "prohibited_spouse", "invalid_parent_child"
        val personId: String,
        val personName: String,
        val description: String,
        val severity: String,  // "error" or "warning"
        val field: String = "",
        val relatedPersonId: String = "",
        val questionHeadline: String = "“Can we check $personName’s family details?”",
        val simpleExplanation: String = description,
        val helperPrompt: String = "💡 What would you like to do for $personName?",
        val primaryActionLabel: String = "✨ Clean up this detail for now",
        val secondaryActionLabel: String = "✎ Open $personName’s page to edit",
        val canAutoFix: Boolean = false,
        val options: List<ResolutionOption> = emptyList()
    )

    fun scanAll(allPersons: List<Person>): List<Conflict> {
        val conflicts = mutableListOf<Conflict>()
        val personById = allPersons.associateBy { it.id.trim().lowercase() }
        fun findPerson(id: String?): Person? =
            id?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()?.let { personById[it] }

        val checkedCoParentPairs = mutableMapOf<String, FamilyLinkValidator.ValidationResult>()
        val checkedSpousePairs = mutableSetOf<String>()

        fun canMarkAsAdoptive(parent: Person, child: Person, role: String): Boolean {
            val adoptRole = if (role.equals("father", ignoreCase = true)) "adoptive father" else "adoptive mother"
            val strippedChild = if (role.equals("father", ignoreCase = true)) {
                child.copy(fatherId = null, fatherRelationshipType = "Biological")
            } else {
                child.copy(motherId = null, motherRelationshipType = "Biological")
            }
            return RelativeAdoptionRuleEngine.evaluateAdoption(
                primaryAdopter = parent,
                child = strippedChild,
                allPersons = allPersons,
                expectedRole = adoptRole,
                enforceJointSpouse = false,
                checkSlotOccupancy = false
            ).isAllowed
        }

        allPersons.forEach { person ->
            val first = person.firstName.trim().ifBlank { "this member" }
            val name = "${person.firstName} ${person.lastName}".trim().ifBlank { first }
            val pronounPossessive = when {
                person.gender.equals("Male", ignoreCase = true) -> "his"
                person.gender.equals("Female", ignoreCase = true) -> "her"
                else -> "their"
            }
            val pronounSubject = when {
                person.gender.equals("Male", ignoreCase = true) -> "he"
                person.gender.equals("Female", ignoreCase = true) -> "she"
                else -> "they"
            }

            // 1. Broken father link
            person.fatherId?.takeIf { it.isNotBlank() }?.let { fid ->
                if (findPerson(fid) == null) {
                    val q = "“Who is $first’s father?”"
                    val exp = "The father $first had before was deleted from the tree, so we aren’t sure who to show as $pronounPossessive dad right now."
                    val opts = listOf(
                        ResolutionOption(
                            id = "unlink_father",
                            title = "Leave Father Blank for Now",
                            tag = "Safe Fix",
                            tagType = "safe",
                            description = "Clears the broken father reference so the field is left open cleanly.",
                            actionType = ResolutionActionType.UNLINK,
                            targetField = "fatherId"
                        ),
                        ResolutionOption(
                            id = "pick_father",
                            title = "Pick Existing Member as Dad",
                            tag = "Connect Link",
                            tagType = "legal",
                            description = "Opens the member editor so you can select another clan member as dad.",
                            actionType = ResolutionActionType.EDIT_PROFILE
                        ),
                        ResolutionOption(
                            id = "add_father",
                            title = "Add New Profile as Father",
                            tag = "New Member",
                            tagType = "edit",
                            description = "Creates a brand new profile for $first's actual father.",
                            actionType = ResolutionActionType.EDIT_PROFILE
                        )
                    )
                    conflicts.add(
                        Conflict(
                            type = "broken_link",
                            personId = person.id,
                            personName = name,
                            description = "$q $exp",
                            severity = "error",
                            field = "fatherId",
                            relatedPersonId = fid,
                            questionHeadline = q,
                            simpleExplanation = exp,
                            helperPrompt = "💡 What would you like to do for $first?",
                            primaryActionLabel = "✨ Leave father blank for now (Clean up)",
                            secondaryActionLabel = "✎ Open $first’s page so I can pick $pronounPossessive dad",
                            canAutoFix = true,
                            options = opts
                        )
                    )
                }
            }

            // 2. Broken mother link
            person.motherId?.takeIf { it.isNotBlank() }?.let { mid ->
                if (findPerson(mid) == null) {
                    val q = "“Who is $first’s mother?”"
                    val exp = "The mother $first had before was deleted from the tree, so we aren’t sure who to show as $pronounPossessive mom right now."
                    val opts = listOf(
                        ResolutionOption(
                            id = "unlink_mother",
                            title = "Leave Mother Blank for Now",
                            tag = "Safe Fix",
                            tagType = "safe",
                            description = "Clears the broken mother reference so the field is left open cleanly.",
                            actionType = ResolutionActionType.UNLINK,
                            targetField = "motherId"
                        ),
                        ResolutionOption(
                            id = "pick_mother",
                            title = "Pick Existing Member as Mom",
                            tag = "Connect Link",
                            tagType = "legal",
                            description = "Opens the member editor so you can select another clan member as mom.",
                            actionType = ResolutionActionType.EDIT_PROFILE
                        ),
                        ResolutionOption(
                            id = "add_mother",
                            title = "Add New Profile as Mother",
                            tag = "New Member",
                            tagType = "edit",
                            description = "Creates a brand new profile for $first's actual mother.",
                            actionType = ResolutionActionType.EDIT_PROFILE
                        )
                    )
                    conflicts.add(
                        Conflict(
                            type = "broken_link",
                            personId = person.id,
                            personName = name,
                            description = "$q $exp",
                            severity = "error",
                            field = "motherId",
                            relatedPersonId = mid,
                            questionHeadline = q,
                            simpleExplanation = exp,
                            helperPrompt = "💡 What would you like to do for $first?",
                            primaryActionLabel = "✨ Leave mother blank for now (Clean up)",
                            secondaryActionLabel = "✎ Open $first’s page so I can pick $pronounPossessive mom",
                            canAutoFix = true,
                            options = opts
                        )
                    )
                }
            }

            // 3. Broken spouse link
            person.spouseId?.takeIf { it.isNotBlank() }?.let { sid ->
                if (findPerson(sid) == null) {
                    val q = "“Who is $first married to?”"
                    val exp = "The husband or wife $first had before was deleted from the tree, so we aren’t sure who $pronounSubject is married to."
                    val opts = listOf(
                        ResolutionOption(
                            id = "unlink_spouse",
                            title = "Clear Spouse & Set as Single",
                            tag = "Safe Fix",
                            tagType = "safe",
                            description = "Removes the missing spouse reference and sets marital status to Single.",
                            actionType = ResolutionActionType.UNLINK,
                            targetField = "spouseId"
                        ),
                        ResolutionOption(
                            id = "mark_widowed",
                            title = "Mark as Widowed",
                            tag = "Civil Status",
                            tagType = "legal",
                            description = "Records $first's civil status as Widowed if their spouse has passed away.",
                            actionType = ResolutionActionType.SYNC_STATUS,
                            targetField = "maritalStatus",
                            targetValue = "Widowed"
                        ),
                        ResolutionOption(
                            id = "pick_spouse",
                            title = "Pick Existing Member as Spouse",
                            tag = "Connect Link",
                            tagType = "edit",
                            description = "Opens the member editor to connect $first to an existing spouse profile.",
                            actionType = ResolutionActionType.EDIT_PROFILE
                        )
                    )
                    conflicts.add(
                        Conflict(
                            type = "broken_link",
                            personId = person.id,
                            personName = name,
                            description = "$q $exp",
                            severity = "error",
                            field = "spouseId",
                            relatedPersonId = sid,
                            questionHeadline = q,
                            simpleExplanation = exp,
                            helperPrompt = "💡 What would you like to do for $first?",
                            primaryActionLabel = "✨ Leave spouse blank for now (Clean up)",
                            secondaryActionLabel = "✎ Open $first’s page so I can pick $pronounPossessive spouse",
                            canAutoFix = true,
                            options = opts
                        )
                    )
                }
            }

            // 3b. Broken or self-referencing former spouse links
            person.formerSpouseIds.forEach { rawFormerId ->
                val cleanFormerId = rawFormerId.trim()
                if (cleanFormerId.isNotEmpty() && (FamilyLinkValidator.isSameId(cleanFormerId, person.id) || findPerson(cleanFormerId) == null)) {
                    val isSelf = FamilyLinkValidator.isSameId(cleanFormerId, person.id)
                    val q = "“Can we clean up $first’s prior marriage history?”"
                    val exp = if (isSelf) {
                        "$first is listed as their own former spouse."
                    } else {
                        "A former spouse on $first’s profile was removed from the tree."
                    }
                    conflicts.add(
                        Conflict(
                            type = "broken_link",
                            personId = person.id,
                            personName = name,
                            description = "$q $exp",
                            severity = "error",
                            field = "formerSpouseIds",
                            relatedPersonId = cleanFormerId,
                            questionHeadline = q,
                            simpleExplanation = exp,
                            helperPrompt = "💡 Would you like to remove this broken former spouse entry?",
                            primaryActionLabel = "✨ Remove broken former spouse entry",
                            secondaryActionLabel = "✎ Open $first’s page to review",
                            canAutoFix = true,
                            options = listOf(
                                ResolutionOption(
                                    id = "clear_broken_former_spouse",
                                    title = "Remove Missing Former Spouse Entry",
                                    tag = "Safe Clean",
                                    tagType = "safe",
                                    description = "Removes only the broken former spouse reference without changing any current marriage.",
                                    actionType = ResolutionActionType.UNLINK,
                                    targetField = "formerSpouseIds"
                                ),
                                ResolutionOption(
                                    id = "review_former_spouses",
                                    title = "Open Profile to Review",
                                    tag = "Edit Profile",
                                    tagType = "edit",
                                    description = "Opens $first's profile to inspect family history.",
                                    actionType = ResolutionActionType.EDIT_PROFILE
                                )
                            )
                        )
                    )
                }
            }

            // 4. Non-reciprocal spouse (satisfied if spouse lists person as active OR former spouse)
            person.spouseId?.takeIf { it.isNotBlank() }?.let { sid ->
                val spouse = findPerson(sid)
                if (spouse != null && !spouse.hasSpouseId(person.id)) {
                    val spFirst = spouse.firstName.ifBlank { "their spouse" }
                    val q = "“Are $first and $spFirst married to each other?”"
                    val exp = "$first has $spFirst listed as $pronounPossessive spouse, but $spFirst’s page doesn’t show $first as spouse yet."
                    val opts = listOf(
                        ResolutionOption(
                            id = "reciprocate_marriage",
                            title = "Connect Both as Married",
                            tag = "Reciprocate",
                            tagType = "legal",
                            description = "Updates ${spFirst}’s profile to show $first as spouse so both records match in real time.",
                            actionType = ResolutionActionType.RECIPROCATE_MARRIAGE,
                            targetField = "spouseId",
                            targetValue = spouse.id
                        ),
                        ResolutionOption(
                            id = "unlink_spouse",
                            title = "Unlink $spFirst (Keep Single)",
                            tag = "Safe Fix",
                            tagType = "safe",
                            description = "Removes $spFirst from $first's spouse slot so neither is linked as married.",
                            actionType = ResolutionActionType.UNLINK,
                            targetField = "spouseId"
                        ),
                        ResolutionOption(
                            id = "former_spouse",
                            title = "Move to Former Spouse List",
                            tag = "Former Spouse",
                            tagType = "edit",
                            description = "Opens profile editor to record this as a prior marriage (divorced/annulled).",
                            actionType = ResolutionActionType.EDIT_PROFILE
                        )
                    )
                    conflicts.add(
                        Conflict(
                            type = "non_reciprocal",
                            personId = person.id,
                            personName = name,
                            description = "$q $exp",
                            severity = "warning",
                            field = "spouseId",
                            relatedPersonId = spouse.id,
                            questionHeadline = q,
                            simpleExplanation = exp,
                            helperPrompt = "💡 Would you like to connect both of them as married?",
                            primaryActionLabel = "✨ Yes, connect $first and $spFirst as married",
                            secondaryActionLabel = "✎ Open $first’s page to review",
                            canAutoFix = true,
                            options = opts
                        )
                    )
                }
            }

            // 5. Self-reference
            if (!person.fatherId.isNullOrBlank() && person.fatherId == person.id) {
                val q = "“Who is $first’s father?”"
                val exp = "$first was accidentally selected as $pronounPossessive own father."
                val opts = listOf(
                    ResolutionOption(
                        id = "clear_self_father",
                        title = "Clear Self-Reference Link",
                        tag = "Safe Clean",
                        tagType = "safe",
                        description = "Clears the father field so $first is no longer their own dad.",
                        actionType = ResolutionActionType.UNLINK,
                        targetField = "fatherId"
                    ),
                    ResolutionOption(
                        id = "pick_real_father",
                        title = "Pick Real Father from Tree",
                        tag = "Connect Link",
                        tagType = "legal",
                        description = "Opens member editor to choose another person from the clan tree.",
                        actionType = ResolutionActionType.EDIT_PROFILE
                    ),
                    ResolutionOption(
                        id = "edit_father_profile",
                        title = "Open Member Page to Review",
                        tag = "Edit Profile",
                        tagType = "edit",
                        description = "Review all details, generation rank, and branch lineage for $first.",
                        actionType = ResolutionActionType.EDIT_PROFILE
                    )
                )
                conflicts.add(
                    Conflict(
                        type = "cycle",
                        personId = person.id,
                        personName = name,
                        description = "$q $exp",
                        severity = "error",
                        field = "fatherId",
                        questionHeadline = q,
                        simpleExplanation = exp,
                        helperPrompt = "💡 Let’s clear this mix-up for $first:",
                        primaryActionLabel = "✨ Clear father spot for now",
                        secondaryActionLabel = "✎ Open $first’s page to pick $pronounPossessive dad",
                        canAutoFix = true,
                        options = opts
                    )
                )
            }
            if (!person.motherId.isNullOrBlank() && person.motherId == person.id) {
                val q = "“Who is $first’s mother?”"
                val exp = "$first was accidentally selected as $pronounPossessive own mother."
                val opts = listOf(
                    ResolutionOption(
                        id = "clear_self_mother",
                        title = "Clear Self-Reference Link",
                        tag = "Safe Clean",
                        tagType = "safe",
                        description = "Clears the mother field so $first is no longer their own mom.",
                        actionType = ResolutionActionType.UNLINK,
                        targetField = "motherId"
                    ),
                    ResolutionOption(
                        id = "pick_real_mother",
                        title = "Pick Real Mother from Tree",
                        tag = "Connect Link",
                        tagType = "legal",
                        description = "Opens member editor to choose another person from the clan tree.",
                        actionType = ResolutionActionType.EDIT_PROFILE
                    ),
                    ResolutionOption(
                        id = "edit_mother_profile",
                        title = "Open Member Page to Review",
                        tag = "Edit Profile",
                        tagType = "edit",
                        description = "Review all details, generation rank, and branch lineage for $first.",
                        actionType = ResolutionActionType.EDIT_PROFILE
                    )
                )
                conflicts.add(
                    Conflict(
                        type = "cycle",
                        personId = person.id,
                        personName = name,
                        description = "$q $exp",
                        severity = "error",
                        field = "motherId",
                        questionHeadline = q,
                        simpleExplanation = exp,
                        helperPrompt = "💡 Let’s clear this mix-up for $first:",
                        primaryActionLabel = "✨ Clear mother spot for now",
                        secondaryActionLabel = "✎ Open $first’s page to pick $pronounPossessive mom",
                        canAutoFix = true,
                        options = opts
                    )
                )
            }
            if (!person.spouseId.isNullOrBlank() && person.spouseId == person.id) {
                val q = "“Who is $first married to?”"
                val exp = "$first was accidentally selected as $pronounPossessive own spouse."
                val opts = listOf(
                    ResolutionOption(
                        id = "clear_self_spouse",
                        title = "Clear Self-Reference Link",
                        tag = "Safe Clean",
                        tagType = "safe",
                        description = "Clears the spouse field so $first is no longer their own spouse.",
                        actionType = ResolutionActionType.UNLINK,
                        targetField = "spouseId"
                    ),
                    ResolutionOption(
                        id = "pick_real_spouse",
                        title = "Pick Real Spouse from Tree",
                        tag = "Connect Link",
                        tagType = "legal",
                        description = "Opens member editor to choose another person from the clan tree.",
                        actionType = ResolutionActionType.EDIT_PROFILE
                    ),
                    ResolutionOption(
                        id = "edit_spouse_profile",
                        title = "Open Member Page to Review",
                        tag = "Edit Profile",
                        tagType = "edit",
                        description = "Review all details, generation rank, and branch lineage for $first.",
                        actionType = ResolutionActionType.EDIT_PROFILE
                    )
                )
                conflicts.add(
                    Conflict(
                        type = "cycle",
                        personId = person.id,
                        personName = name,
                        description = "$q $exp",
                        severity = "error",
                        field = "spouseId",
                        questionHeadline = q,
                        simpleExplanation = exp,
                        helperPrompt = "💡 Let’s clear this mix-up for $first:",
                        primaryActionLabel = "✨ Clear spouse spot for now",
                        secondaryActionLabel = "✎ Open $first’s page to pick $pronounPossessive spouse",
                        canAutoFix = true,
                        options = opts
                    )
                )
            }

            // 6. Same father and mother
            if (!person.fatherId.isNullOrBlank() && person.fatherId == person.motherId) {
                val q = "“Who are $first’s parents?”"
                val exp = "The same person was accidentally selected as both $first’s father and mother."
                val opts = listOf(
                    ResolutionOption(
                        id = "keep_father_only",
                        title = "Keep as Father Only",
                        tag = "Safe Fix",
                        tagType = "safe",
                        description = "Preserves this person as father and clears the duplicate mother slot.",
                        actionType = ResolutionActionType.UNLINK,
                        targetField = "motherId"
                    ),
                    ResolutionOption(
                        id = "keep_mother_only",
                        title = "Keep as Mother Only",
                        tag = "Safe Fix",
                        tagType = "safe",
                        description = "Preserves this person as mother and clears the duplicate father slot.",
                        actionType = ResolutionActionType.UNLINK,
                        targetField = "fatherId"
                    ),
                    ResolutionOption(
                        id = "pick_other_parent",
                        title = "Pick Other Parent from Tree",
                        tag = "Edit Profile",
                        tagType = "edit",
                        description = "Opens the member editor to assign the correct second parent.",
                        actionType = ResolutionActionType.EDIT_PROFILE
                    )
                )
                conflicts.add(
                    Conflict(
                        type = "cycle",
                        personId = person.id,
                        personName = name,
                        description = "$q $exp",
                        severity = "error",
                        field = "motherId",
                        questionHeadline = q,
                        simpleExplanation = exp,
                        helperPrompt = "💡 Let’s clear the duplicate parent spot:",
                        primaryActionLabel = "✨ Clear duplicate mother spot",
                        secondaryActionLabel = "✎ Open $first’s page to choose parents",
                        canAutoFix = true,
                        options = opts
                    )
                )
            }

            // 6b. Cross-slot duplicate & broken adoptive parent references (Guardrail 2)
            person.adoptiveFatherId?.takeIf { it.isNotBlank() }?.let { afId ->
                if (FamilyLinkValidator.isSameId(afId, person.id) || findPerson(afId) == null) {
                    val isSelf = FamilyLinkValidator.isSameId(afId, person.id)
                    conflicts.add(
                        Conflict(
                            type = if (isSelf) "cycle" else "broken_link",
                            personId = person.id,
                            personName = name,
                            description = if (isSelf) "$first was linked as $pronounPossessive own adoptive father." else "An adoptive father on $first’s profile was removed from the tree.",
                            severity = "error",
                            field = "adoptiveFatherId",
                            relatedPersonId = afId,
                            questionHeadline = "“Can we clean up $first’s adoptive father link?”",
                            simpleExplanation = "This clears the invalid adoptive father link while keeping biological parents intact.",
                            canAutoFix = true,
                            options = listOf(
                                ResolutionOption(
                                    id = "clear_adoptive_father",
                                    title = "Clear Adoptive Father Link",
                                    tag = "Safe Fix",
                                    tagType = "safe",
                                    description = "Removes only the invalid adoptive father link without changing birth parents.",
                                    actionType = ResolutionActionType.UNLINK,
                                    targetField = "adoptiveFatherId"
                                )
                            )
                        )
                    )
                }
            }
            person.adoptiveMotherId?.takeIf { it.isNotBlank() }?.let { amId ->
                if (FamilyLinkValidator.isSameId(amId, person.id) || findPerson(amId) == null) {
                    val isSelf = FamilyLinkValidator.isSameId(amId, person.id)
                    conflicts.add(
                        Conflict(
                            type = if (isSelf) "cycle" else "broken_link",
                            personId = person.id,
                            personName = name,
                            description = if (isSelf) "$first was linked as $pronounPossessive own adoptive mother." else "An adoptive mother on $first’s profile was removed from the tree.",
                            severity = "error",
                            field = "adoptiveMotherId",
                            relatedPersonId = amId,
                            questionHeadline = "“Can we clean up $first’s adoptive mother link?”",
                            simpleExplanation = "This clears the invalid adoptive mother link while keeping biological parents intact.",
                            canAutoFix = true,
                            options = listOf(
                                ResolutionOption(
                                    id = "clear_adoptive_mother",
                                    title = "Clear Adoptive Mother Link",
                                    tag = "Safe Fix",
                                    tagType = "safe",
                                    description = "Removes only the invalid adoptive mother link without changing birth parents.",
                                    actionType = ResolutionActionType.UNLINK,
                                    targetField = "adoptiveMotherId"
                                )
                            )
                        )
                    )
                }
            }
            if (!person.adoptiveFatherId.isNullOrBlank()) {
                val afObj = findPerson(person.adoptiveFatherId)
                if (afObj != null) {
                    val afCheck = FamilyLinkValidator.validateAdoptiveParentSlot(afObj, person, "adoptive father", allPersons)
                    if (!afCheck.isValid) {
                        val msg = afCheck.errors.firstOrNull()?.message ?: "Invalid adoptive father timeline or slot."
                        conflicts.add(
                            Conflict(
                                type = "invalid_parent_child",
                                personId = person.id,
                                personName = name,
                                description = msg,
                                severity = "error",
                                field = "adoptiveFatherId",
                                relatedPersonId = afObj.id,
                                questionHeadline = "“Can we check $first’s adoptive father ${afObj.firstName}?”",
                                simpleExplanation = msg,
                                canAutoFix = true,
                                options = listOf(
                                    ResolutionOption(
                                        id = "unlink_adoptive_father",
                                        title = "Unlink Adoptive Father",
                                        tag = "Safe Fix",
                                        tagType = "safe",
                                        description = "Removes the adoptive father link while keeping biological lineage untouched.",
                                        actionType = ResolutionActionType.UNLINK,
                                        targetField = "adoptiveFatherId"
                                    )
                                )
                            )
                        )
                    }
                }
            }
            if (!person.adoptiveMotherId.isNullOrBlank()) {
                val amObj = findPerson(person.adoptiveMotherId)
                if (amObj != null) {
                    val amCheck = FamilyLinkValidator.validateAdoptiveParentSlot(amObj, person, "adoptive mother", allPersons)
                    if (!amCheck.isValid) {
                        val msg = amCheck.errors.firstOrNull()?.message ?: "Invalid adoptive mother timeline or slot."
                        conflicts.add(
                            Conflict(
                                type = "invalid_parent_child",
                                personId = person.id,
                                personName = name,
                                description = msg,
                                severity = "error",
                                field = "adoptiveMotherId",
                                relatedPersonId = amObj.id,
                                questionHeadline = "“Can we check $first’s adoptive mother ${amObj.firstName}?”",
                                simpleExplanation = msg,
                                canAutoFix = true,
                                options = listOf(
                                    ResolutionOption(
                                        id = "unlink_adoptive_mother",
                                        title = "Unlink Adoptive Mother",
                                        tag = "Safe Fix",
                                        tagType = "safe",
                                        description = "Removes the adoptive mother link while keeping biological lineage untouched.",
                                        actionType = ResolutionActionType.UNLINK,
                                        targetField = "adoptiveMotherId"
                                    )
                                )
                            )
                        )
                    }
                }
            }

            // 7. Parent younger than child (chronologically impossible — adoption never makes a parent younger than a child)
            person.fatherId?.takeIf { it.isNotBlank() }?.let { fid ->
                val father = findPerson(fid)
                if (father != null && father.birthDate.isNotEmpty() && person.birthDate.isNotEmpty()) {
                    val gap = yearsBetween(father.birthDate, person.birthDate)
                    if (gap < 0) {
                        val q = "“Can we check $first’s birth year?”"
                        val exp = "Right now $first’s birth year is earlier than $pronounPossessive dad ${father.firstName}’s birth year."
                        val opts = listOf(
                            ResolutionOption(
                                id = "fix_birth_year",
                                title = "Fix Birth Year Typo",
                                tag = "Edit Profile",
                                tagType = "edit",
                                description = "Opens the date editor to correct the mistyped birth years.",
                                actionType = ResolutionActionType.EDIT_PROFILE
                            ),
                            ResolutionOption(
                                id = "unlink_father",
                                title = "Unlink Father Link",
                                tag = "Safe Fix",
                                tagType = "safe",
                                description = "Removes the father link so the tree structure remains valid.",
                                actionType = ResolutionActionType.UNLINK,
                                targetField = "fatherId"
                            )
                        )
                        conflicts.add(
                            Conflict(
                                type = "age_conflict",
                                personId = person.id,
                                personName = name,
                                description = "$q $exp",
                                severity = "error",
                                field = "birthDate",
                                relatedPersonId = father.id,
                                questionHeadline = q,
                                simpleExplanation = exp,
                                helperPrompt = "💡 Would you like to check $first’s birth date?",
                                primaryActionLabel = "✎ Open $first’s page to fix birth year",
                                secondaryActionLabel = "✨ Unlink father ${father.firstName} instead",
                                canAutoFix = false,
                                options = opts
                            )
                        )
                    }
                }
            }
            person.motherId?.takeIf { it.isNotBlank() }?.let { mid ->
                val mother = findPerson(mid)
                if (mother != null && mother.birthDate.isNotEmpty() && person.birthDate.isNotEmpty()) {
                    val gap = yearsBetween(mother.birthDate, person.birthDate)
                    if (gap < 0) {
                        val q = "“Can we check $first’s birth year?”"
                        val exp = "Right now $first’s birth year is earlier than $pronounPossessive mom ${mother.firstName}’s birth year."
                        val opts = listOf(
                            ResolutionOption(
                                id = "fix_birth_year",
                                title = "Fix Birth Year Typo",
                                tag = "Edit Profile",
                                tagType = "edit",
                                description = "Opens the date editor to correct the mistyped birth years.",
                                actionType = ResolutionActionType.EDIT_PROFILE
                            ),
                            ResolutionOption(
                                id = "unlink_mother",
                                title = "Unlink Mother Link",
                                tag = "Safe Fix",
                                tagType = "safe",
                                description = "Removes the mother link so the tree structure remains valid.",
                                actionType = ResolutionActionType.UNLINK,
                                targetField = "motherId"
                            )
                        )
                        conflicts.add(
                            Conflict(
                                type = "age_conflict",
                                personId = person.id,
                                personName = name,
                                description = "$q $exp",
                                severity = "error",
                                field = "birthDate",
                                relatedPersonId = mother.id,
                                questionHeadline = q,
                                simpleExplanation = exp,
                                helperPrompt = "💡 Would you like to check $first’s birth date?",
                                primaryActionLabel = "✎ Open $first’s page to fix birth year",
                                secondaryActionLabel = "✨ Unlink mother ${mother.firstName} instead",
                                canAutoFix = false,
                                options = opts
                            )
                        )
                    }
                }
            }

            // 7b. Multi-generation ancestor younger than or too close in age to descendant (even if middle parent has no birth date)
            val personYear = FamilyLinkValidator.extractYear(person.birthDate)
            if (personYear != null) {
                val parents = listOfNotNull(
                    person.fatherId?.let { findPerson(it) to ("fatherId" to person.fatherRelationshipType) },
                    person.motherId?.let { findPerson(it) to ("motherId" to person.motherRelationshipType) }
                )
                for ((midParent, fieldAndRel) in parents) {
                    if (midParent == null) continue
                    val (parentField, midRel) = fieldAndRel
                    if (midRel.equals("Step", ignoreCase = true)) continue
                    val midAdoptive = midRel.equals("Adoptive", ignoreCase = true)

                    val grandparents = listOfNotNull(
                        midParent.fatherId?.let { findPerson(it) to midParent.fatherRelationshipType },
                        midParent.motherId?.let { findPerson(it) to midParent.motherRelationshipType }
                    )
                    for ((gp, gpRel) in grandparents) {
                        if (gp == null || gpRel.equals("Step", ignoreCase = true)) continue
                        val gpYear = FamilyLinkValidator.extractYear(gp.birthDate) ?: continue
                        val gap = personYear - gpYear
                        val anyAdoptive = midAdoptive || gpRel.equals("Adoptive", ignoreCase = true)
                        if (gap <= 0 || (!anyAdoptive && gap < 24)) {
                            val gpRole = if (gp.gender.equals("Female", ignoreCase = true)) "grandmother" else if (gp.gender.equals("Male", ignoreCase = true)) "grandfather" else "grandparent"
                            val q = "“Can we check $first and ${gp.firstName}’s birth years?”"
                            val exp = if (gap <= 0) {
                                "Right now $first (born $personYear) is listed as the grandchild of ${gp.firstName} (born $gpYear), which makes the $gpRole younger than $first."
                            } else {
                                "Right now $first (born $personYear) and $gpRole ${gp.firstName} (born $gpYear) are only $gap year(s) apart across 2 generations (minimum 24 years expected)."
                            }
                            val opts = listOf(
                                ResolutionOption(
                                    id = "fix_grandparent_birth_year",
                                    title = "Fix Birth Year Typo",
                                    tag = "Edit Profile",
                                    tagType = "edit",
                                    description = "Opens the profile editor to correct $first or ${gp.firstName}'s birth year.",
                                    actionType = ResolutionActionType.EDIT_PROFILE
                                ),
                                ResolutionOption(
                                    id = "unlink_parent_bridge",
                                    title = "Unlink ${midParent.firstName} as Parent",
                                    tag = "Safe Fix",
                                    tagType = "safe",
                                    description = "Disconnects the parent link causing the impossible grandparent age gap.",
                                    actionType = ResolutionActionType.UNLINK,
                                    targetField = parentField
                                )
                            )
                            conflicts.add(
                                Conflict(
                                    type = "age_conflict",
                                    personId = person.id,
                                    personName = name,
                                    description = "$q $exp",
                                    severity = "error",
                                    field = "birthDate",
                                    relatedPersonId = gp.id,
                                    questionHeadline = q,
                                    simpleExplanation = exp,
                                    helperPrompt = "💡 Would you like to check $first or ${gp.firstName}’s birth date?",
                                    primaryActionLabel = "✎ Open $first’s page to fix birth year",
                                    secondaryActionLabel = "✨ Unlink ${midParent.firstName} instead",
                                    canAutoFix = false,
                                    options = opts
                                )
                            )
                        }
                    }
                }
            }

            // 8. Status mismatch
            if (person.maritalStatus == "Married" && person.spouseId.isNullOrBlank()) {
                val q = "“Who is $first married to?”"
                val exp = "It says $first is Married, but $pronounPossessive wife or husband hasn’t been picked yet."
                val opts = listOf(
                    ResolutionOption(
                        id = "set_single",
                        title = "Update Status to Single",
                        tag = "Safe Fix",
                        tagType = "safe",
                        description = "Changes civil status to Single so it matches having no active spouse.",
                        actionType = ResolutionActionType.SYNC_STATUS,
                        targetField = "maritalStatus",
                        targetValue = "Single"
                    ),
                    ResolutionOption(
                        id = "pick_spouse",
                        title = "Pick Spouse from Tree",
                        tag = "Connect Link",
                        tagType = "legal",
                        description = "Select their husband or wife from the clan tree.",
                        actionType = ResolutionActionType.EDIT_PROFILE
                    ),
                    ResolutionOption(
                        id = "set_widowed",
                        title = "Mark as Widowed",
                        tag = "Civil Status",
                        tagType = "edit",
                        description = "If their spouse passed away, record civil status as Widowed.",
                        actionType = ResolutionActionType.SYNC_STATUS,
                        targetField = "maritalStatus",
                        targetValue = "Widowed"
                    )
                )
                conflicts.add(
                    Conflict(
                        type = "status_mismatch",
                        personId = person.id,
                        personName = name,
                        description = "$q $exp",
                        severity = "warning",
                        field = "maritalStatus",
                        questionHeadline = q,
                        simpleExplanation = exp,
                        helperPrompt = "💡 How would you like to answer this?",
                        primaryActionLabel = "✨ Change $first to Single for now",
                        secondaryActionLabel = "✎ Open $first’s page so I can pick $pronounPossessive spouse",
                        canAutoFix = true,
                        options = opts
                    )
                )
            }
            if (person.maritalStatus == "Single" && !person.spouseId.isNullOrBlank()) {
                val spouse = findPerson(person.spouseId)
                val spName = spouse?.firstName ?: "a spouse"
                val q = "“Is $first currently married to $spName?”"
                val exp = "$first has $spName picked as spouse, but $pronounPossessive civil status still says Single."
                val opts = listOf(
                    ResolutionOption(
                        id = "set_married",
                        title = "Update Status to Married",
                        tag = "Safe Fix",
                        tagType = "legal",
                        description = "Syncs civil status with the active spouse link so both show as Married.",
                        actionType = ResolutionActionType.SYNC_STATUS,
                        targetField = "maritalStatus",
                        targetValue = "Married"
                    ),
                    ResolutionOption(
                        id = "unlink_spouse",
                        title = "Unlink Spouse (Remain Single)",
                        tag = "Separate",
                        tagType = "safe",
                        description = "Removes the spouse connection and keeps civil status as Single.",
                        actionType = ResolutionActionType.UNLINK,
                        targetField = "spouseId"
                    )
                )
                conflicts.add(
                    Conflict(
                        type = "status_mismatch",
                        personId = person.id,
                        personName = name,
                        description = "$q $exp",
                        severity = "warning",
                        field = "maritalStatus",
                        relatedPersonId = person.spouseId.orEmpty(),
                        questionHeadline = q,
                        simpleExplanation = exp,
                        helperPrompt = "How would you like to update $first?",
                        primaryActionLabel = "Update $first’s status to Married",
                        secondaryActionLabel = "Open $first’s page to edit",
                        canAutoFix = true,
                        options = opts
                    )
                )
            }

            // 9. Incestuous / Prohibited Co-Parents validation
            if (!person.fatherId.isNullOrEmpty() && !person.motherId.isNullOrEmpty() && !person.isVerifiedConsanguineousBirth) {
                val father = findPerson(person.fatherId)
                val mother = findPerson(person.motherId)
                val fatherBio = person.fatherRelationshipType.isBlank() || person.fatherRelationshipType.equals("Biological", ignoreCase = true)
                val motherBio = person.motherRelationshipType.isBlank() || person.motherRelationshipType.equals("Biological", ignoreCase = true)
                if (father != null && mother != null && fatherBio && motherBio) {
                    val pairKey = "${father.id.trim().lowercase()}|${mother.id.trim().lowercase()}"
                    val coParentCheck = checkedCoParentPairs.getOrPut(pairKey) {
                        FamilyLinkValidator.validateCoParents(father, mother, allPersons)
                    }
                    if (!coParentCheck.isValid) {
                        val firstErr = coParentCheck.errors.firstOrNull()
                        val q = "“Are ${father.firstName} and ${mother.firstName} the right parents for $first?”"
                        val exp = firstErr?.message
                            ?.lineSequence()
                            ?.map { it.trim() }
                            ?.firstOrNull { it.isNotBlank() }
                            ?: "${father.firstName} and ${mother.firstName} cannot be registered together as co-parents under family tree rules."
                        val isOverrideEligible = FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coParentCheck)
                        val relSummary = if (isOverrideEligible) {
                            FamilyLinkValidator.resolveConsanguineousRelationshipSummary(
                                father = father,
                                mother = mother,
                                allPersons = allPersons,
                                fallbackTitle = firstErr?.title.orEmpty()
                            )
                        } else ""
                        val isBloodRel = isOverrideEligible && FamilyLinkValidator.areCoParentsBloodRelated(father, mother, allPersons)
                        val tagLabel = if (isBloodRel) "Pedigree Collapse" else "Legally Unacceptable"
                        val opts = buildList {
                            if (isOverrideEligible) {
                                add(
                                    ResolutionOption(
                                        id = "confirm_pedigree_collapse",
                                        title = "Confirm Real Child ($tagLabel · Red Lines)",
                                        tag = tagLabel,
                                        tagType = "warning",
                                        description = "Keeps both real biological parents without marriage and tags $first as Legally Unacceptable ($tagLabel) with double solid red lines.",
                                        actionType = ResolutionActionType.CONFIRM_PEDIGREE_COLLAPSE,
                                        targetField = "isVerifiedConsanguineousBirth",
                                        targetValue = "Legally unacceptable biological union confirmed without marriage ($relSummary)"
                                    )
                                )
                            }
                            add(
                                ResolutionOption(
                                    id = "unlink_coparent",
                                    title = "Unlink ${mother.firstName} as Mother",
                                    tag = "Enforce Law",
                                    tagType = "safe",
                                    description = "Clears one parent link if one of the parents was selected by mistake.",
                                    actionType = ResolutionActionType.UNLINK,
                                    targetField = "motherId"
                                )
                            )
                            add(
                                ResolutionOption(
                                    id = "review_coparents",
                                    title = "Open Profile to Review",
                                    tag = "Inspect",
                                    tagType = "edit",
                                    description = "Opens $first's profile to inspect or fix parent connections.",
                                    actionType = ResolutionActionType.EDIT_PROFILE
                                )
                            )
                        }
                        conflicts.add(
                            Conflict(
                                type = "prohibited_coparents",
                                personId = person.id,
                                personName = name,
                                description = "$q $exp",
                                severity = "error",
                                field = "motherId",
                                relatedPersonId = mother.id,
                                questionHeadline = q,
                                simpleExplanation = exp,
                                helperPrompt = "How would you like to fix $first’s parents?",
                                primaryActionLabel = "Unlink ${mother.firstName} for now",
                                secondaryActionLabel = "Open $first’s page to choose parents",
                                canAutoFix = true,
                                options = opts
                            )
                        )
                    }
                }
            }

            // 10. Prohibited Spouse validation (deduplicated per couple pair across active, former & recorded marriages)
            val spouseIdsToAudit = (person.allSpouseIds() + person.marriageRecords.map { it.spouseId })
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
            spouseIdsToAudit.forEach { sid ->
                val spouse = findPerson(sid)
                if (spouse != null) {
                    val coupleKey = listOf(person.id.trim().lowercase(), spouse.id.trim().lowercase()).sorted().joinToString("|")
                    if (checkedSpousePairs.add(coupleKey)) {
                        val sCheck = FamilyLinkValidator.validateSpouse(person, spouse, allPersons)
                        if (!sCheck.isValid) {
                            val firstErr = sCheck.errors.firstOrNull()
                            val ageA = MarriageValidationEngine.calculateAge(person)
                            val ageB = MarriageValidationEngine.calculateAge(spouse)
                            val bothCurrentlyAdults =
                                (ageA == null || ageA >= MarriageValidationEngine.DEFAULT_MINIMUM_SPOUSE_AGE) &&
                                    (ageB == null || ageB >= MarriageValidationEngine.DEFAULT_MINIMUM_SPOUSE_AGE)
                            val dateClearedPerson = person.copy(
                                marriageDate = "",
                                marriageRecords = person.marriageRecords.map { rec ->
                                    if (FamilyLinkValidator.isSameId(rec.spouseId, spouse.id)) rec.copy(startDate = "") else rec
                                }
                            )
                            val dateClearedSpouse = spouse.copy(
                                marriageDate = "",
                                marriageRecords = spouse.marriageRecords.map { rec ->
                                    if (FamilyLinkValidator.isSameId(rec.spouseId, person.id)) rec.copy(startDate = "") else rec
                                }
                            )
                            val validWithoutWeddingDate = bothCurrentlyAdults && FamilyLinkValidator.validateSpouse(
                                personA = dateClearedPerson,
                                spouse = dateClearedSpouse,
                                allPersons = allPersons.map { member ->
                                    when {
                                        FamilyLinkValidator.isSameId(member.id, person.id) -> dateClearedPerson
                                        FamilyLinkValidator.isSameId(member.id, spouse.id) -> dateClearedSpouse
                                        else -> member
                                    }
                                },
                                marriageDate = ""
                            ).isValid

                            if (validWithoutWeddingDate) {
                                // Date-only wedding/birth typo on two adult spouses: NEVER auto-unlink them!
                                val q = "“Can we check $first and ${spouse.firstName}’s wedding date?”"
                                val exp = firstErr?.message
                                    ?.lineSequence()
                                    ?.map { it.trim() }
                                    ?.firstOrNull { it.isNotBlank() }
                                    ?: "The recorded wedding date for $first and ${spouse.firstName} conflicts with their birth or passing dates."
                                val dateOpts = listOf(
                                    ResolutionOption(
                                        id = "edit_wedding_date",
                                        title = "Edit Wedding or Birth Date",
                                        tag = "Edit Date",
                                        tagType = "edit",
                                        description = "Opens $first’s profile so you can correct the wedding date or birth date without unlinking their marriage.",
                                        actionType = ResolutionActionType.EDIT_PROFILE,
                                        targetField = "marriageDate"
                                    ),
                                    ResolutionOption(
                                        id = "clear_wedding_date_keep_married",
                                        title = "Clear Wedding Date (Keep Married)",
                                        tag = "Keep Married",
                                        tagType = "legal",
                                        description = "Clears only the conflicting wedding date while keeping $first and ${spouse.firstName} connected as husband and wife.",
                                        actionType = ResolutionActionType.CLEAR_MARRIAGE_DATE,
                                        targetField = "marriageDate"
                                    ),
                                    ResolutionOption(
                                        id = "unlink_prohibited_spouse",
                                        title = "Unlink Spouse Instead",
                                        tag = "Unlink",
                                        tagType = "safe",
                                        description = "Removes the spouse link only if $first and ${spouse.firstName} were never married.",
                                        actionType = ResolutionActionType.UNLINK,
                                        targetField = "spouseId"
                                    )
                                )
                                conflicts.add(
                                    Conflict(
                                        type = "marriage_date_conflict",
                                        personId = person.id,
                                        personName = name,
                                        description = "$q $exp",
                                        severity = "warning",
                                        field = "marriageDate",
                                        relatedPersonId = spouse.id,
                                        questionHeadline = q,
                                        simpleExplanation = exp,
                                        helperPrompt = "How would you like to fix $first and ${spouse.firstName}’s wedding date?",
                                        primaryActionLabel = "✎ Edit wedding or birth date",
                                        secondaryActionLabel = "✨ Clear wedding date (keep married)",
                                        canAutoFix = false,
                                        options = dateOpts
                                    )
                                )
                            } else {
                                val q = "“Can we double-check $first and ${spouse.firstName}’s marriage?”"
                                val exp = firstErr?.message
                                    ?.lineSequence()
                                    ?.map { it.trim() }
                                    ?.firstOrNull { it.isNotBlank() }
                                    ?: "$first and ${spouse.firstName} cannot be connected as spouses under Philippine family law."
                                val legalDetail = firstErr?.legalArticle?.takeIf { it.isNotBlank() }
                                    ?: "Philippine Family Code (Art. 26(1), Art. 37/38 — void even if celebrated abroad)"
                                val opts = listOf(
                                    ResolutionOption(
                                        id = "unlink_prohibited_spouse",
                                        title = "Remove Prohibited Marriage Link",
                                        tag = "Enforce Law",
                                        tagType = "safe",
                                        description = "Clears this spouse link to comply with $legalDetail.",
                                        actionType = ResolutionActionType.UNLINK,
                                        targetField = "spouseId"
                                    ),
                                    ResolutionOption(
                                        id = "review_marriage_path",
                                        title = "Inspect Bloodline Path",
                                        tag = "Inspect",
                                        tagType = "edit",
                                        description = "Opens the Bloodline Tracer map to inspect how they are connected.",
                                        actionType = ResolutionActionType.INSPECT_PATH
                                    )
                                )
                                conflicts.add(
                                    Conflict(
                                        type = "prohibited_spouse",
                                        personId = person.id,
                                        personName = name,
                                        description = "$q $exp",
                                        severity = "error",
                                        field = "spouseId",
                                        relatedPersonId = spouse.id,
                                        questionHeadline = q,
                                        simpleExplanation = exp,
                                        helperPrompt = "How would you like to fix this?",
                                        primaryActionLabel = "Unlink spouse ${spouse.firstName} for now",
                                        secondaryActionLabel = "Open $first’s page to review",
                                        canAutoFix = true,
                                        options = opts
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // 11. Parent-Child validity check (only if not already flagged for parent-child / broken link)
            person.fatherId?.takeIf { it.isNotBlank() }?.let { fid ->
                val alreadyFlaggedFather = conflicts.any {
                    it.personId == person.id && it.field == "fatherId" &&
                        (it.type == "broken_link" || it.type == "cycle" || it.type == "invalid_parent_child")
                }
                val father = findPerson(fid)
                if (!alreadyFlaggedFather && father != null) {
                    val fCheck = FamilyLinkValidator.validateParentChild(
                        parent = father,
                        child = person,
                        role = "father",
                        allPersons = allPersons,
                        checkCoParents = false
                    )
                    if (!fCheck.isValid) {
                        val q = "“Is ${father.firstName} really $first’s father?”"
                        val exp = fCheck.errors.firstOrNull()?.message
                            ?: "${father.firstName}’s birth dates or family connection don’t match being $first’s dad."
                        val opts = buildList {
                            add(
                                ResolutionOption(
                                    id = "unlink_father",
                                    title = "Unlink ${father.firstName} as Father",
                                    tag = "Safe Fix",
                                    tagType = "safe",
                                    description = "Clears the father link so the family tree structure stays valid.",
                                    actionType = ResolutionActionType.UNLINK,
                                    targetField = "fatherId"
                                )
                            )
                            if (canMarkAsAdoptive(father, person, "father")) {
                                add(
                                    ResolutionOption(
                                        id = "set_adoptive_father",
                                        title = "Mark as Adoptive Father",
                                        tag = "Legal Adoption",
                                        tagType = "legal",
                                        description = "Preserves ${father.firstName} as father by recording $first as his adopted child (RA 11642 Sec. 21(a) requires adopters to be 25+ and at least 16 years older, with the 16-year gap waived only for step-parent adoption).",
                                        actionType = ResolutionActionType.SET_ADOPTIVE,
                                        targetField = "fatherRelationshipType",
                                        targetValue = "Adoptive"
                                    )
                                )
                            }
                            add(
                                ResolutionOption(
                                    id = "edit_father_or_child",
                                    title = "Fix Birth Year Typo",
                                    tag = "Edit Profile",
                                    tagType = "edit",
                                    description = "Opens the profile form to correct ${father.firstName} or $first's recorded birth year.",
                                    actionType = ResolutionActionType.EDIT_PROFILE
                                )
                            )
                        }
                        conflicts.add(
                            Conflict(
                                type = "invalid_parent_child",
                                personId = person.id,
                                personName = name,
                                description = "$q $exp",
                                severity = "error",
                                field = "fatherId",
                                relatedPersonId = father.id,
                                questionHeadline = q,
                                simpleExplanation = exp,
                                helperPrompt = "💡 How would you like to handle $first’s father?",
                                primaryActionLabel = "✨ Unlink ${father.firstName} as father for now",
                                secondaryActionLabel = "✎ Open $first’s page to edit",
                                canAutoFix = true,
                                options = opts
                            )
                        )
                    }
                }
            }
            person.motherId?.takeIf { it.isNotBlank() }?.let { mid ->
                val alreadyFlaggedMother = conflicts.any {
                    it.personId == person.id && it.field == "motherId" &&
                        (it.type == "broken_link" || it.type == "cycle" || it.type == "invalid_parent_child")
                }
                val mother = findPerson(mid)
                if (!alreadyFlaggedMother && mother != null) {
                    val mCheck = FamilyLinkValidator.validateParentChild(
                        parent = mother,
                        child = person,
                        role = "mother",
                        allPersons = allPersons,
                        checkCoParents = false
                    )
                    if (!mCheck.isValid) {
                        val q = "“Is ${mother.firstName} really $first’s mother?”"
                        val exp = mCheck.errors.firstOrNull()?.message
                            ?: "${mother.firstName}’s birth dates or family connection don’t match being $first’s mom."
                        val opts = buildList {
                            add(
                                ResolutionOption(
                                    id = "unlink_mother",
                                    title = "Unlink ${mother.firstName} as Mother",
                                    tag = "Safe Fix",
                                    tagType = "safe",
                                    description = "Clears the maternal link so the family tree structure stays valid.",
                                    actionType = ResolutionActionType.UNLINK,
                                    targetField = "motherId"
                                )
                            )
                            if (canMarkAsAdoptive(mother, person, "mother")) {
                                val adoptedChildNoun = when {
                                    person.gender.equals("Female", ignoreCase = true) -> "adopted daughter"
                                    person.gender.equals("Male", ignoreCase = true) -> "adopted son"
                                    else -> "adopted child"
                                }
                                add(
                                    ResolutionOption(
                                        id = "set_adoptive_mother",
                                        title = "Mark as Adoptive Mother",
                                        tag = "Legal Adoption",
                                        tagType = "legal",
                                        description = "Preserves ${mother.firstName} as mother by recording $first as her $adoptedChildNoun (RA 11642 Sec. 21(a) requires adopters to be 25+ and at least 16 years older, with the 16-year gap waived only for step-parent adoption).",
                                        actionType = ResolutionActionType.SET_ADOPTIVE,
                                        targetField = "motherRelationshipType",
                                        targetValue = "Adoptive"
                                    )
                                )
                            }
                            add(
                                ResolutionOption(
                                    id = "edit_mother_or_child",
                                    title = "Fix Birth Year Typo",
                                    tag = "Edit Profile",
                                    tagType = "edit",
                                    description = "Opens the profile form to correct ${mother.firstName} or $first's recorded birth year.",
                                    actionType = ResolutionActionType.EDIT_PROFILE
                                )
                            )
                        }
                        conflicts.add(
                            Conflict(
                                type = "invalid_parent_child",
                                personId = person.id,
                                personName = name,
                                description = "$q $exp",
                                severity = "error",
                                field = "motherId",
                                relatedPersonId = mother.id,
                                questionHeadline = q,
                                simpleExplanation = exp,
                                helperPrompt = "💡 How would you like to handle $first’s mother?",
                                primaryActionLabel = "✨ Unlink ${mother.firstName} as mother for now",
                                secondaryActionLabel = "✎ Open $first’s page to edit",
                                canAutoFix = true,
                                options = opts
                            )
                        )
                    }
                }
            }
        }

        // 11. Optional Birth Order vs. Birth Date chronological sanity check (PSA Form 102 Item 5c)
        BirthOrderEngine.findBirthOrderConflicts(allPersons).forEach { boConflict ->
            val p = boConflict.youngerMarkedEarlier
            val pName = p.standardDisplayName.ifBlank { "${p.firstName} ${p.lastName}".trim() }
            val q = "“Does ${p.firstName}’s birth order match their birth date?”"
            conflicts.add(
                Conflict(
                    type = "birth_order_mismatch",
                    personId = p.id,
                    personName = pName,
                    description = "$q ${boConflict.message}",
                    severity = "warning",
                    field = "birthOrder",
                    relatedPersonId = boConflict.olderMarkedLater.id,
                    questionHeadline = q,
                    simpleExplanation = boConflict.message,
                    helperPrompt = "Check Birth Order (Item 5c) or birth dates for ${boConflict.parentLabel}'s children.",
                    primaryActionLabel = "Open ${p.firstName}’s profile to review",
                    secondaryActionLabel = "Dismiss",
                    canAutoFix = false,
                    options = listOf(
                        ResolutionOption(
                            id = "review_birth_order",
                            title = "Edit Birth Order or Birth Date",
                            tag = "Review",
                            tagType = "edit",
                            description = "Opens ${p.firstName}'s profile so you can adjust their birth order or birth date.",
                            actionType = ResolutionActionType.EDIT_PROFILE
                        )
                    )
                )
            )
        }

        return conflicts.distinctBy { "${it.personId}-${it.type}-${it.field}-${it.description}" }
    }

    private fun yearsBetween(earlier: String, later: String): Int {
        val eYr = FamilyLinkValidator.extractYear(earlier)
        val lYr = FamilyLinkValidator.extractYear(later)
        return if (eYr != null && lYr != null) lYr - eYr else 99
    }
}
