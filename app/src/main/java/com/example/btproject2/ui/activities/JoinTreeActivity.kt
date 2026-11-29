package com.example.btproject2.ui.activities

import com.example.btproject2.utils.KinTraceAlert

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.animation.AccelerateDecelerateInterpolator
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.InviteCodeRecord
import com.example.btproject2.models.NotificationRecord
import com.example.btproject2.models.TreeMember
import com.example.btproject2.models.UserProfile
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.ui.views.LiveFieldGuardView
import com.example.btproject2.utils.LiveGuardMotionHelper
import com.example.btproject2.utils.NotificationHelper
import com.example.btproject2.utils.OnboardingPreferences
import com.example.btproject2.utils.TreePreferences

class JoinTreeActivity : AppCompatActivity() {

    private var btnInviteCodeBeacon: TextView? = null
    private var beaconPulseAnimator: AnimatorSet? = null

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()

    private lateinit var layoutJoinForm: View
    private lateinit var layoutPendingApproval: View
    private lateinit var etInviteCode: EditText
    private lateinit var btnRequestAccess: Button
    private lateinit var tvPendingTreeMessage: TextView
    private lateinit var btnPendingBackToHome: Button
    private var viewPendingHourglass: com.example.btproject2.views.PendingSandHourglassView? = null
    private var tvPendingHeaderTitle: TextView? = null
    private var tvPendingStatusLabel: TextView? = null
    private var tvPendingStatusSub: TextView? = null
    private var btnCancelPendingJoinRequest: TextView? = null
    private var guardInviteCode: LiveFieldGuardView? = null
    private var inviteCodeTouched: Boolean = false
    private var inviteCodeHadError: Boolean = false
    private var wasJoinBlocked: Boolean = false

    private var activePendingMemberId: String = ""
    private var activePendingTreeId: String = ""
    private var activePendingTreeName: String = "Family Tree"
    private var membershipListener: com.google.firebase.firestore.ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_join_tree)

        val btnBack = findViewById<TextView>(R.id.btnBack)
        layoutJoinForm = findViewById(R.id.layoutJoinForm)
        layoutPendingApproval = findViewById(R.id.layoutPendingApproval)
        etInviteCode = findViewById(R.id.etInviteCode)
        btnRequestAccess = findViewById(R.id.btnRequestAccess)
        tvPendingTreeMessage = findViewById(R.id.tvPendingTreeMessage)
        btnPendingBackToHome = findViewById(R.id.btnPendingBackToHome)
        viewPendingHourglass = findViewById(R.id.viewPendingHourglass)
        tvPendingHeaderTitle = findViewById(R.id.tvPendingHeaderTitle)
        tvPendingStatusLabel = findViewById(R.id.tvPendingStatusLabel)
        tvPendingStatusSub = findViewById(R.id.tvPendingStatusSub)
        btnCancelPendingJoinRequest = findViewById(R.id.btnCancelPendingJoinRequest)
        guardInviteCode = findViewById(R.id.guardInviteCode)

        etInviteCode.filters = arrayOf(android.text.InputFilter.AllCaps())

        etInviteCode.doOnTextChanged { _, _, _, _ ->
            validateInviteCodeField(enforceRequired = false, forcePulse = false)
        }
        etInviteCode.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                inviteCodeTouched = true
                validateInviteCodeField(enforceRequired = false, forcePulse = false)
            }
        }

        btnBack.setOnClickListener { finish() }

        btnInviteCodeBeacon = findViewById(R.id.btnInviteCodeBeacon)
        btnInviteCodeBeacon?.paint?.isFakeBoldText = true
        btnInviteCodeBeacon?.setOnClickListener {
            com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialForced(
                this,
                com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.JOIN_TREE
            )
        }

        val btnQuickAssistJoinTree = findViewById<View?>(R.id.btnQuickAssistJoinTree)
        btnQuickAssistJoinTree?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.newInstance(
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.JOIN_TREE
            ).show(supportFragmentManager, "QuickAssistJoinTree")
        }
        btnPendingBackToHome.setOnClickListener { finish() }

        btnCancelPendingJoinRequest?.setOnClickListener {
            promptCancelPendingJoinRequest()
        }

        btnRequestAccess.setOnClickListener {
            handleJoinRequest()
        }

        checkAndListenToPendingJoinRequest()

        com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialIfNotSeen(
            this,
            com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.JOIN_TREE
        )
    }

    override fun onResume() {
        super.onResume()
        btnInviteCodeBeacon?.let { startBeaconPulse(it) }
        checkAndListenToPendingJoinRequest()

        com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialIfNotSeen(
            this,
            com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.JOIN_TREE
        )
    }

    override fun onPause() {
        super.onPause()
        stopBeaconPulse()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopBeaconPulse()
        membershipListener?.remove()
        membershipListener = null
    }

    private fun checkAndListenToPendingJoinRequest() {
        val userId = authHelper.getCurrentUserId().orEmpty()
        if (userId.isBlank()) return

        membershipListener?.remove()
        membershipListener = firestoreHelper.listenToUserMemberships(userId) { memberships ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val pending = memberships.firstOrNull {
                    it.status.equals("Pending", ignoreCase = true) ||
                        it.status.equals("Pending_Join", ignoreCase = true) ||
                        it.role.equals("Pending_Join", ignoreCase = true)
                }
                if (pending != null) {
                    activePendingMemberId = pending.id
                    activePendingTreeId = pending.treeId
                    showPendingStateForTree(pending.treeId)
                } else if (activePendingTreeId.isNotBlank()) {
                    // Check if the previously pending tree was just approved!
                    val newlyApproved = memberships.firstOrNull {
                        it.treeId == activePendingTreeId && it.status.equals("Approved", ignoreCase = true)
                    }
                    if (newlyApproved != null) {
                        viewPendingHourglass?.setApprovedMode(true)
                        tvPendingHeaderTitle?.text = "Request Accepted!"
                        tvPendingTreeMessage.text = "The tree owner approved your request to join \"$activePendingTreeName\"!"
                        tvPendingStatusLabel?.text = "✓  Approved (${newlyApproved.role})"
                        tvPendingStatusLabel?.setTextColor(android.graphics.Color.parseColor("#4ADE80"))
                        tvPendingStatusSub?.text = "Your family tree is now unlocked."
                        btnCancelPendingJoinRequest?.visibility = View.GONE
                        btnPendingBackToHome.text = "Open Family Tree →"
                        TreePreferences.setActiveTree(this, newlyApproved.treeId, activePendingTreeName, userId)
                    }
                }
            }
        }
    }

    private fun showPendingStateForTree(treeId: String) {
        viewPendingHourglass?.setApprovedMode(false)
        tvPendingHeaderTitle?.text = "Request sent"
        tvPendingStatusLabel?.text = "⏳  Pending approval"
        tvPendingStatusSub?.text = "You'll be notified once the owner approves your request."
        btnCancelPendingJoinRequest?.visibility = View.VISIBLE
        layoutJoinForm.visibility = View.GONE
        layoutPendingApproval.visibility = View.VISIBLE

        if (treeId.isNotBlank()) {
            firestoreHelper.getTree(treeId,
                onSuccess = { tree ->
                    val name = tree?.name?.takeIf { it.isNotBlank() } ?: "the family tree"
                    activePendingTreeName = name
                    runOnUiThread {
                        tvPendingTreeMessage.text = "Your request to join \"$name\" is waiting for approval from the tree owner."
                    }
                },
                onFailure = {}
            )
        }
    }

    private fun promptCancelPendingJoinRequest() {
        val memberId = activePendingMemberId
        if (memberId.isBlank()) {
            layoutPendingApproval.visibility = View.GONE
            layoutJoinForm.visibility = View.VISIBLE
            return
        }
        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle("Withdraw Join Request")
            .setMessage("Cancel your pending request to join \"$activePendingTreeName\"?")
            .setPositiveButton("Withdraw") { _, _ ->
                firestoreHelper.deleteTreeMember(memberId,
                    onSuccess = {
                        activePendingMemberId = ""
                        activePendingTreeId = ""
                        runOnUiThread {
                            layoutPendingApproval.visibility = View.GONE
                            layoutJoinForm.visibility = View.VISIBLE
                            resetButton()
                            KinTraceAlert.show(this, "Join request withdrawn")
                        }
                    },
                    onFailure = { err ->
                        KinTraceAlert.show(this, "Could not withdraw request: ${err.message}")
                    }
                )
            }
            .setNegativeButton("Keep Waiting", null)
            .show()
    }

    private fun startBeaconPulse(view: View) {
        stopBeaconPulse()
        val scaleX = ObjectAnimator.ofFloat(view, View.SCALE_X, 1.0f, 1.04f).apply {
            duration = 1400L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val scaleY = ObjectAnimator.ofFloat(view, View.SCALE_Y, 1.0f, 1.04f).apply {
            duration = 1400L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val alpha = ObjectAnimator.ofFloat(view, View.ALPHA, 0.88f, 1.0f).apply {
            duration = 1400L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        beaconPulseAnimator = AnimatorSet().apply {
            playTogether(scaleX, scaleY, alpha)
            start()
        }
    }

    private fun stopBeaconPulse() {
        beaconPulseAnimator?.cancel()
        beaconPulseAnimator = null
    }

    private fun validateInviteCodeField(
        enforceRequired: Boolean,
        forcePulse: Boolean
    ): Boolean {
        val raw = etInviteCode.text?.toString().orEmpty()
        val trimmed = raw.trim().uppercase()
        val hasImmediateBadChar = trimmed.any { !it.isLetterOrDigit() } || trimmed.length > 6
        val shouldEvaluate = enforceRequired || inviteCodeTouched || inviteCodeHadError || hasImmediateBadChar
        val issue = if (shouldEvaluate) {
            MemberFormLiveValidator.validateInviteCodeLive(raw, enforceRequired = enforceRequired || inviteCodeTouched)
        } else null

        if (issue != null) {
            inviteCodeHadError = true
            guardInviteCode?.showIssue(issue, targetFieldView = etInviteCode, forcePulse = forcePulse)
        } else if (trimmed.length == 6 && (inviteCodeHadError || inviteCodeTouched)) {
            inviteCodeHadError = false
            guardInviteCode?.showVerifiedAndCollapse(
                title = "Code Format Ready",
                message = "6-character invite code ready to verify with server.",
                targetFieldView = etInviteCode
            )
        } else {
            guardInviteCode?.clearQuietly(etInviteCode)
        }

        if (btnRequestAccess.isEnabled) {
            val isBlocked = issue != null
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                button = btnRequestAccess,
                isBlocked = isBlocked,
                normalLabel = "Join Tree",
                blockedLabel = "Fix Invite Code",
                wasBlockedBefore = wasJoinBlocked
            )
            wasJoinBlocked = isBlocked
        }

        return MemberFormLiveValidator.validateInviteCodeLive(raw, enforceRequired = true) == null
    }

    private fun handleJoinRequest() {
        inviteCodeTouched = true
        if (!validateInviteCodeField(enforceRequired = true, forcePulse = true)) {
            etInviteCode.requestFocus()
            return
        }
        val rawInput = etInviteCode.text.toString()
        val code = rawInput.replace(" ", "").trim().uppercase()

        btnRequestAccess.isEnabled = false
        btnRequestAccess.text = "Checking code..."

        // Requirement 5 & 6: Search dedicated inviteCodes collection case-insensitively with leading/trailing spaces removed
        firestoreHelper.getInviteCodeRecord(code,
            onSuccess = { record ->
                if (record == null) {
                    resetButton()
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                        .setTitle("Invalid Code")
                        .setMessage("No family tree found with invite code \"$code\". Please check with the tree owner.")
                        .setPositiveButton("OK", null)
                        .show()
                    return@getInviteCodeRecord
                }

                // Requirement 12: Specific error if revoked
                if (record.isRevoked()) {
                    resetButton()
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                        .setTitle("Code Revoked")
                        .setMessage("This invite code has been revoked by the tree owner.")
                        .setPositiveButton("OK", null)
                        .show()
                    return@getInviteCodeRecord
                }

                // Requirement 12: Specific error if expired
                if (record.isExpired()) {
                    resetButton()
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                        .setTitle("Code Expired")
                        .setMessage("This invite code has expired. Please request a new invite code from the tree owner.")
                        .setPositiveButton("OK", null)
                        .show()
                    return@getInviteCodeRecord
                }

                // Requirement 12: Specific error if usage limit reached
                if (record.isUsageLimitReached()) {
                    resetButton()
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                        .setTitle("Usage Limit Reached")
                        .setMessage("This invite code has reached its maximum usage limit.")
                        .setPositiveButton("OK", null)
                        .show()
                    return@getInviteCodeRecord
                }

                val user = authHelper.getCurrentUser()
                val userId = user?.uid.orEmpty()
                if (userId.isEmpty()) {
                    resetButton()
                    KinTraceAlert.show(this, "Please log in to join a family tree")
                    return@getInviteCodeRecord
                }

                // Retrieve linked family tree ID & verify tree exists
                firestoreHelper.getTree(record.treeId,
                    onSuccess = { tree ->
                        val targetTreeId = tree?.id?.takeIf { it.isNotBlank() } ?: record.treeId
                        val treeName = tree?.name?.takeIf { it.isNotBlank() } ?: record.treeName.ifBlank { "Family Tree" }
                        val ownerId = tree?.ownerId?.takeIf { it.isNotBlank() } ?: record.createdBy

                        // Check if user is tree owner
                        if (ownerId == userId) {
                            resetButton()
                            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                                .setTitle("Notice")
                                .setMessage("You are already the owner of this family tree (\"$treeName\").")
                                .setPositiveButton("OK", null)
                                .show()
                            return@getTree
                        }

                        // Requirement 8: Check whether the new user is already a member of that family tree
                        firestoreHelper.getUserMembership(userId, targetTreeId,
                            onSuccess = { existing ->
                                if (existing != null && (existing.status.equals("Approved", ignoreCase = true) || existing.status.equals("Role_Upgrade_Pending", ignoreCase = true))) {
                                    resetButton()
                                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                                        .setTitle("Already a Member")
                                        .setMessage("You are already a member of this family tree (\"$treeName\").")
                                        .setPositiveButton("OK") { _, _ -> finish() }
                                        .show()
                                } else if (existing != null && (existing.status.equals("Pending", ignoreCase = true) || existing.role.equals("Pending_Join", ignoreCase = true))) {
                                    resetButton()
                                    activePendingMemberId = existing.id
                                    activePendingTreeId = targetTreeId
                                    activePendingTreeName = treeName
                                    showPendingStateForTree(targetTreeId)
                                } else {
                                    submitPendingJoinRequest(
                                        treeId = targetTreeId,
                                        treeName = treeName,
                                        ownerId = ownerId,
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
                                    userId = userId,
                                    code = code,
                                    record = record,
                                    existingMemberId = null
                                )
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
                com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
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

            if (ownerId.isNotEmpty()) {
                val emailSuffix = if (userEmail.isNotBlank()) " ($userEmail)" else ""
                val ownerNotif = NotificationRecord(
                    treeId = treeId,
                    userId = ownerId,
                    title = "🔑 Join Request Pending Approval",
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
                viewPendingHourglass?.setApprovedMode(false)
                tvPendingHeaderTitle?.text = "Request sent"
                tvPendingStatusLabel?.text = "⏳  Pending approval"
                tvPendingStatusSub?.text = "You'll be notified once the owner approves your request."
                btnCancelPendingJoinRequest?.visibility = View.VISIBLE
                layoutJoinForm.visibility = View.GONE
                layoutPendingApproval.visibility = View.VISIBLE
                tvPendingTreeMessage.text = "Your request to join \"$treeName\" has been sent to the tree owner for approval."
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

    private fun joinTreeImmediately(
        treeId: String,
        treeName: String,
        ownerId: String,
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

        val member = TreeMember(
            id = existingMemberId.orEmpty(),
            treeId = treeId,
            userId = userId,
            userName = userName,
            userEmail = userEmail,
            role = "Viewer",
            status = "Approved"
        )

        val onMemberAdded = {
            // Increment usage count in inviteCodes collection
            firestoreHelper.incrementInviteCodeUsage(code, record.usageCount, record.usageLimit)

            // Requirement 11: Set active tree in preferences and clear stale cache
            TreePreferences.setActiveTree(this, treeId, treeName)
            FirestoreHelper.setCachedPersons(emptyList())

            // Mark Phase 2 Milestone 1 (Roots) as achieved
            OnboardingPreferences.setMilestoneRoots(this, true, userId)
            firestoreHelper.saveOnboardingState(userId, OnboardingPreferences.getOnboardingState(this, userId))

            // Update user profile currentTreeId
            val profile = UserProfile(
                id = userId,
                displayName = userName,
                email = userEmail,
                currentTreeId = treeId
            )
            firestoreHelper.saveUserProfile(profile, onSuccess = {}, onFailure = {})

            // Start CentralTreeSynchronizer real-time listener for the joined tree
            CentralTreeSynchronizer.getInstance().startRealtimeListener(treeId)

            // Notify tree owner
            if (ownerId.isNotEmpty()) {
                val ownerNotif = NotificationRecord(
                    treeId = treeId,
                    userId = ownerId,
                    title = "New Member Joined",
                    message = "$userName joined '$treeName' using invite code $code.",
                    type = NotificationHelper.CATEGORY_ACCESS,
                    targetId = treeId
                )
                firestoreHelper.addNotification(ownerNotif)
            }

            // Welcome notification for the new member
            val memberNotif = NotificationRecord(
                treeId = treeId,
                userId = userId,
                title = "Welcome to $treeName",
                message = "You have successfully joined '$treeName' as a Viewer.",
                type = NotificationHelper.CATEGORY_ACCESS,
                targetId = treeId
            )
            firestoreHelper.addNotification(memberNotif)

            KinTraceAlert.show(this, "Successfully joined $treeName!")

            // Requirement 11: Immediately display the joined family tree in the new user's account
            val intent = Intent(this, HomeActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
            finish()
        }

        if (existingMemberId.isNullOrBlank()) {
            firestoreHelper.addTreeMember(member,
                onSuccess = onMemberAdded,
                onFailure = { err ->
                    resetButton()
                    KinTraceAlert.show(this, "Failed to join tree: ${err.message}")
                }
            )
        } else {
            firestoreHelper.updateTreeMemberRole(existingMemberId, "Viewer", "Approved",
                onSuccess = onMemberAdded,
                onFailure = { err ->
                    resetButton()
                    KinTraceAlert.show(this, "Failed to update membership: ${err.message}")
                }
            )
        }
    }

    private fun resetButton() {
        btnRequestAccess.isEnabled = true
        validateInviteCodeField(enforceRequired = false, forcePulse = false)
    }
}
