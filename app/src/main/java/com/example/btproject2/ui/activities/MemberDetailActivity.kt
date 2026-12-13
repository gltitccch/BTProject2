package com.example.btproject2.ui.activities

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.*
import com.example.btproject2.utils.KinTraceAlert
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.btproject2.R
import com.example.btproject2.engine.ChildLinkingEligibilityEngine
import com.example.btproject2.engine.ConsistencyValidator
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.LinealConsanguinityCalculator
import com.example.btproject2.engine.MemberFormLiveValidator
import com.example.btproject2.engine.MemberLinkingEligibilityEngine
import com.example.btproject2.engine.MemberLinkingEligibilityEngine.LinkRole
import com.example.btproject2.engine.TimelineGenerator
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.utils.NotificationHelper
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.example.btproject2.utils.ThemePreferences
import com.example.btproject2.service.FamilyRelationshipService
import com.example.btproject2.service.FamilyRelationshipService.ParentRole
import com.example.btproject2.service.FamilyRelationshipService.ProposedRelationshipType
import com.example.btproject2.sync.MemberDetailSyncCoordinator
import com.example.btproject2.ui.dialogs.ActionRestrictedDialog
import com.example.btproject2.ui.dialogs.ChildPickerBottomSheet
import com.example.btproject2.ui.dialogs.HeritagePassBottomSheetDialog
import com.example.btproject2.ui.dialogs.MemberPickerBottomSheet
import com.example.btproject2.ui.views.LiveFieldGuardView
import com.example.btproject2.models.VoiceCapsule
import com.example.btproject2.utils.AudioTimeCapsuleEngine
import com.example.btproject2.utils.KinTraceModalDialog
import com.example.btproject2.utils.LiveGuardMotionHelper
import com.example.btproject2.utils.MemberFormUiHelper
import java.util.UUID
import java.util.Calendar
import java.util.Locale

class MemberDetailActivity : AppCompatActivity() {

    private val authHelper      = AuthHelper()
    private val firestoreHelper = FirestoreHelper()
    private val validator       = ConsistencyValidator()
    private val timelineGen     = TimelineGenerator()
    private val familyService   = FamilyRelationshipService()
    private var treeId          = ""
    private var currentTreeName = "Family Tree"
    private var currentTree: com.example.btproject2.models.FamilyTree? = null

    private var isOwner: Boolean = false
    private var isViewer: Boolean = true
    private var effectiveRole: com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole =
        com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
    private var treePrivacy = PrivacySettings()

    private var currentPerson: Person? = null
    private var allMembers: List<Person> = emptyList()
    private var personId: String = ""
    private val linealCalculator = LinealConsanguinityCalculator()

    private val editMemberLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            setResult(RESULT_OK)
            loadAllAndDisplay()
        }
    }

    private val addChildLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            setResult(RESULT_OK)
            loadAllAndDisplay()
        }
    }

    private val requestAudioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            currentPerson?.let { showRecordVoiceCapsuleDialog(it) }
        } else {
            KinTraceAlert.warning(this, "Permission Required", "Microphone access is required to record oral history.")
        }
    }

    private val repairedSpousePairKeys = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private val photoCropperLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val isRemoved = result.data?.getBooleanExtra(PhotoCropperActivity.RESULT_PHOTO_REMOVED, false) == true
            val returnedUri = result.data?.getStringExtra(PhotoCropperActivity.RESULT_PHOTO_URI).orEmpty()
            val returnedBase64 = result.data?.getStringExtra(PhotoCropperActivity.RESULT_PHOTO_BASE64).orEmpty()
            val personSnapshot = currentPerson ?: return@registerForActivityResult
            val personIdSnapshot = personSnapshot.id
            val pName = "${personSnapshot.firstName} ${personSnapshot.lastName}".trim()

            if (isRemoved) {
                firestoreHelper.updatePersonPhoto(
                    personIdSnapshot,
                    "",
                    "",
                    onSuccess = {
                        val currentUserId = authHelper.getCurrentUserId().orEmpty()
                        val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                        val updatedPerson = personSnapshot.copy(photoBase64 = "", photoUri = "")
                        currentPerson = updatedPerson
                        com.example.btproject2.sync.CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                            updatedPerson = updatedPerson,
                            previousPerson = personSnapshot,
                            sourceScreen = "MemberDetailActivity"
                        )
                        firestoreHelper.logActivity(
                            treeId = treeId,
                            userId = currentUserId,
                            userName = currentUserName,
                            type = "PHOTO",
                            description = "Removed profile photo for $pName",
                            targetId = personIdSnapshot,
                            targetName = pName
                        )
                        KinTraceAlert.show(this, "Profile photo removed")
                        setResult(RESULT_OK)
                        loadAllAndDisplay()
                    },
                    onFailure = {
                        KinTraceAlert.show(this, "Failed to remove photo: ${it.message}")
                    }
                )
            } else if (returnedBase64.isNotBlank() || returnedUri.isNotBlank()) {
                firestoreHelper.updatePersonPhoto(
                    personIdSnapshot,
                    returnedBase64,
                    returnedUri,
                    onSuccess = {
                        val currentUserId = authHelper.getCurrentUserId().orEmpty()
                        val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                        val updatedPerson = personSnapshot.copy(photoBase64 = returnedBase64, photoUri = returnedUri)
                        currentPerson = updatedPerson
                        com.example.btproject2.sync.CentralTreeSynchronizer.getInstance().notifyProfileEdited(
                            updatedPerson = updatedPerson,
                            previousPerson = personSnapshot,
                            sourceScreen = "MemberDetailActivity"
                        )
                        firestoreHelper.logActivity(
                            treeId = treeId,
                            userId = currentUserId,
                            userName = currentUserName,
                            type = "PHOTO",
                            description = "Updated profile photo for $pName",
                            targetId = personIdSnapshot,
                            targetName = pName
                        )
                        KinTraceAlert.show(this, "Profile photo updated")
                        setResult(RESULT_OK)
                        loadAllAndDisplay()
                    },
                    onFailure = {
                        KinTraceAlert.show(this, "Failed to update photo: ${it.message}")
                    }
                )
            }
        }
    }

    private val detailPhotoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val personSnapshot = currentPerson
        if (uri != null && personSnapshot != null) {
            val appCtx = applicationContext
            val personIdSnapshot = personSnapshot.id
            val pName = "${personSnapshot.firstName} ${personSnapshot.lastName}".trim()
            Thread {
                val result = com.example.btproject2.utils.DocumentHelper.saveImageToInternal(appCtx, uri, personIdSnapshot)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (result != null) {
                        val (filePath, base64) = result
                        firestoreHelper.updatePersonPhoto(
                            personIdSnapshot,
                            base64,
                            filePath,
                            onSuccess = {
                                val currentUserId = authHelper.getCurrentUserId().orEmpty()
                                val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                                firestoreHelper.logActivity(
                                    treeId = treeId,
                                    userId = currentUserId,
                                    userName = currentUserName,
                                    type = "PHOTO",
                                    description = "Updated profile photo for $pName",
                                    targetId = personIdSnapshot,
                                    targetName = pName
                                )
                                KinTraceAlert.show(this, "Profile photo updated")
                                setResult(RESULT_OK)
                                loadAllAndDisplay()
                            },
                            onFailure = {
                                KinTraceAlert.show(this, "Failed to update photo: ${it.message}")
                            }
                        )
                    } else {
                        KinTraceAlert.show(this, "Could not process selected photo.")
                    }
                }
            }.start()
        }
    }

    private val detailDocPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val personSnapshot = currentPerson
        if (uri != null && personSnapshot != null) {
            val appCtx = applicationContext
            val personIdSnapshot = personSnapshot.id
            val pName = "${personSnapshot.firstName} ${personSnapshot.lastName}".trim()
            Thread {
                val doc = com.example.btproject2.utils.DocumentHelper.saveDocumentToInternal(appCtx, uri, personIdSnapshot)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (doc != null) {
                        firestoreHelper.attachDocument(
                            personIdSnapshot,
                            doc,
                            onSuccess = {
                                val currentUserId = authHelper.getCurrentUserId().orEmpty()
                                val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                                firestoreHelper.logActivity(
                                    treeId = treeId,
                                    userId = currentUserId,
                                    userName = currentUserName,
                                    type = "DOCUMENT",
                                    description = "Attached document '${doc.name}' to $pName",
                                    targetId = personIdSnapshot,
                                    targetName = pName
                                )
                                KinTraceAlert.show(this, "Document attached successfully")
                                setResult(RESULT_OK)
                                loadAllAndDisplay()
                            },
                            onFailure = {
                                KinTraceAlert.show(this, "Failed to attach document: ${it.message}")
                            }
                        )
                    } else {
                        KinTraceAlert.show(this, "Could not attach selected document.")
                    }
                }
            }.start()
        }
    }

    private lateinit var btnAddChildDirect: TextView
    private lateinit var btnLinkChildExisting: TextView
    private lateinit var containerDegree1: LinearLayout
    private lateinit var containerDegree2: LinearLayout
    private lateinit var containerDegree3: LinearLayout
    private lateinit var containerDegree4: LinearLayout

    private lateinit var ivDetailPhoto: ImageView
    private lateinit var btnDetailChangePhoto: TextView
    private lateinit var tvAvatar: TextView
    private lateinit var tvFullName: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var tvAgeBadge: TextView
    private lateinit var tvLivingBadge: TextView
    private lateinit var tvDetailVerificationBadge: TextView
    private lateinit var layoutDetailDocsContainer: LinearLayout
    private lateinit var tvDetailNoDocs: TextView
    private lateinit var btnDetailAttachDoc: TextView
    private lateinit var btnDetailVerifyBirthCert: TextView
    private var cardPsaSealCelebration: View? = null
    private var viewPsaSealStamp: com.example.btproject2.ui.views.PsaVerificationSealView? = null
    private var layoutPsaSealCopy: View? = null
    private var tvPsaSealSummary: TextView? = null
    private var shouldAnimateSealNextRender: Boolean = false
    private val psaScanner by lazy { com.example.btproject2.ui.dialogs.PsaBirthCertScannerController(this) }
    private lateinit var layoutDetailVoiceContainer: LinearLayout
    private lateinit var tvDetailNoVoice: TextView
    private lateinit var tvDetailVoiceCountBadge: TextView
    private lateinit var btnDetailRecordVoice: TextView
    private lateinit var tvDetailBirthDate: TextView
    private lateinit var tvDetailBirthPlace: TextView
    private lateinit var tvDetailDeathDate: TextView
    private lateinit var tvDetailDeathPlace: TextView
    private lateinit var rowDetailDeathDate: LinearLayout
    private lateinit var rowDetailDeathPlace: LinearLayout
    private lateinit var divDetailDeathDate: View
    private lateinit var divDetailDeathPlace: View
    private lateinit var tvFatherName: TextView
    private lateinit var tvMotherName: TextView
    private lateinit var rowFather: LinearLayout
    private lateinit var rowMother: LinearLayout
    private lateinit var tvSpouseName: TextView
    private lateinit var tvChildrenNames: TextView
    private lateinit var tvMarriageDate: TextView
    private lateinit var tvBiography: TextView
    private lateinit var etBiography: EditText
    private lateinit var btnEdit: Button
    private lateinit var btnAutoGenerate: Button
    private lateinit var btnSaveBio: Button
    private lateinit var btnCancelBio: Button
    private lateinit var layoutTimeline: LinearLayout
    private lateinit var layoutTaggedMomentsStrip: LinearLayout
    private lateinit var scrollTaggedMoments: HorizontalScrollView
    private lateinit var tvNoTaggedMoments: TextView
    private val taggedMomentsExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private lateinit var layoutBioView: LinearLayout
    private lateinit var layoutBioEdit: LinearLayout
    private lateinit var rowSpouse: LinearLayout
    private var rowCoParent: View? = null
    private var tvCoParentLabel: TextView? = null
    private var tvCoParentName: TextView? = null
    private var dividerCoParent: View? = null
    private lateinit var rowChildren: LinearLayout
    private lateinit var rowMarriageDate: LinearLayout
    private lateinit var tvStepParentsName: TextView
    private lateinit var rowStepParents: View
    private lateinit var dividerStepParents: View
    private var tvMaidenNameBadge: TextView? = null
    private var cardMarriageHistory: View? = null
    private var layoutMarriageHistoryContainer: LinearLayout? = null
    private var rowStepChildren: View? = null
    private var tvStepChildrenNames: TextView? = null
    private var dividerStepChildren: View? = null
    private lateinit var tvSiblingsNames: TextView
    private lateinit var rowSiblings: View
    private lateinit var btnDeleteMember: Button
    private lateinit var btnTopDeleteMember: TextView
    private lateinit var btnTopEditMember: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_member_detail)

        personId = intent.getStringExtra("personId") ?: return
        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)

        ivDetailPhoto       = findViewById(R.id.ivDetailPhoto)
        btnDetailChangePhoto= findViewById(R.id.btnDetailChangePhoto)
        tvAvatar            = findViewById(R.id.tvAvatar)
        tvFullName          = findViewById(R.id.tvFullName)
        tvSubtitle          = findViewById(R.id.tvSubtitle)
        tvAgeBadge          = findViewById(R.id.tvAgeBadge)
        tvLivingBadge       = findViewById(R.id.tvLivingBadge)
        tvDetailVerificationBadge = findViewById(R.id.tvDetailVerificationBadge)
        layoutDetailDocsContainer = findViewById(R.id.layoutDetailDocsContainer)
        tvDetailNoDocs      = findViewById(R.id.tvDetailNoDocs)
        btnDetailAttachDoc  = findViewById(R.id.btnDetailAttachDoc)
        btnDetailVerifyBirthCert = findViewById(R.id.btnDetailVerifyBirthCert)
        cardPsaSealCelebration = findViewById(R.id.cardPsaSealCelebration)
        viewPsaSealStamp = findViewById(R.id.viewPsaSealStamp)
        layoutPsaSealCopy = findViewById(R.id.layoutPsaSealCopy)
        tvPsaSealSummary = findViewById(R.id.tvPsaSealSummary)
        // Eagerly register camera/document launchers before STARTED
        psaScanner.hashCode()

        val openRelativePhotoStudio: () -> Unit = {
            val p = currentPerson
            if (p != null) {
                val intent = PhotoCropperActivity.createIntent(
                    context = this,
                    entityId = p.id,
                    title = "Frame & Crop Photo of ${p.firstName}",
                    currentPhotoBase64 = p.photoBase64.takeIf { it.isNotBlank() }
                )
                photoCropperLauncher.launch(intent)
            }
        }

        btnDetailChangePhoto.setOnClickListener { openRelativePhotoStudio() }
        ivDetailPhoto.setOnClickListener { openRelativePhotoStudio() }
        tvAvatar.setOnClickListener { openRelativePhotoStudio() }

        findViewById<View?>(R.id.btnGuidedTourMemberDetail)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.MEMBER_DETAIL
            )
        }
        btnDetailVerifyBirthCert.setOnClickListener {
            val target = currentPerson ?: return@setOnClickListener
            if (isViewer) {
                KinTraceAlert.warning(this, "Read-Only Access", "Read-only Viewers cannot run birth certificate verification.")
                return@setOnClickListener
            }
            launchPsaVerificationForProfile(target)
        }
        btnDetailAttachDoc.setOnClickListener {
            detailDocPickerLauncher.launch("*/*")
        }

        layoutDetailVoiceContainer = findViewById(R.id.layoutDetailVoiceContainer)
        tvDetailNoVoice           = findViewById(R.id.tvDetailNoVoice)
        tvDetailVoiceCountBadge   = findViewById(R.id.tvDetailVoiceCountBadge)
        btnDetailRecordVoice      = findViewById(R.id.btnDetailRecordVoice)

        btnDetailRecordVoice.setOnClickListener {
            promptRecordVoiceCapsule()
        }

        tvDetailBirthDate   = findViewById(R.id.tvDetailBirthDate)
        tvDetailBirthPlace  = findViewById(R.id.tvDetailBirthPlace)
        tvDetailDeathDate   = findViewById(R.id.tvDetailDeathDate)
        tvDetailDeathPlace  = findViewById(R.id.tvDetailDeathPlace)
        rowDetailDeathDate  = findViewById(R.id.rowDetailDeathDate)
        rowDetailDeathPlace = findViewById(R.id.rowDetailDeathPlace)
        divDetailDeathDate  = findViewById(R.id.divDetailDeathDate)
        divDetailDeathPlace = findViewById(R.id.divDetailDeathPlace)
        tvFatherName        = findViewById(R.id.tvFatherName)
        tvMotherName        = findViewById(R.id.tvMotherName)
        rowFather           = findViewById(R.id.rowFather)
        rowMother           = findViewById(R.id.rowMother)
        tvSpouseName        = findViewById(R.id.tvSpouseName)
        tvChildrenNames     = findViewById(R.id.tvChildrenNames)
        tvMarriageDate      = findViewById(R.id.tvMarriageDate)
        tvStepParentsName   = findViewById(R.id.tvStepParentsName)
        rowStepParents      = findViewById(R.id.rowStepParents)
        dividerStepParents  = findViewById(R.id.dividerStepParents)
        tvMaidenNameBadge   = findViewById(R.id.tvMaidenNameBadge)
        cardMarriageHistory = findViewById(R.id.cardMarriageHistory)
        layoutMarriageHistoryContainer = findViewById(R.id.layoutMarriageHistoryContainer)
        rowStepChildren     = findViewById(R.id.rowStepChildren)
        tvStepChildrenNames = findViewById(R.id.tvStepChildrenNames)
        dividerStepChildren = findViewById(R.id.dividerStepChildren)
        tvSiblingsNames     = findViewById(R.id.tvSiblingsNames)
        rowSiblings         = findViewById(R.id.rowSiblings)
        tvBiography         = findViewById(R.id.tvBiography)
        etBiography         = findViewById(R.id.etBiography)
        btnEdit             = findViewById(R.id.btnEdit)
        btnAutoGenerate     = findViewById(R.id.btnAutoGenerate)
        btnSaveBio          = findViewById(R.id.btnSaveBio)
        btnCancelBio        = findViewById(R.id.btnCancelBio)
        layoutTimeline      = findViewById(R.id.layoutTimeline)
        layoutTaggedMomentsStrip = findViewById(R.id.layoutTaggedMomentsStrip)
        scrollTaggedMoments = findViewById(R.id.scrollTaggedMoments)
        tvNoTaggedMoments = findViewById(R.id.tvNoTaggedMoments)
        findViewById<TextView?>(R.id.btnAddTaggedMoment)?.setOnClickListener {
            val intent = Intent(this, FamilyMomentsActivity::class.java).apply {
                if (treeId.isNotBlank()) putExtra("TREE_ID", treeId)
                putExtra("OPEN_COMPOSER", true)
                putExtra("PRETAG_PERSON_ID", personId)
            }
            startActivity(intent)
        }
        layoutBioView       = findViewById(R.id.layoutBioView)
        layoutBioEdit       = findViewById(R.id.layoutBioEdit)
        rowSpouse           = findViewById(R.id.rowSpouse)
        rowCoParent         = findViewById(R.id.rowCoParent)
        tvCoParentLabel     = findViewById(R.id.tvCoParentLabel)
        tvCoParentName      = findViewById(R.id.tvCoParentName)
        dividerCoParent     = findViewById(R.id.dividerCoParent)
        rowChildren         = findViewById(R.id.rowChildren)
        rowMarriageDate     = findViewById(R.id.rowMarriageDate)
        btnDeleteMember     = findViewById(R.id.btnDeleteMember)
        btnTopDeleteMember  = findViewById(R.id.btnTopDeleteMember)
        btnTopEditMember    = findViewById(R.id.btnTopEditMember)

        val isDark = ThemePreferences.isDarkTheme(this)
        val density = resources.displayMetrics.density
        (btnDeleteMember as? MaterialButton)?.let { mb ->
            if (isDark) {
                mb.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#2B1214"))
                mb.strokeColor = ColorStateList.valueOf(Color.parseColor("#EF4444"))
                mb.strokeWidth = (1.5f * density).toInt()
                mb.cornerRadius = (14 * density).toInt()
                mb.setTextColor(Color.parseColor("#EF4444"))
            } else {
                val dangerBg = ContextCompat.getColor(this, R.color.danger_bg)
                val dangerText = ContextCompat.getColor(this, R.color.danger)
                mb.backgroundTintList = ColorStateList.valueOf(dangerBg)
                mb.strokeColor = ColorStateList.valueOf(dangerText)
                mb.strokeWidth = (1.5f * density).toInt()
                mb.cornerRadius = (14 * density).toInt()
                mb.setTextColor(dangerText)
            }
        }

        btnAddChildDirect   = findViewById(R.id.btnAddChildDirect)
        btnLinkChildExisting= findViewById(R.id.btnLinkChildExisting)
        containerDegree1    = findViewById(R.id.containerDegree1)
        containerDegree2    = findViewById(R.id.containerDegree2)
        containerDegree3    = findViewById(R.id.containerDegree3)
        containerDegree4    = findViewById(R.id.containerDegree4)

        btnAddChildDirect.setOnClickListener {
            promptAddChildChoices(personId)
        }

        btnLinkChildExisting.setOnClickListener {
            currentPerson?.let { showChildrenPicker(it) }
        }

        // ── Navigation ────────────────────────────────────────────
        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }
        btnDeleteMember.setOnClickListener { confirmDeletePerson() }
        btnTopDeleteMember.setOnClickListener { confirmDeletePerson() }
        btnTopEditMember.setOnClickListener {
            val intent = Intent(this, EditMemberActivity::class.java).apply {
                putExtra("personId", personId)
                putExtra("treeId", treeId)
            }
            editMemberLauncher.launch(intent)
        }

        // ── Quick Action Shortcuts (Figure 11) ────────────────────
        findViewById<TextView>(R.id.btnQuickTrace)?.setOnClickListener {
            val intent = Intent(this, TraceActivity::class.java).apply {
                putExtra("preselectedPersonA", personId)
                putExtra("personAId", personId)
                putExtra("promptSelectPersonB", true)
                putExtra("TREE_ID", treeId)
                putExtra("treeId", treeId)
            }
            startActivity(intent)
        }
        findViewById<TextView>(R.id.btnQuickTreeView)?.setOnClickListener {
            val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
                putExtra("focalPedigreePersonId", personId)
                putExtra("viewMode", "PEDIGREE")
                putExtra("TREE_ID", treeId)
                putExtra("treeId", treeId)
            }
            startActivity(intent)
        }

        // ── Relationship row clicks ───────────────────────────────
        rowFather.setOnClickListener       { currentPerson?.let { showFatherPicker(it) } }
        rowMother.setOnClickListener       { currentPerson?.let { showMotherPicker(it) } }
        findViewById<View?>(R.id.rowAdoptiveFather)?.setOnClickListener {
            if (!isViewer) {
                currentPerson?.let { p ->
                    com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.openLinkAdoptiveParentForChildSheet(
                        activity = this,
                        child = p,
                        allMembers = allMembers,
                        treeId = treeId,
                        preferMotherSlot = false,
                        firestoreHelper = firestoreHelper,
                        currentTree = currentTree
                    ) { reloadAndDisplay() }
                }
            }
        }
        findViewById<View?>(R.id.rowAdoptiveMother)?.setOnClickListener {
            if (!isViewer) {
                currentPerson?.let { p ->
                    com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.openLinkAdoptiveParentForChildSheet(
                        activity = this,
                        child = p,
                        allMembers = allMembers,
                        treeId = treeId,
                        preferMotherSlot = true,
                        firestoreHelper = firestoreHelper,
                        currentTree = currentTree
                    ) { reloadAndDisplay() }
                }
            }
        }
        rowSpouse.setOnClickListener       { currentPerson?.let { showSpousePicker(it) } }
        rowChildren.setOnClickListener     { currentPerson?.let { showChildrenPicker(it) } }
        rowMarriageDate.setOnClickListener { currentPerson?.let { showMarriageDatePicker(it) } }

        // ── Biography: Edit ───────────────────────────────────────
        btnEdit.setOnClickListener {
            etBiography.setText(currentPerson?.biography ?: "")
            layoutBioView.visibility = View.GONE
            layoutBioEdit.visibility = View.VISIBLE
        }

        // ── Biography: Cancel ─────────────────────────────────────
        btnCancelBio.setOnClickListener {
            layoutBioEdit.visibility = View.GONE
            layoutBioView.visibility = View.VISIBLE
        }

        // ── Biography: Save ───────────────────────────────────────
        btnSaveBio.setOnClickListener {
            val bio = etBiography.text.toString().trim()
            firestoreHelper.saveBiography(personId, bio,
                onSuccess = {
                    currentPerson = currentPerson?.copy(biography = bio)
                    tvBiography.text = bio.ifEmpty { "No biography yet." }
                    layoutBioEdit.visibility = View.GONE
                    layoutBioView.visibility = View.VISIBLE
                    KinTraceAlert.show(this, "Biography saved")
                },
                onFailure = {
                    KinTraceAlert.show(this, "Failed to save biography")
                }
            )
        }

        // ── Biography: Auto-generate ──────────────────────────────
        btnAutoGenerate.setOnClickListener {
            val p      = currentPerson ?: return@setOnClickListener
            val spouse = allMembers.find { it.id == p.spouseId }
            val father = allMembers.find { it.id == p.fatherId }
            val mother = allMembers.find { it.id == p.motherId }
            val kids   = allMembers.filter { it.fatherId == p.id || it.motherId == p.id }

            val bio = buildString {
                val birthYear = p.birthDate.take(4)
                if (birthYear.isNotEmpty()) {
                    append("${p.firstName} ${p.lastName} was born in $birthYear. ")
                } else {
                    append("${p.firstName} ${p.lastName} is a member of this family tree. ")
                }
                val parentNames = listOfNotNull(
                    father?.let { "${it.firstName} ${it.lastName}" },
                    mother?.let { "${it.firstName} ${it.lastName}" }
                )
                if (parentNames.isNotEmpty()) {
                    append("${p.firstName} is the child of ${parentNames.joinToString(" and ")}. ")
                }
                if (spouse != null) {
                    append("${p.firstName} is married to ${spouse.firstName} ${spouse.lastName}")
                    if (p.marriageDate.isNotEmpty()) append(" (married ${p.marriageDate.take(4)})")
                    append(". ")
                }
                if (kids.isNotEmpty()) {
                    val names = kids.joinToString(", ") { it.firstName }
                    append("${p.firstName} has ${kids.size} child${if (kids.size > 1) "ren" else ""}: $names. ")
                }
                append(if (p.isLiving) "${p.firstName} is currently living." else "${p.firstName} is deceased.")
            }

            etBiography.setText(bio)
            layoutBioView.visibility = View.GONE
            layoutBioEdit.visibility = View.VISIBLE
        }

        // ── Initial data load ─────────────────────────────────────
        loadAllAndDisplay()
        loadRoleAndPrivacy()
    }

    internal val syncCoordinator by lazy {
        MemberDetailSyncCoordinator(
            personId = personId,
            treeId = treeId,
            listenerKey = "MemberDetailActivity@${personId}_${System.identityHashCode(this)}",
            currentPerson = currentPerson,
            allMembersList = allMembers,
            onPersonUpdated = { updatedPerson, updatedAllMembers, _ ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    allMembers = updatedAllMembers
                    if (updatedPerson != null) {
                        currentPerson = updatedPerson
                        displayPerson(updatedPerson)
                    }
                }
            },
            onCurrentPersonDeleted = { deletedId ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    KinTraceAlert.show(this, "This member was removed from the family tree")
                    val data = Intent().apply {
                        putExtra("deletedPersonId", deletedId)
                    }
                    setResult(RESULT_OK, data)
                    finish()
                }
            }
        )
    }

    private val accessGuard = com.example.btproject2.sync.ActiveTreeAccessGuard()

    private val momentsSyncListener = object : com.example.btproject2.sync.SyncEventListener {
        override val subscriberKey: String = "MemberDetailMoments@${System.identityHashCode(this)}"
        override val screenType: com.example.btproject2.sync.AffectedScreen =
            com.example.btproject2.sync.AffectedScreen.MEMBER_DETAIL
        override val interestedTreeId: String? get() = treeId.ifBlank { null }

        override fun onSyncEvent(event: com.example.btproject2.sync.TreeSyncEvent) {
            if (event.changeType == com.example.btproject2.sync.SyncChangeType.MOMENT_CHANGED &&
                event.treeId == treeId
            ) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        currentPerson?.let { loadTaggedMoments(it) }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        syncCoordinator.register()
        com.example.btproject2.sync.CentralTreeSynchronizer.getInstance().registerListener(momentsSyncListener)
        val effectiveTreeId = treeId.ifBlank { com.example.btproject2.utils.TreePreferences.getActiveTreeId(this) }
        accessGuard.attach(this, effectiveTreeId) { recreate() }
    }

    override fun onResume() {
        super.onResume()
        if (personId.isNotBlank()) {
            reloadAndDisplay()
        }
    }

    override fun onStop() {
        accessGuard.detach()
        super.onStop()
        AudioTimeCapsuleEngine.stopAudio()
    }

    override fun onDestroy() {
        super.onDestroy()
        syncCoordinator.unregister()
        com.example.btproject2.sync.CentralTreeSynchronizer.getInstance().unregisterListener(momentsSyncListener)
        taggedMomentsExecutor.shutdownNow()
        AudioTimeCapsuleEngine.releaseAll()
    }

    // ══════════════════════════════════════════════════════════════
    // DATA LOADING
    // ══════════════════════════════════════════════════════════════

    /**
     * Always load members of the current tree so relationship names can be resolved,
     * then find and display the current person from that list.
     */
    private fun loadAllAndDisplay() {
        val effectiveTreeId = treeId.ifBlank {
            com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)
        }
        val handleMembers: (List<Person>) -> Unit = { rawMembers ->
            val members = FirestoreHelper.sanitizeTreeRecords(rawMembers)
            val person = members.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, personId) }
            if (person != null) {
                val resolvedTreeId = person.treeId.ifBlank { effectiveTreeId }
                allMembers = if (resolvedTreeId.isNotBlank()) {
                    if (resolvedTreeId == "default_tree") {
                        members.filter { it.treeId.isBlank() || it.treeId == "default_tree" }
                    } else {
                        members.filter { it.treeId == resolvedTreeId }
                    }
                } else members
                currentPerson = person
                syncCoordinator.currentPerson = person
                syncCoordinator.allMembersList = allMembers
                displayPerson(person)
            } else {
                fetchIndividualPerson()
            }
        }

        if (effectiveTreeId.isNotBlank()) {
            firestoreHelper.getPersonsByTree(
                treeId = effectiveTreeId,
                onSuccess = handleMembers,
                onFailure = { fetchIndividualPerson() }
            )
        } else {
            fetchIndividualPerson()
        }
    }

    private fun fetchIndividualPerson() {
        firestoreHelper.getPerson(personId,
            onSuccess = { p ->
                if (p != null) {
                    currentPerson = p
                    syncCoordinator.currentPerson = p
                    val targetTreeId = p.treeId.ifBlank {
                        com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)
                    }
                    if (targetTreeId.isNotBlank()) {
                        treeId = targetTreeId
                        firestoreHelper.getPersonsByTree(
                            treeId = targetTreeId,
                            onSuccess = { treeMembers ->
                                allMembers = FirestoreHelper.sanitizeTreeRecords(treeMembers)
                                syncCoordinator.allMembersList = allMembers
                                displayPerson(p)
                            },
                            onFailure = { displayPerson(p) }
                        )
                    } else {
                        displayPerson(p)
                    }
                }
            },
            onFailure = { currentPerson?.let { displayPerson(it) } }
        )
    }

    /**
     * After any write operation, reload all members of this tree from Firestore so the UI
     * reflects the latest state for BOTH the current person AND their relatives.
     */
    private fun reloadAndDisplay() {
        val effectiveTreeId = treeId.ifBlank {
            currentPerson?.treeId.orEmpty().ifBlank {
                com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)
            }
        }
        val handleMembers: (List<Person>) -> Unit = { rawMembers ->
            val members = FirestoreHelper.sanitizeTreeRecords(rawMembers)
            val updated = members.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, personId) }
            if (updated != null) {
                val resolvedTreeId = updated.treeId.ifBlank { effectiveTreeId }
                allMembers = if (resolvedTreeId.isNotBlank()) {
                    if (resolvedTreeId == "default_tree") {
                        members.filter { it.treeId.isBlank() || it.treeId == "default_tree" }
                    } else {
                        members.filter { it.treeId == resolvedTreeId }
                    }
                } else members
                currentPerson = updated
                syncCoordinator.currentPerson = updated
                syncCoordinator.allMembersList = allMembers
                displayPerson(updated)
            }
        }

        if (effectiveTreeId.isNotBlank()) {
            firestoreHelper.getPersonsByTree(
                treeId = effectiveTreeId,
                onSuccess = handleMembers,
                onFailure = { currentPerson?.let { displayPerson(it) } }
            )
        } else {
            firestoreHelper.getPerson(personId,
                onSuccess = { p ->
                    if (p != null) {
                        currentPerson = p
                        syncCoordinator.currentPerson = p
                        displayPerson(p)
                    }
                },
                onFailure = { currentPerson?.let { displayPerson(it) } }
            )
        }
    }

    // ══════════════════════════════════════════════════════════════
    // DISPLAY — populates EVERY view on the screen
    // ══════════════════════════════════════════════════════════════

    private fun displayPerson(person: Person) {

        val shouldHideBirth = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(person, treePrivacy, effectiveRole)
        val shouldHideNotes = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideNotes(person, treePrivacy, effectiveRole)
        val shouldHideDeceased = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, effectiveRole)
        val shouldHideIdentity = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideIdentity(person, treePrivacy, effectiveRole)

        // ── Avatar initials & Profile Photo with Direction A Gender Ring ──
        com.example.btproject2.utils.GenderMedallionPalette.bindAvatarMedallion(
            context = this,
            textView = tvAvatar,
            photoView = if (shouldHideIdentity) null else ivDetailPhoto,
            person = person,
            initialsFallback = if (shouldHideIdentity) "PR" else person.avatarMonogram.ifBlank { "?" },
            sizeDp = 64,
            strokeDp = 2.6f,
            hideDeceasedStyling = shouldHideDeceased
        )

        // ── Header text ───────────────────────────────────────────
        val fullDisplayName = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayNameFor(person, treePrivacy, effectiveRole)
        tvFullName.text = fullDisplayName
        val maidenTrimmed = if (shouldHideIdentity) "" else person.maidenName.trim()
        if (maidenTrimmed.isNotBlank() && !maidenTrimmed.equals(person.lastName.trim(), ignoreCase = true)) {
            tvMaidenNameBadge?.visibility = View.VISIBLE
            tvMaidenNameBadge?.text = "Born / Maiden: $maidenTrimmed"
        } else {
            tvMaidenNameBadge?.visibility = View.GONE
        }
        val currentUser = authHelper.getCurrentUser()
        val focalPerson = allMembers.find {
            val uName = (currentUser?.displayName ?: "").lowercase()
            val fName = "${it.firstName} ${it.lastName}".lowercase()
            uName.isNotEmpty() && (fName.contains(uName) || uName.contains(it.firstName.lowercase()))
        } ?: allMembers.firstOrNull()
        val kinshipSub = com.example.btproject2.engine.KinshipTitleHelper.resolveSubtitle(person, focalPerson, allMembers)

        // Mutual spouse resolution (checks both directions)
        val resolvedSpouse = allMembers.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, person.spouseId) }
            ?: allMembers.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.spouseId, person.id) }
        val effectiveMaritalStatus = if (resolvedSpouse != null) {
            if (shouldHideDeceased && person.maritalStatus.equals("Widowed", ignoreCase = true)) {
                "Married"
            } else if (person.maritalStatus.isBlank() || person.maritalStatus.equals("Single", ignoreCase = true)) {
                "Married"
            } else {
                person.maritalStatus
            }
        } else {
            person.maritalStatus
        }

        tvSubtitle.text = if (shouldHideBirth) "$kinshipSub · ${person.gender}" else "$kinshipSub · ${person.gender} · $effectiveMaritalStatus"

        if (shouldHideDeceased) {
            tvLivingBadge.visibility = View.VISIBLE
            tvLivingBadge.text = "Protected"
            tvLivingBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.pillar_ink_3))
            tvLivingBadge.isClickable = false
            tvLivingBadge.isFocusable = false
        } else {
            tvLivingBadge.visibility = View.VISIBLE
            if (isViewer) {
                if (person.isLiving) {
                    tvLivingBadge.text = "Living"
                    tvLivingBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.mint_text))
                } else {
                    tvLivingBadge.text = "🕊️ Deceased"
                    tvLivingBadge.setTextColor(android.graphics.Color.parseColor("#94A3B8"))
                }
                tvLivingBadge.isClickable = true
                tvLivingBadge.isFocusable = true
                tvLivingBadge.setOnClickListener {
                    ActionRestrictedDialog.newInstance(
                        treeId = treeId,
                        treeName = currentTreeName,
                        actionAttempted = "Modify Vital Status"
                    ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
                }
            } else {
                if (person.isLiving) {
                    tvLivingBadge.text = "Living ✎"
                    tvLivingBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.mint_text))
                } else {
                    tvLivingBadge.text = "🕊️ Deceased ✎"
                    tvLivingBadge.setTextColor(android.graphics.Color.parseColor("#94A3B8"))
                }
                tvLivingBadge.isClickable = true
                tvLivingBadge.isFocusable = true
                tvLivingBadge.setOnClickListener {
                    showQuickVitalStatusDialog(person)
                }
            }
        }

        val tvTimelineConflictBadge = findViewById<TextView?>(R.id.tvTimelineConflictBadge)
        val prohibitedBadgeLabel = com.example.btproject2.engine.FamilyLinkValidator.resolveProhibitedBirthBadgeLabel(
            person,
            allMembers.associateBy { it.id }
        )
        val isActivelyProhibited = prohibitedBadgeLabel != null
        if (person.hasTimelineConflict || isActivelyProhibited) {
            tvTimelineConflictBadge?.visibility = View.VISIBLE
            tvTimelineConflictBadge?.text = when {
                person.hasTimelineConflict && isActivelyProhibited ->
                    "⚠ Timeline Conflict · Legally Unacceptable ($prohibitedBadgeLabel)"
                isActivelyProhibited ->
                    "⚠ Legally Unacceptable · $prohibitedBadgeLabel"
                else ->
                    "⚠️ Timeline Conflict (> 10 mos after father's death)"
            }
            if (isActivelyProhibited) {
                tvTimelineConflictBadge?.setBackgroundResource(R.drawable.bg_live_guard_badge_error)
                tvTimelineConflictBadge?.setTextColor(ContextCompat.getColor(this, R.color.audit_critical_text))
                tvTimelineConflictBadge?.isClickable = true
                tvTimelineConflictBadge?.isFocusable = true
                tvTimelineConflictBadge?.setOnClickListener {
                    val note = person.consanguineousParentageNote.ifBlank {
                        "Parents share a close family tie without any legal marriage link."
                    }
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                        .setTitle("⚠ Legally Unacceptable · $prohibitedBadgeLabel")
                        .setMessage("${person.firstName} ${person.lastName} is documented as a verified biological child from a legally unacceptable union ($note).\n\nIn the Family Tree and Bloodline Trace, this connection is drawn with double solid red lines (══) and tagged \"$prohibitedBadgeLabel\". Legal marriage between the parents remains strictly blocked under Articles 37 & 38 of the Family Code of the Philippines.")
                        .setPositiveButton("Understood", null)
                        .show()
                }
            } else {
                tvTimelineConflictBadge?.setOnClickListener(null)
                tvTimelineConflictBadge?.isClickable = false
            }
        } else {
            tvTimelineConflictBadge?.visibility = View.GONE
        }

        // ── Age badge ─────────────────────────────────────────────
        if (!shouldHideBirth) {
            val ageStr = com.example.btproject2.utils.DocumentHelper.calculateAge(person.birthDate, person.deathDate, person.isLiving)
            if (ageStr.isNotEmpty()) {
                tvAgeBadge.text = ageStr
                tvAgeBadge.visibility = View.VISIBLE
            } else {
                tvAgeBadge.visibility = View.GONE
            }
        } else {
            tvAgeBadge.visibility = View.GONE
        }

        // ── Attached Proof Documents ──────────────────────────────
        renderAttachedDocuments(person)
        renderVoiceCapsules(person)

        // ── Personal Details ──────────────────────────────────────
        if (shouldHideBirth) {
            tvDetailBirthDate.text = "Hidden"
            tvDetailBirthPlace.text = "Hidden"
        } else {
            val birthOrderSummary = com.example.btproject2.engine.BirthOrderEngine.formatProfileBirthOrderLabel(person)
            val rawBirth = person.birthDate.ifBlank { "—" }
            tvDetailBirthDate.text = if (birthOrderSummary.isNotEmpty()) "$rawBirth · $birthOrderSummary" else rawBirth
            tvDetailBirthPlace.text = person.birthPlace.ifBlank { "—" }
        }

        if (!person.isLiving && !shouldHideDeceased) {
            rowDetailDeathDate.visibility = View.VISIBLE
            divDetailDeathDate.visibility = View.VISIBLE
            tvDetailDeathDate.text = person.deathDate.ifBlank { "—" }

            if (person.deathPlace.isNotBlank()) {
                rowDetailDeathPlace.visibility = View.VISIBLE
                divDetailDeathPlace.visibility = View.VISIBLE
                tvDetailDeathPlace.text = person.deathPlace
            } else {
                rowDetailDeathPlace.visibility = View.GONE
                divDetailDeathPlace.visibility = View.GONE
            }
        } else {
            rowDetailDeathDate.visibility = View.GONE
            divDetailDeathDate.visibility = View.GONE
            rowDetailDeathPlace.visibility = View.GONE
            divDetailDeathPlace.visibility = View.GONE
        }

        // ── Biography ─────────────────────────────────────────────
        tvBiography.text = if (shouldHideNotes) {
            "Hidden by tree privacy settings."
        } else {
            person.biography.ifEmpty { "No biography yet." }
        }

        // ── Parents ───────────────────────────────────────────────
        val father = com.example.btproject2.engine.FamilyLinkValidator.findPersonInList(person.fatherId, allMembers)
        val mother = com.example.btproject2.engine.FamilyLinkValidator.findPersonInList(person.motherId, allMembers)
        val adoptFather = com.example.btproject2.engine.FamilyLinkValidator.findPersonInList(person.effectiveAdoptiveFatherId(), allMembers)
            ?.takeIf { father == null || !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, father.id) }
        val adoptMother = com.example.btproject2.engine.FamilyLinkValidator.findPersonInList(person.effectiveAdoptiveMotherId(), allMembers)
            ?.takeIf { mother == null || !com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, mother.id) }
        findViewById<View?>(R.id.rowAdoptiveFather)?.visibility = if (adoptFather != null) View.VISIBLE else View.GONE
        findViewById<View?>(R.id.dividerAdoptiveFather)?.visibility = if (adoptFather != null) View.VISIBLE else View.GONE
        findViewById<TextView?>(R.id.tvAdoptiveFatherName)?.text = adoptFather?.let { ap ->
            val nameStr = ap.standardDisplayName.ifBlank { "${ap.firstName} ${ap.lastName}".trim() }
            val desc = com.example.btproject2.engine.RelativeAdoptionRuleEngine.describeExistingAdoptiveLink(ap, person, allMembers)
            "$nameStr\n${desc.badgeLabel} · RA 11642"
        } ?: ""
        findViewById<View?>(R.id.rowAdoptiveMother)?.visibility = if (adoptMother != null) View.VISIBLE else View.GONE
        findViewById<View?>(R.id.dividerAdoptiveMother)?.visibility = if (adoptMother != null) View.VISIBLE else View.GONE
        findViewById<TextView?>(R.id.tvAdoptiveMotherName)?.text = adoptMother?.let { ap ->
            val nameStr = ap.standardDisplayName.ifBlank { "${ap.firstName} ${ap.lastName}".trim() }
            val desc = com.example.btproject2.engine.RelativeAdoptionRuleEngine.describeExistingAdoptiveLink(ap, person, allMembers)
            "$nameStr\n${desc.badgeLabel} · RA 11642"
        } ?: ""

        rowFather.visibility = View.VISIBLE
        if (father != null) {
            tvFatherName.text = father.standardDisplayName.ifBlank { "${father.firstName} ${father.lastName}" }
        } else {
            tvFatherName.text = if (isViewer) "Not recorded" else "Tap to assign"
        }

        rowMother.visibility = View.VISIBLE
        if (mother != null) {
            tvMotherName.text = mother.standardDisplayName.ifBlank { "${mother.firstName} ${mother.lastName}" }
        } else {
            tvMotherName.text = if (isViewer) "Not recorded" else "Tap to assign"
        }

        val bothBio = (person.fatherRelationshipType.isBlank() || person.fatherRelationshipType.equals("Biological", true)) &&
            (person.motherRelationshipType.isBlank() || person.motherRelationshipType.equals("Biological", true))
        if (father != null && mother != null && bothBio) {
            val coParentCheck = com.example.btproject2.engine.FamilyLinkValidator.validateCoParents(father, mother, allMembers)
            val fatherDisp = father.standardDisplayName.ifBlank { "${father.firstName} ${father.lastName}" }
            val motherDisp = mother.standardDisplayName.ifBlank { "${mother.firstName} ${mother.lastName}" }
            if (!coParentCheck.isValid && isActivelyProhibited) {
                val badge = prohibitedBadgeLabel ?: "PEDIGREE COLLAPSE"
                val crimsonColor = ContextCompat.getColor(this, R.color.audit_critical_text)
                tvFatherName.text = "$fatherDisp ($badge · Not Married)"
                tvFatherName.setTextColor(crimsonColor)
                tvMotherName.text = "$motherDisp ($badge · Not Married)"
                tvMotherName.setTextColor(crimsonColor)
            } else if (!coParentCheck.isValid) {
                val crimsonColor = ContextCompat.getColor(this, R.color.audit_critical_text)
                tvFatherName.text = "$fatherDisp ⚠ (Legally Unacceptable)"
                tvFatherName.setTextColor(crimsonColor)
                tvMotherName.text = "$motherDisp ⚠ (Legally Unacceptable)"
                tvMotherName.setTextColor(crimsonColor)
            } else {
                tvFatherName.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
                tvMotherName.setTextColor(ContextCompat.getColor(this, R.color.mint_text))
            }
        }

        // ── Spouse (Strictly Explicit Marital Spouses — Never Unmarried Co-Parents) ──
        val explicitMaritalSpouses = com.example.btproject2.engine.FamilyLinkValidator.findExplicitMaritalSpouses(person, allMembers)
        val unmarriedCoParents = com.example.btproject2.engine.FamilyLinkValidator.findUnmarriedCoParents(person, allMembers)
        val spouse = resolvedSpouse?.takeIf {
            com.example.btproject2.engine.FamilyLinkValidator.isExplicitMaritalPartner(person, it)
        } ?: explicitMaritalSpouses.firstOrNull()
        if (spouse != null) {
            tvSpouseName.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            tvSpouseName.text = if (explicitMaritalSpouses.size > 1) {
                explicitMaritalSpouses.joinToString(" · ") { sp ->
                    val isPrimary = com.example.btproject2.engine.FamilyLinkValidator.isSameId(sp.id, person.spouseId)
                    val tag = when {
                        isPrimary -> ""
                        !shouldHideDeceased && (!sp.isLiving || sp.deathDate.isNotBlank()) -> " (Late)"
                        else -> " (Former)"
                    }
                    val spDisp = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayNameFor(sp, treePrivacy, effectiveRole)
                    "$spDisp$tag"
                }
            } else {
                spouse.standardDisplayName.ifBlank { "${spouse.firstName} ${spouse.lastName}" }
            }
            // Always show marriage date row when an explicit marital spouse is set
            rowMarriageDate.visibility = View.VISIBLE
            val effectiveMarriageDate = person.marriageDate.ifEmpty { spouse.marriageDate }
            tvMarriageDate.text =
                if (effectiveMarriageDate.isNotEmpty()) effectiveMarriageDate
                else "Tap to set date"

            // Safe self-healing: ONLY reciprocate when an active spouseId link actually points to this member
            // (never resurrect an unlinked marriage or convert an unmarried co-parent into Married!).
            val isHistoricalFormer = person.formerSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, spouse.id) } ||
                spouse.formerSpouseIds.any { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it, person.id) }
            val hasActiveSpouseLink = com.example.btproject2.engine.FamilyLinkValidator.isSameId(person.spouseId, spouse.id) ||
                com.example.btproject2.engine.FamilyLinkValidator.isSameId(spouse.spouseId, person.id)
            val preservedStatuses = setOf("married", "widowed", "separated", "annulled", "divorced")
            val statusNeedsRepair = person.maritalStatus.trim().lowercase() !in preservedStatuses
            val needsReciprocalRepair = hasActiveSpouseLink && !isHistoricalFormer && (person.spouseId.isNullOrEmpty() ||
                !com.example.btproject2.engine.FamilyLinkValidator.isSameId(person.spouseId, spouse.id) ||
                statusNeedsRepair)
            if (!isViewer && needsReciprocalRepair) {
                val repairKey = "${person.id.trim().lowercase()}:${spouse.id.trim().lowercase()}"
                if (repairedSpousePairKeys.add(repairKey)) {
                    val targetStatus = when {
                        !statusNeedsRepair -> person.maritalStatus
                        (!spouse.isLiving || spouse.deathDate.isNotBlank()) && person.isLiving -> "Widowed"
                        else -> "Married"
                    }
                    firestoreHelper.updateSpouse(person.id, spouse.id, targetStatus, onSuccess = {}, onFailure = {})
                }
            }
        } else {
            tvSpouseName.text = "Not documented"
            tvSpouseName.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            rowMarriageDate.visibility = View.GONE
        }

        // ── Separate Unmarried Co-Parent Row (Shown ONLY when unmarried biological co-parent(s) exist) ──
        if (unmarriedCoParents.isNotEmpty()) {
            rowCoParent?.visibility = View.VISIBLE
            dividerCoParent?.visibility = View.VISIBLE
            tvCoParentLabel?.text = if (unmarriedCoParents.size > 1) "Co-Parents" else "Co-Parent"
            tvCoParentName?.text = unmarriedCoParents.joinToString(" · ") { cp ->
                val cpDisp = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayNameFor(cp, treePrivacy, effectiveRole)
                "$cpDisp (Unmarried)"
            }
            rowCoParent?.setOnClickListener {
                if (unmarriedCoParents.size == 1) {
                    val target = unmarriedCoParents.first()
                    startActivity(Intent(this, MemberDetailActivity::class.java).apply {
                        putExtra("personId", target.id)
                        if (treeId.isNotBlank()) putExtra("TREE_ID", treeId)
                    })
                } else {
                    val labels = unmarriedCoParents.map { cp ->
                        val cpDisp = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayNameFor(cp, treePrivacy, effectiveRole)
                        "$cpDisp (Unmarried)"
                    }.toTypedArray()
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                        .setTitle("Unmarried Co-Parents")
                        .setItems(labels) { _, which ->
                            val target = unmarriedCoParents.getOrNull(which) ?: return@setItems
                            startActivity(Intent(this, MemberDetailActivity::class.java).apply {
                                putExtra("personId", target.id)
                                if (treeId.isNotBlank()) putExtra("TREE_ID", treeId)
                            })
                        }
                        .setNegativeButton("Close", null)
                        .show()
                }
            }
        } else {
            rowCoParent?.visibility = View.GONE
            dividerCoParent?.visibility = View.GONE
            rowCoParent?.setOnClickListener(null)
        }

        // ── Children (live from Firestore) ────────────────────────
        loadAndDisplayChildren(person)

        // ── Marriage History Timeline ──────────────────────────────
        renderMarriageHistory(person)

        // ── Step-Parents & Step-Children (Rule 4) ─────────────────
        val stepFamily = com.example.btproject2.engine.KinshipTitleHelper.getStepFamilyForPerson(person, allMembers)
        if (stepFamily.stepParents.isNotEmpty()) {
            rowStepParents.visibility = View.VISIBLE
            dividerStepParents.visibility = View.VISIBLE
            tvStepParentsName.text = stepFamily.stepParents.joinToString(", ") { sp ->
                val title = if (sp.gender.equals("Female", ignoreCase = true)) "Stepmother" else "Stepfather"
                val spDisp = sp.standardDisplayName.ifBlank { "${sp.firstName} ${sp.lastName}" }
                "$spDisp ($title)"
            }
        } else {
            rowStepParents.visibility = View.GONE
            dividerStepParents.visibility = View.GONE
        }

        if (stepFamily.stepChildren.isNotEmpty()) {
            rowStepChildren?.visibility = View.VISIBLE
            dividerStepChildren?.visibility = View.VISIBLE
            tvStepChildrenNames?.text = stepFamily.stepChildren.joinToString(", ") { sc ->
                sc.standardDisplayName.ifBlank { "${sc.firstName} ${sc.lastName}" }
            }
        } else {
            rowStepChildren?.visibility = View.GONE
            dividerStepChildren?.visibility = View.GONE
        }

        // ── Siblings Breakdown (Rules 1, 2, 3) ───────────────────
        val siblingGroup = com.example.btproject2.engine.KinshipTitleHelper.getSiblingsForPerson(person, allMembers)
        if (siblingGroup.hasAny) {
            val parts = mutableListOf<String>()
            if (siblingGroup.fullSiblings.isNotEmpty()) {
                parts.add("${siblingGroup.fullSiblings.size} Full")
            }
            if (siblingGroup.halfSiblings.isNotEmpty()) {
                parts.add("${siblingGroup.halfSiblings.size} Half")
            }
            if (siblingGroup.stepSiblings.isNotEmpty()) {
                parts.add("${siblingGroup.stepSiblings.size} Step")
            }
            if (siblingGroup.adoptiveSiblings.isNotEmpty()) {
                parts.add("${siblingGroup.adoptiveSiblings.size} Adoptive")
            }
            tvSiblingsNames.text = parts.joinToString(" · ")
        } else {
            tvSiblingsNames.text = "None"
        }

        rowSiblings.setOnClickListener {
            showSiblingsBreakdownDialog(person, siblingGroup)
        }

        // ── Tagged Family Moments ─────────────────────────────────
        loadTaggedMoments(person)

        // ── Timeline ──────────────────────────────────────────────
        buildTimeline(person)

        // ── Lineal Consanguinity ──────────────────────────────────
        displayLinealConsanguinity(person)
        renderMasterClanKeystoneBadges(person)
    }

    private fun renderMasterClanKeystoneBadges(person: Person) {
        val tree = currentTree
        val dp = resources.displayMetrics.density
        val info = if (tree != null && tree.isMergedClan() && allMembers.isNotEmpty()) {
            com.example.btproject2.engine.MasterClanBridgeGuard.getKeystoneBadgeInfoForMember(
                tree = tree,
                members = allMembers,
                personId = person.id
            )
        } else {
            com.example.btproject2.engine.MasterClanBridgeGuard.KeystoneLinkInfo()
        }

        fun attachOrRemoveBadge(anchorRow: View?, show: Boolean, label: String) {
            val parent = anchorRow?.parent as? android.view.ViewGroup ?: return
            val existingTag = "${com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.KEYSTONE_BADGE_TAG}_${anchorRow.id}"
            val existing = parent.findViewWithTag<View>(existingTag)
            if (!show) {
                if (existing != null) parent.removeView(existing)
                return
            }
            if (existing != null) return
            val idx = parent.indexOfChild(anchorRow)
            val badge = com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.createKeystoneBadge(this, label).apply {
                tag = existingTag
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = (14 * dp).toInt()
                    topMargin = (2 * dp).toInt()
                    bottomMargin = (6 * dp).toInt()
                }
            }
            parent.addView(badge, idx + 1)
        }

        attachOrRemoveBadge(rowSpouse, info.bridgedSpouseIds.isNotEmpty(), "★ Original Clan Union · Marriage")
        attachOrRemoveBadge(rowFather, info.bridgedFatherIds.isNotEmpty(), "★ Original Clan Union · Father")
        attachOrRemoveBadge(rowMother, info.bridgedMotherIds.isNotEmpty(), "★ Original Clan Union · Mother")
        attachOrRemoveBadge(findViewById(R.id.rowAdoptiveFather), info.bridgedAdoptiveFatherIds.isNotEmpty(), "★ Original Clan Union · Adoptive Father")
        attachOrRemoveBadge(findViewById(R.id.rowAdoptiveMother), info.bridgedAdoptiveMotherIds.isNotEmpty(), "★ Original Clan Union · Adoptive Mother")
        attachOrRemoveBadge(rowChildren, info.bridgedChildIds.isNotEmpty(), "★ Original Clan Union · Child")
        attachOrRemoveBadge(tvFullName, info.isSharedRelativeAnchor, "★ Original Shared Relative Anchor")
    }

    private fun showSiblingsBreakdownDialog(
        person: Person,
        siblingGroup: com.example.btproject2.engine.KinshipTitleHelper.SiblingGroup
    ) {
        val message = buildString {
            if (!siblingGroup.hasAny) {
                append("No siblings or step-siblings found for ${person.firstName} in this family tree.")
                return@buildString
            }
            if (siblingGroup.fullSiblings.isNotEmpty()) {
                append("🟢 Full Siblings (Oldest to Youngest):\n")
                val orderedFull = com.example.btproject2.engine.BirthOrderEngine.sortSiblings(siblingGroup.fullSiblings + person)
                orderedFull.forEach { sib ->
                    val nameStr = sib.standardDisplayName.ifBlank { "${sib.firstName} ${sib.lastName}" }
                    val ordStr = com.example.btproject2.engine.BirthOrderEngine.formatProfileBirthOrderLabel(sib)
                    val tag = buildList {
                        if (sib.id == person.id) add("This Profile")
                        if (ordStr.isNotEmpty()) add(ordStr)
                        else if (sib.birthDate.isNotBlank()) add(sib.birthDate)
                    }.joinToString(" · ")
                    val suffix = if (tag.isNotEmpty()) " — $tag" else ""
                    append("  • $nameStr (${sib.gender})$suffix\n")
                }
                append("\n")
            }
            if (siblingGroup.halfSiblings.isNotEmpty()) {
                append("🟡 Half-Siblings (Share one biological parent):\n")
                com.example.btproject2.engine.BirthOrderEngine.sortSiblings(siblingGroup.halfSiblings).forEach {
                    val sharedParentNames = listOfNotNull(
                        if (it.fatherId == person.fatherId && !it.fatherId.isNullOrBlank()) "Father" else null,
                        if (it.motherId == person.motherId && !it.motherId.isNullOrBlank()) "Mother" else null
                    ).joinToString(" & ")
                    append("  • ${it.standardDisplayName.ifBlank { "${it.firstName} ${it.lastName}" }} (${it.gender}) — Shares $sharedParentNames\n")
                }
                append("\n")
            }
            if (siblingGroup.stepSiblings.isNotEmpty()) {
                append("🟣 Step-Siblings (Parents married, share no biological parent):\n")
                com.example.btproject2.engine.BirthOrderEngine.sortSiblings(siblingGroup.stepSiblings).forEach {
                    append("  • ${it.standardDisplayName.ifBlank { "${it.firstName} ${it.lastName}" }} (${it.gender})\n")
                }
                append("\n")
            }
            if (siblingGroup.adoptiveSiblings.isNotEmpty()) {
                append("🔵 Adoptive Siblings:\n")
                com.example.btproject2.engine.BirthOrderEngine.sortSiblings(siblingGroup.adoptiveSiblings).forEach {
                    append("  • ${it.standardDisplayName.ifBlank { "${it.firstName} ${it.lastName}" }} (${it.gender})\n")
                }
            }
        }.trim()

        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle("${person.firstName}'s Siblings")
            .setMessage(message)
            .setPositiveButton("Close", null)
            .show()
    }

    // ══════════════════════════════════════════════════════════════
    // CHILDREN DISPLAY
    // ══════════════════════════════════════════════════════════════

    private fun loadAndDisplayChildren(person: Person) {
        val actualKids = com.example.btproject2.engine.BirthOrderEngine.sortSiblings(
            allMembers.filter { it.hasAnyParent(person.id) }
                .distinctBy { it.id.trim().lowercase() }
        )
        tvChildrenNames.text =
            if (actualKids.isEmpty()) "Tap to add"
            else actualKids.joinToString(", ") { kid ->
                val base = kid.standardDisplayName.ifBlank { "${kid.firstName} ${kid.lastName}" }
                val tags = mutableListOf<String>()
                if (kid.hasAdoptiveParent(person.id)) {
                    val desc = com.example.btproject2.engine.RelativeAdoptionRuleEngine.describeExistingAdoptiveLink(person, kid, allMembers)
                    val adoptLabel = when (desc.classification) {
                        com.example.btproject2.engine.RelativeAdoptionRuleEngine.AdoptionClassification.STEP_PARENT -> "Step-Adopted"
                        com.example.btproject2.engine.RelativeAdoptionRuleEngine.AdoptionClassification.RELATIVE_4TH_DEGREE,
                        com.example.btproject2.engine.RelativeAdoptionRuleEngine.AdoptionClassification.EXTENDED_RELATIVE_5TH_PLUS -> "Relative Adopt"
                        com.example.btproject2.engine.RelativeAdoptionRuleEngine.AdoptionClassification.GENERAL_NON_RELATIVE -> "Adoptive"
                    }
                    tags.add(adoptLabel)
                }
                if (kid.isMultipleBirth()) {
                    val seq = kid.multipleBirthOrder?.takeIf { it > 0 }
                    tags.add(if (seq != null) "${kid.birthType} $seq" else kid.birthType)
                }
                if (tags.isNotEmpty()) "$base (${tags.joinToString(" · ")})" else base
            }
    }

    private fun renderAttachedDocuments(person: Person) {
        layoutDetailDocsContainer.removeAllViews()
        val docsHidden = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideDocuments(person, treePrivacy, effectiveRole)
        val docs = if (docsHidden) emptyList() else person.documents

        if (docsHidden) {
            cardPsaSealCelebration?.visibility = View.GONE
            tvDetailNoDocs.text = "Documents hidden by tree privacy rules"
            tvDetailNoDocs.visibility = View.VISIBLE
            tvDetailVerificationBadge.text = "Privacy Shield Active"
            tvDetailVerificationBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.pillar_ink_3))
            tvDetailVerificationBadge.setBackgroundResource(R.drawable.badge_pill_dark)
        } else {
            val isPsaVerified = person.isBirthCertVerified()
            if (isPsaVerified) {
                cardPsaSealCelebration?.visibility = View.VISIBLE
                val summaryLines = mutableListOf<String>()
                val coreLine = if (person.birthCertVerificationStatus == "VERIFIED_TYPO_KEPT" && person.birthCertSpellingNote.isNotBlank()) {
                    "Core identity matched cleanly. ${person.birthCertSpellingNote}"
                } else if (person.birthCertRegistryNo.isNotBlank()) {
                    "Core identity (Name, Sex, Birth Date) matched cleanly · Reg. ${person.birthCertRegistryNo}."
                } else {
                    "Core identity (Name, Sex, Birth Date) matched cleanly."
                }
                summaryLines.add(coreLine)
                summaryLines.add(
                    if (person.birthCertPhotoStored) "Archival copy saved in Proof Documents."
                    else "Zero photo stored — checked offline on device only."
                )
                tvPsaSealSummary?.text = summaryLines.joinToString("\n")
                if (shouldAnimateSealNextRender) {
                    shouldAnimateSealNextRender = false
                    viewPsaSealStamp?.playSealAnimation()
                    layoutPsaSealCopy?.let { com.example.btproject2.utils.PsaFormFieldAnimator.animateSealPop(it) }
                } else {
                    viewPsaSealStamp?.showSealedImmediately()
                }
                tvDetailVerificationBadge.text = "✓ Birth Record Verified"
                tvDetailVerificationBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.psa_sage))
                tvDetailVerificationBadge.setBackgroundResource(R.drawable.bg_psa_pill_sage)
                btnDetailVerifyBirthCert.text = "Re-Check Birth Certificate (Offline)"
            } else {
                cardPsaSealCelebration?.visibility = View.GONE
                btnDetailVerifyBirthCert.text = "Verify with Birth Certificate (Offline)"
                if (docs.isNotEmpty()) {
                    tvDetailVerificationBadge.text = "✓ ${docs.size} Proof ${if (docs.size == 1) "Doc" else "Docs"}"
                    tvDetailVerificationBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.gold_accent))
                    tvDetailVerificationBadge.setBackgroundResource(R.drawable.badge_pill_dark)
                } else {
                    tvDetailVerificationBadge.text = "Self-Entered"
                    tvDetailVerificationBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary))
                    tvDetailVerificationBadge.setBackgroundResource(R.drawable.badge_pill_dark)
                }
            }

            if (docs.isEmpty()) {
                tvDetailNoDocs.text = if (isPsaVerified) {
                    "No photo copy stored (Privacy Mode active)."
                } else {
                    "No documents attached yet — documents are always optional."
                }
                tvDetailNoDocs.visibility = View.VISIBLE
            } else {
                tvDetailNoDocs.visibility = View.GONE
            }
        }

        if (!docsHidden && docs.isNotEmpty()) {

            docs.forEach { doc ->
                val docView = layoutInflater.inflate(R.layout.item_attached_document, layoutDetailDocsContainer, false)
                val tvName = docView.findViewById<TextView>(R.id.tvDocName)
                val tvCat = docView.findViewById<TextView>(R.id.tvDocCategory)
                val tvMeta = docView.findViewById<TextView>(R.id.tvDocMeta)
                val btnView = docView.findViewById<TextView>(R.id.btnViewDoc)
                val btnDelete = docView.findViewById<TextView>(R.id.btnDeleteDoc)

                tvName.text = doc.name
                tvCat.text = doc.category
                tvMeta.text = doc.fileSize.ifEmpty { "Attached" }

                btnView.setOnClickListener {
                    com.example.btproject2.utils.DocumentHelper.openDocument(this, doc)
                }

                btnDelete.visibility = if (isViewer) View.GONE else View.VISIBLE
                btnDelete.setOnClickListener {
                    if (isViewer) {
                        KinTraceAlert.warning(this, "Read-Only Access", "Read-only Viewers cannot remove attached documents.")
                        return@setOnClickListener
                    }
                    com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                        .setTitle("Remove Document")
                        .setMessage("Remove \"${doc.name}\" from ${person.firstName}'s profile?")
                        .setPositiveButton("Remove") { _, _ ->
                            firestoreHelper.removeDocument(person.id, doc.id,
                                onSuccess = {
                                    KinTraceAlert.show(this, "Document removed")
                                    setResult(RESULT_OK)
                                    loadAllAndDisplay()
                                },
                                onFailure = {
                                    KinTraceAlert.show(this, "Failed to remove: ${it.message}")
                                }
                            )
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }

                layoutDetailDocsContainer.addView(docView)
            }
        }
    }

    private fun launchPsaVerificationForProfile(person: Person) {
        psaScanner.open(
            com.example.btproject2.ui.dialogs.PsaBirthCertScannerController.ScanRequest(
                personIdForStorage = person.id,
                treeFirstName = person.firstName,
                treeLastName = person.lastName,
                treeSex = person.gender,
                treeBirthDate = person.birthDate,
                allowRegularFileOption = true,
                onAttachRegularFile = { detailDocPickerLauncher.launch("*/*") },
                onCompleted = { result ->
                    if (!result.verificationStatus.startsWith("VERIFIED")) return@ScanRequest
                    firestoreHelper.updateBirthCertVerification(
                        personId = person.id,
                        verificationStatus = result.verificationStatus,
                        registryNo = result.parsed.registryNumber,
                        spellingNote = result.spellingNote,
                        photoStored = result.keepPhotoCopy,
                        adoptedFirstName = result.adoptedFirstName,
                        adoptedLastName = result.adoptedLastName,
                        optionalDocument = result.attachedDocument,
                        onSuccess = { updatedPerson ->
                            currentPerson = updatedPerson
                            shouldAnimateSealNextRender = true
                            setResult(RESULT_OK)
                            loadAllAndDisplay()
                            val msg = when {
                                result.verificationStatus == "VERIFIED_TYPO_KEPT" ->
                                    "Birth Record Verified! Kept family spelling with private RA 9048 note."
                                result.keepPhotoCopy ->
                                    "Birth Record Verified and archival copy saved in Proof Documents."
                                else ->
                                    "Birth Record Verified offline — zero photo stored (Privacy Mode)."
                            }
                            KinTraceAlert.show(this, msg)
                        },
                        onFailure = { err ->
                            KinTraceAlert.warning(
                                this,
                                "Could Not Save Verification",
                                err.localizedMessage ?: "Please check your connection and try again."
                            )
                        }
                    )
                }
            )
        )
    }

    private fun renderMarriageHistory(person: Person) {
        val container = layoutMarriageHistoryContainer ?: return
        val card = cardMarriageHistory ?: return
        container.removeAllViews()

        val orderedIds = mutableListOf<String>()
        fun addUniqueId(raw: String?) {
            val clean = raw?.trim().orEmpty()
            if (clean.isNotEmpty() && orderedIds.none { it.equals(clean, ignoreCase = true) }) {
                orderedIds.add(clean)
            }
        }
        addUniqueId(person.spouseId)
        person.formerSpouseIds.forEach { addUniqueId(it) }
        person.marriageRecords.forEach { addUniqueId(it.spouseId) }

        if (orderedIds.isEmpty()) {
            card.visibility = View.GONE
            return
        }

        val density = resources.displayMetrics.density
        val padV = (8 * density).toInt()
        val padH = (4 * density).toInt()
        var renderedCount = 0

        for (spId in orderedIds) {
            val partner = allMembers.firstOrNull {
                com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, spId)
            }
            val rec = person.marriageRecordFor(spId) ?: partner?.marriageRecordFor(person.id)
            if (partner == null && rec == null) continue

            val isPrimary = com.example.btproject2.engine.FamilyLinkValidator.isSameId(spId, person.spouseId)
            val recStatus = rec?.status?.trim().orEmpty()
            val partnerDeceased = partner != null && (!partner.isLiving || partner.deathDate.isNotBlank())

            val statusBadge = when {
                recStatus.equals("Annulled", ignoreCase = true) -> "Annulled"
                recStatus.equals("Divorced", ignoreCase = true) -> "Divorced"
                recStatus.equals("Separated", ignoreCase = true) -> "Legally Separated"
                recStatus.equals("Widowed", ignoreCase = true) -> "Late (Widowed)"
                partnerDeceased -> "Late (Widowed)"
                !isPrimary -> when {
                    person.maritalStatus.equals("Annulled", ignoreCase = true) -> "Annulled"
                    person.maritalStatus.equals("Divorced", ignoreCase = true) -> "Divorced"
                    person.maritalStatus.equals("Separated", ignoreCase = true) -> "Legally Separated"
                    else -> "Former"
                }
                person.maritalStatus.equals("Annulled", ignoreCase = true) -> "Annulled"
                person.maritalStatus.equals("Divorced", ignoreCase = true) -> "Divorced"
                person.maritalStatus.equals("Separated", ignoreCase = true) -> "Legally Separated"
                person.maritalStatus.equals("Widowed", ignoreCase = true) -> "Late (Widowed)"
                else -> "Active"
            }

            val rawStart = rec?.startDate?.takeIf { it.isNotBlank() }
                ?: if (isPrimary) person.marriageDate else ""
            val rawEnd = rec?.endDate?.takeIf { it.isNotBlank() }
                ?: if (partnerDeceased) partner?.deathDate.orEmpty() else ""

            val startFmt = MemberFormUiHelper.formatDisplayDate(rawStart)
            val endFmt = MemberFormUiHelper.formatDisplayDate(rawEnd)

            val subtitleText = when {
                startFmt.isNotEmpty() && endFmt.isNotEmpty() -> "$statusBadge  •  $startFmt – $endFmt"
                startFmt.isNotEmpty() -> "$statusBadge  •  Married $startFmt"
                endFmt.isNotEmpty() -> "$statusBadge  •  Ended $endFmt"
                else -> statusBadge
            }

            if (renderedCount > 0) {
                val divider = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (1 * density).toInt().coerceAtLeast(1)
                    ).apply {
                        topMargin = (4 * density).toInt()
                        bottomMargin = (4 * density).toInt()
                    }
                    setBackgroundColor(ContextCompat.getColor(this@MemberDetailActivity, R.color.card_border_subtle))
                }
                container.addView(divider)
            }

            val rowLayout = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(padH, padV, padH, padV)
                if (partner != null) {
                    isClickable = true
                    isFocusable = true
                    val outValue = android.util.TypedValue()
                    theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
                    setBackgroundResource(outValue.resourceId)
                    setOnClickListener {
                        val intent = Intent(this@MemberDetailActivity, MemberDetailActivity::class.java).apply {
                            putExtra("personId", partner.id)
                            putExtra("TREE_ID", treeId)
                            putExtra("treeId", treeId)
                        }
                        startActivity(intent)
                    }
                }
            }

            val leftCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvPartnerName = TextView(this).apply {
                text = partner?.let {
                    it.standardDisplayName.ifBlank { "${it.firstName} ${it.lastName}".trim() }
                } ?: "Recorded Partner"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MemberDetailActivity, R.color.text_primary))
            }

            val tvMeta = TextView(this).apply {
                text = subtitleText
                textSize = 12f
                setPadding(0, (2 * density).toInt(), 0, 0)
                setTextColor(ContextCompat.getColor(this@MemberDetailActivity, R.color.text_secondary))
            }

            leftCol.addView(tvPartnerName)
            leftCol.addView(tvMeta)
            rowLayout.addView(leftCol)

            if (partner != null) {
                val tvChevron = TextView(this).apply {
                    text = "View ›"
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(ContextCompat.getColor(this@MemberDetailActivity, R.color.gold_accent))
                    setPadding((10 * density).toInt(), 0, 0, 0)
                }
                rowLayout.addView(tvChevron)
            }

            container.addView(rowLayout)
            renderedCount++
        }

        if (renderedCount > 0 && !isViewer) {
            val tvFooter = TextView(this).apply {
                text = "Edit or end marriage ›"
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MemberDetailActivity, R.color.gold_accent))
                setPadding(padH, (6 * density).toInt(), padH, (2 * density).toInt())
                isClickable = true
                isFocusable = true
                val outValue = android.util.TypedValue()
                theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
                setBackgroundResource(outValue.resourceId)
                setOnClickListener {
                    val intent = Intent(this@MemberDetailActivity, EditMemberActivity::class.java).apply {
                        putExtra("personId", personId)
                        putExtra("treeId", treeId)
                    }
                    editMemberLauncher.launch(intent)
                }
            }
            container.addView(tvFooter)
        }

        card.visibility = if (renderedCount > 0) View.VISIBLE else View.GONE
    }

    private fun renderVoiceCapsules(person: Person) {
        layoutDetailVoiceContainer.removeAllViews()
        val capsules = person.voiceCapsules
        val isPrem = currentTree?.isPremium == true || (currentTree?.effectiveQuota ?: 50) >= 200
        val count = capsules.size

        if (capsules.isEmpty()) {
            tvDetailNoVoice.visibility = View.VISIBLE
            tvDetailVoiceCountBadge.text = if (isPrem) "0 Stories • Unlimited 👑" else "0 / ${com.example.btproject2.models.FamilyTree.FREE_AUDIO_CAP} Free"
            tvDetailVoiceCountBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.dark_subtext))
        } else {
            tvDetailNoVoice.visibility = View.GONE
            if (isPrem) {
                tvDetailVoiceCountBadge.text = "$count ${if (count == 1) "Story" else "Stories"} • Unlimited 👑"
                tvDetailVoiceCountBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.gold_accent))
            } else {
                tvDetailVoiceCountBadge.text = "$count / ${com.example.btproject2.models.FamilyTree.FREE_AUDIO_CAP} Stories"
                if (count >= com.example.btproject2.models.FamilyTree.FREE_AUDIO_CAP) {
                    tvDetailVoiceCountBadge.setTextColor(android.graphics.Color.parseColor("#F59E0B"))
                } else {
                    tvDetailVoiceCountBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.mint_text))
                }
            }

            for (capsule in capsules) {
                val capsuleView = layoutInflater.inflate(R.layout.item_voice_capsule, layoutDetailVoiceContainer, false)
                val btnPlay = capsuleView.findViewById<TextView>(R.id.btnPlayCapsule)
                val tvTitle = capsuleView.findViewById<TextView>(R.id.tvCapsuleTitle)
                val tvDuration = capsuleView.findViewById<TextView>(R.id.tvCapsuleDuration)
                val tvMeta = capsuleView.findViewById<TextView>(R.id.tvCapsuleMeta)
                val btnDelete = capsuleView.findViewById<TextView>(R.id.btnDeleteCapsule)

                tvTitle.text = capsule.title.ifBlank { "Family Story" }
                tvDuration.text = "🎙️ ${capsule.durationFormatted.ifBlank { "0:00" }}"
                tvMeta.text = listOfNotNull(
                    capsule.fileSizeFormatted.takeIf { it.isNotBlank() },
                    capsule.promptQuestion.takeIf { it.isNotBlank() }
                ).joinToString(" • ").ifBlank { "Recorded Audio" }

                val isThisPlaying = AudioTimeCapsuleEngine.isCurrentlyPlaying && AudioTimeCapsuleEngine.activeAudioUri == capsule.audioUri
                btnPlay.text = if (isThisPlaying) "⏸" else "▶"

                btnPlay.setOnClickListener {
                    if (AudioTimeCapsuleEngine.isCurrentlyPlaying && AudioTimeCapsuleEngine.activeAudioUri == capsule.audioUri) {
                        AudioTimeCapsuleEngine.pauseAudio()
                        btnPlay.text = "▶"
                    } else if (!AudioTimeCapsuleEngine.isCurrentlyPlaying && AudioTimeCapsuleEngine.activeAudioUri == capsule.audioUri) {
                        AudioTimeCapsuleEngine.resumeAudio()
                        btnPlay.text = "⏸"
                    } else {
                        val started = AudioTimeCapsuleEngine.playAudio(
                            context = this,
                            audioUri = capsule.audioUri,
                            audioBase64 = capsule.audioBase64,
                            onProgress = { current, total ->
                                runOnUiThread {
                                    tvDuration.text = "🔊 ${AudioTimeCapsuleEngine.formatSeconds(current)} / ${AudioTimeCapsuleEngine.formatSeconds(total)}"
                                }
                            },
                            onCompletion = {
                                runOnUiThread {
                                    tvDuration.text = "🎙️ ${capsule.durationFormatted}"
                                    btnPlay.text = "▶"
                                }
                            }
                        )
                        if (started) {
                            for (i in 0 until layoutDetailVoiceContainer.childCount) {
                                val otherChild = layoutDetailVoiceContainer.getChildAt(i)
                                otherChild.findViewById<TextView>(R.id.btnPlayCapsule)?.text = "▶"
                            }
                            btnPlay.text = "⏸"
                        } else {
                            KinTraceAlert.warning(this, "Audio Unavailable", "Could not play this recording on this device.")
                        }
                    }
                }

                btnDelete.visibility = if (isViewer) View.GONE else View.VISIBLE
                btnDelete.setOnClickListener {
                    if (isViewer) {
                        KinTraceAlert.warning(this, "Read-Only Access", "Read-only Viewers cannot remove voice memories.")
                        return@setOnClickListener
                    }
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Remove Voice Story")
                        .setMessage("Remove \"${capsule.title}\" from ${person.firstName}'s profile?")
                        .setPositiveButton("Remove") { _, _ ->
                            firestoreHelper.removeVoiceCapsule(
                                personId = person.id,
                                capsuleId = capsule.id,
                                onSuccess = {
                                    KinTraceAlert.show(this, "Voice story removed")
                                    setResult(RESULT_OK)
                                    loadAllAndDisplay()
                                },
                                onFailure = { ex ->
                                    KinTraceAlert.show(this, "Failed to remove: ${ex.message}")
                                }
                            )
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }

                layoutDetailVoiceContainer.addView(capsuleView)
            }
        }
    }

    private fun promptRecordVoiceCapsule() {
        if (isViewer) {
            ActionRestrictedDialog.newInstance(
                treeId = treeId,
                treeName = currentTreeName,
                actionAttempted = "Record Voice Capsule"
            ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
            return
        }
        val person = currentPerson ?: return

        // 🛡️ Freemium Gatekeeper: Check if clan tree is on Free Tier and reached 5 stories cap
        val isPrem = currentTree?.isPremium == true || (currentTree?.effectiveQuota ?: 50) >= 200
        val personStoryCount = person.voiceCapsules.size
        val totalClanStoryCount = allMembers.sumOf { it.voiceCapsules.size }

        if (!isPrem && (personStoryCount >= com.example.btproject2.models.FamilyTree.FREE_AUDIO_CAP || totalClanStoryCount >= com.example.btproject2.models.FamilyTree.FREE_AUDIO_CAP)) {
            val passSheet = HeritagePassBottomSheetDialog.newInstance(
                treeId = treeId,
                treeName = currentTreeName,
                currentQuota = currentTree?.effectiveQuota ?: com.example.btproject2.models.FamilyTree.DEFAULT_FREEMIUM_QUOTA,
                currentCount = allMembers.size,
                isPremium = false
            )
            passSheet.onPassUnlocked = {
                currentTree?.isPremium = true
                renderVoiceCapsules(person)
            }
            passSheet.show(supportFragmentManager, "HeritagePassAudioGatekeeper")
            return
        }

        if (androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestAudioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
            return
        }
        showRecordVoiceCapsuleDialog(person)
    }

    private fun showRecordVoiceCapsuleDialog(person: Person) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_record_voice_capsule, null)
        val dialog = KinTraceModalDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()

        val tvTitle = dialogView.findViewById<TextView>(R.id.tvDialogRecorderTitle)
        val etTitle = dialogView.findViewById<EditText>(R.id.etCapsuleTitle)
        val spinnerPrompts = dialogView.findViewById<Spinner>(R.id.spinnerCapsulePrompts)
        val btnClose = dialogView.findViewById<TextView>(R.id.btnRecorderClose)
        val tvTimer = dialogView.findViewById<TextView>(R.id.tvStudioTimer)
        val tvStatus = dialogView.findViewById<TextView>(R.id.tvStudioStatus)
        val pbAmp = dialogView.findViewById<ProgressBar>(R.id.progressBarStudioAmp)
        val btnToggle = dialogView.findViewById<Button>(R.id.btnToggleRecord)
        val layoutReview = dialogView.findViewById<LinearLayout>(R.id.layoutReviewActions)
        val layoutRecordActions = dialogView.findViewById<LinearLayout>(R.id.layoutRecordActions)
        val btnPreview = dialogView.findViewById<Button>(R.id.btnPreviewRecording)
        val btnSave = dialogView.findViewById<Button>(R.id.btnSaveRecording)

        tvTitle.text = "Story for ${person.firstName}"

        val prompts = listOf(
            "Custom Story Title",
            "How I met my spouse & our wedding day",
            "My favorite childhood memory & hometown life",
            "Advice for my grandchildren & future generations",
            "The hardest obstacle I overcame in life",
            "Our family tradition & holiday recipe secret",
            "A message to my family in the future"
        )
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, prompts)
        spinnerPrompts.adapter = adapter

        spinnerPrompts.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p0: AdapterView<*>?, p1: View?, position: Int, p3: Long) {
                if (position > 0) {
                    etTitle.setText(prompts[position])
                }
            }
            override fun onNothingSelected(p0: AdapterView<*>?) {}
        }

        var recordedResult: AudioTimeCapsuleEngine.RecordedCapsuleResult? = null
        var isRecording = false

        fun transitionToReview(result: AudioTimeCapsuleEngine.RecordedCapsuleResult) {
            recordedResult = result
            isRecording = false
            runOnUiThread {
                layoutRecordActions.visibility = View.GONE
                layoutReview.visibility = View.VISIBLE
                tvStatus.text = "Recording Complete (${result.durationFormatted} • ${result.fileSizeFormatted})"
                tvTimer.text = result.durationFormatted
                pbAmp.progress = 0
            }
        }

        btnToggle.setOnClickListener {
            if (!isRecording) {
                val started = AudioTimeCapsuleEngine.startRecording(
                    context = this,
                    onTick = { sec, amp ->
                        runOnUiThread {
                            tvTimer.text = "${AudioTimeCapsuleEngine.formatSeconds(sec)} / 1:00"
                            pbAmp.progress = (amp * 100).toInt()
                            tvStatus.text = "Recording live audio... (${60 - sec}s remaining)"
                        }
                    },
                    onAutoStop = { result ->
                        transitionToReview(result)
                    },
                    onError = { err ->
                        runOnUiThread {
                            isRecording = false
                            btnToggle.text = "🎙️ Start Recording"
                            tvStatus.text = "Error: $err"
                            KinTraceAlert.warning(this, "Recording Error", err)
                        }
                    }
                )
                if (started) {
                    isRecording = true
                    btnToggle.text = "⏹ Stop Recording"
                    btnToggle.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#EF4444"))
                    tvStatus.text = "Recording live audio..."
                }
            } else {
                val result = AudioTimeCapsuleEngine.stopRecording()
                if (result != null) {
                    transitionToReview(result)
                } else {
                    tvStatus.text = "Recording was too short or empty."
                    isRecording = false
                    btnToggle.text = "🎙️ Start Recording"
                    btnToggle.backgroundTintList = null
                }
            }
        }

        btnPreview.setOnClickListener {
            val res = recordedResult ?: return@setOnClickListener
            if (AudioTimeCapsuleEngine.isCurrentlyPlaying) {
                AudioTimeCapsuleEngine.stopAudio()
                btnPreview.text = "▶ Preview"
            } else {
                btnPreview.text = "⏹ Stop"
                AudioTimeCapsuleEngine.playAudio(
                    context = this,
                    audioUri = res.audioUri,
                    audioBase64 = res.audioBase64,
                    onProgress = { cur, tot ->
                        runOnUiThread {
                            tvTimer.text = "${AudioTimeCapsuleEngine.formatSeconds(cur)} / ${AudioTimeCapsuleEngine.formatSeconds(tot)}"
                        }
                    },
                    onCompletion = {
                        runOnUiThread {
                            btnPreview.text = "▶ Preview"
                            tvTimer.text = res.durationFormatted
                        }
                    }
                )
            }
        }

        btnSave.setOnClickListener {
            val res = recordedResult ?: return@setOnClickListener
            val titleText = etTitle.text.toString().trim().ifBlank {
                val selectedPrompt = spinnerPrompts.selectedItem?.toString().orEmpty()
                if (selectedPrompt != "Custom Story Title") selectedPrompt else "Oral History Story"
            }
            val promptText = spinnerPrompts.selectedItem?.toString().orEmpty().takeIf { it != "Custom Story Title" }.orEmpty()

            btnSave.isEnabled = false
            btnSave.text = "Saving..."

            val capsule = VoiceCapsule(
                id = UUID.randomUUID().toString(),
                title = titleText,
                promptQuestion = promptText,
                audioUri = res.audioUri,
                audioBase64 = res.audioBase64,
                durationSeconds = res.durationSeconds,
                durationFormatted = res.durationFormatted,
                recordedAt = System.currentTimeMillis(),
                recordedBy = authHelper.getCurrentUser()?.email ?: "Clan Member",
                fileSizeFormatted = res.fileSizeFormatted
            )

            firestoreHelper.attachVoiceCapsule(
                personId = person.id,
                capsule = capsule,
                onSuccess = {
                    AudioTimeCapsuleEngine.stopAudio()
                    dialog.dismiss()
                    KinTraceAlert.show(this, "✓ \"$titleText\" has been saved to ${person.firstName}'s profile.")
                    setResult(RESULT_OK)
                    val updatedList = person.voiceCapsules + capsule
                    val updatedPerson = person.copy(voiceCapsules = updatedList)
                    currentPerson = updatedPerson
                    allMembers = allMembers.map { if (com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, person.id)) updatedPerson else it }
                    renderVoiceCapsules(updatedPerson)
                    loadAllAndDisplay()
                },
                onFailure = { ex ->
                    btnSave.isEnabled = true
                    btnSave.text = "💾 Save Story"
                    KinTraceAlert.warning(this, "Save Failed", ex.localizedMessage ?: "Could not save audio memory.")
                }
            )
        }

        btnClose.setOnClickListener {
            recordedResult?.file?.let { if (it.exists()) it.delete() }
            AudioTimeCapsuleEngine.stopAudio()
            AudioTimeCapsuleEngine.cancelRecording()
            dialog.dismiss()
        }

        dialog.setOnDismissListener {
            AudioTimeCapsuleEngine.stopAudio()
        }

        dialog.show()
    }

    // ══════════════════════════════════════════════════════════════
    // FATHER PICKER
    // ══════════════════════════════════════════════════════════════

    private fun showFatherPicker(person: Person) {
        val currentMother = allMembers.find { FamilyLinkValidator.isSameId(it.id, person.motherId) }
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.FATHER,
            draftPerson = person,
            allMembers = allMembers,
            currentSelectedId = person.fatherId,
            otherParent = currentMother,
            allowConsanguineousCoParentsForReview = true
        )

        fun linkFatherCandidate(selected: Person) {
            val existingMother = person.motherId?.trim()?.let { mId ->
                allMembers.find { it.id.trim().equals(mId, ignoreCase = true) }
            }
            val coParentCheck = FamilyLinkValidator.validateCoParents(selected, existingMother, allMembers)
            val canReviewCloseFamily = existingMother != null &&
                FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coParentCheck)
            val parentCheck = FamilyLinkValidator.validateParentChild(
                parent = selected,
                child = person,
                role = "father",
                allPersons = allMembers,
                checkCoParents = false,
                allowConsanguineousParentageReview = canReviewCloseFamily
            )

            if (!parentCheck.isValid) {
                val firstIssue = parentCheck.errors.first()
                KinTraceModalDialog.Builder(this)
                    .setTitle(firstIssue.title)
                    .setMessage(firstIssue.message)
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }

            fun commitFather(verifiedConsanguineous: Boolean, note: String) {
                val personForCheck = person.copy(
                    fatherId = selected.id,
                    fatherRelationshipType = "Biological",
                    isVerifiedConsanguineousBirth = verifiedConsanguineous,
                    consanguineousParentageNote = note
                )
                val treeMap = allMembers.associateBy { it.id }.toMutableMap()
                treeMap[selected.id] = selected
                treeMap[personForCheck.id] = personForCheck
                val serviceCheck = familyService.checkProposedRelationship(
                    type = ProposedRelationshipType.BIOLOGICAL_PARENT,
                    primaryPersonId = personForCheck.id,
                    secondaryPersonId = selected.id,
                    tree = treeMap,
                    role = ParentRole.FATHER
                )
                if (!serviceCheck.isAllowed) {
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Cannot Link Father")
                        .setMessage("${serviceCheck.reason}\n\n${serviceCheck.legalBasis}")
                        .setPositiveButton("Understood", null)
                        .show()
                    return
                }
                val bridgeBreakReplaceFather = com.example.btproject2.engine.MasterClanBridgeGuard.checkChangeParentSlot(
                    tree = currentTree,
                    currentMembers = allMembers,
                    childId = person.id,
                    isMother = false,
                    isAdoptive = false,
                    newParentId = selected.id
                )
                if (bridgeBreakReplaceFather != null) {
                    com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                        activity = this,
                        result = bridgeBreakReplaceFather,
                        firestoreHelper = firestoreHelper
                    )
                    return
                }
                persistDraftIfNeededThen(selected, "Failed to link father") { persisted ->
                    if (verifiedConsanguineous) {
                        firestoreHelper.updatePerson(personForCheck.copy(fatherId = persisted.id),
                            onSuccess = {
                                KinTraceAlert.show(this, "Legally unacceptable biological link saved (double solid red lines)")
                                reloadAndDisplay()
                            },
                            onFailure = { err -> handleMutationFailure(err, "Failed to link father") }
                        )
                    } else {
                        firestoreHelper.updateFather(person.id, persisted.id,
                            onSuccess = {
                                val currentUserId = authHelper.getCurrentUserId().orEmpty()
                                val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                                firestoreHelper.logActivity(
                                    treeId = treeId,
                                    userId = currentUserId,
                                    userName = currentUserName,
                                    type = "LINK",
                                    description = "Linked ${persisted.firstName} ${persisted.lastName} as father of ${person.firstName} ${person.lastName}",
                                    targetId = person.id,
                                    targetName = "${person.firstName} ${person.lastName}"
                                )
                                KinTraceAlert.show(this, "Father linked: ${persisted.firstName} ${persisted.lastName}")
                                reloadAndDisplay()
                            },
                            onFailure = { err -> handleMutationFailure(err, "Failed to link father") }
                        )
                    }
                }
            }

            if (!coParentCheck.isValid && existingMother != null) {
                if (FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coParentCheck)) {
                    val relSummary = FamilyLinkValidator.resolveConsanguineousRelationshipSummary(
                        selected,
                        existingMother,
                        allMembers,
                        coParentCheck.errors.firstOrNull()?.title.orEmpty()
                    )
                    val isBloodRel = FamilyLinkValidator.areCoParentsBloodRelated(selected, existingMother, allMembers)
                    val tagTitle = if (isBloodRel) "Pedigree Collapse" else "Non-Marital · Art. 38"
                    val msg = FamilyLinkValidator.buildPlainEnglishConsanguineousParentagePrompt(
                        father = selected,
                        mother = existingMother,
                        relationshipSummary = relSummary,
                        isBloodRelated = isBloodRel
                    )
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Legally Unacceptable Union · $tagTitle")
                        .setMessage(msg)
                        .setPositiveButton("Yes, Record Child") { _, _ ->
                            commitFather(true, "Legally unacceptable union ($relSummary) — biological child confirmed without marriage")
                        }
                        .setNegativeButton("Go Back & Fix Names", null)
                        .show()
                    return
                } else {
                    val firstIssue = coParentCheck.errors.first()
                    KinTraceModalDialog.Builder(this)
                        .setTitle(firstIssue.title)
                        .setMessage(firstIssue.message)
                        .setPositiveButton("Understood", null)
                        .show()
                    return
                }
            }

            commitFather(person.isVerifiedConsanguineousBirth, person.consanguineousParentageNote)
        }

        val effectiveTreeId = person.treeId.ifBlank { treeId }
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = MemberPickerBottomSheet.RoleKind.FATHER,
            treeId = effectiveTreeId,
            selectedPersonId = person.fatherId,
            defaultLastName = person.lastName
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = allMembers
        sheet.draftSubjectPerson = person
        sheet.deferPersistence = true
        sheet.validateBeforeImmediateCommit = true
        sheet.candidates = partition.eligible.map { it.person }
        sheet.skipButtonLabel = if (!person.fatherId.isNullOrBlank()) "Remove Father" else "Cancel"
        sheet.onMemberPicked = picked@{ picked ->
            if (picked == null) {
                if (!person.fatherId.isNullOrBlank()) {
                    val bridgeBreak = com.example.btproject2.engine.MasterClanBridgeGuard.checkChangeParentSlot(
                        tree = currentTree,
                        currentMembers = allMembers,
                        childId = person.id,
                        isMother = false,
                        isAdoptive = false,
                        newParentId = null
                    )
                    if (bridgeBreak != null) {
                        com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                            activity = this,
                            result = bridgeBreak,
                            firestoreHelper = firestoreHelper
                        )
                        return@picked
                    }
                    firestoreHelper.updateFather(person.id, null,
                        onSuccess = {
                            val currentUserId = authHelper.getCurrentUserId().orEmpty()
                            val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                            firestoreHelper.logActivity(
                                treeId = treeId,
                                userId = currentUserId,
                                userName = currentUserName,
                                type = "LINK",
                                description = "Removed father link for ${person.firstName} ${person.lastName}",
                                targetId = person.id,
                                targetName = "${person.firstName} ${person.lastName}"
                            )
                            KinTraceAlert.show(this, "Father removed")
                            reloadAndDisplay()
                        },
                        onFailure = { err -> handleMutationFailure(err, "Failed to remove father") }
                    )
                }
            } else {
                linkFatherCandidate(picked)
            }
        }
        sheet.onQuickCreated = { created ->
            linkFatherCandidate(created)
        }
        sheet.show(supportFragmentManager, MemberPickerBottomSheet.TAG)
    }

    // ══════════════════════════════════════════════════════════════
    // MOTHER PICKER
    // ══════════════════════════════════════════════════════════════

    private fun showMotherPicker(person: Person) {
        val currentFather = allMembers.find { FamilyLinkValidator.isSameId(it.id, person.fatherId) }
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.MOTHER,
            draftPerson = person,
            allMembers = allMembers,
            currentSelectedId = person.motherId,
            otherParent = currentFather,
            allowConsanguineousCoParentsForReview = true
        )

        fun linkMotherCandidate(selected: Person) {
            val existingFather = person.fatherId?.trim()?.let { fId ->
                allMembers.find { it.id.trim().equals(fId, ignoreCase = true) }
            }
            val coParentCheck = FamilyLinkValidator.validateCoParents(existingFather, selected, allMembers)
            val canReviewCloseFamily = existingFather != null &&
                FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coParentCheck)
            val parentCheck = FamilyLinkValidator.validateParentChild(
                parent = selected,
                child = person,
                role = "mother",
                allPersons = allMembers,
                checkCoParents = false,
                allowConsanguineousParentageReview = canReviewCloseFamily
            )

            if (!parentCheck.isValid) {
                val firstIssue = parentCheck.errors.first()
                KinTraceModalDialog.Builder(this)
                    .setTitle(firstIssue.title)
                    .setMessage(firstIssue.message)
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }

            fun commitMother(verifiedConsanguineous: Boolean, note: String) {
                val personForCheck = person.copy(
                    motherId = selected.id,
                    motherRelationshipType = "Biological",
                    isVerifiedConsanguineousBirth = verifiedConsanguineous,
                    consanguineousParentageNote = note
                )
                val treeMap = allMembers.associateBy { it.id }.toMutableMap()
                treeMap[selected.id] = selected
                treeMap[personForCheck.id] = personForCheck
                val serviceCheck = familyService.checkProposedRelationship(
                    type = ProposedRelationshipType.BIOLOGICAL_PARENT,
                    primaryPersonId = personForCheck.id,
                    secondaryPersonId = selected.id,
                    tree = treeMap,
                    role = ParentRole.MOTHER
                )
                if (!serviceCheck.isAllowed) {
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Cannot Link Mother")
                        .setMessage("${serviceCheck.reason}\n\n${serviceCheck.legalBasis}")
                        .setPositiveButton("Understood", null)
                        .show()
                    return
                }
                val bridgeBreakReplaceMother = com.example.btproject2.engine.MasterClanBridgeGuard.checkChangeParentSlot(
                    tree = currentTree,
                    currentMembers = allMembers,
                    childId = person.id,
                    isMother = true,
                    isAdoptive = false,
                    newParentId = selected.id
                )
                if (bridgeBreakReplaceMother != null) {
                    com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                        activity = this,
                        result = bridgeBreakReplaceMother,
                        firestoreHelper = firestoreHelper
                    )
                    return
                }
                persistDraftIfNeededThen(selected, "Failed to link mother") { persisted ->
                    if (verifiedConsanguineous) {
                        firestoreHelper.updatePerson(personForCheck.copy(motherId = persisted.id),
                            onSuccess = {
                                KinTraceAlert.show(this, "Legally unacceptable biological link saved (double solid red lines)")
                                reloadAndDisplay()
                            },
                            onFailure = { err -> handleMutationFailure(err, "Failed to link mother") }
                        )
                    } else {
                        firestoreHelper.updateMother(person.id, persisted.id,
                            onSuccess = {
                                val currentUserId = authHelper.getCurrentUserId().orEmpty()
                                val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                                firestoreHelper.logActivity(
                                    treeId = treeId,
                                    userId = currentUserId,
                                    userName = currentUserName,
                                    type = "LINK",
                                    description = "Linked ${persisted.firstName} ${persisted.lastName} as mother of ${person.firstName} ${person.lastName}",
                                    targetId = person.id,
                                    targetName = "${person.firstName} ${person.lastName}"
                                )
                                KinTraceAlert.show(this, "Mother linked: ${persisted.firstName} ${persisted.lastName}")
                                reloadAndDisplay()
                            },
                            onFailure = { err -> handleMutationFailure(err, "Failed to link mother") }
                        )
                    }
                }
            }

            if (!coParentCheck.isValid && existingFather != null) {
                if (FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coParentCheck)) {
                    val relSummary = FamilyLinkValidator.resolveConsanguineousRelationshipSummary(
                        existingFather,
                        selected,
                        allMembers,
                        coParentCheck.errors.firstOrNull()?.title.orEmpty()
                    )
                    val isBloodRel = FamilyLinkValidator.areCoParentsBloodRelated(existingFather, selected, allMembers)
                    val tagTitle = if (isBloodRel) "Pedigree Collapse" else "Non-Marital · Art. 38"
                    val msg = FamilyLinkValidator.buildPlainEnglishConsanguineousParentagePrompt(
                        father = existingFather,
                        mother = selected,
                        relationshipSummary = relSummary,
                        isBloodRelated = isBloodRel
                    )
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Legally Unacceptable Union · $tagTitle")
                        .setMessage(msg)
                        .setPositiveButton("Yes, Record Child") { _, _ ->
                            commitMother(true, "Legally unacceptable union ($relSummary) — biological child confirmed without marriage")
                        }
                        .setNegativeButton("Go Back & Fix Names", null)
                        .show()
                    return
                } else {
                    val firstIssue = coParentCheck.errors.first()
                    KinTraceModalDialog.Builder(this)
                        .setTitle(firstIssue.title)
                        .setMessage(firstIssue.message)
                        .setPositiveButton("Understood", null)
                        .show()
                    return
                }
            }

            commitMother(person.isVerifiedConsanguineousBirth, person.consanguineousParentageNote)
        }

        val effectiveTreeId = person.treeId.ifBlank { treeId }
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = MemberPickerBottomSheet.RoleKind.MOTHER,
            treeId = effectiveTreeId,
            selectedPersonId = person.motherId
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = allMembers
        sheet.draftSubjectPerson = person
        sheet.deferPersistence = true
        sheet.validateBeforeImmediateCommit = true
        sheet.candidates = partition.eligible.map { it.person }
        sheet.skipButtonLabel = if (!person.motherId.isNullOrBlank()) "Remove Mother" else "Cancel"
        sheet.onMemberPicked = picked@{ picked ->
            if (picked == null) {
                if (!person.motherId.isNullOrBlank()) {
                    val bridgeBreak = com.example.btproject2.engine.MasterClanBridgeGuard.checkChangeParentSlot(
                        tree = currentTree,
                        currentMembers = allMembers,
                        childId = person.id,
                        isMother = true,
                        isAdoptive = false,
                        newParentId = null
                    )
                    if (bridgeBreak != null) {
                        com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                            activity = this,
                            result = bridgeBreak,
                            firestoreHelper = firestoreHelper
                        )
                        return@picked
                    }
                    firestoreHelper.updateMother(person.id, null,
                        onSuccess = {
                            val currentUserId = authHelper.getCurrentUserId().orEmpty()
                            val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                            firestoreHelper.logActivity(
                                treeId = treeId,
                                userId = currentUserId,
                                userName = currentUserName,
                                type = "LINK",
                                description = "Removed mother link for ${person.firstName} ${person.lastName}",
                                targetId = person.id,
                                targetName = "${person.firstName} ${person.lastName}"
                            )
                            KinTraceAlert.show(this, "Mother removed")
                            reloadAndDisplay()
                        },
                        onFailure = { err -> handleMutationFailure(err, "Failed to remove mother") }
                    )
                }
            } else {
                linkMotherCandidate(picked)
            }
        }
        sheet.onQuickCreated = { created ->
            linkMotherCandidate(created)
        }
        sheet.show(supportFragmentManager, MemberPickerBottomSheet.TAG)
    }

    // ══════════════════════════════════════════════════════════════
    // SPOUSE PICKER
    // ══════════════════════════════════════════════════════════════

    private fun showSpousePicker(person: Person) {
        val partition = MemberLinkingEligibilityEngine.evaluateCandidates(
            role = LinkRole.SPOUSE,
            draftPerson = person,
            allMembers = allMembers,
            currentSelectedId = person.spouseId
        )

        fun linkSpouseCandidate(selected: Person) {
            val effMDate = FamilyLinkValidator.resolveEffectiveMarriageDateForSpouseProposal(person, selected)
            val treeMap = allMembers.associateBy { it.id }.toMutableMap()
            treeMap[person.id] = FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(person, selected.id, effMDate)
            treeMap[selected.id] = FamilyLinkValidator.sanitizePersonForFreshSpouseProposal(selected, person.id, effMDate)

            val serviceCheck = familyService.checkProposedRelationship(
                type = ProposedRelationshipType.SPOUSE,
                primaryPersonId = person.id,
                secondaryPersonId = selected.id,
                tree = treeMap
            )
            if (!serviceCheck.isAllowed) {
                val formattedError = com.example.btproject2.utils.SpouseValidationMessageHelper.formatErrorMessage(person, selected, serviceCheck)
                val isOppositeSex = person.gender.isNotBlank() && selected.gender.isNotBlank() &&
                    !person.gender.equals(selected.gender, ignoreCase = true)
                val coCheck = if (isOppositeSex) {
                    val f = if (person.gender.equals("Male", ignoreCase = true)) person else selected
                    val m = if (person.gender.equals("Female", ignoreCase = true)) person else selected
                    FamilyLinkValidator.validateCoParents(f, m, allMembers)
                } else null
                val canRecordBioChild = coCheck != null &&
                    !coCheck.isValid &&
                    FamilyLinkValidator.isConsanguineousCoParentOverrideEligible(coCheck)
                val builder = KinTraceModalDialog.Builder(this)
                    .setTitle(if (canRecordBioChild) "Legal Marriage Blocked (Art. 37 / 38)" else "Cannot Link Spouse")
                    .setMessage(formattedError)
                if (canRecordBioChild) {
                    builder.setPositiveButton("Record Biological Child Instead") { _, _ ->
                        com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.startAddMemberActivity(
                            context = this,
                            result = com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.BiologicalParentSelectionResult(
                                choice = com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CoParentChoice.ANOTHER_PERSON,
                                primaryParent = person,
                                otherParent = selected,
                                isAdoptive = false
                            ),
                            treeId = person.treeId.ifBlank { treeId },
                            launcher = addChildLauncher
                        )
                    }
                    builder.setNegativeButton("Understood", null)
                } else {
                    builder.setPositiveButton("Understood", null)
                }
                builder.show()
                return
            }

            val spouseCheck = FamilyLinkValidator.validateSpouse(person, selected, allMembers)
            if (!spouseCheck.isValid) {
                val firstIssue = spouseCheck.errors.first()
                KinTraceModalDialog.Builder(this)
                    .setTitle(firstIssue.title)
                    .setMessage(firstIssue.message)
                    .setPositiveButton("Understood", null)
                    .show()
                return
            }

            if (!person.spouseId.isNullOrBlank() && !FamilyLinkValidator.isSameId(person.spouseId, selected.id)) {
                val origSpouseObj = allMembers.find { FamilyLinkValidator.isSameId(it.id, person.spouseId) }
                val preservesFormer = person.maritalStatus.equals("Widowed", ignoreCase = true) ||
                    person.maritalStatus.equals("Annulled", ignoreCase = true) ||
                    person.maritalStatus.equals("Divorced", ignoreCase = true) ||
                    (origSpouseObj != null && (!origSpouseObj.isLiving || origSpouseObj.deathDate.isNotBlank()))
                val bridgeBreakReplaceSpouse = com.example.btproject2.engine.MasterClanBridgeGuard.checkEditMemberSave(
                    tree = currentTree,
                    currentMembers = allMembers,
                    originalPerson = person,
                    proposedPerson = person.copy(spouseId = selected.id, maritalStatus = "Married"),
                    preservesExSpouseAsFormer = preservesFormer
                )
                if (bridgeBreakReplaceSpouse != null) {
                    com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                        activity = this,
                        result = bridgeBreakReplaceSpouse,
                        firestoreHelper = firestoreHelper
                    )
                    return
                }
            }

            persistDraftIfNeededThen(selected, "Failed to set spouse") { persisted ->
                firestoreHelper.updateSpouse(person.id, persisted.id, "Married",
                    onSuccess = {
                        val currentUserId = authHelper.getCurrentUserId().orEmpty()
                        val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                        firestoreHelper.logActivity(
                            treeId = treeId,
                            userId = currentUserId,
                            userName = currentUserName,
                            type = "LINK",
                            description = "Linked ${person.firstName} ${person.lastName} and ${persisted.firstName} ${persisted.lastName} as spouses",
                            targetId = person.id,
                            targetName = "${person.firstName} ${person.lastName}"
                        )
                        KinTraceAlert.show(this, "Spouse set: ${persisted.firstName} ${persisted.lastName}")
                        reloadAndDisplay()
                        promptMarriageDate(person.id, persisted.id)
                    },
                    onFailure = { err -> handleMutationFailure(err, "Failed to set spouse") }
                )
            }
        }

        val defaultOpposite = if (person.gender.equals("Male", ignoreCase = true)) "Female" else "Male"
        val sheet = MemberPickerBottomSheet.newInstance(
            roleKind = MemberPickerBottomSheet.RoleKind.SPOUSE,
            treeId = person.treeId.ifBlank { treeId },
            selectedPersonId = person.spouseId,
            defaultSpouseGender = defaultOpposite
        )
        sheet.eligibilityPartition = partition
        sheet.allTreeMembers = allMembers
        sheet.draftSubjectPerson = person
        sheet.deferPersistence = true
        sheet.validateBeforeImmediateCommit = true
        sheet.candidates = partition.eligible.map { it.person }
        sheet.skipButtonLabel = if (!person.spouseId.isNullOrBlank()) "Remove Spouse" else "Cancel"
        sheet.onRecordBiologicalChildInstead = { otherPartner ->
            com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.startAddMemberActivity(
                context = this,
                result = com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.BiologicalParentSelectionResult(
                    choice = com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CoParentChoice.ANOTHER_PERSON,
                    primaryParent = person,
                    otherParent = otherPartner,
                    isAdoptive = false
                ),
                treeId = person.treeId.ifBlank { treeId },
                launcher = addChildLauncher
            )
        }
        sheet.onMemberPicked = picked@{ picked ->
            if (picked == null) {
                if (!person.spouseId.isNullOrBlank()) {
                    val bridgeBreak = com.example.btproject2.engine.MasterClanBridgeGuard.checkUnlinkSpouse(
                        tree = currentTree,
                        currentMembers = allMembers,
                        personId = person.id
                    )
                    if (bridgeBreak != null) {
                        com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                            activity = this,
                            result = bridgeBreak,
                            firestoreHelper = firestoreHelper
                        )
                        return@picked
                    }
                    firestoreHelper.updateSpouse(person.id, null, "Single",
                        onSuccess = {
                            val currentUserId = authHelper.getCurrentUserId().orEmpty()
                            val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"
                            firestoreHelper.logActivity(
                                treeId = treeId,
                                userId = currentUserId,
                                userName = currentUserName,
                                type = "LINK",
                                description = "Removed spouse link for ${person.firstName} ${person.lastName}",
                                targetId = person.id,
                                targetName = "${person.firstName} ${person.lastName}"
                            )
                            KinTraceAlert.show(this, "Spouse removed for both profiles")
                            reloadAndDisplay()
                        },
                        onFailure = { err -> handleMutationFailure(err, "Failed to remove spouse") }
                    )
                }
            } else {
                linkSpouseCandidate(picked)
            }
        }
        sheet.onQuickCreated = { created ->
            linkSpouseCandidate(created)
        }
        sheet.show(supportFragmentManager, MemberPickerBottomSheet.TAG)
    }

    /**
     * Zero-leak persistence gate: only writes a Quick-Create draft person to Cloud Firestore
     * AFTER every parent-child, co-parent, marriage, and bridge validation check has passed.
     */
    private fun persistDraftIfNeededThen(
        candidate: Person,
        actionFailureLabel: String,
        onPersisted: (Person) -> Unit
    ) {
        if (!MemberPickerBottomSheet.isDraftPersonId(candidate.id)) {
            onPersisted(candidate)
            return
        }
        firestoreHelper.addPerson(
            candidate.copy(id = ""),
            onSuccess = { savedId ->
                val saved = candidate.copy(id = savedId)
                allMembers = (allMembers.filterNot { it.id == candidate.id } + saved)
                    .distinctBy { it.id.trim().lowercase() }
                onPersisted(saved)
            },
            onFailure = { err -> handleMutationFailure(err, actionFailureLabel) }
        )
    }

    // ══════════════════════════════════════════════════════════════
    // MARRIAGE DATE PICKER (LIVE ON-THE-SPOT GUARD)
    // ══════════════════════════════════════════════════════════════

    private fun showMarriageDatePicker(person: Person) {
        showMarriageDateLiveModal(
            pid = person.id,
            spouseId = person.spouseId,
            initialDate = person.marriageDate,
            isOptionalSkip = false
        )
    }

    /**
     * Called right after a new spouse is picked — opens the live-guarded date dialog immediately
     * so the user can set a feasible marriage date or skip cleanly.
     */
    private fun promptMarriageDate(personId: String, spouseId: String) {
        showMarriageDateLiveModal(
            pid = personId,
            spouseId = spouseId,
            initialDate = "",
            isOptionalSkip = true
        )
    }

    private fun showMarriageDateLiveModal(
        pid: String,
        spouseId: String?,
        initialDate: String,
        isOptionalSkip: Boolean
    ) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_marriage_date, null, false)
        val tvTitle = dialogView.findViewById<TextView>(R.id.tvMarriageDateTitle)
        val tvDesc = dialogView.findViewById<TextView>(R.id.tvMarriageDateDesc)
        val etDate = dialogView.findViewById<EditText>(R.id.etMarriageDateInput)
        val guardDate = dialogView.findViewById<LiveFieldGuardView>(R.id.guardMarriageDateDialog)
        val btnCancel = dialogView.findViewById<Button>(R.id.btnCancelMarriageDate)
        val btnSaveDate = dialogView.findViewById<Button>(R.id.btnSaveMarriageDate)

        val p = allMembers.find { FamilyLinkValidator.isSameId(it.id, pid) } ?: currentPerson ?: Person(id = pid)
        val sp = spouseId?.let { sid -> allMembers.find { FamilyLinkValidator.isSameId(it.id, sid) } }

        tvTitle.text = if (isOptionalSkip) "Set Marriage Date (Optional)" else "Set Marriage Date"
        tvDesc.text = if (sp != null) {
            "Choose the wedding date for ${p.firstName} & ${sp.firstName}. Checked live against birth & passing records."
        } else {
            "Choose the marriage date or year. Checked live against lifespan records."
        }
        btnCancel.text = if (isOptionalSkip) "Skip" else "Cancel"

        var selectedRawDate = initialDate.trim()
        etDate.setText(if (selectedRawDate.isNotBlank()) MemberFormUiHelper.formatDisplayDate(selectedRawDate) else "")

        var wasBlocked = false
        fun validateLive(forcePulse: Boolean = false): Boolean {
            val issue = if (selectedRawDate.isBlank()) null else {
                MemberFormLiveValidator.validateMarriageDateLive(p, sp, selectedRawDate)
            }
            if (issue != null) {
                guardDate.showIssue(issue, targetFieldView = etDate, forcePulse = forcePulse) {
                    selectedRawDate = ""
                    etDate.text?.clear()
                    validateLive()
                }
            } else {
                guardDate.showVerifiedAndCollapse("Marriage Date Feasible", "Aligns with both spouses' lifespans.", etDate)
            }
            val missing = !isOptionalSkip && selectedRawDate.isBlank()
            val blocked = issue != null || missing
            LiveGuardMotionHelper.setPrimaryCtaBlocked(
                button = btnSaveDate,
                isBlocked = blocked,
                normalLabel = "Save Date",
                blockedLabel = if (issue != null) "Fix Marriage Date" else "Pick Date",
                wasBlockedBefore = wasBlocked
            )
            wasBlocked = blocked
            return issue == null && selectedRawDate.isNotBlank()
        }

        etDate.setOnClickListener {
            MemberFormUiHelper.showDateOrYearPickerDialog(
                context = this,
                title = "Marriage Date",
                initialDateRaw = selectedRawDate,
                maxToday = true
            ) { raw, display ->
                selectedRawDate = raw
                etDate.setText(display)
                validateLive()
            }
        }

        val modal = KinTraceModalDialog.Builder(this)
            .setView(dialogView)
            .create()

        validateLive(forcePulse = false)

        btnCancel.setOnClickListener { modal.dismiss() }
        btnSaveDate.setOnClickListener {
            if (selectedRawDate.isBlank()) {
                MemberFormUiHelper.showDateOrYearPickerDialog(
                    context = this,
                    title = "Marriage Date",
                    initialDateRaw = "",
                    maxToday = true
                ) { raw, display ->
                    selectedRawDate = raw
                    etDate.setText(display)
                    validateLive()
                }
                return@setOnClickListener
            }
            if (!validateLive(forcePulse = true)) return@setOnClickListener
            modal.dismiss()
            saveMarriageDateForBoth(pid, spouseId, selectedRawDate)
        }
        modal.show()
    }

    /**
     * Writes the marriage date to BOTH the person and the spouse document,
     * then reloads the UI so both profiles show the updated date.
     */
    private fun saveMarriageDateForBoth(pid: String, spouseId: String?, dateStr: String) {
        val p = currentPerson
        val sp = spouseId?.let { sid -> allMembers.find { com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.id, sid) } }
        val conflictBirth = listOfNotNull(p, sp).firstOrNull { member ->
            member.birthDate.isNotBlank() &&
                (com.example.btproject2.engine.FamilyLinkValidator.compareDatesChronologically(dateStr, member.birthDate) ?: 1) < 0
        }
        if (conflictBirth != null) {
            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                .setTitle("Invalid Marriage Date")
                .setMessage("Marriage date ($dateStr) cannot be earlier than ${conflictBirth.firstName}’s birth date (${conflictBirth.birthDate}).")
                .setPositiveButton("Understood", null)
                .show()
            return
        }

        val pName = if (p != null) "${p.firstName} ${p.lastName}".trim() else "member"
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"

        // FirestoreHelper.updateMarriageDate atomically writes both the person and active spouse records
        firestoreHelper.updateMarriageDate(pid, dateStr,
            onSuccess = {
                firestoreHelper.logActivity(
                    treeId = treeId,
                    userId = currentUserId,
                    userName = currentUserName,
                    type = "UPDATE",
                    description = "Updated marriage date ($dateStr) for $pName",
                    targetId = pid,
                    targetName = pName
                )
                reloadAndDisplay()
                KinTraceAlert.show(this, "Marriage date saved for both profiles")
            },
            onFailure = { err ->
                handleMutationFailure(err, "Failed to save marriage date")
            }
        )
    }

    private fun handleMutationFailure(error: Exception, fallbackMessage: String) {
        if (error is FirestoreHelper.ConcurrentLinkConflictException) {
            com.example.btproject2.ui.dialogs.LinkIntegrityShieldDialogs.showConcurrentConflictSheet(
                activity = this,
                message = error.message.orEmpty()
            ) { reloadAndDisplay() }
        } else {
            KinTraceAlert.show(this, fallbackMessage)
        }
    }

    // ══════════════════════════════════════════════════════════════
    // CHILDREN PICKER
    // Bug fix: after adding, calls reloadAndDisplay() so the children
    // row in the profile updates immediately without restarting the screen.
    // ══════════════════════════════════════════════════════════════

    private fun showChildrenPicker(person: Person) {
        val currentKids = allMembers.filter { it.hasAnyParent(person.id) }
        val initSelectionsById = currentKids.associate { child ->
            val relType = if (child.hasAdoptiveParent(person.id)) "Adoptive" else "Biological"
            child.id to ChildLinkingEligibilityEngine.ChildLinkSelection(
                child = child,
                relationshipType = relType
            )
        }

        val sheet = ChildPickerBottomSheet.newInstance(
            parentPerson = person,
            allMembers = allMembers,
            initialSelections = initSelectionsById.values.toList(),
            alreadyLinkedIds = initSelectionsById.keys,
            isManageMode = true
        )
        sheet.onCreateNewChildRequested = { promptAddChildChoices(person.id) }
        sheet.onSelectionConfirmed = confirm@{ selections ->
            val selectedById = selections.associateBy { it.child.id.trim() }
            val toRemove = currentKids.filter { kid ->
                selectedById.keys.none { FamilyLinkValidator.isSameId(it, kid.id) }
            }
            val toUpsert = selections.filter { sel ->
                val initEntry = initSelectionsById.entries.firstOrNull {
                    FamilyLinkValidator.isSameId(it.key, sel.child.id)
                }?.value
                initEntry == null ||
                    !initEntry.relationshipType.equals(sel.relationshipType, ignoreCase = true) ||
                    !sel.optFillMiddleName.isNullOrBlank()
            }

            if (toRemove.isEmpty() && toUpsert.isEmpty()) {
                return@confirm
            }

            if (toRemove.isNotEmpty()) {
                val bridgeBreakKids = com.example.btproject2.engine.MasterClanBridgeGuard.checkChildrenUnlink(
                    tree = currentTree,
                    currentMembers = allMembers,
                    parentId = person.id,
                    removedChildIds = toRemove.map { it.id }.toSet()
                )
                if (bridgeBreakKids != null) {
                    com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                        activity = this,
                        result = bridgeBreakKids,
                        firestoreHelper = firestoreHelper
                    )
                    return@confirm
                }
            }

            val treeMap = allMembers.associateBy { it.id }.toMutableMap()
            treeMap[person.id] = person
            val isFemaleParent = person.gender.equals("female", ignoreCase = true)
            val role = if (isFemaleParent) "mother" else "father"

            for (sel in toUpsert) {
                val baseChild = allMembers.find { FamilyLinkValidator.isSameId(it.id, sel.child.id) } ?: sel.child
                val child = if (sel.isVerifiedConsanguineousBirth) {
                    baseChild.copy(
                        isVerifiedConsanguineousBirth = true,
                        consanguineousParentageNote = sel.consanguineousParentageNote.ifBlank { baseChild.consanguineousParentageNote }
                    )
                } else {
                    baseChild
                }
                treeMap[child.id] = child
                val proposedType = if (sel.relationshipType.equals("Adoptive", ignoreCase = true)) {
                    ProposedRelationshipType.ADOPTIVE_CHILD
                } else {
                    ProposedRelationshipType.BIOLOGICAL_CHILD
                }
                val cCheck = familyService.checkProposedRelationship(
                    type = proposedType,
                    primaryPersonId = person.id,
                    secondaryPersonId = child.id,
                    tree = treeMap,
                    allowSpouseCoParent = sel.allowSpouseCoParent
                )
                if (!cCheck.isAllowed) {
                    val currentUserId = authHelper.getCurrentUserId().orEmpty()
                    firestoreHelper.addNotification(
                        NotificationHelper.createValidationConflictNotification(
                            treeId = treeId,
                            userId = currentUserId,
                            memberName = child.standardDisplayName,
                            conflictDetails = cCheck.reason
                        )
                    )
                    KinTraceModalDialog.Builder(this)
                        .setTitle("Cannot Link Child")
                        .setMessage(cCheck.reason)
                        .setPositiveButton("Understood", null)
                        .show()
                    return@confirm
                }

                val isAdoptiveLink = sel.relationshipType.equals("Adoptive", ignoreCase = true)
                val parentCheck = if (isAdoptiveLink) {
                    val eval = com.example.btproject2.engine.RelativeAdoptionRuleEngine.evaluateAdoption(
                        primaryAdopter = person,
                        child = child,
                        allPersons = allMembers,
                        expectedRole = if (isFemaleParent) "adoptive mother" else "adoptive father",
                        enforceJointSpouse = true,
                        checkSlotOccupancy = false
                    )
                    FamilyLinkValidator.ValidationResult(eval.blockingIssues)
                } else {
                    val childWithRel = if (isFemaleParent) {
                        child.copy(motherRelationshipType = sel.relationshipType)
                    } else {
                        child.copy(fatherRelationshipType = sel.relationshipType)
                    }
                    FamilyLinkValidator.validateParentChild(
                        parent = person,
                        child = childWithRel,
                        role = role,
                        allPersons = allMembers,
                        checkCoParents = !childWithRel.isVerifiedConsanguineousBirth,
                        allowConsanguineousParentageReview = childWithRel.isVerifiedConsanguineousBirth
                    )
                }
                val coParentCheck = if (isAdoptiveLink) {
                    FamilyLinkValidator.ValidationResult(emptyList())
                } else {
                    val existingOtherParentId = (if (isFemaleParent) child.fatherId else child.motherId)?.trim()
                    val existingOtherParent = if (!existingOtherParentId.isNullOrEmpty()) {
                        allMembers.find { FamilyLinkValidator.isSameId(it.id, existingOtherParentId) }
                    } else null
                    val f = if (isFemaleParent) existingOtherParent else person
                    val m = if (isFemaleParent) person else existingOtherParent
                    FamilyLinkValidator.validateCoParents(f, m, allMembers)
                }
                val ignoreVerifiedCoParents = isAdoptiveLink || child.isVerifiedConsanguineousBirth || coParentCheck.isValid

                if (!parentCheck.isValid || !ignoreVerifiedCoParents) {
                    val firstIssue = parentCheck.errors.firstOrNull() ?: coParentCheck.errors.first()
                    val currentUserId = authHelper.getCurrentUserId().orEmpty()
                    firestoreHelper.addNotification(
                        NotificationHelper.createValidationConflictNotification(
                            treeId = treeId,
                            userId = currentUserId,
                            memberName = child.standardDisplayName,
                            conflictDetails = "Child link blocked: ${firstIssue.message}"
                        )
                    )
                    KinTraceModalDialog.Builder(this)
                        .setTitle(firstIssue.title)
                        .setMessage(firstIssue.message)
                        .setPositiveButton("Understood", null)
                        .show()
                    return@confirm
                }
            }

            var operationsPending = toUpsert.size + toRemove.sumOf { child ->
                val matchesF = FamilyLinkValidator.isSameId(child.fatherId, person.id)
                val matchesM = FamilyLinkValidator.isSameId(child.motherId, person.id)
                val matchesAF = FamilyLinkValidator.isSameId(child.adoptiveFatherId, person.id)
                val matchesAM = FamilyLinkValidator.isSameId(child.adoptiveMotherId, person.id)
                ((if (matchesF) 1 else 0) + (if (matchesM) 1 else 0) + (if (matchesAF) 1 else 0) + (if (matchesAM) 1 else 0)).coerceAtLeast(1)
            }
            var concurrentConflictMsg: String? = null
            var generalErrorMsg: String? = null

            fun checkComplete(error: Exception? = null) {
                if (error is FirestoreHelper.ConcurrentLinkConflictException && concurrentConflictMsg == null) {
                    concurrentConflictMsg = error.message.orEmpty()
                } else if (error != null && generalErrorMsg == null) {
                    generalErrorMsg = error.message ?: "Failed to update a child relationship."
                }
                operationsPending--
                if (operationsPending <= 0) {
                    val conflict = concurrentConflictMsg
                    val otherErr = generalErrorMsg
                    when {
                        conflict != null -> {
                            com.example.btproject2.ui.dialogs.LinkIntegrityShieldDialogs.showConcurrentConflictSheet(
                                activity = this,
                                message = conflict
                            ) { reloadAndDisplay() }
                        }
                        otherErr != null -> {
                            KinTraceModalDialog.Builder(this)
                                .setTitle("Child Link Notice")
                                .setMessage(otherErr)
                                .setPositiveButton("Understood") { _, _ -> reloadAndDisplay() }
                                .show()
                        }
                        else -> {
                            KinTraceAlert.show(this, "Children updated successfully")
                            reloadAndDisplay()
                        }
                    }
                }
            }

            val currentUserId = authHelper.getCurrentUserId().orEmpty()
            val currentUserName = authHelper.getCurrentUser()?.displayName ?: "User"

            toRemove.forEach { child ->
                firestoreHelper.logActivity(
                    treeId = treeId,
                    userId = currentUserId,
                    userName = currentUserName,
                    type = "LINK",
                    description = "Removed ${child.standardDisplayName} as child of ${person.standardDisplayName}",
                    targetId = child.id,
                    targetName = child.standardDisplayName
                )
                val matchedFather = FamilyLinkValidator.isSameId(child.fatherId, person.id)
                val matchedMother = FamilyLinkValidator.isSameId(child.motherId, person.id)
                val matchedAdoptFather = FamilyLinkValidator.isSameId(child.adoptiveFatherId, person.id)
                val matchedAdoptMother = FamilyLinkValidator.isSameId(child.adoptiveMotherId, person.id)
                if (matchedFather) {
                    firestoreHelper.updateFather(child.id, null, onSuccess = { checkComplete() }, onFailure = { err -> checkComplete(err) })
                }
                if (matchedMother) {
                    firestoreHelper.updateMother(child.id, null, onSuccess = { checkComplete() }, onFailure = { err -> checkComplete(err) })
                }
                if (matchedAdoptFather) {
                    firestoreHelper.updateAdoptiveParent(child.id, null, isFemaleParent = false, onSuccess = { checkComplete() }, onFailure = { err -> checkComplete(err) })
                }
                if (matchedAdoptMother) {
                    firestoreHelper.updateAdoptiveParent(child.id, null, isFemaleParent = true, onSuccess = { checkComplete() }, onFailure = { err -> checkComplete(err) })
                }
                if (!matchedFather && !matchedMother && !matchedAdoptFather && !matchedAdoptMother) {
                    checkComplete()
                }
            }

            toUpsert.forEach { sel ->
                val child = allMembers.find { FamilyLinkValidator.isSameId(it.id, sel.child.id) } ?: sel.child
                val childName = child.standardDisplayName
                firestoreHelper.logActivity(
                    treeId = treeId,
                    userId = currentUserId,
                    userName = currentUserName,
                    type = "LINK",
                    description = "Linked $childName (${sel.relationshipType}) as child of ${person.standardDisplayName}",
                    targetId = child.id,
                    targetName = childName
                )
                val optFill = sel.optFillMiddleName?.trim()?.takeIf { it.isNotBlank() }
                firestoreHelper.setChildParent(
                    childId = child.id,
                    parentId = person.id,
                    parentGender = person.gender,
                    relationshipType = sel.relationshipType,
                    allowSpouseCoParent = sel.allowSpouseCoParent,
                    optFillMiddleName = optFill,
                    isVerifiedConsanguineousBirth = sel.isVerifiedConsanguineousBirth,
                    consanguineousParentageNote = sel.consanguineousParentageNote,
                    jointSpouseId = sel.jointSpouseId,
                    onSuccess = { checkComplete() },
                    onFailure = { err -> checkComplete(err) }
                )
            }
        }
        sheet.show(supportFragmentManager, ChildPickerBottomSheet.TAG)
    }

    // ══════════════════════════════════════════════════════════════
    // LINEAL CONSANGUINITY BREAKDOWN (1st to 4th Degree)
    // ══════════════════════════════════════════════════════════════

    private fun displayLinealConsanguinity(person: Person) {
        val report = linealCalculator.calculate(person, allMembers)

        renderDegreeContainer(containerDegree1, report.degree1)
        renderDegreeContainer(containerDegree2, report.degree2)
        renderDegreeContainer(containerDegree3, report.degree3)
        renderDegreeContainer(containerDegree4, report.degree4)
    }

    private fun renderDegreeContainer(
        container: LinearLayout,
        group: LinealConsanguinityCalculator.LinealDegreeGroup
    ) {
        container.removeAllViews()

        if (group.isEmpty) {
            val emptyTv = TextView(this).apply {
                text = "None recorded in this tree"
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@MemberDetailActivity, R.color.text_secondary))
                setPadding(0, 4, 0, 4)
            }
            container.addView(emptyTv)
            return
        }

        // Ascendants
        if (group.ascendants.isNotEmpty()) {
            val ascHeader = TextView(this).apply {
                text = "⬆ ${group.ascendantTitle} (${group.ascendants.size})"
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MemberDetailActivity, R.color.gold_accent))
                setPadding(0, 6, 0, 4)
            }
            container.addView(ascHeader)

            for (asc in group.ascendants) {
                container.addView(createMemberLinealRow(asc, group.ascendantTitle.removeSuffix("s")))
            }
        }

        // Descendants
        if (group.descendants.isNotEmpty()) {
            val descHeader = TextView(this).apply {
                text = "⬇ ${group.descendantTitle} (${group.descendants.size})"
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MemberDetailActivity, R.color.emerald_accent))
                setPadding(0, 6, 0, 4)
            }
            container.addView(descHeader)

            for (desc in group.descendants) {
                container.addView(createMemberLinealRow(desc, group.descendantTitle.removeSuffix("s")))
            }
        }
    }

    private fun createMemberLinealRow(relative: Person, relationLabel: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 10, 12, 10)
            setBackgroundResource(R.drawable.badge_pill_dark)
            isClickable = true
            isFocusable = true
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 4, 0, 4)
            }
            layoutParams = params

            setOnClickListener {
                val intent = Intent(this@MemberDetailActivity, MemberDetailActivity::class.java).apply {
                    putExtra("personId", relative.id)
                    putExtra("TREE_ID", treeId)
                    putExtra("treeId", treeId)
                }
                startActivity(intent)
            }
        }

        val tvName = TextView(this).apply {
            text = if (relative.standardDisplayName.isNotBlank()) relative.standardDisplayName else "${relative.firstName} ${relative.lastName}".trim()
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@MemberDetailActivity, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val tvRole = TextView(this).apply {
            val genderShort = if (relative.gender.isNotEmpty()) " · ${relative.gender}" else ""
            text = "$relationLabel$genderShort ›"
            textSize = 11f
            setTextColor(ContextCompat.getColor(this@MemberDetailActivity, R.color.gold_accent))
        }

        row.addView(tvName)
        row.addView(tvRole)
        return row
    }

    // ══════════════════════════════════════════════════════════════
    // TAGGED FAMILY MOMENTS
    // ══════════════════════════════════════════════════════════════

    private fun loadTaggedMoments(person: Person) {
        if (treeId.isBlank() || person.id.isBlank()) {
            scrollTaggedMoments.visibility = View.GONE
            tvNoTaggedMoments.visibility = View.VISIBLE
            return
        }
        firestoreHelper.getMomentsForPerson(
            treeId = treeId,
            personId = person.id,
            limit = 15,
            onSuccess = { tagged ->
                if (isFinishing || isDestroyed) return@getMomentsForPerson
                layoutTaggedMomentsStrip.removeAllViews()
                if (tagged.isEmpty()) {
                    scrollTaggedMoments.visibility = View.GONE
                    tvNoTaggedMoments.visibility = View.VISIBLE
                    return@getMomentsForPerson
                }
                scrollTaggedMoments.visibility = View.VISIBLE
                tvNoTaggedMoments.visibility = View.GONE
                val density = resources.displayMetrics.density
                val thumbPx = (86 * density).toInt()

                tagged.forEach { moment ->
                    val tile = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(0, 0, (10 * density).toInt(), 0)
                        setOnClickListener {
                            val intent = Intent(this@MemberDetailActivity, FamilyMomentsActivity::class.java).apply {
                                putExtra("TREE_ID", treeId)
                                putExtra("FOCUS_MOMENT_ID", moment.id)
                            }
                            startActivity(intent)
                        }
                    }

                    val card = androidx.cardview.widget.CardView(this).apply {
                        radius = 12f * density
                        cardElevation = 0f
                        layoutParams = LinearLayout.LayoutParams(thumbPx, thumbPx)
                    }
                    val iv = ImageView(this).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(ContextCompat.getColor(context, R.color.pillar_surface_2))
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    }
                    card.addView(iv)
                    tile.addView(card)

                    val firstPhoto = moment.photos.firstOrNull()
                    if (firstPhoto != null) {
                        val cached = com.example.btproject2.utils.MomentPhotoStorageHelper.getMemoryCachedBitmap(firstPhoto)
                        if (cached != null) {
                            iv.setImageBitmap(cached)
                        } else {
                            val pid = firstPhoto.id
                            iv.tag = pid
                            taggedMomentsExecutor.execute {
                                val bmp = com.example.btproject2.utils.MomentPhotoStorageHelper.loadBitmap(applicationContext, firstPhoto)
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed && iv.tag == pid && bmp != null) {
                                        iv.setImageBitmap(bmp)
                                    }
                                }
                            }
                        }
                    }

                    val label = TextView(this).apply {
                        text = "${moment.occasion}\n${moment.momentDateLabel.ifBlank { "Memory" }}"
                        textSize = 10.5f
                        maxLines = 2
                        setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                        layoutParams = LinearLayout.LayoutParams(thumbPx, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            topMargin = (5 * density).toInt()
                        }
                    }
                    tile.addView(label)
                    layoutTaggedMomentsStrip.addView(tile)
                }
            },
            onFailure = {
                scrollTaggedMoments.visibility = View.GONE
                tvNoTaggedMoments.visibility = View.VISIBLE
            }
        )
    }

    // ══════════════════════════════════════════════════════════════
    // TIMELINE
    // ══════════════════════════════════════════════════════════════

    private var timelineRequestSeq = 0

    private fun buildTimeline(person: Person) {
        val requestId = ++timelineRequestSeq
        layoutTimeline.removeAllViews()

        firestoreHelper.getChildren(person.id, treeId,
            onSuccess = { children ->
                if (isFinishing || isDestroyed || requestId != timelineRequestSeq) return@getChildren
                layoutTimeline.removeAllViews()
                val events = timelineGen.generate(person, allMembers, children)
                if (events.isEmpty()) {
                    addTimelineRow("—", "No events yet.")
                } else {
                    events.forEach { addTimelineRow(it.year, "${it.icon} ${it.description}") }
                }
            },
            onFailure = {
                if (isFinishing || isDestroyed || requestId != timelineRequestSeq) return@getChildren
                layoutTimeline.removeAllViews()
                val events = timelineGen.generate(person, allMembers)
                events.forEach { addTimelineRow(it.year, "${it.icon} ${it.description}") }
            }
        )
    }

    private fun addTimelineRow(year: String, description: String) {
        val row = layoutInflater.inflate(R.layout.item_timeline_event, layoutTimeline, false)
        row.findViewById<TextView>(R.id.tvYear).text      = year
        row.findViewById<TextView>(R.id.tvEventDesc).text = description
        layoutTimeline.addView(row)
    }

    private fun confirmDeletePerson() {
        val caps = com.example.btproject2.utils.TreePrivacyPolicyEngine.capabilitiesFor(effectiveRole, treePrivacy)
        if (!caps.canDeleteRelative) {
            KinTraceAlert.warning(
                this,
                "Owner Permission Required",
                if (treePrivacy.isTreeLocked) "This family tree is currently locked by its owner." else "Deleting relatives is restricted to the Tree Owner in Privacy & Access."
            )
            return
        }
        val p = currentPerson
        val targetId = p?.id?.takeIf { it.isNotBlank() } ?: personId
        if (targetId.isBlank()) {
            KinTraceAlert.show(this, "Cannot delete: Member ID not found")
            return
        }
        val bridgeBreakDelete = com.example.btproject2.engine.MasterClanBridgeGuard.checkDeleteMember(
            tree = currentTree,
            currentMembers = allMembers,
            targetPersonId = targetId
        )
        if (bridgeBreakDelete != null) {
            com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper.showBridgeBreakSheet(
                activity = this,
                result = bridgeBreakDelete,
                firestoreHelper = firestoreHelper
            )
            return
        }
        val name = if (p != null) "${p.firstName} ${p.lastName}".trim().ifEmpty { "this member" } else "this member"
        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle("⚠️ Delete Member")
            .setMessage("Are you sure you want to delete $name from the family tree?\n\n⚠️ A 10-second Undo bar will appear immediately in case of an accidental delete, and you can also restore them anytime from Recently Deleted.")
            .setPositiveButton("Delete") { _, _ ->
                firestoreHelper.deletePerson(
                    targetId,
                    onSuccess = {
                        val currentUserId = authHelper.getCurrentUserId() ?: ""
                        val currentUserName = authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() } ?: "Member"

                        firestoreHelper.logActivity(
                            treeId = treeId,
                            userId = currentUserId,
                            userName = currentUserName,
                            type = "DELETE",
                            description = "Deleted member $name from the family tree",
                            targetId = targetId,
                            targetName = name
                        )
                        firestoreHelper.logSecurityEvent(
                            treeId = treeId,
                            actorUid = currentUserId,
                            actorName = currentUserName,
                            action = "Relative Record Deleted",
                            detail = "$currentUserName deleted $name from $currentTreeName.",
                            severity = "warn"
                        )

                        // Notify Tree Owner & all Co-Owners whenever a relative is deleted
                        val recipients = linkedSetOf<String>().apply {
                            currentTree?.ownerId?.takeIf { it.isNotBlank() }?.let { add(it) }
                            currentTree?.coOwnerIds?.filter { it.isNotBlank() }?.forEach { add(it) }
                            if (isEmpty() && currentUserId.isNotBlank()) add(currentUserId)
                        }
                        recipients.forEach { ownerUid ->
                            firestoreHelper.addNotification(
                                treeId = treeId,
                                userId = ownerUid,
                                title = "Member Record Deleted",
                                message = "$currentUserName deleted $name from $currentTreeName.",
                                type = "RECORDS",
                                targetId = targetId
                            )
                        }

                        com.example.btproject2.utils.MemberDeleteUndoHelper.recordPendingUndo(targetId, name)
                        val resultData = Intent().apply {
                            putExtra("deletedPersonId", targetId)
                            putExtra(com.example.btproject2.utils.MemberDeleteUndoHelper.EXTRA_DELETED_PERSON_ID, targetId)
                            putExtra(com.example.btproject2.utils.MemberDeleteUndoHelper.EXTRA_DELETED_PERSON_NAME, name)
                        }
                        setResult(RESULT_OK, resultData)
                        finish()
                    },
                    onFailure = { err ->
                        KinTraceAlert.show(this, "Failed to delete: ${err.message}")
                    }
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun loadRoleAndPrivacy() {
        val currentUserId = authHelper.getCurrentUserId() ?: ""
        firestoreHelper.getPrivacySettings(treeId,
            onSuccess = { settings ->
                treePrivacy = settings
                applyPermissionsToUI()
                currentPerson?.let { displayPerson(it) }
            },
            onFailure = {}
        )
        firestoreHelper.getTree(treeId,
            onSuccess = { tree ->
                currentTree = tree
                currentTreeName = tree?.name ?: "Family Tree"
                if (tree == null) {
                    effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                    isOwner = false
                    isViewer = true
                    applyPermissionsToUI()
                    currentPerson?.let { displayPerson(it) }
                } else {
                    firestoreHelper.getUserMembership(currentUserId, treeId,
                        onSuccess = { member ->
                            effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.resolveEffectiveRole(
                                currentUserId = currentUserId,
                                tree = tree,
                                member = member,
                                privacy = treePrivacy,
                                networkFailed = false
                            )
                            isOwner = effectiveRole.isOwnerOrCoOwner
                            isViewer = !effectiveRole.hasEditRights
                            applyPermissionsToUI()
                            currentPerson?.let { displayPerson(it) }
                        },
                        onFailure = {
                            effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                            isOwner = false
                            isViewer = true
                            applyPermissionsToUI()
                            currentPerson?.let { displayPerson(it) }
                        }
                    )
                }
            },
            onFailure = {
                effectiveRole = com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
                isOwner = false
                isViewer = true
                applyPermissionsToUI()
                currentPerson?.let { displayPerson(it) }
            }
        )
    }

    private fun applyPermissionsToUI() {
        val caps = com.example.btproject2.utils.TreePrivacyPolicyEngine.capabilitiesFor(effectiveRole, treePrivacy)
        if (!caps.canEditProfile) {
            btnEdit.visibility = View.GONE
            btnAutoGenerate.visibility = View.GONE
            btnDeleteMember.visibility = View.GONE
            btnTopDeleteMember.visibility = View.GONE
            btnTopEditMember.visibility = View.GONE
            btnAddChildDirect.visibility = View.GONE
            btnLinkChildExisting.visibility = View.GONE
            btnDetailChangePhoto.visibility = View.GONE
            btnDetailVerifyBirthCert.visibility = View.GONE
            btnDetailAttachDoc.visibility = View.GONE
            btnDetailRecordVoice.visibility = View.GONE

            val onRestrictedClick: (String) -> Unit = { actionName ->
                ActionRestrictedDialog.newInstance(
                    treeId = treeId,
                    treeName = currentTreeName,
                    actionAttempted = actionName
                ).show(supportFragmentManager, ActionRestrictedDialog.TAG)
            }
            rowFather.setOnClickListener { onRestrictedClick("Modify Father Connection") }
            rowMother.setOnClickListener { onRestrictedClick("Modify Mother Connection") }
            rowSpouse.setOnClickListener { onRestrictedClick("Modify Spouse Connection") }
            rowChildren.setOnClickListener { onRestrictedClick("Add or Modify Children") }
            rowMarriageDate.setOnClickListener { onRestrictedClick("Modify Marriage Date") }
        } else {
            btnEdit.visibility = View.VISIBLE
            btnAutoGenerate.visibility = View.VISIBLE
            val deleteVis = if (caps.canDeleteRelative) View.VISIBLE else View.GONE
            btnDeleteMember.visibility = View.GONE
            btnTopDeleteMember.visibility = deleteVis
            btnTopEditMember.visibility = View.VISIBLE
            btnAddChildDirect.visibility = View.VISIBLE
            btnLinkChildExisting.visibility = View.VISIBLE
            btnDetailChangePhoto.visibility = View.VISIBLE
            btnDetailVerifyBirthCert.visibility = View.VISIBLE
            btnDetailAttachDoc.visibility = View.VISIBLE
            btnDetailRecordVoice.visibility = View.VISIBLE

            rowFather.setOnClickListener { currentPerson?.let { showFatherPicker(it) } }
            rowMother.setOnClickListener { currentPerson?.let { showMotherPicker(it) } }
            rowSpouse.setOnClickListener { currentPerson?.let { showSpousePicker(it) } }
            rowChildren.setOnClickListener { currentPerson?.let { showChildrenPicker(it) } }
            rowMarriageDate.setOnClickListener { currentPerson?.let { showMarriageDatePicker(it) } }
        }
    }

    /**
     * Clear Direction 1 choices when adding a child to a family member:
     * 1. Add a biological child (zero adoptive clutter)
     * 2. Add a legal adoptive child (RA 11642 legal parentage)
     * 3. Add the spouse of an existing child (In-Law: son-in-law or daughter-in-law)
     */
    private fun promptAddChildChoices(parentId: String) {
        val parent = currentPerson ?: allMembers.find { it.id == parentId }
        val parentName = parent?.standardDisplayName?.takeIf { it.isNotBlank() } ?: "this member"

        if (parent != null) {
            com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.showAddChildConnectionDialog(
                context = this,
                parent = parent,
                allMembers = allMembers,
                treeId = treeId,
                launcher = addChildLauncher,
                onAddSpouseOfExistingChild = {
                    promptSelectChildForSpouse(parentId, parentName)
                },
                onAdoptExistingRelative = { adopter ->
                    com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.openAdoptExistingRelativeSheet(
                        activity = this,
                        adopter = adopter,
                        allMembers = allMembers,
                        treeId = treeId,
                        firestoreHelper = firestoreHelper
                    ) { reloadAndDisplay() }
                }
            )
            return
        }

        val intent = Intent(this, AddMemberActivity::class.java).apply {
            putExtra("presetParentId", parentId)
            putExtra("parentId", parentId)
            putExtra(
                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.EXTRA_CHILD_MODE,
                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
            )
            putExtra("TREE_ID", treeId)
            putExtra("treeId", treeId)
        }
        addChildLauncher.launch(intent)
    }

    private fun promptSelectChildForSpouse(parentId: String, parentName: String) {
        val children = allMembers.filter {
            com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.fatherId, parentId) ||
            com.example.btproject2.engine.FamilyLinkValidator.isSameId(it.motherId, parentId) ||
            it.hasAdoptiveParent(parentId)
        }

        if (children.isEmpty()) {
            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                .setTitle("No Registered Children")
                .setMessage("$parentName does not have any children registered in the family tree yet.\n\nUnder Philippine law and genealogical rules, a son-in-law or daughter-in-law must be connected as the spouse of an existing child. They must never be connected directly as a biological child of the parent-in-law.\n\nPlease add a child to $parentName first.")
                .setPositiveButton("Add Child First") { _, _ ->
                    val parentObj = currentPerson ?: allMembers.find { it.id == parentId }
                    if (parentObj != null) {
                        com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.startBiologicalChildFlow(
                            context = this,
                            parent = parentObj,
                            allMembers = allMembers,
                            treeId = treeId,
                            launcher = addChildLauncher
                        )
                    } else {
                        val intent = Intent(this, AddMemberActivity::class.java).apply {
                            putExtra("presetParentId", parentId)
                            putExtra("parentId", parentId)
                            putExtra(
                                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.EXTRA_CHILD_MODE,
                                com.example.btproject2.utils.AddChildBiologicalParentDialogHelper.CHILD_MODE_BIOLOGICAL
                            )
                            putExtra("TREE_ID", treeId)
                            putExtra("treeId", treeId)
                        }
                        addChildLauncher.launch(intent)
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        val childNames = children.map { child ->
            val spouseNote = if (!child.spouseId.isNullOrBlank()) {
                val sp = allMembers.find { it.id == child.spouseId }
                val spName = sp?.standardDisplayName?.takeIf { it.isNotBlank() } ?: "existing spouse"
                val isWidowed = sp != null && (!sp.isLiving || sp.deathDate.isNotBlank())
                if (isWidowed) " (Widowed · Late spouse: $spName)" else " (Married to $spName)"
            } else ""
            "${child.standardDisplayName}$spouseNote"
        }.toTypedArray()

        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle("Select Existing Child of $parentName")
            .setItems(childNames) { _, which ->
                val selectedChild = children[which]
                if (!selectedChild.spouseId.isNullOrBlank()) {
                    val sp = allMembers.find { it.id == selectedChild.spouseId }
                    val isActiveMarriage = sp != null && sp.isLiving && sp.deathDate.isBlank() &&
                        selectedChild.maritalStatus.equals("Married", ignoreCase = true)
                    if (isActiveMarriage) {
                        val spName = "${sp?.firstName.orEmpty()} ${sp?.lastName.orEmpty()}".trim().ifEmpty { "another spouse" }
                        com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                            .setTitle("Child Already Married")
                            .setMessage("Unable to add this person as a spouse because one member already has an active spouse relationship.\n\n${selectedChild.firstName} ${selectedChild.lastName} is already married to $spName (Philippine Family Code Articles 35(4) and 40).")
                            .setPositiveButton("Understood", null)
                            .show()
                        return@setItems
                    }
                }

                val intent = Intent(this, AddMemberActivity::class.java).apply {
                    putExtra("presetSpouseId", selectedChild.id)
                    putExtra("isChildSpouseMode", true)
                    putExtra("inLawParentId", parentId)
                    putExtra("TREE_ID", treeId)
                    putExtra("treeId", treeId)
                }
                addChildLauncher.launch(intent)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showQuickVitalStatusDialog(person: Person) {
        if (person.isLiving) {
            val remembered = FirestoreHelper.getRememberedPassingDetails(person.id)
            val initialDate = person.deathDate.ifBlank { remembered?.first.orEmpty() }
            val initialPlace = person.deathPlace.ifBlank { remembered?.second.orEmpty() }
            val allPersons = allMembers.ifEmpty { FirestoreHelper.getCachedPersons(treeId).orEmpty() }

            LiveGuardMotionHelper.showMarkDeceasedLiveDialog(
                activity = this,
                person = person,
                allPersons = allPersons,
                initialDate = initialDate,
                initialPlace = initialPlace,
                firestoreHelper = firestoreHelper
            ) { updated ->
                currentPerson = updated
                KinTraceAlert.show(this, "Marked as Deceased")
                loadAllAndDisplay()
            }
        } else {
            // Already Deceased -> Confirm revert to Living
            val pName = "${person.firstName} ${person.lastName}".trim()
            com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                .setTitle("Mark as Living")
                .setMessage("Are you sure you want to mark $pName as Living?\n\nThe recorded date and place of passing will be cleared, and if their spouse was marked as Widowed, their status will be restored to Married.")
                .setPositiveButton("Mark Living") { dialog, _ ->
                    firestoreHelper.updateVitalStatus(
                        personId = person.id,
                        isLiving = true,
                        deathDate = "",
                        deathPlace = "",
                        onSuccess = { updated ->
                            dialog.dismiss()
                            currentPerson = updated
                            KinTraceAlert.show(this, "Marked as Living")
                            loadAllAndDisplay()
                        },
                        onFailure = { err ->
                            KinTraceAlert.show(this, "Failed to update: ${err.message}")
                        }
                    )
                }
                .setNegativeButton("Cancel") { dialog, _ -> dialog.dismiss() }
                .show()
        }
    }
}
