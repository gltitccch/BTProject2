package com.example.btproject2.utils

import com.example.btproject2.engine.FamilyLinkValidator
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.models.AttachedDocument
import com.example.btproject2.models.Person
import com.example.btproject2.models.VoiceCapsule
import com.example.btproject2.ui.activities.FamilyRecordsActivity
import com.example.btproject2.ui.adapters.TreeMemberAdapter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Pure Kotlin read-only archive aggregation & chronology engine powering the redesigned
 * Family Records "Archival Chronicle & Vault" experience.
 *
 * Keeps all heavy logic deterministic, privacy-aware (RA 10173), and 100% unit-testable
 * without Android View or Firestore dependencies.
 */
object FamilyRecordsArchiveEngine {

    enum class ChronicleEventType(val label: String) {
        BIRTH("Birth"),
        MARRIAGE("Marriage"),
        REMARRIAGE("Remarriage"),
        MEMORIAL("Memorial")
    }

    data class ChronicleEntry(
        val id: String,
        val decadeLabel: String,
        val year: String,
        val sortYear: Int,
        val type: ChronicleEventType,
        val title: String,
        val detail: String,
        val primaryPersonId: String,
        val secondaryPersonId: String? = null
    )

    data class UpcomingMilestoneItem(
        val milestone: HeritageMilestoneEngine.Milestone,
        val monthShort: String,
        val dayOfMonth: String,
        val kindLabel: String
    )

    data class ArchivedDocumentItem(
        val person: Person,
        val document: AttachedDocument,
        val generation: Int
    )

    data class ArchivedVoiceItem(
        val person: Person,
        val capsule: VoiceCapsule,
        val generation: Int
    )

    data class ArchiveGapsSummary(
        val missingParents: List<Person>,
        val missingDatesOrConflicts: List<Person>,
        val missingProofDocs: List<Person>,
        val readinessPercent: Int,
        val totalActionCount: Int
    )

    /**
     * Resolves the true logged-in ("You") person in [persons]:
     * 1. Saved starter-guide self person ID (via OnboardingPreferences)
     * 2. Normalized name match against the signed-in user's display name
     * 3. Fallback to TreeMemberAdapter.resolveDefaultFocal(persons)
     */
    fun resolveFocalSelfPerson(
        persons: List<Person>,
        savedSelfPersonId: String? = null,
        currentUserDisplayName: String? = null
    ): Person? {
        if (persons.isEmpty()) return null

        val savedClean = savedSelfPersonId?.trim().orEmpty()
        if (savedClean.isNotEmpty()) {
            persons.firstOrNull { FamilyLinkValidator.isSameId(it.id, savedClean) }?.let { return it }
        }

        val targetName = currentUserDisplayName?.trim()?.lowercase(Locale.US).orEmpty()
        if (targetName.isNotEmpty()) {
            val exactMatch = persons.firstOrNull { p ->
                val full = "${p.firstName} ${p.lastName}".trim().lowercase(Locale.US)
                val std = p.standardDisplayName.trim().lowercase(Locale.US)
                val formal = p.formalFullName.trim().lowercase(Locale.US)
                full == targetName || std == targetName || formal == targetName
            }
            if (exactMatch != null) return exactMatch

            val tokens = targetName.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tokens.size >= 2) {
                val firstTok = tokens.first()
                val lastTok = tokens.last()
                val tokenMatch = persons.firstOrNull { p ->
                    p.firstName.trim().lowercase(Locale.US).startsWith(firstTok) &&
                        p.lastName.trim().lowercase(Locale.US).contains(lastTok)
                }
                if (tokenMatch != null) return tokenMatch
            }
        }

        return TreeMemberAdapter.resolveDefaultFocal(persons)
    }

    /**
     * Builds a deduplicated, decade-grouped clan timeline across births, marriages, remarriages,
     * and memorials while enforcing Viewer privacy rules.
     */
    fun buildClanChronicle(
        persons: List<Person>,
        hideLivingDates: Boolean = false,
        hideDeceasedStatus: Boolean = false
    ): List<ChronicleEntry> {
        if (persons.isEmpty()) return emptyList()

        val byId = persons.associateBy { it.id }
        val genMap = GenerationHierarchyEngine.computeGenerations1Based(persons)
        val entries = mutableListOf<ChronicleEntry>()
        val seenMarriages = mutableSetOf<String>()

        for (p in persons) {
            val displayName = p.standardDisplayName.ifBlank { "${p.firstName} ${p.lastName}".trim() }.ifBlank { "Member" }
            val gen = GenerationHierarchyEngine.getGeneration(genMap, p.id) ?: 1

            // 1. Birth Event (masked for living relatives if Viewer privacy hides birthdates)
            val canShowBirth = (!p.isLiving || !hideLivingDates) && p.birthDate.isNotBlank()
            if (canShowBirth) {
                val birthYear = FamilyLinkValidator.extractYear(p.birthDate)
                if (birthYear != null) {
                    val decade = "${(birthYear / 10) * 10}s"
                    val place = p.birthPlace.trim()
                    val detailParts = mutableListOf("Generation $gen")
                    if (place.isNotBlank()) detailParts.add(place)
                    if (p.documents.isNotEmpty()) detailParts.add("${p.documents.size} proof doc(s)")
                    entries.add(
                        ChronicleEntry(
                            id = "birth_${p.id}",
                            decadeLabel = decade,
                            year = birthYear.toString(),
                            sortYear = birthYear,
                            type = ChronicleEventType.BIRTH,
                            title = if (place.isNotBlank()) "$displayName born in $place" else "$displayName born",
                            detail = detailParts.joinToString(" · "),
                            primaryPersonId = p.id
                        )
                    )
                }
            }

            // 2. Marriage & Remarriage Events (deduplicated across couple pairs)
            if (!hideLivingDates) {
                val spouseIdsOrdered = buildList {
                    p.marriageRecords.forEach { if (it.spouseId.isNotBlank()) add(it.spouseId.trim()) }
                    p.formerSpouseIds.forEach { if (it.isNotBlank()) add(it.trim()) }
                    p.spouseId?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                }.distinct()

                val hasMultipleUnions = spouseIdsOrdered.size > 1
                spouseIdsOrdered.forEachIndexed { idx, partnerId ->
                    val partner = byId[partnerId]
                    val partnerName = partner?.standardDisplayName?.ifBlank { "${partner.firstName} ${partner.lastName}".trim() }
                        ?: "Partner"
                    val rec = p.marriageRecordFor(partnerId)
                    val dateRaw = when {
                        rec != null && rec.startDate.isNotBlank() -> rec.startDate
                        FamilyLinkValidator.isSameId(p.spouseId, partnerId) && p.marriageDate.isNotBlank() -> p.marriageDate
                        partner != null && FamilyLinkValidator.isSameId(partner.spouseId, p.id) && partner.marriageDate.isNotBlank() -> partner.marriageDate
                        else -> ""
                    }
                    val mYear = FamilyLinkValidator.extractYear(dateRaw)
                    if (mYear != null) {
                        val minId = minOf(p.id, partnerId)
                        val maxId = maxOf(p.id, partnerId)
                        val key = "${minId}_${maxId}_$mYear"
                        if (seenMarriages.add(key)) {
                            val partnerHasMultiple = (partner?.allSpouseIds()?.size ?: 0) > 1
                            val isRemarriage = (hasMultipleUnions && idx > 0) || partnerHasMultiple
                            val type = if (isRemarriage) ChronicleEventType.REMARRIAGE else ChronicleEventType.MARRIAGE
                            val statusText = rec?.status?.takeIf { it.isNotBlank() }
                                ?: if (FamilyLinkValidator.isSameId(p.spouseId, partnerId)) "Active Union" else "Prior Union"
                            val decade = "${(mYear / 10) * 10}s"
                            val title = if (isRemarriage) {
                                "$displayName remarried $partnerName"
                            } else {
                                "$displayName married $partnerName"
                            }
                            entries.add(
                                ChronicleEntry(
                                    id = "mar_$key",
                                    decadeLabel = decade,
                                    year = mYear.toString(),
                                    sortYear = mYear,
                                    type = type,
                                    title = title,
                                    detail = "$statusText · Family Union",
                                    primaryPersonId = p.id,
                                    secondaryPersonId = partnerId
                                )
                            )
                        }
                    }
                }
            }

            // 3. Memorial Event (Deceased members, unless Viewer hides deceased status)
            val isDeceased = !p.isLiving || p.deathDate.isNotBlank()
            if (isDeceased && !hideDeceasedStatus && p.deathDate.isNotBlank()) {
                val deathYear = FamilyLinkValidator.extractYear(p.deathDate)
                if (deathYear != null) {
                    val decade = "${(deathYear / 10) * 10}s"
                    val place = p.deathPlace.trim()
                    val detailParts = mutableListOf("Generation $gen")
                    if (place.isNotBlank()) detailParts.add(place)
                    if (p.voiceCapsules.isNotEmpty()) detailParts.add("${p.voiceCapsules.size} voice memor(ies)")
                    entries.add(
                        ChronicleEntry(
                            id = "mem_${p.id}",
                            decadeLabel = decade,
                            year = deathYear.toString(),
                            sortYear = deathYear,
                            type = ChronicleEventType.MEMORIAL,
                            title = "In Loving Memory of $displayName",
                            detail = detailParts.joinToString(" · "),
                            primaryPersonId = p.id
                        )
                    )
                }
            }
        }

        return entries.sortedWith(
            compareBy<ChronicleEntry> { it.sortYear }
                .thenBy { it.type.ordinal }
                .thenBy { it.title.lowercase(Locale.US) }
        )
    }

    private fun extractMonthDay(dateStr: String): Pair<Int, Int>? {
        val s = dateStr.trim()
        if (s.length >= 10 && s[4] == '-' && s[7] == '-') {
            val m = s.substring(5, 7).toIntOrNull()
            val d = s.substring(8, 10).toIntOrNull()
            if (m != null && d != null && m in 1..12 && d in 1..31) {
                return (m - 1) to d
            }
        }
        val cal = FamilyLinkValidator.parseDateToCalendar(s) ?: return null
        return cal.get(Calendar.MONTH) to cal.get(Calendar.DAY_OF_MONTH)
    }

    /**
     * Wraps [HeritageMilestoneEngine.findUpcomingMilestones] with a fast single-pass month/day
     * pre-filter (eliminating O(N * withinDays) full date parsing on the main thread),
     * RA 10173 Viewer privacy guards, and formatted calendar date badges.
     */
    fun buildUpcomingFeed(
        persons: List<Person>,
        withinDays: Int = 60,
        hideLivingDates: Boolean = false,
        hideDeceasedStatus: Boolean = false,
        startCal: Calendar = Calendar.getInstance()
    ): List<UpcomingMilestoneItem> {
        if (persons.isEmpty()) return emptyList()

        val baseCal = (startCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val windowMonthDays = HashSet<Pair<Int, Int>>(withinDays + 4)
        for (dayOffset in 0..withinDays) {
            val checkCal = (baseCal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, dayOffset)
            }
            windowMonthDays.add(checkCal.get(Calendar.MONTH) to checkCal.get(Calendar.DAY_OF_MONTH))
        }
        if ((Calendar.FEBRUARY to 28) in windowMonthDays) {
            windowMonthDays.add(Calendar.FEBRUARY to 29)
        }
        val includesUndas = (Calendar.NOVEMBER to 1) in windowMonthDays || (Calendar.NOVEMBER to 2) in windowMonthDays

        val candidateIds = LinkedHashSet<String>()
        for (p in persons) {
            val isDeceased = !p.isLiving || p.deathDate.isNotBlank()
            if (includesUndas && isDeceased) {
                candidateIds.add(p.id)
            }
            if (p.isLiving && p.birthDate.isNotBlank()) {
                val md = extractMonthDay(p.birthDate)
                if (md != null && md in windowMonthDays) {
                    candidateIds.add(p.id)
                }
            }
            if (isDeceased && p.deathDate.isNotBlank()) {
                val md = extractMonthDay(p.deathDate)
                if (md != null && md in windowMonthDays) {
                    candidateIds.add(p.id)
                }
            }
            val spouseId = p.spouseId?.trim()
            if (!spouseId.isNullOrBlank()) {
                val activeRecord = p.marriageRecordFor(spouseId)
                val effDate = activeRecord?.startDate?.ifBlank { p.marriageDate } ?: p.marriageDate
                if (effDate.isNotBlank()) {
                    val md = extractMonthDay(effDate)
                    if (md != null && md in windowMonthDays) {
                        candidateIds.add(p.id)
                        candidateIds.add(spouseId)
                    }
                }
            }
        }

        val candidates = if (candidateIds.isEmpty()) emptyList() else persons.filter { it.id in candidateIds }
        if (candidates.isEmpty()) return emptyList()

        val rawMilestones = HeritageMilestoneEngine.findUpcomingMilestones(candidates, withinDays, startCal)
        val monthFmt = SimpleDateFormat("MMM", Locale.US)

        return rawMilestones.mapNotNull { m ->
            when (m.category) {
                HeritageMilestoneEngine.MilestoneCategory.CLAN_QUEST -> null
                HeritageMilestoneEngine.MilestoneCategory.BIRTHDAY,
                HeritageMilestoneEngine.MilestoneCategory.WEDDING -> if (hideLivingDates) null else m
                HeritageMilestoneEngine.MilestoneCategory.MEMORIAL,
                HeritageMilestoneEngine.MilestoneCategory.UNDAS_REMEMBRANCE -> if (hideDeceasedStatus) null else m
            }?.let { allowed ->
                val eventCal = (startCal.clone() as Calendar).apply {
                    add(Calendar.DAY_OF_YEAR, allowed.daysUntil)
                }
                val mon = monthFmt.format(eventCal.time).uppercase(Locale.US)
                val day = String.format(Locale.US, "%02d", eventCal.get(Calendar.DAY_OF_MONTH))
                val kind = when (allowed.category) {
                    HeritageMilestoneEngine.MilestoneCategory.BIRTHDAY ->
                        if (allowed.milestoneYears > 0) "Birthday · ${HeritageMilestoneEngine.formatOrdinal(allowed.milestoneYears)}" else "Birthday"
                    HeritageMilestoneEngine.MilestoneCategory.MEMORIAL ->
                        if (allowed.isBabangLuksa) "Babang Luksa · 1st yr"
                        else "Memorial · ${HeritageMilestoneEngine.formatOrdinal(allowed.milestoneYears)}"
                    HeritageMilestoneEngine.MilestoneCategory.WEDDING ->
                        "Wedding · ${HeritageMilestoneEngine.formatOrdinal(allowed.milestoneYears)}"
                    HeritageMilestoneEngine.MilestoneCategory.UNDAS_REMEMBRANCE -> "Undas Remembrance"
                    HeritageMilestoneEngine.MilestoneCategory.CLAN_QUEST -> "Clan Quest"
                }
                UpcomingMilestoneItem(
                    milestone = allowed,
                    monthShort = mon,
                    dayOfMonth = day,
                    kindLabel = kind
                )
            }
        }
    }

    /**
     * Flattens every [AttachedDocument] across all members into one searchable, filterable vault list.
     */
    fun flattenDocuments(
        persons: List<Person>,
        genMap: Map<String, Int> = emptyMap(),
        categoryFilter: String = "ALL",
        rawQuery: String = ""
    ): List<ArchivedDocumentItem> {
        val cat = categoryFilter.trim()
        val q = rawQuery.trim().lowercase(Locale.US)
        val resolvedGenMap = if (genMap.isEmpty() && persons.isNotEmpty()) {
            GenerationHierarchyEngine.computeGenerations1Based(persons)
        } else {
            genMap
        }

        val items = mutableListOf<ArchivedDocumentItem>()
        for (p in persons) {
            if (p.documents.isEmpty()) continue
            val gen = GenerationHierarchyEngine.getGeneration(resolvedGenMap, p.id) ?: 1
            val ownerName = p.standardDisplayName.ifBlank { "${p.firstName} ${p.lastName}".trim() }.lowercase(Locale.US)
            for (doc in p.documents) {
                val catMatches = cat.equals("ALL", ignoreCase = true) ||
                    doc.category.equals(cat, ignoreCase = true)
                if (!catMatches) continue

                if (q.isNotEmpty()) {
                    val hit = doc.name.lowercase(Locale.US).contains(q) ||
                        doc.category.lowercase(Locale.US).contains(q) ||
                        ownerName.contains(q)
                    if (!hit) continue
                }
                items.add(ArchivedDocumentItem(person = p, document = doc, generation = gen))
            }
        }
        return items.sortedByDescending { it.document.uploadedAt }
    }

    /**
     * Flattens every [VoiceCapsule] across all members into an oral history listening library.
     */
    fun flattenVoiceCapsules(
        persons: List<Person>,
        genMap: Map<String, Int> = emptyMap(),
        rawQuery: String = ""
    ): List<ArchivedVoiceItem> {
        val q = rawQuery.trim().lowercase(Locale.US)
        val resolvedGenMap = if (genMap.isEmpty() && persons.isNotEmpty()) {
            GenerationHierarchyEngine.computeGenerations1Based(persons)
        } else {
            genMap
        }

        val items = mutableListOf<ArchivedVoiceItem>()
        for (p in persons) {
            if (p.voiceCapsules.isEmpty()) continue
            val gen = GenerationHierarchyEngine.getGeneration(resolvedGenMap, p.id) ?: 1
            val ownerName = p.standardDisplayName.ifBlank { "${p.firstName} ${p.lastName}".trim() }.lowercase(Locale.US)
            for (cap in p.voiceCapsules) {
                if (q.isNotEmpty()) {
                    val hit = cap.title.lowercase(Locale.US).contains(q) ||
                        cap.promptQuestion.lowercase(Locale.US).contains(q) ||
                        cap.recordedBy.lowercase(Locale.US).contains(q) ||
                        ownerName.contains(q)
                    if (!hit) continue
                }
                items.add(ArchivedVoiceItem(person = p, capsule = cap, generation = gen))
            }
        }
        return items.sortedByDescending { it.capsule.recordedAt }
    }

    /**
     * Computes actionable archive completeness gaps aligned 1-to-1 with [InsightsActivity]
     * (`FamilyRecordsActivity.countMissingParents`) and [ArchiveVaultMetrics.computeCompletenessPercent].
     */
    fun computeArchiveGaps(persons: List<Person>): ArchiveGapsSummary {
        if (persons.isEmpty()) {
            return ArchiveGapsSummary(
                missingParents = emptyList(),
                missingDatesOrConflicts = emptyList(),
                missingProofDocs = emptyList(),
                readinessPercent = 0,
                totalActionCount = 0
            )
        }

        val validIds = persons.mapNotNull { it.id.trim().takeIf(String::isNotEmpty)?.lowercase(Locale.US) }.toSet()
        val missingParents = persons.filter { FamilyRecordsActivity.isMissingParents(it, validIds) }
        val missingDates = persons.filter { it.birthDate.isBlank() || it.hasTimelineConflict }
        val missingDocs = persons.filter { it.documents.isEmpty() }
        val readiness = ArchiveVaultMetrics.computeCompletenessPercent(persons)

        val actionableIds = (missingParents.map { it.id } + missingDates.map { it.id }).toSet()
        return ArchiveGapsSummary(
            missingParents = missingParents,
            missingDatesOrConflicts = missingDates,
            missingProofDocs = missingDocs,
            readinessPercent = readiness,
            totalActionCount = actionableIds.size
        )
    }
}
