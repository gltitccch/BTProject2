package com.example.btproject2.ui.dialogs

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.ui.activities.TreeAuditActivity
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlin.math.roundToInt

/**
 * Calm Heritage bottom sheets for Phase 4 of KinTrace's Global Link Integrity Shield:
 * 1) 1-tap repair guide when broken/missing parent links are detected on a trace.
 * 2) Safe refresh prompt when another family member updated a record concurrently.
 */
object LinkIntegrityShieldDialogs {

    fun showBrokenLinksRepairSheet(
        activity: Activity,
        warnings: List<String>,
        treeId: String,
        onOpenTreeAudit: (() -> Unit)? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).roundToInt()

        val cleanWarnings = warnings.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val dialog = BottomSheetDialog(activity)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.forest_card))
            setPadding(dp(20), dp(18), dp(20), dp(24))
        }

        val badge = TextView(activity).apply {
            text = "FAMILY LINK CHECK"
            textSize = 10.5f
            setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.06f
            setTextColor(ContextCompat.getColor(activity, R.color.warning))
            setBackgroundResource(R.drawable.bg_broken_link_strip)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        root.addView(badge)

        val title = TextView(activity).apply {
            text = "Some family links need a quick fix"
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        root.addView(title)

        val issueCount = cleanWarnings.size.coerceAtLeast(1)
        val subtitle = TextView(activity).apply {
            text = "We spotted $issueCount connection${if (issueCount == 1) "" else "s"} pointing to missing or removed family records. Fixing them keeps tracing accurate."
            textSize = 13.5f
            setTextColor(ContextCompat.getColor(activity, R.color.text_secondary))
            setLineSpacing(0f, 1.25f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        root.addView(subtitle)

        val listCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_broken_link_strip)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val itemsToShow = if (cleanWarnings.isNotEmpty()) cleanWarnings.take(12) else listOf(
            "One or more parent or spouse links point to a member record that is no longer in this tree."
        )
        itemsToShow.forEachIndexed { index, warningText ->
            val rowTv = TextView(activity).apply {
                text = "• $warningText"
                textSize = 13f
                setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
                setLineSpacing(0f, 1.25f)
                if (index < itemsToShow.lastIndex) {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }
            }
            listCard.addView(rowTv)
        }
        if (cleanWarnings.size > 12) {
            val extraTv = TextView(activity).apply {
                text = "+ ${cleanWarnings.size - 12} more items inside Tree Check & Fix"
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(activity, R.color.warning))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            listCard.addView(extraTv)
        }

        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
            addView(listCard)
        }
        root.addView(scroll)

        val primaryBtn = createGoldPrimaryButton(activity, "Open Tree Check & Fix", dp(48), dp(12)) {
            dialog.dismiss()
            if (onOpenTreeAudit != null) {
                onOpenTreeAudit()
            } else {
                val intent = Intent(activity, TreeAuditActivity::class.java).apply {
                    if (treeId.isNotBlank()) putExtra("TREE_ID", treeId)
                }
                activity.startActivity(intent)
            }
        }
        root.addView(primaryBtn)

        val closeBtn = createSecondaryDismissButton(activity, "Close", dp(44), dp(8)) {
            dialog.dismiss()
        }
        root.addView(closeBtn)

        dialog.setContentView(root)
        dialog.show()
    }

    fun showConcurrentConflictSheet(
        activity: Activity,
        message: String,
        onRefreshClicked: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).roundToInt()

        val dialog = BottomSheetDialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(activity, R.color.forest_card))
            setPadding(dp(20), dp(18), dp(20), dp(24))
        }

        val badge = TextView(activity).apply {
            text = "LIVE UPDATE CONFLICT"
            textSize = 10.5f
            setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.06f
            setTextColor(ContextCompat.getColor(activity, R.color.warning))
            setBackgroundResource(R.drawable.bg_broken_link_strip)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        root.addView(badge)

        val title = TextView(activity).apply {
            text = "Someone Else Just Updated This Tree"
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        root.addView(title)

        val detailText = message.trim().ifBlank {
            "Another family member just changed or removed a link while you were editing. Refresh to see the newest tree before saving."
        }
        val bodyCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_broken_link_strip)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }
        val bodyTv = TextView(activity).apply {
            text = detailText
            textSize = 13.5f
            setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
            setLineSpacing(0f, 1.3f)
        }
        val noteTv = TextView(activity).apply {
            text = "Your save was paused safely so older details could not overwrite the newest family changes."
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(activity, R.color.text_secondary))
            setLineSpacing(0f, 1.25f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        bodyCard.addView(bodyTv)
        bodyCard.addView(noteTv)
        root.addView(bodyCard)

        val refreshBtn = createGoldPrimaryButton(activity, "Refresh Latest Tree", dp(48), dp(12)) {
            dialog.dismiss()
            onRefreshClicked()
        }
        root.addView(refreshBtn)

        val cancelBtn = createSecondaryDismissButton(activity, "Cancel", dp(44), dp(8)) {
            dialog.dismiss()
        }
        root.addView(cancelBtn)

        dialog.setContentView(root)
        dialog.show()
    }

    private fun createGoldPrimaryButton(
        activity: Activity,
        label: String,
        minHeightPx: Int,
        cornerRadiusPx: Int,
        onClick: () -> Unit
    ): Button {
        val goldBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusPx.toFloat()
            setColor(ContextCompat.getColor(activity, R.color.gold_accent))
        }
        return Button(activity).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.btn_gold_text))
            background = goldBg
            minimumHeight = minHeightPx
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onClick() }
        }
    }

    private fun createSecondaryDismissButton(
        activity: Activity,
        label: String,
        minHeightPx: Int,
        topMarginPx: Int,
        onClick: () -> Unit
    ): TextView {
        return TextView(activity).apply {
            text = label
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(activity, R.color.text_secondary))
            gravity = Gravity.CENTER
            minimumHeight = minHeightPx
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = topMarginPx }
            setOnClickListener { onClick() }
        }
    }
}
