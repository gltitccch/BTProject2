package com.example.btproject2.ui.dialogs

import com.example.btproject2.utils.KinTraceAlert

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.doOnTextChanged
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.UserProfile
import com.example.btproject2.ui.activities.AdminPortalActivity
import com.example.btproject2.ui.activities.LoginActivity
import com.example.btproject2.ui.activities.PhotoCropperActivity
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.NotificationHelper
import com.example.btproject2.utils.OnboardingPreferences
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/**
 * ClanProfileBottomSheet: The modern Heritage Identity bottom sheet (Proposal 26 - Concept 1).
 * Replaces the legacy Android AlertDialog with a polished, high-craft genealogical identity drawer.
 *
 * Features:
 * - 72dp Gold Crest Avatar with Verified Member badge
 * - Inline Display Name editing with instant cloud persistence
 * - Dual Security Credentials matrix (Direct Password Change & Email Reset Link)
 * - App Experience & Guides list (Welcome Storybook replay & Clan Quest HUD reset)
 * - Full Dark & Light theme adaptability
 */
class ClanProfileBottomSheet : BottomSheetDialogFragment() {

    private lateinit var authHelper: AuthHelper
    private lateinit var firestoreHelper: FirestoreHelper
    private var treeId: String = ""

    var onProfileUpdated: ((newName: String) -> Unit)? = null
    var onPhotoUpdated: ((photoBase64: String) -> Unit)? = null
    var onQuestResetRequested: (() -> Unit)? = null
    var onRequestChangePassword: (() -> Unit)? = null

    private var userPhotoUri: String = ""
    private var userPhotoBase64: String = ""
    private var loadedUserProfile: UserProfile? = null

    private val photoCropperLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val isRemoved = result.data?.getBooleanExtra(PhotoCropperActivity.RESULT_PHOTO_REMOVED, false) == true
            val returnedUri = result.data?.getStringExtra(PhotoCropperActivity.RESULT_PHOTO_URI).orEmpty()
            val returnedBase64 = result.data?.getStringExtra(PhotoCropperActivity.RESULT_PHOTO_BASE64).orEmpty()
            val user = authHelper.getCurrentUser() ?: return@registerForActivityResult

            if (isRemoved) {
                userPhotoUri = ""
                userPhotoBase64 = ""

                firestoreHelper.updateUserProfilePhoto(
                    userId = user.uid,
                    photoUri = "",
                    photoBase64 = "",
                    onSuccess = {
                        val ctx = context ?: return@updateUserProfilePhoto
                        val ivPhoto = view?.findViewById<ImageView>(R.id.ivProfilePhoto)
                        val tvAv = view?.findViewById<TextView>(R.id.tvProfileAvatar)
                        ivPhoto?.setImageBitmap(null)
                        ivPhoto?.visibility = View.GONE
                        tvAv?.visibility = View.VISIBLE
                        KinTraceAlert.show(ctx, "Profile photo removed. Crest restored.")
                        onPhotoUpdated?.invoke("")
                    },
                    onFailure = { err ->
                        val ctx = context ?: return@updateUserProfilePhoto
                        KinTraceAlert.show(ctx, "Failed to remove photo: ${err.message}")
                    }
                )
            } else if (returnedBase64.isNotBlank() || returnedUri.isNotBlank()) {
                userPhotoUri = returnedUri
                userPhotoBase64 = returnedBase64

                firestoreHelper.updateUserProfilePhoto(
                    userId = user.uid,
                    photoUri = returnedUri,
                    photoBase64 = returnedBase64,
                    onSuccess = {
                        val ctx = context ?: return@updateUserProfilePhoto
                        val circularBmp = DocumentHelper.getCachedCircularAvatar(returnedBase64, 72)
                        val ivPhoto = view?.findViewById<ImageView>(R.id.ivProfilePhoto)
                        val tvAv = view?.findViewById<TextView>(R.id.tvProfileAvatar)
                        if (circularBmp != null) {
                            ivPhoto?.setImageBitmap(circularBmp)
                            ivPhoto?.visibility = View.VISIBLE
                            tvAv?.visibility = View.GONE
                        }
                        KinTraceAlert.show(ctx, "Heritage profile photo updated successfully!")
                        onPhotoUpdated?.invoke(returnedBase64)
                    },
                    onFailure = { err ->
                        val ctx = context ?: return@updateUserProfilePhoto
                        KinTraceAlert.show(ctx, "Failed to update profile photo: ${err.message}")
                    }
                )
            }
        }
    }

    companion object {
        const val TAG = "ClanProfileBottomSheet"
        private const val ARG_TREE_ID = "arg_tree_id"

        fun newInstance(treeId: String = ""): ClanProfileBottomSheet {
            val fragment = ClanProfileBottomSheet()
            val args = Bundle().apply {
                putString(ARG_TREE_ID, treeId)
            }
            fragment.arguments = args
            return fragment
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        treeId = arguments?.getString(ARG_TREE_ID).orEmpty()
        authHelper = AuthHelper()
        firestoreHelper = FirestoreHelper()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.layout_clan_profile_sheet, container, false)
    }

    override fun onStart() {
        super.onStart()
        // Ensure the bottom sheet container is transparent so custom curved corners render cleanly
        val dialog = dialog as? BottomSheetDialog
        val bottomSheet = dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        bottomSheet?.setBackgroundColor(Color.TRANSPARENT)
        bottomSheet?.let {
            val behavior = BottomSheetBehavior.from(it)
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            behavior.skipCollapsed = true
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val user = authHelper.getCurrentUser()
        if (user == null) {
            dismiss()
            return
        }

        val currentName = user.displayName?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore("@")?.replaceFirstChar { it.uppercase() }
            ?: "User"

        // View References
        val btnClose = view.findViewById<TextView>(R.id.btnProfileSheetClose)
        val tvAvatar = view.findViewById<TextView>(R.id.tvProfileAvatar)
        val ivProfilePhoto = view.findViewById<ImageView>(R.id.ivProfilePhoto)
        val layoutAvatarContainer = view.findViewById<View>(R.id.layoutProfileAvatarContainer)
        val btnChangePhotoBadge = view.findViewById<View>(R.id.btnChangeProfilePhotoBadge)
        val btnChangePhotoPill = view.findViewById<View>(R.id.btnChangeProfilePhoto)
        val tvHeaderName = view.findViewById<TextView>(R.id.tvProfileHeaderName)
        val tvEmail = view.findViewById<TextView>(R.id.tvProfileEmail)
        val tvRoleTag = view.findViewById<TextView>(R.id.tvProfileRoleTag)
        val etDisplayName = view.findViewById<EditText>(R.id.etProfileDisplayName)
        val btnSaveName = view.findViewById<TextView>(R.id.btnSaveProfileName)
        val cardChangePassword = view.findViewById<View>(R.id.cardChangePassword)
        val cardResetPassword = view.findViewById<View>(R.id.cardResetPassword)
        val btnReplayStorybook = view.findViewById<View>(R.id.btnReplayStorybook)
        val btnResetQuest = view.findViewById<View>(R.id.btnResetQuest)
        val btnViewTerms = view.findViewById<View>(R.id.btnViewTermsOfService)
        val btnDeleteAccount = view.findViewById<View>(R.id.btnDeleteAccountProfile)
        val btnDone = view.findViewById<TextView>(R.id.btnProfileDone)

        // Populate Initial User State
        tvAvatar.text = currentName.first().uppercase()
        tvHeaderName.text = currentName
        tvEmail.text = user.email ?: ""
        etDisplayName.setText(currentName)

        // Photo Cropper Launcher Helper
        val openPhotoStudio: () -> Unit = {
            val intent = PhotoCropperActivity.createIntent(
                context = requireContext(),
                entityId = user.uid,
                title = "Frame & Crop Your Heritage Photo",
                currentPhotoBase64 = userPhotoBase64.takeIf { it.isNotBlank() }
            )
            photoCropperLauncher.launch(intent)
        }

        layoutAvatarContainer?.setOnClickListener { openPhotoStudio() }
        btnChangePhotoBadge?.setOnClickListener { openPhotoStudio() }
        btnChangePhotoPill?.setOnClickListener { openPhotoStudio() }

        // Fetch User Profile from Firestore to load existing avatar photo & preserve structured names
        firestoreHelper.getUserProfile(
            userId = user.uid,
            onSuccess = { profile ->
                if (profile != null) {
                    loadedUserProfile = profile
                    userPhotoUri = profile.photoUri
                    userPhotoBase64 = profile.photoBase64
                    if (profile.photoBase64.isNotBlank()) {
                        val circularBmp = DocumentHelper.getCachedCircularAvatar(
                            profile.photoBase64,
                            72
                        )
                        if (circularBmp != null) {
                            ivProfilePhoto?.setImageBitmap(circularBmp)
                            ivProfilePhoto?.visibility = View.VISIBLE
                            tvAvatar.visibility = View.GONE
                        }
                    }
                }
            },
            onFailure = {}
        )

        // Bind live Botanical Role Badge (🌱 Viewer / 🌿 Editor / 🌳 Owner)
        val effectiveTreeId = treeId.ifBlank {
            context?.let { com.example.btproject2.utils.TreePreferences.getActiveTreeId(it) }.orEmpty()
        }
        if (effectiveTreeId.isNotBlank()) {
            firestoreHelper.getTree(
                treeId = effectiveTreeId,
                onSuccess = { tree ->
                    val isTreeOwner = tree != null && tree.isOwnedBy(user.uid)
                    if (isTreeOwner) {
                        if (tree != null) {
                            bindClanCapacityCard(view, tree)
                        }
                        val tier = com.example.btproject2.utils.BotanicalRolePolicy.BotanicalTier.CANOPY_OWNER
                        tvRoleTag?.text = "${tier.symbol} ${tier.shortTag}"
                        tvRoleTag?.setTextColor(tier.primaryColorHex)
                        tvRoleTag?.setOnClickListener {
                            activity?.let { hostAct ->
                                com.example.btproject2.utils.BotanicalRoleFlashManager.showRoleAssignedCeremony(
                                    activity = hostAct,
                                    rawRole = tier.roleKey,
                                    isTreeOwner = true,
                                    treeName = tree?.name.orEmpty()
                                )
                            }
                        }
                    } else {
                        firestoreHelper.getUserRole(
                            treeId = effectiveTreeId,
                            userId = user.uid,
                            onResult = { rawRole ->
                                val tier = com.example.btproject2.utils.BotanicalRolePolicy.resolveTier(rawRole, false)
                                tvRoleTag?.text = "${tier.symbol} ${tier.shortTag}"
                                tvRoleTag?.setTextColor(tier.primaryColorHex)
                                tvRoleTag?.setOnClickListener {
                                    activity?.let { hostAct ->
                                        com.example.btproject2.utils.BotanicalRoleFlashManager.showRoleAssignedCeremony(
                                            activity = hostAct,
                                            rawRole = tier.roleKey,
                                            isTreeOwner = false,
                                            treeName = tree?.name.orEmpty()
                                        )
                                    }
                                }
                            }
                        )
                    }
                },
                onFailure = {}
            )
        }

        // Dismissal Handlers
        btnClose.setOnClickListener { dismiss() }
        btnDone.setOnClickListener { dismiss() }

        // Save Profile Name Action
        btnSaveName.setOnClickListener {
            val newName = etDisplayName.text.toString().trim()
            if (newName.isEmpty()) {
                KinTraceAlert.show(requireContext(), "Name cannot be empty")
                return@setOnClickListener
            }

            btnSaveName.isEnabled = false
            btnSaveName.text = "..."

            authHelper.updateDisplayName(newName,
                onSuccess = {
                    val base = loadedUserProfile
                    val profile = if (base != null) {
                        base.copy(
                            displayName = newName,
                            email = user.email ?: base.email,
                            currentTreeId = treeId.ifBlank { base.currentTreeId },
                            photoUri = userPhotoUri.ifBlank { base.photoUri },
                            photoBase64 = userPhotoBase64.ifBlank { base.photoBase64 }
                        )
                    } else {
                        val tokens = newName.split(" ").filter { it.isNotBlank() }
                        val parsedSuffix = tokens.lastOrNull()?.let {
                            com.example.btproject2.utils.PhilippineNameRules.normalizeSuffix(it)
                        }.takeIf { !it.isNullOrEmpty() } ?: ""
                        val core = if (parsedSuffix.isNotEmpty()) tokens.dropLast(1) else tokens
                        UserProfile(
                            id = user.uid,
                            displayName = newName,
                            firstName = core.firstOrNull().orEmpty(),
                            middleName = if (core.size >= 3) core.subList(1, core.lastIndex).joinToString(" ") else "",
                            lastName = if (core.size >= 2) core.last() else "",
                            suffix = parsedSuffix,
                            email = user.email ?: "",
                            currentTreeId = treeId,
                            photoUri = userPhotoUri,
                            photoBase64 = userPhotoBase64
                        )
                    }
                    loadedUserProfile = profile
                    firestoreHelper.saveUserProfile(profile, onSuccess = {}, onFailure = {})
                    
                    tvAvatar.text = newName.first().uppercase()
                    tvHeaderName.text = newName
                    btnSaveName.isEnabled = true
                    btnSaveName.text = "Saved ✓"
                    
                    onProfileUpdated?.invoke(newName)
                    KinTraceAlert.show(requireContext(), "Profile updated successfully!")
                },
                onFailure = { err ->
                    btnSaveName.isEnabled = true
                    btnSaveName.text = "Save"
                    KinTraceAlert.show(requireContext(), "Failed to update profile: ${err.message}")
                }
            )
        }

        // Direct Password Change
        cardChangePassword.setOnClickListener {
            if (onRequestChangePassword != null) {
                onRequestChangePassword?.invoke()
            } else {
                showDirectChangePasswordDialog()
            }
        }

        // Send Password Reset Email
        cardResetPassword.setOnClickListener {
            val email = user.email
            if (email.isNullOrBlank()) {
                KinTraceAlert.show(requireContext(), "No email address linked to this account")
                return@setOnClickListener
            }

            val maskedEmail = com.example.btproject2.utils.EmailPrivacyMasker.mask(email)
            com.example.btproject2.utils.KinTraceModalDialog.Builder(requireContext())
                .setTitle("Send Password Reset Link")
                .setMessage("A reset link will be sent to $maskedEmail.\n\n⚠️ Note: Automated emails may arrive in your Spam / Junk folder. If found in Junk, please tap 'Report not spam'.")
                .setPositiveButton("Send Email") { _, _ ->
                    authHelper.sendPasswordResetEmail(email,
                        onSuccess = {
                            com.example.btproject2.utils.KinTraceModalDialog.Builder(requireContext())
                                .setTitle("Email Sent")
                                .setMessage("Password reset email sent to $maskedEmail.\n\nPlease check your Inbox and Spam / Junk folder.")
                                .setPositiveButton("OK", null)
                                .show()
                        },
                        onFailure = { err ->
                            KinTraceAlert.show(requireContext(), "Failed to send reset email: ${err.message}")
                        }
                    )
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // Replay Welcome Storybook
        btnReplayStorybook.setOnClickListener {
            dismiss()
            WelcomeStoryDialogFragment.newInstance().show(parentFragmentManager, WelcomeStoryDialogFragment.TAG)
        }

        // Reset Clan Quest HUD (Retired — permanently hidden from Profile sheet)
        btnResetQuest.visibility = View.GONE

        // View Terms of Service & Clan Stewardship (Read-only mode since already registered)
        btnViewTerms?.setOnClickListener {
            TermsOfServiceBottomSheet.newInstance(alreadyAccepted = true).show(parentFragmentManager, TermsOfServiceBottomSheet.TAG)
        }

        // System Admin Citadel (FR-11) (Gated exclusively to Admin accounts)
        val btnAdminCitadel = view.findViewById<View?>(R.id.btnAdminCitadel)
        val dividerAdminCitadel = view.findViewById<View?>(R.id.dividerAdminCitadel)
        if (user.email.equals("admin@kintrace.ph", ignoreCase = true)) {
            btnAdminCitadel?.visibility = View.VISIBLE
            dividerAdminCitadel?.visibility = View.VISIBLE
            btnAdminCitadel?.setOnClickListener {
                dismiss()
                val intent = Intent(requireContext(), AdminPortalActivity::class.java)
                startActivity(intent)
            }
        }

        // Sign Out Action
        val btnProfileSignOut = view.findViewById<View?>(R.id.btnProfileSignOut)
        btnProfileSignOut?.setOnClickListener {
            com.example.btproject2.utils.KinTraceModalDialog.Builder(requireContext())
                .setTitle("Sign Out")
                .setMessage("Are you sure you want to sign out of KinTrace?")
                .setPositiveButton("Sign Out") { _, _ ->
                    dismiss()
                    activity?.let { authHelper.performGlobalLogout(it) }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // Dedicated Account Security & Privacy Sub-Sheet (Houses Collapsed Danger Zone)
        val btnOpenAccountSecurity = view.findViewById<View?>(R.id.btnOpenAccountSecurity)
        btnOpenAccountSecurity?.setOnClickListener {
            val securitySheet = AccountSecurityBottomSheet.newInstance(
                rawEmail = user.email,
                isVerified = user.isEmailVerified
            )
            securitySheet.onRequestChangePassword = {
                if (onRequestChangePassword != null) {
                    onRequestChangePassword?.invoke()
                } else {
                    showDirectChangePasswordDialog()
                }
            }
            securitySheet.onRequestResetEmail = {
                cardResetPassword.performClick()
            }
            securitySheet.onRequestDeleteAccount = {
                showDeleteAccountConfirmationDialog(user.uid)
            }
            securitySheet.show(parentFragmentManager, AccountSecurityBottomSheet.TAG)
        }

        // Delete Account & Clan Stewardship (Legacy hidden view preserved for compatibility)
        btnDeleteAccount?.setOnClickListener {
            showDeleteAccountConfirmationDialog(user.uid)
        }
    }

    private fun showDeleteAccountConfirmationDialog(userId: String) {
        val dangerZoneSheet = ClanDangerZoneBottomSheet.newInstance()
        dangerZoneSheet.onConfirmDelete = { currentPassword ->
            executeAccountDeletion(userId, currentPassword)
        }
        dangerZoneSheet.show(parentFragmentManager, ClanDangerZoneBottomSheet.TAG)
    }

    private fun executeAccountDeletion(userId: String, currentPassword: String) {
        val context = context ?: return
        val progressDialog = com.example.btproject2.utils.KinTraceModalDialog.Builder(context)
            .setTitle("Verifying Identity")
            .setMessage("Checking your password before removing personal credentials...")
            .setCancelable(false)
            .show()

        // Verify password FIRST so we never leave a half-deleted account if re-auth fails
        authHelper.reauthenticateWithPassword(
            password = currentPassword,
            onSuccess = {
                firestoreHelper.deleteUserAccount(
                    userId = userId,
                    context = context,
                    onSuccess = {
                        authHelper.deleteCurrentUser(
                            onSuccess = {
                                progressDialog.dismiss()
                                KinTraceAlert.show(context, "Account deleted under Clan Stewardship.")
                                dismiss()
                                activity?.let { authHelper.performGlobalLogout(it) }
                            },
                            onFailure = { err ->
                                progressDialog.dismiss()
                                KinTraceAlert.show(context, "Failed to finalize login deletion: ${err.message}")
                            }
                        )
                    },
                    onFailure = { err ->
                        progressDialog.dismiss()
                        KinTraceAlert.show(context, "Failed to delete account: ${err.message}")
                    }
                )
            },
            onFailure = { err ->
                progressDialog.dismiss()
                com.example.btproject2.utils.KinTraceModalDialog.Builder(context)
                    .setTitle("Verification Failed")
                    .setMessage(com.example.btproject2.utils.EmailPrivacyMasker.friendlyReauthError(err) + "\n\nNo account data was deleted.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        )
    }

    /**
     * Binds the Tree Owner's Clan Capacity & Tier card: live member count, progress bar,
     * tier pill, and an on-demand Freemium expansion request (routed to the Admin Citadel).
     */
    private fun bindClanCapacityCard(root: View, tree: com.example.btproject2.models.FamilyTree) {
        val card = root.findViewById<View?>(R.id.cardClanCapacity) ?: return
        val tvTier = root.findViewById<TextView?>(R.id.tvClanTierPill)
        val progress = root.findViewById<android.widget.ProgressBar?>(R.id.progressClanCapacity)
        val tvCount = root.findViewById<TextView?>(R.id.tvClanCapacityCount)
        val btnRequest = root.findViewById<TextView?>(R.id.btnRequestClanExpansion)
        val tvCrownBadge = root.findViewById<TextView?>(R.id.tvHeritageCrownBadge)
        val tvPassPill = root.findViewById<TextView?>(R.id.tvHeritagePassPill)
        val step = com.example.btproject2.models.FamilyTree.EXPANSION_STEP

        card.visibility = View.VISIBLE

        fun render(liveCount: Int, quota: Int, requested: Boolean) {
            if (!isAdded) return
            val isPrem = tree.isPremium || quota >= 200

            // Update VIP Crown and Heritage Pass tags on avatar
            tvCrownBadge?.visibility = if (isPrem) View.VISIBLE else View.GONE
            tvPassPill?.visibility = if (isPrem) View.VISIBLE else View.GONE

            val tierLabel = if (isPrem) "👑 Heritage Pass Tier" else "Free Tier"
            tvTier?.text = tierLabel
            progress?.progress = ((liveCount * 100f) / quota.coerceAtLeast(1)).toInt().coerceIn(0, 100)
            val remaining = (quota - liveCount).coerceAtLeast(0)
            tvCount?.text = "Recorded: $liveCount / $quota members • $remaining slots left"
            if (requested) {
                btnRequest?.text = "⏳ Expansion Queued in Admin Citadel"
                btnRequest?.alpha = 0.6f
                btnRequest?.isEnabled = false
            } else if (isPrem) {
                btnRequest?.text = "⚡ Add +150 Slots (₱50 GCash)"
                btnRequest?.alpha = 1f
                btnRequest?.isEnabled = true
            } else {
                btnRequest?.text = "👑 Heritage Pass (+$step Slots • ₱99 GCash)"
                btnRequest?.alpha = 1f
                btnRequest?.isEnabled = true
            }
        }

        val quota = tree.effectiveQuota
        render(tree.memberCount.coerceAtLeast(0), quota, tree.quotaExpansionRequested)

        // Replace the stored count with the live count of people actually in this tree
        var liveCount = tree.memberCount.coerceAtLeast(0)
        firestoreHelper.getPersonsByTree(
            treeId = tree.id,
            onSuccess = { persons ->
                liveCount = persons.size
                render(liveCount, quota, tree.quotaExpansionRequested)
            },
            onFailure = {}
        )

        btnRequest?.setOnClickListener {
            val isPrem = tree.isPremium || quota >= 200
            val passSheet = HeritagePassBottomSheetDialog.newInstance(
                treeId = tree.id,
                treeName = tree.name,
                currentQuota = quota,
                currentCount = liveCount,
                isPremium = isPrem
            )
            passSheet.onPassUnlocked = { newQuota ->
                tree.isPremium = true
                render(liveCount, newQuota, false)
            }
            passSheet.show(parentFragmentManager, "HeritagePassBottomSheetDialog")
        }
    }

    private fun showDirectChangePasswordDialog() {
        val context = requireContext()
        val view = layoutInflater.inflate(R.layout.dialog_change_password, null)
        val etCurrentPassword = view.findViewById<EditText>(R.id.etDialogCurrentPassword)
        val etNewPassword = view.findViewById<EditText>(R.id.etDialogNewPassword)
        val etConfirmPassword = view.findViewById<EditText>(R.id.etDialogConfirmPassword)
        val tvPasswordError = view.findViewById<TextView>(R.id.tvDialogPasswordError)
        val layoutStrength = view.findViewById<View?>(R.id.layoutDialogPasswordStrength)
        val tvMatchPill = view.findViewById<TextView?>(R.id.tvDialogPasswordMatchPill)

        if (layoutStrength != null) {
            com.example.btproject2.utils.PasswordStrengthMeterBinder(
                container = layoutStrength,
                etPassword = etNewPassword,
                etConfirmPassword = etConfirmPassword,
                tvMatchPill = tvMatchPill
            )
        }

        etCurrentPassword.doOnTextChanged { _, _, _, _ -> tvPasswordError.visibility = View.GONE }
        etNewPassword.doOnTextChanged { _, _, _, _ -> tvPasswordError.visibility = View.GONE }
        etConfirmPassword.doOnTextChanged { _, _, _, _ -> tvPasswordError.visibility = View.GONE }

        val dialog = com.example.btproject2.utils.KinTraceModalDialog.Builder(context)
            .setView(view)
            .setPositiveButton("Update Password", null)
            .setNegativeButton("Cancel", null)
            .create()

        dialog.setOnShowListener {
            val positiveBtn = dialog.findViewById<View>(R.id.btnModalPositive) ?: dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            positiveBtn.setOnClickListener {
                val currentPass = etCurrentPassword.text.toString().trim()
                val newPass = etNewPassword.text.toString().trim()
                val confirmPass = etConfirmPassword.text.toString().trim()

                val validationErr = com.example.btproject2.utils.EmailPrivacyMasker.validatePasswordChange(
                    currentPassword = currentPass,
                    newPassword = newPass,
                    confirmPassword = confirmPass
                )
                if (validationErr != null) {
                    tvPasswordError.visibility = View.VISIBLE
                    tvPasswordError.text = validationErr
                    return@setOnClickListener
                }

                tvPasswordError.visibility = View.GONE
                positiveBtn.isEnabled = false

                authHelper.reauthenticateWithPassword(
                    password = currentPass,
                    onSuccess = {
                        authHelper.updatePassword(
                            newPassword = newPass,
                            onSuccess = {
                                KinTraceAlert.show(context, "Password updated successfully!")
                                firestoreHelper.logUserPlatformTrail(
                                    actionType = "PASSWORD_CHANGED",
                                    category = "ACCOUNTS",
                                    details = "User {user} updated their account password."
                                )
                                val currentUserId = authHelper.getCurrentUserId().orEmpty()
                                if (currentUserId.isNotEmpty()) {
                                    val notif = NotificationHelper.createPasswordChangedNotification(
                                        userId = currentUserId,
                                        treeId = treeId.ifEmpty { "system" }
                                    )
                                    firestoreHelper.addNotification(notif)
                                }
                                dialog.dismiss()
                            },
                            onFailure = { err ->
                                positiveBtn.isEnabled = true
                                tvPasswordError.visibility = View.VISIBLE
                                tvPasswordError.text = err.message ?: "Failed to update password. Please try again."
                            }
                        )
                    },
                    onFailure = { err ->
                        positiveBtn.isEnabled = true
                        tvPasswordError.visibility = View.VISIBLE
                        tvPasswordError.text = com.example.btproject2.utils.EmailPrivacyMasker.friendlyReauthError(err)
                    }
                )
            }
        }

        dialog.show()
    }
}
