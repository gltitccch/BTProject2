package com.example.btproject2.ui.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.engine.KinshipTitleHelper
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.utils.DocumentHelper
import com.example.btproject2.utils.FamilyRecordsArchiveEngine

/**
 * Editorial hairline People Directory adapter matching KinTrace's Light Parchment & Dark Forest
 * Archival Chronicle & Vault design while preserving full RBAC/Privacy compatibility.
 */
class MemberAdapter(
    private var members: List<Person>,
    private val onItemClick: (Person) -> Unit,
    private val onEditClick: (Person) -> Unit,
    private val onDeleteClick: (Person) -> Unit = {},
    private val onAddChildClick: (Person) -> Unit = {},
    var isViewer: Boolean = false,
    var treePrivacy: PrivacySettings = PrivacySettings(),
    private val onMoreClick: (Person) -> Unit = onItemClick
) : RecyclerView.Adapter<MemberAdapter.MemberViewHolder>() {

    class MemberViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvAvatar: TextView = view.findViewById(R.id.tvAvatar)
        val ivAvatarPhoto: ImageView? = view.findViewById(R.id.ivAvatarPhoto)
        val tvMemberName: TextView = view.findViewById(R.id.tvMemberName)
        val tvMemberTag: TextView? = view.findViewById(R.id.tvMemberTag)
        val tvMemberInfo: TextView = view.findViewById(R.id.tvMemberInfo)
        val ivProofDoc: ImageView? = view.findViewById(R.id.ivProofDoc)
        val tvProofDocs: TextView? = view.findViewById(R.id.tvProofDocs)
        val ivProofVoice: ImageView? = view.findViewById(R.id.ivProofVoice)
        val tvProofVoices: TextView? = view.findViewById(R.id.tvProofVoices)
        val tvProofWarn: TextView? = view.findViewById(R.id.tvProofWarn)
        val btnMoreActions: View? = view.findViewById(R.id.btnMoreActions)
        val viewRowHairline: View? = view.findViewById(R.id.viewRowHairline)
        val btnAddChild: TextView? = view.findViewById(R.id.btnAddChild)
        val btnEdit: TextView? = view.findViewById(R.id.btnEdit)
        val btnDelete: TextView? = view.findViewById(R.id.btnDelete)
    }

    var allMembers: List<Person> = emptyList()
    var focalPerson: Person? = null
    private var generationMap: Map<String, Int> = emptyMap()
    private var validIdSetLower: Set<String> = emptySet()
    private var cachedKinshipTitles: Map<String, String> = emptyMap()
    private var lastTitleFocalId: String? = null
    private var lastTitleMembersRef: List<Person>? = null

    private fun resolveEffectiveFocal(): Person? {
        val pool = if (allMembers.isNotEmpty()) allMembers else members
        return focalPerson ?: FamilyRecordsArchiveEngine.resolveFocalSelfPerson(pool)
    }

    private fun getPrecomputedKinshipTitle(person: Person, effectiveFocal: Person?): String? {
        val pool = if (allMembers.isNotEmpty()) allMembers else members
        if (effectiveFocal != null && !FamilyLinkValidator.isSameId(effectiveFocal.id, person.id) && pool.isNotEmpty()) {
            if (lastTitleFocalId != effectiveFocal.id || lastTitleMembersRef !== pool) {
                cachedKinshipTitles = KinshipTitleHelper.resolveAllTitles(pool, effectiveFocal)
                lastTitleFocalId = effectiveFocal.id
                lastTitleMembersRef = pool
            }
            return cachedKinshipTitles[person.id]
        } else if (effectiveFocal != null && FamilyLinkValidator.isSameId(effectiveFocal.id, person.id)) {
            return if (person.lineageRole.isNotBlank() && !person.lineageRole.equals("MEMBER", ignoreCase = true)) {
                person.lineageRole
            } else {
                "You"
            }
        } else if (person.lineageRole.isNotBlank() && !person.lineageRole.equals("MEMBER", ignoreCase = true)) {
            return person.lineageRole
        }
        return null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MemberViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_family_member, parent, false)
        return MemberViewHolder(view)
    }

    override fun onBindViewHolder(holder: MemberViewHolder, position: Int) {
        val ctx = holder.itemView.context
        val person = members[position]

        val roleForMask = if (isViewer) {
            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
        } else {
            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR
        }
        val shouldHideDeceased = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, roleForMask)
        val shouldHideBirth = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(person, treePrivacy, roleForMask)
        val shouldHideDocs = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideDocuments(person, treePrivacy, roleForMask)

        val displayName = com.example.btproject2.utils.TreePrivacyPolicyEngine.displayNameFor(person, treePrivacy, roleForMask)
        holder.tvMemberName.text = displayName

        val effectiveFocal = resolveEffectiveFocal()
        val isSelf = effectiveFocal != null && FamilyLinkValidator.isSameId(effectiveFocal.id, person.id)
        val gen = GenerationHierarchyEngine.getGeneration(generationMap, person.id) ?: 1

        // Avatar photo or monogram medallion (Direction A Blue/Pink/Memorial parity)
        com.example.btproject2.utils.GenderMedallionPalette.bindAvatarMedallion(
            context = ctx,
            textView = holder.tvAvatar,
            photoView = holder.ivAvatarPhoto,
            person = person,
            initialsFallback = person.avatarMonogram.ifBlank { "?" },
            sizeDp = 40,
            strokeDp = 2.0f,
            hideDeceasedStyling = shouldHideDeceased
        )

        // Tag pill: "You" vs "Gen N"
        holder.tvMemberTag?.let { tag ->
            if (isSelf) {
                tag.text = "You"
                tag.setBackgroundResource(R.drawable.bg_rec_gap_badge)
                tag.setTextColor(ContextCompat.getColor(ctx, R.color.pillar_accent))
            } else {
                tag.text = "Gen $gen"
                tag.setBackgroundResource(R.drawable.bg_pillar_chip)
                tag.setTextColor(ContextCompat.getColor(ctx, R.color.pillar_ink_2))
            }
        }

        // Subtitle: Kinship + Lifespan/Origin (RA 10173 privacy-masked uniformly for Viewers)
        val kinship = getPrecomputedKinshipTitle(person, effectiveFocal)
        val parts = mutableListOf<String>()
        if (!kinship.isNullOrBlank()) parts.add(kinship)
        if (shouldHideDeceased) {
            parts.add("Protected")
            if (shouldHideBirth) {
                parts.add("Date Protected")
            } else {
                val bYr = FamilyLinkValidator.extractYear(person.birthDate)?.toString()
                if (bYr != null) parts.add("b. $bYr")
            }
        } else if (!person.isLiving) {
            val bYr = FamilyLinkValidator.extractYear(person.birthDate)?.toString()
            val dYr = FamilyLinkValidator.extractYear(person.deathDate)?.toString()
            val yearsText = when {
                shouldHideBirth -> "Memorial (Dates Protected)"
                bYr != null && dYr != null -> "$bYr – $dYr · Memorial"
                dYr != null -> "Passed $dYr · Memorial"
                bYr != null -> "b. $bYr · Memorial"
                else -> "Memorial"
            }
            parts.add(yearsText)
        } else {
            parts.add("Living")
            if (shouldHideBirth) {
                parts.add("Date Protected")
            } else {
                val bYr = FamilyLinkValidator.extractYear(person.birthDate)?.toString()
                if (bYr != null) parts.add("b. $bYr")
            }
        }
        val place = if (!shouldHideBirth) person.birthPlace.trim() else ""
        if (place.isNotEmpty()) parts.add(place)
        val poolForConsang = if (allMembers.isNotEmpty()) allMembers else members
        if (person.isVerifiedConsanguineousBirth &&
            FamilyLinkValidator.isActivelyProhibitedBirth(person, poolForConsang.associateBy { it.id.trim() })
        ) {
            parts.add("Biological Parentage")
        }
        val adoptIds = person.allAdoptiveParentIds()
        if (adoptIds.isNotEmpty()) {
            val pool = if (allMembers.isNotEmpty()) allMembers else members
            val firstAdopter = pool.find { cand -> adoptIds.any { FamilyLinkValidator.isSameId(it, cand.id) } }
            val adoptTag = if (firstAdopter != null) {
                when (com.example.btproject2.engine.RelativeAdoptionRuleEngine.describeExistingAdoptiveLink(firstAdopter, person, pool).classification) {
                    com.example.btproject2.engine.RelativeAdoptionRuleEngine.AdoptionClassification.STEP_PARENT -> "Step-Adopted"
                    com.example.btproject2.engine.RelativeAdoptionRuleEngine.AdoptionClassification.RELATIVE_4TH_DEGREE,
                    com.example.btproject2.engine.RelativeAdoptionRuleEngine.AdoptionClassification.EXTENDED_RELATIVE_5TH_PLUS -> "Relative Adopt"
                    com.example.btproject2.engine.RelativeAdoptionRuleEngine.AdoptionClassification.GENERAL_NON_RELATIVE -> "Adoptive"
                }
            } else "Adoptive"
            parts.add(adoptTag)
        }
        holder.tvMemberInfo.text = parts.joinToString(" · ")

        // Proof & Gap Strip (Respects RA 10173 document protection for Viewers)
        val docCount = if (shouldHideDocs) 0 else person.documents.size
        val isBirthVerified = !shouldHideDocs && person.isBirthCertVerified()
        val voiceCount = person.voiceCapsules.size
        val sageColor = ContextCompat.getColor(ctx, R.color.pillar_sage)
        val mutedColor = ContextCompat.getColor(ctx, R.color.pillar_ink_3)

        holder.tvProofDocs?.text = when {
            isBirthVerified && docCount > 0 -> "✓ Verified · $docCount"
            isBirthVerified -> "✓ Birth Verified"
            docCount == 1 -> "1 doc"
            else -> "$docCount docs"
        }
        holder.tvProofDocs?.setTextColor(if (isBirthVerified || docCount > 0) sageColor else mutedColor)
        holder.ivProofDoc?.setColorFilter(if (isBirthVerified || docCount > 0) sageColor else mutedColor)

        holder.tvProofVoices?.text = if (voiceCount == 1) "1 voice" else "$voiceCount voices"
        holder.tvProofVoices?.setTextColor(if (voiceCount > 0) sageColor else mutedColor)
        holder.ivProofVoice?.setColorFilter(if (voiceCount > 0) sageColor else mutedColor)

        val missingParents = com.example.btproject2.ui.activities.FamilyRecordsActivity.isMissingParents(person, validIdSetLower)
        val missingDob = person.birthDate.isBlank() && !shouldHideBirth
        holder.tvProofWarn?.let { warnView ->
            when {
                missingParents && gen > 1 -> {
                    warnView.text = "No parents"
                    warnView.visibility = View.VISIBLE
                }
                missingDob -> {
                    warnView.text = "Missing DOB"
                    warnView.visibility = View.VISIBLE
                }
                else -> warnView.visibility = View.GONE
            }
        }

        val bgRes = when {
            members.size <= 1 -> R.drawable.bg_rec_ledger_single
            position == 0 -> R.drawable.bg_rec_ledger_top
            position == members.lastIndex -> R.drawable.bg_rec_ledger_bottom
            else -> R.drawable.bg_rec_ledger_mid
        }
        holder.itemView.setBackgroundResource(bgRes)
        holder.viewRowHairline?.visibility = if (position == members.lastIndex) View.GONE else View.VISIBLE

        holder.itemView.setOnClickListener { onItemClick(person) }
        holder.btnMoreActions?.setOnClickListener { onMoreClick(person) }
        holder.btnAddChild?.setOnClickListener { onAddChildClick(person) }
        holder.btnEdit?.setOnClickListener { onEditClick(person) }
        holder.btnDelete?.setOnClickListener { onDeleteClick(person) }
    }

    override fun getItemCount() = members.size

    fun updateList(
        newMembers: List<Person>,
        all: List<Person> = allMembers,
        focal: Person? = focalPerson,
        viewerMode: Boolean = isViewer,
        privacy: PrivacySettings = treePrivacy,
        precomputedGenMap: Map<String, Int>? = null,
        precomputedKinshipTitles: Map<String, String>? = null
    ) {
        members = newMembers
        if (all.isNotEmpty()) allMembers = all
        focalPerson = focal
        isViewer = viewerMode
        treePrivacy = privacy

        val pool = if (allMembers.isNotEmpty()) allMembers else members
        validIdSetLower = pool.mapNotNull { it.id.trim().takeIf(String::isNotEmpty)?.lowercase() }.toSet()
        generationMap = when {
            precomputedGenMap != null -> precomputedGenMap
            pool.isNotEmpty() -> GenerationHierarchyEngine.computeGenerations1Based(pool)
            else -> emptyMap()
        }

        val effectiveFocal = resolveEffectiveFocal()
        if (precomputedKinshipTitles != null) {
            cachedKinshipTitles = precomputedKinshipTitles
            lastTitleFocalId = effectiveFocal?.id
            lastTitleMembersRef = pool
        } else if (effectiveFocal != null && pool.isNotEmpty()) {
            cachedKinshipTitles = KinshipTitleHelper.resolveAllTitles(pool, effectiveFocal)
            lastTitleFocalId = effectiveFocal.id
            lastTitleMembersRef = pool
        } else {
            cachedKinshipTitles = emptyMap()
            lastTitleFocalId = null
            lastTitleMembersRef = null
        }
        notifyDataSetChanged()
    }
}
