package com.example.btproject2.ui.activities

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.UserProfile
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.ui.dialogs.TermsOfServiceBottomSheet
import com.example.btproject2.ui.views.LiveFieldGuardView
import com.example.btproject2.utils.EmailDeliverabilityVerifier
import com.example.btproject2.utils.EmailDeliverabilityVerifier.EmailCheckStatus
import com.example.btproject2.utils.EmailDeliverabilityVerifier.EmailVerificationResult
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.LiveGuardMotionHelper
import com.example.btproject2.utils.OnboardingIdentityHelper
import com.example.btproject2.utils.PasswordEvaluation
import com.example.btproject2.utils.PasswordSecurityPolicy
import com.example.btproject2.utils.PasswordStrengthMeterBinder
import com.example.btproject2.utils.PhilippineNameRules
import com.example.btproject2.utils.RegistrationValidator
import com.example.btproject2.utils.ThemePreferences
import com.example.btproject2.utils.TreePreferences

class RegisterActivity : AppCompatActivity() {

    companion object {
        private const val KEY_STEP = "key_register_step"
        private const val KEY_TOS_ACCEPTED = "key_tos_accepted"
        private const val KEY_IS_PASS_VISIBLE = "key_is_pass_visible"
        private const val KEY_IS_CONFIRM_VISIBLE = "key_is_confirm_visible"
        private const val EMAIL_DEBOUNCE_MS = 420L
    }

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentStep = 1
    private var isTosAccepted = false
    private var isProgrammaticChange = false
    private var emailRequestSeq = 0
    private var isEmailChecking = false
    private var lastEmailVerification: EmailVerificationResult? = null
    private var pendingEmailRunnable: Runnable? = null

    private var isPasswordVisible = false
    private var isConfirmVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePreferences.applyTheme(ThemePreferences.getThemeMode(this))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)

        if (savedInstanceState != null) {
            currentStep = savedInstanceState.getInt(KEY_STEP, 1)
            isTosAccepted = savedInstanceState.getBoolean(KEY_TOS_ACCEPTED, false)
            isPasswordVisible = savedInstanceState.getBoolean(KEY_IS_PASS_VISIBLE, false)
            isConfirmVisible = savedInstanceState.getBoolean(KEY_IS_CONFIRM_VISIBLE, false)
        }

        // Top chrome & progress
        val btnBack = findViewById<TextView>(R.id.btnBackToWelcome)
        val btnThemeToggle = findViewById<FrameLayout?>(R.id.btnRegisterThemeToggle)
        val ivThemeIcon = findViewById<ImageView?>(R.id.ivRegisterThemeIcon)
        val viewProgressFill = findViewById<View?>(R.id.viewRegisterProgressFill)
        val viewProgressRemainder = findViewById<View?>(R.id.viewRegisterProgressRemainder)
        val tvStepLeft = findViewById<TextView?>(R.id.tvRegisterStepLeft)
        val tvStepRight = findViewById<TextView?>(R.id.tvRegisterStepRight)
        val scrollRegister = findViewById<ScrollView?>(R.id.scrollRegister)

        // Step containers
        val layoutStep1 = findViewById<LinearLayout>(R.id.layoutRegisterStep1)
        val layoutStep2 = findViewById<LinearLayout>(R.id.layoutRegisterStep2)

        // Nameplate preview
        val tvNameplateMonogram = findViewById<TextView?>(R.id.tvNameplateMonogram)
        val tvNameplateFullName = findViewById<TextView?>(R.id.tvNameplateFullName)
        val tvNameplateHint = findViewById<TextView?>(R.id.tvNameplateHint)

        // Identity & Email fields (Step 1)
        val etFullName = findViewById<EditText>(R.id.etFullName)
        val etFirstName = findViewById<EditText>(R.id.etFirstName)
        val etMiddleName = findViewById<EditText>(R.id.etMiddleName)
        val etLastName = findViewById<EditText>(R.id.etLastName)
        val etSuffix = findViewById<EditText>(R.id.etSuffix)
        val guardNames = findViewById<LiveFieldGuardView?>(R.id.guardRegisterNames)

        val layoutEmailSheet = findViewById<LinearLayout?>(R.id.layoutEmailSheet)
        val etEmail = findViewById<EditText>(R.id.etEmail)
        val guardEmail = findViewById<LiveFieldGuardView?>(R.id.guardRegisterEmail)
        val layoutEmailVerifyStatus = findViewById<LinearLayout?>(R.id.layoutEmailVerifyStatus)
        val dotEvFormat = findViewById<View?>(R.id.dotEvFormat)
        val tvEvFormat = findViewById<TextView?>(R.id.tvEvFormat)
        val dotEvBurner = findViewById<View?>(R.id.dotEvBurner)
        val tvEvBurner = findViewById<TextView?>(R.id.tvEvBurner)
        val pbEmailVerifyMx = findViewById<ProgressBar?>(R.id.pbEmailVerifyMx)
        val dotEvMx = findViewById<View?>(R.id.dotEvMx)
        val tvEvMx = findViewById<TextView?>(R.id.tvEvMx)
        val tvEmailVerifyMsg = findViewById<TextView?>(R.id.tvEmailVerifyMsg)
        val btnFixEmailTypo = findViewById<TextView?>(R.id.btnFixEmailTypo)

        val chipGmail = findViewById<TextView?>(R.id.chipGmail)
        val chipYahoo = findViewById<TextView?>(R.id.chipYahoo)
        val chipOutlook = findViewById<TextView?>(R.id.chipOutlook)
        val chipIcloud = findViewById<TextView?>(R.id.chipIcloud)

        val btnContinueToStep2 = findViewById<TextView>(R.id.btnContinueToStep2)
        val tvStep1Helper = findViewById<TextView?>(R.id.tvStep1Helper)
        val tvGoToLogin = findViewById<TextView>(R.id.tvGoToLogin)

        // Step 2 views
        val tvStep2RecapName = findViewById<TextView?>(R.id.tvStep2RecapName)
        val tvStep2RecapEmail = findViewById<TextView?>(R.id.tvStep2RecapEmail)
        val tvStep2VerifiedBadge = findViewById<TextView?>(R.id.tvStep2VerifiedBadge)
        val btnEditStep1 = findViewById<TextView?>(R.id.btnEditStep1)

        val etPassword = findViewById<EditText>(R.id.etPassword)
        val etConfirmPassword = findViewById<EditText>(R.id.etConfirmPassword)
        val btnTogglePassword = findViewById<ImageView>(R.id.btnTogglePassword)
        val btnToggleConfirmPassword = findViewById<ImageView>(R.id.btnToggleConfirmPassword)
        val layoutStrength = findViewById<View?>(R.id.layoutPasswordStrength)
        val tvMatchPill = findViewById<TextView?>(R.id.tvPasswordMatchPill)

        val layoutTosContainer = findViewById<LinearLayout>(R.id.layoutTosContainer)
        val layoutTosIconBox = findViewById<FrameLayout?>(R.id.layoutTosIconBox)
        val ivTosIcon = findViewById<ImageView?>(R.id.ivTosIcon)
        val cbTermsOfService = findViewById<CheckBox>(R.id.cbTermsOfService)
        val tvTermsAgreement = findViewById<TextView>(R.id.tvTermsAgreement)
        val tvTosHint = findViewById<TextView?>(R.id.tvTosHint)
        val tvTosHeaderBadge = findViewById<TextView?>(R.id.tvTosHeaderBadge)
        val tvTosHeaderSubtitle = findViewById<TextView?>(R.id.tvTosHeaderSubtitle)
        val tvCovenantCheckIcon = findViewById<TextView?>(R.id.tvCovenantCheckIcon)

        val btnCreate = findViewById<TextView>(R.id.btnCreateAccount)
        val tvStep2Helper = findViewById<TextView?>(R.id.tvStep2Helper)

        // Theme toggle button icon
        fun refreshThemeIcon() {
            val isDark = ThemePreferences.isDarkTheme(this)
            ivThemeIcon?.setImageResource(if (isDark) R.drawable.ic_pillar_sun else R.drawable.ic_pillar_moon)
        }
        refreshThemeIcon()

        btnThemeToggle?.setOnClickListener { view ->
            val nextMode = if (ThemePreferences.isDarkTheme(this)) {
                ThemePreferences.THEME_LIGHT
            } else {
                ThemePreferences.THEME_DARK
            }
            com.example.btproject2.utils.ThemeTransitionController.switchThemeWithLeafGust(
                activity = this,
                anchorView = view,
                targetMode = nextMode
            )
        }

        // Helpers for structured full name
        fun buildStructuredName(): String {
            val first = etFirstName.text?.toString()?.trim().orEmpty()
            val mid = etMiddleName.text?.toString()?.trim().orEmpty()
            val last = etLastName.text?.toString()?.trim().orEmpty()
            val rawSuf = etSuffix.text?.toString()?.trim().orEmpty()
            val suf = PhilippineNameRules.normalizeSuffix(rawSuf)
            val joined = listOf(first, mid, last, suf).filter { it.isNotBlank() }.joinToString(" ")
            return if (joined.isNotBlank()) joined else etFullName.text?.toString()?.trim()?.replace("\\s+".toRegex(), " ").orEmpty()
        }

        fun updateNameplate() {
            val first = etFirstName.text?.toString()?.trim().orEmpty()
            val mid = etMiddleName.text?.toString()?.trim().orEmpty()
            val last = etLastName.text?.toString()?.trim().orEmpty()
            val full = buildStructuredName()

            val mono = buildString {
                if (first.isNotEmpty()) append(first.first().uppercaseChar())
                if (last.isNotEmpty()) append(last.first().uppercaseChar())
            }.ifEmpty { "KT" }

            tvNameplateMonogram?.text = mono
            tvNameplateFullName?.text = full.ifBlank { "Your Full Name" }

            val hint = if (last.length >= 2) {
                val suggested = OnboardingIdentityHelper.suggestTreeNames(last, mid).firstOrNull() ?: "$last Family"
                "Suggested tree: $suggested"
            } else {
                "Carried onto your “Start With Yourself” card"
            }
            tvNameplateHint?.text = hint
        }

        // Live field validation flags
        var firstTouched = false
        var middleTouched = false
        var lastTouched = false
        var suffixTouched = false
        var namesHadError = false

        fun hasValidNames(): Boolean {
            val f = etFirstName.text?.toString()?.trim().orEmpty()
            val m = etMiddleName.text?.toString()?.trim().orEmpty()
            val l = etLastName.text?.toString()?.trim().orEmpty()
            val s = PhilippineNameRules.normalizeSuffix(etSuffix.text?.toString()?.trim().orEmpty())
            if (f.length < 2 || l.length < 2) return false
            if (PhilippineNameRules.validateNameField(f, "First name", required = true) != null) return false
            if (PhilippineNameRules.validateNameField(m, "Middle name", required = false) != null) return false
            if (PhilippineNameRules.validateNameField(l, "Last name", required = true) != null) return false
            val rawSuf = etSuffix.text?.toString()?.trim().orEmpty()
            if (rawSuf.isNotBlank() && s.equals(rawSuf, ignoreCase = true) &&
                PhilippineNameRules.validateNameField(s, "Suffix", required = false) != null
            ) {
                return false
            }
            return true
        }

        fun validateNamesLive(enforceRequired: Boolean = false, forcePulse: Boolean = false): EditText? {
            val firstVal = etFirstName.text?.toString().orEmpty()
            val midVal = etMiddleName.text?.toString().orEmpty()
            val lastVal = etLastName.text?.toString().orEmpty()
            val sufVal = etSuffix.text?.toString().orEmpty()

            val firstIssue = MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_FIRST_NAME,
                value = firstVal,
                fieldLabel = "First Name",
                required = true,
                enforceRequired = enforceRequired || firstTouched
            )
            val midIssue = MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_MIDDLE_NAME,
                value = midVal,
                fieldLabel = "Middle Name",
                required = false,
                enforceRequired = enforceRequired || middleTouched
            )
            val lastIssue = MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_LAST_NAME,
                value = lastVal,
                fieldLabel = "Last Name",
                required = true,
                enforceRequired = enforceRequired || lastTouched
            )
            val sufIssue = MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = MemberFormLiveValidator.FIELD_SUFFIX,
                value = sufVal,
                fieldLabel = "Suffix",
                required = false,
                enforceRequired = enforceRequired || suffixTouched
            )

            val activeIssue = firstIssue ?: lastIssue ?: midIssue ?: sufIssue
            val targetField = when (activeIssue?.fieldKey) {
                MemberFormLiveValidator.FIELD_FIRST_NAME -> etFirstName
                MemberFormLiveValidator.FIELD_LAST_NAME -> etLastName
                MemberFormLiveValidator.FIELD_MIDDLE_NAME -> etMiddleName
                MemberFormLiveValidator.FIELD_SUFFIX -> etSuffix
                else -> etFirstName
            }

            if (activeIssue != null) {
                namesHadError = true
                guardNames?.showIssue(activeIssue, targetFieldView = null, forcePulse = forcePulse) {
                    val cleaned = activeIssue.fixPayload ?: return@showIssue
                    isProgrammaticChange = true
                    targetField.setText(cleaned)
                    targetField.setSelection(cleaned.length)
                    isProgrammaticChange = false
                    updateNameplate()
                    validateNamesLive(enforceRequired = enforceRequired)
                }
                return targetField
            }

            if (namesHadError) {
                namesHadError = false
                guardNames?.showVerifiedAndCollapse(
                    title = "Names Verified",
                    message = "Name formatting looks clean and valid.",
                    targetFieldView = null
                )
            } else {
                guardNames?.clearQuietly(null)
            }
            return null
        }

        fun refreshStep1Cta() {
            val rawEmail = etEmail.text?.toString()?.trim().orEmpty().lowercase()
            val namesOk = hasValidNames()
            val verifiedMatch = lastEmailVerification?.takeIf { it.normalizedEmail == rawEmail }
            val ready = namesOk && (verifiedMatch?.allowsContinuation == true) && !isEmailChecking

            btnContinueToStep2.setBackgroundResource(
                if (ready) R.drawable.bg_register_cta_primary else R.drawable.bg_register_cta_disabled
            )
            btnContinueToStep2.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (ready) R.color.pillar_accent_fg else R.color.pillar_ink_3
                )
            )
            btnContinueToStep2.text = if (isEmailChecking && namesOk) {
                "Checking Email..."
            } else {
                "Continue to Security →"
            }

            tvStep1Helper?.text = when {
                !namesOk -> "Enter your First Name, Last Name, and a working email to continue."
                rawEmail.isEmpty() -> "Enter a working email address to verify it can receive mail."
                isEmailChecking -> "Checking mail server..."
                verifiedMatch == null -> "Tap Continue to verify your email address."
                verifiedMatch.status == EmailCheckStatus.TYPO_SUGGESTED -> "Tap Fix above or update your email spelling."
                !verifiedMatch.allowsContinuation -> "Use a valid, active email address to unlock Step 2."
                else -> "Identity and email domain verified — ready for Step 2."
            }
        }

        fun applyEmailUiChecking(domain: String) {
            layoutEmailSheet?.setBackgroundResource(R.drawable.bg_register_grouped_sheet)
            layoutEmailVerifyStatus?.visibility = View.VISIBLE
            layoutEmailVerifyStatus?.setBackgroundResource(R.drawable.bg_register_email_status_idle)

            dotEvFormat?.setBackgroundResource(R.drawable.bg_register_ev_dot_pass)
            tvEvFormat?.setTextColor(ContextCompat.getColor(this, R.color.pillar_sage))

            dotEvBurner?.setBackgroundResource(R.drawable.bg_register_ev_dot_pass)
            tvEvBurner?.setTextColor(ContextCompat.getColor(this, R.color.pillar_sage))

            pbEmailVerifyMx?.visibility = View.VISIBLE
            dotEvMx?.visibility = View.GONE
            tvEvMx?.setTextColor(ContextCompat.getColor(this, R.color.pillar_accent))

            tvEmailVerifyMsg?.text = "Checking mail server for $domain..."
            tvEmailVerifyMsg?.setTextColor(ContextCompat.getColor(this, R.color.pillar_ink_2))
            btnFixEmailTypo?.visibility = View.GONE
            refreshStep1Cta()
        }

        fun applyEmailUiResult(res: EmailVerificationResult) {
            if (res.status == EmailCheckStatus.EMPTY) {
                layoutEmailSheet?.setBackgroundResource(R.drawable.bg_register_grouped_sheet)
                layoutEmailVerifyStatus?.visibility = View.GONE
                btnFixEmailTypo?.visibility = View.GONE
                refreshStep1Cta()
                return
            }

            layoutEmailVerifyStatus?.visibility = View.VISIBLE
            pbEmailVerifyMx?.visibility = View.GONE
            dotEvMx?.visibility = View.VISIBLE

            val sageColor = ContextCompat.getColor(this, R.color.pillar_sage)
            val mutedColor = ContextCompat.getColor(this, R.color.pillar_ink_3)
            val dangerColor = ContextCompat.getColor(this, R.color.folio_danger)
            val warnColor = ContextCompat.getColor(this, R.color.warning)

            when (res.status) {
                EmailCheckStatus.INVALID_FORMAT -> {
                    layoutEmailSheet?.setBackgroundResource(R.drawable.bg_register_grouped_sheet_bad)
                    layoutEmailVerifyStatus?.setBackgroundResource(R.drawable.bg_register_email_status_bad)
                    dotEvFormat?.setBackgroundResource(R.drawable.bg_register_ev_dot_fail)
                    tvEvFormat?.setTextColor(dangerColor)
                    dotEvBurner?.setBackgroundResource(R.drawable.bg_register_ev_dot_idle)
                    tvEvBurner?.setTextColor(mutedColor)
                    dotEvMx?.setBackgroundResource(R.drawable.bg_register_ev_dot_idle)
                    tvEvMx?.setTextColor(mutedColor)
                    tvEmailVerifyMsg?.text = res.message
                    tvEmailVerifyMsg?.setTextColor(dangerColor)
                    btnFixEmailTypo?.visibility = View.GONE
                }
                EmailCheckStatus.TYPO_SUGGESTED -> {
                    layoutEmailSheet?.setBackgroundResource(R.drawable.bg_register_grouped_sheet_warn)
                    layoutEmailVerifyStatus?.setBackgroundResource(R.drawable.bg_register_email_status_warn)
                    dotEvFormat?.setBackgroundResource(R.drawable.bg_register_ev_dot_pass)
                    tvEvFormat?.setTextColor(sageColor)
                    dotEvBurner?.setBackgroundResource(R.drawable.bg_register_ev_dot_warn)
                    tvEvBurner?.setTextColor(warnColor)
                    dotEvMx?.setBackgroundResource(R.drawable.bg_register_ev_dot_idle)
                    tvEvMx?.setTextColor(mutedColor)
                    tvEmailVerifyMsg?.text = res.message
                    tvEmailVerifyMsg?.setTextColor(warnColor)
                    val fixedDomain = res.suggestedEmail?.substringAfter("@").orEmpty()
                    if (fixedDomain.isNotBlank()) {
                        btnFixEmailTypo?.text = "Fix to @$fixedDomain"
                        btnFixEmailTypo?.visibility = View.VISIBLE
                    } else {
                        btnFixEmailTypo?.visibility = View.GONE
                    }
                }
                EmailCheckStatus.DISPOSABLE_BLOCKED -> {
                    layoutEmailSheet?.setBackgroundResource(R.drawable.bg_register_grouped_sheet_bad)
                    layoutEmailVerifyStatus?.setBackgroundResource(R.drawable.bg_register_email_status_bad)
                    dotEvFormat?.setBackgroundResource(R.drawable.bg_register_ev_dot_pass)
                    tvEvFormat?.setTextColor(sageColor)
                    dotEvBurner?.setBackgroundResource(R.drawable.bg_register_ev_dot_fail)
                    tvEvBurner?.setTextColor(dangerColor)
                    dotEvMx?.setBackgroundResource(R.drawable.bg_register_ev_dot_idle)
                    tvEvMx?.setTextColor(mutedColor)
                    tvEmailVerifyMsg?.text = res.message
                    tvEmailVerifyMsg?.setTextColor(dangerColor)
                    btnFixEmailTypo?.visibility = View.GONE
                }
                EmailCheckStatus.MAIL_SERVER_NOT_FOUND -> {
                    layoutEmailSheet?.setBackgroundResource(R.drawable.bg_register_grouped_sheet_bad)
                    layoutEmailVerifyStatus?.setBackgroundResource(R.drawable.bg_register_email_status_bad)
                    dotEvFormat?.setBackgroundResource(R.drawable.bg_register_ev_dot_pass)
                    tvEvFormat?.setTextColor(sageColor)
                    dotEvBurner?.setBackgroundResource(R.drawable.bg_register_ev_dot_pass)
                    tvEvBurner?.setTextColor(sageColor)
                    dotEvMx?.setBackgroundResource(R.drawable.bg_register_ev_dot_fail)
                    tvEvMx?.setTextColor(dangerColor)
                    tvEmailVerifyMsg?.text = res.message
                    tvEmailVerifyMsg?.setTextColor(dangerColor)
                    btnFixEmailTypo?.visibility = View.GONE
                }
                EmailCheckStatus.VERIFIED,
                EmailCheckStatus.OFFLINE_FALLBACK_ALLOWED -> {
                    layoutEmailSheet?.setBackgroundResource(R.drawable.bg_register_grouped_sheet_ok)
                    layoutEmailVerifyStatus?.setBackgroundResource(R.drawable.bg_register_email_status_ok)
                    dotEvFormat?.setBackgroundResource(R.drawable.bg_register_ev_dot_pass)
                    tvEvFormat?.setTextColor(sageColor)
                    dotEvBurner?.setBackgroundResource(R.drawable.bg_register_ev_dot_pass)
                    tvEvBurner?.setTextColor(sageColor)
                    dotEvMx?.setBackgroundResource(R.drawable.bg_register_ev_dot_pass)
                    tvEvMx?.setTextColor(sageColor)
                    tvEmailVerifyMsg?.text = res.message
                    tvEmailVerifyMsg?.setTextColor(sageColor)
                    btnFixEmailTypo?.visibility = View.GONE
                }
                EmailCheckStatus.EMPTY -> Unit
            }
            refreshStep1Cta()
        }

        fun runLiveEmailCheck(immediate: Boolean = false, onFinished: ((EmailVerificationResult) -> Unit)? = null) {
            pendingEmailRunnable?.let { mainHandler.removeCallbacks(it) }
            val rawEmail = etEmail.text?.toString()?.trim().orEmpty()
            val normalized = rawEmail.lowercase()
            val reqId = ++emailRequestSeq

            if (normalized.isEmpty()) {
                isEmailChecking = false
                val emptyRes = EmailVerificationResult("", EmailCheckStatus.EMPTY, "")
                lastEmailVerification = null
                applyEmailUiResult(emptyRes)
                onFinished?.invoke(emptyRes)
                return
            }

            // Fast synchronous layers first so errors appear immediately
            val formatCheck = RegistrationValidator.validateEmail(normalized)
            if (formatCheck is RegistrationValidator.FieldResult.Invalid) {
                isEmailChecking = false
                val status = if (formatCheck.errorMessage.contains("Disposable", ignoreCase = true)) {
                    EmailCheckStatus.DISPOSABLE_BLOCKED
                } else {
                    EmailCheckStatus.INVALID_FORMAT
                }
                val syncRes = EmailVerificationResult(normalized, status, formatCheck.errorMessage)
                lastEmailVerification = syncRes
                applyEmailUiResult(syncRes)
                onFinished?.invoke(syncRes)
                return
            }

            val typoSuggestion = RegistrationValidator.suggestEmailTypoCorrection(normalized)
            if (typoSuggestion != null) {
                isEmailChecking = false
                val typoRes = EmailVerificationResult(
                    normalizedEmail = normalized,
                    status = EmailCheckStatus.TYPO_SUGGESTED,
                    message = "Did you mean $typoSuggestion?",
                    suggestedEmail = typoSuggestion
                )
                lastEmailVerification = typoRes
                applyEmailUiResult(typoRes)
                onFinished?.invoke(typoRes)
                return
            }

            // Valid syntax & clean domain -> perform live DNS MX lookup
            val domain = normalized.substringAfter("@")
            val executeMx = Runnable {
                if (reqId != emailRequestSeq || isFinishing || isDestroyed) return@Runnable
                isEmailChecking = true
                applyEmailUiChecking(domain)
                EmailDeliverabilityVerifier.verifyAsync(normalized) { result ->
                    mainHandler.post {
                        if (reqId != emailRequestSeq || isFinishing || isDestroyed) return@post
                        isEmailChecking = false
                        lastEmailVerification = result
                        applyEmailUiResult(result)
                        onFinished?.invoke(result)
                    }
                }
            }

            if (immediate) {
                executeMx.run()
            } else {
                lastEmailVerification = null
                refreshStep1Cta()
                pendingEmailRunnable = executeMx
                mainHandler.postDelayed(executeMx, EMAIL_DEBOUNCE_MS)
            }
        }

        // Step 2 dynamic visual updates
        fun renderTosVisualState() {
            cbTermsOfService.isChecked = isTosAccepted
            if (isTosAccepted) {
                layoutTosContainer.setBackgroundResource(R.drawable.bg_register_terms_accepted)
                layoutTosIconBox?.setBackgroundResource(R.drawable.bg_register_icon_emblem_ok)
                ivTosIcon?.setImageResource(R.drawable.ic_check_minimal)
                ivTosIcon?.setColorFilter(ContextCompat.getColor(this, R.color.white))
                tvTosHeaderSubtitle?.text = "All 16 policies reviewed & accepted"
                tvTosHeaderSubtitle?.setTextColor(ContextCompat.getColor(this, R.color.pillar_sage))
                tvTermsAgreement.text = "Agreed"
                tvTermsAgreement.setTextColor(ContextCompat.getColor(this, R.color.pillar_sage))
                tvTermsAgreement.setBackgroundResource(R.drawable.bg_register_badge_sage)
                tvTosHeaderBadge?.text = "✓ Accepted"
                tvTosHint?.text = "✓ Ready (16/16)"
            } else {
                layoutTosContainer.setBackgroundResource(R.drawable.bg_register_terms_idle)
                layoutTosIconBox?.setBackgroundResource(R.drawable.bg_register_icon_emblem)
                ivTosIcon?.setImageResource(R.drawable.ic_doc_minimal)
                ivTosIcon?.setColorFilter(ContextCompat.getColor(this, R.color.pillar_accent))
                tvTosHeaderSubtitle?.text = "16 policies · PH Data Privacy & Family Code"
                tvTosHeaderSubtitle?.setTextColor(ContextCompat.getColor(this, R.color.pillar_ink_2))
                tvTermsAgreement.text = "Review"
                tvTermsAgreement.setTextColor(ContextCompat.getColor(this, R.color.pillar_accent))
                tvTermsAgreement.setBackgroundResource(R.drawable.bg_register_badge_soft)
                tvTosHeaderBadge?.text = "Review"
                tvTosHint?.text = "(0/16)"
            }
        }

        fun refreshStep2Cta(evaluation: PasswordEvaluation? = null, isMatching: Boolean? = null) {
            val pass = etPassword.text?.toString().orEmpty()
            val confirm = etConfirmPassword.text?.toString().orEmpty()
            val eval = evaluation ?: PasswordSecurityPolicy.evaluate(pass)
            val matching = isMatching ?: (confirm.isNotEmpty() && confirm == pass)
            val readyToCreate = eval.isSecured && matching && isTosAccepted

            btnCreate.isEnabled = true
            btnCreate.setBackgroundResource(
                if (readyToCreate) R.drawable.bg_register_cta_primary else R.drawable.bg_register_cta_disabled
            )
            btnCreate.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (readyToCreate) R.color.pillar_accent_fg else R.color.pillar_ink_3
                )
            )
            tvStep2Helper?.text = when {
                !eval.isSecured -> "Complete all 4 password checks above."
                !matching -> "Re-enter your password so both boxes match."
                !isTosAccepted -> "Tap “Review” above to read and accept the 16 Terms."
                else -> "Everything verified — ready to create your account."
            }
        }

        // Step switching
        fun showStep(step: Int, scrollToTop: Boolean = true) {
            currentStep = step
            if (step == 1) {
                layoutStep1.visibility = View.VISIBLE
                layoutStep2.visibility = View.GONE
                btnBack.text = "← Back"
                tvStepLeft?.text = "STEP 1 OF 2 · YOUR IDENTITY"
                tvStepRight?.text = "SECURITY NEXT"
                (viewProgressRemainder?.layoutParams as? LinearLayout.LayoutParams)?.let {
                    it.weight = 1f
                    viewProgressRemainder.layoutParams = it
                }
                refreshStep1Cta()
            } else {
                layoutStep1.visibility = View.GONE
                layoutStep2.visibility = View.VISIBLE
                btnBack.text = "← Step 1"
                tvStepLeft?.text = "STEP 2 OF 2 · SECURE & AGREE"
                tvStepRight?.text = "FINAL STEP"
                (viewProgressRemainder?.layoutParams as? LinearLayout.LayoutParams)?.let {
                    it.weight = 0f
                    viewProgressRemainder.layoutParams = it
                }
                tvStep2RecapName?.text = buildStructuredName().ifBlank { "New Family Steward" }
                val cleanEmail = etEmail.text?.toString()?.trim().orEmpty()
                tvStep2RecapEmail?.text = cleanEmail
                val showOfflineNote = lastEmailVerification?.status == EmailCheckStatus.OFFLINE_FALLBACK_ALLOWED
                tvStep2VerifiedBadge?.text = if (showOfflineNote) "Format OK" else "✓ Verified"
                renderTosVisualState()
                refreshStep2Cta()
            }
            if (scrollToTop) {
                scrollRegister?.post { scrollRegister.smoothScrollTo(0, 0) }
            }
        }

        // Terms sheet launcher
        val openTermsBottomSheet = {
            TermsOfServiceBottomSheet.newInstance(
                alreadyAccepted = isTosAccepted,
                onAccepted = {
                    isTosAccepted = true
                    renderTosVisualState()
                    refreshStep2Cta()
                }
            ).show(supportFragmentManager, TermsOfServiceBottomSheet.TAG)
        }

        layoutTosContainer.setOnClickListener { openTermsBottomSheet() }
        tvTermsAgreement.setOnClickListener { openTermsBottomSheet() }
        btnEditStep1?.setOnClickListener { showStep(1) }

        btnBack.setOnClickListener {
            if (currentStep == 2) showStep(1) else finish()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentStep == 2) {
                    showStep(1)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        // Password visibility toggles (preserve state)
        fun applyPasswordMaskState() {
            etPassword.transformationMethod = if (isPasswordVisible) {
                HideReturnsTransformationMethod.getInstance()
            } else {
                PasswordTransformationMethod.getInstance()
            }
            btnTogglePassword.setImageResource(if (isPasswordVisible) R.drawable.ic_visibility else R.drawable.ic_visibility_off)
            btnTogglePassword.contentDescription = if (isPasswordVisible) "Hide password" else "Show password"

            etConfirmPassword.transformationMethod = if (isConfirmVisible) {
                HideReturnsTransformationMethod.getInstance()
            } else {
                PasswordTransformationMethod.getInstance()
            }
            btnToggleConfirmPassword.setImageResource(if (isConfirmVisible) R.drawable.ic_visibility else R.drawable.ic_visibility_off)
            btnToggleConfirmPassword.contentDescription = if (isConfirmVisible) "Hide password" else "Show password"
        }
        applyPasswordMaskState()

        btnTogglePassword.setOnClickListener {
            isPasswordVisible = !isPasswordVisible
            applyPasswordMaskState()
            etPassword.setSelection(etPassword.text.length)
        }
        btnToggleConfirmPassword.setOnClickListener {
            isConfirmVisible = !isConfirmVisible
            applyPasswordMaskState()
            etConfirmPassword.setSelection(etConfirmPassword.text.length)
        }

        // Shared theme-aware PasswordStrengthMeterBinder
        if (layoutStrength != null) {
            PasswordStrengthMeterBinder(
                container = layoutStrength,
                etPassword = etPassword,
                etConfirmPassword = etConfirmPassword,
                tvMatchPill = tvMatchPill
            ) { eval, matching ->
                refreshStep2Cta(eval, matching)
            }
        }

        // Name listeners
        val onNameTextChanged = {
            if (!isProgrammaticChange) {
                updateNameplate()
                validateNamesLive()
                refreshStep1Cta()
            }
        }
        etFirstName.doOnTextChanged { _, _, _, _ -> etFirstName.error = null; onNameTextChanged() }
        etMiddleName.doOnTextChanged { _, _, _, _ -> etMiddleName.error = null; onNameTextChanged() }
        etLastName.doOnTextChanged { _, _, _, _ -> etLastName.error = null; onNameTextChanged() }
        etSuffix.doOnTextChanged { _, _, _, _ -> etSuffix.error = null; onNameTextChanged() }

        etFirstName.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) { firstTouched = true; validateNamesLive(); refreshStep1Cta() } }
        etMiddleName.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) { middleTouched = true; validateNamesLive(); refreshStep1Cta() } }
        etLastName.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) { lastTouched = true; validateNamesLive(); refreshStep1Cta() } }
        etSuffix.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) { suffixTouched = true; validateNamesLive(); refreshStep1Cta() } }

        // Email listeners + domain pills + typo 1-tap fix
        etEmail.doOnTextChanged { _, _, _, _ ->
            if (!isProgrammaticChange) {
                etEmail.error = null
                guardEmail?.clearQuietly(null)
                runLiveEmailCheck(immediate = false)
            }
        }
        etEmail.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus && etEmail.text?.isNotBlank() == true) {
                runLiveEmailCheck(immediate = true)
            }
        }

        val attachDomain: (String) -> Unit = { domainSuffix ->
            val currentText = etEmail.text?.toString()?.trim().orEmpty()
            val prefix = if (currentText.contains("@")) currentText.substringBefore("@") else currentText
            isProgrammaticChange = true
            if (prefix.isNotBlank()) {
                etEmail.setText("$prefix$domainSuffix")
                etEmail.setSelection(etEmail.text.length)
            } else {
                etEmail.setText(domainSuffix)
                etEmail.setSelection(0)
            }
            isProgrammaticChange = false
            etEmail.error = null
            if (prefix.isNotBlank()) {
                runLiveEmailCheck(immediate = true)
            } else {
                refreshStep1Cta()
            }
        }
        chipGmail?.setOnClickListener { attachDomain("@gmail.com") }
        chipYahoo?.setOnClickListener { attachDomain("@yahoo.com") }
        chipOutlook?.setOnClickListener { attachDomain("@outlook.com") }
        chipIcloud?.setOnClickListener { attachDomain("@icloud.com") }

        btnFixEmailTypo?.setOnClickListener {
            val fixed = lastEmailVerification?.suggestedEmail ?: return@setOnClickListener
            isProgrammaticChange = true
            etEmail.setText(fixed)
            etEmail.setSelection(fixed.length)
            isProgrammaticChange = false
            runLiveEmailCheck(immediate = true)
        }

        // Prefill support (e.g. Demo Vault upgrade -> Create Account)
        val prefillEmail = intent.getStringExtra("EXTRA_PREFILL_EMAIL")?.trim().orEmpty()
        val prefillName = intent.getStringExtra("EXTRA_PREFILL_NAME")?.trim().orEmpty()
        if (savedInstanceState == null) {
            if (prefillName.isNotEmpty()) {
                isProgrammaticChange = true
                etFullName.setText(prefillName)
                val parsed = OnboardingIdentityHelper.resolveInitialProfileFields(null, prefillName)
                etFirstName.setText(parsed.firstName)
                etMiddleName.setText(parsed.middleName)
                etLastName.setText(parsed.lastName)
                etSuffix.setText(parsed.suffix)
                isProgrammaticChange = false
            }
            if (prefillEmail.isNotEmpty()) {
                isProgrammaticChange = true
                etEmail.setText(prefillEmail)
                isProgrammaticChange = false
            }
        }

        updateNameplate()
        renderTosVisualState()
        if (etEmail.text?.isNotBlank() == true) {
            runLiveEmailCheck(immediate = true)
        }
        showStep(currentStep, scrollToTop = false)

        // Ensure view state restored after theme recreation updates the nameplate & recap cleanly
        scrollRegister?.post {
            if (isFinishing || isDestroyed) return@post
            updateNameplate()
            renderTosVisualState()
            if (etEmail.text?.isNotBlank() == true && lastEmailVerification == null) {
                runLiveEmailCheck(immediate = true)
            }
            showStep(currentStep, scrollToTop = false)
        }

        // Step 1 -> Step 2 gate (blocks fake/invalid/typo emails cleanly)
        btnContinueToStep2.setOnClickListener {
            firstTouched = true
            middleTouched = true
            lastTouched = true
            suffixTouched = true
            val nameErrField = validateNamesLive(enforceRequired = true, forcePulse = true)
            if (nameErrField != null || !hasValidNames()) {
                (nameErrField ?: etFirstName).requestFocus()
                refreshStep1Cta()
                return@setOnClickListener
            }

            val rawEmail = etEmail.text?.toString()?.trim().orEmpty()
            val normalized = rawEmail.lowercase()
            if (normalized.isEmpty()) {
                applyEmailUiResult(
                    EmailVerificationResult(
                        normalizedEmail = "",
                        status = EmailCheckStatus.INVALID_FORMAT,
                        message = "Please enter your email address."
                    )
                )
                etEmail.requestFocus()
                return@setOnClickListener
            }

            val cached = lastEmailVerification?.takeIf { it.normalizedEmail == normalized }
            if (cached != null) {
                if (cached.allowsContinuation) {
                    showStep(2)
                } else {
                    applyEmailUiResult(cached)
                    LiveGuardMotionHelper.playRecoil(layoutEmailVerifyStatus)
                    etEmail.requestFocus()
                }
                return@setOnClickListener
            }

            // Run live check immediately before allowing Step 2
            runLiveEmailCheck(immediate = true) { result ->
                if (result.allowsContinuation) {
                    showStep(2)
                } else {
                    LiveGuardMotionHelper.playRecoil(layoutEmailVerifyStatus)
                    etEmail.requestFocus()
                }
            }
        }

        // Step 2 Create Account submission
        btnCreate.setOnClickListener {
            val first = PhilippineNameRules.toTitleCaseName(etFirstName.text?.toString()?.trim().orEmpty())
            val mid = PhilippineNameRules.toTitleCaseName(etMiddleName.text?.toString()?.trim().orEmpty())
            val last = PhilippineNameRules.toTitleCaseName(etLastName.text?.toString()?.trim().orEmpty())
            val rawSuf = etSuffix.text?.toString()?.trim().orEmpty()
            val suf = PhilippineNameRules.normalizeSuffix(rawSuf)
            val fullName = listOf(first, mid, last, suf).filter { it.isNotBlank() }.joinToString(" ")
            val email = etEmail.text?.toString()?.trim().orEmpty()
            val password = etPassword.text?.toString().orEmpty()
            val confirmPassword = etConfirmPassword.text?.toString().orEmpty()

            if (!hasValidNames() || lastEmailVerification?.allowsContinuation != true) {
                showStep(1)
                return@setOnClickListener
            }

            val validation = RegistrationValidator.validateForm(
                fullName = fullName,
                email = email,
                password = password,
                confirmPassword = confirmPassword
            )

            if (!validation.isValid) {
                if (validation.passwordResult is RegistrationValidator.FieldResult.Invalid) {
                    etPassword.error = validation.passwordResult.errorMessage
                    etPassword.requestFocus()
                } else if (validation.confirmPasswordResult is RegistrationValidator.FieldResult.Invalid) {
                    etConfirmPassword.error = validation.confirmPasswordResult.errorMessage
                    etConfirmPassword.requestFocus()
                } else if (validation.fullNameResult is RegistrationValidator.FieldResult.Invalid) {
                    showStep(1)
                } else if (validation.emailResult is RegistrationValidator.FieldResult.Invalid) {
                    showStep(1)
                }
                refreshStep2Cta()
                return@setOnClickListener
            }

            if (!isTosAccepted) {
                openTermsBottomSheet()
                return@setOnClickListener
            }

            btnCreate.isEnabled = false
            btnCreate.text = "Creating Account..."

            authHelper.register(
                email = email,
                password = password,
                onSuccess = { user ->
                    authHelper.updateDisplayName(fullName, onSuccess = {}, onFailure = {})
                    authHelper.sendEmailVerification(onSuccess = {}, onFailure = {})
                    firestoreHelper.logUserPlatformTrail(
                        actionType = "USER_REGISTERED",
                        category = "ACCOUNTS",
                        details = "New user account registered ({user}).",
                        actorEmail = email
                    )

                    HomeActivity.resetThemeSessionFlags()
                    TreePreferences.clear(this)
                    FirestoreHelper.clearCache()
                    CentralTreeSynchronizer.getInstance().stopRealtimeListener()
                    CentralTreeSynchronizer.getInstance().resetForTesting()

                    val profile = UserProfile(
                        id = user.uid,
                        displayName = fullName,
                        firstName = first,
                        middleName = mid,
                        lastName = last,
                        suffix = suf,
                        email = email,
                        role = "user",
                        currentTreeId = "",
                        tosAcceptedAt = System.currentTimeMillis()
                    )
                    firestoreHelper.saveUserProfile(
                        profile = profile,
                        onSuccess = {
                            runOnUiThread {
                                if (isFinishing || isDestroyed) return@runOnUiThread
                                navigateToVerifyEmail(fullName)
                            }
                        },
                        onFailure = {
                            runOnUiThread {
                                if (isFinishing || isDestroyed) return@runOnUiThread
                                navigateToVerifyEmail(fullName)
                            }
                        }
                    )
                },
                onFailure = { error ->
                    btnCreate.isEnabled = true
                    btnCreate.text = "Create Account"
                    refreshStep2Cta()
                    showMessage("Registration Failed", error.message ?: "Unknown error occurred.")
                }
            )
        }

        tvGoToLogin.setOnClickListener {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
        }
    }

    private fun navigateToVerifyEmail(displayName: String) {
        val intent = Intent(this, VerifyEmailActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("EXTRA_INITIAL_COOLDOWN", true)
            putExtra("EXTRA_DISPLAY_NAME", displayName)
        }
        startActivity(intent)
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_STEP, currentStep)
        outState.putBoolean(KEY_TOS_ACCEPTED, isTosAccepted)
        outState.putBoolean(KEY_IS_PASS_VISIBLE, isPasswordVisible)
        outState.putBoolean(KEY_IS_CONFIRM_VISIBLE, isConfirmVisible)
    }

    override fun onDestroy() {
        super.onDestroy()
        pendingEmailRunnable?.let { mainHandler.removeCallbacks(it) }
    }

    private fun showMessage(title: String, message: String, onDismiss: (() -> Unit)? = null) {
        KinTraceModalDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK") { dialog, _ ->
                dialog.dismiss()
                onDismiss?.invoke()
            }
            .show()
    }
}
