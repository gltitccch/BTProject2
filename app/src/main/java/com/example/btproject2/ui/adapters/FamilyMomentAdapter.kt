package com.example.btproject2.ui.adapters

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.cardview.widget.CardView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.example.btproject2.models.FamilyMoment
import com.example.btproject2.models.MomentPhoto
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.utils.FamilyMomentPolicy
import com.example.btproject2.utils.KinshipNodeLabelHelper
import com.example.btproject2.utils.MomentPhotoStorageHelper
import com.example.btproject2.utils.TreePrivacyPolicyEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class FamilyMomentAdapter(
    private val context: Context,
    private val onPhotoClicked: (moment: FamilyMoment, photoIndex: Int) -> Unit,
    private val onTaggedPersonClicked: (personId: String) -> Unit,
    private val onReactionClicked: (moment: FamilyMoment, reactionType: String) -> Unit,
    private val onSendCommentClicked: (moment: FamilyMoment, commentText: String) -> Unit,
    private val onDeleteClicked: (moment: FamilyMoment) -> Unit
) : RecyclerView.Adapter<FamilyMomentAdapter.MomentViewHolder>() {

    private var moments: List<FamilyMoment> = emptyList()
    private var personsById: Map<String, Person> = emptyMap()
    private var resolvedTitles: Map<String, String> = emptyMap()
    private var focalPersonId: String = ""
    private var currentUserId: String = ""
    private var currentRoleString: String = "Viewer"
    private var isTreeOwner: Boolean = false
    private var privacySettings: PrivacySettings? = null
    private var effectiveRole: TreePrivacyPolicyEngine.EffectiveTreeRole =
        TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER

    private val decodeExecutor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dateFormatter = SimpleDateFormat("MMM d, yyyy", Locale.US)

    fun updateData(
        newMoments: List<FamilyMoment>,
        allPersons: List<Person>,
        titlesMap: Map<String, String>,
        focalId: String,
        userId: String,
        roleString: String,
        ownerFlag: Boolean,
        privacy: PrivacySettings?,
        effectiveTreeRole: TreePrivacyPolicyEngine.EffectiveTreeRole
    ) {
        moments = newMoments
        personsById = allPersons.associateBy { it.id }
        resolvedTitles = titlesMap
        focalPersonId = focalId
        currentUserId = userId
        currentRoleString = roleString
        isTreeOwner = ownerFlag
        privacySettings = privacy
        effectiveRole = effectiveTreeRole
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MomentViewHolder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_family_moment, parent, false)
        return MomentViewHolder(v)
    }

    override fun getItemCount(): Int = moments.size

    override fun onBindViewHolder(holder: MomentViewHolder, position: Int) {
        holder.bind(moments[position])
    }

    private fun resolveShortTitle(personId: String, fallbackUserId: String): String {
        if (personId.isNotBlank() && personId == focalPersonId) return "You"
        if (personId.isBlank() && fallbackUserId.isNotBlank() && fallbackUserId == currentUserId) return "You"
        val person = personsById[personId]
        val hideIdentity = person != null &&
            TreePrivacyPolicyEngine.shouldHideIdentity(person, privacySettings, effectiveRole)
        val raw = if (personId.isNotBlank()) resolvedTitles[personId].orEmpty() else ""
        return KinshipNodeLabelHelper.formatShortNodeLabel(
            rawTitle = raw,
            isFocal = (personId.isNotBlank() && personId == focalPersonId),
            hideIdentity = hideIdentity
        )
    }

    private fun initialsOf(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            parts.size >= 2 -> "${parts.first().first()}${parts.last().first()}".uppercase(Locale.US)
            parts.size == 1 -> parts.first().take(2).uppercase(Locale.US)
            else -> "FM"
        }
    }

    private fun bindPhotoIntoImageView(imageView: ImageView, photo: MomentPhoto) {
        val key = photo.id.ifBlank { photo.hashCode().toString() }
        imageView.tag = key
        val mem = MomentPhotoStorageHelper.getMemoryCachedBitmap(photo)
        if (mem != null) {
            imageView.setImageBitmap(mem)
            return
        }
        imageView.setImageDrawable(null)
        decodeExecutor.execute {
            val bmp = MomentPhotoStorageHelper.loadBitmap(context.applicationContext, photo)
            mainHandler.post {
                if (imageView.tag == key && bmp != null) {
                    imageView.setImageBitmap(bmp)
                }
            }
        }
    }

    inner class MomentViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvAuthorInitials: TextView = itemView.findViewById(R.id.tvMomentAuthorInitials)
        private val tvAuthorName: TextView = itemView.findViewById(R.id.tvMomentAuthorName)
        private val tvAuthorRelPill: TextView = itemView.findViewById(R.id.tvMomentAuthorRelPill)
        private val tvMetaSub: TextView = itemView.findViewById(R.id.tvMomentMetaSub)
        private val tvOccasionPill: TextView = itemView.findViewById(R.id.tvMomentOccasionPill)
        private val tvCaption: TextView = itemView.findViewById(R.id.tvMomentCaption)

        private val cardPhotoSingle: CardView = itemView.findViewById(R.id.cardPhotoSingle)
        private val ivPhotoSingle: ImageView = itemView.findViewById(R.id.ivPhotoSingle)
        private val layoutPhotosDouble: LinearLayout = itemView.findViewById(R.id.layoutPhotosDouble)
        private val ivPhotoDouble1: ImageView = itemView.findViewById(R.id.ivPhotoDouble1)
        private val ivPhotoDouble2: ImageView = itemView.findViewById(R.id.ivPhotoDouble2)
        private val layoutPhotosTriple: LinearLayout = itemView.findViewById(R.id.layoutPhotosTriple)
        private val ivPhotoTriple1: ImageView = itemView.findViewById(R.id.ivPhotoTriple1)
        private val ivPhotoTriple2: ImageView = itemView.findViewById(R.id.ivPhotoTriple2)
        private val ivPhotoTriple3: ImageView = itemView.findViewById(R.id.ivPhotoTriple3)

        private val scrollTagged: HorizontalScrollView = itemView.findViewById(R.id.scrollTaggedRelatives)
        private val layoutTaggedChips: LinearLayout = itemView.findViewById(R.id.layoutTaggedRelativesChips)

        private val btnReactHeart: LinearLayout = itemView.findViewById(R.id.btnMomentReactHeart)
        private val ivHeartIcon: ImageView = itemView.findViewById(R.id.ivMomentHeartIcon)
        private val tvHeartCount: TextView = itemView.findViewById(R.id.tvMomentHeartCount)
        private val btnReactSecondary: LinearLayout = itemView.findViewById(R.id.btnMomentReactSecondary)
        private val ivSecondaryIcon: ImageView = itemView.findViewById(R.id.ivMomentSecondaryIcon)
        private val tvSecondaryCount: TextView = itemView.findViewById(R.id.tvMomentSecondaryCount)
        private val btnDelete: TextView = itemView.findViewById(R.id.btnMomentDelete)

        private val rowLikedBy: LinearLayout = itemView.findViewById(R.id.rowMomentLikedBy)
        private val tvLikedBy: TextView = itemView.findViewById(R.id.tvMomentLikedBy)
        private val layoutCommentsList: LinearLayout = itemView.findViewById(R.id.layoutMomentCommentsList)
        private val etCommentInput: EditText = itemView.findViewById(R.id.etMomentCommentInput)
        private val btnCommentSend: TextView = itemView.findViewById(R.id.btnMomentCommentSend)

        fun bind(m: FamilyMoment) {
            val authorDisplay = m.authorName.ifBlank { "Family Member" }
            tvAuthorInitials.text = initialsOf(authorDisplay)
            tvAuthorName.text = authorDisplay

            val relLabel = resolveShortTitle(m.authorPersonId, m.authorUserId)
                .ifBlank { m.authorRole.ifBlank { "Member" } }
            tvAuthorRelPill.text = relLabel

            val authorPerson = personsById[m.authorPersonId]
            val isFemale = authorPerson?.gender.equals("Female", ignoreCase = true)
            val isMale = authorPerson?.gender.equals("Male", ignoreCase = true)
            when {
                m.authorUserId == currentUserId -> {
                    tvAuthorInitials.setTextColor(ContextCompat.getColor(context, R.color.pillar_accent))
                    tvAuthorRelPill.setTextColor(ContextCompat.getColor(context, R.color.pillar_accent))
                }
                isFemale -> {
                    tvAuthorInitials.setTextColor(ContextCompat.getColor(context, R.color.pillar_rose))
                    tvAuthorRelPill.setTextColor(ContextCompat.getColor(context, R.color.pillar_rose))
                }
                isMale -> {
                    tvAuthorInitials.setTextColor(ContextCompat.getColor(context, R.color.pillar_slate))
                    tvAuthorRelPill.setTextColor(ContextCompat.getColor(context, R.color.pillar_slate))
                }
                else -> {
                    tvAuthorInitials.setTextColor(ContextCompat.getColor(context, R.color.pillar_ink_2))
                    tvAuthorRelPill.setTextColor(ContextCompat.getColor(context, R.color.pillar_ink_2))
                }
            }

            val datePart = m.momentDateLabel.ifBlank {
                if (m.createdAt > 0L) dateFormatter.format(Date(m.createdAt)) else "Recently"
            }
            tvMetaSub.text = if (m.place.isNotBlank()) "$datePart · ${m.place}" else datePart
            tvOccasionPill.text = m.occasion.ifBlank { FamilyMoment.OCCASION_REUNION }

            tvCaption.text = m.caption
            tvCaption.visibility = if (m.caption.isBlank()) View.GONE else View.VISIBLE

            // Bind 1, 2, or 3 photos
            cardPhotoSingle.visibility = View.GONE
            layoutPhotosDouble.visibility = View.GONE
            layoutPhotosTriple.visibility = View.GONE
            when (m.photos.size) {
                1 -> {
                    cardPhotoSingle.visibility = View.VISIBLE
                    bindPhotoIntoImageView(ivPhotoSingle, m.photos[0])
                    ivPhotoSingle.setOnClickListener { onPhotoClicked(m, 0) }
                }
                2 -> {
                    layoutPhotosDouble.visibility = View.VISIBLE
                    bindPhotoIntoImageView(ivPhotoDouble1, m.photos[0])
                    bindPhotoIntoImageView(ivPhotoDouble2, m.photos[1])
                    ivPhotoDouble1.setOnClickListener { onPhotoClicked(m, 0) }
                    ivPhotoDouble2.setOnClickListener { onPhotoClicked(m, 1) }
                }
                else -> if (m.photos.size >= 3) {
                    layoutPhotosTriple.visibility = View.VISIBLE
                    bindPhotoIntoImageView(ivPhotoTriple1, m.photos[0])
                    bindPhotoIntoImageView(ivPhotoTriple2, m.photos[1])
                    bindPhotoIntoImageView(ivPhotoTriple3, m.photos[2])
                    ivPhotoTriple1.setOnClickListener { onPhotoClicked(m, 0) }
                    ivPhotoTriple2.setOnClickListener { onPhotoClicked(m, 1) }
                    ivPhotoTriple3.setOnClickListener { onPhotoClicked(m, 2) }
                }
            }

            // Bind tagged relatives strip
            layoutTaggedChips.removeAllViews()
            val validTags = m.taggedPersonIds.mapNotNull { pid -> personsById[pid] }
            if (validTags.isEmpty()) {
                scrollTagged.visibility = View.GONE
            } else {
                scrollTagged.visibility = View.VISIBLE
                val density = context.resources.displayMetrics.density
                val withLabel = TextView(context).apply {
                    text = "With:"
                    textSize = 11f
                    setTextColor(ContextCompat.getColor(context, R.color.pillar_ink_3))
                    setPadding(0, 0, (6 * density).toInt(), 0)
                }
                layoutTaggedChips.addView(withLabel)

                validTags.forEach { person ->
                    val displayName = TreePrivacyPolicyEngine.displayNameFor(person, privacySettings, effectiveRole)
                    val rel = resolveShortTitle(person.id, "")
                    val chipText = if (rel.isNotBlank()) "$displayName · $rel" else displayName
                    val chip = TextView(context).apply {
                        text = chipText
                        textSize = 11f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(ContextCompat.getColor(context, R.color.pillar_ink))
                        setBackgroundResource(R.drawable.bg_moment_pill_idle)
                        setPadding((9 * density).toInt(), (4 * density).toInt(), (9 * density).toInt(), (4 * density).toInt())
                        val lp = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        )
                        lp.marginEnd = (6 * density).toInt()
                        layoutParams = lp
                        setOnClickListener { onTaggedPersonClicked(person.id) }
                    }
                    layoutTaggedChips.addView(chip)
                }
            }

            // Reactions (Heart + Candle for Memorial, Heart + Celebrate otherwise)
            val myReact = m.userReaction(currentUserId)
            val isMemorial = m.occasion.equals(FamilyMoment.OCCASION_MEMORIAL, ignoreCase = true)
            val secondaryKey = if (isMemorial) FamilyMoment.REACTION_CANDLE else FamilyMoment.REACTION_CELEBRATE

            val heartActive = myReact.equals(FamilyMoment.REACTION_HEART, ignoreCase = true)
            tvHeartCount.text = m.countReaction(FamilyMoment.REACTION_HEART).toString()
            ivHeartIcon.setImageResource(if (heartActive) R.drawable.ic_heart_filled else R.drawable.ic_heart_minimal)
            btnReactHeart.setBackgroundResource(if (heartActive) R.drawable.bg_moment_pill_soft else R.drawable.bg_moment_pill_idle)
            val heartTint = ContextCompat.getColor(context, if (heartActive) R.color.pillar_accent else R.color.pillar_ink_2)
            ivHeartIcon.setColorFilter(heartTint)
            tvHeartCount.setTextColor(heartTint)
            btnReactHeart.setOnClickListener { onReactionClicked(m, FamilyMoment.REACTION_HEART) }

            val secActive = myReact.equals(secondaryKey, ignoreCase = true)
            tvSecondaryCount.text = m.countReaction(secondaryKey).toString()
            ivSecondaryIcon.setImageResource(if (isMemorial) R.drawable.ic_candle_minimal else R.drawable.ic_spark_minimal)
            btnReactSecondary.setBackgroundResource(if (secActive) R.drawable.bg_moment_pill_soft else R.drawable.bg_moment_pill_idle)
            val secTint = ContextCompat.getColor(context, if (secActive) R.color.pillar_accent else R.color.pillar_ink_2)
            ivSecondaryIcon.setColorFilter(secTint)
            tvSecondaryCount.setTextColor(secTint)
            btnReactSecondary.setOnClickListener { onReactionClicked(m, secondaryKey) }

            // Moderation / Delete button
            val canDelete = FamilyMomentPolicy.canDeleteMoment(
                moment = m,
                currentUserId = currentUserId,
                role = currentRoleString,
                isTreeOwner = isTreeOwner
            )
            if (canDelete) {
                btnDelete.visibility = View.VISIBLE
                btnDelete.text = if (m.authorUserId != currentUserId) "Remove" else "Delete"
                btnDelete.setOnClickListener { onDeleteClicked(m) }
            } else {
                btnDelete.visibility = View.GONE
            }

            // Quiet inline liked-by summary
            val reactorsLine = FamilyMomentPolicy.formatReactorsSummary(m.reactions, m.reactionNames, currentUserId)
            if (reactorsLine.isNotEmpty()) {
                rowLikedBy.visibility = View.VISIBLE
                tvLikedBy.text = "♥  $reactorsLine"
            } else {
                rowLikedBy.visibility = View.GONE
            }

            // Inline comments
            layoutCommentsList.removeAllViews()
            val density = context.resources.displayMetrics.density
            m.comments.forEach { c ->
                val rel = resolveShortTitle(c.authorPersonId, c.authorUserId)
                val prefix = if (rel.isNotBlank()) "${c.authorName} ($rel): " else "${c.authorName}: "
                val sb = SpannableStringBuilder(prefix + c.text)
                sb.setSpan(StyleSpan(Typeface.BOLD), 0, c.authorName.length.coerceAtMost(prefix.length), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val line = TextView(context).apply {
                    text = sb
                    textSize = 12f
                    setTextColor(ContextCompat.getColor(context, R.color.pillar_ink))
                    setPadding(0, 0, 0, (4 * density).toInt())
                }
                layoutCommentsList.addView(line)
            }

            // Comment input
            etCommentInput.setText("")
            btnCommentSend.setOnClickListener {
                val txt = etCommentInput.text?.toString()?.trim().orEmpty()
                if (txt.isNotEmpty()) {
                    etCommentInput.setText("")
                    onSendCommentClicked(m, txt)
                }
            }
            etCommentInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    val txt = etCommentInput.text?.toString()?.trim().orEmpty()
                    if (txt.isNotEmpty()) {
                        etCommentInput.setText("")
                        onSendCommentClicked(m, txt)
                    }
                    true
                } else {
                    false
                }
            }
        }
    }
}
