package com.example.btproject2.utils

import android.app.Activity
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.models.Person
import com.example.btproject2.ui.dialogs.PsaBirthCertScannerController

/**
 * Reusable UI binder for the Optional PSA Form 102 Helper (Step 1) and Inline Live Guard
 * Reaction Card (Step 3) shared cleanly between [AddMemberActivity] and [EditMemberActivity].
 */
class PsaFormSectionBinder(
    private val activity: Activity,
    private val onOpenScanner: () -> Unit
) {
    var verificationStatus: String = "NONE"
        private set
    var registryNo: String = ""
        private set
    var spellingNote: String = ""
        private set
    var photoStored: Boolean = false
        private set
    var checkedAt: Long = 0L
        private set
    private var lastRejectedReason: String = ""

    // Step 1 quiet helper views
    private val btnStep1Helper: View? = activity.findViewById(R.id.btnPsaStep1Helper)
    private val frameStep1IconBg: View? = activity.findViewById(R.id.framePsaStep1IconBg)
    private val ivStep1Icon: ImageView? = activity.findViewById(R.id.ivPsaStep1Icon)
    private val tvStep1Kicker: TextView? = activity.findViewById(R.id.tvPsaStep1Kicker)
    private val tvStep1Title: TextView? = activity.findViewById(R.id.tvPsaStep1Title)
    private val tvStep1Sub: TextView? = activity.findViewById(R.id.tvPsaStep1Sub)

    // Step 3 inline guard views
    private val cardGuard: View? = activity.findViewById(R.id.cardPsaInlineGuard)
    private val tvGuardTitle: TextView? = activity.findViewById(R.id.tvInlineGuardTitle)
    private val tvGuardTag: TextView? = activity.findViewById(R.id.tvInlineGuardTag)
    private val tvGuardBody: TextView? = activity.findViewById(R.id.tvInlineGuardBody)
    private val layoutDiffPair: View? = activity.findViewById(R.id.layoutInlineDiffPair)
    private val layoutChoices: View? = activity.findViewById(R.id.layoutInlineChoices)
    private val tvAttachedDocStatus: TextView? = activity.findViewById(R.id.tvAttachedDocStatus)

    init {
        btnStep1Helper?.setOnClickListener { onOpenScanner() }
        refreshUi(animate = false)
    }

    fun populateFromPerson(person: Person) {
        verificationStatus = person.birthCertVerificationStatus.trim().ifEmpty { "NONE" }
        registryNo = person.birthCertRegistryNo.trim()
        spellingNote = person.birthCertSpellingNote.trim()
        photoStored = person.birthCertPhotoStored
        checkedAt = person.birthCertCheckedAt
        lastRejectedReason = ""
        refreshUi(animate = false)
    }

    fun applyScanResult(result: PsaBirthCertScannerController.PsaScanResult) {
        when (result.verificationStatus) {
            "VERIFIED_EXACT", "VERIFIED_TYPO_KEPT", "VERIFIED_TYPO_ADOPTED" -> {
                verificationStatus = result.verificationStatus
                registryNo = result.parsed.registryNumber.trim()
                spellingNote = result.spellingNote.trim()
                photoStored = result.keepPhotoCopy
                checkedAt = System.currentTimeMillis()
                lastRejectedReason = ""
            }
            "WRONG_PSA_FORM" -> {
                if (!isVerified()) {
                    verificationStatus = "NONE"
                    lastRejectedReason = "WRONG_PSA_FORM"
                }
            }
            "PARTIAL_UNVERIFIED" -> {
                if (!isVerified()) {
                    verificationStatus = "NONE"
                    lastRejectedReason = "PARTIAL_UNVERIFIED"
                }
            }
            "NOT_FORM_102" -> {
                if (!isVerified()) {
                    verificationStatus = "NONE"
                    lastRejectedReason = "NOT_FORM_102"
                }
            }
            "HARD_MISMATCH" -> {
                if (!isVerified()) {
                    verificationStatus = "NONE"
                    lastRejectedReason = "HARD_MISMATCH"
                }
            }
        }
        refreshUi(animate = true)
    }

    fun applyTo(person: Person): Person {
        return person.copy(
            birthCertVerificationStatus = verificationStatus.ifBlank { "NONE" },
            birthCertRegistryNo = registryNo.trim(),
            birthCertSpellingNote = spellingNote.trim(),
            birthCertPhotoStored = photoStored,
            birthCertCheckedAt = checkedAt
        )
    }

    fun isVerified(): Boolean {
        val norm = verificationStatus.uppercase()
        return norm == "VERIFIED_EXACT" || norm == "VERIFIED_TYPO_KEPT" || norm == "VERIFIED_TYPO_ADOPTED"
    }

    fun refreshUi(animate: Boolean = false) {
        val verified = isVerified()

        // 1. Step 1 Quiet Optional Helper
        if (verified) {
            frameStep1IconBg?.setBackgroundResource(R.drawable.bg_psa_circle_sage)
            ivStep1Icon?.setImageResource(R.drawable.ic_kt_check)
            ivStep1Icon?.setColorFilter(ContextCompat.getColor(activity, R.color.psa_sage))
            tvStep1Kicker?.text = "BIRTH CERTIFICATE REFERENCE READY"
            tvStep1Title?.text = if (verificationStatus == "VERIFIED_TYPO_KEPT") {
                "Verified · Clerical Spelling Note Saved"
            } else {
                "Birth Certificate Checked Offline"
            }
            tvStep1Sub?.text = if (photoStored) {
                "Tap to re-scan · Archival copy will be saved in Proof Documents"
            } else {
                "Tap to re-scan · Zero photo stored (Privacy Mode)"
            }
        } else {
            frameStep1IconBg?.setBackgroundResource(R.drawable.bg_ledger_circle_idle)
            ivStep1Icon?.setImageResource(R.drawable.ic_kt_photo)
            ivStep1Icon?.clearColorFilter()
            tvStep1Kicker?.text = "OPTIONAL TIME-SAVER"
            tvStep1Title?.text = "Have a birth certificate? Auto-fill (Opt.)"
            tvStep1Sub?.text = "Skip anytime · Reads offline on phone, no copy stored by default"
        }

        // 2. Step 3 Inline Guard & Supporting Record Status
        layoutDiffPair?.visibility = View.GONE
        layoutChoices?.visibility = View.GONE

        when {
            verified -> {
                cardGuard?.visibility = View.VISIBLE
                cardGuard?.setBackgroundResource(R.drawable.bg_psa_guard_sage)
                tvGuardTitle?.text = "Core Identity Matched (Form 102)"
                tvGuardTag?.text = "Verified"
                tvGuardTag?.setTextColor(ContextCompat.getColor(activity, R.color.psa_sage))
                tvGuardTag?.setBackgroundResource(R.drawable.bg_psa_pill_sage)

                val bodyParts = mutableListOf(
                    "Name, Sex, and Birth Date align with the PSA Birth Certificate reference."
                )
                if (spellingNote.isNotEmpty()) {
                    bodyParts.add(spellingNote)
                }
                bodyParts.add(
                    if (photoStored) "Archival copy attached to Proof Documents."
                    else "Zero photo stored — checked offline on device only."
                )
                tvGuardBody?.text = bodyParts.joinToString(" ")

                tvAttachedDocStatus?.text = when (verificationStatus) {
                    "VERIFIED_TYPO_KEPT" -> "Verified · Spelling Note Saved"
                    else -> "Birth Certificate Checked · Verified"
                }
                if (animate && cardGuard != null) PsaFormFieldAnimator.animateCardEntrance(cardGuard)
            }

            lastRejectedReason == "WRONG_PSA_FORM" -> {
                cardGuard?.visibility = View.VISIBLE
                cardGuard?.setBackgroundResource(R.drawable.bg_psa_guard_danger)
                tvGuardTitle?.text = "Wrong PSA Document Type"
                tvGuardTag?.text = "Not Verified"
                tvGuardTag?.setTextColor(ContextCompat.getColor(activity, R.color.psa_danger))
                tvGuardTag?.setBackgroundResource(R.drawable.bg_psa_pill_danger)
                tvGuardBody?.text = "That looks like a Marriage Certificate (Form 97), Death Certificate (Form 103), or CENOMAR instead of a Birth Certificate (Form 102). You can attach it as an archival proof file or scan a Birth Certificate."
                tvAttachedDocStatus?.text = "Not a Birth Certificate (Form 102)"
                if (animate && cardGuard != null) PsaFormFieldAnimator.animateCardEntrance(cardGuard)
            }

            lastRejectedReason == "PARTIAL_UNVERIFIED" -> {
                cardGuard?.visibility = View.VISIBLE
                cardGuard?.setBackgroundResource(R.drawable.bg_psa_guard_warn)
                tvGuardTitle?.text = "Partial Read · Self-Entered"
                tvGuardTag?.text = "Not Verified"
                tvGuardTag?.setTextColor(ContextCompat.getColor(activity, R.color.psa_warn))
                tvGuardTag?.setBackgroundResource(R.drawable.bg_psa_pill_warn)
                tvGuardBody?.text = "Readable details (such as sex, birth date, or birth place) were filled from the PSA Form 102 copy, but the child's name was redacted or too faint to read—so this profile stays Self-Entered until a clear unredacted copy is checked."
                tvAttachedDocStatus?.text = "Partial Read · Enter Name Manually"
                if (animate && cardGuard != null) PsaFormFieldAnimator.animateCardEntrance(cardGuard)
            }

            lastRejectedReason == "NOT_FORM_102" -> {
                cardGuard?.visibility = View.VISIBLE
                cardGuard?.setBackgroundResource(R.drawable.bg_psa_guard_danger)
                tvGuardTitle?.text = "Not a PSA Birth Certificate"
                tvGuardTag?.text = "Not Verified"
                tvGuardTag?.setTextColor(ContextCompat.getColor(activity, R.color.psa_danger))
                tvGuardTag?.setBackgroundResource(R.drawable.bg_psa_pill_danger)
                tvGuardBody?.text = "No Municipal Form No. 102 headers were found in that photo. You can still save this relative normally as Self-Entered, or scan a real birth certificate."
                tvAttachedDocStatus?.text = "Upload Not Recognized as Birth Certificate"
                if (animate && cardGuard != null) PsaFormFieldAnimator.animateCardEntrance(cardGuard)
            }

            lastRejectedReason == "HARD_MISMATCH" -> {
                cardGuard?.visibility = View.VISIBLE
                cardGuard?.setBackgroundResource(R.drawable.bg_psa_guard_danger)
                tvGuardTitle?.text = "Different Person or Birth Date"
                tvGuardTag?.text = "Not Verified"
                tvGuardTag?.setTextColor(ContextCompat.getColor(activity, R.color.psa_danger))
                tvGuardTag?.setBackgroundResource(R.drawable.bg_psa_pill_danger)
                tvGuardBody?.text = "That Form 102 certificate did not match this relative's core identity, so verification was blocked safely. You can still save normally as Self-Entered."
                tvAttachedDocStatus?.text = "Certificate Did Not Match This Member"
                if (animate && cardGuard != null) PsaFormFieldAnimator.animateCardEntrance(cardGuard)
            }

            else -> {
                cardGuard?.visibility = View.GONE
            }
        }
    }
}
