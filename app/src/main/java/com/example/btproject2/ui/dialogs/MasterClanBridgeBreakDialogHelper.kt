package com.example.btproject2.ui.dialogs

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import com.example.btproject2.R
import com.example.btproject2.engine.MasterClanBridgeGuard
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.ui.activities.MergeBranchesActivity
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.ThemePreferences

/**
 * Shared Direction A Heritage Dissolution Bottom Sheet & Keystone Badge helper.
 *
 * Matches the approved interactive prototype 1-to-1 across both Light Linen and Dark Obsidian:
 *  - Shows the exact founding bridge (Marriage Union, Parent + Child, Same Relative, or Sibling Lineage)
 *  - Clearly explains that breaking it deletes the combined Master Clan Tree
 *  - Reassures the user that both original personal trees stay 100% safe and untouched
 *  - Cancel -> closes with zero changes
 *  - Proceed & Delete Clan -> cleanly deletes the Master Clan Tree and returns directly to Clan Merge Space
 */
object MasterClanBridgeBreakDialogHelper {

    fun isDarkTheme(context: Context): Boolean {
        val pref = ThemePreferences.getThemeMode(context)
        return when (pref) {
            ThemePreferences.THEME_DARK -> true
            ThemePreferences.THEME_LIGHT -> false
            else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
    }

    /**
     * Inflates and themes the exact Direction A dissolution warning view (reusable by live dialogs
     * AND visual emulator audit instrumentation tests!).
     */
    fun inflateAndBindSheetView(
        context: Context,
        result: MasterClanBridgeGuard.BridgeBreakResult,
        forceDark: Boolean? = null
    ): View {
        val isDark = forceDark ?: isDarkTheme(context)
        val dp = context.resources.displayMetrics.density
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_master_clan_bridge_break, null)

        val surfaceBg = if (isDark) Color.parseColor("#1B1916") else Color.parseColor("#FFFDF8")
        val surface2Bg = if (isDark) Color.parseColor("#24211D") else Color.parseColor("#EFEAE0")
        val borderColor = if (isDark) Color.parseColor("#332E27") else Color.parseColor("#E2D9C8")
        val inkColor = if (isDark) Color.parseColor("#F2EDE6") else Color.parseColor("#1C1917")
        val dangerBg = if (isDark) Color.parseColor("#2C1214") else Color.parseColor("#FEF2F2")
        val dangerBorder = if (isDark) Color.parseColor("#7F1D1D") else Color.parseColor("#FCA5A5")
        val dangerInk = if (isDark) Color.parseColor("#FCA5A5") else Color.parseColor("#991B1B")
        val dangerBtn = if (isDark) Color.parseColor("#DC2626") else Color.parseColor("#B91C1C")
        val bridgeBg = if (isDark) Color.parseColor("#2D2315") else Color.parseColor("#FEF3C7")
        val bridgeBorder = if (isDark) Color.parseColor("#D98A4E") else Color.parseColor("#D97706")
        val bridgeInk = if (isDark) Color.parseColor("#F6CE9C") else Color.parseColor("#92400E")
        val safeBg = if (isDark) Color.parseColor("#0D261C") else Color.parseColor("#ECFDF5")
        val safeBorder = if (isDark) Color.parseColor("#226B4B") else Color.parseColor("#6EE7B7")
        val safeInk = if (isDark) Color.parseColor("#86EFAC") else Color.parseColor("#065F46")

        fun rounded(fill: Int, stroke: Int? = null, strokeDp: Float = 1f, radiusDp: Float = 12f): GradientDrawable {
            return GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusDp * dp
                setColor(fill)
                if (stroke != null) setStroke((strokeDp * dp).toInt().coerceAtLeast(1), stroke)
            }
        }

        view.findViewById<View>(R.id.cardBridgeBreakSheet).background =
            rounded(surfaceBg, borderColor, strokeDp = 1.5f, radiusDp = 22f)
        view.findViewById<View>(R.id.viewBridgeHandle).background =
            rounded(borderColor, null, radiusDp = 99f)

        val tvIcon = view.findViewById<TextView>(R.id.tvBridgeWarnIcon)
        tvIcon.background = rounded(dangerBg, dangerBorder, strokeDp = 1.5f, radiusDp = 12f)
        tvIcon.setTextColor(dangerInk)

        view.findViewById<TextView>(R.id.tvBridgeWarnTitle).setTextColor(inkColor)
        view.findViewById<TextView>(R.id.tvBridgeWarnSubtitle).setTextColor(dangerInk)

        view.findViewById<View>(R.id.boxBridgeSummary).background =
            rounded(bridgeBg, bridgeBorder, strokeDp = 1f, radiusDp = 12f)
        val tvKicker = view.findViewById<TextView>(R.id.tvBridgeTypeKicker)
        tvKicker.text = result.bridgeTypeLabel
        tvKicker.setTextColor(bridgeInk)
        val tvSummary = view.findViewById<TextView>(R.id.tvBridgePairSummary)
        tvSummary.text = result.bridgeSummary
        tvSummary.setTextColor(bridgeInk)

        val tvBody = view.findViewById<TextView>(R.id.tvBridgeWarnBody)
        tvBody.text = result.explanation
        tvBody.setTextColor(inkColor)

        view.findViewById<View>(R.id.boxPersonalTreesSafe).background =
            rounded(safeBg, safeBorder, strokeDp = 1f, radiusDp = 11f)
        view.findViewById<TextView>(R.id.tvPersonalTreesSafeCheck).setTextColor(safeInk)
        val tvSafeNote = view.findViewById<TextView>(R.id.tvPersonalTreesSafeNote)
        val famNames = result.clanTree.effectiveSourceNames()
        tvSafeNote.text = if (famNames.size >= 2) {
            "Both original personal trees (${famNames[0]} and ${famNames[1]}) remain 100% safe and untouched."
        } else {
            "All original personal family trees remain 100% safe and untouched."
        }
        tvSafeNote.setTextColor(safeInk)

        val btnCancel = view.findViewById<TextView>(R.id.btnBridgeCancel)
        btnCancel.background = rounded(surface2Bg, borderColor, strokeDp = 1f, radiusDp = 12f)
        btnCancel.setTextColor(inkColor)

        val btnProceed = view.findViewById<TextView>(R.id.btnBridgeProceedDelete)
        btnProceed.background = rounded(dangerBtn, null, radiusDp = 12f)
        btnProceed.setTextColor(Color.WHITE)

        return view
    }

    /**
     * Shows the Direction A Master Clan Dissolution confirmation dialog.
     * - Cancel -> closes without changing anything and invokes [onCancelled].
     * - Proceed & Delete Clan -> deletes the Master Clan Tree cleanly, keeps both personal trees safe,
     *   and navigates straight back to [MergeBranchesActivity] (empty state if no other Master Clans remain).
     */
    fun showBridgeBreakSheet(
        activity: Activity,
        result: MasterClanBridgeGuard.BridgeBreakResult,
        firestoreHelper: FirestoreHelper,
        onCancelled: (() -> Unit)? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val contentView = inflateAndBindSheetView(activity, result)
        val dp = activity.resources.displayMetrics.density

        val wrapper = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * dp).toInt(), (14 * dp).toInt(), (14 * dp).toInt(), (18 * dp).toInt())
            addView(
                contentView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val dialog = AppCompatDialog(activity)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(wrapper)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setGravity(Gravity.BOTTOM)
        }

        val btnCancel = contentView.findViewById<TextView>(R.id.btnBridgeCancel)
        val btnProceed = contentView.findViewById<TextView>(R.id.btnBridgeProceedDelete)

        var handled = false
        dialog.setOnCancelListener {
            if (!handled) onCancelled?.invoke()
        }

        btnCancel.setOnClickListener {
            handled = true
            dialog.dismiss()
            onCancelled?.invoke()
        }

        btnProceed.setOnClickListener {
            if (handled) return@setOnClickListener
            handled = true
            dialog.setCancelable(false)
            dialog.setCanceledOnTouchOutside(false)
            btnCancel.isEnabled = false
            btnCancel.alpha = 0.45f
            btnProceed.isEnabled = false
            btnProceed.text = "Deleting Master Clan..."

            firestoreHelper.deleteTree(
                treeId = result.clanTree.id,
                context = activity,
                onSuccess = {
                    activity.runOnUiThread {
                        if (dialog.isShowing) dialog.dismiss()
                        val intent = Intent(activity, MergeBranchesActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(MergeBranchesActivity.EXTRA_DISSOLVED_CLAN_NAME, result.clanTree.name)
                        }
                        activity.startActivity(intent)
                        if (activity !is MergeBranchesActivity) {
                            activity.finish()
                        }
                    }
                },
                onFailure = { err ->
                    activity.runOnUiThread {
                        handled = false
                        dialog.setCancelable(true)
                        dialog.setCanceledOnTouchOutside(true)
                        btnCancel.isEnabled = true
                        btnCancel.alpha = 1f
                        btnProceed.isEnabled = true
                        btnProceed.text = "Proceed & Delete Clan"
                        KinTraceAlert.show(activity, "Could not remove Master Clan: ${err.message}")
                    }
                }
            )
        }

        dialog.show()
    }

    /**
     * Direction A subtle gold keystone pill (`★ Original Clan Union`) placed ONLY on the founding
     * merge bridge link row inside Member Details and Edit Member.
     */
    fun createKeystoneBadge(
        context: Context,
        label: String = "★ Original Clan Union",
        forceDark: Boolean? = null
    ): TextView {
        val isDark = forceDark ?: isDarkTheme(context)
        val dp = context.resources.displayMetrics.density
        val bg = if (isDark) Color.parseColor("#2D2315") else Color.parseColor("#FEF3C7")
        val border = if (isDark) Color.parseColor("#D98A4E") else Color.parseColor("#D97706")
        val ink = if (isDark) Color.parseColor("#F6CE9C") else Color.parseColor("#92400E")
        return TextView(context).apply {
            tag = KEYSTONE_BADGE_TAG
            text = label
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ink)
            setPadding((8 * dp).toInt(), (2.5f * dp).toInt(), (8 * dp).toInt(), (2.5f * dp).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 99f * dp
                setColor(bg)
                setStroke((1f * dp).toInt().coerceAtLeast(1), border)
            }
        }
    }

    const val KEYSTONE_BADGE_TAG = "kintrace_original_clan_union_badge"
}
