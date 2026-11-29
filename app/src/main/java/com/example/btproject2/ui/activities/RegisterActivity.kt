package com.example.btproject2.ui.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.UserProfile
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.ui.dialogs.TermsOfServiceBottomSheet
import com.example.btproject2.ui.views.LiveFieldGuardView
import com.example.btproject2.utils.LiveGuardMotionHelper
import com.example.btproject2.utils.RegistrationValidator
import com.example.btproject2.utils.TreePreferences

class RegisterActivity : AppCompatActivity() {

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()
    private var isTosAccepted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)

        val btnBack = findViewById<TextView>(R.id.btnBackToWelcome)
        val etFullName = findViewById<EditText>(R.id.etFullName)
        val etFirstName = findViewById<EditText?>(R.id.etFirstName)
        val etMiddleName = findViewById<EditText?>(R.id.etMiddleName)
        val etLastName = findViewById<EditText?>(R.id.etLastName)
        val etSuffix = findViewById<EditText?>(R.id.etSuffix)
        val etEmail = findViewById<EditText>(R.id.etEmail)
        val etPassword = findViewById<EditText>(R.id.etPassword)
        val etConfirmPassword = findViewById<EditText>(R.id.etConfirmPassword)
        val btnTogglePassword = findViewById<ImageView>(R.id.btnTogglePassword)
        val btnToggleConfirmPassword = findViewById<ImageView>(R.id.btnToggleConfirmPassword)
        val layoutTosContainer = findViewById<LinearLayout>(R.id.layoutTosContainer)
        val cbTermsOfService = findViewById<CheckBox>(R.id.cbTermsOfService)
        val tvTermsAgreement = findViewById<TextView>(R.id.tvTermsAgreement)
        val tvTosHint = findViewById<TextView>(R.id.tvTosHint)
        val tvTosHeaderBadge = findViewById<TextView>(R.id.tvTosHeaderBadge)
        val tvTosHeaderSubtitle = findViewById<TextView>(R.id.tvTosHeaderSubtitle)
        val tvCovenantCheckIcon = findViewById<TextView>(R.id.tvCovenantCheckIcon)
        val btnCreate = findViewById<Button>(R.id.btnCreateAccount)
        val tvGoToLogin = findViewById<TextView>(R.id.tvGoToLogin)
        val guardNames = findViewById<LiveFieldGuardView?>(R.id.guardRegisterNames)
        val guardEmail = findViewById<LiveFieldGuardView?>(R.id.guardRegisterEmail)

        btnBack.setOnClickListener { finish() }

        val prefillEmail = intent.getStringExtra("EXTRA_PREFILL_EMAIL")?.trim().orEmpty()
        val prefillName = intent.getStringExtra("EXTRA_PREFILL_NAME")?.trim().orEmpty()
        if (prefillEmail.isNotEmpty()) {
            etEmail.setText(prefillEmail)
        }
        if (prefillName.isNotEmpty()) {
            etFullName.setText(prefillName)
            val tokens = prefillName.split(" ").filter { it.isNotBlank() }
            if (tokens.size == 1) {
                etFirstName?.setText(tokens[0])
            } else if (tokens.size == 2) {
                etFirstName?.setText(tokens[0])
                etLastName?.setText(tokens[1])
            } else if (tokens.size >= 3) {
                etFirstName?.setText(tokens[0])
                etMiddleName?.setText(tokens.subList(1, tokens.size - 1).joinToString(" "))
                etLastName?.setText(tokens.last())
            }
        }

        var refreshRegisterCtaCallback: (() -> Unit)? = null

        // Must-Scroll-To-Bottom Terms of Service BottomSheet invocation
        val openTermsBottomSheet = {
            TermsOfServiceBottomSheet.newInstance(
                alreadyAccepted = isTosAccepted,
                onAccepted = {
                    isTosAccepted = true
                    cbTermsOfService.isChecked = true

                    // Update top header status
                    tvTosHeaderBadge?.text = "✓ Accepted"
                    tvTosHeaderBadge?.setTextColor(getColor(R.color.mint_text))
                    tvTosHeaderSubtitle?.text = "All 16 legal & stewardship policies reviewed & accepted."
                    tvTosHeaderSubtitle?.setTextColor(getColor(R.color.mint_text))

                    // Update right action icon to solid gold plate with dark check
                    tvCovenantCheckIcon?.text = "✓"
                    tvCovenantCheckIcon?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
                    tvCovenantCheckIcon?.setTextColor(getColor(R.color.btn_gold_text))
                    tvCovenantCheckIcon?.setBackgroundResource(R.drawable.bg_covenant_box_gold)

                    // Update label and helper text
                    tvTermsAgreement.text = "Agreed"
                    tvTermsAgreement.setTextColor(getColor(R.color.text_primary))
                    tvTosHint.text = "✓ Ready (16/16)"
                    tvTosHint.setTextColor(getColor(R.color.mint_text))

                    btnCreate.isEnabled = true
                    btnCreate.setBackgroundResource(R.drawable.btn_primary_bg)
                    refreshRegisterCtaCallback?.invoke()
                }
            ).show(supportFragmentManager, TermsOfServiceBottomSheet.TAG)
        }

        layoutTosContainer.setOnClickListener { openTermsBottomSheet() }
        tvTermsAgreement.setOnClickListener { openTermsBottomSheet() }

        // Setup password show/hide visibility toggles
        setupPasswordToggle(etPassword, btnTogglePassword)
        setupPasswordToggle(etConfirmPassword, btnToggleConfirmPassword)

        // Direction 1: Bind dynamic password security meter and criteria badges
        val layoutStrength = findViewById<View?>(R.id.layoutPasswordStrength)
        val tvMatchPill = findViewById<TextView?>(R.id.tvPasswordMatchPill)
        if (layoutStrength != null) {
            com.example.btproject2.utils.PasswordStrengthMeterBinder(
                container = layoutStrength,
                etPassword = etPassword,
                etConfirmPassword = etConfirmPassword,
                tvMatchPill = tvMatchPill
            )
        }

        // Clear errors & evaluate live guards in real-time as user types / blurs
        var firstTouched = false
        var middleTouched = false
        var lastTouched = false
        var suffixTouched = false
        var emailTouched = false
        var namesHadError = false
        var emailHadError = false
        var isProgrammaticNameChange = false
        var wasCreateBlocked = false

        fun updateRegisterCtaVisualLock(hasLiveFieldError: Boolean) {
            if (!isTosAccepted) {
                btnCreate.text = "Create Account"
                return
            }
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                button = btnCreate,
                isBlocked = hasLiveFieldError,
                normalLabel = "Create Account",
                blockedLabel = "Fix Issue Above",
                wasBlockedBefore = wasCreateBlocked
            )
            wasCreateBlocked = hasLiveFieldError
        }

        fun validateNamesLive(
            enforceRequired: Boolean = false,
            forcePulse: Boolean = false
        ): EditText? {
            if (etFirstName == null) return null
            val firstVal = etFirstName.text?.toString().orEmpty()
            val midVal = etMiddleName?.text?.toString().orEmpty()
            val lastVal = etLastName?.text?.toString().orEmpty()
            val sufVal = etSuffix?.text?.toString().orEmpty()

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

            // Restore halos on non-offending name boxes so previous error border disappears cleanly
            listOf(etFirstName, etMiddleName, etLastName, etSuffix).forEach { box ->
                if (box != null && box !== targetField) {
                    LiveGuardMotionHelper.restoreFieldBackground(box)
                }
            }

            if (activeIssue != null) {
                namesHadError = true
                guardNames?.showIssue(activeIssue, targetFieldView = targetField, forcePulse = forcePulse) {
                    val cleaned = activeIssue.fixPayload ?: return@showIssue
                    isProgrammaticNameChange = true
                    targetField?.setText(cleaned)
                    targetField?.setSelection(cleaned.length)
                    isProgrammaticNameChange = false
                    validateNamesLive(enforceRequired = enforceRequired)
                }
                return targetField
            }

            if (namesHadError) {
                namesHadError = false
                guardNames?.showVerifiedAndCollapse(
                    title = "Names Verified",
                    message = "Name formatting looks clean and valid.",
                    targetFieldView = etLastName ?: etFirstName
                )
            } else {
                guardNames?.clearQuietly(etFirstName)
                LiveGuardMotionHelper.restoreFieldBackground(etMiddleName)
                LiveGuardMotionHelper.restoreFieldBackground(etLastName)
                LiveGuardMotionHelper.restoreFieldBackground(etSuffix)
            }
            return null
        }

        fun validateEmailLiveField(
            enforceRequired: Boolean = false,
            forcePulse: Boolean = false
        ): Boolean {
            val raw = etEmail.text?.toString().orEmpty()
            val trimmed = raw.trim()
            val hasImmediateTypo = raw.any { it.isWhitespace() }
            val shouldEvaluate = enforceRequired || emailTouched || emailHadError || hasImmediateTypo
            val issue = if (shouldEvaluate) {
                MemberFormLiveValidator.validateEmailLive(
                    email = trimmed,
                    enforceRequired = enforceRequired || emailTouched,
                    checkDisposable = true
                )
            } else null

            if (issue != null) {
                emailHadError = true
                guardEmail?.showIssue(issue, targetFieldView = etEmail, forcePulse = forcePulse)
                return false
            }

            if (emailHadError && trimmed.isNotBlank()) {
                emailHadError = false
                guardEmail?.showVerifiedAndCollapse(
                    title = "Email Verified",
                    message = "Ready for verification and account security alerts.",
                    targetFieldView = etEmail
                )
            } else if (!emailHadError) {
                guardEmail?.clearQuietly(etEmail)
            }
            return true
        }

        fun refreshRegisterCta() {
            val f = etFirstName?.text?.toString().orEmpty()
            val m = etMiddleName?.text?.toString().orEmpty()
            val l = etLastName?.text?.toString().orEmpty()
            val s = etSuffix?.text?.toString().orEmpty()
            val e = etEmail.text?.toString().orEmpty()
            val hasNameErr = etFirstName != null && (
                MemberFormLiveValidator.validatePersonalNameLive(MemberFormLiveValidator.FIELD_FIRST_NAME, f, "First Name", true, firstTouched) != null ||
                    MemberFormLiveValidator.validatePersonalNameLive(MemberFormLiveValidator.FIELD_MIDDLE_NAME, m, "Middle Name", false, middleTouched) != null ||
                    MemberFormLiveValidator.validatePersonalNameLive(MemberFormLiveValidator.FIELD_LAST_NAME, l, "Last Name", true, lastTouched) != null ||
                    MemberFormLiveValidator.validatePersonalNameLive(MemberFormLiveValidator.FIELD_SUFFIX, s, "Suffix", false, suffixTouched) != null
                )
            val hasEmailErr = (emailTouched || emailHadError || e.any { it.isWhitespace() }) &&
                MemberFormLiveValidator.validateEmailLive(e, emailTouched, checkDisposable = true) != null
            updateRegisterCtaVisualLock(hasNameErr || hasEmailErr)
        }
        refreshRegisterCtaCallback = { refreshRegisterCta() }

        etFullName.doOnTextChanged { _, _, _, _ -> etFullName.error = null }
        etFirstName?.doOnTextChanged { _, _, _, _ ->
            etFirstName.error = null
            if (!isProgrammaticNameChange) {
                validateNamesLive()
                refreshRegisterCta()
            }
        }
        etMiddleName?.doOnTextChanged { _, _, _, _ ->
            etMiddleName.error = null
            if (!isProgrammaticNameChange) {
                validateNamesLive()
                refreshRegisterCta()
            }
        }
        etLastName?.doOnTextChanged { _, _, _, _ ->
            etLastName.error = null
            if (!isProgrammaticNameChange) {
                validateNamesLive()
                refreshRegisterCta()
            }
        }
        etSuffix?.doOnTextChanged { _, _, _, _ ->
            etSuffix.error = null
            if (!isProgrammaticNameChange) {
                validateNamesLive()
                refreshRegisterCta()
            }
        }
        etFirstName?.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) { firstTouched = true; validateNamesLive(); refreshRegisterCta() }
        }
        etMiddleName?.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) { middleTouched = true; validateNamesLive(); refreshRegisterCta() }
        }
        etLastName?.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) { lastTouched = true; validateNamesLive(); refreshRegisterCta() }
        }
        etSuffix?.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) { suffixTouched = true; validateNamesLive(); refreshRegisterCta() }
        }

        etEmail.doOnTextChanged { _, _, _, _ ->
            etEmail.error = null
            validateEmailLiveField()
            refreshRegisterCta()
        }
        etPassword.doOnTextChanged { _, _, _, _ -> etPassword.error = null }
        etConfirmPassword.doOnTextChanged { _, _, _, _ -> etConfirmPassword.error = null }

        // Quick-fill Domain Chips
        val chipGmail = findViewById<TextView?>(R.id.chipGmail)
        val chipYahoo = findViewById<TextView?>(R.id.chipYahoo)
        val chipOutlook = findViewById<TextView?>(R.id.chipOutlook)
        val chipIcloud = findViewById<TextView?>(R.id.chipIcloud)

        val attachDomainToEmail: (String) -> Unit = { domainSuffix ->
            val currentText = etEmail.text.toString().trim()
            val username = if (currentText.contains("@")) {
                currentText.substringBefore("@")
            } else {
                currentText
            }
            if (username.isNotBlank()) {
                emailTouched = true
                etEmail.setText("$username$domainSuffix")
                etEmail.setSelection(etEmail.text.length)
            } else {
                etEmail.setText(domainSuffix)
                etEmail.setSelection(0)
            }
            etEmail.error = null
            validateEmailLiveField()
            refreshRegisterCta()
        }

        chipGmail?.setOnClickListener { attachDomainToEmail("@gmail.com") }
        chipYahoo?.setOnClickListener { attachDomainToEmail("@yahoo.com") }
        chipOutlook?.setOnClickListener { attachDomainToEmail("@outlook.com") }
        chipIcloud?.setOnClickListener { attachDomainToEmail("@icloud.com") }

        // Live validation on focus loss
        etEmail.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                emailTouched = true
                validateEmailLiveField()
                refreshRegisterCta()
            }
        }

        btnCreate.setOnClickListener {
            firstTouched = true
            middleTouched = true
            lastTouched = true
            suffixTouched = true
            emailTouched = true
            val nameGuardTarget = validateNamesLive(enforceRequired = true, forcePulse = true)
            val emailValid = validateEmailLiveField(enforceRequired = true, forcePulse = true)
            refreshRegisterCta()
            val first = etFirstName?.text?.toString()?.trim().orEmpty()
            val mid = etMiddleName?.text?.toString()?.trim().orEmpty()
            val last = etLastName?.text?.toString()?.trim().orEmpty()
            val rawSuf = etSuffix?.text?.toString()?.trim().orEmpty()
            val suf = com.example.btproject2.utils.PhilippineNameRules.normalizeSuffix(rawSuf)
            val structuredName = listOf(first, mid, last, suf).filter { it.isNotBlank() }.joinToString(" ")
            val fullName = if (structuredName.isNotBlank()) structuredName else etFullName.text.toString().trim().replace("\\s+".toRegex(), " ")

            val email = etEmail.text.toString().trim()
            val password = etPassword.text.toString()
            val confirmPassword = etConfirmPassword.text.toString()

            val validation = RegistrationValidator.validateForm(
                fullName = fullName,
                email = email,
                password = password,
                confirmPassword = confirmPassword
            )

            // Also validate individual visible fields accurately so errors never target a GONE legacy view
            val firstErr = com.example.btproject2.utils.PhilippineNameRules.validateNameField(first, "First name", required = true)
            val midErr = com.example.btproject2.utils.PhilippineNameRules.validateNameField(mid, "Middle name", required = false)
            val lastErr = com.example.btproject2.utils.PhilippineNameRules.validateNameField(last, "Last name", required = true)
            val sufErr = if (rawSuf.isNotBlank() && suf.equals(rawSuf, ignoreCase = true)) {
                com.example.btproject2.utils.PhilippineNameRules.validateNameField(suf, "Suffix", required = false)
            } else null

            if (!validation.isValid || (etFirstName != null && (firstErr != null || midErr != null || lastErr != null || sufErr != null))) {
                var firstErrorField: EditText? = null

                if (validation.confirmPasswordResult is RegistrationValidator.FieldResult.Invalid) {
                    etConfirmPassword.error = validation.confirmPasswordResult.errorMessage
                    firstErrorField = etConfirmPassword
                }
                if (validation.passwordResult is RegistrationValidator.FieldResult.Invalid) {
                    etPassword.error = validation.passwordResult.errorMessage
                    firstErrorField = etPassword
                }
                if (validation.emailResult is RegistrationValidator.FieldResult.Invalid) {
                    if (guardEmail == null) {
                        etEmail.error = validation.emailResult.errorMessage
                    }
                    firstErrorField = etEmail
                }
                if (nameGuardTarget != null) {
                    firstErrorField = nameGuardTarget
                } else if (etFirstName != null && firstErr != null) {
                    etFirstName.error = firstErr
                    firstErrorField = etFirstName
                } else if (etLastName != null && lastErr != null) {
                    etLastName.error = lastErr
                    firstErrorField = etLastName
                } else if (etMiddleName != null && midErr != null) {
                    etMiddleName.error = midErr
                    firstErrorField = etMiddleName
                } else if (etSuffix != null && sufErr != null) {
                    etSuffix.error = sufErr
                    firstErrorField = etSuffix
                } else if (validation.fullNameResult is RegistrationValidator.FieldResult.Invalid) {
                    val visibleTarget = etLastName?.takeIf { last.count { ch -> ch.isLetter() } < 2 }
                        ?: etFirstName
                        ?: etFullName
                    visibleTarget.error = validation.fullNameResult.errorMessage
                    firstErrorField = visibleTarget
                }

                if (!emailValid) {
                    firstErrorField = etEmail
                }

                firstErrorField?.requestFocus()
                return@setOnClickListener
            }

            if (!emailValid || nameGuardTarget != null) {
                (nameGuardTarget ?: etEmail).requestFocus()
                return@setOnClickListener
            }

            if (!isTosAccepted) {
                openTermsBottomSheet()
                return@setOnClickListener
            }

            // Disable button and show progress indicator to prevent duplicate submission
            btnCreate.isEnabled = false
            btnCreate.text = "Creating Account..."

            authHelper.register(email, password,
                onSuccess = { user ->
                    // 1. Update Firebase Auth display name
                    authHelper.updateDisplayName(fullName, onSuccess = {}, onFailure = {})

                    // 2. Dispatch zero-cost email verification link
                    authHelper.sendEmailVerification(onSuccess = {}, onFailure = {})

                    // 3. Clear existing tree preferences & runtime cache
                    HomeActivity.resetThemeSessionFlags()
                    TreePreferences.clear(this)
                    FirestoreHelper.clearCache()
                    CentralTreeSynchronizer.getInstance().stopRealtimeListener()
                    CentralTreeSynchronizer.getInstance().resetForTesting()

                    // 4. Save UserProfile to Firestore as single source of truth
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
                    firestoreHelper.saveUserProfile(profile,
                        onSuccess = {
                            runOnUiThread {
                                if (isFinishing || isDestroyed) return@runOnUiThread
                                btnCreate.isEnabled = true
                                btnCreate.text = "Create Account"
                                val intent = Intent(this, VerifyEmailActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                    putExtra("EXTRA_INITIAL_COOLDOWN", true)
                                }
                                startActivity(intent)
                                finish()
                            }
                        },
                        onFailure = {
                            runOnUiThread {
                                if (isFinishing || isDestroyed) return@runOnUiThread
                                btnCreate.isEnabled = true
                                btnCreate.text = "Create Account"
                                // Still proceed to verification since auth account was created
                                val intent = Intent(this, VerifyEmailActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                    putExtra("EXTRA_INITIAL_COOLDOWN", true)
                                }
                                startActivity(intent)
                                finish()
                            }
                        }
                    )
                },
                onFailure = { error ->
                    btnCreate.isEnabled = true
                    btnCreate.text = "Create Account"
                    showMessage("Registration Failed", error.message ?: "Unknown error occurred.")
                }
            )
        }

        tvGoToLogin.setOnClickListener {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
        }
    }

    private fun setupPasswordToggle(editText: EditText, toggleButton: ImageView) {
        var isVisible = false
        toggleButton.setOnClickListener {
            isVisible = !isVisible
            if (isVisible) {
                editText.transformationMethod = HideReturnsTransformationMethod.getInstance()
                toggleButton.setImageResource(R.drawable.ic_visibility)
                toggleButton.contentDescription = "Hide password"
            } else {
                editText.transformationMethod = PasswordTransformationMethod.getInstance()
                toggleButton.setImageResource(R.drawable.ic_visibility_off)
                toggleButton.contentDescription = "Show password"
            }
            editText.setSelection(editText.text.length)
        }
    }

    private fun showMessage(title: String, message: String, onDismiss: (() -> Unit)? = null) {
        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK") { dialog, _ ->
                dialog.dismiss()
                onDismiss?.invoke()
            }
            .show()
    }
}