package com.example.btproject2.ui.dialogs

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.utils.EmailPrivacyMasker
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * Dedicated Account Security & Privacy sub-sheet launched from ClanProfileBottomSheet.
 * Isolates permanent account deletion inside a collapsed-by-default Danger Zone drawer
 * so users cannot accidentally trigger account deletion while signing out or viewing their profile.
 */
class AccountSecurityBottomSheet : BottomSheetDialogFragment() {

    var maskedEmail: String = ""
    var isEmailVerified: Boolean = true
    var onRequestChangePassword: (() -> Unit)? = null
    var onRequestResetEmail: (() -> Unit)? = null
    var onRequestDeleteAccount: (() -> Unit)? = null

    private var isDangerZoneExpanded = false

    companion object {
        const val TAG = "AccountSecurityBottomSheet"

        fun newInstance(rawEmail: String?, isVerified: Boolean): AccountSecurityBottomSheet {
            return AccountSecurityBottomSheet().apply {
                maskedEmail = EmailPrivacyMasker.mask(rawEmail)
                isEmailVerified = isVerified
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.layout_account_security_sheet, container, false)
    }

    override fun onStart() {
        super.onStart()
        val dialog = dialog as? BottomSheetDialog
        val bottomSheet = dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        bottomSheet?.setBackgroundColor(Color.TRANSPARENT)
        bottomSheet?.let {
            val behavior = BottomSheetBehavior.from(it)
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            behavior.skipCollapsed = true
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val btnBack = view.findViewById<View>(R.id.btnSecurityBack)
        val btnDone = view.findViewById<View>(R.id.btnSecurityDone)
        val tvEmail = view.findViewById<TextView>(R.id.tvSecurityMaskedEmail)
        val tvStatusSub = view.findViewById<TextView>(R.id.tvSecurityStatusSubtitle)
        val tvBadge = view.findViewById<TextView>(R.id.tvSecurityBadge)
        val btnChangePassword = view.findViewById<View>(R.id.btnSecurityChangePassword)
        val btnResetEmail = view.findViewById<View>(R.id.btnSecurityResetEmail)
        val btnToggleDanger = view.findViewById<View>(R.id.btnToggleDangerZone)
        val tvChevron = view.findViewById<TextView>(R.id.tvDangerZoneChevron)
        val layoutDangerBody = view.findViewById<View>(R.id.layoutDangerZoneContent)
        val btnDeleteAccount = view.findViewById<View>(R.id.btnSecurityDeleteAccount)

        tvEmail.text = maskedEmail.ifBlank { "Signed-in account" }
        tvStatusSub.text = if (isEmailVerified) {
            "Verified · Password re-check required for sensitive changes"
        } else {
            "Password re-check required for sensitive changes"
        }
        tvBadge.text = if (isEmailVerified) "Protected" else "Active"

        btnBack.setOnClickListener { dismiss() }
        btnDone.setOnClickListener { dismiss() }

        btnChangePassword.setOnClickListener {
            dismiss()
            onRequestChangePassword?.invoke()
        }

        btnResetEmail.setOnClickListener {
            dismiss()
            onRequestResetEmail?.invoke()
        }

        // Danger Zone starts collapsed by default to prevent accidental taps
        layoutDangerBody.visibility = View.GONE
        tvChevron.text = "▸"
        btnToggleDanger.setOnClickListener {
            isDangerZoneExpanded = !isDangerZoneExpanded
            layoutDangerBody.visibility = if (isDangerZoneExpanded) View.VISIBLE else View.GONE
            tvChevron.text = if (isDangerZoneExpanded) "▾" else "▸"
            tvChevron.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (isDangerZoneExpanded) R.color.danger else R.color.dark_subtext
                )
            )
        }

        btnDeleteAccount.setOnClickListener {
            dismiss()
            onRequestDeleteAccount?.invoke()
        }
    }
}
