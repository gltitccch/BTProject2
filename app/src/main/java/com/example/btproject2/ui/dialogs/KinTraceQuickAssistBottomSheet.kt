package com.example.btproject2.ui.dialogs

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.education.EducationalContentRepository
import com.example.btproject2.education.EducationalContentRepository.QuickAssistContext
import com.example.btproject2.ui.activities.HomeActivity
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceSpotlightManager
import com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey
import com.example.btproject2.utils.TreePreferences
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * Style C Universal Guide Drawer: provides a clickable top-to-bottom Screen Step Map,
 * instant Step-by-Step Guide launch, plain-English tips, and Philippine family rule notes
 * across all 5 main tabs and every nested screen inside KinTrace.
 */
class KinTraceQuickAssistBottomSheet : BottomSheetDialogFragment() {

    private var assistContext: QuickAssistContext = QuickAssistContext.HOME_DASHBOARD

    companion object {
        private const val ARG_CONTEXT = "arg_quick_assist_context"

        fun newInstance(context: QuickAssistContext): KinTraceQuickAssistBottomSheet {
            return KinTraceQuickAssistBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_CONTEXT, context.name)
                }
            }
        }

        fun show(activity: androidx.fragment.app.FragmentActivity, context: QuickAssistContext) {
            newInstance(context).show(activity.supportFragmentManager, "KinTraceQuickAssist")
        }

        fun mapContextToTutorialKey(
            assistContext: QuickAssistContext,
            activeTreeId: String
        ): TutorialFeatureKey? {
            return when (assistContext) {
                QuickAssistContext.HOME_DASHBOARD -> {
                    if (activeTreeId.isEmpty()) TutorialFeatureKey.HOME_STAGE1_EMPTY
                    else TutorialFeatureKey.HOME_STAGE2_DASHBOARD
                }
                QuickAssistContext.TREE_HUB -> TutorialFeatureKey.TREE_HUB
                QuickAssistContext.LEARN_HUB -> TutorialFeatureKey.LEARN_HUB
                QuickAssistContext.MANAGE_VAULT -> TutorialFeatureKey.MANAGE_VAULT
                QuickAssistContext.PEDIGREE_FAN_CHART -> TutorialFeatureKey.FAMILY_TREE_PEDIGREE
                QuickAssistContext.FAN_CHART -> TutorialFeatureKey.FAN_CHART
                QuickAssistContext.CANVAS -> TutorialFeatureKey.INTERACTIVE_TREE
                QuickAssistContext.TRACE -> TutorialFeatureKey.TRACE_BLOODLINE
                QuickAssistContext.RELATIONSHIP_REPORT -> TutorialFeatureKey.RELATIONSHIP_REPORT
                QuickAssistContext.RELATIONSHIP_PATH -> TutorialFeatureKey.RELATIONSHIP_PATH
                QuickAssistContext.ADD_MEMBER,
                QuickAssistContext.EDIT_MEMBER -> TutorialFeatureKey.ADD_MEMBER
                QuickAssistContext.RECORDS -> TutorialFeatureKey.FAMILY_RECORDS
                QuickAssistContext.MERGE_BRANCHES -> TutorialFeatureKey.MERGE_CLAN_SPACE
                QuickAssistContext.PRIVACY_CONTROLS -> TutorialFeatureKey.PRIVACY_CONTROLS
                QuickAssistContext.TREE_AUDIT -> TutorialFeatureKey.TREE_HEALTH
                QuickAssistContext.EXPORT_TREE -> TutorialFeatureKey.EXPORT_TREE
                QuickAssistContext.INSIGHTS -> TutorialFeatureKey.FAMILY_INSIGHTS
                QuickAssistContext.CREATE_TREE -> TutorialFeatureKey.CREATE_TREE
                QuickAssistContext.JOIN_TREE -> TutorialFeatureKey.JOIN_TREE
                QuickAssistContext.KIN_ACADEMY -> TutorialFeatureKey.KIN_ACADEMY
                QuickAssistContext.RELATIONSHIP_RULES -> TutorialFeatureKey.RELATIONSHIP_RULES
                QuickAssistContext.KIN_CLASH_HOST -> TutorialFeatureKey.KIN_CLASH_HOST
                QuickAssistContext.KIN_CLASH_PLAYER -> TutorialFeatureKey.KIN_CLASH_PLAYER
                QuickAssistContext.VAULT_PIN -> TutorialFeatureKey.VAULT_PIN
                QuickAssistContext.DELETED_TREES_RECOVERY -> TutorialFeatureKey.DELETED_TREES_RECOVERY
                QuickAssistContext.MEMBER_DETAIL -> TutorialFeatureKey.MEMBER_DETAIL
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val contextName = arguments?.getString(ARG_CONTEXT)
        assistContext = try {
            if (!contextName.isNullOrBlank()) QuickAssistContext.valueOf(contextName)
            else QuickAssistContext.HOME_DASHBOARD
        } catch (_: Exception) {
            QuickAssistContext.HOME_DASHBOARD
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.layout_quick_assist_sheet, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()

        val payload = EducationalContentRepository.getQuickAssistPayload(assistContext)

        val tvTitle = view.findViewById<TextView>(R.id.tvQuickAssistTitle)
        val tvSubtitle = view.findViewById<TextView>(R.id.tvQuickAssistSubtitle)
        val btnClose = view.findViewById<TextView>(R.id.btnQuickAssistClose)
        val layoutStepMapSection = view.findViewById<LinearLayout?>(R.id.layoutScreenStepMapSection)
        val layoutStepMapContainer = view.findViewById<LinearLayout?>(R.id.layoutScreenStepMapContainer)
        val layoutProTips = view.findViewById<LinearLayout>(R.id.layoutProTipsContainer)
        val layoutLegal = view.findViewById<LinearLayout>(R.id.layoutLegalContainer)
        val tvLegalText = view.findViewById<TextView>(R.id.tvLegalGuardrailsText)
        val btnReplaySpotlight = view.findViewById<TextView>(R.id.btnReplaySpotlightTour)
        val btnOpenAcademy = view.findViewById<TextView>(R.id.btnOpenFullAcademy)

        tvTitle.text = payload.title
        tvSubtitle.text = payload.subtitle
        btnOpenAcademy.text = payload.actionCtaText
        AdaptiveLayoutHelper.applySerifHeading(tvTitle)

        // Populate Plain-English Tips using Style C tokens
        layoutProTips.removeAllViews()
        val textPrimaryColor = ContextCompat.getColor(ctx, R.color.pillar_ink)
        val textSecondaryColor = ContextCompat.getColor(ctx, R.color.pillar_ink_2)
        val mutedColor = ContextCompat.getColor(ctx, R.color.pillar_ink_3)
        val copperColor = ContextCompat.getColor(ctx, R.color.pillar_accent)
        val cardBgColor = ContextCompat.getColor(ctx, R.color.pillar_surface_tint)
        val cardBorderColor = ContextCompat.getColor(ctx, R.color.pillar_border_hair)
        val numBgColor = ContextCompat.getColor(ctx, R.color.pillar_accent_soft)
        val density = resources.displayMetrics.density

        for ((index, tip) in payload.proTips.withIndex()) {
            val rowCard = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dpToPx(12), dpToPx(10), dpToPx(12), dpToPx(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (index > 0) topMargin = dpToPx(7)
                }
                background = GradientDrawable().apply {
                    cornerRadius = 13f * density
                    setColor(cardBgColor)
                    setStroke(dpToPx(1), cardBorderColor)
                }
            }

            val numBadge = TextView(ctx).apply {
                text = "%02d".format(index + 1)
                textSize = 10f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(copperColor)
                setPadding(dpToPx(6), dpToPx(2), dpToPx(6), dpToPx(2))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    rightMargin = dpToPx(10)
                    topMargin = dpToPx(1)
                }
                background = GradientDrawable().apply {
                    cornerRadius = 6f * density
                    setColor(numBgColor)
                }
            }

            val spannableTip = SpannableString(tip)
            val colonIdx = tip.indexOf(':')
            if (colonIdx > 0) {
                spannableTip.setSpan(
                    StyleSpan(Typeface.BOLD),
                    0,
                    colonIdx + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }

            val tipText = TextView(ctx).apply {
                text = spannableTip
                textSize = 11.8f
                setTextColor(textSecondaryColor)
                setLineSpacing(dpToPx(2).toFloat(), 1.0f)
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1.0f
                )
            }

            rowCard.addView(numBadge)
            rowCard.addView(tipText)
            layoutProTips.addView(rowCard)
        }

        if (!payload.legalGuardrails.isNullOrEmpty()) {
            layoutLegal.visibility = View.VISIBLE
            tvLegalText.text = payload.legalGuardrails.joinToString("\n\n")
        } else {
            layoutLegal.visibility = View.GONE
        }

        btnClose.setOnClickListener { dismiss() }

        val activeTreeId = resolveActiveTreeId()
        val hostActivity = activity
        val effectiveTreeId = if (
            assistContext == QuickAssistContext.HOME_DASHBOARD &&
            hostActivity?.findViewById<View?>(R.id.layoutEmptyState)?.visibility == View.VISIBLE
        ) {
            ""
        } else {
            activeTreeId
        }
        val mappedTutorialKey = mapContextToTutorialKey(assistContext, effectiveTreeId)

        if (mappedTutorialKey != null && hostActivity != null) {
            val steps = KinTraceSpotlightManager.getPresetStepsForActivity(hostActivity, mappedTutorialKey)
            if (steps.isNotEmpty()) {
                btnReplaySpotlight.visibility = View.VISIBLE
                btnReplaySpotlight.text = "Start Step-by-Step Guide (${steps.size} Steps)"
                btnReplaySpotlight.setOnClickListener {
                    launchTourAtStep(hostActivity, mappedTutorialKey, 0)
                }

                // Populate Tap-Any-Step Screen Map
                if (layoutStepMapSection != null && layoutStepMapContainer != null) {
                    layoutStepMapContainer.removeAllViews()
                    layoutStepMapSection.visibility = View.VISIBLE

                    for ((idx, step) in steps.withIndex()) {
                        val mapRow = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = android.view.Gravity.CENTER_VERTICAL
                            setPadding(dpToPx(11), dpToPx(9), dpToPx(11), dpToPx(9))
                            isClickable = true
                            isFocusable = true
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply {
                                if (idx > 0) topMargin = dpToPx(6)
                            }
                            background = GradientDrawable().apply {
                                cornerRadius = 12f * density
                                setColor(cardBgColor)
                                setStroke(dpToPx(1), cardBorderColor)
                            }
                            setOnClickListener {
                                launchTourAtStep(hostActivity, mappedTutorialKey, idx)
                            }
                        }

                        val idxTag = TextView(ctx).apply {
                            text = "%02d".format(idx + 1)
                            textSize = 10f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(copperColor)
                            setPadding(dpToPx(6), dpToPx(2), dpToPx(6), dpToPx(2))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply {
                                rightMargin = dpToPx(9)
                            }
                            background = GradientDrawable().apply {
                                cornerRadius = 6f * density
                                setColor(numBgColor)
                            }
                        }

                        val titleCol = LinearLayout(ctx).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(
                                0,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                1.0f
                            )
                        }

                        val tvStepName = TextView(ctx).apply {
                            text = step.title
                            textSize = 12f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(textPrimaryColor)
                        }
                        titleCol.addView(tvStepName)

                        if (step.sectionLabel.isNotBlank()) {
                            val tvSec = TextView(ctx).apply {
                                text = step.sectionLabel
                                textSize = 9.5f
                                setTextColor(mutedColor)
                            }
                            titleCol.addView(tvSec)
                        }

                        val tvArrow = TextView(ctx).apply {
                            text = "›"
                            textSize = 15f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(copperColor)
                            setPadding(dpToPx(6), 0, dpToPx(2), 0)
                        }

                        mapRow.addView(idxTag)
                        mapRow.addView(titleCol)
                        mapRow.addView(tvArrow)
                        layoutStepMapContainer.addView(mapRow)
                    }
                }
            } else {
                btnReplaySpotlight.visibility = View.GONE
                layoutStepMapSection?.visibility = View.GONE
            }
        } else {
            btnReplaySpotlight.visibility = View.GONE
            layoutStepMapSection?.visibility = View.GONE
        }

        // Open full lessons screen
        btnOpenAcademy.setOnClickListener {
            try {
                val clazz = Class.forName("com.example.btproject2.ui.activities.KinAcademyActivity")
                val intent = Intent(ctx, clazz).apply {
                    putExtra("TARGET_MODULE_ID", payload.targetAcademyModuleId)
                    putExtra("TREE_ID", activeTreeId)
                    putExtra("treeId", activeTreeId)
                }
                startActivity(intent)
                dismiss()
            } catch (_: ClassNotFoundException) {
                KinTraceAlert.show(ctx, "Opening Family Lessons")
                dismiss()
            }
        }
    }

    private fun launchTourAtStep(
        hostAct: androidx.fragment.app.FragmentActivity,
        featureKey: TutorialFeatureKey,
        stepIndex: Int
    ) {
        dismiss()
        if (stepIndex == 0 && (featureKey == TutorialFeatureKey.HOME_STAGE2_DASHBOARD ||
            featureKey == TutorialFeatureKey.HOME_STAGE1_EMPTY)
        ) {
            hostAct.findViewById<android.widget.ScrollView?>(R.id.scrollHome)?.scrollTo(0, 0)
        }
        hostAct.window.decorView.postDelayed({
            KinTraceSpotlightManager.showTutorialForced(
                activity = hostAct,
                feature = featureKey,
                startAtStep = stepIndex
            )
        }, 180L)
    }

    private fun resolveActiveTreeId(): String {
        val ctx = requireContext()
        val fromAct = activity?.intent?.getStringExtra("TREE_ID")
            ?: activity?.intent?.getStringExtra("treeId")
        val resolved = fromAct?.takeIf { it.isNotBlank() } ?: TreePreferences.getActiveTreeId(ctx)
        return resolved.orEmpty()
    }

    private fun dpToPx(dp: Int): Int {
        val density = resources.displayMetrics.density
        return (dp * density).toInt()
    }
}
