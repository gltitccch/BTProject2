package com.example.btproject2.ui.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.example.btproject2.models.Person
import com.example.btproject2.ui.views.VoiceWaveformView
import com.example.btproject2.utils.AudioTimeCapsuleEngine
import com.example.btproject2.utils.FamilyRecordsArchiveEngine
import com.example.btproject2.utils.FamilyRecordsArchiveEngine.ArchiveGapsSummary
import com.example.btproject2.utils.FamilyRecordsArchiveEngine.ArchivedDocumentItem
import com.example.btproject2.utils.FamilyRecordsArchiveEngine.ArchivedVoiceItem
import com.example.btproject2.utils.FamilyRecordsArchiveEngine.ChronicleEntry
import com.example.btproject2.utils.FamilyRecordsArchiveEngine.UpcomingMilestoneItem
import com.example.btproject2.utils.KinTraceAlert
import java.util.Locale

/**
 * Horizontal shelf adapter for Upcoming Birthdays, Memorials & Anniversaries inside Chronicle.
 */
class UpcomingMilestoneAdapter(
    private var items: List<UpcomingMilestoneItem>,
    private val onClick: (UpcomingMilestoneItem) -> Unit
) : RecyclerView.Adapter<UpcomingMilestoneAdapter.Holder>() {

    class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val tvDateBadge: TextView = v.findViewById(R.id.tvUpcomingDateBadge)
        val tvKind: TextView = v.findViewById(R.id.tvUpcomingKind)
        val tvName: TextView = v.findViewById(R.id.tvUpcomingName)
        val tvSub: TextView = v.findViewById(R.id.tvUpcomingSub)
    }

    fun submit(newItems: List<UpcomingMilestoneItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_upcoming_milestone_card, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.tvDateBadge.text = "${item.monthShort} ${item.dayOfMonth}"
        holder.tvKind.text = item.kindLabel
        holder.tvName.text = item.milestone.personName
        holder.tvSub.text = when (item.milestone.daysUntil) {
            0 -> "Today"
            1 -> "Tomorrow"
            else -> "In ${item.milestone.daysUntil} days"
        }
        holder.itemView.setOnClickListener { onClick(item) }
    }

    override fun getItemCount() = items.size
}

/**
 * Decade-grouped Whole-Clan Chronicle Timeline adapter.
 */
class ClanChronicleAdapter(
    private val onEventClick: (ChronicleEntry) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class Row {
        data class DecadeHeader(val decadeLabel: String) : Row()
        data class EventRow(val entry: ChronicleEntry) : Row()
    }

    private var rows: List<Row> = emptyList()

    fun submitEntries(entries: List<ChronicleEntry>) {
        val built = mutableListOf<Row>()
        var lastDecade = ""
        for (e in entries) {
            if (e.decadeLabel != lastDecade) {
                lastDecade = e.decadeLabel
                built.add(Row.DecadeHeader(e.decadeLabel))
            }
            built.add(Row.EventRow(e))
        }
        rows = built
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int) = when (rows[position]) {
        is Row.DecadeHeader -> 0
        is Row.EventRow -> 1
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == 0) {
            DecadeHolder(inflater.inflate(R.layout.item_chronicle_decade_header, parent, false))
        } else {
            EventHolder(inflater.inflate(R.layout.item_chronicle_event, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.DecadeHeader -> (holder as DecadeHolder).tvDecade.text = row.decadeLabel
            is Row.EventRow -> {
                val h = holder as EventHolder
                val ctx = h.itemView.context
                val e = row.entry
                h.tvYearType.text = "${e.year} · ${e.type.label.uppercase(Locale.US)}"
                val accentColor = when (e.type) {
                    FamilyRecordsArchiveEngine.ChronicleEventType.BIRTH -> R.color.pillar_sage
                    FamilyRecordsArchiveEngine.ChronicleEventType.MARRIAGE,
                    FamilyRecordsArchiveEngine.ChronicleEventType.REMARRIAGE -> R.color.pillar_accent
                    FamilyRecordsArchiveEngine.ChronicleEventType.MEMORIAL -> R.color.pillar_slate
                }
                h.tvYearType.setTextColor(ContextCompat.getColor(ctx, accentColor))
                h.tvTitle.text = e.title
                h.tvDetail.text = e.detail
                h.card.setOnClickListener { onEventClick(e) }
            }
        }
    }

    override fun getItemCount() = rows.size

    class DecadeHolder(v: View) : RecyclerView.ViewHolder(v) {
        val tvDecade: TextView = v.findViewById(R.id.tvDecadeLabel)
    }

    class EventHolder(v: View) : RecyclerView.ViewHolder(v) {
        val card: View = v.findViewById(R.id.cardChronicleEvent)
        val tvYearType: TextView = v.findViewById(R.id.tvChronicleYearType)
        val tvTitle: TextView = v.findViewById(R.id.tvChronicleTitle)
        val tvDetail: TextView = v.findViewById(R.id.tvChronicleDetail)
    }
}

/**
 * 2-column Civil & Proof Document folio vault adapter.
 */
class ArchiveDocumentAdapter(
    private var items: List<ArchivedDocumentItem>,
    private val onDocClick: (ArchivedDocumentItem) -> Unit
) : RecyclerView.Adapter<ArchiveDocumentAdapter.Holder>() {

    class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val spine: View = v.findViewById(R.id.viewDocSpine)
        val kicker: TextView = v.findViewById(R.id.tvDocCategoryKicker)
        val seal: TextView = v.findViewById(R.id.tvDocTypeSeal)
        val title: TextView = v.findViewById(R.id.tvDocTitle)
        val owner: TextView = v.findViewById(R.id.tvDocOwner)
        val meta: TextView = v.findViewById(R.id.tvDocMeta)
    }

    fun submit(newItems: List<ArchivedDocumentItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_archive_doc_card, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context
        val doc = item.document
        val isSage = doc.category.contains("Marriage", ignoreCase = true) ||
            doc.category.contains("Government", ignoreCase = true)
        val tintColor = ContextCompat.getColor(ctx, if (isSage) R.color.pillar_sage else R.color.pillar_accent)

        holder.spine.setBackgroundColor(tintColor)
        holder.kicker.setTextColor(tintColor)
        holder.kicker.text = doc.category.ifBlank { "Archive Document" }.uppercase(Locale.US)
        holder.seal.text = doc.fileType.ifBlank { "FILE" }.uppercase(Locale.US)
        holder.title.text = doc.name.ifBlank { "Untitled Document" }
        holder.owner.text = item.person.standardDisplayName.ifBlank {
            "${item.person.firstName} ${item.person.lastName}".trim()
        }
        val sizePart = doc.fileSize.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        holder.meta.text = "Gen ${item.generation}$sizePart"
        holder.itemView.setOnClickListener { onDocClick(item) }
    }

    override fun getItemCount() = items.size
}

/**
 * Clan-wide Voice Capsule listening library adapter wired to [AudioTimeCapsuleEngine].
 */
class ArchiveVoiceAdapter(
    private var items: List<ArchivedVoiceItem>,
    private val onSpeakerClick: (Person) -> Unit
) : RecyclerView.Adapter<ArchiveVoiceAdapter.Holder>() {

    class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val btnPlay: ImageButton = v.findViewById(R.id.btnPlayArchiveVoice)
        val tvTitle: TextView = v.findViewById(R.id.tvVoiceTitle)
        val tvSpeaker: TextView = v.findViewById(R.id.tvVoiceSpeaker)
        val tvPrompt: TextView = v.findViewById(R.id.tvVoicePrompt)
        val waveform: VoiceWaveformView = v.findViewById(R.id.waveformVoice)
        val tvDuration: TextView = v.findViewById(R.id.tvVoiceDuration)
    }

    private var activeCapsuleId: String? = null
    private var currentProgressSec: Int = 0
    private var totalDurationSec: Int = 1

    fun submit(newItems: List<ArchivedVoiceItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun clearActivePlaybackUi() {
        activeCapsuleId = null
        currentProgressSec = 0
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_archive_voice_card, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val cap = item.capsule
        val ctx = holder.itemView.context

        holder.tvTitle.text = cap.title.ifBlank { "Family Memory" }
        val ownerName = item.person.standardDisplayName.ifBlank {
            "${item.person.firstName} ${item.person.lastName}".trim()
        }
        holder.tvSpeaker.text = "$ownerName · Gen ${item.generation}"
        if (cap.promptQuestion.isNotBlank()) {
            holder.tvPrompt.text = "\"${cap.promptQuestion.trim().trim('"')}\""
            holder.tvPrompt.visibility = View.VISIBLE
        } else {
            holder.tvPrompt.visibility = View.GONE
        }

        val isThisActive = (activeCapsuleId == cap.id) &&
            (AudioTimeCapsuleEngine.activeAudioUri == cap.audioUri || cap.audioUri.isBlank())
        val isPlayingNow = isThisActive && AudioTimeCapsuleEngine.isCurrentlyPlaying
        holder.btnPlay.setImageResource(if (isPlayingNow) R.drawable.ic_rec_pause else R.drawable.ic_rec_play)

        val fallbackTotal = cap.durationSeconds.coerceAtLeast(1)
        val ratio = if (isThisActive) {
            (currentProgressSec.toFloat() / totalDurationSec.coerceAtLeast(1)).coerceIn(0f, 1f)
        } else {
            0f
        }
        holder.waveform.setPlaybackState(isPlayingNow, ratio)
        holder.tvDuration.text = if (isThisActive) {
            "${AudioTimeCapsuleEngine.formatSeconds(currentProgressSec)} / ${AudioTimeCapsuleEngine.formatSeconds(totalDurationSec)}"
        } else {
            cap.durationFormatted.ifBlank { AudioTimeCapsuleEngine.formatSeconds(fallbackTotal) }
        }

        holder.tvSpeaker.setOnClickListener { onSpeakerClick(item.person) }
        holder.btnPlay.setOnClickListener {
            if (isPlayingNow) {
                AudioTimeCapsuleEngine.pauseAudio()
                notifyDataSetChanged()
            } else if (isThisActive && !AudioTimeCapsuleEngine.isCurrentlyPlaying) {
                AudioTimeCapsuleEngine.resumeAudio()
                notifyDataSetChanged()
            } else {
                activeCapsuleId = cap.id
                currentProgressSec = 0
                totalDurationSec = fallbackTotal
                val started = AudioTimeCapsuleEngine.playAudio(
                    context = ctx,
                    audioUri = cap.audioUri,
                    audioBase64 = cap.audioBase64,
                    onProgress = { cur, tot ->
                        currentProgressSec = cur
                        totalDurationSec = tot.coerceAtLeast(1)
                        holder.itemView.post {
                            if (activeCapsuleId == cap.id) {
                                holder.tvDuration.text = "${AudioTimeCapsuleEngine.formatSeconds(cur)} / ${AudioTimeCapsuleEngine.formatSeconds(totalDurationSec)}"
                                holder.waveform.setPlaybackState(true, cur.toFloat() / totalDurationSec)
                            }
                        }
                    },
                    onCompletion = {
                        holder.itemView.post {
                            clearActivePlaybackUi()
                        }
                    }
                )
                if (!started) {
                    activeCapsuleId = null
                    KinTraceAlert.warning(ctx, "Audio Unavailable", "Could not play this recording on this device.")
                }
                notifyDataSetChanged()
            }
        }
    }

    override fun getItemCount() = items.size
}

/**
 * Grouped research checklist adapter for Missing Parents, Missing Dates/Flags, and Missing Proof Docs.
 */
class ArchiveGapAdapter(
    private val onFixPerson: (Person, GapBucketKind) -> Unit
) : RecyclerView.Adapter<ArchiveGapAdapter.Holder>() {

    enum class GapBucketKind(val ctaLabel: String) {
        MISSING_PARENTS("Link"),
        MISSING_DATES("Fix"),
        MISSING_DOCS("Attach")
    }

    data class GapGroup(
        val kind: GapBucketKind,
        val title: String,
        val subtitle: String,
        val members: List<Person>
    )

    class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val ivIcon: ImageView = v.findViewById(R.id.ivGapIcon)
        val tvTitle: TextView = v.findViewById(R.id.tvGapGroupTitle)
        val tvSub: TextView = v.findViewById(R.id.tvGapGroupSub)
        val tvCount: TextView = v.findViewById(R.id.tvGapGroupCount)
        val containerRows: LinearLayout = v.findViewById(R.id.containerGapRows)
        val btnExpand: TextView = v.findViewById(R.id.btnGapExpand)
    }

    private var groups: List<GapGroup> = emptyList()
    private var isViewerMode: Boolean = false
    private val expandedKinds = mutableSetOf<GapBucketKind>()

    fun submit(summary: ArchiveGapsSummary, viewerMode: Boolean) {
        isViewerMode = viewerMode
        val built = mutableListOf<GapGroup>()
        if (summary.missingParents.isNotEmpty()) {
            built.add(
                GapGroup(
                    kind = GapBucketKind.MISSING_PARENTS,
                    title = "Missing Parent Links",
                    subtitle = "${summary.missingParents.size} relative(s) not yet connected upward",
                    members = summary.missingParents
                )
            )
        }
        if (summary.missingDatesOrConflicts.isNotEmpty()) {
            built.add(
                GapGroup(
                    kind = GapBucketKind.MISSING_DATES,
                    title = "Missing Dates & Flags",
                    subtitle = "${summary.missingDatesOrConflicts.size} record(s) missing birth date or flagged",
                    members = summary.missingDatesOrConflicts
                )
            )
        }
        if (summary.missingProofDocs.isNotEmpty()) {
            built.add(
                GapGroup(
                    kind = GapBucketKind.MISSING_DOCS,
                    title = "No Proof Document Yet",
                    subtitle = "${summary.missingProofDocs.size} relative(s) have zero PSA/civil scans",
                    members = summary.missingProofDocs
                )
            )
        }
        groups = built
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_archive_gap_group, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val group = groups[position]
        val ctx = holder.itemView.context

        holder.tvTitle.text = group.title
        holder.tvSub.text = group.subtitle
        holder.tvCount.text = group.members.size.toString()

        when (group.kind) {
            GapBucketKind.MISSING_PARENTS -> {
                holder.ivIcon.setImageResource(R.drawable.ic_rec_people)
                holder.ivIcon.setBackgroundResource(R.drawable.bg_pillar_ic_copper)
                holder.ivIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.pillar_accent))
            }
            GapBucketKind.MISSING_DATES -> {
                holder.ivIcon.setImageResource(R.drawable.ic_rec_alert_triangle)
                holder.ivIcon.setBackgroundResource(R.drawable.bg_pillar_ic_danger)
                holder.ivIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.danger))
            }
            GapBucketKind.MISSING_DOCS -> {
                holder.ivIcon.setImageResource(R.drawable.ic_rec_docs)
                holder.ivIcon.setBackgroundResource(R.drawable.bg_pillar_ic_sage)
                holder.ivIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.pillar_sage))
            }
        }

        val isExpanded = expandedKinds.contains(group.kind)
        val previewLimit = 5
        val visibleRows = if (isExpanded) group.members else group.members.take(previewLimit)

        holder.containerRows.removeAllViews()
        val hairColor = ContextCompat.getColor(ctx, R.color.pillar_border_hair)
        val inkColor = ContextCompat.getColor(ctx, R.color.pillar_ink)
        val ink2Color = ContextCompat.getColor(ctx, R.color.pillar_ink_2)
        val accentColor = ContextCompat.getColor(ctx, R.color.pillar_accent)

        for (p in visibleRows) {
            val hairline = View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 2)
                setBackgroundColor(hairColor)
            }
            holder.containerRows.addView(hairline)

            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, 22, 0, 22)
            }

            val textCol = LinearLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                orientation = LinearLayout.VERTICAL
            }
            val nameTv = TextView(ctx).apply {
                text = p.standardDisplayName.ifBlank { "${p.firstName} ${p.lastName}".trim() }
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(inkColor)
            }
            val subTv = TextView(ctx).apply {
                text = when (group.kind) {
                    GapBucketKind.MISSING_PARENTS -> if (p.isLiving) "Living · No parent linked" else "Memorial · No parent linked"
                    GapBucketKind.MISSING_DATES -> if (p.birthDate.isBlank()) "Birth date missing" else "Timeline flag needs review"
                    GapBucketKind.MISSING_DOCS -> "Attach PSA birth, marriage, or ID scan"
                }
                textSize = 11.2f
                setTextColor(ink2Color)
            }
            textCol.addView(nameTv)
            textCol.addView(subTv)
            row.addView(textCol)

            if (!isViewerMode) {
                val btn = TextView(ctx).apply {
                    text = group.kind.ctaLabel
                    textSize = 11f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(accentColor)
                    setBackgroundResource(R.drawable.bg_rec_gap_badge)
                    setPadding(28, 12, 28, 12)
                    setOnClickListener { onFixPerson(p, group.kind) }
                }
                row.addView(btn)
            }
            holder.containerRows.addView(row)
        }

        val remaining = group.members.size - visibleRows.size
        if (group.members.size > previewLimit) {
            holder.btnExpand.visibility = View.VISIBLE
            holder.btnExpand.text = if (isExpanded) "Show fewer items" else "Show all ${group.members.size} items ($remaining more)"
            holder.btnExpand.setOnClickListener {
                if (isExpanded) expandedKinds.remove(group.kind) else expandedKinds.add(group.kind)
                notifyItemChanged(position)
            }
        } else {
            holder.btnExpand.visibility = View.GONE
        }
    }

    override fun getItemCount() = groups.size
}

/**
 * Lightweight searchable member selector adapter for Docs & Voices picker sheets.
 */
class SimpleMemberPickAdapter(
    private var items: List<Person>,
    private val onPick: (Person) -> Unit
) : RecyclerView.Adapter<SimpleMemberPickAdapter.Holder>() {

    class Holder(v: View) : RecyclerView.ViewHolder(v) {
        val avatar: TextView = v.findViewById(android.R.id.text1)
        val sub: TextView = v.findViewById(android.R.id.text2)
    }

    fun submit(newItems: List<Person>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val ctx = parent.context
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            setBackgroundResource(R.drawable.bg_pillar_btn_secondary)
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
        }
        val t1 = TextView(ctx).apply {
            id = android.R.id.text1
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(ctx, R.color.pillar_ink))
        }
        val t2 = TextView(ctx).apply {
            id = android.R.id.text2
            textSize = 11.5f
            setTextColor(ContextCompat.getColor(ctx, R.color.pillar_ink_2))
        }
        root.addView(t1)
        root.addView(t2)
        return Holder(root)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val p = items[position]
        holder.avatar.text = p.standardDisplayName.ifBlank { "${p.firstName} ${p.lastName}".trim() }
        val status = if (p.isLiving) "Living" else "Memorial"
        holder.sub.text = "$status · ${p.documents.size} doc(s) · ${p.voiceCapsules.size} voice clip(s)"
        holder.itemView.setOnClickListener { onPick(p) }
    }

    override fun getItemCount() = items.size
}
