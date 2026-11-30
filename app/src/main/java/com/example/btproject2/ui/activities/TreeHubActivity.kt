package com.example.btproject2.ui.activities

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.btproject2.R
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.Person
import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.SyncChangeType
import com.example.btproject2.sync.SyncEventListener
import com.example.btproject2.sync.TreeSyncEvent
import com.example.btproject2.ui.dialogs.FamilyTreeSwitcherBottomSheet
import com.example.btproject2.ui.navigation.FloatingNavigationCoordinator
import com.example.btproject2.ui.views.TreeConstellationPreviewView
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.ArchiveVaultMetrics
import com.example.btproject2.utils.NetworkStateMonitor
import com.example.btproject2.utils.OnboardingPreferences
import com.example.btproject2.utils.TreePreferences

/**
 * Pure UI/UX Hub for Pillar 2 (`Tree`):
 * Displays live animated constellation preview of the active tree and routes directly
 * to InteractiveTreeActivity, FamilyTreeActivity (Pedigree / Fan Chart), TreeAuditActivity,
 * and FamilyRecordsActivity without altering any business logic.
 */
class TreeHubActivity : AppCompatActivity() {

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()
    private var treeId: String = ""
    private var treeName: String = "Family Tree"

    private lateinit var tvTreeHubSub: TextView
    private lateinit var treePreview: TreeConstellationPreviewView
    private var liveDotAnimator: AnimatorSet? = null

    private val syncListener = object : SyncEventListener {
        override val subscriberKey: String = "TreeHubActivity@${System.identityHashCode(this)}"
        override val screenType: AffectedScreen = AffectedScreen.ALL_SCREENS
        override val interestedTreeId: String? = null

        override fun onSyncEvent(event: TreeSyncEvent) {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    if (event.changeType == SyncChangeType.ACTIVE_TREE_SWITCHED && event.treeId.isNotBlank()) {
                        treeId = event.treeId
                        treeName = TreePreferences.getActiveTreeName(this@TreeHubActivity).ifBlank { "Family Tree" }
                    } else if (event.changeType == SyncChangeType.TREE_RENAMED && event.treeId == treeId) {
                        val renamed = event.relationshipChange?.newValue
                        if (!renamed.isNullOrBlank()) treeName = renamed
                    }
                    loadTreeOverview()
                }
            }
        }
    }

    private val networkListener: (NetworkStateMonitor.NetworkState) -> Unit = { state ->
        FloatingNavigationCoordinator.updateNetworkState(this, state) {
            loadTreeOverview()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tree_hub)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)
        treeName = TreePreferences.getActiveTreeName(this).ifBlank { "Family Tree" }

        tvTreeHubSub = findViewById(R.id.tvTreeHubSub)
        tvTreeHubSub.setOnClickListener {
            FamilyTreeSwitcherBottomSheet.show(
                activity = this,
                activeTreeId = treeId,
                onTreeSelected = { selected ->
                    treeId = selected.tree.id
                    treeName = selected.tree.name.ifBlank { "Family Tree" }
                    loadTreeOverview()
                },
                onTreeRenamed = { renamedId, newName ->
                    if (renamedId == treeId) {
                        treeName = newName
                        loadTreeOverview()
                    }
                }
            )
        }
        treePreview = findViewById(R.id.treeConstellationPreview)
        AdaptiveLayoutHelper.applySerifHeading(findViewById(R.id.tvTreeHubTitle))

        AdaptiveLayoutHelper.applyMaxContentWidth(findViewById(R.id.layoutTreeHubContent))
        AdaptiveLayoutHelper.applySafeSystemBarInsets(
            findViewById(R.id.layoutTreeHubContent),
            findViewById(R.id.containerFloatingNav),
            extraTopDp = 8,
            extraBottomDp = 10
        )

        FloatingNavigationCoordinator.setup(
            activity = this,
            activeTab = FloatingNavigationCoordinator.NavTab.TREE,
            treeIdProvider = { treeId }
        )

        findViewById<View?>(R.id.btnGuidedTourTreeHub)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.TREE_HUB
            )
        }

        val openInteractiveTree = View.OnClickListener {
            OnboardingPreferences.setMilestoneCanvasInspected(this, true)
            val uid = authHelper.getCurrentUserId().orEmpty()
            if (uid.isNotEmpty()) {
                firestoreHelper.saveOnboardingState(uid, OnboardingPreferences.getOnboardingState(this))
            }
            val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
                putExtra("viewMode", "MAIN")
            }
            startActivity(intent)
        }

        findViewById<View>(R.id.cardOpenInteractiveTree).setOnClickListener(openInteractiveTree)
        findViewById<View>(R.id.btnLaunchInteractiveTree).setOnClickListener(openInteractiveTree)

        findViewById<View>(R.id.cardOpenPedigree).setOnClickListener {
            val intent = Intent(this, FamilyTreeActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }

        findViewById<View>(R.id.cardOpenFanChart).setOnClickListener {
            val intent = Intent(this, FamilyTreeActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
                putExtra("OPEN_TAB", "FAN_CHART")
            }
            startActivity(intent)
        }

        findViewById<View>(R.id.cardTreeHealthAudit).setOnClickListener {
            val intent = Intent(this, TreeAuditActivity::class.java).apply {
                if (treeId.isNotEmpty()) {
                    putExtra("TREE_ID", treeId)
                    putExtra("treeId", treeId)
                }
            }
            startActivity(intent)
        }

        findViewById<View>(R.id.cardTreeDirectory).setOnClickListener {
            val intent = Intent(this, FamilyRecordsActivity::class.java).apply {
                if (treeId.isNotEmpty()) putExtra("TREE_ID", treeId)
            }
            startActivity(intent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val passedId = intent.getStringExtra("TREE_ID") ?: intent.getStringExtra("treeId")
        if (!passedId.isNullOrBlank()) {
            treeId = passedId
        }
        loadTreeOverview()
    }

    override fun onStart() {
        super.onStart()
        CentralTreeSynchronizer.getInstance().registerListener(syncListener)
        NetworkStateMonitor.startMonitoring(this)
        NetworkStateMonitor.addListener(networkListener)
        startLivePulse()
    }

    override fun onResume() {
        super.onResume()
        treeId = TreePreferences.getActiveTreeId(this).ifEmpty { treeId }
        treeName = TreePreferences.getActiveTreeName(this).ifBlank { treeName }
        FloatingNavigationCoordinator.setup(
            activity = this,
            activeTab = FloatingNavigationCoordinator.NavTab.TREE,
            treeIdProvider = { treeId }
        )

        findViewById<View?>(R.id.btnGuidedTourTreeHub)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.TREE_HUB
            )
        }
        loadTreeOverview()
    }

    override fun onStop() {
        liveDotAnimator?.cancel()
        liveDotAnimator = null
        super.onStop()
    }

    override fun onDestroy() {
        liveDotAnimator?.cancel()
        liveDotAnimator = null
        CentralTreeSynchronizer.getInstance().unregisterListener(syncListener)
        NetworkStateMonitor.removeListener(networkListener)
        super.onDestroy()
    }

    private fun startLivePulse() {
        liveDotAnimator?.cancel()
        val dot = findViewById<View?>(R.id.viewTreeLiveDot) ?: return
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
        liveDotAnimator = AnimatorSet().apply {
            interpolator = DecelerateInterpolator()
            playTogether(sx, sy)
            start()
        }
    }

    private fun loadTreeOverview() {
        val activeId = treeId.ifEmpty { TreePreferences.getActiveTreeId(this) }
        if (activeId.isEmpty()) {
            tvTreeHubSub.text = "Select or plant a tree from Home"
            return
        }

        val cached = FirestoreHelper.getCachedPersons(activeId)
        if (!cached.isNullOrEmpty()) {
            bindMembers(cached)
        }

        firestoreHelper.getTree(activeId,
            onSuccess = { tree ->
                if (!isFinishing && !isDestroyed && tree != null && tree.name.isNotBlank()) {
                    treeName = tree.name
                    val current = FirestoreHelper.getCachedPersons(activeId).orEmpty()
                    if (current.isNotEmpty()) bindMembers(current)
                }
            },
            onFailure = {}
        )

        firestoreHelper.getPersonsByTree(activeId,
            onSuccess = { persons ->
                if (!isFinishing && !isDestroyed) {
                    FirestoreHelper.setCachedPersons(persons)
                    bindMembers(persons)
                }
            },
            onFailure = {}
        )
    }

    private fun bindMembers(persons: List<Person>) {
        val genCount = if (persons.isEmpty()) 0 else {
            GenerationHierarchyEngine.computeGenerations1Based(persons).values.maxOrNull() ?: 1
        }
        val relWord = if (persons.size == 1) "relative" else "relatives"
        val genWord = if (genCount == 1) "generation" else "generations"
        tvTreeHubSub.text = "$treeName · $genCount $genWord · ${persons.size} $relWord"

        val initials = ArchiveVaultMetrics.extractPreviewInitials(persons, 5)
        if (initials.isNotEmpty()) {
            treePreview.setPreviewInitials(initials)
        }
    }
}
