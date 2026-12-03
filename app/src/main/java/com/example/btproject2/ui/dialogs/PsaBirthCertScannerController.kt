package com.example.btproject2.ui.dialogs

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.btproject2.R
import com.example.btproject2.engine.PsaBirthCertificateEngine
import com.example.btproject2.models.AttachedDocument
import com.example.btproject2.ui.views.PsaCropOverlayView
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.PsaFormFieldAnimator
import com.example.btproject2.utils.PsaOfflineOcrScanner
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File

/**
 * Reusable Offline PSA Birth Certificate (Municipal Form No. 102) Controller shared globally across:
 * - AddMemberActivity (Step 1 & Step 3)
 * - EditMemberActivity (Step 1 & Step 3)
 * - MemberDetailActivity (Proof Documents & Verification Card)
 * - FamilyRecordsActivity (Member Quick Actions Sheet)
 *
 * UX Architecture:
 * - Stage A (Source Picker): Quick optional bottom sheet with RA 10173 Privacy Default ("Keep copy = OFF").
 * - Stage B (Live Offline Scanner & Result): Dedicated FULL-SCREEN dialog showing the ENTIRE
 *   vertical certificate page (`fitCenter`), full-page Archival Scan Sweep beam, 3 ticking offline
 *   steps, and honest outcome guards (Low Clarity, Wrong PSA Form 97/103/CENOMAR, Not Form 102,
 *   Partial/Redacted Name Guard, Hard Mismatch, RA 9048 Minor Clerical Typo, and Verified Match).
 */
class PsaBirthCertScannerController(
    private val activity: ComponentActivity
) {
    data class ScanRequest(
        val personIdForStorage: String,
        val treeFirstName: String = "",
        val treeLastName: String = "",
        val treeSex: String = "",
        val treeBirthDate: String = "",
        val allowRegularFileOption: Boolean = false,
        val onAttachRegularFile: (() -> Unit)? = null,
        val onCompleted: (PsaScanResult) -> Unit
    )

    data class PsaScanResult(
        val verificationStatus: String, // "VERIFIED_EXACT", "VERIFIED_TYPO_KEPT", "VERIFIED_TYPO_ADOPTED", "PARTIAL_UNVERIFIED", "NOT_FORM_102", "WRONG_PSA_FORM", "HARD_MISMATCH"
        val parsed: PsaBirthCertificateEngine.ParsedBirthCertificate,
        val isAutoFillMode: Boolean,
        val keepPhotoCopy: Boolean,
        val spellingNote: String = "",
        val adoptedFirstName: String? = null,
        val adoptedLastName: String? = null,
        val attachedDocument: AttachedDocument? = null,
        val pendingMinorTypo: PsaBirthCertificateEngine.FieldComparison? = null
    )

    private var activeRequest: ScanRequest? = null
    private var sourceSheet: BottomSheetDialog? = null
    private var fullScanDialog: Dialog? = null
    private var scanRoot: View? = null
    private var activePreviewBitmap: Bitmap? = null
    private var fullPagePreviewBitmap: Bitmap? = null
    private var keepPhotoCopy: Boolean = false
    private var pendingCameraFile: File? = null
    private var pendingCameraUri: Uri? = null
    private var beamAnimator: ObjectAnimator? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val cameraPermissionLauncher: ActivityResultLauncher<String> =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                launchCameraCapture()
            } else {
                KinTraceAlert.warning(
                    activity,
                    "Camera Permission Needed",
                    "Allow camera access to snap a birth certificate photo, or pick an existing photo/PDF from your device."
                )
            }
        }

    private val takePictureLauncher: ActivityResultLauncher<Uri> =
        activity.registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
            val uri = pendingCameraUri
            if (saved && uri != null) {
                startLiveFullScreenScan(uri, isTempCameraFile = true)
            } else {
                cleanupTempCameraFile()
            }
        }

    private val pickFileLauncher: ActivityResultLauncher<Array<String>> =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                startLiveFullScreenScan(uri, isTempCameraFile = false)
            }
        }

    fun open(request: ScanRequest) {
        activeRequest = request
        keepPhotoCopy = false // RA 10173 Privacy-First Default: OFF
        showSourcePickerSheet()
    }

    private fun showSourcePickerSheet() {
        dismissFullScanDialog()
        dismissSourceSheet()
        val req = activeRequest ?: return

        val dialog = BottomSheetDialog(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_psa_scanner, null)
        sourceSheet = dialog

        view.findViewById<View>(R.id.layoutPsaSourcePicker).visibility = View.VISIBLE
        view.findViewById<View>(R.id.layoutPsaScanningStage).visibility = View.GONE

        val tvKeepSub = view.findViewById<TextView>(R.id.tvPsaKeepCopySubtitle)
        val btnKeepToggle = view.findViewById<TextView>(R.id.btnPsaKeepCopyToggle)
        val btnCamera = view.findViewById<View>(R.id.btnPsaScanCamera)
        val btnGallery = view.findViewById<View>(R.id.btnPsaScanGalleryPdf)
        val btnRegular = view.findViewById<View>(R.id.btnPsaAttachRegularFile)
        val btnSkip = view.findViewById<View>(R.id.btnPsaSkipManual)

        fun refreshKeepToggleUi() {
            if (keepPhotoCopy) {
                btnKeepToggle.text = "ON"
                btnKeepToggle.setBackgroundResource(R.drawable.bg_passport_chip_active)
                btnKeepToggle.setTextColor(ContextCompat.getColor(activity, R.color.gold_accent))
                tvKeepSub.text = "ON · Saves copy in Proof Documents vault"
            } else {
                btnKeepToggle.text = "OFF"
                btnKeepToggle.setBackgroundResource(R.drawable.bg_passport_chip_idle)
                btnKeepToggle.setTextColor(ContextCompat.getColor(activity, R.color.text_secondary))
                tvKeepSub.text = "OFF · Reads offline, discards photo immediately"
            }
        }
        refreshKeepToggleUi()

        btnKeepToggle.setOnClickListener {
            keepPhotoCopy = !keepPhotoCopy
            refreshKeepToggleUi()
        }

        btnCamera.setOnClickListener {
            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                launchCameraCapture()
            } else {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }

        btnGallery.setOnClickListener {
            pickFileLauncher.launch(arrayOf("image/*", "application/pdf"))
        }

        if (req.allowRegularFileOption && req.onAttachRegularFile != null) {
            btnRegular.visibility = View.VISIBLE
            btnRegular.setOnClickListener {
                dismissSourceSheet()
                req.onAttachRegularFile.invoke()
            }
        } else {
            btnRegular.visibility = View.GONE
        }

        btnSkip.setOnClickListener { dismissSourceSheet() }

        dialog.setContentView(view)
        dialog.show()
    }

    private fun launchCameraCapture() {
        try {
            cleanupTempCameraFile()
            val dir = File(activity.cacheDir, "reports").apply { if (!exists()) mkdirs() }
            val tempFile = File(dir, "psa_capture_${System.currentTimeMillis()}.jpg")
            pendingCameraFile = tempFile
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", tempFile)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } catch (_: Exception) {
            KinTraceAlert.warning(
                activity,
                "Camera Unavailable",
                "Could not start camera right now. Try choosing a photo or PDF from your device instead."
            )
        }
    }

    private fun startLiveFullScreenScan(uri: Uri, isTempCameraFile: Boolean) {
        dismissSourceSheet()
        dismissFullScanDialog()
        val req = activeRequest ?: return

        val dialog = Dialog(activity, R.style.Theme_BTProject2)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LayoutInflater.from(activity).inflate(R.layout.dialog_psa_scanner_fullscreen, null)
        dialog.setContentView(root)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        dialog.setOnDismissListener {
            stopBeamAnimation()
            cleanupTempCameraFile()
            recyclePreviewBitmap()
        }
        fullScanDialog = dialog
        scanRoot = root

        root.findViewById<View>(R.id.btnPsaFullClose).setOnClickListener {
            dismissFullScanDialog()
        }
        root.findViewById<View>(R.id.cardPsaOutcome).visibility = View.GONE

        val tvKicker = root.findViewById<TextView>(R.id.tvPsaScanKicker)
        tvKicker.text = "READING OFFLINE ON DEVICE"
        tvKicker.setTextColor(ContextCompat.getColor(activity, R.color.gold_accent))
        root.findViewById<TextView>(R.id.tvPsaFullTitle).text = "PSA Birth Certificate Check"

        resetStepRows(root)
        updateStepVisuals(root, activeStage = 1)
        dialog.show()

        // Start full-page Archival Scan Sweep once laid out
        root.post { startBeamAnimation(root) }

        val scanStartMs = System.currentTimeMillis()
        PsaOfflineOcrScanner.scanUriOffline(
            context = activity,
            uri = uri,
            onStageChanged = { stage, thumb ->
                if (fullScanDialog?.isShowing != true) return@scanUriOffline
                bindPreviewThumbnail(root, thumb, dimEffect = false)
                updateStepVisuals(root, activeStage = stage)
            },
            onComplete = { execResult ->
                if (fullScanDialog?.isShowing != true) {
                    if (isTempCameraFile) cleanupTempCameraFile()
                    return@scanUriOffline
                }
                val elapsed = System.currentTimeMillis() - scanStartMs
                val minDisplayDelay = (950L - elapsed).coerceAtLeast(0L)

                mainHandler.postDelayed({
                    if (fullScanDialog?.isShowing != true) {
                        if (isTempCameraFile) cleanupTempCameraFile()
                        return@postDelayed
                    }
                    handleScanExecutionResult(root, req, uri, isTempCameraFile, execResult)
                }, minDisplayDelay)
            }
        )
    }

    private fun handleScanExecutionResult(
        root: View,
        req: ScanRequest,
        uri: Uri,
        isTempCameraFile: Boolean,
        execResult: PsaOfflineOcrScanner.ScanExecutionResult
    ) {
        when (execResult) {
            is PsaOfflineOcrScanner.ScanExecutionResult.QualityFailed -> {
                if (isTempCameraFile) cleanupTempCameraFile()
                bindPreviewThumbnail(root, execResult.previewThumbnail, dimEffect = true)
                haltBeam(root, isWarning = true)
                resetStepRows(root)
                markStepFailed(root, stepNumber = 1, isWarning = true, label = "Photo clarity check failed (blurry / dim light)")
                showOutcomeCard(
                    root = root,
                    kickerText = "LOW PHOTO CLARITY",
                    kickerColorRes = R.color.psa_warn,
                    bgRes = R.drawable.bg_psa_guard_warn,
                    tagText = "Step 1 Guard",
                    tagColorRes = R.color.psa_warn,
                    tagBgRes = R.drawable.bg_psa_pill_warn,
                    title = "Photo Is Too Blurry or Dim",
                    body = execResult.quality.plainReason.ifBlank {
                        "Move to brighter light and hold steady so the printed words are sharp, or enter Form 102 details manually instead."
                    },
                    primaryLabel = "Retake / Pick Clear",
                    secondaryLabel = "Enter Manually",
                    onPrimary = { showSourcePickerSheet() },
                    onSecondary = { dismissFullScanDialog() }
                )
            }

            is PsaOfflineOcrScanner.ScanExecutionResult.Error -> {
                if (isTempCameraFile) cleanupTempCameraFile()
                haltBeam(root, isWarning = true)
                resetStepRows(root)
                markStepFailed(root, stepNumber = 1, isWarning = true, label = "Could not read selected file")
                showOutcomeCard(
                    root = root,
                    kickerText = "UNABLE TO READ FILE",
                    kickerColorRes = R.color.psa_warn,
                    bgRes = R.drawable.bg_psa_guard_warn,
                    tagText = "Try Again",
                    tagColorRes = R.color.psa_warn,
                    tagBgRes = R.drawable.bg_psa_pill_warn,
                    title = "Could Not Read This Copy",
                    body = execResult.message,
                    primaryLabel = "Try Another Copy",
                    secondaryLabel = "Enter Manually",
                    onPrimary = { showSourcePickerSheet() },
                    onSecondary = { dismissFullScanDialog() }
                )
            }

            is PsaOfflineOcrScanner.ScanExecutionResult.Completed -> {
                bindPreviewThumbnail(root, execResult.previewThumbnail, dimEffect = false)
                val report = PsaBirthCertificateEngine.crossCheck(
                    treeFirstName = req.treeFirstName,
                    treeLastName = req.treeLastName,
                    treeSex = req.treeSex,
                    treeBirthDate = req.treeBirthDate,
                    parsed = execResult.parsed
                )

                when (report.outcome) {
                    PsaBirthCertificateEngine.MatchOutcome.WRONG_PSA_FORM -> {
                        if (isTempCameraFile) cleanupTempCameraFile()
                        haltBeam(root, isWarning = false)
                        resetStepRows(root)
                        markStepDone(root, 1)
                        markStepFailed(root, stepNumber = 2, isWarning = false, label = "Detected a different PSA form (not Form 102)")
                        showOutcomeCard(
                            root = root,
                            kickerText = "WRONG PSA DOCUMENT",
                            kickerColorRes = R.color.psa_danger,
                            bgRes = R.drawable.bg_psa_guard_danger,
                            tagText = "Wrong Form",
                            tagColorRes = R.color.psa_danger,
                            tagBgRes = R.drawable.bg_psa_pill_danger,
                            title = report.headline,
                            body = report.plainSummary,
                            primaryLabel = "Scan Birth Cert",
                            secondaryLabel = if (req.allowRegularFileOption && req.onAttachRegularFile != null) "Attach as Other Doc" else "Close",
                            onPrimary = { showSourcePickerSheet() },
                            onSecondary = {
                                dismissFullScanDialog()
                                if (req.allowRegularFileOption && req.onAttachRegularFile != null) {
                                    req.onAttachRegularFile.invoke()
                                } else {
                                    req.onCompleted(
                                        PsaScanResult(
                                            verificationStatus = "WRONG_PSA_FORM",
                                            parsed = report.parsed,
                                            isAutoFillMode = false,
                                            keepPhotoCopy = false
                                        )
                                    )
                                }
                            }
                        )
                    }

                    PsaBirthCertificateEngine.MatchOutcome.NOT_FORM_102 -> {
                        haltBeam(root, isWarning = false)
                        resetStepRows(root)
                        markStepDone(root, 1)
                        markStepFailed(root, stepNumber = 2, isWarning = false, label = "No Municipal Form No. 102 headers detected")
                        val upperRaw = execResult.rawText.uppercase()
                        val hasSecpaClue = listOf("STATISTIC", "STA TISTIC", "STAMP", "PSA", "NSO", "REPUBLIC", "CIVIL", "BREN", "PAGE 1")
                            .any { upperRaw.contains(it) }
                        showOutcomeCard(
                            root = root,
                            kickerText = "VERIFICATION STOPPED",
                            kickerColorRes = R.color.psa_danger,
                            bgRes = R.drawable.bg_psa_guard_danger,
                            tagText = "Blocked",
                            tagColorRes = R.color.psa_danger,
                            tagBgRes = R.drawable.bg_psa_pill_danger,
                            title = report.headline,
                            body = if (hasSecpaClue) {
                                "${report.plainSummary} If this is a full-page PSA sheet photographed from far away, tap \"Crop Top Half\" to zoom directly onto the Form 102 header and name."
                            } else {
                                report.plainSummary
                            },
                            primaryLabel = if (hasSecpaClue) "Crop Top Half" else "Scan Real Copy",
                            secondaryLabel = "Skip & Continue",
                            onPrimary = {
                                if (hasSecpaClue) {
                                    enterInteractiveCropMode(root, req, uri, isTempCameraFile, previousParsed = null)
                                } else {
                                    if (isTempCameraFile) cleanupTempCameraFile()
                                    showSourcePickerSheet()
                                }
                            },
                            onSecondary = {
                                if (isTempCameraFile) cleanupTempCameraFile()
                                dismissFullScanDialog()
                                req.onCompleted(
                                    PsaScanResult(
                                        verificationStatus = "NOT_FORM_102",
                                        parsed = report.parsed,
                                        isAutoFillMode = false,
                                        keepPhotoCopy = false
                                    )
                                )
                            }
                        )
                    }

                    PsaBirthCertificateEngine.MatchOutcome.PARTIAL_UNREADABLE -> {
                        haltBeam(root, isWarning = true)
                        resetStepRows(root)
                        markStepDone(root, 1)
                        markStepDone(root, 2)
                        markStepFailed(root, stepNumber = 3, isWarning = true, label = "Genuine Form 102, but Item 1 (Name) could not be read")

                        val readableSummary = report.parsed.readableFieldsSummaryLines()
                        val hasSomeReadableFields = readableSummary.isNotEmpty()
                        val canCropTopHalf = !report.parsed.nameAppearsRedacted
                        showOutcomeCard(
                            root = root,
                            kickerText = "PARTIAL READ · NOT VERIFIED",
                            kickerColorRes = R.color.psa_warn,
                            bgRes = R.drawable.bg_psa_guard_warn,
                            tagText = if (canCropTopHalf) "Needs Close-Up" else "Name Redacted",
                            tagColorRes = R.color.psa_warn,
                            tagBgRes = R.drawable.bg_psa_pill_warn,
                            title = report.headline,
                            body = if (canCropTopHalf) {
                                "${report.plainSummary} Tap \"Crop Top Half\" to zoom directly onto Items 1–3 and re-scan offline."
                            } else {
                                report.plainSummary
                            },
                            primaryLabel = if (canCropTopHalf) "Crop Top Half" else "Scan Clearer Copy",
                            secondaryLabel = if (hasSomeReadableFields) "Use Readable Fields" else "Save Self-Entered",
                            onPrimary = {
                                if (canCropTopHalf) {
                                    enterInteractiveCropMode(root, req, uri, isTempCameraFile, previousParsed = report.parsed)
                                } else {
                                    if (isTempCameraFile) cleanupTempCameraFile()
                                    showSourcePickerSheet()
                                }
                            },
                            onSecondary = {
                                if (isTempCameraFile) cleanupTempCameraFile()
                                dismissFullScanDialog()
                                req.onCompleted(
                                    PsaScanResult(
                                        verificationStatus = "PARTIAL_UNVERIFIED",
                                        parsed = report.parsed,
                                        isAutoFillMode = req.treeFirstName.isBlank() && req.treeLastName.isBlank(),
                                        keepPhotoCopy = false
                                    )
                                )
                            }
                        )
                    }

                    PsaBirthCertificateEngine.MatchOutcome.MICROFILM_CLOSEUP_NEEDED -> {
                        haltBeam(root, isWarning = true)
                        resetStepRows(root)
                        markStepDone(root, 1)
                        markStepDone(root, 2)
                        markStepFailed(root, stepNumber = 3, isWarning = true, label = "Partial match spotted · faint microfilm print")

                        val treeSummary = buildString {
                            append("${req.treeFirstName} ${req.treeLastName}".trim().ifEmpty { "Profile" })
                            if (req.treeBirthDate.isNotBlank()) append("\n${req.treeBirthDate}")
                        }
                        val certSummary = buildString {
                            append(report.parsed.childFullName.ifBlank { "Faint Microfilm Read" })
                            if (report.parsed.birthDateIso.isNotBlank()) append("\n${report.parsed.birthDateIso}")
                        }

                        showOutcomeCard(
                            root = root,
                            kickerText = "REAL FORM 102 · FAINT MICROFILM",
                            kickerColorRes = R.color.psa_warn,
                            bgRes = R.drawable.bg_psa_guard_warn,
                            tagText = "Needs Close-Up",
                            tagColorRes = R.color.psa_warn,
                            tagBgRes = R.drawable.bg_psa_pill_warn,
                            title = report.headline,
                            body = report.plainSummary,
                            leftDiffLabel = "PROFILE IN TREE",
                            leftDiffValue = treeSummary,
                            rightDiffLabel = "SCANNED MICROFILM",
                            rightDiffValue = certSummary,
                            primaryLabel = "Crop Top Half",
                            secondaryLabel = "Save Self-Entered",
                            onPrimary = {
                                enterInteractiveCropMode(root, req, uri, isTempCameraFile, previousParsed = report.parsed)
                            },
                            onSecondary = {
                                if (isTempCameraFile) cleanupTempCameraFile()
                                dismissFullScanDialog()
                                req.onCompleted(
                                    PsaScanResult(
                                        verificationStatus = "PARTIAL_UNVERIFIED",
                                        parsed = report.parsed,
                                        isAutoFillMode = false,
                                        keepPhotoCopy = false
                                    )
                                )
                            }
                        )
                    }

                    PsaBirthCertificateEngine.MatchOutcome.HARD_MISMATCH -> {
                        if (isTempCameraFile) cleanupTempCameraFile()
                        haltBeam(root, isWarning = false)
                        resetStepRows(root)
                        markStepDone(root, 1)
                        markStepDone(root, 2)
                        markStepFailed(root, stepNumber = 3, isWarning = false, label = "Core mismatch: Certificate belongs to another person")

                        val treeSummary = buildString {
                            append("${req.treeFirstName} ${req.treeLastName}".trim().ifEmpty { "Profile" })
                            if (req.treeBirthDate.isNotBlank()) append("\n${req.treeBirthDate}")
                        }
                        val certSummary = buildString {
                            append(report.parsed.childFullName.ifBlank { "Different Name" })
                            if (report.parsed.birthDateIso.isNotBlank()) append("\n${report.parsed.birthDateIso}")
                        }

                        showOutcomeCard(
                            root = root,
                            kickerText = "RECORD MISMATCH DETECTED",
                            kickerColorRes = R.color.psa_danger,
                            bgRes = R.drawable.bg_psa_guard_danger,
                            tagText = "Not Verified",
                            tagColorRes = R.color.psa_danger,
                            tagBgRes = R.drawable.bg_psa_pill_danger,
                            title = report.headline,
                            body = report.plainSummary,
                            leftDiffLabel = "PROFILE IN TREE",
                            leftDiffValue = treeSummary,
                            rightDiffLabel = "SCANNED FORM 102",
                            rightDiffValue = certSummary,
                            primaryLabel = "Scan Correct Copy",
                            secondaryLabel = "Cancel Check",
                            onPrimary = { showSourcePickerSheet() },
                            onSecondary = {
                                dismissFullScanDialog()
                                req.onCompleted(
                                    PsaScanResult(
                                        verificationStatus = "HARD_MISMATCH",
                                        parsed = report.parsed,
                                        isAutoFillMode = false,
                                        keepPhotoCopy = false
                                    )
                                )
                            }
                        )
                    }

                    PsaBirthCertificateEngine.MatchOutcome.MINOR_TYPO_REVIEW -> {
                        stopBeamAnimation()
                        root.findViewById<View>(R.id.viewPsaScanBeam).visibility = View.GONE
                        resetStepRows(root)
                        markStepDone(root, 1)
                        markStepDone(root, 2)
                        markStepFailed(root, stepNumber = 3, isWarning = true, label = "1 minor clerical spelling difference spotted")

                        val typo = report.minorTypoField!!
                        val outcomeCard = root.findViewById<View>(R.id.cardPsaOutcome)
                        showOutcomeCard(
                            root = root,
                            kickerText = "MINOR SPELLING DIFFERENCE",
                            kickerColorRes = R.color.psa_warn,
                            bgRes = R.drawable.bg_psa_guard_warn,
                            tagText = "RA 9048 Typo",
                            tagColorRes = R.color.psa_warn,
                            tagBgRes = R.drawable.bg_psa_pill_warn,
                            title = report.headline,
                            body = report.plainSummary,
                            leftDiffLabel = "IN YOUR TREE",
                            leftDiffValue = typo.treeValue,
                            rightDiffLabel = "ON PSA FORM 102",
                            rightDiffValue = typo.certValue,
                            primaryLabel = "Keep \"${typo.treeValue}\"",
                            secondaryLabel = "Use \"${typo.certValue}\"",
                            onPrimary = {
                                PsaFormFieldAnimator.animateMismatchResolve(outcomeCard) {
                                    val savedDoc = saveOptionalCopyIfEnabled(uri, req.personIdForStorage)
                                    if (isTempCameraFile) cleanupTempCameraFile()
                                    val note = PsaBirthCertificateEngine.formatClericalTypoNote(typo, report.parsed.registryNumber)
                                    dismissFullScanDialog()
                                    req.onCompleted(
                                        PsaScanResult(
                                            verificationStatus = "VERIFIED_TYPO_KEPT",
                                            parsed = report.parsed,
                                            isAutoFillMode = false,
                                            keepPhotoCopy = keepPhotoCopy && savedDoc != null,
                                            spellingNote = note,
                                            attachedDocument = savedDoc,
                                            pendingMinorTypo = typo
                                        )
                                    )
                                }
                            },
                            onSecondary = {
                                PsaFormFieldAnimator.animateMismatchResolve(outcomeCard) {
                                    val savedDoc = saveOptionalCopyIfEnabled(uri, req.personIdForStorage)
                                    if (isTempCameraFile) cleanupTempCameraFile()
                                    val adoptFirst = if (typo.fieldKey == "firstName") typo.certValue else null
                                    val adoptLast = if (typo.fieldKey == "lastName") typo.certValue else null
                                    dismissFullScanDialog()
                                    req.onCompleted(
                                        PsaScanResult(
                                            verificationStatus = "VERIFIED_TYPO_ADOPTED",
                                            parsed = report.parsed,
                                            isAutoFillMode = false,
                                            keepPhotoCopy = keepPhotoCopy && savedDoc != null,
                                            adoptedFirstName = adoptFirst,
                                            adoptedLastName = adoptLast,
                                            attachedDocument = savedDoc,
                                            pendingMinorTypo = typo
                                        )
                                    )
                                }
                            }
                        )
                    }

                    PsaBirthCertificateEngine.MatchOutcome.AUTO_FILL_READY,
                    PsaBirthCertificateEngine.MatchOutcome.VERIFIED_EXACT -> {
                        stopBeamAnimation()
                        root.findViewById<View>(R.id.viewPsaScanBeam).visibility = View.GONE
                        resetStepRows(root)
                        markStepDone(root, 1)
                        markStepDone(root, 2)
                        markStepDone(root, 3)

                        val savedDoc = saveOptionalCopyIfEnabled(uri, req.personIdForStorage)
                        if (isTempCameraFile) cleanupTempCameraFile()
                        val isAutoFill = report.outcome == PsaBirthCertificateEngine.MatchOutcome.AUTO_FILL_READY

                        mainHandler.postDelayed({
                            dismissFullScanDialog()
                            req.onCompleted(
                                PsaScanResult(
                                    verificationStatus = "VERIFIED_EXACT",
                                    parsed = report.parsed,
                                    isAutoFillMode = isAutoFill,
                                    keepPhotoCopy = keepPhotoCopy && savedDoc != null,
                                    attachedDocument = savedDoc
                                )
                            )
                        }, 360L)
                    }
                }
            }
        }
    }

    private fun enterInteractiveCropMode(
        root: View,
        req: ScanRequest,
        uri: Uri,
        isTempCameraFile: Boolean,
        previousParsed: PsaBirthCertificateEngine.ParsedBirthCertificate?
    ) {
        stopBeamAnimation()
        root.findViewById<View>(R.id.viewPsaScanBeam).visibility = View.GONE
        val iv = root.findViewById<ImageView>(R.id.ivPsaScanPreview)
        val cropOverlay = root.findViewById<PsaCropOverlayView>(R.id.psaCropOverlay)

        // Restore the full uncropped page thumbnail so the user can frame any area accurately
        val fullThumb = fullPagePreviewBitmap
        if (fullThumb != null && !fullThumb.isRecycled) {
            iv.setImageBitmap(fullThumb)
            iv.alpha = 1.0f
            root.findViewById<View>(R.id.layoutSecpaFallback).visibility = View.GONE
        }

        cropOverlay.bindToImageView(iv)
        cropOverlay.visibility = View.VISIBLE

        root.findViewById<TextView>(R.id.tvPsaFullTitle).text = "Line Up Top Half (Items 1–3)"
        resetStepRows(root)
        markStepDone(root, 1)
        updateStepVisuals(root, activeStage = 2)
        root.findViewById<TextView>(R.id.tvScanStep2).text = "Drag the gold box over Header + Child's Name & Birth Date"
        root.findViewById<TextView>(R.id.tvScanStep3).text = "Tap Scan Framed Area to zoom & read offline"

        showOutcomeCard(
            root = root,
            kickerText = "STEP 1 · FRAME IDENTITY STRIP",
            kickerColorRes = R.color.gold_accent,
            bgRes = R.drawable.bg_psa_guard_warn,
            tagText = "3× Clearer OCR",
            tagColorRes = R.color.psa_warn,
            tagBgRes = R.drawable.bg_psa_pill_warn,
            title = "Frame Header + Child's Name",
            body = "Drag or resize the gold box over Items 1–3 (Child's Name, Sex, and Date of Birth), then tap Scan Framed Area so ML Kit reads enlarged letters without outer SECPA borders.",
            primaryLabel = "Scan Framed Area",
            secondaryLabel = "Take Closer Photo",
            onPrimary = {
                val rect = cropOverlay.getNormalizedCropRect()
                cropOverlay.visibility = View.GONE
                runCroppedRescan(root, req, uri, isTempCameraFile, rect.left, rect.top, rect.right, rect.bottom, previousParsed)
            },
            onSecondary = {
                cropOverlay.visibility = View.GONE
                if (isTempCameraFile) cleanupTempCameraFile()
                showSourcePickerSheet()
            }
        )
    }

    private fun runCroppedRescan(
        root: View,
        req: ScanRequest,
        uri: Uri,
        isTempCameraFile: Boolean,
        cropLeft: Float,
        cropTop: Float,
        cropRight: Float,
        cropBottom: Float,
        previousParsed: PsaBirthCertificateEngine.ParsedBirthCertificate?
    ) {
        root.findViewById<View>(R.id.cardPsaOutcome).visibility = View.GONE
        val tvKicker = root.findViewById<TextView>(R.id.tvPsaScanKicker)
        tvKicker.text = "RE-SCANNING FRAMED AREA OFFLINE"
        tvKicker.setTextColor(ContextCompat.getColor(activity, R.color.gold_accent))
        root.findViewById<TextView>(R.id.tvPsaFullTitle).text = "PSA Birth Certificate Check"
        resetStepRows(root)
        markStepDone(root, 1)
        updateStepVisuals(root, activeStage = 2)
        root.post { startBeamAnimation(root) }

        val scanStartMs = System.currentTimeMillis()
        PsaOfflineOcrScanner.scanCroppedUriOffline(
            context = activity,
            uri = uri,
            cropNormLeft = cropLeft,
            cropNormTop = cropTop,
            cropNormRight = cropRight,
            cropNormBottom = cropBottom,
            previousParsed = previousParsed,
            onStageChanged = { stage, thumb ->
                if (fullScanDialog?.isShowing != true) return@scanCroppedUriOffline
                bindPreviewThumbnail(root, thumb, dimEffect = false, saveAsFullPage = false)
                updateStepVisuals(root, activeStage = stage)
            },
            onComplete = { execResult ->
                if (fullScanDialog?.isShowing != true) {
                    if (isTempCameraFile) cleanupTempCameraFile()
                    return@scanCroppedUriOffline
                }
                val elapsed = System.currentTimeMillis() - scanStartMs
                val minDisplayDelay = (750L - elapsed).coerceAtLeast(0L)
                mainHandler.postDelayed({
                    if (fullScanDialog?.isShowing != true) {
                        if (isTempCameraFile) cleanupTempCameraFile()
                        return@postDelayed
                    }
                    handleScanExecutionResult(root, req, uri, isTempCameraFile, execResult)
                }, minDisplayDelay)
            }
        )
    }

    private fun saveOptionalCopyIfEnabled(uri: Uri, personId: String): AttachedDocument? {
        if (!keepPhotoCopy) return null
        return DocumentHelper.saveDocumentToInternal(
            context = activity,
            uri = uri,
            personId = personId.ifBlank { "temp_${System.currentTimeMillis()}" },
            customCategory = "Birth Certificate"
        )
    }

    private fun bindPreviewThumbnail(root: View, thumb: Bitmap?, dimEffect: Boolean, saveAsFullPage: Boolean = true) {
        val iv = root.findViewById<ImageView>(R.id.ivPsaScanPreview)
        val fallback = root.findViewById<View>(R.id.layoutSecpaFallback)
        if (thumb != null && !thumb.isRecycled) {
            if (saveAsFullPage && fullPagePreviewBitmap == null) {
                fullPagePreviewBitmap = thumb
            }
            if (activePreviewBitmap !== thumb) {
                if (activePreviewBitmap !== fullPagePreviewBitmap) {
                    try { activePreviewBitmap?.takeIf { !it.isRecycled }?.recycle() } catch (_: Exception) {}
                }
                activePreviewBitmap = thumb
            }
            iv.setImageBitmap(thumb)
            iv.alpha = if (dimEffect) 0.58f else 1.0f
            fallback.visibility = View.GONE
        } else if (activePreviewBitmap != null && !activePreviewBitmap!!.isRecycled) {
            iv.setImageBitmap(activePreviewBitmap)
            iv.alpha = if (dimEffect) 0.58f else 1.0f
            fallback.visibility = View.GONE
        } else {
            iv.setImageDrawable(null)
            fallback.visibility = View.VISIBLE
        }
    }

    private fun startBeamAnimation(root: View) {
        stopBeamAnimation()
        val beam = root.findViewById<View>(R.id.viewPsaScanBeam)
        val frame = root.findViewById<View>(R.id.framePsaPreviewBox)
        val density = activity.resources.displayMetrics.density
        beam.visibility = View.VISIBLE
        beam.setBackgroundResource(R.drawable.bg_psa_scan_beam)
        beam.layoutParams = beam.layoutParams.apply {
            height = (34f * density).toInt()
        }
        val travel = frame.height.toFloat().coerceAtLeast(320f * density)
        beamAnimator = ObjectAnimator.ofFloat(beam, View.TRANSLATION_Y, -34f * density, travel).apply {
            duration = 1250L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun haltBeam(root: View, isWarning: Boolean) {
        stopBeamAnimation()
        val beam = root.findViewById<View>(R.id.viewPsaScanBeam)
        val frame = root.findViewById<View>(R.id.framePsaPreviewBox)
        val density = activity.resources.displayMetrics.density
        beam.visibility = View.VISIBLE
        beam.layoutParams = beam.layoutParams.apply {
            height = (3f * density).toInt()
        }
        beam.setBackgroundColor(ContextCompat.getColor(activity, if (isWarning) R.color.psa_warn else R.color.psa_danger))
        val midY = (frame.height * 0.48f).coerceAtLeast(145f * density)
        beam.translationY = midY
        PsaFormFieldAnimator.animateGentleShake(frame)
    }

    private fun stopBeamAnimation() {
        beamAnimator?.cancel()
        beamAnimator = null
    }

    private fun resetStepRows(root: View) {
        val labels = listOf(
            R.id.tvScanStep1 to "Checking photo clarity & SECPA paper contrast",
            R.id.tvScanStep2 to "Detecting Municipal Form No. 102 landmarks",
            R.id.tvScanStep3 to "Extracting & cross-checking child & parent fields offline"
        )
        val dots = listOf(R.id.tvScanDot1, R.id.tvScanDot2, R.id.tvScanDot3)
        val hintColor = ContextCompat.getColor(activity, R.color.text_hint)
        labels.forEachIndexed { idx, (tvId, text) ->
            val tv = root.findViewById<TextView>(tvId)
            tv.text = text
            tv.setTextColor(hintColor)
            val dot = root.findViewById<TextView>(dots[idx])
            dot.text = "${idx + 1}"
            dot.setTextColor(hintColor)
            dot.setBackgroundResource(R.drawable.bg_passport_chip_idle)
        }
    }

    private fun updateStepVisuals(root: View, activeStage: Int) {
        for (i in 1..3) {
            if (i < activeStage) {
                markStepDone(root, i)
            } else if (i == activeStage) {
                val (dotId, tvId) = stepIds(i)
                val dot = root.findViewById<TextView>(dotId)
                val tv = root.findViewById<TextView>(tvId)
                dot.text = "$i"
                dot.setBackgroundResource(R.drawable.bg_passport_chip_active)
                dot.setTextColor(ContextCompat.getColor(activity, R.color.gold_accent))
                tv.setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
            }
        }
    }

    private fun markStepDone(root: View, stepNumber: Int) {
        val (dotId, tvId) = stepIds(stepNumber)
        val sage = ContextCompat.getColor(activity, R.color.psa_sage)
        val dot = root.findViewById<TextView>(dotId)
        val tv = root.findViewById<TextView>(tvId)
        dot.text = "✓"
        dot.setTextColor(sage)
        dot.setBackgroundResource(R.drawable.bg_psa_pill_sage)
        tv.setTextColor(sage)
    }

    private fun markStepFailed(root: View, stepNumber: Int, isWarning: Boolean, label: String) {
        val (dotId, tvId) = stepIds(stepNumber)
        val color = ContextCompat.getColor(activity, if (isWarning) R.color.psa_warn else R.color.psa_danger)
        val dot = root.findViewById<TextView>(dotId)
        val tv = root.findViewById<TextView>(tvId)
        dot.text = if (isWarning) "!" else "✕"
        dot.setTextColor(color)
        dot.setBackgroundResource(if (isWarning) R.drawable.bg_psa_pill_warn else R.drawable.bg_psa_pill_danger)
        tv.text = label
        tv.setTextColor(color)
    }

    private fun stepIds(step: Int): Pair<Int, Int> = when (step) {
        1 -> R.id.tvScanDot1 to R.id.tvScanStep1
        2 -> R.id.tvScanDot2 to R.id.tvScanStep2
        else -> R.id.tvScanDot3 to R.id.tvScanStep3
    }

    private fun showOutcomeCard(
        root: View,
        kickerText: String,
        kickerColorRes: Int,
        bgRes: Int,
        tagText: String,
        tagColorRes: Int,
        tagBgRes: Int,
        title: String,
        body: String,
        leftDiffLabel: String? = null,
        leftDiffValue: String? = null,
        rightDiffLabel: String? = null,
        rightDiffValue: String? = null,
        primaryLabel: String,
        secondaryLabel: String,
        onPrimary: () -> Unit,
        onSecondary: () -> Unit
    ) {
        val tvKicker = root.findViewById<TextView>(R.id.tvPsaScanKicker)
        tvKicker.text = kickerText
        tvKicker.setTextColor(ContextCompat.getColor(activity, kickerColorRes))

        val card = root.findViewById<View>(R.id.cardPsaOutcome)
        card.setBackgroundResource(bgRes)
        card.visibility = View.VISIBLE
        PsaFormFieldAnimator.animateCardEntrance(card)

        root.findViewById<TextView>(R.id.tvOutcomeTitle).text = title
        val tvTag = root.findViewById<TextView>(R.id.tvOutcomeTag)
        tvTag.text = tagText
        tvTag.setTextColor(ContextCompat.getColor(activity, tagColorRes))
        tvTag.setBackgroundResource(tagBgRes)

        root.findViewById<TextView>(R.id.tvOutcomeBody).text = body

        val diffRow = root.findViewById<View>(R.id.layoutOutcomeDiffPair)
        if (!leftDiffValue.isNullOrBlank() && !rightDiffValue.isNullOrBlank()) {
            diffRow.visibility = View.VISIBLE
            root.findViewById<TextView>(R.id.tvDiffLeftLabel).text = leftDiffLabel ?: "IN YOUR TREE"
            root.findViewById<TextView>(R.id.tvDiffLeftValue).text = leftDiffValue
            root.findViewById<TextView>(R.id.tvDiffRightLabel).text = rightDiffLabel ?: "ON PSA FORM 102"
            root.findViewById<TextView>(R.id.tvDiffRightValue).text = rightDiffValue
        } else {
            diffRow.visibility = View.GONE
        }

        val btnPrimary = root.findViewById<TextView>(R.id.btnOutcomePrimary)
        val btnSecondary = root.findViewById<TextView>(R.id.btnOutcomeSecondary)
        btnPrimary.text = primaryLabel
        btnSecondary.text = secondaryLabel
        btnPrimary.setOnClickListener { onPrimary() }
        btnSecondary.setOnClickListener { onSecondary() }
    }

    private fun cleanupTempCameraFile() {
        try {
            pendingCameraFile?.takeIf { it.exists() }?.delete()
        } catch (_: Exception) {
        }
        pendingCameraFile = null
        pendingCameraUri = null
    }

    private fun recyclePreviewBitmap() {
        try {
            if (activePreviewBitmap != null && activePreviewBitmap !== fullPagePreviewBitmap) {
                activePreviewBitmap?.takeIf { !it.isRecycled }?.recycle()
            }
        } catch (_: Exception) {
        }
        try {
            fullPagePreviewBitmap?.takeIf { !it.isRecycled }?.recycle()
        } catch (_: Exception) {
        }
        activePreviewBitmap = null
        fullPagePreviewBitmap = null
    }

    private fun dismissSourceSheet() {
        try {
            sourceSheet?.dismiss()
        } catch (_: Exception) {
        }
        sourceSheet = null
    }

    private fun dismissFullScanDialog() {
        stopBeamAnimation()
        try {
            fullScanDialog?.dismiss()
        } catch (_: Exception) {
        }
        fullScanDialog = null
        scanRoot = null
    }
}
