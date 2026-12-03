package com.example.btproject2.ui.activities

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.DemoAccountRepository
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.Person
import com.example.btproject2.models.UserProfile
import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.SyncChangeType
import com.example.btproject2.sync.SyncEventListener
import com.example.btproject2.sync.TreeSyncEvent
import com.example.btproject2.ui.dialogs.ClanProfileBottomSheet
import com.example.btproject2.ui.dialogs.FamilyTreeSwitcherBottomSheet
import com.example.btproject2.ui.dialogs.SuperAdminProfileBottomSheet
import com.example.btproject2.ui.navigation.FloatingNavigationCoordinator
import com.example.btproject2.ui.views.VaultCrestRingView
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.ArchiveVaultMetrics
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.NetworkStateMonitor
import com.example.btproject2.utils.ThemePreferences
import com.example.btproject2.utils.TreePreferences

/**
 * Pure UI/UX Hub for Pillar 5 (`Manage`):
 * Presents the active tree as an Archive Vault with animated crest completeness ring,
 * and cleanly routes to Tree Switching, Merge Branches, Privacy & Access, Export Tree,
 * Appearance Theme toggle, and existing Account Profile drawer.
 */
class ManageVaultActivity : AppCompatActivity() {

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()
    private var treeId: String = ""
    private var treeName: String = "Family Tree"
    private var cachedTrees: List<FamilyTree> = emptyList()
    private var currentTreeIsStrictOwner: Boolean = false
    private var ownerHasVaultPin: Boolean = false

    private lateinit var vaultCrestRing: VaultCrestRingView
    private lateinit var tvVaultTreeName: TextView
    private lateinit var tvVaultRoleSubtitle: TextView
    private lateinit var tvVaultCompleteness: TextView
    private lateinit var tvVaultSwitchSub: TextView
    private lateinit var tvVaultThemeSub: TextView
    private lateinit var ivVaultThemeIcon: ImageView
    private lateinit var tvVaultAccountSub: TextView

    private lateinit var divVaultRecentlyDeleted: View
    private lateinit var cardVaultRecentlyDeleted: View
    private lateinit var tvVaultRecentlyDeletedSub: TextView
    private lateinit var divVaultTreeLifecycle: View
    private lateinit var cardVaultDeleteTree: View
    private lateinit var tvVaultDeleteTreeSub: TextView
    private lateinit var cardVaultLeaveTree: View
    private lateinit var tvVaultLeaveTreeSub: TextView
    private lateinit var divVaultSecurityPin: View
    private lateinit var cardVaultSecurityPin: View
    private lateinit var tvVaultSecurityPinStatus: TextView

    private var syncDotAnimator: AnimatorSet? = null
    private var privacyBadgeBinding: com.example.btproject2.utils.ManagePrivacyBadgeCoordinator.BadgeBinding? = null

    private fun bindPrivacyIndicatorBadge() {
        privacyBadgeBinding?.release()
        privacyBadgeBinding = null
        val activeId = treeId.ifEmpty { TreePreferences.getActiveTreeId(this) }
        val dotVault = findViewById<View?>(R.id.viewManagePrivacyDot)
        val dotNav = findViewById<View?>(R.id.viewNavManageDot)
        val sub = findViewById<TextView?>(R.id.tvVaultPrivacySub)
        val badge = findViewById<TextView?>(R.id.tvVaultPrivacyBadge)
        privacyBadgeBinding = com.example.btproject2.utils.ManagePrivacyBadgeCoordinator.bind(
            treeId = activeId,
            dotViews = listOf(dotVault, dotNav)
        ) { summary ->
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    com.example.btproject2.utils.ManagePrivacyBadgeCoordinator.applyPrivacyCardRowState(
                        summary = summary,
                        subtitleView = sub,
                        badgeView = badge
                    )
                }
            }
        }
    }

    private val syncListener = object : SyncEventListener {
        override val subscriberKey: String = "ManageVaultActivity@${System.identityHashCode(this)}"
        override val screenType: AffectedScreen = AffectedScreen.ALL_SCREENS
        override val interestedTreeId: String? = null

        override fun onSyncEvent(event: TreeSyncEvent) {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    when (event.changeType) {
                        SyncChangeType.ACTIVE_TREE_SWITCHED -> {
                            treeId = event.treeId.ifBlank { TreePreferences.getActiveTreeId(this@ManageVaultActivity) }
                            treeName = TreePreferences.getActiveTreeName(this@ManageVaultActivity).ifBlank { treeName }
                        }
                        SyncChangeType.TREE_RENAMED -> {
                            if (event.treeId == treeId) {
                                val renamed = event.relationshipChange?.newValue
                                if (!renamed.isNullOrBlank()) {
                                    treeName = renamed
                                }
                            }
                        }
                        else -> Unit
                    }
                    loadVaultOverview()
                }
            }
        }
    }

    private val networkListener: (NetworkStateMonitor.NetworkState) -> Unit = { state ->
        FloatingNavigationCoordinator.updateNetworkState(this, state) {
            loadVaultOverview()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_manage_vault)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)
        treeName = TreePreferences.getActiveTreeName(this).ifBlank { "Family Tree" }

        vaultCrestRing = findViewById(R.id.vaultCrestRing)
        tvVaultTreeName = findViewById(R.id.tvVaultTreeName)
        AdaptiveLayoutHelper.applySerifHeading(findViewById(R.id.tvManageVaultTitle), tvVaultTreeName)
        tvVaultRoleSubtitle = findViewById(R.id.tvVaultRoleSubtitle)
        tvVaultCompleteness = findViewById(R.id.tvVaultCompleteness)
        tvVaultSwitchSub = findViewById(R.id.tvVaultSwitchSub)
        tvVaultThemeSub = findViewById(R.id.tvVaultThemeSub)
        ivVaultThemeIcon = findViewById(R.id.ivVaultThemeIcon)
        tvVaultAccountSub = findViewById(R.id.tvVaultAccountSub)

        divVaultRecentlyDeleted = findViewById(R.id.divVaultRecentlyDeleted)
        cardVaultRecentlyDeleted = findViewById(R.id.cardVaultRecentlyDeleted)
        tvVaultRecentlyDeletedSub = findViewById(R.id.tvVaultRecentlyDeletedSub)
        divVaultTreeLifecycle = findViewById(R.id.divVaultTreeLifecycle)
        cardVaultDeleteTree = findViewById(R.id.cardVaultDeleteTree)
        tvVaultDeleteTreeSub = findViewById(R.id.tvVaultDeleteTreeSub)
        cardVaultLeaveTree = findViewById(R.id.cardVaultLeaveTree)
        tvVaultLeaveTreeSub = findViewById(R.id.tvVaultLeaveTreeSub)
        divVaultSecurityPin = findViewById(R.id.divVaultSecurityPin)
        cardVaultSecurityPin = findViewById(R.id.cardVaultSecurityPin)
        tvVaultSecurityPinStatus = findViewById(R.id.tvVaultSecurityPinStatus)

        AdaptiveLayoutHelper.applyMaxContentWidth(findViewById(R.id.layoutManageVaultContent))
        AdaptiveLayoutHelper.applySafeSystemBarInsets(
            findViewById(R.id.layoutManageVaultContent),
            findViewById(R.id.containerFloatingNav),
            extraTopDp = 8,
            extraBottomDp = 10
        )

        FloatingNavigationCoordinator.setup(
            activity = this,
            activeTab = FloatingNavigationCoordinator.NavTab.MANAGE,
            treeIdProvider = { treeId }
        )

        findViewById<View?>(R.id.btnGuidedTourManageVault)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.MANAGE_VAULT
            )
        }

        findViewById<View>(R.id.cardVaultSwitchTree).setOnClickListener { openTreeSwitcherDialog() }
        findViewById<View>(R.id.cardVaultMerge).setOnClickListener {
            val activeId = treeId.ifEmpty { TreePreferences.getActiveTreeId(this) }
            val intent = Intent(this, MergeBranchesActivity::class.java).apply {
                if (activeId.isNotEmpty()) {
                    putExtra("TREE_ID", activeId)
                    putExtra("treeId", activeId)
                }
            }
            startActivity(intent)
        }
        findViewById<View>(R.id.cardVaultPrivacy).setOnClickListener {
            val activeId = treeId.ifEmpty { TreePreferences.getActiveTreeId(this) }
            val intent = Intent(this, PrivacyControlsActivity::class.java).apply {
                if (activeId.isNotEmpty()) putExtra("TREE_ID", activeId)
            }
            startActivity(intent)
        }
        findViewById<View>(R.id.cardVaultExport).setOnClickListener {
            val activeId = treeId.ifEmpty { TreePreferences.getActiveTreeId(this) }
            val intent = Intent(this, ExportTreeActivity::class.java).apply {
                if (activeId.isNotEmpty()) putExtra("TREE_ID", activeId)
                putExtra("TREE_NAME", treeName)
            }
            startActivity(intent)
        }
        findViewById<View>(R.id.cardVaultTheme).setOnClickListener { view ->
            val isDark = ThemePreferences.isDarkTheme(this)
            val nextMode = if (isDark) ThemePreferences.THEME_LIGHT else ThemePreferences.THEME_DARK
            com.example.btproject2.utils.ThemeTransitionController.switchThemeWithLeafGust(
                activity = this,
                anchorView = view,
                targetMode = nextMode
            )
        }
        findViewById<View>(R.id.cardVaultAccount).setOnClickListener { openAccountProfile() }

        cardVaultRecentlyDeleted.setOnClickListener {
            startActivity(Intent(this, DeletedTreesRecoveryActivity::class.java))
        }
        cardVaultDeleteTree.setOnClickListener { handleOwnerDeleteTreeClick() }
        cardVaultLeaveTree.setOnClickListener { handleCollaboratorLeaveTreeClick() }
        cardVaultSecurityPin.setOnClickListener {
            val mode = if (ownerHasVaultPin) ClanVaultPinActivity.MODE_MANAGE else ClanVaultPinActivity.MODE_SETUP_FIRST_CLAN
            startActivity(ClanVaultPinActivity.createIntent(this, mode, treeName))
        }

        updateThemeRow()
    }

    private val accessGuard = com.example.btproject2.sync.ActiveTreeAccessGuard()

    override fun onStart() {
        super.onStart()
        com.example.btproject2.utils.ThemeTransitionController.consumePendingGustIfAny(this)
        CentralTreeSynchronizer.getInstance().registerListener(syncListener)
        NetworkStateMonitor.startMonitoring(this)
        NetworkStateMonitor.addListener(networkListener)
        startSyncPulse()
        bindPrivacyIndicatorBadge()
        val effectiveTreeId = treeId.ifBlank { TreePreferences.getActiveTreeId(this) }
        accessGuard.attach(this, effectiveTreeId) { loadVaultOverview() }
    }

    override fun onResume() {
        super.onResume()
        treeId = TreePreferences.getActiveTreeId(this).ifEmpty { treeId }
        treeName = TreePreferences.getActiveTreeName(this).ifBlank { treeName }
        FloatingNavigationCoordinator.setup(
            activity = this,
            activeTab = FloatingNavigationCoordinator.NavTab.MANAGE,
            treeIdProvider = { treeId }
        )

        findViewById<View?>(R.id.btnGuidedTourManageVault)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.MANAGE_VAULT
            )
        }
        updateThemeRow()
        loadVaultOverview()
        bindPrivacyIndicatorBadge()
    }

    override fun onStop() {
        accessGuard.detach()
        syncDotAnimator?.cancel()
        syncDotAnimator = null
        privacyBadgeBinding?.release()
        privacyBadgeBinding = null
        super.onStop()
    }

    override fun onDestroy() {
        syncDotAnimator?.cancel()
        syncDotAnimator = null
        CentralTreeSynchronizer.getInstance().unregisterListener(syncListener)
        NetworkStateMonitor.removeListener(networkListener)
        super.onDestroy()
    }

    private fun startSyncPulse() {
        syncDotAnimator?.cancel()
        val dot = findViewById<View?>(R.id.viewVaultSyncDot) ?: return
        val sx = ObjectAnimator.ofFloat(dot, View.SCALE_X, 1f, 1.38f).apply {
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            duration = 1000L
        }
        val sy = ObjectAnimator.ofFloat(dot, View.SCALE_Y, 1f, 1.38f).apply {
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            duration = 1000L
        }
        syncDotAnimator = AnimatorSet().apply {
            interpolator = DecelerateInterpolator()
            playTogether(sx, sy)
            start()
        }
    }

    private fun updateThemeRow() {
        val isDark = ThemePreferences.isDarkTheme(this)
        ivVaultThemeIcon.setImageResource(if (isDark) R.drawable.ic_pillar_sun else R.drawable.ic_pillar_moon)
        tvVaultThemeSub.text = if (isDark) "Warm Obsidian · Tap to switch" else "Light Parchment · Tap to switch"
    }

    private fun loadVaultOverview() {
        val currentUser = authHelper.getCurrentUser()
        val uid = currentUser?.uid.orEmpty()
        val displayName = currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: currentUser?.email?.substringBefore("@")?.replaceFirstChar { it.uppercase() }
            ?: "User"

        tvVaultAccountSub.text = "$displayName · Sign out or manage account"
        tvVaultTreeName.text = treeName
        tvVaultSwitchSub.text = "$treeName active · Join via invite code"

        val cached = if (treeId.isNotEmpty()) FirestoreHelper.getCachedPersons(treeId) else null
        if (!cached.isNullOrEmpty()) {
            bindPersonsCompleteness(cached)
        } else {
            vaultCrestRing.setCrest(treeName.firstOrNull()?.toString() ?: "K", 0)
        }

        if (uid.isNotEmpty()) {
            cachedTrees = FirestoreHelper.filterActiveTrees(TreePreferences.getRememberedTreesForUser(this, uid))
            firestoreHelper.loadAllSwitcherTrees(uid,
                onResult = { snapshot ->
                    if (!isFinishing && !isDestroyed) {
                        val activeTrees = snapshot.activeTrees
                        cachedTrees = activeTrees
                        TreePreferences.saveUserTreesList(this@ManageVaultActivity, uid, activeTrees)
                        val activeMatch = activeTrees.firstOrNull { it.id == treeId }
                        if (activeMatch != null && activeMatch.name.isNotBlank()) {
                            treeName = activeMatch.name
                            tvVaultTreeName.text = treeName
                            val treeWord = if (snapshot.activeCount == 1) "tree" else "trees"
                            tvVaultSwitchSub.text = "$treeName active · ${snapshot.activeCount} $treeWord synced"
                        }
                    }
                },
                onError = {}
            )

            // Refresh Owner's Security PIN status and any recoverable deleted trees
            firestoreHelper.getUserProfile(uid,
                onSuccess = { profile ->
                    if (isFinishing || isDestroyed) return@getUserProfile
                    ownerHasVaultPin = profile?.hasVaultPin == true
                    updateSecurityPinStatusUi()
                },
                onFailure = {}
            )

            firestoreHelper.getSoftDeletedTreesForOwner(uid,
                onSuccess = { deletedTrees ->
                    if (isFinishing || isDestroyed) return@getSoftDeletedTreesForOwner
                    if (deletedTrees.isNotEmpty()) {
                        divVaultRecentlyDeleted.visibility = View.VISIBLE
                        cardVaultRecentlyDeleted.visibility = View.VISIBLE
                        val latest = deletedTrees.first()
                        val daysLeft = com.example.btproject2.utils.ClanVaultPinManager.daysRemainingInRecovery(latest.purgeAfter)
                        tvVaultRecentlyDeletedSub.text = if (deletedTrees.size == 1) {
                            "${latest.name} · $daysLeft day(s) left to restore"
                        } else {
                            "${deletedTrees.size} trees saved · Tap to restore within 30 days"
                        }
                    } else {
                        divVaultRecentlyDeleted.visibility = View.GONE
                        cardVaultRecentlyDeleted.visibility = View.GONE
                    }
                },
                onFailure = {
                    if (!isFinishing && !isDestroyed) {
                        divVaultRecentlyDeleted.visibility = View.GONE
                        cardVaultRecentlyDeleted.visibility = View.GONE
                    }
                }
            )
        }

        if (treeId.isEmpty()) {
            currentTreeIsStrictOwner = false
            applyTreeRoleActionVisibility(hasActiveTree = false, strictOwner = false)
            return
        }

        firestoreHelper.getTree(treeId,
            onSuccess = { tree ->
                if (isFinishing || isDestroyed) return@getTree
                if (tree != null && tree.name.isNotBlank()) {
                    treeName = tree.name
                    tvVaultTreeName.text = treeName
                    tvVaultSwitchSub.text = "$treeName active · Join via invite code"
                }
                val isDisplayOwner = tree == null || tree.isOwnedBy(uid)
                val isStrictOwner = tree != null && tree.isStrictOwner(uid)
                currentTreeIsStrictOwner = isStrictOwner
                applyTreeRoleActionVisibility(hasActiveTree = tree != null, strictOwner = isStrictOwner)

                if (isDisplayOwner) {
                    tvVaultRoleSubtitle.text = "Owner · $displayName · Cloud Synced"
                } else {
                    firestoreHelper.getUserMembership(uid, treeId,
                        onSuccess = { member ->
                            if (!isFinishing && !isDestroyed) {
                                val role = member?.role?.ifBlank { "Viewer" } ?: "Viewer"
                                tvVaultRoleSubtitle.text = "$role · $displayName · Cloud Synced"
                            }
                        },
                        onFailure = {
                            if (!isFinishing && !isDestroyed) {
                                tvVaultRoleSubtitle.text = "Member · $displayName · Cloud Synced"
                            }
                        }
                    )
                }
            },
            onFailure = {
                tvVaultRoleSubtitle.text = "$displayName · Cloud Synced"
            }
        )

        firestoreHelper.getPersonsByTree(treeId,
            onSuccess = { persons ->
                if (!isFinishing && !isDestroyed) {
                    FirestoreHelper.setCachedPersons(persons)
                    bindPersonsCompleteness(persons)
                }
            },
            onFailure = {}
        )
    }

    private fun bindPersonsCompleteness(persons: List<Person>) {
        val pct = ArchiveVaultMetrics.computeCompletenessPercent(persons)
        val initial = treeName.firstOrNull()?.uppercaseChar()?.toString() ?: "K"
        vaultCrestRing.setCrest(initial, pct)
        tvVaultCompleteness.text = "$pct% Complete"
    }

    private fun openTreeSwitcherDialog() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        val trees = FirestoreHelper.filterActiveTrees(
            cachedTrees.ifEmpty { TreePreferences.getRememberedTreesForUser(this, uid) }
        )
        if (trees.isEmpty() && treeId.isBlank()) {
            startActivity(
                Intent(this, CreateTreeActivity::class.java).apply {
                    putExtra(CreateTreeActivity.EXTRA_RETURN_TO_HOME, true)
                }
            )
            return
        }
        FamilyTreeSwitcherBottomSheet.show(
            activity = this,
            activeTreeId = treeId,
            onTreeSelected = { selected ->
                treeId = selected.tree.id
                treeName = selected.tree.name
                loadVaultOverview()
            },
            onTreeRenamed = { renamedId, newName ->
                if (renamedId == treeId) {
                    treeName = newName
                }
                loadVaultOverview()
            }
        )
    }

    private fun openAccountProfile() {
        val user = authHelper.getCurrentUser()
        if (DemoAccountRepository.isAdminEmail(user?.email)) {
            SuperAdminProfileBottomSheet.newInstance()
                .show(supportFragmentManager, SuperAdminProfileBottomSheet.TAG)
            return
        }
        val sheet = ClanProfileBottomSheet.newInstance(treeId)
        sheet.onProfileUpdated = { newName ->
            tvVaultAccountSub.text = "$newName · Sign out or manage account"
            loadVaultOverview()
        }
        sheet.show(supportFragmentManager, ClanProfileBottomSheet.TAG)
    }

    private fun updateSecurityPinStatusUi() {
        tvVaultSecurityPinStatus.text = if (ownerHasVaultPin) "Active" else "Set up"
        val colorRes = if (ownerHasVaultPin) R.color.pillar_sage else R.color.pillar_accent
        tvVaultSecurityPinStatus.setTextColor(androidx.core.content.ContextCompat.getColor(this, colorRes))
    }

    private fun applyTreeRoleActionVisibility(hasActiveTree: Boolean, strictOwner: Boolean) {
        if (!hasActiveTree) {
            divVaultTreeLifecycle.visibility = View.GONE
            cardVaultDeleteTree.visibility = View.GONE
            cardVaultLeaveTree.visibility = View.GONE
            divVaultSecurityPin.visibility = View.GONE
            cardVaultSecurityPin.visibility = View.GONE
            return
        }
        divVaultTreeLifecycle.visibility = View.VISIBLE
        if (strictOwner) {
            cardVaultDeleteTree.visibility = View.VISIBLE
            tvVaultDeleteTreeSub.text = "Moves $treeName to 30-day recovery"
            cardVaultLeaveTree.visibility = View.GONE
            divVaultSecurityPin.visibility = View.VISIBLE
            cardVaultSecurityPin.visibility = View.VISIBLE
            updateSecurityPinStatusUi()
        } else {
            cardVaultDeleteTree.visibility = View.GONE
            cardVaultLeaveTree.visibility = View.VISIBLE
            tvVaultLeaveTreeSub.text = "Removes only your access · $treeName stays intact"
            divVaultSecurityPin.visibility = View.GONE
            cardVaultSecurityPin.visibility = View.GONE
        }
    }

    private fun handleOwnerDeleteTreeClick() {
        val activeId = treeId.ifEmpty { TreePreferences.getActiveTreeId(this) }
        if (activeId.isBlank() || !currentTreeIsStrictOwner) return

        if (!ownerHasVaultPin) {
            KinTraceModalDialog.Builder(this)
                .setTitle("Set Security PIN First")
                .setMessage("To protect $treeName from unauthorized deletion, set a 4-digit Security PIN once before moving any clan to recovery.")
                .setPositiveButton("Set Security PIN") { _, _ ->
                    startActivity(
                        ClanVaultPinActivity.createIntent(
                            context = this,
                            mode = ClanVaultPinActivity.MODE_SETUP_FIRST_CLAN,
                            treeName = treeName
                        )
                    )
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        startActivity(DeleteClanActivity.createIntent(this, activeId))
    }

    private fun handleCollaboratorLeaveTreeClick() {
        val activeId = treeId.ifEmpty { TreePreferences.getActiveTreeId(this) }
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (activeId.isBlank() || uid.isBlank()) return
        val userName = authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() } ?: "Member"

        KinTraceModalDialog.Builder(this)
            .setTitle("Leave $treeName?")
            .setMessage("Only your own access will be removed. All family records inside $treeName stay completely untouched for the Owner.")
            .setPositiveButton("Leave Family Tree") { _, _ ->
                firestoreHelper.leaveSharedTree(
                    treeId = activeId,
                    userId = uid,
                    userName = userName,
                    context = this,
                    onSuccess = {
                        if (isFinishing || isDestroyed) return@leaveSharedTree
                        com.example.btproject2.utils.KinTraceAlert.show(this, "You left $treeName.")
                        val homeIntent = Intent(this, HomeActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        startActivity(homeIntent)
                        finish()
                    },
                    onFailure = { err ->
                        if (!isFinishing && !isDestroyed) {
                            com.example.btproject2.utils.KinTraceAlert.show(
                                this,
                                err.message ?: "Could not leave family tree. Try again."
                            )
                        }
                    }
                )
            }
            .setNegativeButton("Stay in Clan", null)
            .show()
    }
}
