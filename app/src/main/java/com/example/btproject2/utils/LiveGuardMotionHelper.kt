package com.example.btproject2.utils

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Activity
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.Person
import com.example.btproject2.ui.views.LiveFieldGuardView
import java.util.WeakHashMap

/**
 * Shared Motion 01 ("Botanical Branch Recoil & Bloom") animation helpers used across
 * live inline guards, locked picker rows, and primary submit/continue buttons.
 */
object LiveGuardMotionHelper {

    private data class SavedBackgroundState(
        val background: Drawable?,
        val padLeft: Int,
        val padTop: Int,
        val padRight: Int,
        val padBottom: Int
    )

    private val savedFieldBackgrounds = WeakHashMap<View, SavedBackgroundState>()

    /**
     * Captures a View's original background & padding before applying a live validation halo,
     * so restoring it never alters layout padding on standard, white, gold-halo, or dark inputs.
     */
    fun applyFieldHalo(view: View?, haloResId: Int) {
        if (view == null) return
        val saved = savedFieldBackgrounds.getOrPut(view) {
            SavedBackgroundState(
                background = view.background,
                padLeft = view.paddingLeft,
                padTop = view.paddingTop,
                padRight = view.paddingRight,
                padBottom = view.paddingBottom
            )
        }
        view.setBackgroundResource(haloResId)
        view.setPadding(saved.padLeft, saved.padTop, saved.padRight, saved.padBottom)
    }

    /**
     * Restores the View's exact original background drawable and padding.
     */
    fun restoreFieldBackground(view: View?) {
        if (view == null) return
        val saved = savedFieldBackgrounds.remove(view) ?: return
        view.background = saved.background
        view.setPadding(saved.padLeft, saved.padTop, saved.padRight, saved.padBottom)
    }

    /**
     * Motion 01 horizontal branch recoil on a 1st mistake or locked-row tap.
     */
    fun playRecoil(view: View?) {
        if (view == null) return
        val d = view.resources.displayMetrics.density
        view.animate().cancel()
        view.translationX = 0f
        ObjectAnimator.ofFloat(
            view,
            View.TRANSLATION_X,
            0f, -6f * d, 5f * d, -3f * d, 1.5f * d, 0f
        ).apply {
            duration = 340L
            interpolator = DecelerateInterpolator(1.2f)
            start()
        }
    }

    /**
     * Crisp double-nudge on a 2nd+ repeat mistake ("wrong again") without collapsing the note.
     */
    fun playDoubleNudge(view: View?) {
        if (view == null) return
        val d = view.resources.displayMetrics.density
        view.animate().cancel()
        view.translationX = 0f
        ObjectAnimator.ofFloat(
            view,
            View.TRANSLATION_X,
            0f, -4f * d, 3.5f * d, -1.5f * d, 0f
        ).apply {
            duration = 240L
            interpolator = DecelerateInterpolator(1.3f)
            start()
        }
    }

    /**
     * Updates a primary CTA button's visual lock state without disabling taps so tapping a locked CTA
     * scrolls smoothly to the offending field and replays the Motion 01 recoil.
     */
    fun setPrimaryCtaBlocked(
        button: TextView,
        isBlocked: Boolean,
        normalLabel: String,
        blockedLabel: String,
        wasBlockedBefore: Boolean
    ) {
        if (isBlocked) {
            button.text = blockedLabel
            button.animate().cancel()
            button.alpha = 0.76f
        } else {
            button.text = normalLabel
            button.animate().cancel()
            button.alpha = 1f
            if (wasBlockedBefore) {
                val sx = ObjectAnimator.ofFloat(button, View.SCALE_X, 1f, 1.028f, 1f)
                val sy = ObjectAnimator.ofFloat(button, View.SCALE_Y, 1f, 1.028f, 1f)
                AnimatorSet().apply {
                    playTogether(sx, sy)
                    duration = 280L
                    interpolator = OvershootInterpolator(1.4f)
                    start()
                }
            }
        }
    }

    /**
     * Shared live-guarded "Mark Member as Deceased" dialog used identically by both
     * `MemberDetailActivity` and `InteractiveTreeActivity`. Validates passing dates immediately on pick,
     * locks "Mark Deceased" until feasible, preserves posthumous confirmations, and supports 1-tap clear.
     */
    fun showMarkDeceasedLiveDialog(
        activity: Activity,
        person: Person,
        allPersons: List<Person>,
        initialDate: String,
        initialPlace: String,
        firestoreHelper: FirestoreHelper,
        onMarkedSuccess: (Person) -> Unit
    ) {
        val dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_mark_deceased, null, false)
        val etDate = dialogView.findViewById<EditText>(R.id.etDeceasedDate)
        val etPlace = dialogView.findViewById<EditText>(R.id.etDeceasedPlace)
        val guardDate = dialogView.findViewById<LiveFieldGuardView?>(R.id.guardDeceasedDate)
        val btnCancel = dialogView.findViewById<Button>(R.id.btnCancelDeceased)
        val btnConfirm = dialogView.findViewById<Button>(R.id.btnConfirmDeceased)
        val tvDesc = dialogView.findViewById<TextView>(R.id.tvMarkDeceasedDesc)

        val pName = "${person.firstName} ${person.lastName}".trim()
        tvDesc.text = "Record passing details for $pName. If $pName is currently married, the surviving spouse's status will automatically be updated to 'Widowed'."

        var selectedDateStr = initialDate.trim()
        etDate.setText(if (selectedDateStr.isNotBlank()) MemberFormUiHelper.formatDisplayDate(selectedDateStr) else "")
        etPlace.setText(initialPlace)

        var wasConfirmBlocked = false
        var isSaving = false

        fun effectiveRawDate(): String {
            val shown = etDate.text?.toString()?.trim().orEmpty()
            return when {
                shown.isBlank() -> ""
                selectedDateStr.isNotBlank() && MemberFormUiHelper.formatDisplayDate(selectedDateStr) == shown -> selectedDateStr
                else -> shown
            }
        }

        fun runDateCheck(forcePulse: Boolean = false): Boolean {
            val eff = effectiveRawDate()
            val issue = MemberFormLiveValidator.validatePassingDateLive(person, eff, allPersons)
            if (issue != null) {
                guardDate?.showIssue(issue, targetFieldView = etDate, forcePulse = forcePulse) {
                    selectedDateStr = ""
                    etDate.text?.clear()
                    runDateCheck()
                }
            } else {
                guardDate?.showVerifiedAndCollapse("Passing Date Feasible", "Chronology aligns with member and family records.", etDate)
            }
            val blocked = issue != null
            if (!isSaving) {
                setPrimaryCtaBlocked(
                    button = btnConfirm,
                    isBlocked = blocked,
                    normalLabel = "Mark Deceased",
                    blockedLabel = "Fix Passing Date",
                    wasBlockedBefore = wasConfirmBlocked
                )
            }
            wasConfirmBlocked = blocked
            return !blocked
        }

        etDate.setOnClickListener {
            MemberFormUiHelper.showDateOrYearPickerDialog(
                context = activity,
                title = "Date of Passing",
                initialDateRaw = effectiveRawDate(),
                maxToday = true
            ) { raw, display ->
                selectedDateStr = raw
                etDate.setText(display)
                runDateCheck()
            }
        }
        etDate.doOnTextChanged { _, _, _, _ -> runDateCheck() }

        val alertDialog = KinTraceModalDialog.Builder(activity)
            .setView(dialogView)
            .create()

        runDateCheck(forcePulse = false)

        btnCancel.setOnClickListener { alertDialog.dismiss() }
        btnConfirm.setOnClickListener {
            if (isSaving) return@setOnClickListener
            if (!runDateCheck(forcePulse = true)) return@setOnClickListener

            val effectiveDate = effectiveRawDate()
            val deathPlace = etPlace.text.toString().trim()

            val executeMarkDeceased = { hasConflictOverride: Boolean ->
                isSaving = true
                btnConfirm.isEnabled = false
                btnConfirm.text = "Saving..."

                firestoreHelper.updateVitalStatus(
                    personId = person.id,
                    isLiving = false,
                    deathDate = effectiveDate,
                    deathPlace = deathPlace,
                    hasTimelineConflict = hasConflictOverride,
                    onSuccess = { updated ->
                        isSaving = false
                        alertDialog.dismiss()
                        onMarkedSuccess(updated)
                    },
                    onFailure = { err ->
                        isSaving = false
                        btnConfirm.isEnabled = true
                        btnConfirm.text = "Mark Deceased"
                        KinTraceAlert.show(activity, "Failed to update: ${err.message}")
                    }
                )
            }

            val paternalPosthumousWarning = MemberFormLiveValidator.checkPaternalPosthumousWarning(
                person = person,
                proposedDeathDate = effectiveDate,
                allMembers = allPersons
            )
            if (paternalPosthumousWarning != null) {
                val (warnChild, warnMsg) = paternalPosthumousWarning
                KinTraceModalDialog.Builder(activity)
                    .setTitle("Confirm Posthumous Timeline")
                    .setMessage("Biological child ${warnChild.firstName} (born ${warnChild.birthDate}): $warnMsg")
                    .setPositiveButton("Proceed Anyway") { _, _ -> executeMarkDeceased(true) }
                    .setNegativeButton("Cancel", null)
                    .show()
            } else {
                executeMarkDeceased(false)
            }
        }
        alertDialog.show()
    }
}
