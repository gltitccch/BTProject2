package com.example.btproject2.utils

import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.models.Person
import com.example.btproject2.models.PrivacySettings

/**
 * Unified export privacy filter, tree-scope slicer, lifespan formatter, and family-unit builder
 * shared across all 5 KinTrace export formats (PDF, Tree PNG, Fan Poster PNG, GEDCOM, CSV).
 */
object ExportPrivacySanitizer {

    enum class ExportTreeScope(val label: String) {
        FULL_CLAN("Full Clan"),
        DIRECT_BRANCH("Direct Branch"),
        TOP_4_GENS("Top 4 Gens")
    }

    data class ExportPrivacyPolicy(
        val protectLiving: Boolean,
        val hideBirthDates: Boolean,
        val hideNotes: Boolean,
        val hideDeceasedStatus: Boolean,
        val hideLivingProfiles: Boolean,
        val lockedByOwner: Boolean,
        val hideAllBirthDates: Boolean = false
    )

    data class FamilyUnitSummary(
        val index: Int,
        val generation: Int,
        val partnerA: Person?,
        val partnerB: Person?,
        val marriageStatus: String,
        val marriageDate: String,
        val endDate: String,
        val isRemarriage: Boolean,
        val children: List<Pair<Person, Boolean>>
    )

    private val YEAR_REGEX = Regex("""\b(\d{4})\b""")

    /**
     * Resolves effective privacy rules for an export. Non-owners cannot unlock fields that the tree
     * owner marked restricted in [PrivacySettings].
     */
    fun resolvePolicy(
        treePrivacy: PrivacySettings,
        isOwner: Boolean,
        userProtectToggle: Boolean
    ): ExportPrivacyPolicy {
        val ownerEnforced = treePrivacy.protectLivingRelatives ||
            treePrivacy.hideBirthDates ||
            treePrivacy.hideNotes ||
            treePrivacy.hideLivingMembers ||
            treePrivacy.hideDeceasedStatus
        val locked = !isOwner && ownerEnforced
        val effectiveProtect = if (!isOwner && (treePrivacy.protectLivingRelatives || treePrivacy.hideLivingMembers || treePrivacy.hideBirthDates)) {
            true
        } else if (locked) {
            true
        } else {
            userProtectToggle
        }
        val hideAllDates = (!isOwner && treePrivacy.hideBirthDates)
        return ExportPrivacyPolicy(
            protectLiving = effectiveProtect,
            hideBirthDates = effectiveProtect || treePrivacy.hideBirthDates,
            hideNotes = if (isOwner) treePrivacy.hideNotes else treePrivacy.hideNotes || effectiveProtect,
            hideDeceasedStatus = !isOwner && treePrivacy.hideDeceasedStatus,
            hideLivingProfiles = treePrivacy.hideLivingMembers && (locked || effectiveProtect),
            lockedByOwner = locked,
            hideAllBirthDates = hideAllDates
        )
    }

    /**
     * Returns non-mutating redacted copies of [persons] according to [policy].
     */
    fun sanitizePersons(persons: List<Person>, policy: ExportPrivacyPolicy): List<Person> {
        if (!policy.protectLiving &&
            !policy.hideBirthDates &&
            !policy.hideAllBirthDates &&
            !policy.hideNotes &&
            !policy.hideLivingProfiles &&
            !policy.hideDeceasedStatus
        ) {
            return persons
        }
        return persons.map { p ->
            if (!p.isLiving) {
                val maskPrivateIdentity = policy.protectLiving && p.isPrivate
                val maskBirth = policy.hideAllBirthDates || maskPrivateIdentity
                val maskDeceasedInfo = policy.hideDeceasedStatus || maskPrivateIdentity
                val maskNotes = policy.hideNotes || maskPrivateIdentity
                val cleanMarital = if (policy.hideDeceasedStatus && p.maritalStatus.equals("Widowed", ignoreCase = true)) {
                    "Married"
                } else {
                    p.maritalStatus
                }
                p.copy(
                    firstName = if (maskPrivateIdentity) "Private" else p.firstName,
                    middleName = if (maskPrivateIdentity) "" else p.middleName,
                    birthDate = if (maskBirth) "" else p.birthDate,
                    birthPlace = if (maskBirth) "" else p.birthPlace,
                    deathDate = if (maskDeceasedInfo) "" else p.deathDate,
                    deathPlace = if (maskDeceasedInfo) "" else p.deathPlace,
                    maritalStatus = cleanMarital,
                    biography = if (maskNotes) "" else p.biography,
                    photoBase64 = if (maskPrivateIdentity) "" else p.photoBase64,
                    photoUri = if (maskPrivateIdentity) "" else p.photoUri
                )
            } else {
                val maskIdentity = (policy.protectLiving && p.isPrivate) || policy.hideLivingProfiles
                val maskBirth = policy.protectLiving || policy.hideBirthDates
                val maskBio = policy.hideNotes || policy.protectLiving || maskIdentity
                p.copy(
                    firstName = if (maskIdentity) "Living" else p.firstName,
                    middleName = if (maskIdentity) "" else p.middleName,
                    lastName = if (maskIdentity) p.lastName.ifBlank { "Relative" } else p.lastName,
                    maidenName = if (maskIdentity) "" else p.maidenName,
                    suffix = if (maskIdentity) "" else p.suffix,
                    birthDate = if (maskBirth) "" else p.birthDate,
                    birthPlace = if (maskBirth) "" else p.birthPlace,
                    biography = if (maskBio) "" else p.biography,
                    photoBase64 = if (maskIdentity) "" else p.photoBase64,
                    photoUri = if (maskIdentity) "" else p.photoUri
                )
            }
        }
    }

    /**
     * Filters [persons] to the selected visual chart scope ([FULL_CLAN], [TOP_4_GENS], [DIRECT_BRANCH]).
     */
    fun filterByScope(
        persons: List<Person>,
        scope: ExportTreeScope,
        focalPersonId: String? = null
    ): List<Person> {
        if (persons.isEmpty() || scope == ExportTreeScope.FULL_CLAN) return persons

        val genMap = GenerationHierarchyEngine.computeGenerations1Based(persons)
        if (scope == ExportTreeScope.TOP_4_GENS) {
            val filtered = persons.filter { (GenerationHierarchyEngine.getGeneration(genMap, it.id) ?: 1) <= 4 }
            return filtered.ifEmpty { persons }
        }

        val byId = persons.associateBy { it.id }
        val focal = focalPersonId?.let { byId[it] }
            ?: GenerationHierarchyEngine.findBestPedigreeFocalMember(persons)
            ?: persons.minByOrNull { GenerationHierarchyEngine.getGeneration(genMap, it.id) ?: 1 }
            ?: return persons

        val keptIds = linkedSetOf<String>()
        val childrenByParent = mutableMapOf<String, MutableList<Person>>()
        for (p in persons) {
            for (parentId in p.allParentIds()) {
                childrenByParent.getOrPut(parentId) { mutableListOf() }.add(p)
            }
        }

        // Collect focal + ancestors + spouses
        val upQueue = ArrayDeque<String>()
        upQueue.add(focal.id)
        while (upQueue.isNotEmpty()) {
            val cur = upQueue.removeFirst()
            if (!keptIds.add(cur)) continue
            val p = byId[cur] ?: continue
            p.allParentIds().filter { byId.containsKey(it) }.forEach { upQueue.addLast(it) }
            p.allSpouseIds().filter { byId.containsKey(it) }.forEach { keptIds.add(it) }
        }

        // Collect focal's descendants + spouses
        val downQueue = ArrayDeque<String>()
        downQueue.add(focal.id)
        while (downQueue.isNotEmpty()) {
            val cur = downQueue.removeFirst()
            keptIds.add(cur)
            byId[cur]?.allSpouseIds()?.filter { byId.containsKey(it) }?.forEach { keptIds.add(it) }
            childrenByParent[cur]?.forEach { child ->
                if (child.id !in keptIds) {
                    downQueue.addLast(child.id)
                }
            }
        }

        return persons.filter { it.id in keptIds }.ifEmpty { persons }
    }

    /**
     * Formats clean readable lifespans without ever chopping death dates (e.g. "1890 – 1974",
     * "b. 1954", or "Protected" when living birth details are redacted).
     */
    fun formatLifespan(person: Person, policy: ExportPrivacyPolicy): String {
        if (policy.hideDeceasedStatus) {
            return "Protected"
        }
        val bYear = extractYear(person.birthDate)
        val dYear = extractYear(person.deathDate)
        if (person.isLiving) {
            if (policy.protectLiving || policy.hideBirthDates || person.isPrivate) {
                return "Protected"
            }
            return if (bYear.isNotEmpty()) "b. $bYear" else "Living"
        }
        if (policy.hideAllBirthDates) {
            return if (dYear.isNotEmpty()) "† $dYear" else "Memorial"
        }
        return when {
            bYear.isNotEmpty() && dYear.isNotEmpty() -> "$bYear – $dYear"
            bYear.isNotEmpty() -> "$bYear – †"
            dYear.isNotEmpty() -> "† $dYear"
            else -> "Memorial"
        }
    }

    fun extractYear(dateStr: String): String {
        return YEAR_REGEX.find(dateStr)?.groupValues?.getOrNull(1) ?: ""
    }

    /**
     * Groups unique marriages, former unions, and parent-child pairs into readable Family Group Sheets.
     */
    fun buildFamilyUnits(
        persons: List<Person>,
        genMap: Map<String, Int> = GenerationHierarchyEngine.computeGenerations1Based(persons)
    ): List<FamilyUnitSummary> {
        if (persons.isEmpty()) return emptyList()
        val byId = persons.associateBy { it.id }

        data class MutableUnit(
            val key: String,
            val partnerA: Person?,
            val partnerB: Person?,
            var status: String,
            var startDate: String,
            var endDate: String,
            var isRemarriage: Boolean,
            val children: MutableMap<String, Boolean> = linkedMapOf()
        )

        val units = linkedMapOf<String, MutableUnit>()

        fun canonicalPairKey(id1: String?, id2: String?): String {
            val a = id1.orEmpty()
            val b = id2.orEmpty()
            return if (a <= b) "$a|$b" else "$b|$a"
        }

        // 1. Spouse pairs (active and former)
        for (p in persons) {
            val allSpouses = p.allSpouseIds()
            val hasMultipleUnions = allSpouses.size > 1
            for (sId in allSpouses) {
                val sp = byId[sId] ?: continue
                val key = canonicalPairKey(p.id, sp.id)
                val (a, b) = when {
                    !p.gender.equals("Female", true) && sp.gender.equals("Female", true) -> p to sp
                    p.gender.equals("Female", true) && !sp.gender.equals("Female", true) -> sp to p
                    p.id <= sp.id -> p to sp
                    else -> sp to p
                }
                val recA = a.marriageRecordFor(b.id)
                val recB = b.marriageRecordFor(a.id)
                val rec = recA ?: recB
                val isFormer = a.formerSpouseIds.contains(b.id) || b.formerSpouseIds.contains(a.id) ||
                    a.spouseId != b.id
                val status = rec?.status?.takeIf { it.isNotBlank() } ?: when {
                    !a.isLiving || !b.isLiving -> "Memorial"
                    isFormer -> "Prior Union"
                    else -> "Active"
                }
                val start = rec?.startDate?.takeIf { it.isNotBlank() }
                    ?: a.marriageDate.ifBlank { b.marriageDate }
                val end = rec?.endDate.orEmpty()

                val existing = units[key]
                if (existing == null) {
                    units[key] = MutableUnit(
                        key = key,
                        partnerA = a,
                        partnerB = b,
                        status = status,
                        startDate = start,
                        endDate = end,
                        isRemarriage = hasMultipleUnions || isFormer
                    )
                } else if (hasMultipleUnions) {
                    existing.isRemarriage = true
                }
            }
        }

        // 2. Attach biological & adoptive children to parent pairs (creating single-parent or adoptive unit if needed)
        for (child in persons) {
            val fId = child.fatherId?.takeIf { byId.containsKey(it) }
            val mId = child.motherId?.takeIf { byId.containsKey(it) }
            if (fId != null || mId != null) {
                val key = canonicalPairKey(fId, mId)
                val unit = units.getOrPut(key) {
                    val pA = fId?.let { byId[it] } ?: mId?.let { byId[it] }
                    val pB = if (fId != null && mId != null) byId[mId] else null
                    MutableUnit(
                        key = key,
                        partnerA = pA,
                        partnerB = pB,
                        status = if (pA != null && pB != null) "Parent Unit" else "Single-Parent Line",
                        startDate = "",
                        endDate = "",
                        isRemarriage = false
                    )
                }
                val isAdopt = child.fatherRelationshipType.equals("Adoptive", true) ||
                    child.motherRelationshipType.equals("Adoptive", true)
                unit.children[child.id] = isAdopt
            }

            val afId = child.effectiveAdoptiveFatherId()?.takeIf { byId.containsKey(it) }
            val amId = child.effectiveAdoptiveMotherId()?.takeIf { byId.containsKey(it) }
            if (afId != null || amId != null) {
                val adoptKey = canonicalPairKey(afId, amId)
                val unit = units.getOrPut(adoptKey) {
                    val pA = afId?.let { byId[it] } ?: amId?.let { byId[it] }
                    val pB = if (afId != null && amId != null) byId[amId] else null
                    MutableUnit(
                        key = adoptKey,
                        partnerA = pA,
                        partnerB = pB,
                        status = "Adoptive Family Unit",
                        startDate = "",
                        endDate = "",
                        isRemarriage = false
                    )
                }
                unit.children[child.id] = true
            }
        }

        return units.values
            .sortedWith(
                compareBy<MutableUnit> {
                    val gA = it.partnerA?.let { p -> GenerationHierarchyEngine.getGeneration(genMap, p.id) }
                    val gB = it.partnerB?.let { p -> GenerationHierarchyEngine.getGeneration(genMap, p.id) }
                    minOf(gA ?: 99, gB ?: 99)
                }.thenBy { it.partnerA?.lastName ?: it.partnerB?.lastName ?: "" }
                    .thenBy { it.partnerA?.firstName ?: it.partnerB?.firstName ?: "" }
            )
            .mapIndexed { idx, u ->
                val gen = minOf(
                    u.partnerA?.let { GenerationHierarchyEngine.getGeneration(genMap, it.id) } ?: 99,
                    u.partnerB?.let { GenerationHierarchyEngine.getGeneration(genMap, it.id) } ?: 99
                ).let { if (it == 99) 1 else it }
                val childPairs = u.children.entries.mapNotNull { (cid, isAdop) ->
                    byId[cid]?.let { it to isAdop }
                }.sortedBy { it.first.birthDate.ifBlank { "9999" } }
                FamilyUnitSummary(
                    index = idx + 1,
                    generation = gen,
                    partnerA = u.partnerA,
                    partnerB = u.partnerB,
                    marriageStatus = u.status,
                    marriageDate = u.startDate,
                    endDate = u.endDate,
                    isRemarriage = u.isRemarriage,
                    children = childPairs
                )
            }
    }
}
