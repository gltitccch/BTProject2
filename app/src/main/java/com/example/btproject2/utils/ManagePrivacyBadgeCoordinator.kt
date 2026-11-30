package com.example.btproject2.utils

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.models.TreeMember
import com.example.btproject2.utils.TreePrivacyPolicyEngine.ManageBadgeSummary
import com.example.btproject2.utils.TreePrivacyPolicyEngine.ManageIndicatorState
import com.google.firebase.firestore.ListenerRegistration

/**
 * Coordinates the subtle live emerald (or urgent crimson on active 7-day recovery)
 * indicator dot across the Manage navigation tab, Archive Vault shield icon,
 * and Privacy & Access Pending Requests row.
 *
 * Only active for Owners / Co-Owners of the active family tree; clears itself
 * automatically when pending requests reach zero and recovery is inactive.
 */
object ManagePrivacyBadgeCoordinator {

    class BadgeBinding internal constructor(
        private var membersReg: ListenerRegistration?,
        private var privacyReg: ListenerRegistration?,
        private val dotViews: List<View>
    ) {
        fun release() {
            try {
                membersReg?.remove()
            } catch (_: Throwable) {}
            try {
                privacyReg?.remove()
            } catch (_: Throwable) {}
            membersReg = null
            privacyReg = null
            dotViews.forEach { view ->
                (view.tag as? AnimatorSet)?.cancel()
                view.tag = null
            }
        }
    }

    fun bind(
        treeId: String,
        dotViews: List<View?>,
        onSummaryChanged: ((ManageBadgeSummary) -> Unit)? = null
    ): BadgeBinding? {
        val activeDotViews = dotViews.filterNotNull()
        val uid = AuthHelper().getCurrentUserId().orEmpty()
        if (treeId.isBlank() || uid.isBlank()) {
            applyStateToViews(
                ManageBadgeSummary(ManageIndicatorState.NONE, 0, 0, false, 0),
                activeDotViews
            )
            onSummaryChanged?.invoke(ManageBadgeSummary(ManageIndicatorState.NONE, 0, 0, false, 0))
            return null
        }

        val firestore = FirestoreHelper()
        var currentMembers: List<TreeMember> = emptyList()
        var currentPrivacy: PrivacySettings? = null
        var isOwnerOrCoOwner = false

        fun recompute() {
            val summary = if (!isOwnerOrCoOwner) {
                ManageBadgeSummary(ManageIndicatorState.NONE, 0, 0, false, 0)
            } else {
                val pendingJoinCount = currentMembers.count {
                    it.status.equals("Pending_Join", ignoreCase = true) ||
                        it.status.equals("Pending", ignoreCase = true) ||
                        it.role.equals("Pending_Join", ignoreCase = true)
                }
                val pendingUpgradeCount = currentMembers.count {
                    it.status.equals("Role_Upgrade_Pending", ignoreCase = true)
                }
                TreePrivacyPolicyEngine.computeBadgeState(
                    pendingJoinCount = pendingJoinCount,
                    pendingRoleUpgradeCount = pendingUpgradeCount,
                    privacy = currentPrivacy
                )
            }
            applyStateToViews(summary, activeDotViews)
            onSummaryChanged?.invoke(summary)
        }

        val membersReg = firestore.listenToTreeMembersLive(
            treeId = treeId,
            onUpdate = { list ->
                currentMembers = list
                recompute()
            }
        )

        val privacyReg = firestore.listenToPrivacySettings(
            treeId = treeId,
            onUpdate = { privacy ->
                currentPrivacy = privacy
                recompute()
            }
        )

        firestore.getTree(
            treeId = treeId,
            onSuccess = { tree ->
                isOwnerOrCoOwner = tree != null && (
                    tree.ownerId == uid ||
                        tree.coOwnerIds.contains(uid) ||
                        tree.ownerId.isBlank()
                    )
                recompute()
            },
            onFailure = {
                isOwnerOrCoOwner = false
                recompute()
            }
        )

        return BadgeBinding(membersReg, privacyReg, activeDotViews)
    }

    fun applyStateToViews(summary: ManageBadgeSummary, dotViews: List<View>) {
        for (dot in dotViews) {
            (dot.tag as? AnimatorSet)?.cancel()
            dot.tag = null
            when (summary.indicatorState) {
                ManageIndicatorState.NONE -> {
                    dot.visibility = View.GONE
                    dot.scaleX = 1f
                    dot.scaleY = 1f
                    dot.alpha = 1f
                }
                ManageIndicatorState.GREEN_PENDING_REQUESTS -> {
                    dot.setBackgroundResource(R.drawable.bg_live_indicator_green)
                    dot.visibility = View.VISIBLE
                    startSubtlePulse(dot)
                }
                ManageIndicatorState.URGENT_RED_RECOVERY -> {
                    dot.setBackgroundResource(R.drawable.bg_live_indicator_urgent)
                    dot.visibility = View.VISIBLE
                    startSubtlePulse(dot)
                }
            }
        }
    }

    fun applyPrivacyCardRowState(
        summary: ManageBadgeSummary,
        subtitleView: TextView?,
        badgeView: TextView?
    ) {
        if (subtitleView == null && badgeView == null) return
        val ctx = (subtitleView ?: badgeView)?.context ?: return
        when (summary.indicatorState) {
            ManageIndicatorState.NONE -> {
                subtitleView?.text = "Manage editors, viewers & join approvals"
                subtitleView?.setTextColor(ContextCompat.getColor(ctx, R.color.pillar_ink_2))
                badgeView?.visibility = View.GONE
            }
            ManageIndicatorState.GREEN_PENDING_REQUESTS -> {
                val count = summary.totalPendingCount
                subtitleView?.text = if (count == 1) {
                    "1 pending request waiting for review"
                } else {
                    "$count pending requests waiting for review"
                }
                subtitleView?.setTextColor(ContextCompat.getColor(ctx, R.color.pillar_sage))
                badgeView?.text = count.toString()
                badgeView?.setTextColor(ContextCompat.getColor(ctx, R.color.pillar_sage))
                badgeView?.visibility = View.VISIBLE
            }
            ManageIndicatorState.URGENT_RED_RECOVERY -> {
                val days = summary.recoveryRemainingDays
                subtitleView?.text = "Action needed · Recovery requested ($days d left)"
                subtitleView?.setTextColor(ContextCompat.getColor(ctx, R.color.folio_danger))
                badgeView?.text = "Alert"
                badgeView?.setTextColor(ContextCompat.getColor(ctx, R.color.folio_danger))
                badgeView?.visibility = View.VISIBLE
            }
        }
    }

    private fun startSubtlePulse(view: View) {
        val sx = ObjectAnimator.ofFloat(view, View.SCALE_X, 1f, 1.24f).apply {
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            duration = 1200L
        }
        val sy = ObjectAnimator.ofFloat(view, View.SCALE_Y, 1f, 1.24f).apply {
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            duration = 1200L
        }
        val set = AnimatorSet().apply {
            playTogether(sx, sy)
            start()
        }
        view.tag = set
    }
}
