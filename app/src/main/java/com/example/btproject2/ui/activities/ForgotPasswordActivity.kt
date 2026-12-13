package com.example.btproject2.ui.activities

import com.example.btproject2.utils.KinTraceAlert

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.ui.views.LiveFieldGuardView
import com.example.btproject2.utils.LiveGuardMotionHelper
import com.example.btproject2.utils.NotificationHelper

class ForgotPasswordActivity : AppCompatActivity() {

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()

    private lateinit var etEmail: EditText
    private lateinit var btnSendReset: Button
    private lateinit var cardSuccess: LinearLayout
    private lateinit var tvSuccessMessage: TextView
    private lateinit var btnOpenEmailApp: Button
    private lateinit var btnResend: TextView
    private lateinit var tvResendCooldown: TextView
    private var layoutResetEmailField: View? = null
    private var guardResetEmail: LiveFieldGuardView? = null
    private var emailTouched: Boolean = false
    private var emailHadError: Boolean = false
    private var wasResetBlocked: Boolean = false

    private var resendTimer: CountDownTimer? = null
    private var isResendCooldownActive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_forgot_password)

        val btnBack = findViewById<TextView>(R.id.btnBack)
        val btnReturnToSignIn = findViewById<TextView?>(R.id.btnReturnToSignIn)
        etEmail = findViewById(R.id.etEmail)
        layoutResetEmailField = findViewById(R.id.layoutResetEmailField)
        guardResetEmail = findViewById(R.id.guardResetEmail)
        btnSendReset = findViewById(R.id.btnSendReset)
        cardSuccess = findViewById(R.id.cardSuccess)
        tvSuccessMessage = findViewById(R.id.tvSuccessMessage)
        btnOpenEmailApp = findViewById(R.id.btnOpenEmailApp)
        btnResend = findViewById(R.id.btnResend)
        tvResendCooldown = findViewById(R.id.tvResendCooldown)

        etEmail.doOnTextChanged { _, _, _, _ ->
            validateResetEmailLive(enforceRequired = false, forcePulse = false)
        }
        etEmail.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                emailTouched = true
                validateResetEmailLive(enforceRequired = false, forcePulse = false)
            }
        }

        btnBack.setOnClickListener { finish() }
        btnReturnToSignIn?.setOnClickListener { finish() }

        btnSendReset.setOnClickListener {
            attemptPasswordReset()
        }

        btnResend.setOnClickListener {
            if (!isResendCooldownActive) {
                attemptPasswordReset()
            }
        }

        btnOpenEmailApp.setOnClickListener {
            try {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_APP_EMAIL)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
            } catch (e: Exception) {
                try {
                    val mailIntent = Intent(Intent.ACTION_VIEW, Uri.parse("mailto:"))
                    startActivity(mailIntent)
                } catch (ex: Exception) {
                    KinTraceAlert.show(this, "Please open your email application manually")
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        resendTimer?.cancel()
    }

    private fun validateResetEmailLive(
        enforceRequired: Boolean,
        forcePulse: Boolean
    ): Boolean {
        val raw = etEmail.text?.toString().orEmpty()
        val trimmed = raw.trim()
        val hasImmediateBadChar = raw.any { it.isWhitespace() }
        val shouldEvaluate = enforceRequired || emailTouched || emailHadError || hasImmediateBadChar
        val issue = if (shouldEvaluate) {
            MemberFormLiveValidator.validateEmailLive(
                email = trimmed,
                enforceRequired = enforceRequired || emailTouched,
                checkDisposable = false
            )
        } else null

        val targetBox = layoutResetEmailField ?: etEmail
        if (issue != null) {
            emailHadError = true
            guardResetEmail?.showIssue(issue, targetFieldView = targetBox, forcePulse = forcePulse)
        } else if (emailHadError && trimmed.isNotBlank()) {
            emailHadError = false
            guardResetEmail?.showVerifiedAndCollapse("Email Valid", "Recovery email format is valid.", targetBox)
        } else {
            guardResetEmail?.clearQuietly(targetBox)
        }

        if (btnSendReset.isEnabled) {
            val isBlocked = issue != null
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                button = btnSendReset,
                isBlocked = isBlocked,
                normalLabel = "Send Reset Link ➔",
                blockedLabel = "Check Email Above",
                wasBlockedBefore = wasResetBlocked
            )
            wasResetBlocked = isBlocked
        }
        return MemberFormLiveValidator.validateEmailLive(trimmed, enforceRequired = true, checkDisposable = false) == null
    }

    private fun attemptPasswordReset() {
        emailTouched = true
        if (!validateResetEmailLive(enforceRequired = true, forcePulse = true)) {
            etEmail.requestFocus()
            return
        }
        val email = etEmail.text.toString().trim()

        if (isResendCooldownActive) {
            KinTraceAlert.show(this, "Please wait before requesting another reset email")
            return
        }

        btnSendReset.isEnabled = false
        btnSendReset.text = "Sending..."

        authHelper.sendPasswordResetEmail(
            email,
            onSuccess = {
                btnSendReset.isEnabled = true
                btnSendReset.text = "Send Reset Link ➔"
                cardSuccess.visibility = View.VISIBLE
                val maskedEmail = com.example.btproject2.utils.EmailPrivacyMasker.mask(email)
                tvSuccessMessage.text = "A password recovery link has been sent to $maskedEmail."

                startResendCountdown(60)

                // 8.d Account Recovery Notification (DFD D7)
                val notif = NotificationHelper.createAccountRecoveryNotification(email)
                firestoreHelper.addNotification(notif)

                KinTraceAlert.show(this, "Password reset email sent! Check your Inbox and Spam/Junk.")
            },
            onFailure = { error ->
                btnSendReset.isEnabled = true
                btnSendReset.text = "Send Reset Link ➔"
                com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                    .setTitle("Error")
                    .setMessage(error.message ?: "Failed to send reset email. Please verify your address.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        )
    }

    private fun startResendCountdown(seconds: Long) {
        isResendCooldownActive = true
        btnResend.isEnabled = false
        btnResend.setTextColor(resources.getColor(R.color.text_hint, null))
        tvResendCooldown.visibility = View.VISIBLE

        resendTimer?.cancel()
        resendTimer = object : CountDownTimer(seconds * 1000, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                val sec = millisUntilFinished / 1000
                tvResendCooldown.text = "Resend available in ${sec}s"
            }

            override fun onFinish() {
                isResendCooldownActive = false
                btnResend.isEnabled = true
                btnResend.setTextColor(resources.getColor(R.color.primary, null))
                tvResendCooldown.visibility = View.GONE
            }
        }.start()
    }
}

