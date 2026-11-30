package com.example.btproject2.ui.dialogs

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.XenditPaymentEngine
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * HeritagePassBottomSheetDialog (Concept 1 — Editorial Heritage Folio):
 * Express GCash checkout bottom sheet for:
 * - Tier 1: KinTrace Heritage Pass (₱99.00 one-time lifetime license)
 * - Tier 2: Clan Expansion Pack (₱50.00 storage booster)
 *
 * Hardened with:
 * - Atomic single-use Firestore transaction lock (heritage_orders/{externalId})
 * - Owner / Co-Owner stewardship guard
 * - Automatic payment verification on resume from browser
 * - Expired/failed invoice recovery state
 * - Saved cloud receipt display for already-upgraded trees
 * - Sandbox-only demo verification gate
 */
class HeritagePassBottomSheetDialog : BottomSheetDialogFragment() {

    private var treeId: String = ""
    private var treeName: String = ""
    private var currentQuota: Int = FamilyTree.DEFAULT_FREEMIUM_QUOTA
    private var currentCount: Int = 0
    private var isPremium: Boolean = false

    var onPassUnlocked: ((newQuota: Int) -> Unit)? = null

    private lateinit var firestoreHelper: FirestoreHelper
    private lateinit var authHelper: AuthHelper

    // State containers
    private lateinit var layoutPassInitial: LinearLayout
    private lateinit var layoutPassLoading: LinearLayout
    private lateinit var layoutPassWaiting: LinearLayout
    private lateinit var layoutPassExpired: LinearLayout
    private lateinit var layoutPassSuccess: LinearLayout

    // Header & Offer views
    private lateinit var tvPassSheetTitle: TextView
    private lateinit var tvPassSheetSubtitle: TextView
    private lateinit var layoutSavedReceiptStrip: LinearLayout
    private lateinit var tvSavedReceiptRef: TextView
    private lateinit var tvClanName: TextView
    private lateinit var tvCurrentQuotaPill: TextView
    private lateinit var pbCapacityJump: ProgressBar
    private lateinit var tvTargetCapacity: TextView
    private lateinit var tvPerksKicker: TextView

    private lateinit var layoutPerkRow4: LinearLayout
    private lateinit var ivPerk1: ImageView
    private lateinit var tvPerk1Title: TextView
    private lateinit var tvPerk1Desc: TextView
    private lateinit var ivPerk2: ImageView
    private lateinit var tvPerk2Title: TextView
    private lateinit var tvPerk2Desc: TextView
    private lateinit var ivPerk3: ImageView
    private lateinit var tvPerk3Title: TextView
    private lateinit var tvPerk3Desc: TextView
    private lateinit var ivPerk4: ImageView
    private lateinit var tvPerk4Title: TextView
    private lateinit var tvPerk4Desc: TextView

    private lateinit var tvPriceTitle: TextView
    private lateinit var tvPriceSubtitle: TextView
    private lateinit var tvPriceAmount: TextView
    private lateinit var btnPayGcash: View
    private lateinit var tvPayGcashLabel: TextView
    private lateinit var layoutSandboxGate: LinearLayout
    private lateinit var btnFastSandboxPay: TextView

    // Loading / Waiting / Expired / Success views
    private lateinit var tvPassLoadingTitle: TextView
    private lateinit var tvPassLoadingStatus: TextView
    private lateinit var tvWaitingSubtitle: TextView
    private lateinit var tvWaitingRef: TextView
    private lateinit var btnCheckPaymentStatus: View
    private lateinit var btnReopenCheckout: View
    private lateinit var layoutWaitingSandboxGate: LinearLayout
    private lateinit var btnWaitingFastPay: TextView

    private lateinit var tvExpiredTitle: TextView
    private lateinit var tvExpiredSubtitle: TextView
    private lateinit var btnCreateFreshCheckout: View
    private lateinit var btnExpiredBack: TextView

    private lateinit var tvSuccessTitle: TextView
    private lateinit var tvSuccessDetails: TextView
    private lateinit var tvSuccessRef: TextView
    private lateinit var btnDoneSuccess: TextView

    private var activeInvoice: XenditPaymentEngine.XenditInvoice? = null
    private var currentState: State = State.INITIAL
    private var isCheckingStatus: Boolean = false
    private var launchedExternalCheckout: Boolean = false

    companion object {
        private const val ARG_TREE_ID = "arg_tree_id"
        private const val ARG_TREE_NAME = "arg_tree_name"
        private const val ARG_CURRENT_QUOTA = "arg_current_quota"
        private const val ARG_CURRENT_COUNT = "arg_current_count"
        private const val ARG_IS_PREMIUM = "arg_is_premium"

        fun newInstance(
            treeId: String,
            treeName: String,
            currentQuota: Int = FamilyTree.DEFAULT_FREEMIUM_QUOTA,
            currentCount: Int = 0,
            isPremium: Boolean = false
        ): HeritagePassBottomSheetDialog {
            val dialog = HeritagePassBottomSheetDialog()
            val args = Bundle().apply {
                putString(ARG_TREE_ID, treeId)
                putString(ARG_TREE_NAME, treeName)
                putInt(ARG_CURRENT_QUOTA, currentQuota)
                putInt(ARG_CURRENT_COUNT, currentCount)
                putBoolean(ARG_IS_PREMIUM, isPremium)
            }
            dialog.arguments = args
            return dialog
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        treeId = arguments?.getString(ARG_TREE_ID).orEmpty()
        treeName = arguments?.getString(ARG_TREE_NAME).orEmpty()
        currentQuota = arguments?.getInt(ARG_CURRENT_QUOTA, FamilyTree.DEFAULT_FREEMIUM_QUOTA)
            ?: FamilyTree.DEFAULT_FREEMIUM_QUOTA
        currentCount = arguments?.getInt(ARG_CURRENT_COUNT, 0) ?: 0
        isPremium = arguments?.getBoolean(ARG_IS_PREMIUM, false) ?: false

        firestoreHelper = FirestoreHelper()
        authHelper = AuthHelper()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.layout_heritage_pass_sheet, container, false)
    }

    override fun onStart() {
        super.onStart()
        val sheetDialog = dialog as? BottomSheetDialog ?: return
        val bottomSheet = sheetDialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        bottomSheet?.let { sheet ->
            sheet.setBackgroundColor(Color.TRANSPARENT)
            val behavior = BottomSheetBehavior.from(sheet)
            behavior.skipCollapsed = true
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        bindViews(view)
        setupContent()
        setupListeners()
        if (isPremium) {
            loadSavedReceipt()
        }
    }

    override fun onResume() {
        super.onResume()
        // Automatically verify payment when returning from GCash / browser checkout
        if (currentState == State.WAITING && launchedExternalCheckout && activeInvoice != null && !isCheckingStatus) {
            launchedExternalCheckout = false
            verifyPaymentStatus(isAutomaticResumeCheck = true)
        }
    }

    private fun bindViews(view: View) {
        layoutPassInitial = view.findViewById(R.id.layoutPassInitial)
        layoutPassLoading = view.findViewById(R.id.layoutPassLoading)
        layoutPassWaiting = view.findViewById(R.id.layoutPassWaiting)
        layoutPassExpired = view.findViewById(R.id.layoutPassExpired)
        layoutPassSuccess = view.findViewById(R.id.layoutPassSuccess)

        tvPassSheetTitle = view.findViewById(R.id.tvPassSheetTitle)
        tvPassSheetSubtitle = view.findViewById(R.id.tvPassSheetSubtitle)
        layoutSavedReceiptStrip = view.findViewById(R.id.layoutSavedReceiptStrip)
        tvSavedReceiptRef = view.findViewById(R.id.tvSavedReceiptRef)
        tvClanName = view.findViewById(R.id.tvClanName)
        tvCurrentQuotaPill = view.findViewById(R.id.tvCurrentQuotaPill)
        pbCapacityJump = view.findViewById(R.id.pbCapacityJump)
        tvTargetCapacity = view.findViewById(R.id.tvTargetCapacity)
        tvPerksKicker = view.findViewById(R.id.tvPerksKicker)

        layoutPerkRow4 = view.findViewById(R.id.layoutPerkRow4)
        ivPerk1 = view.findViewById(R.id.ivPerk1)
        tvPerk1Title = view.findViewById(R.id.tvPerk1Title)
        tvPerk1Desc = view.findViewById(R.id.tvPerk1Desc)
        ivPerk2 = view.findViewById(R.id.ivPerk2)
        tvPerk2Title = view.findViewById(R.id.tvPerk2Title)
        tvPerk2Desc = view.findViewById(R.id.tvPerk2Desc)
        ivPerk3 = view.findViewById(R.id.ivPerk3)
        tvPerk3Title = view.findViewById(R.id.tvPerk3Title)
        tvPerk3Desc = view.findViewById(R.id.tvPerk3Desc)
        ivPerk4 = view.findViewById(R.id.ivPerk4)
        tvPerk4Title = view.findViewById(R.id.tvPerk4Title)
        tvPerk4Desc = view.findViewById(R.id.tvPerk4Desc)

        tvPriceTitle = view.findViewById(R.id.tvPriceTitle)
        tvPriceSubtitle = view.findViewById(R.id.tvPriceSubtitle)
        tvPriceAmount = view.findViewById(R.id.tvPriceAmount)
        btnPayGcash = view.findViewById(R.id.btnPayGcash)
        tvPayGcashLabel = view.findViewById(R.id.tvPayGcashLabel)
        layoutSandboxGate = view.findViewById(R.id.layoutSandboxGate)
        btnFastSandboxPay = view.findViewById(R.id.btnFastSandboxPay)

        tvPassLoadingTitle = view.findViewById(R.id.tvPassLoadingTitle)
        tvPassLoadingStatus = view.findViewById(R.id.tvPassLoadingStatus)
        tvWaitingSubtitle = view.findViewById(R.id.tvWaitingSubtitle)
        tvWaitingRef = view.findViewById(R.id.tvWaitingRef)
        btnCheckPaymentStatus = view.findViewById(R.id.btnCheckPaymentStatus)
        btnReopenCheckout = view.findViewById(R.id.btnReopenCheckout)
        layoutWaitingSandboxGate = view.findViewById(R.id.layoutWaitingSandboxGate)
        btnWaitingFastPay = view.findViewById(R.id.btnWaitingFastPay)

        tvExpiredTitle = view.findViewById(R.id.tvExpiredTitle)
        tvExpiredSubtitle = view.findViewById(R.id.tvExpiredSubtitle)
        btnCreateFreshCheckout = view.findViewById(R.id.btnCreateFreshCheckout)
        btnExpiredBack = view.findViewById(R.id.btnExpiredBack)

        tvSuccessTitle = view.findViewById(R.id.tvSuccessTitle)
        tvSuccessDetails = view.findViewById(R.id.tvSuccessDetails)
        tvSuccessRef = view.findViewById(R.id.tvSuccessRef)
        btnDoneSuccess = view.findViewById(R.id.btnDoneSuccess)

        view.findViewById<View>(R.id.btnPassSheetClose).setOnClickListener {
            dismiss()
        }
    }

    private fun setupContent() {
        val displayClanName = treeName.ifBlank { "Family Tree" }
        tvClanName.text = displayClanName

        // Gate sandbox demo links strictly to Sandbox/Debug builds
        val sandboxVisibility = if (XenditPaymentEngine.isSandboxMode) View.VISIBLE else View.GONE
        layoutSandboxGate.visibility = sandboxVisibility
        layoutWaitingSandboxGate.visibility = sandboxVisibility

        if (!isPremium) {
            // Tier 1: One-Time Lifetime Heritage Pass (₱99.00)
            val nextCap = when {
                currentQuota < 200 -> 200
                currentQuota < 500 -> 500
                else -> currentQuota + FamilyTree.EXPANSION_STEP
            }
            val addedSlots = (nextCap - currentQuota).coerceAtLeast(FamilyTree.EXPANSION_STEP)
            val progressPct = ((currentQuota.toFloat() / nextCap.coerceAtLeast(1).toFloat()) * 100f)
                .toInt().coerceIn(15, 85)

            tvPassSheetTitle.text = "KinTrace Heritage Pass"
            tvPassSheetSubtitle.text = "One-time lifetime upgrade · $displayClanName"
            layoutSavedReceiptStrip.visibility = View.GONE
            tvCurrentQuotaPill.text = "$currentQuota → $nextCap CAP"
            pbCapacityJump.progress = progressPct
            tvTargetCapacity.text = "Adds +$addedSlots member slots & 300 Family Moments immediately"

            tvPerksKicker.text = "WHAT UNLOCKS IMMEDIATELY"
            ivPerk1.setImageResource(R.drawable.ic_pillar_users)
            tvPerk1Title.text = "$nextCap Family Member Capacity"
            tvPerk1Desc.text = "Adds +$addedSlots slots immediately—no admin queue."

            ivPerk2.setImageResource(R.drawable.ic_kt_photo)
            tvPerk2Title.text = "300 Family Moments & Multi-Photo"
            tvPerk2Desc.text = "Up from 15 posts, with up to 3 photos per memory."

            ivPerk3.setImageResource(R.drawable.ic_rec_voices)
            tvPerk3Title.text = "Unlimited Voice Time Capsules"
            tvPerk3Desc.text = "Preserve oral history recordings for every ancestor."

            layoutPerkRow4.visibility = View.VISIBLE
            ivPerk4.setImageResource(R.drawable.ic_doc_minimal)
            tvPerk4Title.text = "300 DPI Heirloom PDF & Wall Charts"
            tvPerk4Desc.text = "Print-ready books and full clan fan charts."

            tvPriceTitle.text = "One-time lifetime fee"
            tvPriceSubtitle.text = "Official GCash checkout · No subscription"
            tvPriceAmount.text = "₱99.00"
            tvPayGcashLabel.text = "Pay ₱99.00 with GCash"
        } else {
            // Tier 2: Clan Expansion Pack (₱50.00)
            val nextCap = currentQuota + FamilyTree.EXPANSION_STEP
            val progressPct = ((currentQuota.toFloat() / nextCap.coerceAtLeast(1).toFloat()) * 100f)
                .toInt().coerceIn(25, 85)

            tvPassSheetTitle.text = "Clan Expansion Pack"
            tvPassSheetSubtitle.text = "Storage add-on · $displayClanName"
            layoutSavedReceiptStrip.visibility = View.VISIBLE
            tvSavedReceiptRef.text = "Ref · Verified"
            tvCurrentQuotaPill.text = "$currentQuota → $nextCap CAP"
            pbCapacityJump.progress = progressPct
            tvTargetCapacity.text = "Adds another +150 member slots & +300 Family Moments"

            tvPerksKicker.text = "EXPANSION PACK INCLUDED"
            ivPerk1.setImageResource(R.drawable.ic_pillar_users)
            tvPerk1Title.text = "+150 Additional Member Slots"
            tvPerk1Desc.text = "Expands $displayClanName immediately from $currentQuota to $nextCap."

            ivPerk2.setImageResource(R.drawable.ic_kt_photo)
            tvPerk2Title.text = "+300 Additional Family Moments"
            tvPerk2Desc.text = "Adds 300 more shared photo memories to your clan journal."

            ivPerk3.setImageResource(R.drawable.ic_pillar_shield)
            tvPerk3Title.text = "All Lifetime Perks Retained"
            tvPerk3Desc.text = "Unlimited audio stories, 300 DPI exports & VIP badge stay active."

            layoutPerkRow4.visibility = View.GONE

            tvPriceTitle.text = "One-time expansion pack"
            tvPriceSubtitle.text = "Heritage Pass stays active permanently"
            tvPriceAmount.text = "₱50.00"
            tvPayGcashLabel.text = "Pay ₱50.00 with GCash"
        }

        showState(State.INITIAL)
    }

    private fun loadSavedReceipt() {
        firestoreHelper.getLatestHeritageReceipt(
            treeId = treeId,
            onSuccess = { receipt ->
                if (!isAdded || isDetached) return@getLatestHeritageReceipt
                val ref = receipt?.orderId?.takeIf { it.isNotBlank() } ?: return@getLatestHeritageReceipt
                val shortRef = if (ref.length > 18) ref.take(18) else ref
                tvSavedReceiptRef.text = "Ref · $shortRef"
                layoutSavedReceiptStrip.visibility = View.VISIBLE
            }
        )
    }

    private fun setupListeners() {
        btnPayGcash.setOnClickListener {
            initiateGcashPayment()
        }

        btnFastSandboxPay.setOnClickListener {
            simulateSandboxPayment()
        }

        btnWaitingFastPay.setOnClickListener {
            simulateSandboxPayment()
        }

        btnCheckPaymentStatus.setOnClickListener {
            verifyPaymentStatus(isAutomaticResumeCheck = false)
        }

        btnReopenCheckout.setOnClickListener {
            activeInvoice?.invoiceUrl?.let { url ->
                if (url.isNotBlank()) {
                    launchedExternalCheckout = true
                    openBrowserUrl(url)
                }
            }
        }

        btnCreateFreshCheckout.setOnClickListener {
            activeInvoice = null
            initiateGcashPayment()
        }

        btnExpiredBack.setOnClickListener {
            activeInvoice = null
            showState(State.INITIAL)
        }

        btnDoneSuccess.setOnClickListener {
            dismiss()
        }
    }

    private fun verifyStewardshipThen(onAuthorized: () -> Unit) {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (treeId.isBlank() || uid.isBlank()) {
            showSheetWarning("Access Required", "Please sign in to an active family tree before upgrading.")
            return
        }
        firestoreHelper.getTree(
            treeId = treeId,
            onSuccess = { tree ->
                if (!isAdded || isDetached) return@getTree
                if (tree != null && !tree.isOwnedBy(uid)) {
                    showState(State.INITIAL)
                    showSheetSecurity(
                        "Steward Access Required",
                        "Only the tree Owner or Co-Owner can purchase a Heritage Pass or Expansion Pack for this family tree."
                    )
                } else {
                    onAuthorized()
                }
            },
            onFailure = { err ->
                if (!isAdded || isDetached) return@getTree
                showState(State.INITIAL)
                showSheetWarning("Connection Error", err.localizedMessage ?: "Could not verify tree stewardship.")
            }
        )
    }

    private fun initiateGcashPayment() {
        if (treeId.isBlank()) {
            showSheetWarning("Invalid Tree", "Could not identify the active family tree.")
            return
        }

        val displayClanName = treeName.ifBlank { "Family Tree" }
        showState(State.LOADING)
        tvPassLoadingTitle.text = "Connecting to GCash"
        tvPassLoadingStatus.text = "Verifying stewardship & creating a locked Xendit GCash invoice for $displayClanName…"

        verifyStewardshipThen {
            val userEmail = authHelper.getCurrentUser()?.email.orEmpty()
            val product = if (isPremium) {
                XenditPaymentEngine.ProductType.CLAN_BOOSTER
            } else {
                XenditPaymentEngine.ProductType.HERITAGE_PASS
            }

            XenditPaymentEngine.createGcashInvoice(
                treeId = treeId,
                treeName = displayClanName,
                userEmail = userEmail,
                productType = product,
                onSuccess = { invoice ->
                    if (!isAdded || isDetached) return@createGcashInvoice
                    activeInvoice = invoice
                    launchedExternalCheckout = true

                    val priceFormatted = if (product == XenditPaymentEngine.ProductType.HERITAGE_PASS) "₱99.00" else "₱50.00"
                    tvWaitingSubtitle.text = "Authorize $priceFormatted in your browser. Returning to KinTrace checks and unlocks automatically."
                    tvWaitingRef.text = "Ref · ${invoice.externalId}"
                    showState(State.WAITING)

                    openBrowserUrl(invoice.invoiceUrl)
                },
                onError = { err ->
                    if (!isAdded || isDetached) return@createGcashInvoice
                    showState(State.INITIAL)
                    showSheetWarning("Payment Gateway Error", err)
                }
            )
        }
    }

    private fun verifyPaymentStatus(isAutomaticResumeCheck: Boolean) {
        val invoice = activeInvoice ?: return
        if (isCheckingStatus) return
        isCheckingStatus = true

        showState(State.LOADING)
        tvPassLoadingTitle.text = "Verifying Payment"
        tvPassLoadingStatus.text = "Checking your GCash transaction status with Xendit…"

        XenditPaymentEngine.checkInvoiceStatus(
            invoiceId = invoice.id,
            onSuccess = { updatedInvoice ->
                isCheckingStatus = false
                if (!isAdded || isDetached) return@checkInvoiceStatus
                activeInvoice = updatedInvoice

                when {
                    updatedInvoice.isPaid -> {
                        finalizeUnlockInFirestore(updatedInvoice)
                    }
                    updatedInvoice.isExpired || updatedInvoice.isFailed -> {
                        tvExpiredTitle.text = if (updatedInvoice.isExpired) {
                            "GCash Checkout Link Expired"
                        } else {
                            "GCash Checkout Interrupted"
                        }
                        tvExpiredSubtitle.text = if (updatedInvoice.isExpired) {
                            "Your previous Xendit GCash invoice expired before payment was completed. No money was charged."
                        } else {
                            "Your previous GCash checkout did not complete. No money was charged—you can create a fresh link below."
                        }
                        showState(State.EXPIRED)
                    }
                    else -> {
                        showState(State.WAITING)
                        if (!isAutomaticResumeCheck) {
                            showSheetSecurity(
                                "Payment Still Pending",
                                "GCash authorization has not completed yet. Finish paying in your browser, then return here."
                            )
                        }
                    }
                }
            },
            onError = { err ->
                isCheckingStatus = false
                if (!isAdded || isDetached) return@checkInvoiceStatus
                showState(State.WAITING)
                if (!isAutomaticResumeCheck) {
                    showSheetWarning("Status Check Failed", err)
                }
            }
        )
    }

    private fun simulateSandboxPayment() {
        if (!XenditPaymentEngine.isSandboxMode) {
            showSheetSecurity("Live Mode Active", "Sandbox verification is disabled on live production builds.")
            return
        }
        showState(State.LOADING)
        tvPassLoadingTitle.text = "Sandbox Verification"
        tvPassLoadingStatus.text = "Verifying stewardship & authorizing simulated GCash payment…"

        verifyStewardshipThen {
            val product = if (isPremium) {
                XenditPaymentEngine.ProductType.CLAN_BOOSTER
            } else {
                XenditPaymentEngine.ProductType.HERITAGE_PASS
            }

            XenditPaymentEngine.simulatePaidInvoice(
                existingInvoice = activeInvoice,
                treeId = treeId,
                productType = product,
                onSuccess = { paidInvoice ->
                    if (!isAdded || isDetached) return@simulatePaidInvoice
                    activeInvoice = paidInvoice
                    finalizeUnlockInFirestore(paidInvoice)
                },
                onError = { err ->
                    if (!isAdded || isDetached) return@simulatePaidInvoice
                    showState(State.INITIAL)
                    showSheetWarning("Sandbox Disabled", err)
                }
            )
        }
    }

    private fun finalizeUnlockInFirestore(paidInvoice: XenditPaymentEngine.XenditInvoice) {
        showState(State.LOADING)
        tvPassLoadingTitle.text = "Unlocking Capacity"
        tvPassLoadingStatus.text = "Locking your GCash receipt and syncing new limits across all screens…"

        val displayClanName = treeName.ifBlank { "Family Tree" }

        if (!isPremium) {
            firestoreHelper.unlockHeritagePassWithGcash(
                treeId = treeId,
                treeName = displayClanName,
                invoiceId = paidInvoice.id,
                externalId = paidInvoice.externalId,
                amount = paidInvoice.amount,
                onSuccess = { newQuota ->
                    if (!isAdded || isDetached) return@unlockHeritagePassWithGcash
                    isPremium = true
                    currentQuota = newQuota
                    showState(State.SUCCESS)

                    tvSuccessTitle.text = "Heritage Pass Unlocked"
                    tvSuccessDetails.text = "$displayClanName is now expanded to $newQuota members, 300 Family Moments, unlimited voice stories, and 300 DPI heirloom exports."
                    tvSuccessRef.text = "Paid via GCash · ${paidInvoice.externalId}"

                    onPassUnlocked?.invoke(newQuota)
                },
                onFailure = { err ->
                    if (!isAdded || isDetached) return@unlockHeritagePassWithGcash
                    showState(if (activeInvoice != null) State.WAITING else State.INITIAL)
                    showSheetWarning("Cloud Sync Error", err.localizedMessage ?: "Failed to save Heritage Pass upgrade.")
                }
            )
        } else {
            firestoreHelper.purchaseClanExpansionBooster(
                treeId = treeId,
                treeName = displayClanName,
                invoiceId = paidInvoice.id,
                externalId = paidInvoice.externalId,
                amount = paidInvoice.amount,
                onSuccess = { newQuota ->
                    if (!isAdded || isDetached) return@purchaseClanExpansionBooster
                    currentQuota = newQuota
                    showState(State.SUCCESS)

                    tvSuccessTitle.text = "Expansion Pack Added"
                    tvSuccessDetails.text = "$displayClanName now holds up to $newQuota members with +300 additional Family Moments. Your Heritage Pass stays permanently active."
                    tvSuccessRef.text = "Paid via GCash · ${paidInvoice.externalId}"

                    onPassUnlocked?.invoke(newQuota)
                },
                onFailure = { err ->
                    if (!isAdded || isDetached) return@purchaseClanExpansionBooster
                    showState(if (activeInvoice != null) State.WAITING else State.INITIAL)
                    showSheetWarning("Cloud Sync Error", err.localizedMessage ?: "Failed to save expansion booster.")
                }
            )
        }
    }

    private fun openBrowserUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (e: Exception) {
            launchedExternalCheckout = false
            showSheetWarning("Browser Error", "Could not open browser for GCash checkout: ${e.localizedMessage}")
        }
    }

    private fun showSheetWarning(title: String, message: String) {
        context?.let {
            KinTraceAlert.warning(it, title, message, anchorWindow = dialog?.window)
        }
    }

    private fun showSheetSecurity(title: String, message: String) {
        context?.let {
            KinTraceAlert.security(it, title, message, "PAYMENT", anchorWindow = dialog?.window)
        }
    }

    private enum class State {
        INITIAL,
        LOADING,
        WAITING,
        EXPIRED,
        SUCCESS
    }

    private fun showState(state: State) {
        currentState = state
        layoutPassInitial.visibility = if (state == State.INITIAL) View.VISIBLE else View.GONE
        layoutPassLoading.visibility = if (state == State.LOADING) View.VISIBLE else View.GONE
        layoutPassWaiting.visibility = if (state == State.WAITING) View.VISIBLE else View.GONE
        layoutPassExpired.visibility = if (state == State.EXPIRED) View.VISIBLE else View.GONE
        layoutPassSuccess.visibility = if (state == State.SUCCESS) View.VISIBLE else View.GONE
    }
}
