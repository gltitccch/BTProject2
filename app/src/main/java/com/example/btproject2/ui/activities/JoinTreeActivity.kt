package com.example.btproject2.ui.activities

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.firebase.FirestoreHelper.InvitePreviewStatus
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.InviteCodeRecord
import com.example.btproject2.models.NotificationRecord
import com.example.btproject2.models.TreeMember
import com.example.btproject2.models.UserProfile
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.ui.dialogs.FamilyTreeSwitcherBottomSheet
import com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet
import com.example.btproject2.ui.views.LiveFieldGuardView
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.NotificationHelper
import com.example.btproject2.utils.OnboardingPreferences
import com.example.btproject2.utils.TreePreferences
import com.google.firebase.firestore.ListenerRegistration

class JoinTreeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FORCE_JOIN_FORM = "EXTRA_FORCE_JOIN_FORM"
        const val EXTRA_PENDING_TREE_ID = "PENDING_TREE_ID"
        const val EXTRA_PENDING_TREE_NAME = "PENDING_TREE_NAME"
    }

    private lateinit var layoutJoinForm: View
    private lateinit var layoutPendingApproval: View
    private lateinit var layoutJoinEmblemStage: View
    private lateinit var layoutCodeTilesFrame: View
    private lateinit var etInviteCode: EditText
    private lateinit var viewCodeProgressTrack: FrameLayout
    private lateinit var viewCodeProgressFill: View
    private lateinit var tvCodeStatusHint: TextView
    private lateinit var btnClearInviteCode: TextView
    private var guardInviteCode: LiveFieldGuardView? = null

    private lateinit var tileContainers: List<FrameLayout>
    private lateinit var tileChars: List<TextView>
    private lateinit var tileGhosts: List<TextView>
    private lateinit var tileCarets: List<View>

    private lateinit var cardMatchedTreePreview: LinearLayout
    private lateinit var ivPreviewKickerIcon: ImageView
    private lateinit var tvPreviewKicker: TextView
    private lateinit var boxPreviewCrest: FrameLayout
    private lateinit var tvPreviewMonogram: TextView
    private lateinit var ivPreviewMergedIcon: ImageView
    private lateinit var tvPreviewTreeName: TextView
    private lateinit var tvPreviewTreeMeta: TextView
    private lateinit var btnRequestAccess: TextView

    // Pending approval timeline views
    private lateinit var layoutPendingHourglassStage: View
    private var viewPendingHourglass: ImageView? = null
    private var isPendingApproved: Boolean = false
    private var hourglassFlipAnimator: ObjectAnimator? = null
    private lateinit var tvPendingHeaderTitle: TextView
    private lateinit var tvPendingTreeMessage: TextView
    private lateinit var tvPendingTreeMonogram: TextView
    private lateinit var tvPendingTargetName: TextView
    private lateinit var tvPendingTargetMeta: TextView
    private lateinit var dotTimelineStep2: FrameLayout
    private lateinit var tvTimelineStep2Num: TextView
    private lateinit var ivTimelineStep2Check: ImageView
    private lateinit var lineTimeline2to3: View
    private lateinit var dotTimelineStep3: FrameLayout
    private lateinit var tvTimelineStep3Num: TextView
    private lateinit var ivTimelineStep3Check: ImageView
    private lateinit var tvPendingStatusLabel: TextView
    private lateinit var tvPendingStatusSub: TextView
    private lateinit var btnPendingBackToHome: TextView
    private lateinit var btnCancelPendingJoinRequest: TextView

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()

    private var activePendingMemberId: String = ""
    private var activePendingTreeId: String = ""
    private var activePendingTreeName: String = ""
    private var pendingMembershipListener: ListenerRegistration? = null

    private var previousNormalizedCode: String = ""
    private var isProgrammaticEdit: Boolean = false
    private var isErrorState: Boolean = false
    private var isValidState: Boolean = false
    private var previewRequestToken: Int = 0
    private var latestPreviewResult: FirestoreHelper.InvitePreviewResult? = null

    private var emblemBreathAnimator: AnimatorSet? = null
    private var caretBlinkAnimator: ObjectAnimator? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_join_tree)

        bindViews()
        AdaptiveLayoutHelper.applySafeSystemBarInsets(
            findViewById(R.id.layoutJoinTopBar),
            null,
            extraTopDp = 8,
            extraBottomDp = 0
        )
        applyTypography()
        setupListeners()
        startEmblemBreathAnimation()

        val forceJoinForm = intent.getBooleanExtra(EXTRA_FORCE_JOIN_FORM, false)
        val passedPendingTreeId = intent.getStringExtra(EXTRA_PENDING_TREE_ID).orEmpty()
        val passedPendingTreeName = intent.getStringExtra(EXTRA_PENDING_TREE_NAME).orEmpty()

        if (!forceJoinForm && passedPendingTreeId.isNotEmpty()) {
            activePendingTreeId = passedPendingTreeId
            activePendingTreeName = passedPendingTreeName
            showPendingStateForTree(passedPendingTreeId, passedPendingTreeName)
        } else {
            layoutJoinForm.visibility = View.VISIBLE
            layoutPendingApproval.visibility = View.GONE
            renderCodeTiles(animateNewIndex = -1)
        }
    }

    private fun bindViews() {
        layoutJoinForm = findViewById(R.id.layoutJoinForm)
        layoutPendingApproval = findViewById(R.id.layoutPendingApproval)
        layoutJoinEmblemStage = findViewById(R.id.layoutJoinEmblemStage)
        layoutCodeTilesFrame = findViewById(R.id.layoutCodeTilesFrame)
        etInviteCode = findViewById(R.id.etInviteCode)
        viewCodeProgressTrack = findViewById(R.id.viewCodeProgressTrack)
        viewCodeProgressFill = findViewById(R.id.viewCodeProgressFill)
        tvCodeStatusHint = findViewById(R.id.tvCodeStatusHint)
        btnClearInviteCode = findViewById(R.id.btnClearInviteCode)
        guardInviteCode = findViewById(R.id.guardInviteCode)

        tileContainers = listOf(
            findViewById(R.id.tileCode0),
            findViewById(R.id.tileCode1),
            findViewById(R.id.tileCode2),
            findViewById(R.id.tileCode3),
            findViewById(R.id.tileCode4),
            findViewById(R.id.tileCode5)
        )
        tileChars = listOf(
            findViewById(R.id.tvCodeChar0),
            findViewById(R.id.tvCodeChar1),
            findViewById(R.id.tvCodeChar2),
            findViewById(R.id.tvCodeChar3),
            findViewById(R.id.tvCodeChar4),
            findViewById(R.id.tvCodeChar5)
        )
        tileGhosts = listOf(
            findViewById(R.id.tvCodeGhost0),
            findViewById(R.id.tvCodeGhost1),
            findViewById(R.id.tvCodeGhost2),
            findViewById(R.id.tvCodeGhost3),
            findViewById(R.id.tvCodeGhost4),
            findViewById(R.id.tvCodeGhost5)
        )
        tileCarets = listOf(
            findViewById(R.id.viewCodeCaret0),
            findViewById(R.id.viewCodeCaret1),
            findViewById(R.id.viewCodeCaret2),
            findViewById(R.id.viewCodeCaret3),
            findViewById(R.id.viewCodeCaret4),
            findViewById(R.id.viewCodeCaret5)
        )

        cardMatchedTreePreview = findViewById(R.id.cardMatchedTreePreview)
        ivPreviewKickerIcon = findViewById(R.id.ivPreviewKickerIcon)
        tvPreviewKicker = findViewById(R.id.tvPreviewKicker)
        boxPreviewCrest = findViewById(R.id.boxPreviewCrest)
        tvPreviewMonogram = findViewById(R.id.tvPreviewMonogram)
        ivPreviewMergedIcon = findViewById(R.id.ivPreviewMergedIcon)
        tvPreviewTreeName = findViewById(R.id.tvPreviewTreeName)
        tvPreviewTreeMeta = findViewById(R.id.tvPreviewTreeMeta)
        btnRequestAccess = findViewById(R.id.btnRequestAccess)

        layoutPendingHourglassStage = findViewById(R.id.layoutPendingHourglassStage)
        viewPendingHourglass = findViewById(R.id.viewPendingHourglass)
        tvPendingHeaderTitle = findViewById(R.id.tvPendingHeaderTitle)
        tvPendingTreeMessage = findViewById(R.id.tvPendingTreeMessage)
        tvPendingTreeMonogram = findViewById(R.id.tvPendingTreeMonogram)
        tvPendingTargetName = findViewById(R.id.tvPendingTargetName)
        tvPendingTargetMeta = findViewById(R.id.tvPendingTargetMeta)
        dotTimelineStep2 = findViewById(R.id.dotTimelineStep2)
        tvTimelineStep2Num = findViewById(R.id.tvTimelineStep2Num)
        ivTimelineStep2Check = findViewById(R.id.ivTimelineStep2Check)
        lineTimeline2to3 = findViewById(R.id.lineTimeline2to3)
        dotTimelineStep3 = findViewById(R.id.dotTimelineStep3)
        tvTimelineStep3Num = findViewById(R.id.tvTimelineStep3Num)
        ivTimelineStep3Check = findViewById(R.id.ivTimelineStep3Check)
        tvPendingStatusLabel = findViewById(R.id.tvPendingStatusLabel)
        tvPendingStatusSub = findViewById(R.id.tvPendingStatusSub)
        btnPendingBackToHome = findViewById(R.id.btnPendingBackToHome)
        btnCancelPendingJoinRequest = findViewById(R.id.btnCancelPendingJoinRequest)
    }

    private fun applyTypography() {
        AdaptiveLayoutHelper.applySerifHeading(findViewById(R.id.tvJoinFormTitle))
        AdaptiveLayoutHelper.applySerifHeading(tvPendingHeaderTitle)
        AdaptiveLayoutHelper.applySerifHeading(tvPreviewTreeName)
        AdaptiveLayoutHelper.applySerifHeading(tvPreviewMonogram)
        AdaptiveLayoutHelper.applySerifHeading(tvPendingTargetName)
        AdaptiveLayoutHelper.applySerifHeading(tvPendingTreeMonogram)
        tileChars.forEach { AdaptiveLayoutHelper.applySerifHeading(it) }
        tileGhosts.forEach { AdaptiveLayoutHelper.applySerifHeading(it) }
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        findViewById<View?>(R.id.btnQuickAssistJoinTree)?.setOnClickListener {
            KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.JOIN_TREE
            )
        }

        etInviteCode.filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(6))
        etInviteCode.doOnTextChanged { text, _, _, _ ->
            if (isProgrammaticEdit) return@doOnTextChanged
            val normalized = FirestoreHelper.normalizeInviteCode(text?.toString().orEmpty())
            if (normalized != text?.toString().orEmpty()) {
                isProgrammaticEdit = true
                etInviteCode.setText(normalized)
                etInviteCode.setSelection(normalized.length)
                isProgrammaticEdit = false
            }

            val addedIndex = if (normalized.length > previousNormalizedCode.length) normalized.length - 1 else -1
            previousNormalizedCode = normalized
            isErrorState = false
            isValidState = false
            latestPreviewResult = null

            renderCodeTiles(animateNewIndex = addedIndex)

            if (normalized.length == 6) {
                triggerLiveCodePreview(normalized)
            } else {
                previewRequestToken++
                hidePreviewCard()
            }
        }

        etInviteCode.setOnFocusChangeListener { _, _ ->
            renderCodeTiles(animateNewIndex = -1)
        }

        etInviteCode.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptPrimaryAction()
                true
            } else false
        }

        layoutCodeTilesFrame.setOnClickListener {
            etInviteCode.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(etInviteCode, InputMethodManager.SHOW_IMPLICIT)
            renderCodeTiles(animateNewIndex = -1)
        }

        findViewById<View>(R.id.btnPasteInviteCode).setOnClickListener {
            handlePasteCodeWave()
        }

        btnClearInviteCode.setOnClickListener {
            clearCodeWithReset()
        }

        btnRequestAccess.setOnClickListener {
            attemptPrimaryAction()
        }

        btnPendingBackToHome.setOnClickListener {
            if (activePendingTreeId.isNotEmpty() && isPendingApproved) {
                openTreeOnHome(activePendingTreeId, activePendingTreeName)
            } else {
                finish()
            }
        }

        btnCancelPendingJoinRequest.setOnClickListener {
            cancelCurrentPendingRequest()
        }
    }

    private fun startEmblemBreathAnimation() {
        emblemBreathAnimator?.cancel()
        val sx = ObjectAnimator.ofFloat(layoutJoinEmblemStage, View.SCALE_X, 1f, 1.045f).apply {
            duration = 2400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = DecelerateInterpolator()
        }
        val sy = ObjectAnimator.ofFloat(layoutJoinEmblemStage, View.SCALE_Y, 1f, 1.045f).apply {
            duration = 2400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = DecelerateInterpolator()
        }
        emblemBreathAnimator = AnimatorSet().apply {
            playTogether(sx, sy)
            start()
        }
    }

    private fun renderCodeTiles(animateNewIndex: Int) {
        val code = FirestoreHelper.normalizeInviteCode(etInviteCode.text?.toString().orEmpty())
        val len = code.length
        val hasFocus = etInviteCode.hasFocus() || len > 0

        caretBlinkAnimator?.cancel()
        tileCarets.forEach { it.visibility = View.GONE }

        for (i in 0 until 6) {
            val container = tileContainers[i]
            val charTv = tileChars[i]
            val ghostTv = tileGhosts[i]
            val caret = tileCarets[i]

            if (i < len) {
                charTv.text = code[i].toString()
                charTv.visibility = View.VISIBLE
                ghostTv.visibility = View.GONE
                val bgRes = when {
                    isErrorState -> R.drawable.bg_code_tile_error
                    isValidState -> R.drawable.bg_code_tile_valid
                    else -> R.drawable.bg_code_tile_filled
                }
                container.setBackgroundResource(bgRes)
                if (i == animateNewIndex) {
                    playSpringPop(charTv, container)
                }
            } else {
                charTv.text = ""
                charTv.visibility = View.GONE
                val isCursorHere = hasFocus && i == len && !isErrorState && !isValidState
                if (isCursorHere) {
                    ghostTv.visibility = View.GONE
                    caret.visibility = View.VISIBLE
                    container.setBackgroundResource(R.drawable.bg_code_tile_focused)
                    caretBlinkAnimator = ObjectAnimator.ofFloat(caret, View.ALPHA, 1f, 0.08f).apply {
                        duration = 520L
                        repeatCount = ValueAnimator.INFINITE
                        repeatMode = ValueAnimator.REVERSE
                        start()
                    }
                } else {
                    ghostTv.visibility = View.VISIBLE
                    container.setBackgroundResource(
                        if (isErrorState) R.drawable.bg_code_tile_error else R.drawable.bg_code_tile_idle
                    )
                }
            }
        }

        // Update 6-step Progress Rail
        viewCodeProgressTrack.post {
            val totalWidth = viewCodeProgressTrack.width
            val targetWidth = ((len / 6f) * totalWidth).toInt()
            ValueAnimator.ofInt(viewCodeProgressFill.width, targetWidth).apply {
                duration = 200L
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    val lp = viewCodeProgressFill.layoutParams
                    lp.width = anim.animatedValue as Int
                    viewCodeProgressFill.layoutParams = lp
                }
                start()
            }
        }

        val railColor = when {
            isErrorState -> ContextCompat.getColor(this, R.color.folio_danger)
            isValidState -> ContextCompat.getColor(this, R.color.pillar_sage)
            else -> ContextCompat.getColor(this, R.color.pillar_accent)
        }
        viewCodeProgressFill.setBackgroundColor(railColor)
        btnClearInviteCode.visibility = if (len > 0) View.VISIBLE else View.GONE

        if (!isErrorState && !isValidState) {
            tvCodeStatusHint.setTextColor(ContextCompat.getColor(this, R.color.pillar_ink_2))
            tvCodeStatusHint.text = when {
                len == 0 -> "Tap any box to enter your 6-character code."
                len < 6 -> "$len of 6 characters entered..."
                else -> "Checking invite code..."
            }
            updateJoinButtonAppearance(len == 6)
        }
    }

    private fun playSpringPop(charTv: TextView, tile: View) {
        charTv.scaleX = 0.68f
        charTv.scaleY = 0.68f
        charTv.alpha = 0.35f
        charTv.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(210L)
            .setInterpolator(OvershootInterpolator(2.1f))
            .start()

        tile.animate()
            .scaleX(1.04f)
            .scaleY(1.04f)
            .setDuration(90L)
            .withEndAction {
                tile.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
            }
            .start()
    }

    private fun handlePasteCodeWave() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val raw = clipboard?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        val normalized = FirestoreHelper.normalizeInviteCode(raw)
        if (normalized.isEmpty()) {
            KinTraceAlert.show(this, "Copy a 6-character invite code first, then tap Paste Code.")
            return
        }

        clearCodeWithReset()
        normalized.forEachIndexed { idx, ch ->
            mainHandler.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                val current = normalized.take(idx + 1)
                isProgrammaticEdit = true
                etInviteCode.setText(current)
                etInviteCode.setSelection(current.length)
                isProgrammaticEdit = false
                previousNormalizedCode = current
                renderCodeTiles(animateNewIndex = idx)
                if (idx == normalized.lastIndex && current.length == 6) {
                    triggerLiveCodePreview(current)
                }
            }, idx * 55L)
        }
    }

    private fun clearCodeWithReset() {
        previewRequestToken++
        isProgrammaticEdit = true
        etInviteCode.setText("")
        isProgrammaticEdit = false
        previousNormalizedCode = ""
        isErrorState = false
        isValidState = false
        latestPreviewResult = null
        hidePreviewCard()
        renderCodeTiles(animateNewIndex = -1)
    }

    private fun triggerLiveCodePreview(code: String) {
        val token = ++previewRequestToken
        // Gentle shimmer on tiles while verifying
        tileContainers.forEach { tile ->
            tile.animate().alpha(0.68f).setDuration(140L).withEndAction {
                tile.animate().alpha(1f).setDuration(180L).start()
            }.start()
        }

        val uid = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.previewInviteCode(code, uid) { result ->
            if (isFinishing || isDestroyed || token != previewRequestToken) return@previewInviteCode
            runOnUiThread {
                if (isFinishing || isDestroyed || token != previewRequestToken) return@runOnUiThread
                latestPreviewResult = result
                when (result.status) {
                    InvitePreviewStatus.VALID -> {
                        isErrorState = false
                        isValidState = true
                        tvCodeStatusHint.setTextColor(ContextCompat.getColor(this, R.color.pillar_sage))
                        tvCodeStatusHint.text = "Code verified!"
                        renderCodeTiles(animateNewIndex = -1)
                        result.tree?.let { showPreviewCard(it, isWarning = false, kicker = "FAMILY TREE FOUND") }
                        btnRequestAccess.text = result.tree?.let { "Request to Join ${it.name}" } ?: "Join Tree"
                        updateJoinButtonAppearance(true)
                    }
                    InvitePreviewStatus.ALREADY_MEMBER -> {
                        isErrorState = false
                        isValidState = true
                        tvCodeStatusHint.setTextColor(ContextCompat.getColor(this, R.color.pillar_sage))
                        tvCodeStatusHint.text = result.message
                        renderCodeTiles(animateNewIndex = -1)
                        result.tree?.let { showPreviewCard(it, isWarning = false, kicker = "ALREADY A MEMBER") }
                        btnRequestAccess.text = result.tree?.let { "Open ${it.name}" } ?: "Open Tree"
                        updateJoinButtonAppearance(true)
                    }
                    InvitePreviewStatus.ALREADY_PENDING -> {
                        isErrorState = false
                        isValidState = false
                        tvCodeStatusHint.setTextColor(ContextCompat.getColor(this, R.color.pillar_accent))
                        tvCodeStatusHint.text = result.message
                        renderCodeTiles(animateNewIndex = -1)
                        result.tree?.let { showPreviewCard(it, isWarning = true, kicker = "REQUEST ALREADY SENT") }
                        btnRequestAccess.text = "View Request Status"
                        updateJoinButtonAppearance(true)
                    }
                    InvitePreviewStatus.INVALID -> {
                        isValidState = false
                        isErrorState = true
                        hidePreviewCard()
                        tvCodeStatusHint.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
                        tvCodeStatusHint.text = result.message
                        renderCodeTiles(animateNewIndex = -1)
                        playHorizontalErrorShake()
                        btnRequestAccess.text = "Join Tree"
                        updateJoinButtonAppearance(true)
                    }
                }
            }
        }
    }

    private fun showPreviewCard(tree: FamilyTree, isWarning: Boolean, kicker: String) {
        val isMerged = tree.isMergedClan()
        tvPreviewKicker.text = kicker
        val accentOrSage = ContextCompat.getColor(
            this,
            if (isWarning) R.color.pillar_accent else R.color.pillar_sage
        )
        tvPreviewKicker.setTextColor(accentOrSage)
        ivPreviewKickerIcon.setImageResource(if (isWarning) R.drawable.ic_pillar_clock else R.drawable.ic_pillar_check)
        ivPreviewKickerIcon.setColorFilter(accentOrSage)
        cardMatchedTreePreview.setBackgroundResource(
            if (isWarning) R.drawable.bg_join_preview_card_warn else R.drawable.bg_join_preview_card
        )

        if (isMerged) {
            boxPreviewCrest.setBackgroundResource(R.drawable.bg_switcher_monogram_merged)
            tvPreviewMonogram.visibility = View.GONE
            ivPreviewMergedIcon.visibility = View.VISIBLE
        } else {
            boxPreviewCrest.setBackgroundResource(R.drawable.bg_switcher_monogram)
            ivPreviewMergedIcon.visibility = View.GONE
            tvPreviewMonogram.visibility = View.VISIBLE
            tvPreviewMonogram.text = FamilyTreeSwitcherBottomSheet.computeInitials(tree.name)
        }

        tvPreviewTreeName.text = tree.name.ifBlank { "Family Tree" }
        val ownerPart = tree.ownerName.takeIf { it.isNotBlank() }?.let { "Owned by $it · " } ?: ""
        val relWord = if (tree.memberCount == 1) "relative" else "relatives"
        val privacyWord = if (tree.isPrivate) "Private" else "Open"
        tvPreviewTreeMeta.text = "$ownerPart${tree.memberCount} $relWord · $privacyWord"

        if (cardMatchedTreePreview.visibility != View.VISIBLE) {
            cardMatchedTreePreview.visibility = View.VISIBLE
            cardMatchedTreePreview.alpha = 0f
            cardMatchedTreePreview.translationY = -14f
            cardMatchedTreePreview.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(240L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    private fun hidePreviewCard() {
        cardMatchedTreePreview.visibility = View.GONE
        btnRequestAccess.text = "Join Tree"
        guardInviteCode?.clearQuietly(etInviteCode)
    }

    private fun playHorizontalErrorShake() {
        val d = resources.displayMetrics.density
        ObjectAnimator.ofFloat(
            layoutCodeTilesFrame,
            View.TRANSLATION_X,
            0f, -9f * d, 9f * d, -6f * d, 6f * d, -3f * d, 0f
        ).apply {
            duration = 380L
            start()
        }
    }

    private fun updateJoinButtonAppearance(enabled: Boolean) {
        btnRequestAccess.alpha = if (enabled) 1f else 0.52f
    }

    private fun attemptPrimaryAction() {
        val code = FirestoreHelper.normalizeInviteCode(etInviteCode.text?.toString().orEmpty())
        if (code.length != 6) {
            isErrorState = true
            tvCodeStatusHint.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
            tvCodeStatusHint.text = "Enter all 6 characters of the invite code first."
            renderCodeTiles(animateNewIndex = -1)
            playHorizontalErrorShake()
            etInviteCode.requestFocus()
            return
        }

        val preview = latestPreviewResult
        if (preview?.tree != null) {
            when (preview.status) {
                InvitePreviewStatus.ALREADY_MEMBER -> {
                    openTreeOnHome(preview.tree.id, preview.tree.name)
                    return
                }
                InvitePreviewStatus.ALREADY_PENDING -> {
                    activePendingTreeId = preview.tree.id
                    activePendingTreeName = preview.tree.name
                    showPendingStateForTree(preview.tree.id, preview.tree.name)
                    return
                }
                InvitePreviewStatus.INVALID -> {
                    playHorizontalErrorShake()
                    KinTraceAlert.show(this, preview.message)
                    return
                }
                InvitePreviewStatus.VALID -> Unit
            }
        }

        attemptJoinTree()
    }

    private fun openTreeOnHome(targetTreeId: String, targetTreeName: String) {
        val uid = authHelper.getCurrentUserId().orEmpty()
        TreePreferences.setActiveTree(this, targetTreeId, targetTreeName, uid)
        CentralTreeSynchronizer.getInstance().startRealtimeListener(targetTreeId)
        CentralTreeSynchronizer.getInstance().notifyActiveTreeSwitched(targetTreeId, "Join Tree")
        startActivity(
            Intent(this, HomeActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("TREE_ID", targetTreeId)
            }
        )
        finish()
    }

    private fun showPendingStateForTree(targetTreeId: String, initialTreeName: String = "") {
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        if (currentUserId.isEmpty()) return

        activePendingTreeId = targetTreeId
        if (initialTreeName.isNotBlank()) {
            activePendingTreeName = initialTreeName
            tvPendingTargetName.text = initialTreeName
            tvPendingTreeMonogram.text = FamilyTreeSwitcherBottomSheet.computeInitials(initialTreeName)
            tvPendingTreeMessage.text = "Your join request for \"$initialTreeName\" is awaiting owner approval."
        }

        layoutJoinForm.visibility = View.GONE
        layoutPendingApproval.visibility = View.VISIBLE
        resetTimelineToWaiting()

        firestoreHelper.getTree(targetTreeId,
            onSuccess = { tree ->
                if (isFinishing || isDestroyed) return@getTree
                val tName = tree?.name ?: activePendingTreeName.ifBlank { "Family Tree" }
                activePendingTreeName = tName
                tvPendingTargetName.text = tName
                tvPendingTreeMonogram.text = FamilyTreeSwitcherBottomSheet.computeInitials(tName)
                if (viewPendingHourglass != null && !isPendingApproved) {
                    tvPendingTreeMessage.text = "Your join request for \"$tName\" is awaiting owner approval."
                }
            },
            onFailure = {}
        )

        pendingMembershipListener?.remove()
        pendingMembershipListener = firestoreHelper.listenToTreeMembers(targetTreeId) { members ->
            if (isFinishing || isDestroyed) return@listenToTreeMembers
            val mine = members.firstOrNull { it.userId == currentUserId }
            runOnUiThread {
                if (mine == null) {
                    KinTraceAlert.show(this, "Your join request was cleared.")
                    activePendingMemberId = ""
                    activePendingTreeId = ""
                    activePendingTreeName = ""
                    layoutPendingApproval.visibility = View.GONE
                    layoutJoinForm.visibility = View.VISIBLE
                    return@runOnUiThread
                }
                activePendingMemberId = mine.id
                val isApproved = mine.status.equals("Approved", ignoreCase = true) ||
                    mine.role.equals("Viewer", ignoreCase = true) ||
                    mine.role.equals("Editor", ignoreCase = true) ||
                    mine.role.equals("Co-Owner", ignoreCase = true)

                if (isApproved) {
                    val tName = activePendingTreeName.ifEmpty { "this family tree" }
                    isPendingApproved = true
                    hourglassFlipAnimator?.cancel()
                    viewPendingHourglass?.rotation = 0f
                    viewPendingHourglass?.setImageResource(R.drawable.ic_pillar_check)
                    viewPendingHourglass?.setColorFilter(ContextCompat.getColor(this, R.color.pillar_sage))
                    tvPendingHeaderTitle.text = "Request Accepted!"
                    tvPendingTreeMessage.text = "Welcome! Your access to \"$tName\" has been approved."
                    tvPendingTargetMeta.text = "Approved · Ready to explore"
                    tvPendingStatusLabel.text = "Owner approved your access"
                    tvPendingStatusSub.text = "Your account is linked as a relative."

                    dotTimelineStep2.setBackgroundResource(R.drawable.bg_timeline_dot_done)
                    tvTimelineStep2Num.visibility = View.GONE
                    ivTimelineStep2Check.visibility = View.VISIBLE
                    lineTimeline2to3.setBackgroundColor(ContextCompat.getColor(this, R.color.pillar_sage))

                    dotTimelineStep3.setBackgroundResource(R.drawable.bg_timeline_dot_done)
                    tvTimelineStep3Num.visibility = View.GONE
                    ivTimelineStep3Check.visibility = View.VISIBLE

                    btnPendingBackToHome.setBackgroundResource(R.drawable.bg_pillar_btn_primary)
                    btnPendingBackToHome.setTextColor(ContextCompat.getColor(this, R.color.pillar_accent_fg))
                    btnPendingBackToHome.text = "Open $tName →"
                    btnCancelPendingJoinRequest.visibility = View.GONE

                    TreePreferences.setActiveTree(this, targetTreeId, tName, currentUserId)
                } else {
                    resetTimelineToWaiting()
                }
            }
        }
    }

    private fun resetTimelineToWaiting() {
        isPendingApproved = false
        viewPendingHourglass?.setImageResource(R.drawable.ic_pillar_hourglass)
        viewPendingHourglass?.setColorFilter(ContextCompat.getColor(this, R.color.pillar_accent))
        startHourglassFlipAnimation()
        tvPendingHeaderTitle.text = "Waiting for Approval"
        tvPendingTargetMeta.text = "Owner approval pending"
        tvPendingStatusLabel.text = "Owner review"
        tvPendingStatusSub.text = "Listening live for approval..."

        dotTimelineStep2.setBackgroundResource(R.drawable.bg_timeline_dot_active)
        tvTimelineStep2Num.visibility = View.VISIBLE
        ivTimelineStep2Check.visibility = View.GONE
        lineTimeline2to3.setBackgroundColor(ContextCompat.getColor(this, R.color.pillar_border))

        dotTimelineStep3.setBackgroundResource(R.drawable.bg_timeline_dot_idle)
        tvTimelineStep3Num.visibility = View.VISIBLE
        ivTimelineStep3Check.visibility = View.GONE

        btnPendingBackToHome.setBackgroundResource(R.drawable.bg_pillar_btn_secondary)
        btnPendingBackToHome.setTextColor(ContextCompat.getColor(this, R.color.pillar_ink))
        btnPendingBackToHome.text = "Back to Home"
        btnCancelPendingJoinRequest.visibility = View.VISIBLE
    }

    private fun cancelCurrentPendingRequest() {
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        if (activePendingTreeId.isEmpty() || currentUserId.isEmpty()) return

        KinTraceModalDialog.Builder(this)
            .setTitle("Withdraw Join Request")
            .setMessage("Are you sure you want to withdraw your join request for \"${activePendingTreeName.ifEmpty { "this tree" }}\"?")
            .setPositiveButton("Withdraw Request") { _, _ ->
                btnCancelPendingJoinRequest.isEnabled = false
                btnCancelPendingJoinRequest.text = "Withdrawing..."
                val memberObj = TreeMember(
                    id = activePendingMemberId,
                    treeId = activePendingTreeId,
                    userId = currentUserId
                )
                firestoreHelper.revokeTreeMemberAccess(
                    member = memberObj,
                    treeId = activePendingTreeId,
                    onSuccess = {
                        runOnUiThread {
                            pendingMembershipListener?.remove()
                            activePendingMemberId = ""
                            activePendingTreeId = ""
                            activePendingTreeName = ""
                            btnCancelPendingJoinRequest.isEnabled = true
                            btnCancelPendingJoinRequest.text = "Withdraw Request"
                            layoutPendingApproval.visibility = View.GONE
                            layoutJoinForm.visibility = View.VISIBLE
                            clearCodeWithReset()
                            KinTraceAlert.show(this, "Join request withdrawn.")
                        }
                    },
                    onFailure = { e ->
                        runOnUiThread {
                            btnCancelPendingJoinRequest.isEnabled = true
                            btnCancelPendingJoinRequest.text = "Withdraw Request"
                            KinTraceAlert.show(this, "Failed to withdraw request: ${e.message}")
                        }
                    }
                )
            }
            .setNegativeButton("Keep Waiting", null)
            .show()
    }

    private fun startHourglassFlipAnimation() {
        hourglassFlipAnimator?.cancel()
        val hg = viewPendingHourglass ?: return
        hourglassFlipAnimator = ObjectAnimator.ofFloat(hg, View.ROTATION, 0f, 180f).apply {
            duration = 950L
            startDelay = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = DecelerateInterpolator()
            start()
        }
    }

    override fun onDestroy() {
        pendingMembershipListener?.remove()
        emblemBreathAnimator?.cancel()
        caretBlinkAnimator?.cancel()
        hourglassFlipAnimator?.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun attemptJoinTree() {
        val code = FirestoreHelper.normalizeInviteCode(etInviteCode.text.toString())
        val userId = authHelper.getCurrentUserId()

        if (code.length != 6) {
            isErrorState = true
            renderCodeTiles(animateNewIndex = -1)
            playHorizontalErrorShake()
            return
        }

        if (userId == null) {
            KinTraceAlert.show(this, "You must be logged in to join a tree.")
            return
        }

        btnRequestAccess.isEnabled = false
        btnRequestAccess.text = "Sending request..."

        firestoreHelper.getInviteCodeRecord(code,
            onSuccess = { record ->
                if (record == null) {
                    resetButton()
                    isErrorState = true
                    tvCodeStatusHint.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
                    tvCodeStatusHint.text = "No family tree found matching code $code."
                    renderCodeTiles(animateNewIndex = -1)
                    playHorizontalErrorShake()
                    return@getInviteCodeRecord
                }

                if (record.isRevoked()) {
                    resetButton()
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Invite Code Revoked")
                        .setMessage("This invite code was revoked by the family tree owner and can no longer be used.")
                        .setPositiveButton("OK", null)
                        .show()
                    return@getInviteCodeRecord
                }

                if (record.isExpired()) {
                    resetButton()
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Invite Code Expired")
                        .setMessage("This invite code has expired. Please ask the tree owner to share an active code.")
                        .setPositiveButton("OK", null)
                        .show()
                    return@getInviteCodeRecord
                }

                if (record.isUsageLimitReached()) {
                    resetButton()
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Usage Limit Reached")
                        .setMessage("This invite code has already reached its maximum member limit.")
                        .setPositiveButton("OK", null)
                        .show()
                    return@getInviteCodeRecord
                }

                if (!record.isValid()) {
                    resetButton()
                    KinTraceAlert.show(this, "This invite code is no longer active.")
                    return@getInviteCodeRecord
                }

                val targetTreeId = record.treeId
                firestoreHelper.getTree(targetTreeId,
                    onSuccess = { tree ->
                        val treeName = tree?.name ?: record.treeName.ifEmpty { "Family Tree" }
                        val ownerId = tree?.ownerId ?: record.createdBy

                        if (tree != null && tree.isSoftDeleted) {
                            resetButton()
                            KinTraceAlert.show(this, "This family tree is currently in the owner's archive.")
                            return@getTree
                        }

                        if (tree?.isOwnedBy(userId) == true) {
                            resetButton()
                            openTreeOnHome(targetTreeId, treeName)
                            return@getTree
                        }

                        firestoreHelper.getPrivacySettings(targetTreeId,
                            onSuccess = { privacy ->
                                if (privacy.isTreeLocked) {
                                    resetButton()
                                    KinTraceModalDialog.Builder(this)
                                        .setTitle("Tree Locked")
                                        .setMessage("The owner temporarily paused new join requests for '$treeName'. Please ask the owner directly.")
                                        .setPositiveButton("OK", null)
                                        .show()
                                    return@getPrivacySettings
                                }
                                val treeCoOwners = tree?.coOwnerIds.orEmpty()
                                firestoreHelper.getUserMembership(userId, targetTreeId,
                                    onSuccess = { existing ->
                                        val isUpgradePending = existing?.status.equals("Role_Upgrade_Pending", ignoreCase = true) ||
                                            existing?.role.equals("Role_Upgrade_Pending", ignoreCase = true)
                                        if (existing != null && (existing.status.equals("Approved", ignoreCase = true) || isUpgradePending)) {
                                            resetButton()
                                            openTreeOnHome(targetTreeId, treeName)
                                        } else if (existing != null && (existing.status.equals("Pending", ignoreCase = true) || existing.role.equals("Pending_Join", ignoreCase = true))) {
                                            resetButton()
                                            activePendingMemberId = existing.id
                                            activePendingTreeId = targetTreeId
                                            activePendingTreeName = treeName
                                            showPendingStateForTree(targetTreeId, treeName)
                                        } else {
                                            submitPendingJoinRequest(
                                                treeId = targetTreeId,
                                                treeName = treeName,
                                                ownerId = ownerId,
                                                coOwnerIds = treeCoOwners,
                                                userId = userId,
                                                code = code,
                                                record = record,
                                                existingMemberId = existing?.id
                                            )
                                        }
                                    },
                                    onFailure = {
                                        submitPendingJoinRequest(
                                            treeId = targetTreeId,
                                            treeName = treeName,
                                            ownerId = ownerId,
                                            coOwnerIds = treeCoOwners,
                                            userId = userId,
                                            code = code,
                                            record = record,
                                            existingMemberId = null
                                        )
                                    }
                                )
                            },
                            onFailure = {
                                resetButton()
                                KinTraceAlert.show(this, "Could not verify tree access rules. Please try again.")
                            }
                        )
                    },
                    onFailure = { err ->
                        resetButton()
                        KinTraceAlert.show(this, "Failed to load tree details: ${err.message}")
                    }
                )
            },
            onFailure = { err ->
                resetButton()
                android.util.Log.e("JoinTreeActivity", "Invite code lookup failed", err)
                val msg = err.message.orEmpty()
                val friendlyMessage = when {
                    msg.contains("offline", ignoreCase = true) ->
                        "Unable to reach the family tree server. Please check your internet connection or try again in a few moments."
                    msg.contains("PERMISSION_DENIED", ignoreCase = true) || msg.contains("not been used", ignoreCase = true) ->
                        "Unable to access family tree records. Please check your account permissions or try again later."
                    else ->
                        "Network error: ${msg.ifEmpty { "Please check your network connection." }}"
                }
                KinTraceModalDialog.Builder(this)
                    .setTitle("Connection Error")
                    .setMessage(friendlyMessage)
                    .setPositiveButton("OK", null)
                    .show()
            }
        )
    }

    private fun submitPendingJoinRequest(
        treeId: String,
        treeName: String,
        ownerId: String,
        coOwnerIds: List<String>,
        userId: String,
        code: String,
        record: InviteCodeRecord,
        existingMemberId: String?
    ) {
        val user = authHelper.getCurrentUser()
        val userName = user?.displayName?.takeIf { it.isNotBlank() }
            ?: user?.email?.substringBefore("@")?.replaceFirstChar { it.uppercase() }
            ?: "Family Member"
        val userEmail = user?.email.orEmpty()
        val deterministicId = existingMemberId?.takeIf { it.isNotBlank() } ?: "${treeId}_${userId}"

        val pendingMember = TreeMember(
            id = deterministicId,
            treeId = treeId,
            userId = userId,
            userName = userName,
            userEmail = userEmail,
            role = "Pending_Join",
            status = "Pending"
        )

        val onRequestSubmitted = {
            firestoreHelper.incrementInviteCodeUsage(code, record.usageCount, record.usageLimit)

            val custodianIds = (listOf(ownerId) + coOwnerIds).filter { it.isNotBlank() }.distinct()
            val emailSuffix = if (userEmail.isNotBlank()) " ($userEmail)" else ""
            custodianIds.forEach { recipientUid ->
                val ownerNotif = NotificationRecord(
                    treeId = treeId,
                    userId = recipientUid,
                    title = "Join Request Pending Approval",
                    message = "$userName$emailSuffix requested to join '$treeName' using invite code $code. Tap to review in Privacy & Access.",
                    type = "join_request",
                    targetId = treeId
                )
                firestoreHelper.addNotification(ownerNotif)
            }

            runOnUiThread {
                activePendingMemberId = deterministicId
                activePendingTreeId = treeId
                activePendingTreeName = treeName
                resetButton()
                showPendingStateForTree(treeId, treeName)
                KinTraceAlert.show(this, "Join request sent for approval!")
            }
        }

        if (existingMemberId.isNullOrBlank()) {
            firestoreHelper.addTreeMember(pendingMember,
                onSuccess = onRequestSubmitted,
                onFailure = { err ->
                    resetButton()
                    KinTraceAlert.show(this, "Failed to submit join request: ${err.message}")
                }
            )
        } else {
            firestoreHelper.updateTreeMemberRole(existingMemberId, "Pending_Join", "Pending",
                onSuccess = onRequestSubmitted,
                onFailure = { err ->
                    resetButton()
                    KinTraceAlert.show(this, "Failed to submit join request: ${err.message}")
                }
            )
        }
    }

    private fun resetButton() {
        btnRequestAccess.isEnabled = true
        val preview = latestPreviewResult
        btnRequestAccess.text = when (preview?.status) {
            InvitePreviewStatus.VALID -> preview.tree?.let { "Request to Join ${it.name}" } ?: "Join Tree"
            InvitePreviewStatus.ALREADY_MEMBER -> preview.tree?.let { "Open ${it.name}" } ?: "Open Tree"
            InvitePreviewStatus.ALREADY_PENDING -> "View Request Status"
            else -> "Join Tree"
        }
        updateJoinButtonAppearance(true)
    }
}
