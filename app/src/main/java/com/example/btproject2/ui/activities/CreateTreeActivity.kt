package com.example.btproject2.ui.activities

import android.animation.ObjectAnimator
import android.app.DatePickerDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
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
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.Person
import com.example.btproject2.models.UserProfile
import com.example.btproject2.sync.CentralTreeSynchronizer
import com.example.btproject2.ui.views.LiveFieldGuardView
import com.example.btproject2.ui.views.WelcomeSproutView
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.LiveGuardMotionHelper
import com.example.btproject2.utils.OnboardingIdentityHelper
import com.example.btproject2.utils.OnboardingPreferences
import com.example.btproject2.utils.PhilippineNameRules
import com.example.btproject2.utils.TreePreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class CreateTreeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_RETURN_TO_HOME = "EXTRA_RETURN_TO_HOME"
    }

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()

    private lateinit var scrollCreateTree: ScrollView
    private lateinit var tvStepBadge: TextView
    private lateinit var viewProgressSeg2Fill: View

    private lateinit var layoutStep1Profile: LinearLayout
    private lateinit var layoutStep2TreeName: LinearLayout

    private lateinit var tvPrefillBanner: TextView
    private lateinit var etCreatorFirstName: EditText
    private lateinit var etCreatorLastName: EditText
    private lateinit var etCreatorMiddleName: EditText
    private lateinit var etCreatorSuffix: EditText
    private lateinit var guardCreatorFirstName: LiveFieldGuardView
    private lateinit var guardCreatorLastName: LiveFieldGuardView
    private lateinit var guardCreatorMiddleName: LiveFieldGuardView
    private lateinit var guardCreatorSuffix: LiveFieldGuardView
    private lateinit var guardCreatorBirthDate: LiveFieldGuardView

    private lateinit var layoutGenderTrack: View
    private lateinit var viewGenderThumb: View
    private lateinit var btnGenderMale: TextView
    private lateinit var btnGenderFemale: TextView

    private lateinit var etBirthDate: EditText
    private lateinit var btnClearBirthDate: View
    private lateinit var btnContinueToStep2: Button

    private lateinit var cardTreePreview: View
    private lateinit var tvPreviewTreeName: TextView
    private lateinit var tvPreviewMonogram: TextView
    private lateinit var tvPreviewFullName: TextView
    private lateinit var etTreeName: EditText
    private lateinit var guardTreeName: LiveFieldGuardView
    private lateinit var layoutTreeNameChips: LinearLayout
    private lateinit var btnCreateTree: Button

    private lateinit var layoutPlantingOverlay: View
    private lateinit var plantingSproutView: WelcomeSproutView
    private lateinit var tvPlantingTitle: TextView

    private var currentStep = 1
    private var selectedGender = "Male"
    private var selectedDate = ""
    private var cachedUserProfile: UserProfile? = null

    private var isProgrammaticUpdate = false
    private var firstNameTouched = false
    private var lastNameTouched = false
    private var middleNameTouched = false
    private var suffixTouched = false
    private var treeNameTouched = false
    private var firstHadError = false
    private var lastHadError = false
    private var middleHadError = false
    private var suffixHadError = false
    private var treeHadError = false
    private var wasStep1Blocked = false
    private var wasStep2Blocked = false
    private var isSubmitting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_create_tree)

        com.example.btproject2.utils.AdaptiveLayoutHelper.applyMaxContentWidth(
            findViewById(R.id.layoutCreateTreeRoot)
        )

        bindViews()
        setupGenderToggle()
        setupListeners()
        loadInitialUserProfile()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isSubmitting) return
                if (currentStep == 2) {
                    transitionToStep(1, forward = false)
                } else {
                    finish()
                }
            }
        })

        com.example.btproject2.utils.KinTraceSpotlightManager.showTutorialIfNotSeen(
            this,
            com.example.btproject2.utils.KinTraceSpotlightManager.TutorialFeatureKey.CREATE_TREE
        )
    }

    private fun bindViews() {
        scrollCreateTree = findViewById(R.id.scrollCreateTree)
        tvStepBadge = findViewById(R.id.tvStepBadge)
        viewProgressSeg2Fill = findViewById(R.id.viewProgressSeg2Fill)

        layoutStep1Profile = findViewById(R.id.layoutStep1Profile)
        layoutStep2TreeName = findViewById(R.id.layoutStep2TreeName)

        tvPrefillBanner = findViewById(R.id.tvPrefillBanner)
        etCreatorFirstName = findViewById(R.id.etCreatorFirstName)
        etCreatorLastName = findViewById(R.id.etCreatorLastName)
        etCreatorMiddleName = findViewById(R.id.etCreatorMiddleName)
        etCreatorSuffix = findViewById(R.id.etCreatorSuffix)
        guardCreatorFirstName = findViewById(R.id.guardCreatorFirstName)
        guardCreatorLastName = findViewById(R.id.guardCreatorLastName)
        guardCreatorMiddleName = findViewById(R.id.guardCreatorMiddleName)
        guardCreatorSuffix = findViewById(R.id.guardCreatorSuffix)
        guardCreatorBirthDate = findViewById(R.id.guardCreatorBirthDate)

        layoutGenderTrack = findViewById(R.id.layoutGenderTrack)
        viewGenderThumb = findViewById(R.id.viewGenderThumb)
        btnGenderMale = findViewById(R.id.btnGenderMale)
        btnGenderFemale = findViewById(R.id.btnGenderFemale)

        etBirthDate = findViewById(R.id.etBirthDate)
        btnClearBirthDate = findViewById(R.id.btnClearBirthDate)
        btnContinueToStep2 = findViewById(R.id.btnContinueToStep2)

        cardTreePreview = findViewById(R.id.cardTreePreview)
        tvPreviewTreeName = findViewById(R.id.tvPreviewTreeName)
        tvPreviewMonogram = findViewById(R.id.tvPreviewMonogram)
        tvPreviewFullName = findViewById(R.id.tvPreviewFullName)
        etTreeName = findViewById(R.id.etTreeName)
        guardTreeName = findViewById(R.id.guardTreeName)
        layoutTreeNameChips = findViewById(R.id.layoutTreeNameChips)
        btnCreateTree = findViewById(R.id.btnCreateTree)

        layoutPlantingOverlay = findViewById(R.id.layoutPlantingOverlay)
        plantingSproutView = findViewById(R.id.plantingSproutView)
        tvPlantingTitle = findViewById(R.id.tvPlantingTitle)

        com.example.btproject2.utils.AdaptiveLayoutHelper.applySerifHeading(
            tvPreviewTreeName,
            tvPreviewMonogram
        )
    }

    private fun setupGenderToggle() {
        layoutGenderTrack.post {
            alignGenderThumb(animated = false)
        }
        btnGenderMale.setOnClickListener {
            if (selectedGender != "Male") {
                selectedGender = "Male"
                alignGenderThumb(animated = true)
            }
        }
        btnGenderFemale.setOnClickListener {
            if (selectedGender != "Female") {
                selectedGender = "Female"
                alignGenderThumb(animated = true)
            }
        }
    }

    private fun alignGenderThumb(animated: Boolean) {
        val innerW = (layoutGenderTrack.width - layoutGenderTrack.paddingStart - layoutGenderTrack.paddingEnd)
            .coerceAtLeast(0)
        val halfW = innerW / 2
        if (halfW > 0) {
            val lp = viewGenderThumb.layoutParams
            if (lp.width != halfW) {
                lp.width = halfW
                viewGenderThumb.layoutParams = lp
            }
            val targetX = if (selectedGender == "Male") 0f else halfW.toFloat()
            if (animated) {
                viewGenderThumb.animate()
                    .translationX(targetX)
                    .setDuration(260L)
                    .setInterpolator(OvershootInterpolator(1.2f))
                    .start()
            } else {
                viewGenderThumb.translationX = targetX
            }
        }
        val activeFg = ContextCompat.getColor(this, R.color.pillar_accent_fg)
        val inactiveFg = ContextCompat.getColor(this, R.color.pillar_ink_2)
        btnGenderMale.setTextColor(if (selectedGender == "Male") activeFg else inactiveFg)
        btnGenderFemale.setTextColor(if (selectedGender == "Female") activeFg else inactiveFg)
    }

    private fun setupListeners() {
        findViewById<View>(R.id.btnBack).setOnClickListener {
            if (isSubmitting) return@setOnClickListener
            if (currentStep == 2) {
                transitionToStep(1, forward = false)
            } else {
                finish()
            }
        }

        findViewById<View?>(R.id.btnQuickAssistCreateTree)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.newInstance(
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.CREATE_TREE
            ).show(supportFragmentManager, "QuickAssistCreateTree")
        }

        etCreatorFirstName.doOnTextChanged { _, _, _, _ ->
            if (!isProgrammaticUpdate) validateStep1Live(enforceRequired = false, forcePulse = false)
        }
        etCreatorFirstName.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                firstNameTouched = true
                validateStep1Live(enforceRequired = false, forcePulse = false)
            }
        }

        etCreatorLastName.doOnTextChanged { _, _, _, _ ->
            if (!isProgrammaticUpdate) {
                if (!treeNameTouched) {
                    applyAutoSuggestedTreeName(pulsePreview = false)
                }
                validateStep1Live(enforceRequired = false, forcePulse = false)
            }
        }
        etCreatorLastName.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                lastNameTouched = true
                validateStep1Live(enforceRequired = false, forcePulse = false)
            }
        }

        etCreatorMiddleName.doOnTextChanged { _, _, _, _ ->
            if (!isProgrammaticUpdate) validateStep1Live(enforceRequired = false, forcePulse = false)
        }
        etCreatorMiddleName.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                middleNameTouched = true
                validateStep1Live(enforceRequired = false, forcePulse = false)
            }
        }

        etCreatorSuffix.doOnTextChanged { _, _, _, _ ->
            if (!isProgrammaticUpdate) validateStep1Live(enforceRequired = false, forcePulse = false)
        }
        etCreatorSuffix.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                suffixTouched = true
                validateStep1Live(enforceRequired = false, forcePulse = false)
            }
        }

        val openBirthPicker = View.OnClickListener {
            val cal = Calendar.getInstance()
            if (selectedDate.matches(Regex("^\\d{4}-\\d{2}-\\d{2}$"))) {
                runCatching {
                    val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(selectedDate)
                    if (parsed != null) cal.time = parsed
                }
            }
            DatePickerDialog(
                this,
                { _, y, m, d ->
                    val c = Calendar.getInstance().also { it.set(y, m, d) }
                    selectedDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.time)
                    etBirthDate.setText(SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(c.time))
                    btnClearBirthDate.visibility = View.VISIBLE
                    guardCreatorBirthDate.clearQuietly(etBirthDate)
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            ).also {
                it.datePicker.maxDate = System.currentTimeMillis()
            }.show()
        }
        etBirthDate.setOnClickListener(openBirthPicker)
        findViewById<View?>(R.id.btnOpenBirthDatePicker)?.setOnClickListener(openBirthPicker)

        btnClearBirthDate.setOnClickListener {
            selectedDate = ""
            etBirthDate.setText("")
            btnClearBirthDate.visibility = View.GONE
            guardCreatorBirthDate.clearQuietly(etBirthDate)
        }

        btnContinueToStep2.setOnClickListener {
            firstNameTouched = true
            lastNameTouched = true
            middleNameTouched = true
            suffixTouched = true
            if (!validateStep1Live(enforceRequired = true, forcePulse = true)) {
                when {
                    MemberFormLiveValidator.validatePersonalNameLive(
                        MemberFormLiveValidator.FIELD_FIRST_NAME,
                        etCreatorFirstName.text.toString(),
                        "First Name",
                        required = true,
                        enforceRequired = true
                    ) != null -> etCreatorFirstName.requestFocus()
                    MemberFormLiveValidator.validatePersonalNameLive(
                        MemberFormLiveValidator.FIELD_LAST_NAME,
                        etCreatorLastName.text.toString(),
                        "Last Name",
                        required = true,
                        enforceRequired = true
                    ) != null -> etCreatorLastName.requestFocus()
                }
                return@setOnClickListener
            }
            if (!treeNameTouched) {
                applyAutoSuggestedTreeName(pulsePreview = false)
            }
            transitionToStep(2, forward = true)
        }

        etTreeName.doOnTextChanged { text, _, _, _ ->
            if (!isProgrammaticUpdate) {
                treeNameTouched = true
                updateLivePreviewCard(text?.toString().orEmpty(), pulse = true)
                validateStep2Live(enforceRequired = false, forcePulse = false)
            }
        }
        etTreeName.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                treeNameTouched = true
                validateStep2Live(enforceRequired = false, forcePulse = false)
            }
        }

        btnCreateTree.setOnClickListener {
            handleCreateTree()
        }
    }

    private fun loadInitialUserProfile() {
        val currentUser = authHelper.getCurrentUser()
        val applyFields: (UserProfile?) -> Unit = { profile ->
            cachedUserProfile = profile
            val resolved = OnboardingIdentityHelper.resolveInitialProfileFields(
                profile = profile,
                authDisplayName = currentUser?.displayName
            )
            isProgrammaticUpdate = true
            if (etCreatorFirstName.text.isNullOrBlank()) etCreatorFirstName.setText(resolved.firstName)
            if (etCreatorLastName.text.isNullOrBlank()) etCreatorLastName.setText(resolved.lastName)
            if (etCreatorMiddleName.text.isNullOrBlank()) etCreatorMiddleName.setText(resolved.middleName)
            if (etCreatorSuffix.text.isNullOrBlank()) etCreatorSuffix.setText(resolved.suffix)
            isProgrammaticUpdate = false

            tvPrefillBanner.text = if (resolved.wasPrefilled) {
                "✓  Pre-filled from your account — just check your details and pick your gender."
            } else {
                "✨  Tell us your real name so we place You cleanly on the tree."
            }
            applyAutoSuggestedTreeName(pulsePreview = false)
            validateStep1Live(enforceRequired = false, forcePulse = false)
        }

        applyFields(null)
        val userId = currentUser?.uid.orEmpty()
        if (userId.isNotEmpty()) {
            firestoreHelper.getUserProfile(
                userId = userId,
                onSuccess = { profile ->
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed && profile != null) {
                            applyFields(profile)
                        }
                    }
                },
                onFailure = {}
            )
        }
    }

    private fun transitionToStep(targetStep: Int, forward: Boolean) {
        currentStep = targetStep
        tvStepBadge.text = if (targetStep == 1) "STEP 1 OF 2" else "STEP 2 OF 2"
        scrollCreateTree.smoothScrollTo(0, 0)

        viewProgressSeg2Fill.animate()
            .scaleX(if (targetStep == 2) 1f else 0f)
            .setDuration(320L)
            .setInterpolator(DecelerateInterpolator(1.5f))
            .start()

        val density = resources.displayMetrics.density
        val slideOffset = (if (forward) 36f else -36f) * density

        if (targetStep == 2) {
            populateStep2PreviewAndChips()
            layoutStep1Profile.visibility = View.GONE
            layoutStep2TreeName.visibility = View.VISIBLE
            layoutStep2TreeName.alpha = 0f
            layoutStep2TreeName.translationX = slideOffset
            layoutStep2TreeName.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(280L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
        } else {
            layoutStep2TreeName.visibility = View.GONE
            layoutStep1Profile.visibility = View.VISIBLE
            layoutStep1Profile.alpha = 0f
            layoutStep1Profile.translationX = slideOffset
            layoutStep1Profile.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(280L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
            layoutGenderTrack.post { alignGenderThumb(animated = false) }
        }
    }

    private fun applyAutoSuggestedTreeName(pulsePreview: Boolean) {
        val last = etCreatorLastName.text.toString().trim()
        val mid = etCreatorMiddleName.text.toString().trim()
        val primary = OnboardingIdentityHelper.suggestTreeNames(last, mid).firstOrNull().orEmpty()
        if (primary.isNotEmpty() && !primary.equals("My Family Tree")) {
            isProgrammaticUpdate = true
            etTreeName.setText(primary)
            isProgrammaticUpdate = false
            updateLivePreviewCard(primary, pulse = pulsePreview)
        }
    }

    private fun populateStep2PreviewAndChips() {
        val first = etCreatorFirstName.text.toString().trim()
        val mid = etCreatorMiddleName.text.toString().trim()
        val last = etCreatorLastName.text.toString().trim()
        val suf = PhilippineNameRules.normalizeSuffix(etCreatorSuffix.text.toString())

        val previewPerson = Person(
            firstName = first,
            middleName = mid,
            lastName = last,
            suffix = suf
        )
        tvPreviewMonogram.text = previewPerson.avatarMonogram.ifBlank { "KT" }
        tvPreviewFullName.text = previewPerson.standardDisplayName.ifBlank { "Your Name" }
        updateLivePreviewCard(etTreeName.text.toString(), pulse = false)

        layoutTreeNameChips.removeAllViews()
        val suggestions = OnboardingIdentityHelper.suggestTreeNames(last, mid)
        val density = resources.displayMetrics.density
        suggestions.forEach { label ->
            val chip = TextView(this).apply {
                text = label
                textSize = 11.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(context, R.color.pillar_ink_2))
                setBackgroundResource(R.drawable.bg_pillar_chip)
                setPadding(
                    (13 * density).toInt(),
                    (7 * density).toInt(),
                    (13 * density).toInt(),
                    (7 * density).toInt()
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (8 * density).toInt()
                }
                setOnClickListener {
                    treeNameTouched = true
                    isProgrammaticUpdate = true
                    etTreeName.setText(label)
                    etTreeName.setSelection(label.length)
                    isProgrammaticUpdate = false
                    updateLivePreviewCard(label, pulse = true)
                    validateStep2Live(enforceRequired = false, forcePulse = false)
                }
            }
            layoutTreeNameChips.addView(chip)
        }
    }

    private fun updateLivePreviewCard(rawTreeName: String, pulse: Boolean) {
        val last = etCreatorLastName.text.toString().trim()
        val fallback = if (last.isNotEmpty()) "${PhilippineNameRules.toTitleCaseName(last)} Family" else "My Family Tree"
        tvPreviewTreeName.text = rawTreeName.trim().ifEmpty { fallback }
        if (pulse && currentStep == 2) {
            cardTreePreview.animate().cancel()
            cardTreePreview.animate()
                .scaleX(1.022f)
                .scaleY(1.022f)
                .setDuration(130L)
                .withEndAction {
                    cardTreePreview.animate().scaleX(1f).scaleY(1f).setDuration(160L).start()
                }
                .start()
        }
    }

    private fun validateStep1Live(enforceRequired: Boolean, forcePulse: Boolean): Boolean {
        val firstRaw = etCreatorFirstName.text.toString()
        val lastRaw = etCreatorLastName.text.toString()
        val midRaw = etCreatorMiddleName.text.toString()
        val sufRaw = etCreatorSuffix.text.toString()

        fun applyFieldGuard(
            fieldKey: String,
            raw: String,
            label: String,
            required: Boolean,
            touched: Boolean,
            hadError: Boolean,
            guard: LiveFieldGuardView,
            field: EditText,
            onAfterFix: () -> Unit = {}
        ): Pair<Boolean, Boolean> {
            val issue = MemberFormLiveValidator.validatePersonalNameLive(
                fieldKey = fieldKey,
                value = raw,
                fieldLabel = label,
                required = required,
                enforceRequired = enforceRequired || touched
            )
            return if (issue != null) {
                guard.showIssue(issue, field, forcePulse) {
                    val clean = MemberFormLiveValidator.suggestCleanName(raw)
                    if (clean != null) {
                        isProgrammaticUpdate = true
                        field.setText(clean)
                        field.setSelection(clean.length)
                        isProgrammaticUpdate = false
                        onAfterFix()
                        validateStep1Live(enforceRequired = false, forcePulse = false)
                    }
                }
                true to true
            } else if (hadError && raw.isNotBlank()) {
                guard.showVerifiedAndCollapse("$label Verified", "Looks clean and valid.", field)
                false to false
            } else {
                guard.clearQuietly(field)
                hadError to false
            }
        }

        val (nextFirstErr, hasFirstIssue) = applyFieldGuard(
            MemberFormLiveValidator.FIELD_FIRST_NAME, firstRaw, "First Name",
            required = true, touched = firstNameTouched, hadError = firstHadError,
            guard = guardCreatorFirstName, field = etCreatorFirstName
        )
        firstHadError = nextFirstErr

        val (nextLastErr, hasLastIssue) = applyFieldGuard(
            MemberFormLiveValidator.FIELD_LAST_NAME, lastRaw, "Last Name",
            required = true, touched = lastNameTouched, hadError = lastHadError,
            guard = guardCreatorLastName, field = etCreatorLastName,
            onAfterFix = { if (!treeNameTouched) applyAutoSuggestedTreeName(pulsePreview = false) }
        )
        lastHadError = nextLastErr

        val (nextMidErr, hasMidIssue) = applyFieldGuard(
            MemberFormLiveValidator.FIELD_MIDDLE_NAME, midRaw, "Middle Name",
            required = false, touched = middleNameTouched, hadError = middleHadError,
            guard = guardCreatorMiddleName, field = etCreatorMiddleName
        )
        middleHadError = nextMidErr

        val (nextSufErr, hasSufIssue) = applyFieldGuard(
            MemberFormLiveValidator.FIELD_SUFFIX, sufRaw, "Suffix",
            required = false, touched = suffixTouched, hadError = suffixHadError,
            guard = guardCreatorSuffix, field = etCreatorSuffix
        )
        suffixHadError = nextSufErr

        val shownCount = listOf(hasFirstIssue, hasLastIssue, hasMidIssue, hasSufIssue).count { it }
        val blocked = shownCount > 0
        LiveGuardMotionHelper.setPrimaryCtaBlocked(
            button = btnContinueToStep2,
            isBlocked = blocked,
            normalLabel = "Continue to Tree Name →",
            blockedLabel = if (shownCount == 1) "Fix 1 Issue Above" else "Fix $shownCount Issues Above",
            wasBlockedBefore = wasStep1Blocked
        )
        wasStep1Blocked = blocked

        val strictFirst = MemberFormLiveValidator.validatePersonalNameLive(
            MemberFormLiveValidator.FIELD_FIRST_NAME, firstRaw, "First Name", true, enforceRequired = true
        ) == null
        val strictLast = MemberFormLiveValidator.validatePersonalNameLive(
            MemberFormLiveValidator.FIELD_LAST_NAME, lastRaw, "Last Name", true, enforceRequired = true
        ) == null
        val strictMid = MemberFormLiveValidator.validatePersonalNameLive(
            MemberFormLiveValidator.FIELD_MIDDLE_NAME, midRaw, "Middle Name", false, enforceRequired = true
        ) == null
        val strictSuf = MemberFormLiveValidator.validatePersonalNameLive(
            MemberFormLiveValidator.FIELD_SUFFIX, sufRaw, "Suffix", false, enforceRequired = true
        ) == null
        return strictFirst && strictLast && strictMid && strictSuf
    }

    private fun validateStep2Live(enforceRequired: Boolean, forcePulse: Boolean): Boolean {
        val treeNameRaw = etTreeName.text.toString()
        val treeIssue = MemberFormLiveValidator.validateTreeNameLive(
            treeName = treeNameRaw,
            enforceRequired = enforceRequired || treeNameTouched
        )
        if (treeIssue != null) {
            treeHadError = true
            guardTreeName.showIssue(treeIssue, etTreeName, forcePulse) {
                val cleaned = MemberFormLiveValidator.suggestCleanName(treeNameRaw) ?: "My Family Tree"
                isProgrammaticUpdate = true
                etTreeName.setText(cleaned)
                etTreeName.setSelection(cleaned.length)
                isProgrammaticUpdate = false
                updateLivePreviewCard(cleaned, pulse = true)
                validateStep2Live(enforceRequired = false, forcePulse = false)
            }
        } else if (treeHadError && treeNameRaw.isNotBlank()) {
            treeHadError = false
            guardTreeName.showVerifiedAndCollapse("Tree Name Ready", "Looks great.", etTreeName)
        } else {
            guardTreeName.clearQuietly(etTreeName)
        }

        val blocked = treeIssue != null
        if (btnCreateTree.isEnabled) {
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                button = btnCreateTree,
                isBlocked = blocked,
                normalLabel = "🌱  Plant My Family Tree",
                blockedLabel = "Fix Tree Name Above",
                wasBlockedBefore = wasStep2Blocked
            )
            wasStep2Blocked = blocked
        }
        return MemberFormLiveValidator.validateTreeNameLive(treeNameRaw, enforceRequired = true) == null
    }

    private fun handleCreateTree() {
        treeNameTouched = true
        if (!validateStep2Live(enforceRequired = true, forcePulse = true)) {
            etTreeName.requestFocus()
            return
        }

        val first = PhilippineNameRules.toTitleCaseName(etCreatorFirstName.text.toString().trim())
        val last = PhilippineNameRules.toTitleCaseName(etCreatorLastName.text.toString().trim())
        val mid = PhilippineNameRules.toTitleCaseName(etCreatorMiddleName.text.toString().trim())
        val suf = PhilippineNameRules.normalizeSuffix(etCreatorSuffix.text.toString())
        val treeName = etTreeName.text.toString().trim()

        val tempSelf = Person(
            firstName = first,
            middleName = mid,
            lastName = last,
            suffix = suf,
            gender = selectedGender
        )
        val fullName = tempSelf.formalFullName

        val userId = authHelper.getCurrentUserId().orEmpty()
        if (userId.isEmpty()) {
            KinTraceAlert.show(this, "Please sign in to create a family tree")
            return
        }

        isSubmitting = true
        btnCreateTree.isEnabled = false
        showPlantingBloom(treeName)
        val bloomStartMs = System.currentTimeMillis()

        val inviteCode = generateInviteCode()
        val newTree = FamilyTree(
            name = treeName,
            ownerId = userId,
            ownerName = fullName,
            inviteCode = inviteCode,
            isPrivate = false,
            founderRole = "Member"
        )

        firestoreHelper.createTree(
            tree = newTree,
            onSuccess = { createdTree ->
                TreePreferences.setActiveTree(this, createdTree.id, createdTree.name, userId)
                FirestoreHelper.setCachedPersons(emptyList())

                OnboardingPreferences.setMilestoneRoots(this, true, userId)
                firestoreHelper.saveOnboardingState(
                    userId,
                    OnboardingPreferences.getOnboardingState(this, userId)
                )

                // Preserve existing profile fields while saving clean structured names + currentTreeId
                val updatedProfile = (cachedUserProfile ?: UserProfile(id = userId)).copy(
                    id = userId,
                    displayName = fullName,
                    firstName = first,
                    middleName = mid,
                    lastName = last,
                    suffix = suf,
                    email = authHelper.getCurrentUser()?.email
                        ?: cachedUserProfile?.email.orEmpty(),
                    currentTreeId = createdTree.id
                )
                firestoreHelper.saveUserProfile(updatedProfile, onSuccess = {}, onFailure = {})
                authHelper.updateDisplayName(fullName, onSuccess = {}, onFailure = {})

                val selfPerson = Person(
                    firstName = first,
                    middleName = mid,
                    lastName = last,
                    suffix = suf,
                    gender = selectedGender,
                    birthDate = selectedDate,
                    treeId = createdTree.id,
                    createdBy = userId,
                    lineageRole = "Member"
                )

                val completeBloomAndFinish: (String?) -> Unit = { savedPersonId ->
                    if (!savedPersonId.isNullOrBlank()) {
                        OnboardingPreferences.markTreeStarterGuideEligible(
                            context = this,
                            treeId = createdTree.id,
                            selfPersonId = savedPersonId,
                            userId = userId
                        )
                    }
                    CentralTreeSynchronizer.getInstance().startRealtimeListener(createdTree.id)
                    val elapsed = System.currentTimeMillis() - bloomStartMs
                    val remaining = (850L - elapsed).coerceAtLeast(0L)
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (!isFinishing && !isDestroyed) {
                            CentralTreeSynchronizer.getInstance().notifyActiveTreeSwitched(
                                createdTree.id,
                                "Create Tree"
                            )
                            val shouldReturnHome = intent.getBooleanExtra(EXTRA_RETURN_TO_HOME, true)
                            val needsFirstTimeVaultPin = cachedUserProfile?.hasVaultPin != true
                            if (needsFirstTimeVaultPin) {
                                startActivity(
                                    ClanVaultPinActivity.createIntent(
                                        context = this,
                                        mode = ClanVaultPinActivity.MODE_SETUP_FIRST_CLAN,
                                        treeName = createdTree.name,
                                        returnToHome = shouldReturnHome,
                                        returnTreeId = createdTree.id
                                    )
                                )
                            } else {
                                if (shouldReturnHome) {
                                    startActivity(
                                        Intent(this, HomeActivity::class.java).apply {
                                            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                            putExtra("TREE_ID", createdTree.id)
                                            putExtra("NEWLY_PLANTED_TREE_ID", createdTree.id)
                                        }
                                    )
                                }
                                KinTraceAlert.show(
                                    this,
                                    "${createdTree.name} planted! Grow from you on your dashboard."
                                )
                            }
                            finish()
                        }
                    }, remaining)
                }

                firestoreHelper.addPerson(
                    person = selfPerson,
                    onSuccess = { savedId ->
                        completeBloomAndFinish(savedId)
                    },
                    onFailure = {
                        completeBloomAndFinish(null)
                    }
                )
            },
            onFailure = { error ->
                isSubmitting = false
                btnCreateTree.isEnabled = true
                layoutPlantingOverlay.visibility = View.GONE
                validateStep2Live(enforceRequired = false, forcePulse = false)
                com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                    .setTitle("Could Not Create Tree")
                    .setMessage(error.message ?: "Failed to create family tree.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        )
    }

    private fun showPlantingBloom(treeName: String) {
        tvPlantingTitle.text = "Planting $treeName…"
        layoutPlantingOverlay.alpha = 0f
        layoutPlantingOverlay.visibility = View.VISIBLE
        layoutPlantingOverlay.animate().alpha(1f).setDuration(220L).start()
        plantingSproutView.refreshThemeColors()
        plantingSproutView.replayEntrance()
    }

    private fun generateInviteCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { chars.random() }.joinToString("")
    }
}
