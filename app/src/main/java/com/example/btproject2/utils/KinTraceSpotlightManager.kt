package com.example.btproject2.utils

import android.app.Activity
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.views.KinTraceSpotlightView
import com.example.btproject2.views.SpotlightStep
import java.lang.ref.WeakReference

/**
 * Central coordinator for the KinTrace Contextual First-Visit Mini-Tutorial System.
 *
 * Manages feature tutorial keys, coordinates with OnboardingPreferences + Cloud Firestore,
 * and provides canonical SpotlightStep presets for all major KinTrace screens:
 * - Home Dashboard (Stage 1 Empty State & Stage 2 Populated Dashboard)
 * - Privacy & RBAC Controls (PrivacyControlsActivity)
 * - Merge Clan Space (MergeBranchesActivity)
 * - Export Tree & Lineage (ExportTreeActivity)
 * - Trace a Bloodline (TraceActivity)
 * - Interactive Tree Canvas (InteractiveTreeActivity)
 * - Tree Health Guard & Guided Helper (TreeAuditActivity)
 * - Add Family Member (AddMemberActivity)
 */
object KinTraceSpotlightManager {

    enum class TutorialFeatureKey(val key: String) {
        HOME_STAGE1_EMPTY("tutorial_home_stage1_empty"),
        HOME_STAGE2_DASHBOARD("tutorial_home_stage2_dashboard"),
        PRIVACY_CONTROLS("tutorial_privacy_controls"),
        MERGE_CLAN_SPACE("tutorial_merge_clan_space"),
        EXPORT_TREE("tutorial_export_tree"),
        TRACE_BLOODLINE("tutorial_trace_bloodline"),
        FAMILY_TREE_PEDIGREE("tutorial_family_tree_pedigree"),
        FAN_CHART("tutorial_fan_chart"),
        INTERACTIVE_TREE("tutorial_interactive_tree"),
        TREE_HEALTH("tutorial_tree_health"),
        ADD_MEMBER("tutorial_add_member"),
        FAMILY_RECORDS("tutorial_family_records"),
        CREATE_TREE("tutorial_create_tree"),
        JOIN_TREE("tutorial_join_tree"),
        FAMILY_INSIGHTS("tutorial_family_insights"),
        ORGANIZE_MODE("tutorial_organize_mode"),
        TREE_HUB("tutorial_tree_hub"),
        LEARN_HUB("tutorial_learn_hub"),
        MANAGE_VAULT("tutorial_manage_vault"),
        RELATIONSHIP_REPORT("tutorial_relationship_report"),
        RELATIONSHIP_PATH("tutorial_relationship_path"),
        KIN_ACADEMY("tutorial_kin_academy"),
        RELATIONSHIP_RULES("tutorial_relationship_rules"),
        KIN_CLASH_HOST("tutorial_kin_clash_host"),
        KIN_CLASH_PLAYER("tutorial_kin_clash_player"),
        VAULT_PIN("tutorial_vault_pin"),
        DELETED_TREES_RECOVERY("tutorial_deleted_trees_recovery"),
        MEMBER_DETAIL("tutorial_member_detail")
    }

    fun getActiveFeatureKey(): TutorialFeatureKey? = activeFeatureKey

    private var activeOverlayRef: WeakReference<KinTraceSpotlightView>? = null
    private var activeActivityRef: WeakReference<Activity>? = null
    private var activeFeatureKey: TutorialFeatureKey? = null
    private val pendingFeatures = mutableSetOf<String>()
    private val pendingRunnables = mutableMapOf<String, Pair<WeakReference<View>, Runnable>>()

    /**
     * Launches the spotlight tutorial for [feature] if the current user has not yet seen it.
     */
    fun showTutorialIfNotSeen(
        activity: Activity,
        feature: TutorialFeatureKey,
        treeId: String? = null,
        steps: List<SpotlightStep>? = null,
        delayMs: Long = 420L,
        dialogProvider: (() -> android.app.Dialog?)? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val resolvedTreeId = if (!treeId.isNullOrBlank()) {
            treeId
        } else {
            activity.intent?.getStringExtra("TREE_ID")
                ?: activity.intent?.getStringExtra("treeId")
                ?: com.example.btproject2.utils.TreePreferences.getActiveTreeId(activity)
        }

        val isViewerUser = (activity as? com.example.btproject2.ui.activities.InteractiveTreeActivity)?.isViewerUser()
            ?: (activity as? com.example.btproject2.ui.activities.FamilyTreeActivity)?.isViewerUser()
            ?: activity.intent?.getBooleanExtra("isViewer", false)
            ?: false
        if (feature == TutorialFeatureKey.ORGANIZE_MODE && isViewerUser) return

        if (OnboardingPreferences.hasSeenTutorial(activity, feature.key, treeId = resolvedTreeId)) return
        if (activeFeatureKey == feature && activeOverlayRef?.get()?.isAttachedToWindow == true) return
        val pendingKey = if (!resolvedTreeId.isNullOrBlank()) "${resolvedTreeId}_${feature.key}" else feature.key
        if (!pendingFeatures.add(pendingKey)) return

        val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content)
        if (contentRoot == null) {
            pendingFeatures.remove(pendingKey)
            return
        }
        val runnable = Runnable {
            pendingFeatures.remove(pendingKey)
            pendingRunnables.remove(pendingKey)
            if (activity.isFinishing || activity.isDestroyed) return@Runnable
            val isViewerUser = (activity as? com.example.btproject2.ui.activities.InteractiveTreeActivity)?.isViewerUser()
            ?: (activity as? com.example.btproject2.ui.activities.FamilyTreeActivity)?.isViewerUser()
            ?: activity.intent?.getBooleanExtra("isViewer", false)
            ?: false
        if (feature == TutorialFeatureKey.ORGANIZE_MODE && isViewerUser) return@Runnable

        if (OnboardingPreferences.hasSeenTutorial(activity, feature.key, treeId = resolvedTreeId)) return@Runnable
            if (activeFeatureKey == feature && activeOverlayRef?.get()?.isAttachedToWindow == true) return@Runnable
            val effectiveDialogProvider = dialogProvider ?: { (activity as? com.example.btproject2.ui.activities.InteractiveTreeActivity)?.getActiveProfileDialog() }
            val resolvedSteps = steps ?: getPresetStepsForActivity(activity, feature)
            showTutorialForced(activity, feature, resolvedTreeId, resolvedSteps, effectiveDialogProvider)
        }
        pendingRunnables[pendingKey] = Pair(WeakReference(contentRoot), runnable)
        contentRoot.postDelayed(runnable, delayMs)
    }

    /**
     * Immediately launches (or replays) the spotlight tutorial for [feature].
     */
    fun showTutorialForced(
        activity: Activity,
        feature: TutorialFeatureKey,
        treeId: String? = null,
        steps: List<SpotlightStep>? = null,
        dialogProvider: (() -> android.app.Dialog?)? = null,
        startAtStep: Int = 0
    ) {
        val resolvedTreeId = if (!treeId.isNullOrBlank()) {
            treeId
        } else {
            activity.intent?.getStringExtra("TREE_ID")
                ?: activity.intent?.getStringExtra("treeId")
                ?: com.example.btproject2.utils.TreePreferences.getActiveTreeId(activity)
        }
        val pendingKey = if (!resolvedTreeId.isNullOrBlank()) "${resolvedTreeId}_${feature.key}" else feature.key
        pendingFeatures.remove(pendingKey)
        val resolvedSteps = steps ?: getPresetStepsForActivity(activity, feature)
        if (activity.isFinishing || activity.isDestroyed || resolvedSteps.isEmpty()) return
        val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content) ?: return

        // Remove any existing active spotlight overlay
        dismissActiveOverlay()

        val effectiveDialogProvider = dialogProvider ?: { (activity as? com.example.btproject2.ui.activities.InteractiveTreeActivity)?.getActiveProfileDialog() }
        val spotlightView = KinTraceSpotlightView(activity)
        spotlightView.activeDialogProvider = effectiveDialogProvider
        contentRoot.addView(
            spotlightView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        spotlightView.bringToFront()
        activeOverlayRef = WeakReference(spotlightView)
        activeActivityRef = WeakReference(activity)
        activeFeatureKey = feature

        // Mark seen cleanly once finished/dismissed (while pendingFeatures stops duplicate popups mid-tour)
        spotlightView.startTour(resolvedSteps, startAtStep) {
            markTutorialCompleted(activity, feature, resolvedTreeId)
            activeOverlayRef = null
            activeActivityRef = null
            activeFeatureKey = null
        }
    }

    fun isTourActive(): Boolean = activeOverlayRef?.get() != null

    fun getActiveSpotlightView(): KinTraceSpotlightView? = activeOverlayRef?.get()

    fun cancelPendingTutorials(feature: TutorialFeatureKey? = null, treeId: String? = null) {
        if (feature == null) {
            pendingRunnables.values.forEach { (viewRef, runnable) ->
                viewRef.get()?.removeCallbacks(runnable)
            }
            pendingRunnables.clear()
            pendingFeatures.clear()
        } else {
            val keyPrefix = if (!treeId.isNullOrBlank()) "${treeId}_${feature.key}" else feature.key
            val keysToRemove = pendingRunnables.keys.filter { it.startsWith(keyPrefix) || it.endsWith(feature.key) }
            keysToRemove.forEach { k ->
                val pair = pendingRunnables.remove(k)
                pair?.first?.get()?.removeCallbacks(pair.second)
                pendingFeatures.remove(k)
            }
        }
    }

    fun dismissActiveOverlay() {
        cancelPendingTutorials()
        try {
            val existing = activeOverlayRef?.get()
            if (existing != null) {
                (existing.parent as? ViewGroup)?.removeView(existing)
            }
        } catch (_: Exception) {}
        activeOverlayRef = null
        activeActivityRef = null
        activeFeatureKey = null
    }

    private fun markTutorialCompleted(activity: Activity, feature: TutorialFeatureKey, treeId: String? = null) {
        OnboardingPreferences.setTutorialSeen(activity, feature.key, true, treeId = treeId)
        try {
            val uid = AuthHelper().getCurrentUserId().orEmpty()
            if (uid.isNotEmpty()) {
                val updatedState = OnboardingPreferences.getOnboardingState(activity, uid)
                FirestoreHelper().saveOnboardingState(uid, updatedState)
            }
        } catch (_: Exception) {}
    }

    /**
     * Canonical step definitions mapped to verified layout resource IDs across KinTrace.
     * All instructions, titles, descriptions, and pro-tips are strictly formulated in
     * simple, friendly Layman's Terms so any family member can immediately understand.
     */
    private enum class FanCutoutType {
        CENTER_HUB,
        GENERATIONS_RINGS,
        FAMILY_WEDGE,
        ALL_CLAN_BUTTON,
        BOTTOM_LEGEND,
        ZOOM_HUD
    }

    private fun getFanChartCutout(
        spotlightView: KinTraceSpotlightView,
        type: FanCutoutType
    ): Pair<RectF, Float>? {
        val root = spotlightView.rootView ?: return null
        val webView = root.findViewById<View>(R.id.webViewFan) ?: return null
        if (!webView.isShown || webView.width == 0 || webView.height == 0) return null

        val targetLoc = IntArray(2)
        val selfLoc = IntArray(2)
        webView.getLocationOnScreen(targetLoc)
        spotlightView.getLocationOnScreen(selfLoc)

        val left = (targetLoc[0] - selfLoc[0]).toFloat()
        val top = (targetLoc[1] - selfLoc[1]).toFloat()
        val w = webView.width.toFloat()
        val h = webView.height.toFloat()
        val density = spotlightView.resources.displayMetrics.density

        val cx = left + w / 2f
        // Center of the Horseshoe fan circle inside WebView canvas
        val cy = top + h * 0.528f

        return when (type) {
            FanCutoutType.CENTER_HUB -> {
                val r = (w * 0.11f).coerceIn(40f * density, 62f * density)
                Pair(RectF(cx - r, cy - r, cx + r, cy + r), r)
            }
            FanCutoutType.GENERATIONS_RINGS -> {
                val rOuter = (w * 0.44f).coerceIn(120f * density, 185f * density)
                val bounds = RectF(
                    (cx - rOuter - 8f * density).coerceAtLeast(left + 8f * density),
                    cy - rOuter - 8f * density,
                    (cx + rOuter + 8f * density).coerceAtMost(left + w - 8f * density),
                    cy + 16f * density
                )
                Pair(bounds, 24f * density)
            }
            FanCutoutType.FAMILY_WEDGE -> {
                val wx = cx - w * 0.18f
                val wy = cy - h * 0.08f
                val r = 32f * density
                Pair(RectF(wx - r, wy - r, wx + r, wy + r), r)
            }
            FanCutoutType.ALL_CLAN_BUTTON -> {
                val pillLeft = left + (w - 169f * density).coerceAtLeast(left + 220f * density)
                val pillRight = left + (w - 88f * density).coerceAtMost(left + w - 80f * density)
                val pillTop = top + 17f * density
                val pillBottom = pillTop + 27f * density
                Pair(RectF(pillLeft, pillTop, pillRight, pillBottom), (pillBottom - pillTop) / 2f)
            }
            FanCutoutType.BOTTOM_LEGEND -> {
                val legH = 34f * density
                val bMargin = 10f * density
                val legBottom = top + h - bMargin
                val legTop = legBottom - legH
                Pair(RectF(left + 12f * density, legTop, left + w - 12f * density, legBottom), 10f * density)
            }
            FanCutoutType.ZOOM_HUD -> {
                val hudW = 145f * density
                val hudH = 34f * density
                val hudBottom = top + h - 56f * density
                val hudTop = hudBottom - hudH
                Pair(RectF(cx - hudW / 2f, hudTop, cx + hudW / 2f, hudBottom), hudH / 2f)
            }
        }
    }

    fun getPresetStepsForActivity(activity: Activity, feature: TutorialFeatureKey): List<SpotlightStep> {
        val isViewer = (activity as? com.example.btproject2.ui.activities.InteractiveTreeActivity)?.isViewerUser()
            ?: (activity as? com.example.btproject2.ui.activities.FamilyTreeActivity)?.isViewerUser()
            ?: activity.intent?.getBooleanExtra("isViewer", false)
            ?: false
        return getPresetSteps(feature, isViewer)
    }

    fun getPresetSteps(feature: TutorialFeatureKey, isViewer: Boolean = false): List<SpotlightStep> {
        return when (feature) {
            TutorialFeatureKey.HOME_STAGE1_EMPTY -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnThemeToggle,
                    sectionLabel = "TOP BAR",
                    title = "Switch Light or Dark Look",
                    description = "Tap this sun or moon button anytime to switch between Warm Parchment by day and Warm Obsidian at night.",
                    proTip = "Tip: Both themes keep text and borders crisp and easy to read."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTour,
                    sectionLabel = "TOP BAR",
                    title = "Your Copper Guide Button",
                    description = "Tap this Guide pill on any screen in KinTrace to open a plain-English summary, jump to any step, or replay the tour.",
                    proTip = "Tip: Every main screen and inside page has this exact same Guide button."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnEmptyCreateTree,
                    sectionLabel = "GETTING STARTED",
                    title = "Start Your Family Tree",
                    description = "Tap here if you are the first person in your family on KinTrace. You confirm your own card first and name your tree in two quick steps.",
                    proTip = "Tip: Everything on your Home dashboard unlocks as soon as your tree is created."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnEmptyJoinTree,
                    sectionLabel = "GETTING STARTED",
                    title = "Join With an Invite Code",
                    description = "Already have a 6-letter code from a relative? Enter it here to connect straight to their existing family tree.",
                    proTip = "Tip: The tree owner approves your request before your account is linked."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardEmptyUnlockCue,
                    sectionLabel = "WHAT UNLOCKS",
                    title = "Preview What Unlocks After Starting",
                    description = "Once you start or join a tree, you unlock the color-coded family chart, bloodline tracer, Philippine marriage rules checker, and printable family book.",
                    proTip = "Tip: Your whole Home stream stays calm and uncluttered with zero extra sidebars."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnEmptyJoinKinClash,
                    sectionLabel = "FAMILY TRIVIA",
                    title = "Join a Live Family Game",
                    description = "Have a game room PIN from a family reunion host? Jump straight into KinClash live trivia right now without needing a tree first.",
                    proTip = "Tip: You can also read all lessons and Filipino family terms right away in Learn."
                ),
                SpotlightStep(
                    targetViewId = R.id.navHome,
                    sectionLabel = "BOTTOM BAR",
                    title = "Home Tab (You Are Here)",
                    description = "Brings you back here to start a tree, join with an invite code, or see your calm family feed once your tree is active.",
                    proTip = "Tip: You only see this 5-button bar tour here on Home so other screens stay short."
                ),
                SpotlightStep(
                    targetViewId = R.id.navTree,
                    sectionLabel = "BOTTOM BAR",
                    title = "Tree Tab (Charts & Health)",
                    description = "Unlocks your Interactive Main Chart, Parent-to-Grandparent Pedigree, Circle Fan Chart, Tree Health Check, and Records List.",
                    proTip = "Tip: Opens inside Tree once you create or join a family tree."
                ),
                SpotlightStep(
                    targetViewId = R.id.navTrace,
                    sectionLabel = "BOTTOM BAR",
                    title = "Center TRACE Button",
                    description = "Always sits in the center so you can check how any two relatives are connected and whether marriage rules allow a union.",
                    proTip = "Tip: Explains every connection in plain everyday words."
                ),
                SpotlightStep(
                    targetViewId = R.id.navLearn,
                    sectionLabel = "BOTTOM BAR",
                    title = "Learn Tab (Guides & Trivia)",
                    description = "Already open today! Explore how shared blood halves each generation, flip Filipino family word cards, read KinAcademy lessons, or play KinClash.",
                    proTip = "Tip: Great for learning family terms before adding relatives."
                ),
                SpotlightStep(
                    targetViewId = R.id.navManage,
                    sectionLabel = "BOTTOM BAR",
                    title = "Manage Tab (Vault & Settings)",
                    description = "Keeps switching trees, joining branches, privacy switches, 30-day recovery, saving PDF/PNG books, and account settings neatly organized.",
                    proTip = "Tip: Tucked away here so your Home feed stays clean."
                )
            )

            TutorialFeatureKey.HOME_STAGE2_DASHBOARD -> listOf(
                SpotlightStep(
                    targetViewId = R.id.tvProfileInitial,
                    sectionLabel = "TOP BAR",
                    title = "Your Profile Seal",
                    description = "Tap your profile circle to view your account details, update your photo, check security settings, or sign out.",
                    proTip = "Tip: The small green dot shows your tree is synced safely to the cloud."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnThemeToggle,
                    sectionLabel = "TOP BAR",
                    title = "Light Parchment & Warm Obsidian",
                    description = "Switch anytime between Light Parchment and Warm Obsidian with one tap while keeping every chart and border crystal clear.",
                    proTip = "Tip: Comfortable for reading both outdoors and at night."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTour,
                    sectionLabel = "TOP BAR",
                    title = "Unified Copper Guide",
                    description = "Tap this Guide pill on any screen to get help for that page, pick any single step to view, or open this guided tour again.",
                    proTip = "Tip: Look for the same copper Guide pill in the top-right corner across the app."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnNotificationBell,
                    sectionLabel = "TOP BAR",
                    title = "Family Alerts & Requests",
                    description = "Check here for join requests from relatives, role updates, or requests to connect two family branches together.",
                    proTip = "Tip: A colored dot shows when something is waiting for your reply."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvTreeTitle,
                    sectionLabel = "ACTIVE TREE",
                    title = "Switch or Start Another Tree",
                    description = "Tap your active tree name pill to switch between family trees, start a new one, or join another branch with an invite code.",
                    proTip = "Tip: You can belong to multiple family trees with different roles in each."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnAddMemberHero,
                    sectionLabel = "QUICK ACTIONS",
                    title = "Add a Relative",
                    description = "Tap here to add a parent, child, husband/wife, or sibling. Both people are automatically linked on both sides.",
                    proTip = "Tip: Built-in safety checks stop impossible links like making a child older than a parent."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnFamilyInsightsHero,
                    sectionLabel = "QUICK ACTIONS",
                    title = "Family Insights & Completeness",
                    description = "See how many relatives are living, how many generations deep your tree goes, and where details are still missing.",
                    proTip = "Tip: Shows an overall tree health score and quick links to fix missing links."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardStorybookStream,
                    sectionLabel = "HOME STREAM",
                    title = "Bloodline Storybook",
                    description = "Browse illustrated chapters showing who shares 50%, 25%, 12.5%, or less shared blood with someone you pick.",
                    proTip = "Tip: Written in simple everyday terms alongside clear family examples."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardRecords,
                    sectionLabel = "HOME STREAM",
                    title = "Family Records Directory",
                    description = "Open a searchable list of everyone in your tree with tabs for people, events, documents, voice memories, and missing gaps.",
                    proTip = "Tip: Living relatives' exact birthdays stay protected by your privacy rules."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardLearnStream,
                    sectionLabel = "HOME STREAM",
                    title = "KinAcademy & Family Trivia",
                    description = "Jump into plain-English lessons on shared blood, flip Filipino family word cards, or host live trivia using people from your own tree.",
                    proTip = "Tip: Also available anytime from the Learn tab below."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardRecentStream,
                    sectionLabel = "HOME STREAM",
                    title = "Recent Trace Checks",
                    description = "Your latest bloodline comparisons stay right here so you can reopen any connection summary with one tap.",
                    proTip = "Tip: Great for revisiting cousin or in-law checks during reunions."
                ),
                SpotlightStep(
                    targetViewId = R.id.navHome,
                    sectionLabel = "BOTTOM BAR",
                    title = "Home Tab (Your Daily Feed)",
                    description = "Shows your active family name, Add Member and Insights buttons, Storybook chapters, Records, and recent trace checks.",
                    proTip = "Tip: Floating bottom buttons are explained here only so inside tabs stay quick."
                ),
                SpotlightStep(
                    targetViewId = R.id.navTree,
                    sectionLabel = "BOTTOM BAR",
                    title = "Tree Tab (Visual Charts & Audits)",
                    description = "Tap to open your Interactive Main Tree, Parent Pedigree, Circle Fan Chart, Tree Health Check, or full Records search.",
                    proTip = "Tip: Choose whichever chart style helps your family spot branches fastest."
                ),
                SpotlightStep(
                    targetViewId = R.id.navTrace,
                    sectionLabel = "BOTTOM BAR",
                    title = "Center TRACE Button",
                    description = "Tap the center Trace button anytime to check how two relatives are related or scan how one person connects to everyone.",
                    proTip = "Tip: Shows shared blood percentage and plain Philippine marriage rules."
                ),
                SpotlightStep(
                    targetViewId = R.id.navLearn,
                    sectionLabel = "BOTTOM BAR",
                    title = "Learn Tab (Guides & Games)",
                    description = "Visit Learn for the Shared Blood Chart, Filipino Family Word Cards, KinAcademy lessons, and live KinClash reunion trivia.",
                    proTip = "Tip: Everything is explained without confusing legal jargon."
                ),
                SpotlightStep(
                    targetViewId = R.id.navManage,
                    sectionLabel = "BOTTOM BAR",
                    title = "Manage Tab (Vault & Exports)",
                    description = "Switch trees, join branches, adjust privacy switches, restore deleted trees, set a Vault PIN, or export a printable PDF book.",
                    proTip = "Tip: Keeps tree settings organized cleanly away from your daily stream."
                )
            )

            TutorialFeatureKey.TREE_HUB -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTourTreeHub,
                    sectionLabel = "TREE HUB",
                    title = "Tree Guide Anytime",
                    description = "Tap Guide whenever you want a quick tour of your visual charts, Tree Health Check, or Records search.",
                    proTip = "Tip: Each chart screen inside also has its own Guide button in the top-right corner."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardOpenInteractiveTree,
                    sectionLabel = "VISUAL CHARTS",
                    title = "Interactive Main Chart",
                    description = "Explore your zoomable family tree canvas with blue circles for men and pink circles for women, tap anyone's details, and organize branches.",
                    proTip = "Tip: Includes quick profile photos, + Child, + Spouse, and custom drag arrangement."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardOpenPedigree,
                    sectionLabel = "VISUAL CHARTS",
                    title = "Ancestor Pedigree View",
                    description = "Read generations cleanly from top to bottom—from original founders down through children and grandchildren.",
                    proTip = "Tip: Ideal when you want a tidy generation-by-generation reading list."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardOpenFanChart,
                    sectionLabel = "VISUAL CHARTS",
                    title = "Circular Fan Chart",
                    description = "See 5 generations branching outward in colorful rings from a chosen center person, great for spotting father and mother lines.",
                    proTip = "Tip: Use the All Clan menu at the top to center the wheel on any relative."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardTreeHealthAudit,
                    sectionLabel = "TOOLS & CHECKS",
                    title = "Family Tree Health Check",
                    description = "Checks your tree for impossible dates, missing parent links, or duplicate records and helps you fix them step by step.",
                    proTip = "Tip: Run a quick check after adding lots of new relatives."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardTreeDirectory,
                    sectionLabel = "TOOLS & CHECKS",
                    title = "Searchable Family Records",
                    description = "Browse every person, milestone, certificate, and voice memory in a fast searchable list across 5 clean tabs.",
                    proTip = "Tip: Fastest way to jump to one person when your tree grows large."
                )
            )

            TutorialFeatureKey.TRACE_BLOODLINE -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnQuickAssistTrace,
                    sectionLabel = "TRACE BLOOD",
                    title = "Trace Help & Quick Map",
                    description = "Tap Guide anytime to jump straight to Check a Pair, One to Everyone, Swap, or Trace Help.",
                    proTip = "Tip: Inside Path View and Relationship Report you will also find their own Guide buttons."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnModeCompare,
                    sectionLabel = "TRACE MODES (1 OF 2)",
                    title = "Mode 1: Check a Pair",
                    description = "Use Check a Pair when you want to test how two specific people are related—for example, whether two partners are close cousins or in-laws.",
                    proTip = "Tip: Checks shared blood, shared ancestors, in-law ties, and Philippine marriage rules.",
                    onStepEnter = {
                        activeActivityRef?.get()?.findViewById<View>(R.id.btnModeCompare)?.performClick()
                    }
                ),
                SpotlightStep(
                    targetViewId = R.id.btnModeRadar,
                    sectionLabel = "TRACE MODES (2 OF 2)",
                    title = "Mode 2: One to Everyone",
                    description = "Switch to One to Everyone to pick just one person and see their exact connection, degree, and shared blood % with every relative in the tree.",
                    proTip = "Tip: Great for family reunions when someone asks 'How am I related to everyone here?'.",
                    onStepEnter = {
                        activeActivityRef?.get()?.findViewById<View>(R.id.btnModeRadar)?.performClick()
                    }
                ),
                SpotlightStep(
                    targetViewId = R.id.cardSelectPersonA,
                    sectionLabel = "CHECK A PAIR",
                    title = "Choose Person A",
                    description = "Tap here to search and select the first family member you want to trace.",
                    proTip = "Tip: Search by first name, surname, or birth year.",
                    onStepEnter = {
                        activeActivityRef?.get()?.findViewById<View>(R.id.btnModeCompare)?.performClick()
                    }
                ),
                SpotlightStep(
                    targetViewId = R.id.btnSwapTracePersons,
                    sectionLabel = "CHECK A PAIR",
                    title = "Swap Person A & Person B",
                    description = "Tap this swap button anytime to flip who you are viewing from—for example, looking from aunt to nephew instead of nephew to aunt.",
                    proTip = "Tip: Helpful when checking symmetrical relationships like Parent-in-Law vs Child-in-Law."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardSelectPersonB,
                    sectionLabel = "CHECK A PAIR",
                    title = "Choose Person B",
                    description = "Tap here to pick the second relative you want to compare against Person A.",
                    proTip = "Tip: Works for both blood relatives and relatives through marriage."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnTrace,
                    sectionLabel = "CHECK A PAIR",
                    title = "Run Relationship Trace",
                    description = "Tap Trace to calculate their plain-English relationship, shared blood percentage, shared ancestor, and whether Philippine law allows marriage.",
                    proTip = "Tip: You can also open the step-by-step animated path or save a PDF summary."
                )
            )

            TutorialFeatureKey.LEARN_HUB -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTourLearnHub,
                    sectionLabel = "LEARN HUB",
                    title = "Learn & Practice Anytime",
                    description = "Tap Guide whenever you want a quick explanation of the Shared Blood Chart, Filipino Family Words, Lessons, or KinClash Trivia.",
                    proTip = "Tip: Every screen inside Learn is written in clear everyday English."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardBloodHalving,
                    sectionLabel = "SHARED BLOOD",
                    title = "How Shared Blood Halves",
                    description = "Each generation divides shared blood in half: 100% with yourself, 50% with parents or siblings, 25% with grandparents or aunts, and 12.5% with first cousins.",
                    proTip = "Tip: Explains why Philippine law counts steps carefully up to 4th degree relatives."
                ),
                SpotlightStep(
                    targetViewId = R.id.layoutLexiconFlipScene,
                    sectionLabel = "FILIPINO TERMS",
                    title = "Tap to Flip Family Word Cards",
                    description = "Tap the card to flip between Filipino terms like Pinsan Buo, Hipag, Bayaw, Balae, or Pamangkin and their everyday meanings—or tap Next Term for another card.",
                    proTip = "Tip: Shows both blood relatives and relatives joined through marriage."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardOpenKinAcademy,
                    sectionLabel = "STUDY LIBRARY",
                    title = "KinAcademy Illustrated Lessons",
                    description = "Open 10 easy lessons covering how to read family charts, shared blood steps, Philippine marriage rules, and saving old documents.",
                    proTip = "Tip: Includes a searchable Filipino family dictionary inside."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardOpenDegreeGuide,
                    sectionLabel = "MARRIAGE RULES",
                    title = "Philippine Marriage Rules Guide",
                    description = "See simple side-by-side examples of which family connections are strictly not allowed to marry under Philippine law and which ones are allowed.",
                    proTip = "Tip: Clearly separates blood steps from in-law ties."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardKinClashHub,
                    sectionLabel = "FAMILY GAME",
                    title = "KinClash Live Family Trivia",
                    description = "Host a live trivia room using questions automatically built from your own tree, or enter a 4-digit PIN to join a game hosted by family.",
                    proTip = "Tip: A fun way for younger relatives to learn who their elders and ancestors are."
                )
            )

            TutorialFeatureKey.MANAGE_VAULT -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTourManageVault,
                    sectionLabel = "MANAGE VAULT",
                    title = "Your Archive Settings Guide",
                    description = "Tap Guide anytime to review how tree switching, connecting branches, privacy switches, recovery, and book printing work.",
                    proTip = "Tip: All settings pages you open from here also have their own Guide pill."
                ),
                SpotlightStep(
                    targetViewId = R.id.vaultCrestRing,
                    sectionLabel = "ACTIVE TREE",
                    title = "Active Tree & Health Ring",
                    description = "Shows which family tree you are currently managing, your role in that tree, and how complete your recorded family details are.",
                    proTip = "Tip: Only tree owners see owner-only controls like deleting the active tree."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardVaultSwitchTree,
                    sectionLabel = "TREE ACTIONS",
                    title = "Switch, Create, or Join a Tree",
                    description = "Change which family tree you are viewing, start a fresh separate family tree, or join a relative's tree using a 6-letter code.",
                    proTip = "Tip: Switching trees updates Home, Tree, Trace, and Records together automatically."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardVaultMerge,
                    sectionLabel = "TREE ACTIONS",
                    title = "Merge Family Branches",
                    description = "Combine your father's and mother's side into a master tree safely without erasing either original tree, or connect with a relative via link code.",
                    proTip = "Tip: Both tree owners must agree before shared branches connect."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardVaultPrivacy,
                    sectionLabel = "PRIVACY & EXPORTS",
                    title = "Privacy Controls & Invites",
                    description = "Lock your tree as private, hide exact birthdays of living relatives, send 6-letter invite codes, and manage who can edit or only view.",
                    proTip = "Tip: Keeping living birth dates hidden helps protect relatives' privacy."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardVaultExport,
                    sectionLabel = "PRIVACY & EXPORTS",
                    title = "Save & Print Family Books",
                    description = "Open the Export Studio to save your tree as a printable PDF book, high-resolution chart image, circular fan chart poster, spreadsheet, or GEDCOM file.",
                    proTip = "Tip: Everything prepares cleanly on your device for sharing or printing."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardVaultTheme,
                    sectionLabel = "APPEARANCE & ACCOUNT",
                    title = "Theme Switch & Vault Security",
                    description = "Switch between Warm Parchment and Warm Obsidian right here, or set up a 6-digit Vault Security PIN below for sensitive actions.",
                    proTip = "Tip: Your theme choice stays saved across all screens automatically."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardVaultAccount,
                    sectionLabel = "APPEARANCE & ACCOUNT",
                    title = "Account Profile & Sign Out",
                    description = "Open your account profile page to check your login email, edit your personal seal, or securely sign out of KinTrace.",
                    proTip = "Tip: Deleted trees also stay recoverable for 30 days under Recently Deleted."
                )
            )

            TutorialFeatureKey.PRIVACY_CONTROLS -> listOf(
                SpotlightStep(
                    targetViewId = R.id.switchPrivateTree,
                    sectionLabel = "VISIBILITY",
                    title = "Keep Your Tree Private or Open",
                    description = "Turn this switch on so only relatives you invite with a 6-letter code can open your family tree.",
                    proTip = "Tip: Keeping active family trees private protects personal memories."
                ),
                SpotlightStep(
                    targetViewId = R.id.switchHideBirthDates,
                    sectionLabel = "LIVING SAFETY",
                    title = "Hide Living Relatives' Birthdays",
                    description = "Hides exact birth dates for living family members across screens and PDFs while keeping birth dates for passed ancestors visible.",
                    proTip = "Tip: Recommended whenever sharing your tree with extended relatives."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnInviteMember,
                    sectionLabel = "INVITE CODES",
                    title = "Invite Family & Choose Roles",
                    description = "Create a 6-letter invite code for relatives and decide whether they can only view the tree or help add and edit people.",
                    proTip = "Tip: You can change anyone's permission or remove access anytime here."
                )
            )

            TutorialFeatureKey.MERGE_CLAN_SPACE -> listOf(
                SpotlightStep(
                    targetViewId = R.id.cardSynthesizeClanHero,
                    sectionLabel = "SAFE MERGE",
                    title = "Combine Two Trees Safely",
                    description = "Join two separate trees (like your mother's and father's sides) into a new combined family tree while leaving both originals untouched.",
                    proTip = "Tip: Both original trees remain saved safely just as they were."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardMyMergeCode,
                    sectionLabel = "SHARE CODE",
                    title = "Your Branch Link Code",
                    description = "Share this 6-letter code when a relative discovers you share common ancestors and wants to connect your trees.",
                    proTip = "Tip: Tap Copy to paste your link code cleanly into any chat."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnOpenConnectBranches,
                    sectionLabel = "CONNECT BRANCH",
                    title = "Link With a Relative's Tree",
                    description = "Have a link code from another family tree? Enter it here to propose joining your branches across a matching relative.",
                    proTip = "Tip: Both tree owners must approve before any branches connect."
                )
            )

            TutorialFeatureKey.EXPORT_TREE -> listOf(
                SpotlightStep(
                    targetViewId = R.id.cardPdf,
                    sectionLabel = "SAVE FORMATS",
                    title = "Choose Your Save Format",
                    description = "Pick from a printable PDF family book, high-detail PNG tree chart, circular fan chart poster, spreadsheet CSV, or GEDCOM backup.",
                    proTip = "Tip: The PDF book is ideal for family reunions and printed keepsakes."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnExport,
                    sectionLabel = "SAVE & SHARE",
                    title = "Create & Save Your File",
                    description = "Generates your book or chart right on your phone so you can save it cleanly or share it with relatives.",
                    proTip = "Tip: Living relative privacy settings are automatically respected in exports."
                )
            )

            TutorialFeatureKey.FAMILY_TREE_PEDIGREE -> listOf(
                SpotlightStep(
                    targetViewId = R.id.tvGenLabel,
                    sectionLabel = "GENERATIONS",
                    title = "Family Levels (Oldest to Youngest)",
                    description = "Organizes your tree in clean generation rows—Generation 1 shows your oldest known founders, Generation 2 their children, and so on downward.",
                    proTip = "Tip: Scroll down to follow the family forward through each generation."
                ),
                SpotlightStep(
                    targetViewId = R.id.layoutMemberCard,
                    sectionLabel = "PERSON CARD",
                    title = "Blue & Pink Relative Cards",
                    description = "Each card shows the person's photo, gender color ring (blue for men, pink for women), life years, and family role. Tap any card for their profile.",
                    proTip = "Tip: Living relatives' exact birthdays remain protected when privacy mode is on."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvKinshipPill,
                    sectionLabel = "FAMILY TAG",
                    title = "Clear Family Role Tag",
                    description = "Shows at a glance whether someone is a Father, Grandmother, Uncle, Cousin, or Family Founder relative to the root.",
                    proTip = "Tip: Makes it effortless to tell your father's side from your mother's side."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnFanChart,
                    sectionLabel = "CHART SWITCH",
                    title = "Switch to Circular Fan Chart",
                    description = "Tap here to switch cleanly into the colorful 360-degree circular Fan Chart view.",
                    proTip = "Tip: Both Pedigree and Fan Chart stay synced to the same live tree."
                )
            )

            TutorialFeatureKey.FAN_CHART -> listOf(
                SpotlightStep(
                    targetViewId = R.id.webViewFan,
                    sectionLabel = "FAN CHART",
                    title = "Center Roots Hub",
                    description = "The center semi-circle holds the person or founders everything branches out from. Each outer ring is one newer generation.",
                    proTip = "Tip: Great for viewing 5 generations at once without scrolling.",
                    customCutoutProvider = { sv -> getFanChartCutout(sv, FanCutoutType.CENTER_HUB) }
                ),
                SpotlightStep(
                    targetViewId = R.id.webViewFan,
                    sectionLabel = "FAN CHART",
                    title = "Colored Generation Rings",
                    description = "Gen 1 starts near the middle, and each newer generation fans outward ring by ring: Gen 2, Gen 3, Gen 4, and Gen 5.",
                    proTip = "Tip: Colors clearly separate each generation level around the circle.",
                    customCutoutProvider = { sv -> getFanChartCutout(sv, FanCutoutType.GENERATIONS_RINGS) }
                ),
                SpotlightStep(
                    targetViewId = R.id.webViewFan,
                    sectionLabel = "FAN CHART",
                    title = "Tap Any Wedge for Details",
                    description = "Tap any colored wedge around the fan to see that person's life years, parents, and quick details right away.",
                    proTip = "Tip: Works smoothly even when zoomed way in on outer rings.",
                    customCutoutProvider = { sv -> getFanChartCutout(sv, FanCutoutType.FAMILY_WEDGE) }
                ),
                SpotlightStep(
                    targetViewId = R.id.webViewFan,
                    sectionLabel = "FAN CHART",
                    title = "Center the Wheel on Anyone (All Clan)",
                    description = "Tap All Clan at the top to focus the entire Fan Chart around one specific relative, or switch back to see everyone.",
                    proTip = "Tip: Centering on a grandchild highlights their own direct mother and father branches.",
                    customCutoutProvider = { sv -> getFanChartCutout(sv, FanCutoutType.ALL_CLAN_BUTTON) }
                ),
                SpotlightStep(
                    targetViewId = R.id.webViewFan,
                    sectionLabel = "FAN CHART",
                    title = "Generation Legend & Headcounts",
                    description = "The bottom legend shows each ring's color alongside how many relatives belong to that generation.",
                    proTip = "Tip: Helps you spot generations where branches are still missing.",
                    customCutoutProvider = { sv -> getFanChartCutout(sv, FanCutoutType.BOTTOM_LEGEND) }
                ),
                SpotlightStep(
                    targetViewId = R.id.webViewFan,
                    sectionLabel = "FAN CHART",
                    title = "Zoom In & Reset View",
                    description = "Use + and - (or pinch with two fingers) to zoom closely into outer names, and tap Reset to jump cleanly back to center.",
                    proTip = "Tip: Smooth pinch-to-zoom works anywhere on the wheel.",
                    customCutoutProvider = { sv -> getFanChartCutout(sv, FanCutoutType.ZOOM_HUD) }
                )
            )

            TutorialFeatureKey.INTERACTIVE_TREE -> {
                if (isViewer) {
                    listOf(
                        SpotlightStep(
                            targetViewId = R.id.treeContainer,
                            sectionLabel = "INTERACTIVE TREE",
                            title = "Tap Any Color-Coded Card",
                            description = "Men are framed in soft blue and women in soft rose-pink with their live profile photos. Pinch to zoom, drag to explore, or tap any person.",
                            proTip = "Tip: As a viewer, you can browse every profile, photo, and shared story safely.",
                            passThroughTouches = true
                        ),
                        SpotlightStep(
                            targetViewId = R.id.ivProfilePhoto,
                            sectionLabel = "PERSON POPUP",
                            title = "Name, Photo & Living Status",
                            description = "Shows their profile photo, full name, birth/death years, and whether they are living or deceased.",
                            proTip = "Tip: Tap Full Profile below for their life story and photos.",
                            onStepEnter = {
                                (activeActivityRef?.get() as? com.example.btproject2.ui.activities.InteractiveTreeActivity)?.openTutorialFounderProfile()
                            }
                        ),
                        SpotlightStep(
                            targetViewId = R.id.tvProfileKinshipBadge,
                            sectionLabel = "PERSON POPUP",
                            title = "Automatic Family Role Tag",
                            description = "Automatically figures out their place in the family—such as Founder, Mother, Grandfather, or Cousin—based on their connections.",
                            proTip = "Tip: Helpful at reunions when everyone is tracing who connects to whom."
                        ),
                        SpotlightStep(
                            targetViewId = R.id.tvProfileParents,
                            sectionLabel = "PERSON POPUP",
                            title = "Jump to Connected Family",
                            description = "Lists their parents, husband or wife, and children. Tapping any name centers the tree right on them.",
                            proTip = "Tip: Great for walking quickly up and down tall family branches."
                        ),
                        SpotlightStep(
                            targetViewId = R.id.layoutProfileDocsContainer,
                            sectionLabel = "PERSON POPUP",
                            title = "Saved Family Documents",
                            description = "View birth certificates, wedding photos, and preserved family keepsakes attached to this person.",
                            proTip = "Tip: Tap any document card to inspect it full size."
                        ),
                        SpotlightStep(
                            targetViewId = R.id.btnProfileFullDetail,
                            sectionLabel = "PERSON POPUP",
                            title = "Open Full Profile & Story",
                            description = "Tap Full Profile to read their full life summary, timeline milestones, saved voice clips, and documents.",
                            proTip = "Tip: Also available from Family Records."
                        )
                    )
                } else {
                    listOf(
                        SpotlightStep(
                            targetViewId = R.id.treeContainer,
                            sectionLabel = "INTERACTIVE TREE",
                            title = "Blue & Pink Tree Canvas",
                            description = "Men appear with blue rings and women with rose-pink rings, showing profile photos when added. Drag to move around, pinch to zoom, or tap any card.",
                            proTip = "Tip: Tap Next Step to open a sample profile card on screen.",
                            passThroughTouches = true
                        ),
                        SpotlightStep(
                            targetViewId = R.id.ivProfilePhoto,
                            sectionLabel = "PERSON POPUP",
                            title = "Photo, Name & Life Years",
                            description = "Displays their profile photo, full name, birth/death years, and living status badge.",
                            proTip = "Tip: Tap the camera button anytime to upload a real photo.",
                            onStepEnter = {
                                (activeActivityRef?.get() as? com.example.btproject2.ui.activities.InteractiveTreeActivity)?.openTutorialFounderProfile()
                            }
                        ),
                        SpotlightStep(
                            targetViewId = R.id.tvProfileKinshipBadge,
                            sectionLabel = "PERSON POPUP",
                            title = "Automatic Family Role Tag",
                            description = "Automatically labels their role—such as Founder, Grandfather, Mother, or Uncle—from their tree links.",
                            proTip = "Tip: Updates automatically whenever you add new connections."
                        ),
                        SpotlightStep(
                            targetViewId = R.id.tvProfileParents,
                            sectionLabel = "PERSON POPUP",
                            title = "Parents, Spouse & Children",
                            description = "Shows everyone directly connected to this person. Tap any linked name to jump straight to them on the chart.",
                            proTip = "Tip: Links stay automatically matched on both sides."
                        ),
                        SpotlightStep(
                            targetViewId = R.id.layoutProfileDocsContainer,
                            sectionLabel = "PERSON POPUP",
                            title = "Keep Old Photos & Certificates",
                            description = "Save birth certificates, marriage papers, and old keepsake photos right with this relative so your family never loses them.",
                            proTip = "Tip: Visible across your family tree once saved."
                        ),
                        SpotlightStep(
                            targetViewId = R.id.btnProfileToggleVitalStatus,
                            sectionLabel = "PERSON POPUP",
                            title = "Mark Living or Deceased",
                            description = "Switch whether this relative is living or deceased, and record their passing date or resting place cleanly.",
                            proTip = "Tip: Passed relatives show a respectful memory badge across charts."
                        ),
                        SpotlightStep(
                            targetViewId = R.id.btnProfileAddChild,
                            sectionLabel = "QUICK ADD",
                            title = "+ Child (Add Son or Daughter)",
                            description = "Tap + Child to connect a son or daughter directly underneath this person. Both parents link cleanly automatically.",
                            proTip = "Tip: Fastest way to grow a tree downward."
                        ),
                        SpotlightStep(
                            targetViewId = R.id.btnProfileAddSpouse,
                            sectionLabel = "QUICK ADD",
                            title = "+ Spouse (Add Husband or Wife)",
                            description = "Tap + Spouse to link a marriage partner side-by-side and optionally save their wedding date.",
                            proTip = "Tip: Connected partners appear with a clean marriage link."
                        ),
                        SpotlightStep(
                            targetViewId = R.id.btnProfileEdit,
                            sectionLabel = "EDIT & FULL STORY",
                            title = "Edit Details or Open Full Profile",
                            description = "Tap Edit to update names, dates, or photos, or tap Full Profile right beside it to open their complete biography and timeline.",
                            proTip = "Tip: Full Profile also lets you record voice memories.",
                            onStepEnter = {
                                (activeActivityRef?.get() as? com.example.btproject2.ui.activities.InteractiveTreeActivity)?.openTutorialFounderProfile()
                            }
                        ),
                        SpotlightStep(
                            targetViewId = R.id.btnToggleOrganizeMode,
                            sectionLabel = "ARRANGE LAYOUT",
                            title = "Arrange Cards & Bend Lines",
                            description = "Tap this button to drag cards freely wherever you want, pull the corner handles on connector lines around cards, and Undo anytime.",
                            proTip = "Tip: Your arranged layout saves cleanly to your cloud tree.",
                            onStepEnter = {
                                (activeActivityRef?.get() as? com.example.btproject2.ui.activities.InteractiveTreeActivity)?.closeTutorialProfileDialog()
                            }
                        )
                    )
                }
            }

            TutorialFeatureKey.TREE_HEALTH -> listOf(
                SpotlightStep(
                    targetViewId = R.id.tvSummaryHeadline,
                    sectionLabel = "TREE HEALTH",
                    title = "Overall Tree Health Check",
                    description = "Scans your family tree for accidental mistakes—like a child listed older than a parent, duplicate entries, or missing marriage links.",
                    proTip = "Tip: Green checks mean your records are consistent and clean."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnLaunchConflictWizard,
                    sectionLabel = "GUIDED FIXES",
                    title = "Step-by-Step Fix Helper",
                    description = "Walks you through simple yes-or-no questions to fix missing connections or mismatched dates cleanly without breaking your tree.",
                    proTip = "Tip: Fixes both sides of the relationship automatically."
                )
            )

            TutorialFeatureKey.ADD_MEMBER -> listOf(
                SpotlightStep(
                    targetViewId = R.id.etFirstName,
                    sectionLabel = "STEP 1 · DETAILS",
                    title = "Relative's Name & Details",
                    description = "Enter their first name, middle name, last name, gender (Blue for Male, Pink for Female), and birth details.",
                    proTip = "Tip: Living relatives' exact birth dates stay private when privacy mode is on.",
                    onStepEnter = {
                        (activeActivityRef?.get() as? com.example.btproject2.ui.activities.AddMemberActivity)?.navigateToSpotlightStep(0)
                    }
                ),
                SpotlightStep(
                    targetViewId = R.id.rowFatherSelector,
                    sectionLabel = "STEP 2 · FAMILY LINKS",
                    title = "Connect Parents, Spouse & Children",
                    description = "Pick existing relatives or quick-create their father, mother, spouse, or children. Every connection stays matched automatically.",
                    proTip = "Tip: You can leave parents blank if you are adding your oldest known founder.",
                    onStepEnter = {
                        (activeActivityRef?.get() as? com.example.btproject2.ui.activities.AddMemberActivity)?.navigateToSpotlightStep(1)
                    }
                ),
                SpotlightStep(
                    targetViewId = R.id.btnSaveMember,
                    sectionLabel = "STEP 3 · SAVE",
                    title = "Save Into Your Live Tree",
                    description = "Tap Save to place this relative into your tree. Every chart, records list, and insight updates automatically right away.",
                    proTip = "Tip: You can add photos, documents, and stories anytime later.",
                    onStepEnter = {
                        (activeActivityRef?.get() as? com.example.btproject2.ui.activities.AddMemberActivity)?.navigateToSpotlightStep(2)
                    }
                )
            )

            TutorialFeatureKey.FAMILY_RECORDS -> listOf(
                SpotlightStep(
                    targetViewId = R.id.etSearch,
                    sectionLabel = "SEARCH",
                    title = "Search Any Relative",
                    description = "Type a first name, middle name, surname, or birthplace to filter your family directory immediately.",
                    proTip = "Tip: Filters update as you type."
                ),
                SpotlightStep(
                    targetViewId = R.id.rvMembers,
                    sectionLabel = "5 RECORDS TABS",
                    title = "People, Chronicle, Docs, Voices & Gaps",
                    description = "Switch between the 5 tabs to browse relatives, life events, saved documents, voice clips, or missing details, and tap anyone to open their profile.",
                    proTip = "Tip: Blue and pink avatar circles help spot men and women at a glance."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnQuickAssistRecords,
                    sectionLabel = "HELP",
                    title = "Unified Records Guide",
                    description = "Tap Guide whenever you want a quick reminder about these 5 tabs or want to jump directly to any step.",
                    proTip = "Tip: Available at the top right of every records screen."
                )
            )

            TutorialFeatureKey.CREATE_TREE -> listOf(
                SpotlightStep(
                    targetViewId = R.id.etCreatorFirstName,
                    sectionLabel = "STEP 1 · YOUR CARD",
                    title = "Start With Yourself",
                    description = "Enter your own name and optional birth year first. You become the starting card inside your new family tree.",
                    proTip = "Tip: You can edit your card or add parents and grandparents right afterward."
                ),
                SpotlightStep(
                    targetViewId = R.id.layoutGenderTrack,
                    sectionLabel = "STEP 1 · GENDER",
                    title = "Pick Male or Female",
                    description = "Select Male (Blue card) or Female (Pink card) so your starting node uses the right color across all tree charts.",
                    proTip = "Tip: Keeps visual charts consistent for everyone."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnContinueToStep2,
                    sectionLabel = "STEP 2 · NAME TREE",
                    title = "Continue & Name Your Tree",
                    description = "Review your suggested family tree name on the next screen and finish to unlock your full Home dashboard.",
                    proTip = "Tip: Saved safely inside your cloud account immediately."
                )
            )

            TutorialFeatureKey.JOIN_TREE -> listOf(
                SpotlightStep(
                    targetViewId = R.id.etInviteCode,
                    sectionLabel = "INVITE CODE",
                    title = "Enter 6-Letter Family Code",
                    description = "Type the 6-letter invite code shared by a relative who already manages a tree on KinTrace.",
                    proTip = "Tip: Codes look like M2A4SX—ask your tree owner for theirs."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnRequestAccess,
                    sectionLabel = "REQUEST ACCESS",
                    title = "Send Request to Tree Owner",
                    description = "Tap here to send your request. As soon as the tree owner approves it, the shared tree opens on your Home tab.",
                    proTip = "Tip: Safe and private—strangers cannot see a tree without approval."
                )
            )

            TutorialFeatureKey.ORGANIZE_MODE -> {
                if (isViewer) {
                    emptyList()
                } else {
                    listOf(
                        SpotlightStep(
                            targetViewId = R.id.layoutOrganizeModeBar,
                            sectionLabel = "ARRANGE MODE",
                            title = "Drag Any Person & Undo Anytime",
                            description = "You can now drag any family card anywhere on screen. Tap Undo to step backward one move at a time, or Reset to restore default spacing.",
                            proTip = "Tip: Cards stay exactly where you place them without clumping together."
                        ),
                        SpotlightStep(
                            targetViewId = R.id.btnDoneOrganize,
                            sectionLabel = "LINE HANDLES",
                            title = "Bend Lines & Save Layout",
                            description = "Drag the corner dots on connector lines to route lines cleanly around cards, then tap Done to save your arrangement.",
                            proTip = "Tip: Connector bends stay neat and square automatically."
                        )
                    )
                }
            }

            TutorialFeatureKey.FAMILY_INSIGHTS -> listOf(
                SpotlightStep(
                    targetViewId = R.id.tvTotalMembers,
                    sectionLabel = "OVERVIEW",
                    title = "Total Relatives & Generations",
                    description = "See how many relatives are recorded in your tree, how many are living, and how many generations your branches cover.",
                    proTip = "Tip: Numbers refresh live as anyone adds or updates members."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardDataQualityScorecard,
                    sectionLabel = "HEALTH SCORE",
                    title = "Tree Completeness Score",
                    description = "Measures how complete your family records are and flags missing birthdays, missing parent links, or possible duplicates.",
                    proTip = "Tip: Open Tree Health Check anytime to fix flagged items quickly."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnQuickAssistInsights,
                    sectionLabel = "HELP",
                    title = "Insights Guide",
                    description = "Tap Guide anytime to understand what each insight card measures or replay this walkthrough.",
                    proTip = "Tip: Every summary card is kept clear and jargon-free."
                )
            )

            TutorialFeatureKey.RELATIONSHIP_REPORT -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnQuickAssistReport,
                    sectionLabel = "REPORT",
                    title = "Summary Report Guide",
                    description = "Tap Guide anytime to inspect how shared blood, legal degree, and PDF saving work on this report.",
                    proTip = "Tip: Explains the legal result in everyday words."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvConsanguinityDetails,
                    sectionLabel = "RESULT",
                    title = "Plain Relationship & Degree Result",
                    description = "Shows the exact relationship name, shared blood %, whether it is a blood tie or marriage tie, and whether Philippine law allows marriage.",
                    proTip = "Tip: Tap View Visual Path below to watch the step-by-step animated connection."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnExportPdf,
                    sectionLabel = "SAVE & SHARE",
                    title = "Save PDF or Share Summary",
                    description = "Save a clean PDF summary sheet to your phone or share a plain-text explanation with relatives.",
                    proTip = "Tip: Useful for saving family research or clearing up cousin questions."
                )
            )

            TutorialFeatureKey.RELATIONSHIP_PATH -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnQuickAssistPath,
                    sectionLabel = "VISUAL PATH",
                    title = "Path Guide",
                    description = "Tap Guide anytime for quick controls on playing, zooming, and reading each generation step.",
                    proTip = "Tip: You can jump straight to the Shared Ancestor node below."
                ),
                SpotlightStep(
                    targetViewId = R.id.bloodlineFlowCanvas,
                    sectionLabel = "ANIMATED TRACE",
                    title = "Watch the Step-by-Step Path",
                    description = "Follows the animated link up from Person A to their shared ancestor and back down to Person B so you can count every step visually.",
                    proTip = "Tip: Pinch with two fingers or use + / - to zoom in close on any card."
                ),
                SpotlightStep(
                    targetViewId = R.id.layoutControlCapsule,
                    sectionLabel = "PLAYBACK BAR",
                    title = "Play, Pause & Jump to Root",
                    description = "Use the bottom playback capsule to replay the path, adjust animation speed, or jump directly to Person A, Shared Ancestor, or Person B.",
                    proTip = "Tip: Tap Highlight on Tree at the top to see the same path on your full canvas."
                )
            )

            TutorialFeatureKey.KIN_ACADEMY -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTourAcademy,
                    sectionLabel = "KINACADEMY",
                    title = "Academy Help & Map",
                    description = "Tap Guide anytime to see how search, category tabs, lessons, and the Filipino family dictionary work.",
                    proTip = "Tip: Everything inside is written for everyday readers."
                ),
                SpotlightStep(
                    targetViewId = R.id.etSearchAcademy,
                    sectionLabel = "SEARCH",
                    title = "Search Topics or Filipino Terms",
                    description = "Type a word like Cousin, Pinsan, In-Law, Privacy, or Shared Ancestor to filter lessons and dictionary cards right away.",
                    proTip = "Tip: Works across both illustrated lessons and Filipino terms."
                ),
                SpotlightStep(
                    targetViewId = R.id.chipFilterAll,
                    sectionLabel = "FILTERS",
                    title = "Browse Lessons or Family Words",
                    description = "Switch chips across the top to filter lessons by topic or switch straight to Filipino Family Words.",
                    proTip = "Tip: Tap Filipino Words to browse all cards cleanly in one list."
                ),
                SpotlightStep(
                    targetViewId = R.id.rvAcademyModules,
                    sectionLabel = "LESSONS",
                    title = "Tap Any Lesson Card to Read",
                    description = "Opens clear step-by-step explanations with real family examples and zero hard legal jargon.",
                    proTip = "Tip: Great reference before reading marriage rule checks."
                )
            )

            TutorialFeatureKey.RELATIONSHIP_RULES -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTourRelTypes,
                    sectionLabel = "MARRIAGE RULES",
                    title = "Philippine Rules Guide",
                    description = "Tap Guide anytime for a quick summary of these 4 easy rule sections.",
                    proTip = "Tip: Pairs directly with KinTrace's live Trace warnings."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvSectionRelDirect,
                    sectionLabel = "SECTION 1",
                    title = "Direct Parent-to-Child Line",
                    description = "Explains direct straight-line relatives (parents, grandparents, children, and grandchildren), where marriage is never allowed at any distance.",
                    proTip = "Tip: Uses easy everyday examples so anyone can picture it."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvSectionRelSide,
                    sectionLabel = "SECTION 2",
                    title = "Side Branches (Brothers, Aunts & Cousins)",
                    description = "Explains side branches sharing a common grandparent or ancestor—showing why siblings, aunts/uncles, nieces/nephews, and first cousins up to 4 steps are blocked.",
                    proTip = "Tip: Second cousins (6 steps) and beyond are clearly marked as allowed."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvSectionRelCounting,
                    sectionLabel = "SECTION 3",
                    title = "How KinTrace Counts Steps",
                    description = "Shows visually how you count steps up from Person A to the shared ancestor and down to Person B so degree numbers always make sense.",
                    proTip = "Tip: Count up + down = total civil steps."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvSectionRelSpecial,
                    sectionLabel = "SECTION 4",
                    title = "Step-Family, Adoption & Age Rules",
                    description = "Covers adoption links, step-relatives, in-law connections, and the strict 18+ minimum age rule built into KinTrace.",
                    proTip = "Tip: Built to keep family records respectful and accurate."
                )
            )

            TutorialFeatureKey.KIN_CLASH_HOST -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTourHost,
                    sectionLabel = "HOST LOBBY",
                    title = "Host Guide",
                    description = "Tap Guide anytime for quick tips on sharing the game PIN, adding questions, and starting rounds.",
                    proTip = "Tip: Players can join from their own phones using the 4-digit PIN."
                ),
                SpotlightStep(
                    targetViewId = R.id.cardHostPin,
                    sectionLabel = "GAME ROOM",
                    title = "4-Digit Game Room PIN",
                    description = "Share this 4-digit PIN with family members at your reunion or in chat so they can join your live trivia lobby.",
                    proTip = "Tip: Questions are generated safely from your own family tree."
                ),
                SpotlightStep(
                    targetViewId = R.id.layoutHostLobbySection,
                    sectionLabel = "PLAYERS",
                    title = "Watch Players Join Live",
                    description = "See each relative appear here as soon as they join, then tap Start Game whenever everyone is ready.",
                    proTip = "Tip: Great for making family gatherings fun for every generation."
                )
            )

            TutorialFeatureKey.KIN_CLASH_PLAYER -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTourPlayer,
                    sectionLabel = "PLAYER VIEW",
                    title = "Player Guide",
                    description = "Tap Guide anytime to check how scoring, combos, and live rounds work.",
                    proTip = "Tip: Faster correct answers build bonus combo points."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvPlayerRoomBadge,
                    sectionLabel = "ROOM & SCORE",
                    title = "Room PIN & Live Score",
                    description = "Your connected game room PIN sits on the left while your live trivia points update in real time on the right.",
                    proTip = "Tip: Answering fast in consecutive rounds increases your streak multiplier."
                ),
                SpotlightStep(
                    targetViewId = R.id.layoutPlayerLobby,
                    sectionLabel = "GAME ARENA",
                    title = "Wait Here for Host to Start",
                    description = "Once the host begins a round, each question and 4 choices appear right here. After the podium, you can even claim yourself on the family tree.",
                    proTip = "Tip: Watch the proof card after each round to learn real family trivia!"
                )
            )

            TutorialFeatureKey.VAULT_PIN -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTourVaultPin,
                    sectionLabel = "VAULT LOCK",
                    title = "Security PIN Guide",
                    description = "Tap Guide anytime for help setting up or resetting your 6-digit Vault Security PIN.",
                    proTip = "Tip: Protects sensitive owner actions like deleting a tree."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvVaultPinStepBadge,
                    sectionLabel = "PROGRESS",
                    title = "PIN Setup Progress",
                    description = "Shows which step you are on—choosing your 6-digit PIN, confirming it, and saving a personal recovery question.",
                    proTip = "Tip: Avoid easy numbers like your birth year or 123456."
                ),
                SpotlightStep(
                    targetViewId = R.id.layoutPinProgressRail,
                    sectionLabel = "SECURITY",
                    title = "Personal Recovery Backup",
                    description = "Adding a recovery question ensures you can safely reset your PIN later using your account password if you ever forget it.",
                    proTip = "Tip: Only you know your Vault PIN and recovery answer."
                )
            )

            TutorialFeatureKey.DELETED_TREES_RECOVERY -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTourRecovery,
                    sectionLabel = "RECOVERY",
                    title = "30-Day Tree Recovery Guide",
                    description = "Tap Guide anytime to see how deleted family trees are held safely before permanent removal.",
                    proTip = "Tip: Gives tree owners peace of mind against accidental deletes."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvRecoveryHeading,
                    sectionLabel = "SAFETY WINDOW",
                    title = "30-Day Safety Window",
                    description = "Deleted family trees stay stored here safely for 30 days instead of vanishing immediately, so nothing is lost by accident.",
                    proTip = "Tip: Shows the countdown remaining before automatic cleanup."
                ),
                SpotlightStep(
                    targetViewId = R.id.containerRecoveryItems,
                    sectionLabel = "RESTORE",
                    title = "Restore With One Tap",
                    description = "Tap Restore beside any deleted tree here to bring all of its people, photos, and connections straight back to Home.",
                    proTip = "Tip: Restored trees reappear immediately across all connected devices."
                )
            )

            TutorialFeatureKey.MEMBER_DETAIL -> listOf(
                SpotlightStep(
                    targetViewId = R.id.btnGuidedTourMemberDetail,
                    sectionLabel = "FULL PROFILE",
                    title = "Member Profile Guide",
                    description = "Tap Guide anytime to explore profile photos, family connections, saved documents, voice stories, and biography editing.",
                    proTip = "Tip: Every family member has their own complete life page here."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnDetailChangePhoto,
                    sectionLabel = "PROFILE HEADER",
                    title = "Add or Change Profile Photo",
                    description = "Tap the camera button to pick a portrait photo—their image also updates inside the Interactive Tree and Pedigree right away.",
                    proTip = "Tip: Male cards wear soft blue accents while female cards wear rose-pink accents."
                ),
                SpotlightStep(
                    targetViewId = R.id.tvFullName,
                    sectionLabel = "DETAILS & STORY",
                    title = "Complete Details, Relations & Story",
                    description = "Scroll down to review parents, marriage history, documents, voice clips, and their full written life story and timeline.",
                    proTip = "Tip: You can tap Auto-Generate Bio for a clear ready-made life summary."
                ),
                SpotlightStep(
                    targetViewId = R.id.btnTopEditMember,
                    sectionLabel = "EDIT DETAILS",
                    title = "Edit Member Info Anytime",
                    description = "Tap Edit in the top bar whenever you want to update names, birthdays, parents, or living status.",
                    proTip = "Tip: Changes sync across your entire family tree automatically."
                )
            )
        }
    }
}
