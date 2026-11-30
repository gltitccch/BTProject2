package com.example.btproject2.ui.navigation

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.ui.activities.CreateTreeActivity
import com.example.btproject2.ui.activities.HomeActivity
import com.example.btproject2.ui.activities.LearnHubActivity
import com.example.btproject2.ui.activities.ManageVaultActivity
import com.example.btproject2.ui.activities.TraceActivity
import com.example.btproject2.ui.activities.TreeHubActivity
import com.example.btproject2.utils.ManagePrivacyBadgeCoordinator
import com.example.btproject2.utils.TreePreferences
import java.util.WeakHashMap

/**
 * Single source of truth coordinator for the Five-Pillar Floating Heritage Island bottom navigation
 * (`Home · Tree · Trace [Center Spotlight] · Learn · Manage`).
 */
object FloatingNavigationCoordinator {

    private val manageBadgeBindings = WeakHashMap<View, ManagePrivacyBadgeCoordinator.BadgeBinding>()

    private fun bindManageTabLiveBadge(navManage: LinearLayout, dotView: View?, treeId: String) {
        if (dotView == null) return
        manageBadgeBindings.remove(navManage)?.release()
        val binding = ManagePrivacyBadgeCoordinator.bind(treeId, listOf(dotView))
        if (binding != null) {
            manageBadgeBindings[navManage] = binding
            navManage.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}
                override fun onViewDetachedFromWindow(v: View) {
                    manageBadgeBindings.remove(v)?.release()
                    v.removeOnAttachStateChangeListener(this)
                }
            })
        }
    }

    enum class NavTab {
        HOME, TREE, TRACE, LEARN, MANAGE, PROFILE
    }

    fun setup(
        activity: Activity,
        activeTab: NavTab,
        treeIdProvider: () -> String = { TreePreferences.getActiveTreeId(activity) },
        onProfileClicked: (() -> Unit)? = null,
        onLockedTabTapped: ((NavTab, View) -> Unit)? = null
    ) {
        val navHome = activity.findViewById<LinearLayout?>(R.id.navHome) ?: return
        val navTree = activity.findViewById<LinearLayout?>(R.id.navTree) ?: return
        val navTrace = activity.findViewById<LinearLayout?>(R.id.navTrace) ?: return
        val navLearn = activity.findViewById<LinearLayout?>(R.id.navLearn) ?: return
        val navManage = activity.findViewById<LinearLayout?>(R.id.navManage) ?: return
        val viewNavTraceHalo = activity.findViewById<View?>(R.id.viewNavTraceHalo)

        val islandNavBar = activity.findViewById<View?>(R.id.islandNavBar)
        com.example.btproject2.utils.AdaptiveLayoutHelper.applyAdaptiveIslandWidth(islandNavBar)

        val ivNavHome = activity.findViewById<ImageView?>(R.id.ivNavHome)
        val tvNavHome = activity.findViewById<TextView?>(R.id.tvNavHome)

        val ivNavTree = activity.findViewById<ImageView?>(R.id.ivNavTree)
        val tvNavTree = activity.findViewById<TextView?>(R.id.tvNavTree)

        val ivNavTrace = activity.findViewById<ImageView?>(R.id.ivNavTrace)
        val tvNavTrace = activity.findViewById<TextView?>(R.id.tvNavTrace)

        val ivNavLearn = activity.findViewById<ImageView?>(R.id.ivNavLearn)
        val tvNavLearn = activity.findViewById<TextView?>(R.id.tvNavLearn)

        val ivNavManage = activity.findViewById<ImageView?>(R.id.ivNavManage)
        val tvNavManage = activity.findViewById<TextView?>(R.id.tvNavManage)
        val viewNavManageDot = activity.findViewById<View?>(R.id.viewNavManageDot)

        // Automatically keep Manage tab green/urgent indicator dot synced across all 5 pillars
        bindManageTabLiveBadge(navManage, viewNavManageDot, treeIdProvider())

        val activeColor = ContextCompat.getColor(activity, R.color.pillar_accent)
        val inactiveColor = ContextCompat.getColor(activity, R.color.pillar_ink_3)
        val centerActiveFg = ContextCompat.getColor(activity, R.color.pillar_accent_fg)

        fun applySideTabState(
            tabLayout: LinearLayout,
            iconView: ImageView?,
            textView: TextView?,
            isActive: Boolean
        ) {
            if (isActive) {
                tabLayout.setBackgroundResource(R.drawable.bg_pillar_nav_active_pill)
                iconView?.imageTintList = ColorStateList.valueOf(activeColor)
                textView?.setTextColor(activeColor)
                textView?.setTypeface(null, Typeface.BOLD)
            } else {
                tabLayout.background = null
                iconView?.imageTintList = ColorStateList.valueOf(inactiveColor)
                textView?.setTextColor(inactiveColor)
                textView?.setTypeface(null, Typeface.NORMAL)
            }
        }

        val effectiveManageActive = (activeTab == NavTab.MANAGE || activeTab == NavTab.PROFILE)
        applySideTabState(navHome, ivNavHome, tvNavHome, activeTab == NavTab.HOME)
        applySideTabState(navTree, ivNavTree, tvNavTree, activeTab == NavTab.TREE)
        applySideTabState(navLearn, ivNavLearn, tvNavLearn, activeTab == NavTab.LEARN)
        applySideTabState(navManage, ivNavManage, tvNavManage, effectiveManageActive)

        // Center Spotlight TRACE Medallion
        val traceActive = (activeTab == NavTab.TRACE)
        (viewNavTraceHalo?.tag as? AnimatorSet)?.cancel()
        if (traceActive) {
            navTrace.setBackgroundResource(R.drawable.bg_pillar_nav_center_active)
            ivNavTrace?.imageTintList = ColorStateList.valueOf(centerActiveFg)
            tvNavTrace?.setTextColor(centerActiveFg)
            viewNavTraceHalo?.let { halo ->
                halo.visibility = View.VISIBLE
                halo.scaleX = 1f
                halo.scaleY = 1f
                halo.alpha = 0.55f
                val sx = ObjectAnimator.ofFloat(halo, View.SCALE_X, 1f, 1.38f).apply {
                    repeatCount = ValueAnimator.INFINITE
                    duration = 2400L
                    interpolator = DecelerateInterpolator()
                }
                val sy = ObjectAnimator.ofFloat(halo, View.SCALE_Y, 1f, 1.38f).apply {
                    repeatCount = ValueAnimator.INFINITE
                    duration = 2400L
                    interpolator = DecelerateInterpolator()
                }
                val al = ObjectAnimator.ofFloat(halo, View.ALPHA, 0.55f, 0f).apply {
                    repeatCount = ValueAnimator.INFINITE
                    duration = 2400L
                    interpolator = DecelerateInterpolator()
                }
                val set = AnimatorSet().apply {
                    playTogether(sx, sy, al)
                    start()
                }
                halo.tag = set
            }
        } else {
            navTrace.setBackgroundResource(R.drawable.bg_pillar_nav_center_inactive)
            ivNavTrace?.imageTintList = ColorStateList.valueOf(activeColor)
            tvNavTrace?.setTextColor(activeColor)
            viewNavTraceHalo?.visibility = View.GONE
        }

        fun pulseAndRun(view: View, action: () -> Unit) {
            view.animate()
                .scaleX(0.92f)
                .scaleY(0.92f)
                .setDuration(70L)
                .withEndAction {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                    action()
                }
                .start()
        }

        navHome.setOnClickListener {
            if (activeTab != NavTab.HOME) {
                pulseAndRun(navHome) {
                    val intent = Intent(activity, HomeActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    }
                    activity.startActivity(intent)
                    activity.overridePendingTransition(0, 0)
                }
            }
        }

        navTree.setOnClickListener {
            if (activeTab != NavTab.TREE) {
                pulseAndRun(navTree) {
                    val treeId = treeIdProvider()
                    if (treeId.isNotEmpty()) {
                        val intent = Intent(activity, TreeHubActivity::class.java).apply {
                            putExtra("TREE_ID", treeId)
                            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        }
                        activity.startActivity(intent)
                        activity.overridePendingTransition(0, 0)
                    } else if (onLockedTabTapped != null) {
                        onLockedTabTapped.invoke(NavTab.TREE, navTree)
                    } else {
                        activity.startActivity(Intent(activity, CreateTreeActivity::class.java))
                    }
                }
            }
        }

        navTrace.setOnClickListener {
            if (activeTab != NavTab.TRACE) {
                pulseAndRun(navTrace) {
                    val treeId = treeIdProvider()
                    if (treeId.isEmpty() && onLockedTabTapped != null) {
                        onLockedTabTapped.invoke(NavTab.TRACE, navTrace)
                    } else {
                        val intent = Intent(activity, TraceActivity::class.java).apply {
                            if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
                            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        }
                        activity.startActivity(intent)
                        activity.overridePendingTransition(0, 0)
                    }
                }
            }
        }

        navLearn.setOnClickListener {
            if (activeTab != NavTab.LEARN) {
                pulseAndRun(navLearn) {
                    val treeId = treeIdProvider()
                    val intent = Intent(activity, LearnHubActivity::class.java).apply {
                        if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
                        flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    }
                    activity.startActivity(intent)
                    activity.overridePendingTransition(0, 0)
                }
            }
        }

        navManage.setOnClickListener {
            if (!effectiveManageActive) {
                pulseAndRun(navManage) {
                    val treeId = treeIdProvider()
                    if (treeId.isNotEmpty()) {
                        val intent = Intent(activity, ManageVaultActivity::class.java).apply {
                            putExtra("TREE_ID", treeId)
                            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        }
                        activity.startActivity(intent)
                        activity.overridePendingTransition(0, 0)
                    } else if (onLockedTabTapped != null) {
                        onLockedTabTapped.invoke(NavTab.MANAGE, navManage)
                    } else if (onProfileClicked == null) {
                        val intent = Intent(activity, ManageVaultActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        }
                        activity.startActivity(intent)
                        activity.overridePendingTransition(0, 0)
                    } else {
                        onProfileClicked.invoke()
                    }
                }
            }
        }
    }

    /**
     * Compatibility stub retained for callers that previously toggled the retired center Guide Crest.
     * Guided Tour now lives cleanly in the top-right utility toolbar (`btnGuidedTour`).
     */
    fun updateGuideCrestVisibility(@Suppress("UNUSED_PARAMETER") activity: Activity) {
        // Intentionally no-op under the Five-Pillar bottom bar (Trace occupies center spotlight).
    }

    /**
     * Binds and renders network connectivity status in the floating dock pill (Placement 2)
     * positioned directly above the floating navigation island.
     */
    fun updateNetworkState(
        activity: Activity,
        state: com.example.btproject2.utils.NetworkStateMonitor.NetworkState,
        onRetryClicked: (() -> Unit)? = null
    ) {
        val dock = activity.findViewById<View?>(R.id.dockNetworkStatus) ?: return
        val tvIcon = activity.findViewById<TextView?>(R.id.tvNetworkDockIcon)
        val tvMessage = activity.findViewById<TextView?>(R.id.tvNetworkDockMessage)
        val btnRetry = activity.findViewById<TextView?>(R.id.btnNetworkDockRetry)

        activity.runOnUiThread {
            when (state) {
                com.example.btproject2.utils.NetworkStateMonitor.NetworkState.OFFLINE -> {
                    dock.visibility = View.VISIBLE
                    dock.setBackgroundResource(R.drawable.bg_network_dock_offline)
                    tvIcon?.text = "📡"
                    tvMessage?.text = "Offline Mode · Local Archive"
                    tvMessage?.setTextColor(Color.parseColor("#FED7AA"))
                    btnRetry?.visibility = View.VISIBLE
                    btnRetry?.setOnClickListener { onRetryClicked?.invoke() }
                }
                com.example.btproject2.utils.NetworkStateMonitor.NetworkState.WEAK -> {
                    dock.visibility = View.VISIBLE
                    dock.setBackgroundResource(R.drawable.bg_network_dock_weak)
                    tvIcon?.text = "🟡"
                    tvMessage?.text = "Weak Connection · Syncing..."
                    tvMessage?.setTextColor(Color.parseColor("#FEF08A"))
                    btnRetry?.visibility = View.GONE
                }
                com.example.btproject2.utils.NetworkStateMonitor.NetworkState.ONLINE -> {
                    if (dock.visibility == View.VISIBLE) {
                        dock.setBackgroundResource(R.drawable.bg_network_dock_restored)
                        tvIcon?.text = "🟢"
                        tvMessage?.text = "Back Online · Tree Synced"
                        tvMessage?.setTextColor(Color.parseColor("#86EFAC"))
                        btnRetry?.visibility = View.GONE
                        dock.postDelayed({
                            dock.visibility = View.GONE
                        }, 2500L)
                    } else {
                        dock.visibility = View.GONE
                    }
                }
            }
        }
    }
}
