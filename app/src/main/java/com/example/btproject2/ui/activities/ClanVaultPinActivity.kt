package com.example.btproject2.ui.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.UserProfile
import com.example.btproject2.services.SecurityAlertNotificationManager
import com.example.btproject2.ui.views.VaultLockDialView
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.ClanVaultPinManager
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.NotificationHelper

/**
 * Full-screen Editorial Style C workflow (Direction 1) for:
 * - One-time 4-digit Security PIN + Secret Recovery Question setup on first clan creation
 * - Changing the Security PIN instantaneously using current PIN
 * - Instant Forgot-PIN recovery using Live Password + Secret Recovery Answer (zero 24h wait)
 */
class ClanVaultPinActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "EXTRA_PIN_MODE"
        const val EXTRA_TREE_NAME = "EXTRA_TREE_NAME"
        const val EXTRA_RETURN_TO_HOME = "EXTRA_RETURN_TO_HOME"
        const val EXTRA_RETURN_TREE_ID = "EXTRA_RETURN_TREE_ID"

        const val MODE_SETUP_FIRST_CLAN = "SETUP_FIRST_CLAN"
        const val MODE_MANAGE = "MANAGE"
        const val MODE_FORGOT_DIRECT = "FORGOT_DIRECT"

        fun createIntent(
            context: Context,
            mode: String,
            treeName: String = "",
            returnToHome: Boolean = false,
            returnTreeId: String = ""
        ): Intent {
            return Intent(context, ClanVaultPinActivity::class.java).apply {
                putExtra(EXTRA_MODE, mode)
                if (treeName.isNotBlank()) putExtra(EXTRA_TREE_NAME, treeName)
                if (returnToHome) putExtra(EXTRA_RETURN_TO_HOME, true)
                if (returnTreeId.isNotBlank()) putExtra(EXTRA_RETURN_TREE_ID, returnTreeId)
            }
        }
    }

    private var returnToHome: Boolean = false
    private var returnTreeId: String = ""

    private enum class ScreenPanel {
        MANAGE_OVERVIEW,
        KEYPAD_INPUT,
        RECOVERY_QUESTION_SETUP,
        FORGOT_VERIFY,
        SEALED_DONE
    }

    private enum class KeypadPurpose {
        SETUP_NEW_FIRST,
        SETUP_NEW_CONFIRM,
        CHANGE_VERIFY_CURRENT,
        CHANGE_NEW_FIRST,
        CHANGE_NEW_CONFIRM,
        FORGOT_NEW_FIRST,
        FORGOT_NEW_CONFIRM
    }

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()
    private var loadedProfile: UserProfile? = null
    private var mode: String = MODE_SETUP_FIRST_CLAN
    private var treeName: String = "Family Tree"

    private var activePanel = ScreenPanel.KEYPAD_INPUT
    private var keypadPurpose = KeypadPurpose.SETUP_NEW_FIRST
    private val pinBuffer = StringBuilder()
    private var pendingFirstPin = ""

    private lateinit var tvStepBadge: TextView
    private lateinit var railPin1: View
    private lateinit var railPin2: View
    private lateinit var railPin3: View

    private lateinit var panelPinManage: View
    private lateinit var panelPinKeypad: View
    private lateinit var panelRecoveryQuestionSetup: View
    private lateinit var panelForgotPinVerify: View
    private lateinit var panelPinSealedDone: View

    private lateinit var vaultLockDial: VaultLockDialView
    private lateinit var vaultSealConfirmDial: VaultLockDialView
    private lateinit var tvPinDialHeading: TextView
    private lateinit var tvPinDialSubtitle: TextView
    private lateinit var tvPinDialError: TextView
    private lateinit var tvPinManageQuestionSub: TextView
    private lateinit var keyLeftAction: TextView
    private lateinit var dotViews: List<View>

    private lateinit var spinnerRecoveryQuestion: Spinner
    private lateinit var etSetupRecoveryAnswer: EditText
    private lateinit var tvSetupQuestionHint: TextView
    private lateinit var btnSaveVaultPinAndQuestion: Button

    private lateinit var etForgotPinPassword: EditText
    private lateinit var etForgotPinAnswer: EditText
    private lateinit var tvForgotQuestionPrompt: TextView
    private lateinit var tvForgotVerifyHint: TextView
    private lateinit var btnVerifyForgotPin: Button

    private lateinit var tvPinSealedTitle: TextView
    private lateinit var tvPinSealedSub: TextView
    private lateinit var btnDoneVaultPin: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_clan_vault_pin)

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_SETUP_FIRST_CLAN
        returnToHome = intent.getBooleanExtra(EXTRA_RETURN_TO_HOME, false)
        returnTreeId = intent.getStringExtra(EXTRA_RETURN_TREE_ID).orEmpty()
        treeName = intent.getStringExtra(EXTRA_TREE_NAME).orEmpty().ifBlank { "your clan" }

        bindViews()
        AdaptiveLayoutHelper.applyMaxContentWidth(findViewById(R.id.layoutVaultPinRoot))
        AdaptiveLayoutHelper.applySerifHeading(
            findViewById(R.id.tvPinManageHeading),
            tvPinDialHeading,
            findViewById(R.id.tvQuestionSetupHeading),
            findViewById(R.id.tvForgotPinHeading),
            tvPinSealedTitle
        )

        val spinnerAdapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            ClanVaultPinManager.RECOVERY_QUESTIONS
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        spinnerRecoveryQuestion.adapter = spinnerAdapter

        setupClickListeners()
        findViewById<View?>(R.id.btnGuidedTourVaultPin)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.VAULT_PIN
            )
        }
        loadProfileAndStart()
    }

    private fun bindViews() {
        tvStepBadge = findViewById(R.id.tvVaultPinStepBadge)
        railPin1 = findViewById(R.id.railPin1)
        railPin2 = findViewById(R.id.railPin2)
        railPin3 = findViewById(R.id.railPin3)

        panelPinManage = findViewById(R.id.panelPinManage)
        panelPinKeypad = findViewById(R.id.panelPinKeypad)
        panelRecoveryQuestionSetup = findViewById(R.id.panelRecoveryQuestionSetup)
        panelForgotPinVerify = findViewById(R.id.panelForgotPinVerify)
        panelPinSealedDone = findViewById(R.id.panelPinSealedDone)

        vaultLockDial = findViewById(R.id.vaultLockDial)
        vaultSealConfirmDial = findViewById(R.id.vaultSealConfirmDial)
        tvPinDialHeading = findViewById(R.id.tvPinDialHeading)
        tvPinDialSubtitle = findViewById(R.id.tvPinDialSubtitle)
        tvPinDialError = findViewById(R.id.tvPinDialError)
        tvPinManageQuestionSub = findViewById(R.id.tvPinManageQuestionSub)
        keyLeftAction = findViewById(R.id.keyLeftAction)
        dotViews = listOf(
            findViewById(R.id.dotPin1),
            findViewById(R.id.dotPin2),
            findViewById(R.id.dotPin3),
            findViewById(R.id.dotPin4)
        )

        spinnerRecoveryQuestion = findViewById(R.id.spinnerRecoveryQuestion)
        etSetupRecoveryAnswer = findViewById(R.id.etSetupRecoveryAnswer)
        tvSetupQuestionHint = findViewById(R.id.tvSetupQuestionHint)
        btnSaveVaultPinAndQuestion = findViewById(R.id.btnSaveVaultPinAndQuestion)

        etForgotPinPassword = findViewById(R.id.etForgotPinPassword)
        etForgotPinAnswer = findViewById(R.id.etForgotPinAnswer)
        tvForgotQuestionPrompt = findViewById(R.id.tvForgotQuestionPrompt)
        tvForgotVerifyHint = findViewById(R.id.tvForgotVerifyHint)
        btnVerifyForgotPin = findViewById(R.id.btnVerifyForgotPin)

        tvPinSealedTitle = findViewById(R.id.tvPinSealedTitle)
        tvPinSealedSub = findViewById(R.id.tvPinSealedSub)
        btnDoneVaultPin = findViewById(R.id.btnDoneVaultPin)
    }

    private fun setupClickListeners() {
        findViewById<View>(R.id.btnBackVaultPin).setOnClickListener { handleBackNavigation() }

        findViewById<View>(R.id.rowChangeVaultPin).setOnClickListener {
            keypadPurpose = KeypadPurpose.CHANGE_VERIFY_CURRENT
            showKeypadPanel()
        }
        findViewById<View>(R.id.rowForgotVaultPin).setOnClickListener {
            showForgotVerifyPanel()
        }

        val digitIds = listOf(
            R.id.key0 to "0", R.id.key1 to "1", R.id.key2 to "2", R.id.key3 to "3",
            R.id.key4 to "4", R.id.key5 to "5", R.id.key6 to "6", R.id.key7 to "7",
            R.id.key8 to "8", R.id.key9 to "9"
        )
        for ((viewId, digit) in digitIds) {
            findViewById<View>(viewId).setOnClickListener { onDigitTapped(digit) }
        }

        findViewById<View>(R.id.keyBackspace).setOnClickListener {
            if (pinBuffer.isNotEmpty()) {
                pinBuffer.deleteCharAt(pinBuffer.length - 1)
                tvPinDialError.text = ""
                updatePinDots(isError = false)
                vaultLockDial.setFilledCount(pinBuffer.length, animateTurn = true)
            }
        }

        keyLeftAction.setOnClickListener {
            when (keypadPurpose) {
                KeypadPurpose.CHANGE_VERIFY_CURRENT -> showForgotVerifyPanel()
                KeypadPurpose.SETUP_NEW_CONFIRM -> {
                    keypadPurpose = KeypadPurpose.SETUP_NEW_FIRST
                    pendingFirstPin = ""
                    showKeypadPanel()
                }
                KeypadPurpose.CHANGE_NEW_CONFIRM -> {
                    keypadPurpose = KeypadPurpose.CHANGE_NEW_FIRST
                    pendingFirstPin = ""
                    showKeypadPanel()
                }
                KeypadPurpose.FORGOT_NEW_CONFIRM -> {
                    keypadPurpose = KeypadPurpose.FORGOT_NEW_FIRST
                    pendingFirstPin = ""
                    showKeypadPanel()
                }
                else -> {
                    pinBuffer.clear()
                    tvPinDialError.text = ""
                    updatePinDots(isError = false)
                    vaultLockDial.resetToIdle()
                }
            }
        }

        btnSaveVaultPinAndQuestion.setOnClickListener { saveFirstTimePinAndQuestion() }
        btnVerifyForgotPin.setOnClickListener { verifyPasswordAndRecoveryAnswer() }
        btnDoneVaultPin.setOnClickListener {
            setResult(RESULT_OK)
            finishWithOptionalHomeRoute()
        }
    }

    private fun loadProfileAndStart() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isBlank()) {
            finish()
            return
        }
        firestoreHelper.getUserProfile(uid,
            onSuccess = { profile ->
                if (isFinishing || isDestroyed) return@getUserProfile
                loadedProfile = profile
                when {
                    mode == MODE_FORGOT_DIRECT && profile?.hasVaultPin == true -> showForgotVerifyPanel()
                    mode == MODE_MANAGE && profile?.hasVaultPin == true -> showManagePanel(profile)
                    else -> {
                        keypadPurpose = KeypadPurpose.SETUP_NEW_FIRST
                        showKeypadPanel()
                    }
                }
            },
            onFailure = {
                if (!isFinishing && !isDestroyed) {
                    keypadPurpose = KeypadPurpose.SETUP_NEW_FIRST
                    showKeypadPanel()
                }
            }
        )
    }

    private fun setProgressRail(stepCount: Int) {
        railPin1.setBackgroundResource(if (stepCount >= 1) R.drawable.bg_pillar_rail_on else R.drawable.bg_pillar_rail_off)
        railPin2.setBackgroundResource(if (stepCount >= 2) R.drawable.bg_pillar_rail_on else R.drawable.bg_pillar_rail_off)
        railPin3.setBackgroundResource(if (stepCount >= 3) R.drawable.bg_pillar_rail_on else R.drawable.bg_pillar_rail_off)
    }

    private fun showOnlyPanel(panel: ScreenPanel) {
        activePanel = panel
        panelPinManage.visibility = if (panel == ScreenPanel.MANAGE_OVERVIEW) View.VISIBLE else View.GONE
        panelPinKeypad.visibility = if (panel == ScreenPanel.KEYPAD_INPUT) View.VISIBLE else View.GONE
        panelRecoveryQuestionSetup.visibility = if (panel == ScreenPanel.RECOVERY_QUESTION_SETUP) View.VISIBLE else View.GONE
        panelForgotPinVerify.visibility = if (panel == ScreenPanel.FORGOT_VERIFY) View.VISIBLE else View.GONE
        panelPinSealedDone.visibility = if (panel == ScreenPanel.SEALED_DONE) View.VISIBLE else View.GONE
    }

    private fun showManagePanel(profile: UserProfile) {
        showOnlyPanel(ScreenPanel.MANAGE_OVERVIEW)
        tvStepBadge.text = "VAULT LOCK"
        setProgressRail(3)
        val q = profile.vaultRecoveryQuestion.takeIf { it.isNotBlank() }
        tvPinManageQuestionSub.text = if (q != null) "Recovery question set · Protects all clans you own"
        else "Protected on all family trees you own"
    }

    private fun showKeypadPanel() {
        showOnlyPanel(ScreenPanel.KEYPAD_INPUT)
        pinBuffer.clear()
        tvPinDialError.text = ""
        updatePinDots(isError = false)
        vaultLockDial.resetToIdle()

        when (keypadPurpose) {
            KeypadPurpose.SETUP_NEW_FIRST -> {
                tvStepBadge.text = "STEP 1 OF 3"
                setProgressRail(1)
                tvPinDialHeading.text = "Lock your clan vault"
                tvPinDialSubtitle.text = "Choose a 4-digit Security PIN separate from your login password."
                keyLeftAction.text = "Reset"
            }
            KeypadPurpose.SETUP_NEW_CONFIRM -> {
                tvStepBadge.text = "STEP 2 OF 3"
                setProgressRail(2)
                tvPinDialHeading.text = "Confirm your Security PIN"
                tvPinDialSubtitle.text = "Enter the same four digits once more."
                keyLeftAction.text = "Start over"
            }
            KeypadPurpose.CHANGE_VERIFY_CURRENT -> {
                tvStepBadge.text = "STEP 1 OF 3"
                setProgressRail(1)
                tvPinDialHeading.text = "Enter current PIN"
                tvPinDialSubtitle.text = "Verify your existing 4-digit Security PIN."
                keyLeftAction.text = "Forgot PIN"
            }
            KeypadPurpose.CHANGE_NEW_FIRST, KeypadPurpose.FORGOT_NEW_FIRST -> {
                tvStepBadge.text = "STEP 2 OF 3"
                setProgressRail(2)
                tvPinDialHeading.text = "Choose a new Security PIN"
                tvPinDialSubtitle.text = "Pick a strong 4-digit code."
                keyLeftAction.text = "Reset"
            }
            KeypadPurpose.CHANGE_NEW_CONFIRM, KeypadPurpose.FORGOT_NEW_CONFIRM -> {
                tvStepBadge.text = "STEP 3 OF 3"
                setProgressRail(3)
                tvPinDialHeading.text = "Confirm new Security PIN"
                tvPinDialSubtitle.text = "Enter the new four digits once more."
                keyLeftAction.text = "Start over"
            }
        }
    }

    private fun showRecoveryQuestionPanel() {
        showOnlyPanel(ScreenPanel.RECOVERY_QUESTION_SETUP)
        tvStepBadge.text = "STEP 3 OF 3"
        setProgressRail(3)
        tvSetupQuestionHint.text = "Encrypted privately — never shown on your profile or tree."
        tvSetupQuestionHint.setTextColor(ContextCompat.getColor(this, R.color.pillar_ink_3))
    }

    private fun showForgotVerifyPanel() {
        showOnlyPanel(ScreenPanel.FORGOT_VERIFY)
        tvStepBadge.text = "INSTANT RESET"
        setProgressRail(1)
        val q = loadedProfile?.vaultRecoveryQuestion?.takeIf { it.isNotBlank() }
            ?: "Secret recovery answer"
        tvForgotQuestionPrompt.text = q
        tvForgotVerifyHint.text = "Resetting sends an immediate security alert to your phone."
        tvForgotVerifyHint.setTextColor(ContextCompat.getColor(this, R.color.pillar_ink_3))
        etForgotPinPassword.setText("")
        etForgotPinAnswer.setText("")
    }

    private fun showSealedDonePanel(title: String, subtitle: String) {
        showOnlyPanel(ScreenPanel.SEALED_DONE)
        tvStepBadge.text = "VAULT SEALED"
        setProgressRail(3)
        tvPinSealedTitle.text = title
        tvPinSealedSub.text = subtitle
        vaultSealConfirmDial.playSealBloom()
    }

    private fun updatePinDots(isError: Boolean) {
        for (i in dotViews.indices) {
            val res = when {
                isError && i < pinBuffer.length -> R.drawable.bg_pillar_pin_dot_err
                i < pinBuffer.length -> R.drawable.bg_pillar_pin_dot_on
                else -> R.drawable.bg_pillar_pin_dot_off
            }
            dotViews[i].setBackgroundResource(res)
        }
    }

    private fun onDigitTapped(digit: String) {
        if (pinBuffer.length >= 4) return

        val uid = authHelper.getCurrentUserId().orEmpty()
        val lockoutMs = ClanVaultPinManager.getLockoutRemainingMs(this, uid)
        if (keypadPurpose == KeypadPurpose.CHANGE_VERIFY_CURRENT && lockoutMs > 0L) {
            val mins = ((lockoutMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
            tvPinDialError.text = "Too many attempts. Try again in $mins minute(s) or tap Forgot PIN."
            vaultLockDial.playJamRecoil()
            return
        }

        pinBuffer.append(digit)
        tvPinDialError.text = ""
        updatePinDots(isError = false)
        vaultLockDial.setFilledCount(pinBuffer.length, animateTurn = true)

        if (pinBuffer.length == 4) {
            val entered = pinBuffer.toString()
            Handler(Looper.getMainLooper()).postDelayed({
                if (!isFinishing && !isDestroyed) handleFourDigitsEntered(entered)
            }, 180L)
        }
    }

    private fun showDialError(message: String) {
        tvPinDialError.text = message
        updatePinDots(isError = true)
        vaultLockDial.playJamRecoil()
        Handler(Looper.getMainLooper()).postDelayed({
            if (!isFinishing && !isDestroyed) {
                pinBuffer.clear()
                updatePinDots(isError = false)
                vaultLockDial.resetToIdle()
            }
        }, 620L)
    }

    private fun handleFourDigitsEntered(entered: String) {
        val uid = authHelper.getCurrentUserId().orEmpty()
        when (keypadPurpose) {
            KeypadPurpose.SETUP_NEW_FIRST -> {
                val err = ClanVaultPinManager.validateNewPin(entered)
                if (err != null) { showDialError(err); return }
                pendingFirstPin = entered
                keypadPurpose = KeypadPurpose.SETUP_NEW_CONFIRM
                showKeypadPanel()
            }
            KeypadPurpose.SETUP_NEW_CONFIRM -> {
                if (entered != pendingFirstPin) {
                    showDialError("PINs did not match. Please try again.")
                    return
                }
                showRecoveryQuestionPanel()
            }
            KeypadPurpose.CHANGE_VERIFY_CURRENT -> {
                val p = loadedProfile
                if (p != null && ClanVaultPinManager.verifyPin(entered, p.vaultPinHash, p.vaultPinSalt)) {
                    ClanVaultPinManager.clearFailedAttempts(this, uid)
                    keypadPurpose = KeypadPurpose.CHANGE_NEW_FIRST
                    showKeypadPanel()
                } else {
                    val left = ClanVaultPinManager.recordFailedAttempt(this, uid)
                    showDialError(
                        if (left > 0) "Incorrect PIN. $left attempt(s) left."
                        else "Too many wrong attempts. Locked for 15 minutes — tap Forgot PIN to reset now."
                    )
                }
            }
            KeypadPurpose.CHANGE_NEW_FIRST -> {
                val err = ClanVaultPinManager.validateNewPin(entered)
                if (err != null) { showDialError(err); return }
                val p = loadedProfile
                if (p != null && ClanVaultPinManager.verifyPin(entered, p.vaultPinHash, p.vaultPinSalt)) {
                    showDialError("Choose a different PIN than your current one.")
                    return
                }
                pendingFirstPin = entered
                keypadPurpose = KeypadPurpose.CHANGE_NEW_CONFIRM
                showKeypadPanel()
            }
            KeypadPurpose.CHANGE_NEW_CONFIRM -> {
                if (entered != pendingFirstPin) {
                    showDialError("New PINs did not match. Please try again.")
                    return
                }
                persistUpdatedPinOnly(entered, isFromForgotReset = false)
            }
            KeypadPurpose.FORGOT_NEW_FIRST -> {
                val err = ClanVaultPinManager.validateNewPin(entered)
                if (err != null) { showDialError(err); return }
                pendingFirstPin = entered
                keypadPurpose = KeypadPurpose.FORGOT_NEW_CONFIRM
                showKeypadPanel()
            }
            KeypadPurpose.FORGOT_NEW_CONFIRM -> {
                if (entered != pendingFirstPin) {
                    showDialError("New PINs did not match. Please try again.")
                    return
                }
                persistUpdatedPinOnly(entered, isFromForgotReset = true)
            }
        }
    }

    private fun saveFirstTimePinAndQuestion() {
        val answer = etSetupRecoveryAnswer.text.toString().trim()
        if (answer.length < 2) {
            tvSetupQuestionHint.text = "Please enter at least 2 characters for your recovery answer."
            tvSetupQuestionHint.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
            return
        }
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isBlank()) return

        val question = spinnerRecoveryQuestion.selectedItem?.toString()
            ?: ClanVaultPinManager.RECOVERY_QUESTIONS.first()
        val pinSalt = ClanVaultPinManager.generateSalt()
        val pinHash = ClanVaultPinManager.hashSecret(pendingFirstPin, pinSalt)
        val ansSalt = ClanVaultPinManager.generateSalt()
        val ansHash = ClanVaultPinManager.hashSecret(answer, ansSalt)

        btnSaveVaultPinAndQuestion.isEnabled = false
        btnSaveVaultPinAndQuestion.text = "Sealing…"

        firestoreHelper.saveUserVaultPin(
            userId = uid,
            pinHash = pinHash,
            pinSalt = pinSalt,
            recoveryQuestion = question,
            answerHash = ansHash,
            answerSalt = ansSalt,
            onSuccess = {
                if (isFinishing || isDestroyed) return@saveUserVaultPin
                ClanVaultPinManager.clearFailedAttempts(this, uid)
                showSealedDonePanel(
                    title = "$treeName Vault Sealed",
                    subtitle = "Your 4-digit Security PIN and secret recovery answer now protect every family tree you own."
                )
            },
            onFailure = { err ->
                if (!isFinishing && !isDestroyed) {
                    btnSaveVaultPinAndQuestion.isEnabled = true
                    btnSaveVaultPinAndQuestion.text = "Seal Clan Vault"
                    KinTraceAlert.show(this, err.message ?: "Could not save Security PIN. Try again.")
                }
            }
        )
    }

    private fun persistUpdatedPinOnly(newPin: String, isFromForgotReset: Boolean) {
        val uid = authHelper.getCurrentUserId().orEmpty()
        val profile = loadedProfile
        if (uid.isBlank() || profile == null) return

        val newSalt = ClanVaultPinManager.generateSalt()
        val newHash = ClanVaultPinManager.hashSecret(newPin, newSalt)

        firestoreHelper.saveUserVaultPin(
            userId = uid,
            pinHash = newHash,
            pinSalt = newSalt,
            recoveryQuestion = profile.vaultRecoveryQuestion,
            answerHash = profile.vaultRecoveryAnswerHash,
            answerSalt = profile.vaultRecoveryAnswerSalt,
            onSuccess = {
                if (isFinishing || isDestroyed) return@saveUserVaultPin
                ClanVaultPinManager.clearFailedAttempts(this, uid)
                if (isFromForgotReset) {
                    val notif = NotificationHelper.createVaultPinResetNotification(uid)
                    firestoreHelper.addNotification(notif)
                    SecurityAlertNotificationManager.showSecurityAlert(
                        context = this,
                        alertId = "pin_reset_${System.currentTimeMillis()}",
                        title = notif.title,
                        body = notif.message,
                        openRecoveryVault = false
                    )
                }
                showSealedDonePanel(
                    title = if (isFromForgotReset) "Security PIN Reset" else "Security PIN Updated",
                    subtitle = if (isFromForgotReset) {
                        "Your new 4-digit PIN is active immediately, and a security notice was sent to your device."
                    } else {
                        "Your updated 4-digit Security PIN is active immediately."
                    }
                )
            },
            onFailure = { err ->
                if (!isFinishing && !isDestroyed) {
                    showDialError(err.message ?: "Could not save PIN. Check connection.")
                }
            }
        )
    }

    private fun verifyPasswordAndRecoveryAnswer() {
        val password = etForgotPinPassword.text.toString()
        val answer = etForgotPinAnswer.text.toString().trim()
        val profile = loadedProfile

        if (password.isEmpty()) {
            tvForgotVerifyHint.text = "Please enter your KinTrace login password."
            tvForgotVerifyHint.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
            return
        }
        if (answer.isEmpty()) {
            tvForgotVerifyHint.text = "Please enter your secret recovery answer."
            tvForgotVerifyHint.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
            return
        }
        if (profile == null || !ClanVaultPinManager.verifyRecoveryAnswer(
                answer,
                profile.vaultRecoveryAnswerHash,
                profile.vaultRecoveryAnswerSalt
            )
        ) {
            tvForgotVerifyHint.text = "Secret recovery answer did not match."
            tvForgotVerifyHint.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
            return
        }

        btnVerifyForgotPin.isEnabled = false
        btnVerifyForgotPin.text = "Verifying…"
        authHelper.reauthenticateWithPassword(
            password = password,
            onSuccess = {
                if (isFinishing || isDestroyed) return@reauthenticateWithPassword
                btnVerifyForgotPin.isEnabled = true
                btnVerifyForgotPin.text = "Verify & Choose New PIN"
                keypadPurpose = KeypadPurpose.FORGOT_NEW_FIRST
                showKeypadPanel()
            },
            onFailure = { errMsg ->
                if (!isFinishing && !isDestroyed) {
                    btnVerifyForgotPin.isEnabled = true
                    btnVerifyForgotPin.text = "Verify & Choose New PIN"
                    tvForgotVerifyHint.text = errMsg
                    tvForgotVerifyHint.setTextColor(ContextCompat.getColor(this, R.color.folio_danger))
                }
            }
        )
    }

    private fun handleBackNavigation() {
        val profile = loadedProfile
        when {
            mode == MODE_SETUP_FIRST_CLAN && activePanel == ScreenPanel.RECOVERY_QUESTION_SETUP -> {
                keypadPurpose = KeypadPurpose.SETUP_NEW_FIRST
                showKeypadPanel()
            }
            mode == MODE_MANAGE && activePanel != ScreenPanel.MANAGE_OVERVIEW && activePanel != ScreenPanel.SEALED_DONE && profile?.hasVaultPin == true -> {
                showManagePanel(profile)
            }
            else -> finishWithOptionalHomeRoute()
        }
    }

    private fun finishWithOptionalHomeRoute() {
        if (returnToHome && mode == MODE_SETUP_FIRST_CLAN) {
            val targetId = returnTreeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this) }
            startActivity(
                Intent(this, HomeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    if (targetId.isNotBlank()) {
                        putExtra("TREE_ID", targetId)
                        putExtra("NEWLY_PLANTED_TREE_ID", targetId)
                    }
                }
            )
        }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBackNavigation()
    }
}
