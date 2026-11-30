package com.example.btproject2.ui.dialogs

import android.animation.ObjectAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.FragmentActivity
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.firebase.FirestoreHelper.SwitcherTreeEntry
import com.example.btproject2.firebase.FirestoreHelper.SwitcherTreesSnapshot
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.ui.activities.CreateTreeActivity
import com.example.btproject2.ui.activities.JoinTreeActivity
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.TreePreferences
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * Style C Concept 3 Global Family Tree Switcher ("Vault Crest & Switch Ledger").
 * Shared single-source-of-truth switcher across Home, Manage (Archive Vault), and Tree Hub.
 */
class FamilyTreeSwitcherBottomSheet : BottomSheetDialogFragment() {

    private var activeTreeId: String = ""
    private var currentSnapshot: SwitcherTreesSnapshot? = null
    private var searchQuery: String = ""

    private var onTreeSelected: ((SwitcherTreeEntry) -> Unit)? = null
    private var onTreeRenamed: ((String, String) -> Unit)? = null

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()

    // Bound views
    private lateinit var tvSwitcherTitle: TextView
    private lateinit var tvSwitcherSubtitle: TextView
    private lateinit var ivSwitcherRefreshIcon: ImageView
    private lateinit var layoutSwitcherSearch: LinearLayout
    private lateinit var etSwitcherSearch: EditText
    private lateinit var btnSwitcherClearSearch: ImageView
    private lateinit var scrollSwitcherBody: NestedScrollView

    private lateinit var tvKickerActive: TextView
    private lateinit var cardActiveVaultCrest: LinearLayout
    private lateinit var tvActiveCrestInitials: TextView
    private lateinit var ivActiveCrestRings: ImageView
    private lateinit var tvActiveTreeName: TextView
    private lateinit var tvActiveTreeMeta: TextView
    private lateinit var tvActiveTreeSources: TextView
    private lateinit var layoutActiveActions: LinearLayout
    private lateinit var btnActiveCopyCode: LinearLayout
    private lateinit var tvActiveCodeLabel: TextView
    private lateinit var spacerActiveAction: View
    private lateinit var btnActiveRenameTree: LinearLayout

    private lateinit var tvKickerPersonal: TextView
    private lateinit var cardGroupPersonal: LinearLayout
    private lateinit var tvKickerMerged: TextView
    private lateinit var cardGroupMerged: LinearLayout
    private lateinit var tvKickerPending: TextView
    private lateinit var cardGroupPending: LinearLayout
    private lateinit var tvSwitcherEmptySearch: TextView

    companion object {
        private const val TAG = "FamilyTreeSwitcherBottomSheet"
        private const val ARG_ACTIVE_TREE_ID = "arg_active_tree_id"

        fun show(
            activity: FragmentActivity,
            activeTreeId: String,
            onTreeSelected: (SwitcherTreeEntry) -> Unit,
            onTreeRenamed: (treeId: String, newName: String) -> Unit = { _, _ -> }
        ) {
            if (activity.isFinishing || activity.isDestroyed) return
            val existing = activity.supportFragmentManager.findFragmentByTag(TAG) as? FamilyTreeSwitcherBottomSheet
            if (existing?.isAdded == true) {
                existing.dismissAllowingStateLoss()
            }
            FamilyTreeSwitcherBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_ACTIVE_TREE_ID, activeTreeId)
                }
                this.onTreeSelected = onTreeSelected
                this.onTreeRenamed = onTreeRenamed
            }.show(activity.supportFragmentManager, TAG)
        }

        internal fun computeInitials(name: String): String {
            val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            return when {
                words.isEmpty() -> "F"
                words.size == 1 -> words[0].take(1).uppercase()
                else -> (words[0].take(1) + words[1].take(1)).uppercase()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeTreeId = arguments?.getString(ARG_ACTIVE_TREE_ID).orEmpty()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.layout_family_tree_switcher_sheet, container, false)
    }

    override fun onStart() {
        super.onStart()
        val sheet = dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        sheet.setBackgroundColor(Color.TRANSPARENT)
        val behavior = BottomSheetBehavior.from(sheet)
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        bindViews(view)

        AdaptiveLayoutHelper.applySerifHeading(tvSwitcherTitle)
        AdaptiveLayoutHelper.applySerifHeading(tvActiveTreeName)
        AdaptiveLayoutHelper.applySerifHeading(tvActiveCrestInitials)

        val footer = view.findViewById<View>(R.id.layoutSwitcherFooter)
        val baseBottomPad = (16 * resources.displayMetrics.density).toInt()
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(footer) { v, insets ->
            val sysBars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, baseBottomPad + sysBars.bottom)
            insets
        }

        view.findViewById<View>(R.id.btnSwitcherClose).setOnClickListener { dismiss() }
        view.findViewById<View>(R.id.btnSwitcherRefresh).setOnClickListener {
            spinRefreshIcon()
            fetchAuthoritativeTrees(showSpinner = true)
        }

        btnSwitcherClearSearch.setOnClickListener {
            etSwitcherSearch.setText("")
        }
        etSwitcherSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                searchQuery = s?.toString()?.trim().orEmpty()
                btnSwitcherClearSearch.visibility = if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
                renderCurrentSnapshot()
            }
        })

        view.findViewById<View>(R.id.btnSwitcherJoinCode).setOnClickListener {
            val ctx = requireContext()
            dismiss()
            ctx.startActivity(
                Intent(ctx, JoinTreeActivity::class.java).apply {
                    putExtra(JoinTreeActivity.EXTRA_FORCE_JOIN_FORM, true)
                }
            )
        }

        view.findViewById<View>(R.id.btnSwitcherCreateTree).setOnClickListener {
            val ctx = requireContext()
            dismiss()
            ctx.startActivity(
                Intent(ctx, CreateTreeActivity::class.java).apply {
                    putExtra(CreateTreeActivity.EXTRA_RETURN_TO_HOME, true)
                }
            )
        }

        seedFromOfflineCache()
        fetchAuthoritativeTrees(showSpinner = false)
    }

    private fun bindViews(view: View) {
        tvSwitcherTitle = view.findViewById(R.id.tvSwitcherTitle)
        tvSwitcherSubtitle = view.findViewById(R.id.tvSwitcherSubtitle)
        ivSwitcherRefreshIcon = view.findViewById(R.id.ivSwitcherRefreshIcon)
        layoutSwitcherSearch = view.findViewById(R.id.layoutSwitcherSearch)
        etSwitcherSearch = view.findViewById(R.id.etSwitcherSearch)
        btnSwitcherClearSearch = view.findViewById(R.id.btnSwitcherClearSearch)
        scrollSwitcherBody = view.findViewById(R.id.scrollSwitcherBody)

        tvKickerActive = view.findViewById(R.id.tvKickerActive)
        cardActiveVaultCrest = view.findViewById(R.id.cardActiveVaultCrest)
        tvActiveCrestInitials = view.findViewById(R.id.tvActiveCrestInitials)
        ivActiveCrestRings = view.findViewById(R.id.ivActiveCrestRings)
        tvActiveTreeName = view.findViewById(R.id.tvActiveTreeName)
        tvActiveTreeMeta = view.findViewById(R.id.tvActiveTreeMeta)
        tvActiveTreeSources = view.findViewById(R.id.tvActiveTreeSources)
        layoutActiveActions = view.findViewById(R.id.layoutActiveActions)
        btnActiveCopyCode = view.findViewById(R.id.btnActiveCopyCode)
        tvActiveCodeLabel = view.findViewById(R.id.tvActiveCodeLabel)
        spacerActiveAction = view.findViewById(R.id.spacerActiveAction)
        btnActiveRenameTree = view.findViewById(R.id.btnActiveRenameTree)

        tvKickerPersonal = view.findViewById(R.id.tvKickerPersonal)
        cardGroupPersonal = view.findViewById(R.id.cardGroupPersonal)
        tvKickerMerged = view.findViewById(R.id.tvKickerMerged)
        cardGroupMerged = view.findViewById(R.id.cardGroupMerged)
        tvKickerPending = view.findViewById(R.id.tvKickerPending)
        cardGroupPending = view.findViewById(R.id.cardGroupPending)
        tvSwitcherEmptySearch = view.findViewById(R.id.tvSwitcherEmptySearch)
    }

    private fun spinRefreshIcon() {
        ObjectAnimator.ofFloat(ivSwitcherRefreshIcon, View.ROTATION, 0f, 360f).apply {
            duration = 550L
            interpolator = DecelerateInterpolator()
            start()
        }
    }

    private fun seedFromOfflineCache() {
        val ctx = context ?: return
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (activeTreeId.isBlank()) {
            activeTreeId = TreePreferences.getActiveTreeId(ctx)
        }
        val cached = FirestoreHelper.filterActiveTrees(TreePreferences.getRememberedTreesForUser(ctx, uid))
        if (cached.isNotEmpty()) {
            val personal = cached.filter { !it.isMergedClan() }.map {
                SwitcherTreeEntry(it, FirestoreHelper.resolveRoleLabel(it, uid))
            }
            val merged = cached.filter { it.isMergedClan() }.map {
                SwitcherTreeEntry(it, FirestoreHelper.resolveRoleLabel(it, uid))
            }
            currentSnapshot = SwitcherTreesSnapshot(personal, merged, emptyList())
            renderCurrentSnapshot()
        }
    }

    private fun fetchAuthoritativeTrees(showSpinner: Boolean) {
        val ctx = context ?: return
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isBlank()) return

        if (showSpinner) {
            tvSwitcherSubtitle.text = "Refreshing from cloud..."
        }

        firestoreHelper.loadAllSwitcherTrees(
            userId = uid,
            onResult = { snapshot ->
                if (!isAdded || context == null) return@loadAllSwitcherTrees
                TreePreferences.saveUserTreesList(ctx, uid, snapshot.activeTrees)
                currentSnapshot = snapshot
                if (activeTreeId.isBlank() || snapshot.activeTrees.none { it.id == activeTreeId }) {
                    val savedId = TreePreferences.getActiveTreeId(ctx)
                    activeTreeId = snapshot.activeTrees.firstOrNull { it.id == savedId }?.id
                        ?: snapshot.activeTrees.firstOrNull()?.id
                        ?: ""
                }
                renderCurrentSnapshot()
            },
            onError = {
                if (!isAdded || context == null) return@loadAllSwitcherTrees
                if (currentSnapshot == null) {
                    tvSwitcherSubtitle.text = "Offline · Showing saved trees"
                } else {
                    renderCurrentSnapshot()
                }
            }
        )
    }

    private fun renderCurrentSnapshot() {
        val snap = currentSnapshot ?: return
        val ctx = context ?: return
        val uid = authHelper.getCurrentUserId().orEmpty()

        val activeCount = snap.activeCount
        val pendingCount = snap.pendingCount
        tvSwitcherSubtitle.text = when {
            activeCount == 0 && pendingCount == 0 -> "No family trees yet"
            pendingCount > 0 -> "$activeCount active · $pendingCount pending"
            activeCount == 1 -> "1 family tree · Cloud synced"
            else -> "$activeCount family trees · Cloud synced"
        }

        val totalCount = activeCount + pendingCount
        layoutSwitcherSearch.visibility = if (totalCount >= 5) View.VISIBLE else View.GONE

        val allActiveEntries = snap.personalAndSharedTrees + snap.mergedClanTrees
        val activeEntry = allActiveEntries.firstOrNull { it.tree.id == activeTreeId } ?: allActiveEntries.firstOrNull()

        if (activeEntry != null) {
            tvKickerActive.visibility = View.VISIBLE
            cardActiveVaultCrest.visibility = View.VISIBLE
            bindActiveVaultCrest(activeEntry, uid)
        } else {
            tvKickerActive.visibility = View.GONE
            cardActiveVaultCrest.visibility = View.GONE
        }

        val q = searchQuery.lowercase()
        val matchesQuery: (SwitcherTreeEntry) -> Boolean = { entry ->
            q.isBlank() ||
                entry.tree.name.lowercase().contains(q) ||
                entry.tree.effectiveSourceNames().any { it.lowercase().contains(q) } ||
                entry.roleLabel.lowercase().contains(q)
        }

        val otherPersonal = snap.personalAndSharedTrees
            .filter { it.tree.id != activeEntry?.tree?.id && matchesQuery(it) }
        val otherMerged = snap.mergedClanTrees
            .filter { it.tree.id != activeEntry?.tree?.id && matchesQuery(it) }
        val pendingMatches = snap.pendingTrees.filter(matchesQuery)

        populateGroup(tvKickerPersonal, cardGroupPersonal, otherPersonal)
        populateGroup(tvKickerMerged, cardGroupMerged, otherMerged)
        populateGroup(tvKickerPending, cardGroupPending, pendingMatches)

        val anyResultsShown = activeEntry != null && q.isBlank() ||
            (q.isNotBlank() && ((activeEntry?.let(matchesQuery) == true) ||
                otherPersonal.isNotEmpty() || otherMerged.isNotEmpty() || pendingMatches.isNotEmpty()))
        tvSwitcherEmptySearch.visibility = if (q.isNotBlank() && !anyResultsShown) View.VISIBLE else View.GONE
        capScrollHeightIfNeeded()
    }

    private fun capScrollHeightIfNeeded() {
        scrollSwitcherBody.post {
            if (!isAdded || context == null) return@post
            val maxH = (resources.displayMetrics.heightPixels * 0.56f).toInt()
            val childH = scrollSwitcherBody.getChildAt(0)?.measuredHeight ?: 0
            val targetH = if (childH > maxH) maxH else ViewGroup.LayoutParams.WRAP_CONTENT
            if (scrollSwitcherBody.layoutParams.height != targetH) {
                scrollSwitcherBody.layoutParams = scrollSwitcherBody.layoutParams.apply {
                    height = targetH
                }
                scrollSwitcherBody.requestLayout()
            }
        }
    }

    private fun bindActiveVaultCrest(entry: SwitcherTreeEntry, uid: String) {
        val tree = entry.tree
        val isMerged = tree.isMergedClan()

        if (isMerged) {
            tvActiveCrestInitials.visibility = View.GONE
            ivActiveCrestRings.visibility = View.VISIBLE
        } else {
            ivActiveCrestRings.visibility = View.GONE
            tvActiveCrestInitials.visibility = View.VISIBLE
            tvActiveCrestInitials.text = computeInitials(tree.name)
        }

        tvActiveTreeName.text = tree.name.ifBlank { "Family Tree" }
        val relCount = tree.memberCount.coerceAtLeast(0)
        val relWord = if (relCount == 1) "relative" else "relatives"
        val privacyWord = if (tree.isPrivate) "Private" else "Open"
        tvActiveTreeMeta.text = "${entry.roleLabel} · $relCount $relWord · $privacyWord"

        val sources = tree.effectiveSourceNames()
        if (isMerged && sources.isNotEmpty()) {
            tvActiveTreeSources.visibility = View.VISIBLE
            tvActiveTreeSources.text = "Combines ${sources.joinToString(" + ")}"
        } else {
            tvActiveTreeSources.visibility = View.GONE
        }

        val cleanCode = tree.inviteCode.trim().uppercase()
        val canSeeInviteCode = uid.isNotBlank() && !entry.isPending && (
            tree.isOwnedBy(uid) ||
                entry.roleLabel.equals("Owner", ignoreCase = true) ||
                entry.roleLabel.equals("Co-Owner", ignoreCase = true)
            )
        val hasCode = canSeeInviteCode && cleanCode.isNotBlank()
        val canRename = uid.isNotBlank() && tree.isOwnedBy(uid) && !entry.isPending

        if (!hasCode && !canRename) {
            layoutActiveActions.visibility = View.GONE
            return
        }

        layoutActiveActions.visibility = View.VISIBLE
        btnActiveCopyCode.visibility = if (hasCode) View.VISIBLE else View.GONE
        btnActiveRenameTree.visibility = if (canRename) View.VISIBLE else View.GONE
        spacerActiveAction.visibility = if (hasCode && canRename) View.VISIBLE else View.GONE

        if (hasCode) {
            tvActiveCodeLabel.text = "Code: $cleanCode"
            btnActiveCopyCode.setOnClickListener {
                copyInviteCode(cleanCode, tree.name)
            }
        }
        if (canRename) {
            btnActiveRenameTree.setOnClickListener {
                showRenameTreeDialog(tree)
            }
        }
    }

    private fun populateGroup(
        kicker: TextView,
        container: LinearLayout,
        entries: List<SwitcherTreeEntry>
    ) {
        container.removeAllViews()
        if (entries.isEmpty()) {
            kicker.visibility = View.GONE
            container.visibility = View.GONE
            return
        }
        kicker.visibility = View.VISIBLE
        container.visibility = View.VISIBLE

        val inflater = LayoutInflater.from(requireContext())
        val ctx = requireContext()

        entries.forEachIndexed { index, entry ->
            val rowView = inflater.inflate(R.layout.item_tree_switcher_row, container, false)
            val divider = rowView.findViewById<View>(R.id.viewRowDivider)
            val boxBadge = rowView.findViewById<FrameLayout>(R.id.boxRowBadge)
            val tvMonogram = rowView.findViewById<TextView>(R.id.tvRowMonogram)
            val ivBadgeIcon = rowView.findViewById<ImageView>(R.id.ivRowBadgeIcon)
            val tvTitle = rowView.findViewById<TextView>(R.id.tvRowTitle)
            val tvMeta = rowView.findViewById<TextView>(R.id.tvRowMeta)
            val tvSources = rowView.findViewById<TextView>(R.id.tvRowSources)
            val ivRadio = rowView.findViewById<FrameLayout>(R.id.ivRowRadio)
            val ivRadioCheck = rowView.findViewById<ImageView>(R.id.ivRowRadioCheck)
            val ivChevron = rowView.findViewById<ImageView>(R.id.ivRowChevron)

            divider.visibility = if (index == 0) View.GONE else View.VISIBLE
            AdaptiveLayoutHelper.applySerifHeading(tvMonogram)

            val tree = entry.tree
            tvTitle.text = tree.name.ifBlank { "Family Tree" }

            when {
                entry.isPending -> {
                    boxBadge.setBackgroundResource(R.drawable.bg_switcher_monogram)
                    tvMonogram.visibility = View.GONE
                    ivBadgeIcon.visibility = View.VISIBLE
                    ivBadgeIcon.setImageResource(R.drawable.ic_pillar_clock)
                    ivBadgeIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.pillar_ink_3))
                    tvMeta.text = "Waiting for owner approval"
                    tvSources.visibility = View.GONE
                    ivRadio.visibility = View.GONE
                    ivChevron.visibility = View.VISIBLE
                }
                tree.isMergedClan() -> {
                    boxBadge.setBackgroundResource(R.drawable.bg_switcher_monogram_merged)
                    tvMonogram.visibility = View.GONE
                    ivBadgeIcon.visibility = View.VISIBLE
                    ivBadgeIcon.setImageResource(R.drawable.ic_pillar_linked_rings)
                    ivBadgeIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.pillar_sage))
                    val relCount = tree.memberCount.coerceAtLeast(0)
                    val relWord = if (relCount == 1) "relative" else "relatives"
                    val privacyWord = if (tree.isPrivate) "Private" else "Open"
                    tvMeta.text = "${entry.roleLabel} · $relCount $relWord · $privacyWord"
                    val sources = tree.effectiveSourceNames()
                    if (sources.isNotEmpty()) {
                        tvSources.visibility = View.VISIBLE
                        tvSources.text = "Combines ${sources.joinToString(" + ")}"
                    } else {
                        tvSources.visibility = View.GONE
                    }
                    ivRadio.visibility = View.VISIBLE
                    ivRadio.setBackgroundResource(R.drawable.bg_switcher_radio_off)
                    ivRadioCheck.visibility = View.GONE
                    ivChevron.visibility = View.GONE
                }
                else -> {
                    boxBadge.setBackgroundResource(R.drawable.bg_switcher_monogram)
                    ivBadgeIcon.visibility = View.GONE
                    tvMonogram.visibility = View.VISIBLE
                    tvMonogram.text = computeInitials(tree.name)
                    val relCount = tree.memberCount.coerceAtLeast(0)
                    val relWord = if (relCount == 1) "relative" else "relatives"
                    val privacyWord = if (tree.isPrivate) "Private" else "Open"
                    tvMeta.text = "${entry.roleLabel} · $relCount $relWord · $privacyWord"
                    tvSources.visibility = View.GONE
                    ivRadio.visibility = View.VISIBLE
                    ivRadio.setBackgroundResource(R.drawable.bg_switcher_radio_off)
                    ivRadioCheck.visibility = View.GONE
                    ivChevron.visibility = View.GONE
                }
            }

            rowView.findViewById<View>(R.id.rowRoot).setOnClickListener {
                handleRowSelected(entry)
            }
            container.addView(rowView)
        }
    }

    private fun handleRowSelected(entry: SwitcherTreeEntry) {
        val ctx = context ?: return
        val uid = authHelper.getCurrentUserId().orEmpty()

        if (entry.isPending) {
            dismiss()
            ctx.startActivity(
                Intent(ctx, JoinTreeActivity::class.java).apply {
                    putExtra(JoinTreeActivity.EXTRA_PENDING_TREE_ID, entry.tree.id)
                    putExtra(JoinTreeActivity.EXTRA_PENDING_TREE_NAME, entry.tree.name)
                }
            )
            return
        }

        if (uid.isNotBlank()) {
            TreePreferences.setActiveTree(ctx, entry.tree.id, entry.tree.name, uid)
            firestoreHelper.getUserProfile(
                uid,
                onSuccess = { profile ->
                    if (profile != null) {
                        val updated = profile.copy(currentTreeId = entry.tree.id)
                        firestoreHelper.saveUserProfile(updated, onSuccess = {}, onFailure = {})
                    }
                },
                onFailure = {}
            )
        } else {
            TreePreferences.setActiveTree(ctx, entry.tree.id, entry.tree.name)
        }
        CentralTreeSynchronizer.getInstance().startRealtimeListener(entry.tree.id)
        CentralTreeSynchronizer.getInstance().notifyActiveTreeSwitched(entry.tree.id, "Tree Switcher")
        onTreeSelected?.invoke(entry)
        dismiss()
    }

    private fun copyInviteCode(code: String, treeName: String) {
        val ctx = context ?: return
        val clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("KinTrace Invite Code", code))
        KinTraceAlert.show(ctx, "Invite code $code copied for $treeName.")
    }

    private fun showRenameTreeDialog(tree: FamilyTree) {
        val ctx = context ?: return
        val dialogView = LayoutInflater.from(ctx).inflate(R.layout.dialog_rename_tree, null)
        val tvTitle = dialogView.findViewById<TextView>(R.id.tvRenameDialogTitle)
        val etName = dialogView.findViewById<EditText>(R.id.etRenameTreeName)
        val tvError = dialogView.findViewById<TextView>(R.id.tvRenameError)
        val btnCancel = dialogView.findViewById<TextView>(R.id.btnRenameCancel)
        val btnSave = dialogView.findViewById<TextView>(R.id.btnRenameSave)

        AdaptiveLayoutHelper.applySerifHeading(tvTitle)
        etName.setText(tree.name)
        etName.setSelection(tree.name.length)

        val alertDialog = AlertDialog.Builder(ctx)
            .setView(dialogView)
            .create()
        alertDialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        btnCancel.setOnClickListener { alertDialog.dismiss() }
        btnSave.setOnClickListener {
            val validated = FirestoreHelper.validateTreeRename(etName.text.toString())
            if (validated == null) {
                tvError.visibility = View.VISIBLE
                tvError.text = "Please enter between 2 and 60 characters."
                return@setOnClickListener
            }
            if (validated == tree.name.trim()) {
                alertDialog.dismiss()
                return@setOnClickListener
            }
            tvError.visibility = View.GONE
            btnSave.isEnabled = false
            btnSave.text = "Saving..."

            firestoreHelper.renameFamilyTree(
                tree = tree,
                newName = validated,
                onSuccess = { savedName ->
                    if (!isAdded || context == null) {
                        alertDialog.dismiss()
                        return@renameFamilyTree
                    }
                    val uid = authHelper.getCurrentUserId().orEmpty()
                    if (uid.isNotBlank()) {
                        TreePreferences.setActiveTree(ctx, tree.id, savedName, uid)
                    }
                    currentSnapshot = currentSnapshot?.let { snap ->
                        val updateEntry: (SwitcherTreeEntry) -> SwitcherTreeEntry = { e ->
                            if (e.tree.id == tree.id) e.copy(tree = e.tree.copy(name = savedName)) else e
                        }
                        SwitcherTreesSnapshot(
                            personalAndSharedTrees = snap.personalAndSharedTrees.map(updateEntry),
                            mergedClanTrees = snap.mergedClanTrees.map(updateEntry),
                            pendingTrees = snap.pendingTrees.map(updateEntry)
                        ).also { updated ->
                            if (uid.isNotBlank()) {
                                TreePreferences.saveUserTreesList(ctx, uid, updated.activeTrees)
                            }
                        }
                    }
                    renderCurrentSnapshot()
                    onTreeRenamed?.invoke(tree.id, savedName)
                    alertDialog.dismiss()
                    KinTraceAlert.show(ctx, "Family tree renamed to $savedName.")
                },
                onFailure = { e ->
                    if (alertDialog.isShowing) {
                        btnSave.isEnabled = true
                        btnSave.text = "Save Name"
                        tvError.visibility = View.VISIBLE
                        tvError.text = e.localizedMessage ?: "Unable to rename right now."
                    }
                }
            )
        }

        alertDialog.show()
    }
}
