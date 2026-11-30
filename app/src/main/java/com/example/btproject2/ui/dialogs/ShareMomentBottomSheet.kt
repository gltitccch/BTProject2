package com.example.btproject2.ui.dialogs

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.FamilyMoment
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.MomentPhoto
import com.example.btproject2.models.Person
import com.example.btproject2.utils.FamilyMomentPolicy
import com.example.btproject2.utils.KinTraceAlert
import com.example.btproject2.utils.MomentPhotoStorageHelper
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Bottom sheet composer for sharing 1-3 compressed Family Moments with occasion & relative tagging.
 */
class ShareMomentBottomSheet : BottomSheetDialogFragment() {

    private var treeId: String = ""
    private var tree: FamilyTree? = null
    private var currentMomentCount: Int = 0
    private var treePersons: List<Person> = emptyList()
    private var currentUserRole: String = "Member"
    private var authorPersonId: String = ""
    private var authorDisplayName: String = ""
    private var pretaggedPersonId: String = ""

    var onMomentPosted: ((momentId: String) -> Unit)? = null
    var onRequestUpgradePass: (() -> Unit)? = null

    private val selectedPhotos = mutableListOf<MomentPhoto>()
    private val selectedPreviewBitmaps = mutableListOf<Bitmap?>()
    private var selectedOccasion: String = FamilyMoment.OCCASION_REUNION
    private val taggedPersonIds = linkedSetOf<String>()
    private var searchFilter: String = ""
    private var isPosting = false

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()

    // UI references refreshed when photos or chips change
    private var tvSizePill: TextView? = null
    private var slotViews: List<SlotViews> = emptyList()
    private var layoutOccasions: LinearLayout? = null
    private var layoutRelatives: LinearLayout? = null
    private var pbPosting: ProgressBar? = null
    private var btnPost: TextView? = null

    private data class SlotViews(
        val container: View,
        val ivPhoto: ImageView,
        val tvAdd: TextView,
        val btnRemove: TextView
    )

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null || !isAdded) return@registerForActivityResult
        val maxPhotos = FamilyMomentPolicy.maxPhotosPerPost(tree)
        if (selectedPhotos.size >= maxPhotos) {
            handlePhotoLimitHit()
            return@registerForActivityResult
        }
        val ctx = context?.applicationContext ?: return@registerForActivityResult
        tvSizePill?.text = "Compressing photo..."
        ioExecutor.execute {
            val photo = MomentPhotoStorageHelper.compressUriToMomentPhoto(ctx, uri)
            val previewBmp = if (photo != null) MomentPhotoStorageHelper.getMemoryCachedBitmap(photo) else null
            mainHandler.post {
                if (!isAdded) return@post
                if (photo == null) {
                    refreshPhotoSlots()
                    activity?.let { KinTraceAlert.show(it, "Could not read selected image.") }
                    return@post
                }
                if (selectedPhotos.size < FamilyMomentPolicy.maxPhotosPerPost(tree)) {
                    selectedPhotos.add(photo)
                    selectedPreviewBitmaps.add(previewBmp)
                }
                refreshPhotoSlots()
            }
        }
    }

    companion object {
        const val TAG = "ShareMomentBottomSheet"

        fun newInstance(
            treeId: String,
            tree: FamilyTree?,
            currentMomentCount: Int,
            persons: List<Person>,
            currentUserRole: String,
            authorPersonId: String,
            authorDisplayName: String,
            pretagPersonId: String = ""
        ): ShareMomentBottomSheet {
            return ShareMomentBottomSheet().apply {
                this.treeId = treeId
                this.tree = tree
                this.currentMomentCount = currentMomentCount
                this.treePersons = persons
                this.currentUserRole = currentUserRole
                this.authorPersonId = authorPersonId
                this.authorDisplayName = authorDisplayName
                this.pretaggedPersonId = pretagPersonId
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.sheet_share_moment, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val btnCancel = view.findViewById<TextView>(R.id.btnSheetCancelMoment)
        btnPost = view.findViewById(R.id.btnSheetPostMoment)
        val tvPhotosHeader = view.findViewById<TextView>(R.id.tvPhotosLimitHeader)
        tvSizePill = view.findViewById(R.id.tvPhotosSizePill)
        layoutOccasions = view.findViewById(R.id.layoutSheetOccasions)
        layoutRelatives = view.findViewById(R.id.layoutSheetTagRelatives)
        val etCaption = view.findViewById<EditText>(R.id.etSheetMomentCaption)
        val etPlace = view.findViewById<EditText>(R.id.etSheetMomentPlace)
        val etDate = view.findViewById<EditText>(R.id.etSheetMomentDate)
        val etTagSearch = view.findViewById<EditText>(R.id.etSheetTagSearch)
        pbPosting = view.findViewById(R.id.pbSheetPosting)

        val maxPhotos = FamilyMomentPolicy.maxPhotosPerPost(tree)
        tvPhotosHeader.text = "PHOTOS (UP TO $maxPhotos)"
        etDate.setText(SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date()))

        if (pretaggedPersonId.isNotBlank() && treePersons.any { it.id == pretaggedPersonId }) {
            taggedPersonIds.add(pretaggedPersonId)
        }

        slotViews = listOf(
            SlotViews(
                view.findViewById(R.id.slotMomentPhoto1),
                view.findViewById(R.id.ivSlotPhoto1),
                view.findViewById(R.id.tvSlotAdd1),
                view.findViewById(R.id.btnRemovePhoto1)
            ),
            SlotViews(
                view.findViewById(R.id.slotMomentPhoto2),
                view.findViewById(R.id.ivSlotPhoto2),
                view.findViewById(R.id.tvSlotAdd2),
                view.findViewById(R.id.btnRemovePhoto2)
            ),
            SlotViews(
                view.findViewById(R.id.slotMomentPhoto3),
                view.findViewById(R.id.ivSlotPhoto3),
                view.findViewById(R.id.tvSlotAdd3),
                view.findViewById(R.id.btnRemovePhoto3)
            )
        )

        slotViews.forEachIndexed { idx, sv ->
            sv.container.setOnClickListener {
                if (idx < selectedPhotos.size) return@setOnClickListener
                if (idx >= FamilyMomentPolicy.maxPhotosPerPost(tree)) {
                    handlePhotoLimitHit()
                    return@setOnClickListener
                }
                pickImageLauncher.launch("image/*")
            }
            sv.btnRemove.setOnClickListener {
                if (idx < selectedPhotos.size) {
                    selectedPhotos.removeAt(idx)
                    if (idx < selectedPreviewBitmaps.size) {
                        selectedPreviewBitmaps.removeAt(idx)
                    }
                    refreshPhotoSlots()
                }
            }
        }

        etTagSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchFilter = s?.toString()?.trim().orEmpty()
                renderRelativeChips()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnCancel.setOnClickListener { dismiss() }
        val hideImeOnDone = TextView.OnEditorActionListener { v, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                val imm = v.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as? android.view.inputmethod.InputMethodManager
                imm?.hideSoftInputFromWindow(v.windowToken, 0)
                v.clearFocus()
                true
            } else false
        }
        etPlace.setOnEditorActionListener(hideImeOnDone)
        etDate.setOnEditorActionListener(hideImeOnDone)
        etTagSearch.setOnEditorActionListener(hideImeOnDone)
        btnPost?.setOnClickListener {
            submitPost(
                caption = etCaption.text?.toString()?.trim().orEmpty(),
                place = etPlace.text?.toString()?.trim().orEmpty(),
                dateLabel = etDate.text?.toString()?.trim().orEmpty()
            )
        }

        refreshPhotoSlots()
        renderOccasionChips()
        renderRelativeChips()
    }

    private fun handlePhotoLimitHit() {
        val isPremium = tree?.isPremium == true
        if (!isPremium) {
            activity?.let {
                KinTraceAlert.show(it, "Upgrade to Heritage Pass (₱99) to attach a 3rd photo & unlock 300 Moments.")
            }
            dismiss()
            onRequestUpgradePass?.invoke()
        } else {
            activity?.let { KinTraceAlert.show(it, "You can attach up to 3 photos per Moment.") }
        }
    }

    private fun refreshPhotoSlots() {
        val ctx = context ?: return
        val maxPhotos = FamilyMomentPolicy.maxPhotosPerPost(tree)
        val totalKb = selectedPhotos.sumOf { it.sizeKb }

        tvSizePill?.text = if (selectedPhotos.isEmpty()) {
            "Add 1+ photo · Cloud-safe"
        } else {
            "${selectedPhotos.size} photo${if (selectedPhotos.size > 1) "s" else ""} · $totalKb KB · Cloud-safe"
        }

        slotViews.forEachIndexed { idx, sv ->
            if (idx < selectedPhotos.size) {
                sv.ivPhoto.visibility = View.VISIBLE
                sv.tvAdd.visibility = View.GONE
                sv.btnRemove.visibility = View.VISIBLE
                sv.ivPhoto.setImageBitmap(selectedPreviewBitmaps.getOrNull(idx))
            } else {
                sv.ivPhoto.visibility = View.GONE
                sv.btnRemove.visibility = View.GONE
                sv.tvAdd.visibility = View.VISIBLE
                if (idx >= maxPhotos) {
                    sv.tvAdd.text = "3rd Photo\n(Heritage)"
                    sv.tvAdd.setTextColor(ContextCompat.getColor(ctx, R.color.pillar_accent))
                } else {
                    sv.tvAdd.text = "+ Add Photo"
                    sv.tvAdd.setTextColor(ContextCompat.getColor(ctx, R.color.pillar_ink_3))
                }
            }
        }
    }

    private fun renderOccasionChips() {
        val ctx = context ?: return
        val container = layoutOccasions ?: return
        container.removeAllViews()
        val density = ctx.resources.displayMetrics.density

        FamilyMoment.COMPOSER_OCCASIONS.forEach { occ ->
            val selected = occ == selectedOccasion
            val chip = TextView(ctx).apply {
                text = occ
                textSize = 11.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, if (selected) R.color.pillar_accent_fg else R.color.pillar_ink_2))
                setBackgroundResource(if (selected) R.drawable.bg_moment_pill_active else R.drawable.bg_moment_pill_idle)
                setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.marginEnd = (6 * density).toInt()
                layoutParams = lp
                setOnClickListener {
                    selectedOccasion = occ
                    renderOccasionChips()
                }
            }
            container.addView(chip)
        }
    }

    private fun renderRelativeChips() {
        val ctx = context ?: return
        val container = layoutRelatives ?: return
        container.removeAllViews()
        val density = ctx.resources.displayMetrics.density

        val matching = treePersons.filter { p ->
            searchFilter.isEmpty() ||
                "${p.firstName} ${p.lastName}".contains(searchFilter, ignoreCase = true)
        }.take(24)

        if (matching.isEmpty()) {
            val emptyHint = TextView(ctx).apply {
                text = "No matching relatives in tree"
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(ctx, R.color.pillar_ink_3))
            }
            container.addView(emptyHint)
            return
        }

        matching.forEach { person ->
            val selected = taggedPersonIds.contains(person.id)
            val fullName = "${person.firstName} ${person.lastName}".trim().ifBlank { "Member" }
            val chip = TextView(ctx).apply {
                text = if (selected) "✓ $fullName" else fullName
                textSize = 11.5f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(ctx, if (selected) R.color.pillar_accent else R.color.pillar_ink_2))
                setBackgroundResource(if (selected) R.drawable.bg_moment_pill_soft else R.drawable.bg_moment_pill_idle)
                setPadding((11 * density).toInt(), (6 * density).toInt(), (11 * density).toInt(), (6 * density).toInt())
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.marginEnd = (6 * density).toInt()
                layoutParams = lp
                setOnClickListener {
                    if (taggedPersonIds.contains(person.id)) {
                        taggedPersonIds.remove(person.id)
                    } else {
                        taggedPersonIds.add(person.id)
                    }
                    renderRelativeChips()
                }
            }
            container.addView(chip)
        }
    }

    private fun submitPost(caption: String, place: String, dateLabel: String) {
        if (isPosting) return
        val act = activity ?: return
        if (selectedPhotos.isEmpty()) {
            KinTraceAlert.show(act, "Please choose at least 1 photo to share.")
            return
        }

        val eligibility = FamilyMomentPolicy.evaluatePostEligibility(
            tree = tree,
            currentMomentCount = currentMomentCount,
            requestedPhotoCount = selectedPhotos.size
        )
        if (!eligibility.allowed) {
            KinTraceAlert.show(act, eligibility.message)
            if (eligibility.needsHeritagePassUpgrade) {
                dismiss()
                onRequestUpgradePass?.invoke()
            }
            return
        }

        val userId = authHelper.getCurrentUserId().orEmpty()
        if (userId.isBlank()) {
            KinTraceAlert.show(act, "Please sign in first to share a Moment.")
            return
        }

        isPosting = true
        pbPosting?.visibility = View.VISIBLE
        btnPost?.isEnabled = false
        btnPost?.alpha = 0.6f

        val resolvedName = authorDisplayName.ifBlank {
            authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() }
                ?: authHelper.getCurrentUser()?.email?.substringBefore('@')
                ?: "Family Member"
        }

        val moment = FamilyMoment(
            treeId = treeId,
            authorUserId = userId,
            authorPersonId = authorPersonId,
            authorName = resolvedName,
            authorRole = currentUserRole,
            occasion = selectedOccasion,
            caption = caption.take(FamilyMomentPolicy.MAX_CAPTION_LENGTH),
            place = place,
            momentDateLabel = dateLabel.ifBlank {
                SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date())
            },
            createdAt = System.currentTimeMillis(),
            photos = selectedPhotos.toList(),
            taggedPersonIds = taggedPersonIds.toList(),
            reactions = mapOf(userId to FamilyMoment.REACTION_HEART),
            reactionNames = mapOf(userId to resolvedName.substringBefore(" "))
        )

        firestoreHelper.createFamilyMoment(
            moment = moment,
            treeName = tree?.name.orEmpty(),
            onSuccess = { savedId ->
                if (!isAdded) return@createFamilyMoment
                isPosting = false
                pbPosting?.visibility = View.GONE
                KinTraceAlert.show(act, "Moment shared! Relatives in your family tree can now view and reply.")
                onMomentPosted?.invoke(savedId)
                dismiss()
            },
            onFailure = { err ->
                if (!isAdded) return@createFamilyMoment
                isPosting = false
                pbPosting?.visibility = View.GONE
                btnPost?.isEnabled = true
                btnPost?.alpha = 1f
                KinTraceAlert.show(act, "Could not share moment: ${err.message ?: "Network error"}")
            }
        )
    }

    override fun onDestroy() {
        ioExecutor.shutdownNow()
        super.onDestroy()
    }
}
