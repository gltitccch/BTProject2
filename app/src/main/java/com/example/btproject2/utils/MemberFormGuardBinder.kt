package com.example.btproject2.utils

import android.app.Activity
import android.view.View
import android.widget.ScrollView
import com.example.btproject2.R
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.engine.MemberFormLiveValidator.FieldValidationIssue
import com.example.btproject2.engine.MemberFormLiveValidator.FixActionType
import com.example.btproject2.engine.MemberFormLiveValidator.MemberFormValidationSummary
import com.example.btproject2.ui.views.LiveFieldGuardView

/**
 * Shared UI binder connecting [MemberFormLiveValidator] results to the 13 inline
 * [LiveFieldGuardView] cards across the 3-step Heritage Folio forms (`AddMemberActivity`
 * and `EditMemberActivity`), eliminating duplicate animation & scroll logic.
 */
class MemberFormGuardBinder(activity: Activity) {

    private val guardFirstName: LiveFieldGuardView? = activity.findViewById(R.id.guardFirstName)
    private val guardMiddleName: LiveFieldGuardView? = activity.findViewById(R.id.guardMiddleName)
    private val guardLastName: LiveFieldGuardView? = activity.findViewById(R.id.guardLastName)
    private val guardSuffix: LiveFieldGuardView? = activity.findViewById(R.id.guardSuffix)
    private val guardMaidenName: LiveFieldGuardView? = activity.findViewById(R.id.guardMaidenName)

    private val guardFatherLink: LiveFieldGuardView? = activity.findViewById(R.id.guardFatherLink)
    private val guardMotherLink: LiveFieldGuardView? = activity.findViewById(R.id.guardMotherLink)
    private val guardAdoptiveFatherLink: LiveFieldGuardView? = activity.findViewById(R.id.guardAdoptiveFatherLink)
    private val guardAdoptiveMotherLink: LiveFieldGuardView? = activity.findViewById(R.id.guardAdoptiveMotherLink)
    private val guardSpouseLink: LiveFieldGuardView? = activity.findViewById(R.id.guardSpouseLink)
    private val guardChildrenLink: LiveFieldGuardView? = activity.findViewById(R.id.guardChildrenLink)

    private val guardBirthDate: LiveFieldGuardView? = activity.findViewById(R.id.guardBirthDate)
    private val guardDeathDate: LiveFieldGuardView? = activity.findViewById(R.id.guardDeathDate)
    private val guardCivilStatus: LiveFieldGuardView? = activity.findViewById(R.id.guardCivilStatus)
    private val guardMarriageDate: LiveFieldGuardView? = activity.findViewById(R.id.guardMarriageDate)

    private val targetFirstName: View? = activity.findViewById(R.id.etFirstName)
    private val targetMiddleName: View? = activity.findViewById(R.id.etMiddleName)
    private val targetLastName: View? = activity.findViewById(R.id.etLastName)
    private val targetSuffix: View? = activity.findViewById(R.id.etSuffix)
    private val targetMaidenName: View? = activity.findViewById(R.id.etMaidenName)
    private val targetFatherRow: View? = activity.findViewById(R.id.rowFatherSelector)
    private val targetMotherRow: View? = activity.findViewById(R.id.rowMotherSelector)
    private val targetAdoptiveFatherRow: View? = activity.findViewById(R.id.rowAdoptiveFatherSelector)
    private val targetAdoptiveMotherRow: View? = activity.findViewById(R.id.rowAdoptiveMotherSelector)
    private val targetSpouseRow: View? = activity.findViewById(R.id.rowSpouseSelector)
    private val targetChildrenRow: View? =
        activity.findViewById<View?>(R.id.btnSelectChildren)
            ?: activity.findViewById(R.id.btnEditSelectChildren)
    private val targetBirthDate: View? = activity.findViewById(R.id.etBirthDate)
    private val targetDeathDate: View? = activity.findViewById(R.id.etDeathDate)
    private val targetCivilRow: View? = activity.findViewById(R.id.layoutCivilStatusRow)
    private val targetMarriageDate: View? = activity.findViewById(R.id.etMarriageDate)

    private data class GuardSlot(
        val fieldKey: String,
        val guardView: LiveFieldGuardView?,
        val targetView: View?,
        val verifiedTitle: String
    )

    private val slots = listOf(
        GuardSlot(MemberFormLiveValidator.FIELD_FIRST_NAME, guardFirstName, targetFirstName, "First Name Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_MIDDLE_NAME, guardMiddleName, targetMiddleName, "Middle Name Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_LAST_NAME, guardLastName, targetLastName, "Last Name Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_SUFFIX, guardSuffix, targetSuffix, "Suffix Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_MAIDEN_NAME, guardMaidenName, targetMaidenName, "Maiden Surname Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_FATHER, guardFatherLink, targetFatherRow, "Father Link Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_MOTHER, guardMotherLink, targetMotherRow, "Mother Link Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_ADOPTIVE_FATHER, guardAdoptiveFatherLink, targetAdoptiveFatherRow, "Adoptive Father Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_ADOPTIVE_MOTHER, guardAdoptiveMotherLink, targetAdoptiveMotherRow, "Adoptive Mother Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_SPOUSE, guardSpouseLink, targetSpouseRow, "Spouse Link Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_CHILDREN, guardChildrenLink, targetChildrenRow, "Children Links Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_BIRTH_DATE, guardBirthDate, targetBirthDate, "Birthdate Feasible"),
        GuardSlot(MemberFormLiveValidator.FIELD_DEATH_DATE, guardDeathDate, targetDeathDate, "Passing Date Verified"),
        GuardSlot(MemberFormLiveValidator.FIELD_CIVIL_STATUS, guardCivilStatus, targetCivilRow, "Civil Status Matched"),
        GuardSlot(MemberFormLiveValidator.FIELD_MARRIAGE_DATE, guardMarriageDate, targetMarriageDate, "Marriage Date Verified")
    )

    fun applySummary(
        summary: MemberFormValidationSummary,
        forceRecoilFieldKey: String? = null,
        onFixAction: (FieldValidationIssue) -> Unit
    ) {
        for (slot in slots) {
            val gView = slot.guardView ?: continue
            val issue = summary.issueFor(slot.fieldKey)
            if (issue != null) {
                val clickHandler: (() -> Unit)? = if (issue.fixType != FixActionType.NONE) {
                    { onFixAction(issue) }
                } else null
                gView.showIssue(
                    issue = issue,
                    targetFieldView = slot.targetView,
                    forcePulse = forceRecoilFieldKey == slot.fieldKey,
                    onFixClick = clickHandler
                )
            } else {
                gView.showVerifiedAndCollapse(
                    title = slot.verifiedTitle,
                    message = "Looks good — clear to proceed.",
                    targetFieldView = slot.targetView
                )
            }
        }
    }

    fun scrollToIssue(
        issue: FieldValidationIssue,
        stepPanes: List<ScrollView>
    ) {
        val pane = stepPanes.getOrNull(issue.stepIndex) ?: return
        val slot = slots.find { it.fieldKey == issue.fieldKey } ?: return
        val focusTarget = slot.targetView ?: slot.guardView ?: return
        pane.post {
            val top = computeTopRelativeToScrollContent(focusTarget, pane)
            pane.smoothScrollTo(0, (top - (36 * pane.resources.displayMetrics.density).toInt()).coerceAtLeast(0))
            if (focusTarget is android.widget.EditText && focusTarget.isFocusable) {
                focusTarget.requestFocus()
            }
        }
    }

    private fun computeTopRelativeToScrollContent(target: View, scrollView: ScrollView): Int {
        var top = target.top
        var parent = target.parent
        while (parent is View && parent !== scrollView) {
            top += parent.top
            parent = parent.parent
        }
        return top
    }
}
