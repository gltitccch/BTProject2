package com.example.btproject2.ui.dialogs

import android.animation.ObjectAnimator
import android.app.Dialog
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged
import androidx.transition.TransitionManager
import com.example.btproject2.R
import com.example.btproject2.engine.ChildLinkingEligibilityEngine
import com.example.btproject2.engine.ChildLinkingEligibilityEngine.ChildLinkSelection
import com.example.btproject2.engine.ChildLinkingEligibilityEngine.EligibleChildCandidate
import com.example.btproject2.engine.ChildLinkingEligibilityEngine.LockedChildCandidate
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.models.Person
import com.example.btproject2.ui.views.LivingBranchMiniHeaderView
import com.example.btproject2.utils.MemberFormUiHelper
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * Direction 01 — "Living Branch Ledger" Child Picker BottomSheet.
 *
 * Shows only genuinely eligible children by default with full middle names, Mother maiden-name
 * matches, per-child Biological vs. Adoptive toggles, optional blank middle-name fill, and a
 * transparent Restricted tab explaining why other relatives cannot be linked.
 */
class ChildPickerBottomSheet : BottomSheetDialogFragment() {

    var parentPerson: Person = Person()
    var allMembers: List<Person> = emptyList()
    var initialSelections: List<ChildLinkSelection> = emptyList()
    var alreadyLinkedIds: Set<String> = emptySet()
    var isManageMode: Boolean = false
    var pickerScope: ChildLinkingEligibilityEngine.PickerScope = ChildLinkingEligibilityEngine.PickerScope.GENERAL_MIXED
    var onSelectionConfirmed: ((List<ChildLinkSelection>) -> Unit)? = null
    var onCreateNewChildRequested: (() -> Unit)? = null

    private data class SelectionDraft(
        val candidate: EligibleChildCandidate,
        var relationshipType: String,
        var fillBlankMiddle: Boolean
    )

    private var partition = ChildLinkingEligibilityEngine.EligibilityPartition(emptyList(), emptyList())
    private val selectedMap = linkedMapOf<String, SelectionDraft>()
    private var showingRestrictedTab = false
    private var currentSearchQuery = ""
    private var includeDualAdoptiveCandidates = false

    companion object {
        const val TAG = "ChildPickerBottomSheet"

        fun newInstance(
            parentPerson: Person,
            allMembers: List<Person>,
            initialSelections: List<ChildLinkSelection> = emptyList(),
            alreadyLinkedIds: Set<String> = emptySet(),
            isManageMode: Boolean = false,
            pickerScope: ChildLinkingEligibilityEngine.PickerScope = ChildLinkingEligibilityEngine.PickerScope.GENERAL_MIXED
        ): ChildPickerBottomSheet = ChildPickerBottomSheet().apply {
            this.parentPerson = parentPerson
            this.allMembers = allMembers
            this.initialSelections = initialSelections
            this.alreadyLinkedIds = alreadyLinkedIds
            this.isManageMode = isManageMode
            this.pickerScope = pickerScope
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (pickerScope == ChildLinkingEligibilityEngine.PickerScope.ADOPTIVE_ONLY) {
            includeDualAdoptiveCandidates = true
        } else if (pickerScope == ChildLinkingEligibilityEngine.PickerScope.BIOLOGICAL_ONLY) {
            includeDualAdoptiveCandidates = false
        }
        partition = ChildLinkingEligibilityEngine.evaluateCandidates(
            parent = parentPerson,
            allMembers = allMembers,
            alreadyLinkedIds = alreadyLinkedIds,
            includeDualAdoptiveCandidates = includeDualAdoptiveCandidates,
            pickerScope = pickerScope
        )
        val initialById = initialSelections.associateBy { it.child.id.trim().lowercase() }
        for (cand in partition.eligible) {
            val cid = cand.person.id.trim().lowercase()
            val prev = initialById[cid]
            val forcedRel = when (pickerScope) {
                ChildLinkingEligibilityEngine.PickerScope.BIOLOGICAL_ONLY -> "Biological"
                ChildLinkingEligibilityEngine.PickerScope.ADOPTIVE_ONLY -> "Adoptive"
                ChildLinkingEligibilityEngine.PickerScope.GENERAL_MIXED -> prev?.relationshipType?.ifBlank { cand.defaultRelationshipType } ?: cand.defaultRelationshipType
            }
            if (prev != null) {
                selectedMap[cid] = SelectionDraft(
                    candidate = cand,
                    relationshipType = forcedRel,
                    fillBlankMiddle = !prev.optFillMiddleName.isNullOrBlank()
                )
            } else if (cand.isAlreadyLinked && cid in alreadyLinkedIds.map { it.trim().lowercase() }) {
                selectedMap[cid] = SelectionDraft(
                    candidate = cand,
                    relationshipType = forcedRel,
                    fillBlankMiddle = false
                )
            }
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
    ): View = inflater.inflate(R.layout.dialog_child_picker_bottom_sheet, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val tvEyebrow = view.findViewById<TextView>(R.id.tvChildPickerEyebrow)
        val tvTitle = view.findViewById<TextView>(R.id.tvChildPickerTitle)
        val tvSubtitle = view.findViewById<TextView>(R.id.tvChildPickerSubtitle)
        val btnClose = view.findViewById<View>(R.id.btnChildPickerClose)
        val branchHeader = view.findViewById<LivingBranchMiniHeaderView>(R.id.livingBranchHeader)
        val etSearch = view.findViewById<EditText>(R.id.etChildPickerSearch)
        val flTrack = view.findViewById<FrameLayout>(R.id.flChildPickerSegTrack)
        val viewThumb = view.findViewById<View>(R.id.viewChildSegThumb)
        val btnTabEligible = view.findViewById<TextView>(R.id.btnTabEligible)
        val btnTabRestricted = view.findViewById<TextView>(R.id.btnTabRestricted)
        val tvAdoptiveRuleBanner = view.findViewById<TextView?>(R.id.tvAdoptiveRuleBanner)
        val layoutDualAdoptionToggle = view.findViewById<View?>(R.id.layoutDualAdoptionToggle)
        val cbIncludeDualAdoption = view.findViewById<CheckBox>(R.id.cbIncludeDualAdoption)
        val itemsContainer = view.findViewById<LinearLayout>(R.id.layoutChildPickerItems)
        val tvEmpty = view.findViewById<TextView>(R.id.tvChildPickerEmpty)
        val btnCancel = view.findViewById<View>(R.id.btnChildPickerCancel)
        val btnConfirm = view.findViewById<Button>(R.id.btnChildPickerConfirm)

        val isBioOnly = pickerScope == ChildLinkingEligibilityEngine.PickerScope.BIOLOGICAL_ONLY
        val isAdoptOnly = pickerScope == ChildLinkingEligibilityEngine.PickerScope.ADOPTIVE_ONLY

        val parentFirst = parentPerson.firstName.trim().ifBlank { "Parent" }
        val isMother = parentPerson.gender.equals("Female", ignoreCase = true)
        when {
            isAdoptOnly -> {
                tvEyebrow.text = "RA 11642 · LEGAL RELATIVE ADOPTION"
                tvTitle.text = "Adopt Relative · $parentFirst"
                tvSubtitle.text = "Select an existing relative or member in this tree. Birth parents & biological bloodline % stay untouched."
                tvAdoptiveRuleBanner?.visibility = View.VISIBLE
                layoutDualAdoptionToggle?.visibility = View.GONE
            }
            isBioOnly -> {
                tvEyebrow.text = if (isManageMode) "MANAGE BIOLOGICAL CHILDREN" else "LINK BIOLOGICAL CHILDREN"
                tvTitle.text = "Biological Children of $parentFirst"
                tvSubtitle.text = if (isMother) {
                    "Biological parentage only. Showing younger relatives with an open biological Mother slot."
                } else {
                    "Biological parentage only. Showing younger relatives with an open biological Father slot."
                }
                tvAdoptiveRuleBanner?.visibility = View.GONE
                layoutDualAdoptionToggle?.visibility = View.GONE
            }
            else -> {
                tvEyebrow.text = if (isManageMode) "MANAGE LINKED CHILDREN" else "LINK EXISTING CHILDREN"
                tvTitle.text = "Children of $parentFirst"
                tvSubtitle.text = if (isMother) {
                    "Showing younger relatives with an open Mother slot. Full middle names are shown and searchable."
                } else {
                    "Showing younger relatives with an open Father slot. Full middle names are shown and searchable."
                }
                tvAdoptiveRuleBanner?.visibility = View.GONE
                layoutDualAdoptionToggle?.visibility = View.VISIBLE
            }
        }

        val parentMono = buildInitials(parentPerson)

        fun updateBranchHeader(animate: Boolean) {
            val linkedPairs = selectedMap.values.map { draft ->
                buildInitials(draft.candidate.person) to draft.relationshipType.equals("Adoptive", ignoreCase = true)
            }
            branchHeader.updateBranch(parentMono, linkedPairs, animate)
            val count = selectedMap.size
            btnConfirm.text = when {
                isAdoptOnly && count == 0 -> "Done (0 Selected)"
                isAdoptOnly && count == 1 -> "Confirm Legal Adoption"
                isAdoptOnly -> "Confirm $count Legal Adoptions"
                isManageMode && count == 0 -> "Save (0 Linked)"
                count == 0 -> "Done (0 Selected)"
                count == 1 -> "Confirm 1 Child"
                else -> "Confirm $count Children"
            }
        }

        fun updateSegmentThumb(animate: Boolean) {
            flTrack.post {
                val innerW = (flTrack.width - flTrack.paddingLeft - flTrack.paddingRight).coerceAtLeast(0)
                val halfW = innerW / 2
                if (viewThumb.layoutParams.width != halfW) {
                    viewThumb.layoutParams = viewThumb.layoutParams.apply { width = halfW }
                }
                val targetX = if (showingRestrictedTab) halfW.toFloat() else 0f
                if (animate) {
                    ObjectAnimator.ofFloat(viewThumb, "translationX", viewThumb.translationX, targetX).apply {
                        duration = 240L
                        interpolator = DecelerateInterpolator(1.5f)
                        start()
                    }
                } else {
                    viewThumb.translationX = targetX
                }
            }
            val ctx = requireContext()
            btnTabEligible.setTextColor(
                ContextCompat.getColor(ctx, if (!showingRestrictedTab) R.color.text_primary else R.color.text_secondary)
            )
            btnTabEligible.setTypeface(null, if (!showingRestrictedTab) Typeface.BOLD else Typeface.NORMAL)
            btnTabRestricted.setTextColor(
                ContextCompat.getColor(ctx, if (showingRestrictedTab) R.color.text_primary else R.color.text_secondary)
            )
            btnTabRestricted.setTypeface(null, if (showingRestrictedTab) Typeface.BOLD else Typeface.NORMAL)
        }

        fun renderList() {
            itemsContainer.removeAllViews()
            val q = currentSearchQuery.trim()
            val filteredEligible = partition.eligible.filter {
                ChildLinkingEligibilityEngine.matchesSearchQuery(it.person, q)
            }
            val filteredLocked = partition.locked.filter { cand ->
                ChildLinkingEligibilityEngine.matchesSearchQuery(cand.person, q) ||
                    (q.isNotBlank() && cand.reason.contains(q, ignoreCase = true))
            }

            btnTabEligible.text = "Eligible (${filteredEligible.size})"
            btnTabRestricted.text = if (isAdoptOnly) {
                "Restricted · RA 11642 (${filteredLocked.size})"
            } else {
                "Restricted (${filteredLocked.size})"
            }

            val inflater = LayoutInflater.from(requireContext())

            if (!showingRestrictedTab) {
                if (onCreateNewChildRequested != null) {
                    itemsContainer.addView(buildQuickCreateActionRow())
                }
                if (filteredEligible.isEmpty()) {
                    tvEmpty.visibility = View.VISIBLE
                    tvEmpty.text = if (partition.eligible.isEmpty()) {
                        "No eligible children available right now. Check the Restricted tab to see why other members are locked."
                    } else {
                        "No eligible children match \"$currentSearchQuery\"."
                    }
                } else {
                    tvEmpty.visibility = View.GONE
                    for (cand in filteredEligible) {
                        val row = inflateEligibleRow(inflater, itemsContainer, cand) {
                            updateBranchHeader(animate = true)
                        }
                        itemsContainer.addView(row)
                    }
                }
            } else {
                if (filteredLocked.isEmpty()) {
                    tvEmpty.visibility = View.VISIBLE
                    tvEmpty.text = if (partition.locked.isEmpty()) {
                        "All tree relatives are eligible."
                    } else {
                        "No restricted relatives match \"$currentSearchQuery\"."
                    }
                } else {
                    tvEmpty.visibility = View.GONE
                    for (locked in filteredLocked) {
                        itemsContainer.addView(inflateLockedRow(inflater, itemsContainer, locked))
                    }
                }
            }
        }

        btnTabEligible.setOnClickListener {
            if (showingRestrictedTab) {
                showingRestrictedTab = false
                updateSegmentThumb(animate = true)
                renderList()
            }
        }
        btnTabRestricted.setOnClickListener {
            if (!showingRestrictedTab) {
                showingRestrictedTab = true
                updateSegmentThumb(animate = true)
                renderList()
            }
        }

        etSearch.doOnTextChanged { text, _, _, _ ->
            currentSearchQuery = text?.toString().orEmpty()
            renderList()
        }

        if (!isBioOnly && !isAdoptOnly) {
            cbIncludeDualAdoption?.isChecked = includeDualAdoptiveCandidates
            cbIncludeDualAdoption?.setOnCheckedChangeListener { _, checked ->
                if (includeDualAdoptiveCandidates != checked) {
                    includeDualAdoptiveCandidates = checked
                    partition = ChildLinkingEligibilityEngine.evaluateCandidates(
                        parent = parentPerson,
                        allMembers = allMembers,
                        alreadyLinkedIds = alreadyLinkedIds,
                        includeDualAdoptiveCandidates = includeDualAdoptiveCandidates,
                        pickerScope = pickerScope
                    )
                    renderList()
                }
            }
        }

        btnClose.setOnClickListener { dismiss() }
        btnCancel.setOnClickListener { dismiss() }
        btnConfirm.setOnClickListener {
            val motherMaiden = if (isMother) parentPerson.effectiveBirthSurname.trim() else ""
            val consangBioDrafts = selectedMap.values.filter { draft ->
                draft.relationshipType.equals("Biological", ignoreCase = true) &&
                    draft.candidate.requiresConsanguineousConfirmation &&
                    !draft.candidate.isAlreadyLinked
            }
            fun buildAndEmitResult(confirmConsang: Boolean) {
                val result = selectedMap.values.map { draft ->
                    val isBio = draft.relationshipType.equals("Biological", ignoreCase = true)
                    val needsConsang = confirmConsang && isBio && draft.candidate.requiresConsanguineousConfirmation
                    val relHint = draft.candidate.consanguineousRelationshipSummary.orEmpty().ifBlank { "Close Family Relatives" }
                    ChildLinkSelection(
                        child = draft.candidate.person,
                        relationshipType = when (pickerScope) {
                            ChildLinkingEligibilityEngine.PickerScope.BIOLOGICAL_ONLY -> "Biological"
                            ChildLinkingEligibilityEngine.PickerScope.ADOPTIVE_ONLY -> "Adoptive"
                            ChildLinkingEligibilityEngine.PickerScope.GENERAL_MIXED -> draft.relationshipType
                        },
                        allowSpouseCoParent = draft.candidate.isSpouseChild,
                        optFillMiddleName = if (
                            isBio &&
                            draft.candidate.canOptInFillBlankMiddleName &&
                            draft.fillBlankMiddle &&
                            motherMaiden.isNotBlank()
                        ) motherMaiden else null,
                        isVerifiedConsanguineousBirth = needsConsang || draft.candidate.person.isVerifiedConsanguineousBirth,
                        consanguineousParentageNote = if (needsConsang) {
                            "Legally unacceptable biological union confirmed without marriage ($relHint)"
                        } else {
                            draft.candidate.person.consanguineousParentageNote
                        },
                        jointSpouseId = if (!isBio) draft.candidate.requiredJointSpouse?.id else null
                    )
                }
                onSelectionConfirmed?.invoke(result)
                dismiss()
            }

            if (consangBioDrafts.isNotEmpty()) {
                val firstDraft = consangBioDrafts.first()
                val childName = firstDraft.candidate.person.standardDisplayName
                val relSummary = firstDraft.candidate.consanguineousRelationshipSummary.orEmpty().ifBlank { "close family relatives" }
                val tagName = firstDraft.candidate.consanguineousBadgeLabel ?: "PEDIGREE COLLAPSE"
                val extraCount = consangBioDrafts.size - 1
                val extraClause = if (extraCount > 0) " (and $extraCount other selected child)" else ""
                com.example.btproject2.utils.KinTraceModalDialog.Builder(requireContext())
                    .setTitle("Legally Unacceptable Union · $tagName")
                    .setMessage(
                        "Linking ${parentPerson.standardDisplayName} as biological parent of $childName$extraClause connects closely related parents ($relSummary).\n\n" +
                            "Marriage between them is legally unacceptable under Articles 37 & 38 of the Family Code and will NOT be created.\n\n" +
                            "If this is a real biological child, confirming will link them with double solid red lines (══) and the $tagName badge so bloodlines stay accurate."
                    )
                    .setPositiveButton("Yes, Link Child ($tagName)") { _, _ ->
                        buildAndEmitResult(confirmConsang = true)
                    }
                    .setNegativeButton("Go Back", null)
                    .show()
            } else {
                buildAndEmitResult(confirmConsang = false)
            }
        }

        updateBranchHeader(animate = false)
        updateSegmentThumb(animate = false)
        renderList()
    }

    private fun buildQuickCreateActionRow(): View {
        val ctx = requireContext()
        val density = ctx.resources.displayMetrics.density
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (10 * density).toInt(), 0, (10 * density).toInt())
            isClickable = true
            isFocusable = true
            val outVal = android.util.TypedValue()
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, outVal, true)
            setBackgroundResource(outVal.resourceId)
            setOnClickListener {
                dismiss()
                onCreateNewChildRequested?.invoke()
            }
        }
        val iconFrame = FrameLayout(ctx).apply {
            val size = (38 * density).toInt()
            layoutParams = LinearLayout.LayoutParams(size, size)
            setBackgroundResource(R.drawable.bg_ledger_circle_dashed)
        }
        val ivPlus = ImageView(ctx).apply {
            val iconSize = (18 * density).toInt()
            layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
            setImageResource(R.drawable.ic_kt_plus)
        }
        iconFrame.addView(ivPlus)

        val tvLabel = TextView(ctx).apply {
            text = "Create & link a new child"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.gold_accent))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (12 * density).toInt()
            }
        }
        row.addView(iconFrame)
        row.addView(tvLabel)

        val wrapper = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        wrapper.addView(row)
        wrapper.addView(View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (1 * density).toInt().coerceAtLeast(1))
            setBackgroundColor(ContextCompat.getColor(ctx, R.color.card_border_subtle))
        })
        return wrapper
    }

    private fun inflateEligibleRow(
        inflater: LayoutInflater,
        parentContainer: LinearLayout,
        cand: EligibleChildCandidate,
        onChanged: () -> Unit
    ): View {
        val row = inflater.inflate(R.layout.item_child_picker_row, parentContainer, false)
        val layoutMain = row.findViewById<View>(R.id.layoutRowMain)
        val tvMono = row.findViewById<TextView>(R.id.tvRowMono)
        val tvFullName = row.findViewById<TextView>(R.id.tvRowFullName)
        val tvMeta = row.findViewById<TextView>(R.id.tvRowMeta)
        val tvMatchBadge = row.findViewById<TextView>(R.id.tvRowMatchBadge)
        val layoutAdoptiveBadges = row.findViewById<View?>(R.id.layoutRowAdoptiveBadges)
        val tvAdoptiveBadge = row.findViewById<TextView?>(R.id.tvRowAdoptiveBadge)
        val tvJointSpouseBadge = row.findViewById<TextView?>(R.id.tvRowJointSpouseBadge)
        val flCheckRing = row.findViewById<View>(R.id.flRowCheckRing)
        val ivCheck = row.findViewById<View>(R.id.ivRowCheck)
        val layoutSubTray = row.findViewById<View>(R.id.layoutRowSubTray)
        val layoutParentageToggle = row.findViewById<View?>(R.id.layoutRowParentageToggle)
        val btnRelBio = row.findViewById<TextView>(R.id.btnRelBio)
        val btnRelAdopt = row.findViewById<TextView>(R.id.btnRelAdoptive)
        val cbOptFillMid = row.findViewById<CheckBox>(R.id.cbOptFillMiddle)
        val tvEditorialNote = row.findViewById<TextView>(R.id.tvRowEditorialNote)

        val isBioOnly = pickerScope == ChildLinkingEligibilityEngine.PickerScope.BIOLOGICAL_ONLY
        val isAdoptOnly = pickerScope == ChildLinkingEligibilityEngine.PickerScope.ADOPTIVE_ONLY

        val person = cand.person
        val key = person.id.trim().lowercase()
        val bYear = FamilyLinkValidator.extractYear(person.birthDate)?.toString()

        com.example.btproject2.utils.GenderMedallionPalette.bindAvatarMedallion(
            context = requireContext(),
            textView = tvMono,
            photoView = null,
            person = person,
            initialsFallback = buildInitials(person),
            sizeDp = 38,
            strokeDp = 2.0f
        )
        tvFullName.text = person.formalFullName.ifBlank { person.standardDisplayName }
        tvMeta.text = if (isAdoptOnly) {
            listOfNotNull(
                bYear?.let { "b. $it" },
                cand.relativeTieSubtitle?.takeIf { it.isNotBlank() } ?: cand.slotSummary
            ).joinToString(" · ")
        } else {
            listOfNotNull(
                bYear?.let { "b. $it" },
                cand.slotSummary
            ).joinToString(" · ")
        }
        tvMeta.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (cand.requiresConsanguineousConfirmation && !isAdoptOnly) R.color.audit_critical_text else R.color.text_secondary
            )
        )

        if (!isAdoptOnly && cand.requiresConsanguineousConfirmation) {
            tvMatchBadge.visibility = View.VISIBLE
            tvMatchBadge.text = "⚠ LEGALLY UNACCEPTABLE · ${cand.consanguineousBadgeLabel ?: "PEDIGREE COLLAPSE"}"
            tvMatchBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.audit_critical_text))
            tvMatchBadge.setBackgroundResource(R.drawable.bg_live_guard_badge_error)
        } else if (!isAdoptOnly && cand.middleNameMatchesMother && cand.motherBirthSurname.isNotBlank()) {
            tvMatchBadge.visibility = View.VISIBLE
            tvMatchBadge.text = "Middle name matches ${cand.motherBirthSurname}"
        } else {
            tvMatchBadge.visibility = View.GONE
        }

        if (!isBioOnly && (isAdoptOnly || includeDualAdoptiveCandidates) && !cand.adoptionBadgeLabel.isNullOrBlank()) {
            layoutAdoptiveBadges?.visibility = View.VISIBLE
            tvAdoptiveBadge?.text = cand.adoptionBadgeLabel
            if (!cand.jointSpouseBadgeLabel.isNullOrBlank()) {
                tvJointSpouseBadge?.visibility = View.VISIBLE
                tvJointSpouseBadge?.text = cand.jointSpouseBadgeLabel
            } else {
                tvJointSpouseBadge?.visibility = View.GONE
            }
        } else {
            layoutAdoptiveBadges?.visibility = View.GONE
        }

        fun bindSelectionVisuals(animateAccordion: Boolean) {
            if (animateAccordion) {
                TransitionManager.beginDelayedTransition(parentContainer)
            }
            val draft = selectedMap[key]
            val isSelected = draft != null
            val ctx = requireContext()

            flCheckRing.setBackgroundResource(if (isSelected) R.drawable.bg_ledger_circle_active else R.drawable.bg_ledger_circle_idle)
            ivCheck.visibility = if (isSelected) View.VISIBLE else View.GONE

            if (animateAccordion && isSelected) {
                tvMono.scaleX = 0.88f
                tvMono.scaleY = 0.88f
                tvMono.animate().scaleX(1f).scaleY(1f).setDuration(220L).start()
            }

            if (draft == null) {
                layoutSubTray.visibility = View.GONE
                return
            }

            val isBio = when {
                isBioOnly -> true
                isAdoptOnly -> false
                else -> draft.relationshipType.equals("Biological", ignoreCase = true)
            }
            if (isBioOnly || isAdoptOnly) {
                layoutParentageToggle?.visibility = View.GONE
            } else {
                layoutParentageToggle?.visibility = View.VISIBLE
                MemberFormUiHelper.styleSelectableChip(btnRelBio, isBio)
                MemberFormUiHelper.styleSelectableChip(btnRelAdopt, !isBio)
                btnRelBio.alpha = if (cand.canBeBiological) 1f else 0.45f
                btnRelAdopt.alpha = if (cand.canBeAdoptive) 1f else 0.45f
            }

            if (isBio && cand.canOptInFillBlankMiddleName && cand.motherBirthSurname.isNotBlank()) {
                cbOptFillMid.visibility = View.VISIBLE
                cbOptFillMid.text = "Also fill blank middle name with \"${cand.motherBirthSurname}\" (Mother's birth surname)"
                cbOptFillMid.setOnCheckedChangeListener(null)
                cbOptFillMid.isChecked = draft.fillBlankMiddle
                cbOptFillMid.setOnCheckedChangeListener { _, checked ->
                    draft.fillBlankMiddle = checked
                }
            } else {
                cbOptFillMid.visibility = View.GONE
            }

            var isNoteWarning = false
            val noteText = when {
                isAdoptOnly -> {
                    val jointSp = cand.requiredJointSpouse
                    if (jointSp != null) {
                        "RA 11642 Sec. 21: ${parentPerson.firstName} & ${jointSp.firstName} will both be linked as Legal Adoptive Parents while keeping ${person.firstName}'s birth parents and bloodline % intact."
                    } else {
                        "RA 11642 Legal Adoption: ${person.firstName}'s recorded birth parents and biological bloodline % stay untouched."
                    }
                }
                !isBioOnly && !cand.canBeBiological && !cand.biologicalBlockedNote.isNullOrBlank() -> {
                    isNoteWarning = true
                    cand.biologicalBlockedNote
                }
                isBio && cand.requiresConsanguineousConfirmation -> {
                    isNoteWarning = true
                    val rel = cand.consanguineousRelationshipSummary.orEmpty().ifBlank { "close family relatives" }
                    val tag = cand.consanguineousBadgeLabel ?: "PEDIGREE COLLAPSE"
                    "Legally Unacceptable Union ($rel). Confirming records this real biological child with double solid red lines (══) and the $tag badge (no marriage link)."
                }
                isBio && !cand.middleNameMismatchHeadsUp.isNullOrBlank() ->
                    cand.middleNameMismatchHeadsUp
                !isBioOnly && cand.isSpousePriorUnion && !isBio ->
                    "Recorded as legal adoption (RA 11642) while keeping ${person.firstName}'s existing middle name intact."
                cand.isSpousePriorUnion && isBio ->
                    if (isBioOnly) {
                        "Child appears born prior to your marriage with their other parent."
                    } else {
                        "Child appears born prior to your marriage with their other parent. Keep Biological if accurate, or choose Adoptive."
                    }
                cand.isSpouseChild -> {
                    val activeSpouse = FamilyLinkValidator.findPersonInList(parentPerson.spouseId, allMembers)
                    val spouseBlocked = activeSpouse != null &&
                        !FamilyLinkValidator.validateSpouse(
                            parentPerson,
                            activeSpouse,
                            allMembers,
                            parentPerson.marriageDate
                        ).isValid
                    if (spouseBlocked) {
                        isNoteWarning = true
                        "Linked as your child. Fix the blocked spouse record before confirming co-parenting."
                    } else {
                        "Confirmed co-parented child shared with your spouse."
                    }
                }
                else -> null
            }

            if (noteText != null) {
                tvEditorialNote.visibility = View.VISIBLE
                tvEditorialNote.text = noteText
                tvEditorialNote.setTextColor(
                    ContextCompat.getColor(
                        ctx,
                        if (isNoteWarning) R.color.danger else R.color.text_secondary
                    )
                )
            } else {
                tvEditorialNote.visibility = View.GONE
            }

            val hasSubTrayContent = layoutParentageToggle?.visibility == View.VISIBLE ||
                cbOptFillMid.visibility == View.VISIBLE ||
                tvEditorialNote.visibility == View.VISIBLE
            layoutSubTray.visibility = if (hasSubTrayContent) View.VISIBLE else View.GONE
        }

        layoutMain.setOnClickListener {
            if (selectedMap.containsKey(key)) {
                selectedMap.remove(key)
            } else {
                val initRel = when {
                    isBioOnly -> "Biological"
                    isAdoptOnly -> "Adoptive"
                    else -> cand.defaultRelationshipType
                }
                selectedMap[key] = SelectionDraft(
                    candidate = cand,
                    relationshipType = initRel,
                    fillBlankMiddle = initRel.equals("Biological", ignoreCase = true) && cand.canOptInFillBlankMiddleName
                )
            }
            bindSelectionVisuals(animateAccordion = true)
            onChanged()
        }

        btnRelBio.setOnClickListener {
            if (!cand.canBeBiological) {
                ObjectAnimator.ofFloat(btnRelBio, "translationX", 0f, -8f, 8f, -4f, 4f, 0f).setDuration(260L).start()
                return@setOnClickListener
            }
            selectedMap[key]?.let { draft ->
                if (!draft.relationshipType.equals("Biological", ignoreCase = true)) {
                    draft.relationshipType = "Biological"
                    bindSelectionVisuals(animateAccordion = true)
                    onChanged()
                }
            }
        }

        btnRelAdopt.setOnClickListener {
            if (!cand.canBeAdoptive) {
                ObjectAnimator.ofFloat(btnRelAdopt, "translationX", 0f, -8f, 8f, -4f, 4f, 0f).setDuration(260L).start()
                return@setOnClickListener
            }
            selectedMap[key]?.let { draft ->
                if (!draft.relationshipType.equals("Adoptive", ignoreCase = true)) {
                    draft.relationshipType = "Adoptive"
                    bindSelectionVisuals(animateAccordion = true)
                    onChanged()
                }
            }
        }

        bindSelectionVisuals(animateAccordion = false)
        return row
    }

    private fun inflateLockedRow(
        inflater: LayoutInflater,
        parentContainer: LinearLayout,
        locked: LockedChildCandidate
    ): View {
        val row = inflater.inflate(R.layout.item_child_picker_row, parentContainer, false)
        val layoutMain = row.findViewById<View>(R.id.layoutRowMain)
        val tvMono = row.findViewById<TextView>(R.id.tvRowMono)
        val tvFullName = row.findViewById<TextView>(R.id.tvRowFullName)
        val tvMeta = row.findViewById<TextView>(R.id.tvRowMeta)
        val tvMatchBadge = row.findViewById<TextView>(R.id.tvRowMatchBadge)
        val layoutLock = row.findViewById<View>(R.id.layoutRowLock)
        val tvLockReason = row.findViewById<TextView>(R.id.tvRowLockReason)
        val flCheckRing = row.findViewById<View>(R.id.flRowCheckRing)
        val layoutSubTray = row.findViewById<View>(R.id.layoutRowSubTray)

        val p = locked.person
        val bYear = FamilyLinkValidator.extractYear(p.birthDate)?.toString()

        com.example.btproject2.utils.GenderMedallionPalette.bindAvatarMedallion(
            context = requireContext(),
            textView = tvMono,
            photoView = null,
            person = p,
            initialsFallback = buildInitials(p),
            sizeDp = 38,
            strokeDp = 2.0f
        )
        tvMono.alpha = 0.55f
        tvFullName.text = p.formalFullName.ifBlank { p.standardDisplayName }
        tvFullName.alpha = 0.82f
        tvMeta.text = listOfNotNull(
            bYear?.let { "b. $it" },
            p.gender.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        tvMatchBadge.visibility = View.GONE
        flCheckRing.visibility = View.GONE
        layoutSubTray.visibility = View.GONE
        layoutLock.visibility = View.VISIBLE
        tvLockReason.text = locked.reason

        layoutMain.setOnClickListener {
            ObjectAnimator.ofFloat(row, "translationX", 0f, -12f, 10f, -6f, 4f, 0f)
                .setDuration(320L)
                .start()
        }
        return row
    }

    private fun buildInitials(person: Person): String {
        val f = person.firstName.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
        val l = person.lastName.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
        return (f + l).ifBlank { "?" }
    }
}
