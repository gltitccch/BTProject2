package com.example.btproject2.utils

import android.content.Context
import android.content.SharedPreferences
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.models.UserOnboardingState

/**
 * Fast, local-first SharedPreferences cache for KinTrace onboarding state.
 *
 * Scoped by authenticated user UID so that different accounts on the same device
 * maintain isolated quest progress, preventing new accounts from inheriting
 * completed milestones from previous users.
 */
object OnboardingPreferences {

    const val PREFS_NAME = "kintrace_onboarding_prefs"

    const val KEY_HAS_SEEN_WELCOME_STORY = "has_seen_welcome_story"
    const val KEY_HAS_CHOSEN_INITIAL_THEME = "has_chosen_initial_theme"
    const val KEY_QUEST_ROOTS_COMPLETED = "quest_roots_completed"
    const val KEY_QUEST_TWO_MEMBERS_COMPLETED = "quest_two_members_completed"
    const val KEY_QUEST_CANVAS_INSPECTED = "quest_canvas_inspected"
    const val KEY_QUEST_CODE_SHARED = "quest_code_shared"
    const val KEY_IS_QUEST_DISMISSED = "is_quest_dismissed"
    const val KEY_IS_QUEST_COLLAPSED = "is_quest_collapsed"
    const val KEY_IS_GUIDE_CREST_DISMISSED = "is_guide_crest_dismissed"
    const val KEY_SEEN_TUTORIAL_KEYS = "seen_tutorial_keys"
    const val KEY_LAST_UPDATED = "last_updated"
    private const val PREFIX_STARTER_ELIGIBLE = "starter_eligible_"
    private const val PREFIX_STARTER_SELF_ID = "starter_self_id_"
    private const val PREFIX_STARTER_DISMISSED = "starter_dismissed_"
    private const val PREFIX_STARTER_COMPLETED = "starter_completed_"

    private fun getPrefs(context: Context, userId: String? = null): SharedPreferences {
        val uid = if (!userId.isNullOrBlank()) {
            userId
        } else {
            try {
                AuthHelper().getCurrentUserId().orEmpty()
            } catch (e: Exception) {
                ""
            }
        }
        val name = if (uid.isNotEmpty()) "${PREFS_NAME}_$uid" else PREFS_NAME
        return context.getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    fun getOnboardingState(context: Context, userId: String? = null): UserOnboardingState {
        val prefs = getPrefs(context, userId)
        return UserOnboardingState(
            hasSeenWelcomeStory = prefs.getBoolean(KEY_HAS_SEEN_WELCOME_STORY, false),
            hasChosenInitialTheme = prefs.getBoolean(KEY_HAS_CHOSEN_INITIAL_THEME, false),
            questRootsCompleted = prefs.getBoolean(KEY_QUEST_ROOTS_COMPLETED, false),
            questTwoMembersCompleted = prefs.getBoolean(KEY_QUEST_TWO_MEMBERS_COMPLETED, false),
            questCanvasInspected = prefs.getBoolean(KEY_QUEST_CANVAS_INSPECTED, false),
            questCodeShared = prefs.getBoolean(KEY_QUEST_CODE_SHARED, false),
            isQuestDismissed = prefs.getBoolean(KEY_IS_QUEST_DISMISSED, false),
            isQuestCollapsed = prefs.getBoolean(KEY_IS_QUEST_COLLAPSED, false),
            isGuideCrestDismissed = prefs.getBoolean(KEY_IS_GUIDE_CREST_DISMISSED, false),
            seenTutorialKeys = prefs.getStringSet(KEY_SEEN_TUTORIAL_KEYS, emptySet())?.toList() ?: emptyList(),
            lastUpdated = prefs.getLong(KEY_LAST_UPDATED, System.currentTimeMillis())
        )
    }

    fun saveOnboardingState(context: Context, state: UserOnboardingState, userId: String? = null) {
        getPrefs(context, userId).edit()
            .putBoolean(KEY_HAS_SEEN_WELCOME_STORY, state.hasSeenWelcomeStory)
            .putBoolean(KEY_HAS_CHOSEN_INITIAL_THEME, state.hasChosenInitialTheme)
            .putBoolean(KEY_QUEST_ROOTS_COMPLETED, state.questRootsCompleted)
            .putBoolean(KEY_QUEST_TWO_MEMBERS_COMPLETED, state.questTwoMembersCompleted)
            .putBoolean(KEY_QUEST_CANVAS_INSPECTED, state.questCanvasInspected)
            .putBoolean(KEY_QUEST_CODE_SHARED, state.questCodeShared)
            .putBoolean(KEY_IS_QUEST_DISMISSED, state.isQuestDismissed)
            .putBoolean(KEY_IS_QUEST_COLLAPSED, state.isQuestCollapsed)
            .putBoolean(KEY_IS_GUIDE_CREST_DISMISSED, state.isGuideCrestDismissed)
            .putStringSet(KEY_SEEN_TUTORIAL_KEYS, state.seenTutorialKeys.toSet())
            .putLong(KEY_LAST_UPDATED, System.currentTimeMillis())
            .apply()
    }

    fun hasSeenWelcomeStory(context: Context, userId: String? = null): Boolean {
        return getPrefs(context, userId).getBoolean(KEY_HAS_SEEN_WELCOME_STORY, false)
    }

    fun setHasSeenWelcomeStory(context: Context, value: Boolean, userId: String? = null) {
        getPrefs(context, userId).edit().putBoolean(KEY_HAS_SEEN_WELCOME_STORY, value).apply()
    }

    fun hasChosenInitialTheme(context: Context, userId: String? = null): Boolean {
        return getPrefs(context, userId).getBoolean(KEY_HAS_CHOSEN_INITIAL_THEME, false)
    }

    fun setHasChosenInitialTheme(context: Context, value: Boolean, userId: String? = null) {
        getPrefs(context, userId).edit().putBoolean(KEY_HAS_CHOSEN_INITIAL_THEME, value).apply()
    }

    fun isQuestDismissed(context: Context, userId: String? = null): Boolean {
        return getPrefs(context, userId).getBoolean(KEY_IS_QUEST_DISMISSED, false)
    }

    fun setQuestDismissed(context: Context, value: Boolean, userId: String? = null) {
        getPrefs(context, userId).edit().putBoolean(KEY_IS_QUEST_DISMISSED, value).apply()
    }

    fun isQuestCollapsed(context: Context, userId: String? = null): Boolean {
        return getPrefs(context, userId).getBoolean(KEY_IS_QUEST_COLLAPSED, false)
    }

    fun setQuestCollapsed(context: Context, value: Boolean, userId: String? = null) {
        getPrefs(context, userId).edit().putBoolean(KEY_IS_QUEST_COLLAPSED, value).apply()
    }

    fun isGuideCrestDismissed(context: Context, userId: String? = null): Boolean {
        return getPrefs(context, userId).getBoolean(KEY_IS_GUIDE_CREST_DISMISSED, false)
    }

    fun setGuideCrestDismissed(context: Context, value: Boolean, userId: String? = null) {
        getPrefs(context, userId).edit().putBoolean(KEY_IS_GUIDE_CREST_DISMISSED, value).apply()
    }

    fun setMilestoneRoots(context: Context, value: Boolean, userId: String? = null) {
        getPrefs(context, userId).edit().putBoolean(KEY_QUEST_ROOTS_COMPLETED, value).apply()
    }

    fun setMilestoneTwoMembers(context: Context, value: Boolean, userId: String? = null) {
        getPrefs(context, userId).edit().putBoolean(KEY_QUEST_TWO_MEMBERS_COMPLETED, value).apply()
    }

    fun setMilestoneCanvasInspected(context: Context, value: Boolean, userId: String? = null) {
        getPrefs(context, userId).edit().putBoolean(KEY_QUEST_CANVAS_INSPECTED, value).apply()
    }

    fun setMilestoneCodeShared(context: Context, value: Boolean, userId: String? = null) {
        getPrefs(context, userId).edit().putBoolean(KEY_QUEST_CODE_SHARED, value).apply()
    }

    fun hasSeenTutorial(
        context: Context,
        featureKey: String,
        userId: String? = null,
        treeId: String? = null
    ): Boolean {
        val currentSet = getPrefs(context, userId).getStringSet(KEY_SEEN_TUTORIAL_KEYS, emptySet()) ?: emptySet()
        val scopedKey = if (!treeId.isNullOrBlank()) "${treeId}_$featureKey" else featureKey
        return currentSet.contains(scopedKey)
    }

    fun setTutorialSeen(
        context: Context,
        featureKey: String,
        seen: Boolean = true,
        userId: String? = null,
        treeId: String? = null
    ) {
        val prefs = getPrefs(context, userId)
        val currentSet = (prefs.getStringSet(KEY_SEEN_TUTORIAL_KEYS, emptySet()) ?: emptySet()).toMutableSet()
        val scopedKey = if (!treeId.isNullOrBlank()) "${treeId}_$featureKey" else featureKey
        if (seen) {
            currentSet.add(scopedKey)
            if (treeId.isNullOrBlank()) {
                currentSet.add(featureKey)
            }
        } else {
            currentSet.remove(scopedKey)
            currentSet.remove(featureKey)
        }
        prefs.edit()
            .putStringSet(KEY_SEEN_TUTORIAL_KEYS, currentSet)
            .putLong(KEY_LAST_UPDATED, System.currentTimeMillis())
            .apply()
    }

    fun markTreeStarterGuideEligible(
        context: Context,
        treeId: String,
        selfPersonId: String,
        userId: String? = null
    ) {
        if (treeId.isBlank()) return
        getPrefs(context, userId).edit()
            .putBoolean("${PREFIX_STARTER_ELIGIBLE}$treeId", true)
            .putString("${PREFIX_STARTER_SELF_ID}$treeId", selfPersonId)
            .putBoolean("${PREFIX_STARTER_DISMISSED}$treeId", false)
            .putBoolean("${PREFIX_STARTER_COMPLETED}$treeId", false)
            .apply()
    }

    fun isTreeStarterGuideEligible(
        context: Context,
        treeId: String,
        userId: String? = null
    ): Boolean {
        if (treeId.isBlank()) return false
        return getPrefs(context, userId).getBoolean("${PREFIX_STARTER_ELIGIBLE}$treeId", false)
    }

    fun getStarterGuideSelfPersonId(
        context: Context,
        treeId: String,
        userId: String? = null
    ): String {
        if (treeId.isBlank()) return ""
        return getPrefs(context, userId).getString("${PREFIX_STARTER_SELF_ID}$treeId", "") ?: ""
    }

    fun isStarterGuideDismissedForever(
        context: Context,
        treeId: String,
        userId: String? = null
    ): Boolean {
        if (treeId.isBlank()) return false
        return getPrefs(context, userId).getBoolean("${PREFIX_STARTER_DISMISSED}$treeId", false)
    }

    fun setStarterGuideDismissedForever(
        context: Context,
        treeId: String,
        dismissed: Boolean = true,
        userId: String? = null
    ) {
        if (treeId.isBlank()) return
        getPrefs(context, userId).edit()
            .putBoolean("${PREFIX_STARTER_DISMISSED}$treeId", dismissed)
            .apply()
    }

    fun isStarterGuideCompleted(
        context: Context,
        treeId: String,
        userId: String? = null
    ): Boolean {
        if (treeId.isBlank()) return false
        return getPrefs(context, userId).getBoolean("${PREFIX_STARTER_COMPLETED}$treeId", false)
    }

    fun setStarterGuideCompleted(
        context: Context,
        treeId: String,
        completed: Boolean = true,
        userId: String? = null
    ) {
        if (treeId.isBlank()) return
        getPrefs(context, userId).edit()
            .putBoolean("${PREFIX_STARTER_COMPLETED}$treeId", completed)
            .apply()
    }

    fun resetOnboardingState(context: Context, userId: String? = null) {
        getPrefs(context, userId).edit().clear().apply()
    }

    fun clear(context: Context, userId: String? = null) {
        getPrefs(context, userId).edit().clear().apply()
    }
}
