package com.example.btproject2.ui.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.UserProfile
import com.example.btproject2.services.SecurityAlertNotificationManager
import com.example.btproject2.ui.views.VaultLockDialView
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.ClanVaultPinManager
import com.example.btproject2.utils.KinTraceAlert

/**
 * Owner-only 2-Step Editorial Style C flow for moving a family tree to the 30-Day Recovery Vault:
 * Step 1: Impact Review + Live Account Password Verification
 * Step 2: Animated 4-Digit Security PIN Verification -> Deliberate Final Confirm Button
 */
class DeleteClanActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TREE_ID = "TREE_ID"

        fun createIntent(context: Context, treeId: String): Intent {
            return Intent(context, DeleteClanActivity::class.java).apply {
                putExtra(EXTRA_TREE_ID, treeId)
            }
        }
    }

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()

    private var treeId: String = ""
    private var loadedTree: FamilyTree? = null
    private var loadedProfile: UserProfile? = null
    private var currentStep = 1
    private val pinBuffer = StringBuilder()

    private lateinit var tvDeleteStepBadge: TextView
    private lateinit var railDelete1: View
    private lateinit var railDelete2: View
    private lateinit var layoutDeleteStep1: View
    private lateinit var layoutDeleteStep2: View

    private lateinit var tvDeleteLedgerClan: TextView
    private lateinit var tvDeleteLedgerAlert: TextView
    private lateinit var cardSharedClanNotice: View
    private lateinit var tvSharedClanNoticeBody: TextView
    private lateinit var etDeleteAccountPassword: EditText
    private lateinit var tvDeletePasswordHint: TextView
    private lateinit var btnVerifyDeletePassword: Button

    private lateinit var deleteVaultDial: VaultLockDialView
    private lateinit var tvDeleteStep2Title: TextView
    private lateinit var tvDeleteStep2Sub: TextView
    private lateinit var tvDeletePinError: TextView
    private lateinit var gridDeleteKeypad: View
    private lateinit var layoutFinalConfirmAction: View
    private lateinit var btnConfirmMoveToRecovery: Button
    private lateinit var delDotViews: List<View>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_delete_clan)

        treeId = intent.getStringExtra(EXTRA_TREE_ID).orEmpty()
        if (treeId.isBlank()) {
            finish()
            return
        }

        bindViews()
        AdaptiveLayoutHelper.applyMaxContentWidth(findViewById(R.id.layoutDeleteClanRoot))
        AdaptiveLayoutHelper.applySerifHeading(
            findViewById(R.id.tvDeleteStep1Title),
            tvDeleteStep2Title
        )

        setupListeners()
        loadTreeAndOwnerProfile()
    }

    override fun onResume() {
        super.onResume()
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isNotBlank()) {
            firestoreHelper.getUserProfile(uid,
                onSuccess = { profile ->
                    if (!isFinishing && !isDestroyed) loadedProfile = profile
                },
                onFailure = {}
            )
        }
    }

    private fun bindViews() {
        tvDeleteStepBadge = findViewById(R.id.tvDeleteStepBadge)
        railDelete1 = findViewById(R.id.railDelete1)
        railDelete2 = findViewById(R.id.railDelete2)
        layoutDeleteStep1 = findViewById(R.id.layoutDeleteStep1)
        layoutDeleteStep2 = findViewById(R.id.layoutDeleteStep2)

        tvDeleteLedgerClan = findViewById(R.id.tvDeleteLedgerClan)
        tvDeleteLedgerAlert = findViewById(R.id.tvDeleteLedgerAlert)
        cardSharedClanNotice = findViewById(R.id.cardSharedClanNotice)
        tvSharedClanNoticeBody = findViewById(R.id.tvSharedClanNoticeBody)
        etDeleteAccountPassword = findViewById(R.id.etDeleteAccountPassword)
        tvDeletePasswordHint = findViewById(R.id.tvDeletePasswordHint)
        btnVerifyDeletePassword = findViewById(R.id.btnVerifyDeletePassword)

        deleteVaultDial = findViewById(R.id.deleteVaultDial)
        tvDeleteStep2Title = findViewById(R.id.tvDeleteStep2Title)
        tvDeleteStep2Sub = findViewById(R.id.tvDeleteStep2Sub)
        tvDeletePinError = findViewById(R.id.tvDeletePinError)
        gridDeleteKeypad = findViewById(R.id.gridDeleteKeypad)
        layoutFinalConfirmAction = findViewById(R.id.layoutFinalConfirmAction)
        btnConfirmMoveToRecovery = findViewById(R.id.btnConfirmMoveToRecovery)
        delDotViews = listOf(
            findViewById(R.id.dotDelPin1),
            findViewById(R.id.dotDelPin2),
            findViewById(R.id.dotDelPin3),
            findViewById(R.id.dotDelPin4)
        )
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnBackDeleteClan).setOnClickListener {
            if (currentStep == 2 && layoutFinalConfirmAction.visibility != View.VISIBLE) {
                showStep(1)
            } else {
                finish()
            }
        }

        findViewById<View>(R.id.btnTransferInsteadLink).setOnClickListener {
            startActivity(Intent(this, PrivacyControlsActivity::class.java).apply {
                putExtra("TREE_ID", treeId)
            })
            finish()
        }

        btnVerifyDeletePassword.setOnClickListener { verifyStep1Password() }

        val keys = listOf(
            R.id.delKey0 to "0", R.id.delKey1 to "1", R.id.delKey2 to "2", R.id.delKey3 to "3",
            R.id.delKey4 to "4", R.id.delKey5 to "5", R.id.delKey6 to "6", R.id.delKey7 to "7",
            R.id.delKey8 to "8", R.id.delKey9 to "9"
        )
        for ((id, digit) in keys) {
            findViewById<View>(id).setOnClickListener { onPinDigitTapped(digit) }
        }

        findViewById<View>(R.id.delKeyBackspace).setOnClickListener {
            if (pinBuffer.isNotEmpty()) {
                pinBuffer.deleteCharAt(pinBuffer.length - 1)
                tvDeletePinError.text = ""
                updateDots(isError = false)
                deleteVaultDial.setFilledCount(pinBuffer.length, animateTurn = true)
            }
        }

        findViewById<View>(R.id.delKeyForgot).setOnClickListener {
            val clanTitle = loadedTree?.name.orEmpty().ifBlank { "Family Tree" }
            startActivity(
                ClanVaultPinActivity.createIntent(
                    context = this,
                    mode = ClanVaultPinActivity.MODE_FORGOT_DIRECT,
                    treeName = clanTitle
                )
            )
        }

        btnConfirmMoveToRecovery.setOnClickListener { executeSoftDelete() }
        findViewById<View>(R.id.btnCancelDeleteFinal).setOnClickListener { finish() }
    }

    private fun loadTreeAndOwnerProfile() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isBlank()) {
            finish()
            return
        }
        firestoreHelper.getTree(treeId,
            onSuccess = { tree ->
                if (isFinishing || isDestroyed) return@getTree
                if (tree == null || !tree.isStrictOwner(uid)) {
                    KinTraceAlert.show(this, "Only the tree owner can delete this family tree.")
                    finish()
                    return@getTree
                }
                loadedTree = tree
                tvDeleteLedgerClan.text = tree.name
                btnConfirmMoveToRecovery.text = "Move ${tree.name} to 30-Day Recovery"

                firestoreHelper.getTreeMembers(treeId,
                    onSuccess = { members ->
                        if (isFinishing || isDestroyed) return@getTreeMembers
                        val collabCount = members.count {
                            !tree.isStrictOwner(it.userId) &&
                                (it.status.equals("Approved", true) || it.status.equals("Role_Upgrade_Pending", true))
                        }
                        if (collabCount > 0) {
                            cardSharedClanNotice.visibility = View.VISIBLE
                            tvSharedClanNoticeBody.text =
                                "All $collabCount relative(s) inside ${tree.name} will receive an urgent security alert."
                            tvDeleteLedgerAlert.text = "You & $collabCount relative(s)"
                        } else {
                            cardSharedClanNotice.visibility = View.GONE
                            tvDeleteLedgerAlert.text = "Phone & Bell inbox"
                        }
                    },
                    onFailure = {}
                )

                firestoreHelper.getUserProfile(uid,
                    onSuccess = { profile ->
                        if (!isFinishing && !isDestroyed) {
                            loadedProfile = profile
                            if (profile?.hasVaultPin != true) {
                                KinTraceAlert.show(this, "Set your 4-digit Security PIN once before deleting a tree.")
                                startActivity(
                                    ClanVaultPinActivity.createIntent(
                                        context = this,
                                        mode = ClanVaultPinActivity.MODE_SETUP_FIRST_CLAN,
                                        treeName = tree.name
                                    )
                                )
                                finish()
                            }
                        }
                    },
                    onFailure = {}
                )
            },
            onFailure = {
                finish()
            }
        )
    }

    private fun showStep(step: Int) {
        currentStep = step
        if (step == 1) {
            tvDeleteStepBadge.text = "STEP 1 OF 2"
            railDelete1.setBackgroundResource(R.drawable.bg_pillar_rail_on)
            railDelete2.setBackgroundResource(R.drawable.bg_pillar_rail_off)
            layoutDeleteStep1.visibility = View.VISIBLE
            layoutDeleteStep2.visibility = View.GONE
        } else {
            tvDeleteStepBadge.text = "STEP 2 OF 2"
            railDelete1.setBackgroundResource(R.drawable.bg_pillar_rail_on)
            railDelete2.setBackgroundResource(R.drawable.bg_pillar_rail_on)
            layoutDeleteStep1.visibility = View.GONE
            layoutDeleteStep2.visibility = View.VISIBLE
            pinBuffer.clear()
            tvDeletePinError.text = ""
            updateDots(isError = false)
            deleteVaultDial.resetToIdle()
            gridDeleteKeypad.visibility = View.VISIBLE
            layoutFinalConfirmAction.visibility = View.GONE
        }
    }

    private fun verifyStep1Password() {
        val password = etDeleteAccountPassword.text.toString()
        if (password.isEmpty()) {
            tvDeletePasswordHint.text = "Please enter your account password."
            tvDeletePasswordHint.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
            return
        }
        btnVerifyDeletePassword.isEnabled = false
        btnVerifyDeletePassword.text = "Verifying…"

        authHelper.reauthenticateWithPassword(
            password = password,
            onSuccess = {
                if (isFinishing || isDestroyed) return@reauthenticateWithPassword
                btnVerifyDeletePassword.isEnabled = true
                btnVerifyDeletePassword.text = "Continue"
                showStep(2)
            },
            onFailure = { errMsg ->
                if (!isFinishing && !isDestroyed) {
                    btnVerifyDeletePassword.isEnabled = true
                    btnVerifyDeletePassword.text = "Continue"
                    tvDeletePasswordHint.text = errMsg
                    tvDeletePasswordHint.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
                }
            }
        )
    }

    private fun updateDots(isError: Boolean) {
        for (i in delDotViews.indices) {
            val res = when {
                isError && i < pinBuffer.length -> R.drawable.bg_pillar_pin_dot_err
                i < pinBuffer.length -> R.drawable.bg_pillar_pin_dot_on
                else -> R.drawable.bg_pillar_pin_dot_off
            }
            delDotViews[i].setBackgroundResource(res)
        }
    }

    private fun onPinDigitTapped(digit: String) {
        if (pinBuffer.length >= 4 || layoutFinalConfirmAction.visibility == View.VISIBLE) return

        val uid = authHelper.getCurrentUserId().orEmpty()
        val lockoutMs = ClanVaultPinManager.getLockoutRemainingMs(this, uid)
        if (lockoutMs > 0L) {
            val mins = ((lockoutMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
            tvDeletePinError.text = "Too many wrong attempts. Wait $mins minute(s) or tap Forgot PIN."
            deleteVaultDial.playJamRecoil()
            return
        }

        pinBuffer.append(digit)
        tvDeletePinError.text = ""
        updateDots(isError = false)
        deleteVaultDial.setFilledCount(pinBuffer.length, animateTurn = true)

        if (pinBuffer.length == 4) {
            val candidate = pinBuffer.toString()
            Handler(Looper.getMainLooper()).postDelayed({
                if (!isFinishing && !isDestroyed) verifyStep2Pin(candidate)
            }, 180L)
        }
    }

    private fun verifyStep2Pin(enteredPin: String) {
        val uid = authHelper.getCurrentUserId().orEmpty()
        val profile = loadedProfile
        if (profile != null && ClanVaultPinManager.verifyPin(enteredPin, profile.vaultPinHash, profile.vaultPinSalt)) {
            ClanVaultPinManager.clearFailedAttempts(this, uid)
            deleteVaultDial.playSealBloom()
            gridDeleteKeypad.visibility = View.GONE
            layoutFinalConfirmAction.visibility = View.VISIBLE
            val clanName = loadedTree?.name.orEmpty().ifBlank { "this family tree" }
            tvDeleteStep2Title.text = "Ready to move $clanName"
            tvDeleteStep2Sub.text = "Your profiles remain safe and restorable for 30 days."
        } else {
            val remaining = ClanVaultPinManager.recordFailedAttempt(this, uid)
            tvDeletePinError.text = if (remaining > 0) {
                "Incorrect Security PIN. $remaining attempt(s) remaining."
            } else {
                "Too many wrong attempts. Locked for 15 minutes — tap Forgot PIN to reset."
            }
            updateDots(isError = true)
            deleteVaultDial.playJamRecoil()
            Handler(Looper.getMainLooper()).postDelayed({
                if (!isFinishing && !isDestroyed) {
                    pinBuffer.clear()
                    updateDots(isError = false)
                    deleteVaultDial.resetToIdle()
                }
            }, 620L)
        }
    }

    private fun executeSoftDelete() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        val actorName = loadedProfile?.standardDisplayName?.takeIf { it.isNotBlank() }
            ?: authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() }
            ?: "Owner"
        val clanName = loadedTree?.name.orEmpty().ifBlank { "Family Tree" }

        btnConfirmMoveToRecovery.isEnabled = false
        btnConfirmMoveToRecovery.text = "Moving to 30-Day Recovery…"

        firestoreHelper.softDeleteTreeToRecoveryVault(
            treeId = treeId,
            actorUserId = uid,
            actorName = actorName,
            context = this,
            onSuccess = { fallbackTree ->
                if (isFinishing || isDestroyed) return@softDeleteTreeToRecoveryVault
                SecurityAlertNotificationManager.showSecurityAlert(
                    context = this,
                    alertId = "soft_del_${treeId}_${System.currentTimeMillis() / 60_000L}",
                    title = "$clanName Moved to 30-Day Recovery",
                    body = "Moved by $actorName. Nothing is permanently erased — tap to restore within 30 days.",
                    openRecoveryVault = true,
                    treeId = treeId
                )
                val toastMsg = if (fallbackTree == null) {
                    "$clanName moved to 30-Day Recovery. Welcome back to a fresh start."
                } else {
                    "$clanName moved to 30-Day Recovery."
                }
                KinTraceAlert.show(this, toastMsg)

                val homeIntent = Intent(this, HomeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                startActivity(homeIntent)
                finish()
            },
            onFailure = { err ->
                if (!isFinishing && !isDestroyed) {
                    btnConfirmMoveToRecovery.isEnabled = true
                    btnConfirmMoveToRecovery.text = "Move $clanName to 30-Day Recovery"
                    KinTraceAlert.show(this, err.message ?: "Could not delete tree. Try again.")
                }
            }
        )
    }
}
