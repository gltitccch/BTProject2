package com.example.btproject2.ui.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.example.btproject2.engine.KinshipTitleHelper
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.FamilyMoment
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.MomentComment
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.sync.AffectedScreen
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.sync.SyncChangeType
import com.example.btproject2.sync.SyncEventListener
import com.example.btproject2.sync.TreeSyncEvent
import com.example.btproject2.ui.adapters.FamilyMomentAdapter
import com.example.btproject2.ui.dialogs.HeritagePassBottomSheetDialog
import com.example.btproject2.ui.dialogs.MomentLightboxDialog
import com.example.btproject2.ui.dialogs.ShareMomentBottomSheet
import com.example.btproject2.utils.FamilyMomentPolicy
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.OnboardingPreferences
import com.example.btproject2.utils.ThemePreferences
import com.example.btproject2.utils.TreePreferences
import com.example.btproject2.utils.TreePrivacyPolicyEngine
import com.google.firebase.firestore.ListenerRegistration

class FamilyMomentsActivity : AppCompatActivity(), SyncEventListener {

    override val subscriberKey: String = "FamilyMomentsActivity"
    override val screenType: AffectedScreen = AffectedScreen.FAMILY_MOMENTS
    override val interestedTreeId: String?
        get() = treeId.ifBlank { null }

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()

    private var treeId: String = ""
    private var activeTree: FamilyTree? = null
    private var treePersons: List<Person> = emptyList()
    private var privacySettings: PrivacySettings? = null
    private var effectiveRole: TreePrivacyPolicyEngine.EffectiveTreeRole =
        TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
    private var roleLabel: String = "Viewer"
    private var isOwner: Boolean = false
    private var currentUserName: String = ""
    private var currentUserPersonId: String = ""
    private var focalPerson: Person? = null
    private var resolvedTitles: Map<String, String> = emptyMap()

    private var activeOccasionFilter: String = FamilyMoment.OCCASION_ALL
    private var liveMoments: MutableList<FamilyMoment> = mutableListOf()
    private var totalTreeMomentCount: Int = 0
    private var currentPageLimit: Int = 15
    private var momentsListener: ListenerRegistration? = null
    private var pendingOpenComposer: Boolean = false
    private var pretagPersonId: String = ""
    private var focusMomentId: String = ""

    private lateinit var tvClanTitle: TextView
    private lateinit var tvClanMeta: TextView
    private lateinit var tvTierChip: TextView
    private lateinit var layoutOccasionFilters: LinearLayout
    private lateinit var scrollMomentsMain: androidx.core.widget.NestedScrollView
    private lateinit var rvMoments: RecyclerView
    private lateinit var btnLoadMore: TextView
    private lateinit var layoutEmpty: LinearLayout
    private lateinit var tvEmptyTitle: TextView
    private lateinit var pbLoading: ProgressBar
    private lateinit var adapter: FamilyMomentAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePreferences.applyTheme(ThemePreferences.getThemeMode(this))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_family_moments)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: TreePreferences.getActiveTreeId(this)
        pendingOpenComposer = intent.getBooleanExtra("OPEN_COMPOSER", false)
        pretagPersonId = intent.getStringExtra("PRETAG_PERSON_ID").orEmpty()
        focusMomentId = intent.getStringExtra("FOCUS_MOMENT_ID").orEmpty()

        tvClanTitle = findViewById(R.id.tvMomentsClanTitle)
        tvClanMeta = findViewById(R.id.tvMomentsClanMeta)
        tvTierChip = findViewById(R.id.tvMomentsTierChip)
        layoutOccasionFilters = findViewById(R.id.layoutOccasionFilters)
        scrollMomentsMain = findViewById(R.id.scrollMomentsMain)
        rvMoments = findViewById(R.id.rvFamilyMoments)
        btnLoadMore = findViewById(R.id.btnLoadMoreMoments)
        layoutEmpty = findViewById(R.id.layoutMomentsEmpty)
        tvEmptyTitle = findViewById(R.id.tvMomentsEmptyTitle)
        pbLoading = findViewById(R.id.pbMomentsLoading)

        adapter = FamilyMomentAdapter(
            context = this,
            onPhotoClicked = { moment, photoIndex ->
                val meta = "${moment.authorName} · ${moment.place.ifBlank { moment.occasion }}"
                MomentLightboxDialog.newInstance(
                    photos = moment.photos,
                    startIndex = photoIndex,
                    metaTitle = meta,
                    captionText = moment.caption
                ).show(supportFragmentManager, MomentLightboxDialog.TAG)
            },
            onTaggedPersonClicked = { personId ->
                val intent = Intent(this, MemberDetailActivity::class.java).apply {
                    putExtra("personId", personId)
                    putExtra("TREE_ID", treeId)
                    putExtra("isViewer", !effectiveRole.hasEditRights)
                }
                startActivity(intent)
            },
            onReactionClicked = { moment, reactionType ->
                handleReaction(moment, reactionType)
            },
            onSendCommentClicked = { moment, commentText ->
                handleSendComment(moment, commentText)
            },
            onDeleteClicked = { moment ->
                confirmDeleteMoment(moment)
            }
        )

        rvMoments.layoutManager = LinearLayoutManager(this)
        rvMoments.adapter = adapter

        findViewById<View>(R.id.btnMomentsBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnShareMomentTop).setOnClickListener { openShareComposer() }
        findViewById<View>(R.id.btnShareFirstMoment).setOnClickListener { openShareComposer() }
        tvTierChip.setOnClickListener {
            if (activeTree?.isPremium != true) {
                openHeritagePassUpgrade()
            } else {
                KinTraceAlert.show(this, "Heritage Pass active — up to ${FamilyMomentPolicy.maxMomentsForTree(activeTree)} Moments & 3 photos per post.")
            }
        }
        btnLoadMore.setOnClickListener { loadMoreMoments() }

        renderOccasionFilterChips()
        CentralTreeSynchronizer.getInstance().registerListener(this)
        loadAllContextAndStream()
    }

    override fun onDestroy() {
        momentsListener?.remove()
        momentsListener = null
        CentralTreeSynchronizer.getInstance().unregisterListener(this)
        super.onDestroy()
    }

    override fun onSyncEvent(event: TreeSyncEvent) {
        if (event.treeId == treeId &&
            (event.changeType == SyncChangeType.MOMENT_CHANGED ||
                event.changeType == SyncChangeType.PRIVACY_SETTINGS_CHANGED ||
                event.scope.isScreenAffected(AffectedScreen.FAMILY_MOMENTS))
        ) {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    refreshQuotaCount()
                }
            }
        }
    }

    private fun loadAllContextAndStream() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (treeId.isBlank() || uid.isBlank()) {
            layoutEmpty.visibility = View.VISIBLE
            return
        }

        pbLoading.visibility = View.VISIBLE
        firestoreHelper.getUserProfile(uid, onSuccess = { profile ->
            val pName = "${profile?.firstName.orEmpty()} ${profile?.lastName.orEmpty()}".trim()
            currentUserName = pName.ifBlank {
                authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() }
                    ?: authHelper.getCurrentUser()?.email?.substringBefore('@')
                    ?: "Family Member"
            }
        }, onFailure = {})

        firestoreHelper.getTree(treeId, onSuccess = { tree ->
            activeTree = tree
            tvClanTitle.text = if (!tree?.name.isNullOrBlank()) "${tree?.name} Moments" else "Family Moments"

            firestoreHelper.getPrivacySettings(treeId, onSuccess = { priv ->
                privacySettings = priv
                firestoreHelper.getTreeMembers(treeId, onSuccess = { members ->
                    val membership = members.find { it.userId == uid }
                    effectiveRole = TreePrivacyPolicyEngine.resolveEffectiveRole(
                        currentUserId = uid,
                        tree = tree,
                        member = membership,
                        privacy = priv
                    )
                    isOwner = effectiveRole.isOwnerOrCoOwner
                    roleLabel = when (effectiveRole) {
                        TreePrivacyPolicyEngine.EffectiveTreeRole.OWNER -> "Owner"
                        TreePrivacyPolicyEngine.EffectiveTreeRole.CO_OWNER -> "Co-Owner"
                        TreePrivacyPolicyEngine.EffectiveTreeRole.BACKUP_STEWARD -> "Steward"
                        TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR -> "Editor"
                        TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER -> "Viewer"
                        else -> "Guest"
                    }

                    if (!FamilyMomentPolicy.canPostOrInteract(roleLabel, isOwner) || !effectiveRole.hasActiveAccess) {
                        pbLoading.visibility = View.GONE
                        KinTraceAlert.show(this, "Only approved members of this tree can view Family Moments.")
                        finish()
                        return@getTreeMembers
                    }

                    loadPersonsAndAttachMomentsStream(uid)
                }, onFailure = {
                    isOwner = tree?.isOwnedBy(uid) == true
                    effectiveRole = if (isOwner) {
                        TreePrivacyPolicyEngine.EffectiveTreeRole.OWNER
                    } else {
                        TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                    }
                    roleLabel = if (isOwner) "Owner" else "Viewer"
                    loadPersonsAndAttachMomentsStream(uid)
                })
            }, onFailure = {
                loadPersonsAndAttachMomentsStream(uid)
            })
        }, onFailure = {
            pbLoading.visibility = View.GONE
            KinTraceAlert.show(this, "Could not load family tree.")
        })
    }

    private fun loadPersonsAndAttachMomentsStream(uid: String) {
        firestoreHelper.getPersonsByTree(treeId, onSuccess = { persons ->
            treePersons = persons
            val activeFocalId = OnboardingPreferences.getStarterGuideSelfPersonId(this, treeId, uid)
            focalPerson = persons.find { activeFocalId.isNotBlank() && it.id == activeFocalId }
                ?: persons.find { it.createdBy == uid }
                ?: persons.firstOrNull()
            currentUserPersonId = focalPerson?.id.orEmpty()

            resolvedTitles = if (focalPerson != null && persons.isNotEmpty()) {
                KinshipTitleHelper.resolveAllTitles(persons, focalPerson)
            } else {
                emptyMap()
            }

            attachMomentsListener()
            refreshQuotaCount()

            if (pendingOpenComposer) {
                pendingOpenComposer = false
                openShareComposer()
            }
        }, onFailure = {
            attachMomentsListener()
        })
    }

    private fun attachMomentsListener() {
        momentsListener?.remove()
        momentsListener = firestoreHelper.listenToTreeMoments(
            treeId = treeId,
            limit = currentPageLimit,
            onUpdate = { list ->
                pbLoading.visibility = View.GONE
                liveMoments.clear()
                liveMoments.addAll(list)
                if (list.size > totalTreeMomentCount) {
                    totalTreeMomentCount = list.size
                }
                bindFilteredFeed()
                updateBannerMeta()
            },
            onError = { err ->
                pbLoading.visibility = View.GONE
                bindFilteredFeed()
                KinTraceAlert.show(this, "Moments sync paused: ${err.message ?: "Check connection"}")
            }
        )
    }

    private fun loadMoreMoments() {
        val oldestTs = liveMoments.minOfOrNull { it.createdAt } ?: return
        btnLoadMore.isEnabled = false
        btnLoadMore.text = "Loading..."
        firestoreHelper.loadOlderTreeMoments(
            treeId = treeId,
            beforeTimestamp = oldestTs,
            limit = 15,
            onSuccess = { older ->
                btnLoadMore.isEnabled = true
                btnLoadMore.text = "Load Older Moments"
                if (older.isNotEmpty()) {
                    val existingIds = liveMoments.map { it.id }.toSet()
                    liveMoments.addAll(older.filter { it.id !in existingIds })
                    bindFilteredFeed()
                }
                if (older.size < 15) {
                    btnLoadMore.visibility = View.GONE
                }
            },
            onFailure = {
                btnLoadMore.isEnabled = true
                btnLoadMore.text = "Load Older Moments"
            }
        )
    }

    private fun refreshQuotaCount() {
        firestoreHelper.getTreeMomentsCount(treeId, onSuccess = { count ->
            totalTreeMomentCount = count
            updateBannerMeta()
        })
    }

    private fun updateBannerMeta() {
        val tree = activeTree
        val maxAllowed = FamilyMomentPolicy.maxMomentsForTree(tree)
        val used = maxOf(totalTreeMomentCount, liveMoments.size)
        val tierWord = if (tree?.isPremium == true) "Heritage Pass" else "Free · Upgrade"
        tvTierChip.text = tierWord
        tvClanMeta.text = "Private vault · $used of $maxAllowed memories · Viewing as $roleLabel"
    }

    private fun bindFilteredFeed() {
        val filtered = if (activeOccasionFilter == FamilyMoment.OCCASION_ALL) {
            liveMoments.toList()
        } else {
            liveMoments.filter { it.occasion.equals(activeOccasionFilter, ignoreCase = true) }
        }

        val uid = authHelper.getCurrentUserId().orEmpty()
        adapter.updateData(
            newMoments = filtered,
            allPersons = treePersons,
            titlesMap = resolvedTitles,
            focalId = focalPerson?.id.orEmpty(),
            userId = uid,
            roleString = roleLabel,
            ownerFlag = isOwner,
            privacy = privacySettings,
            effectiveTreeRole = effectiveRole
        )

        if (filtered.isEmpty()) {
            layoutEmpty.visibility = View.VISIBLE
            rvMoments.visibility = View.GONE
            tvEmptyTitle.text = if (activeOccasionFilter == FamilyMoment.OCCASION_ALL) {
                "Share your family's first memory"
            } else {
                "No $activeOccasionFilter moments yet"
            }
            btnLoadMore.visibility = View.GONE
        } else {
            layoutEmpty.visibility = View.GONE
            rvMoments.visibility = View.VISIBLE
            btnLoadMore.visibility = if (liveMoments.size >= currentPageLimit) View.VISIBLE else View.GONE
            val targetId = focusMomentId
            if (targetId.isNotBlank()) {
                val targetIndex = filtered.indexOfFirst { it.id == targetId }
                if (targetIndex >= 0) {
                    focusMomentId = ""
                    rvMoments.post {
                        val child = rvMoments.getChildAt(targetIndex)
                        if (child != null) {
                            scrollMomentsMain.smoothScrollTo(0, rvMoments.top + child.top)
                        } else {
                            rvMoments.scrollToPosition(targetIndex)
                        }
                    }
                }
            }
        }
    }

    private fun renderOccasionFilterChips() {
        layoutOccasionFilters.removeAllViews()
        val density = resources.displayMetrics.density
        FamilyMoment.FILTER_OCCASIONS.forEach { occ ->
            val selected = occ == activeOccasionFilter
            val chip = TextView(this).apply {
                text = occ
                textSize = 11.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, if (selected) R.color.pillar_accent_fg else R.color.pillar_ink_2))
                setBackgroundResource(if (selected) R.drawable.bg_moment_pill_active else R.drawable.bg_moment_pill_idle)
                setPadding((13 * density).toInt(), (7 * density).toInt(), (13 * density).toInt(), (7 * density).toInt())
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.marginEnd = (6 * density).toInt()
                layoutParams = lp
                setOnClickListener {
                    activeOccasionFilter = occ
                    renderOccasionFilterChips()
                    bindFilteredFeed()
                }
            }
            layoutOccasionFilters.addView(chip)
        }
    }

    private fun openShareComposer() {
        if (!FamilyMomentPolicy.canPostOrInteract(roleLabel, isOwner) || !effectiveRole.hasActiveAccess) {
            KinTraceAlert.show(this, "Only approved family members can share Moments.")
            return
        }
        val used = maxOf(totalTreeMomentCount, liveMoments.size)
        val eligibility = FamilyMomentPolicy.evaluatePostEligibility(
            tree = activeTree,
            currentMomentCount = used,
            requestedPhotoCount = 1
        )
        if (!eligibility.allowed) {
            KinTraceAlert.show(this, eligibility.message)
            if (eligibility.needsHeritagePassUpgrade) {
                openHeritagePassUpgrade()
            }
            return
        }

        val sheet = ShareMomentBottomSheet.newInstance(
            treeId = treeId,
            tree = activeTree,
            currentMomentCount = used,
            persons = treePersons,
            currentUserRole = roleLabel,
            authorPersonId = currentUserPersonId,
            authorDisplayName = currentUserName,
            pretagPersonId = pretagPersonId
        ).apply {
            onMomentPosted = {
                pretagPersonId = ""
                refreshQuotaCount()
            }
            onRequestUpgradePass = {
                openHeritagePassUpgrade()
            }
        }
        sheet.show(supportFragmentManager, ShareMomentBottomSheet.TAG)
    }

    private fun openHeritagePassUpgrade() {
        val tree = activeTree ?: return
        val passSheet = HeritagePassBottomSheetDialog.newInstance(
            treeId = tree.id,
            treeName = tree.name.ifBlank { "Family Tree" },
            currentQuota = tree.effectiveQuota,
            currentCount = tree.memberCount,
            isPremium = tree.isPremium
        ).apply {
            onPassUnlocked = {
                activeTree = tree.copy(
                    isPremium = true,
                    momentQuota = FamilyTree.HERITAGE_PASS_MOMENTS_CAP
                )
                updateBannerMeta()
                KinTraceAlert.show(this@FamilyMomentsActivity, "Heritage Pass unlocked! You can now share up to 300 Moments & 3 photos per post.")
            }
        }
        passSheet.show(supportFragmentManager, "HeritagePassMoments")
    }

    private fun handleReaction(moment: FamilyMoment, reactionType: String) {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isBlank()) return
        val firstName = currentUserName.substringBefore(" ").ifBlank { "Member" }
        firestoreHelper.toggleMomentReaction(
            treeId = treeId,
            momentId = moment.id,
            userId = uid,
            displayFirstName = firstName,
            reactionType = reactionType,
            onFailure = { err ->
                KinTraceAlert.show(this, "Could not update reaction: ${err.message}")
            }
        )
    }

    private fun handleSendComment(moment: FamilyMoment, commentText: String) {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isBlank() || commentText.isBlank()) return
        val comment = MomentComment(
            authorUserId = uid,
            authorPersonId = currentUserPersonId,
            authorName = currentUserName.ifBlank { "Family Member" },
            text = commentText
        )
        firestoreHelper.addMomentComment(
            treeId = treeId,
            momentId = moment.id,
            comment = comment,
            onFailure = { err ->
                KinTraceAlert.show(this, "Could not post note: ${err.message}")
            }
        )
    }

    private fun confirmDeleteMoment(moment: FamilyMoment) {
        val isModeration = moment.authorUserId != authHelper.getCurrentUserId().orEmpty()
        val actionWord = if (isModeration) "Remove" else "Delete"
        KinTraceModalDialog.Builder(this)
            .setTitle("$actionWord Family Moment?")
            .setMessage("This photo memory and its notes will be removed from the family journal.")
            .setPositiveButton(actionWord) { d, _ ->
                d.dismiss()
                firestoreHelper.deleteFamilyMoment(
                    treeId = treeId,
                    momentId = moment.id,
                    taggedPersonIds = moment.taggedPersonIds,
                    onSuccess = {
                        KinTraceAlert.show(this, "Family Moment removed.")
                        refreshQuotaCount()
                    },
                    onFailure = { err ->
                        KinTraceAlert.show(this, "Could not remove moment: ${err.message}")
                    }
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
