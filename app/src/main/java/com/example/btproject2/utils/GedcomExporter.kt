package com.example.btproject2.utils

import com.example.btproject2.BuildConfig
import com.example.btproject2.models.Person
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Strict GEDCOM 5.5.1 archive exporter validated against FamilySearch, Ancestry, and MyHeritage
 * rules:
 * - Uppercase `DD MMM YYYY` dates (e.g. `18 MAR 1890`)
 * - Mandatory `@SUBM1@` submitter record referenced from `HEAD`
 * - Preserves maiden/birth names (`2 TYPE birth` + `2 _MARNM`)
 * - Preserves `SEX M/F/U`, `PEDI birth/adopted`, `MARR`, `DIV`, `ANUL`
 * - Wraps biographies cleanly at word boundaries using `CONT`/`CONC` (never exceeding 255 chars)
 * - Emits `1 RESN privacy` for living protected records
 */
object GedcomExporter {

    private val MONTH_NAMES = arrayOf(
        "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
        "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
    )
    private val MONTH_NAME_TO_INDEX = mapOf(
        "jan" to 0, "january" to 0,
        "feb" to 1, "february" to 1,
        "mar" to 2, "march" to 2,
        "apr" to 3, "april" to 3,
        "may" to 4,
        "jun" to 5, "june" to 5,
        "jul" to 6, "july" to 6,
        "aug" to 7, "august" to 7,
        "sep" to 8, "sept" to 8, "september" to 8,
        "oct" to 9, "october" to 9,
        "nov" to 10, "november" to 10,
        "dec" to 11, "december" to 11
    )
    private val ISO_FULL_REGEX = Regex("""^\s*(\d{4})-(\d{1,2})-(\d{1,2})\s*$""")
    private val ISO_YM_REGEX = Regex("""^\s*(\d{4})-(\d{1,2})\s*$""")
    private val US_SLASH_REGEX = Regex("""^\s*(\d{1,2})/(\d{1,2})/(\d{4})\s*$""")
    private val WORD_MDY_REGEX = Regex("""^\s*([A-Za-z]+)\.?\s+(\d{1,2}),?\s+(\d{4})\s*$""")
    private val WORD_DMY_REGEX = Regex("""^\s*(\d{1,2})\s+([A-Za-z]+)\.?,?\s+(\d{4})\s*$""")
    private val CIRCA_YEAR_REGEX = Regex("""^\s*(?:c\.|ca\.|abt\.?)\s*(\d{4})\s*$""", RegexOption.IGNORE_CASE)
    private val YEAR_ONLY_REGEX = Regex("""^\s*(\d{4})\s*$""")
    private const val MAX_GEDCOM_VALUE_LEN = 200

    private data class GedcomFamilyUnit(
        val famId: String,
        val husbId: String?,
        val wifeId: String?,
        var isMarried: Boolean = false,
        var marriageDate: String = "",
        var endDate: String = "",
        var status: String = "Active",
        val childIds: MutableList<String> = mutableListOf()
    )

    fun formatGedcomDate(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""

        ISO_FULL_REGEX.matchEntire(trimmed)?.let { m ->
            val year = m.groupValues[1]
            val monthIdx = m.groupValues[2].toIntOrNull()?.minus(1) ?: -1
            val day = m.groupValues[3].toIntOrNull() ?: -1
            if (monthIdx in 0..11 && day in 1..31) {
                return "$day ${MONTH_NAMES[monthIdx]} $year"
            }
        }
        ISO_YM_REGEX.matchEntire(trimmed)?.let { m ->
            val year = m.groupValues[1]
            val monthIdx = m.groupValues[2].toIntOrNull()?.minus(1) ?: -1
            if (monthIdx in 0..11) {
                return "${MONTH_NAMES[monthIdx]} $year"
            }
        }
        US_SLASH_REGEX.matchEntire(trimmed)?.let { m ->
            val first = m.groupValues[1].toIntOrNull() ?: -1
            val second = m.groupValues[2].toIntOrNull() ?: -1
            val year = m.groupValues[3]
            val (monthIdx, day) = when {
                first in 1..12 && second in 1..31 -> (first - 1) to second
                second in 1..12 && first in 1..31 -> (second - 1) to first
                else -> -1 to -1
            }
            if (monthIdx in 0..11 && day in 1..31) {
                return "$day ${MONTH_NAMES[monthIdx]} $year"
            }
        }
        WORD_MDY_REGEX.matchEntire(trimmed)?.let { m ->
            val monthIdx = MONTH_NAME_TO_INDEX[m.groupValues[1].lowercase(Locale.US)] ?: -1
            val day = m.groupValues[2].toIntOrNull() ?: -1
            val year = m.groupValues[3]
            if (monthIdx in 0..11 && day in 1..31) {
                return "$day ${MONTH_NAMES[monthIdx]} $year"
            }
        }
        WORD_DMY_REGEX.matchEntire(trimmed)?.let { m ->
            val day = m.groupValues[1].toIntOrNull() ?: -1
            val monthIdx = MONTH_NAME_TO_INDEX[m.groupValues[2].lowercase(Locale.US)] ?: -1
            val year = m.groupValues[3]
            if (monthIdx in 0..11 && day in 1..31) {
                return "$day ${MONTH_NAMES[monthIdx]} $year"
            }
        }
        CIRCA_YEAR_REGEX.matchEntire(trimmed)?.let { m ->
            return "ABT ${m.groupValues[1]}"
        }
        YEAR_ONLY_REGEX.matchEntire(trimmed)?.let { return it.groupValues[1] }

        // Already GEDCOM-style or freeform date
        return trimmed
    }

    fun buildGedcom(
        persons: List<Person>,
        treeName: String = "Family Tree",
        submitterName: String = "Clan Archivist (KinTrace)",
        fileName: String = "FamilyTree_Lineage.ged",
        policy: ExportPrivacySanitizer.ExportPrivacyPolicy = ExportPrivacySanitizer.ExportPrivacyPolicy(
            protectLiving = false,
            hideBirthDates = false,
            hideNotes = false,
            hideDeceasedStatus = false,
            hideLivingProfiles = false,
            lockedByOwner = false
        ),
        exportDate: Date = Date(),
        appVersion: String = BuildConfig.VERSION_NAME
    ): String {
        val safePersons = ExportPrivacySanitizer.sanitizePersons(persons, policy)
        val todayGed = SimpleDateFormat("dd MMM yyyy", Locale.US).format(exportDate).uppercase(Locale.US)
        val cleanSubmitter = submitterName.trim().ifEmpty { "Clan Archivist (KinTrace)" }

        val sb = StringBuilder()
        sb.appendLine("0 HEAD")
        sb.appendLine("1 SOUR KinTrace")
        sb.appendLine("2 NAME KinTrace Heritage Lineage System")
        sb.appendLine("2 VERS ${appVersion.ifBlank { "1.6.1" }}")
        sb.appendLine("1 DATE $todayGed")
        sb.appendLine("1 FILE ${fileName.ifBlank { "FamilyTree_Lineage.ged" }}")
        sb.appendLine("1 SUBM @SUBM1@")
        sb.appendLine("1 GEDC")
        sb.appendLine("2 VERS 5.5.1")
        sb.appendLine("2 FORM LINEAGE-LINKED")
        sb.appendLine("1 CHAR UTF-8")
        if (treeName.isNotBlank()) {
            appendWrappedTag(sb, 1, "NOTE", "Exported from KinTrace Archive: $treeName")
        }

        // Mandatory Submitter Record
        sb.appendLine("0 @SUBM1@ SUBM")
        sb.appendLine("1 NAME $cleanSubmitter")

        val personById = safePersons.associateBy { it.id }
        val indiTagById = safePersons.mapIndexed { idx, p ->
            val clean = p.id.replace(Regex("[^A-Za-z0-9]"), "").take(10).ifEmpty { (idx + 1).toString() }
            p.id to "I_${idx + 1}_$clean"
        }.toMap()

        val familyUnits = linkedMapOf<String, GedcomFamilyUnit>()
        var famCounter = 1

        fun getOrCreateFamily(
            fatherId: String?,
            motherId: String?,
            isMarried: Boolean = false,
            marriageDate: String = "",
            endDate: String = "",
            status: String = "Active"
        ): GedcomFamilyUnit? {
            val fValid = fatherId?.takeIf { personById.containsKey(it) }
            val mValid = motherId?.takeIf { personById.containsKey(it) }
            if (fValid == null && mValid == null) return null
            val key = "${fValid.orEmpty()}|${mValid.orEmpty()}"
            val existing = familyUnits[key]
            if (existing != null) {
                if (isMarried) existing.isMarried = true
                if (existing.marriageDate.isBlank() && marriageDate.isNotBlank()) existing.marriageDate = marriageDate
                if (existing.endDate.isBlank() && endDate.isNotBlank()) existing.endDate = endDate
                if (existing.status == "Active" && status.isNotBlank() && status != "Active") existing.status = status
                return existing
            }
            val created = GedcomFamilyUnit(
                famId = "F${famCounter++}",
                husbId = fValid,
                wifeId = mValid,
                isMarried = isMarried,
                marriageDate = marriageDate,
                endDate = endDate,
                status = status
            )
            familyUnits[key] = created
            return created
        }

        // 1. Register spousal unions (including per-spouse MarriageRecord start/end/status)
        safePersons.forEach { p ->
            p.allSpouseIds().mapNotNull { personById[it] }.forEach { spouse ->
                val isP1Female = p.gender.equals("Female", ignoreCase = true)
                val isP2Female = spouse.gender.equals("Female", ignoreCase = true)
                val (husb, wife) = when {
                    !isP1Female && isP2Female -> p.id to spouse.id
                    isP1Female && !isP2Female -> spouse.id to p.id
                    p.id < spouse.id -> p.id to spouse.id
                    else -> spouse.id to p.id
                }
                val rec = p.marriageRecordFor(spouse.id) ?: spouse.marriageRecordFor(p.id)
                val isFormerLink = p.formerSpouseIds.contains(spouse.id) || spouse.formerSpouseIds.contains(p.id)
                val mDate = rec?.startDate?.takeIf { it.isNotBlank() } ?: if (isFormerLink) {
                    if (!spouse.isLiving) spouse.marriageDate.ifBlank { p.marriageDate } else p.marriageDate.ifBlank { spouse.marriageDate }
                } else {
                    p.marriageDate.ifBlank { spouse.marriageDate }
                }
                val endDate = rec?.endDate.orEmpty()
                val status = rec?.status?.takeIf { it.isNotBlank() } ?: "Active"
                getOrCreateFamily(husb, wife, isMarried = true, marriageDate = mDate, endDate = endDate, status = status)
            }
        }

        // 2. Register parent-child links (primary + adoptive)
        val childToFamc = mutableMapOf<String, String>()
        val childToAdoptFamc = mutableMapOf<String, String>()
        safePersons.forEach { child ->
            val fId = child.fatherId?.takeIf { personById.containsKey(it) }
            val mId = child.motherId?.takeIf { personById.containsKey(it) }
            if (fId != null || mId != null) {
                val fam = getOrCreateFamily(fId, mId)
                if (fam != null) {
                    if (!fam.childIds.contains(child.id)) fam.childIds.add(child.id)
                    childToFamc[child.id] = fam.famId
                }
            }
            val afId = child.effectiveAdoptiveFatherId()?.takeIf { personById.containsKey(it) }
            val amId = child.effectiveAdoptiveMotherId()?.takeIf { personById.containsKey(it) }
            if (afId != null || amId != null) {
                val adoptFam = getOrCreateFamily(afId, amId)
                if (adoptFam != null) {
                    if (!adoptFam.childIds.contains(child.id)) adoptFam.childIds.add(child.id)
                    childToAdoptFamc[child.id] = adoptFam.famId
                }
            }
        }

        val personToFams = mutableMapOf<String, MutableList<String>>()
        familyUnits.values.forEach { fam ->
            fam.husbId?.let { personToFams.getOrPut(it) { mutableListOf() }.add(fam.famId) }
            fam.wifeId?.let { personToFams.getOrPut(it) { mutableListOf() }.add(fam.famId) }
        }

        // 3. Emit INDI records
        safePersons.forEach { p ->
            val indiTag = indiTagById[p.id] ?: "I_${p.id.take(8)}"
            sb.appendLine("0 @$indiTag@ INDI")
            val given = listOf(p.firstName.trim(), p.middleName.trim()).filter { it.isNotEmpty() }.joinToString(" ")
            val surname = p.lastName.trim()
            val maiden = p.maidenName.trim()
            val suffix = PhilippineNameRules.normalizeSuffix(p.suffix)
            val nameLine = buildString {
                append(given)
                append(" /").append(surname).append("/")
                if (suffix.isNotEmpty()) append(" ").append(suffix)
            }.trim()
            sb.appendLine("1 NAME $nameLine")
            if (given.isNotEmpty()) sb.appendLine("2 GIVN $given")
            if (surname.isNotEmpty()) sb.appendLine("2 SURN $surname")
            if (suffix.isNotEmpty()) sb.appendLine("2 NSFX $suffix")
            if (maiden.isNotEmpty() && !maiden.equals(surname, ignoreCase = true)) {
                if (surname.isNotEmpty()) sb.appendLine("2 _MARNM $surname")
                sb.appendLine("1 NAME ${listOf(given, "/$maiden/").filter { it.isNotEmpty() }.joinToString(" ")}")
                sb.appendLine("2 TYPE birth")
                if (given.isNotEmpty()) sb.appendLine("2 GIVN $given")
                sb.appendLine("2 SURN $maiden")
            }

            val sexCode = when {
                p.gender.equals("Female", ignoreCase = true) -> "F"
                p.gender.equals("Male", ignoreCase = true) -> "M"
                else -> "U"
            }
            sb.appendLine("1 SEX $sexCode")

            if (p.isLiving && (policy.protectLiving || policy.hideBirthDates || p.isPrivate)) {
                sb.appendLine("1 RESN privacy")
            }

            val bDateGed = formatGedcomDate(p.birthDate)
            if (bDateGed.isNotBlank() || p.birthPlace.isNotBlank()) {
                sb.appendLine("1 BIRT")
                if (bDateGed.isNotBlank()) sb.appendLine("2 DATE $bDateGed")
                if (p.birthPlace.isNotBlank()) sb.appendLine("2 PLAC ${p.birthPlace.trim()}")
            }

            if (!policy.hideDeceasedStatus && (!p.isLiving || p.deathDate.isNotBlank() || p.deathPlace.isNotBlank())) {
                sb.appendLine("1 DEAT Y")
                val dDateGed = formatGedcomDate(p.deathDate)
                if (dDateGed.isNotBlank()) sb.appendLine("2 DATE $dDateGed")
                if (p.deathPlace.isNotBlank()) sb.appendLine("2 PLAC ${p.deathPlace.trim()}")
            }

            childToFamc[p.id]?.let { famId ->
                sb.appendLine("1 FAMC @$famId@")
                val isAdoptPrimary = p.fatherRelationshipType.equals("Adoptive", true) ||
                    p.motherRelationshipType.equals("Adoptive", true)
                sb.appendLine("2 PEDI ${if (isAdoptPrimary) "adopted" else "birth"}")
            }
            childToAdoptFamc[p.id]?.let { adoptFamId ->
                if (adoptFamId != childToFamc[p.id]) {
                    sb.appendLine("1 FAMC @$adoptFamId@")
                    sb.appendLine("2 PEDI adopted")
                }
            }
            personToFams[p.id]?.distinct()?.forEach { famId ->
                sb.appendLine("1 FAMS @$famId@")
            }

            if (p.biography.isNotBlank()) {
                appendWrappedTag(sb, 1, "NOTE", p.biography.trim())
            }
        }

        // 4. Emit FAM records
        familyUnits.values.forEach { fam ->
            sb.appendLine("0 @${fam.famId}@ FAM")
            fam.husbId?.let { hId -> indiTagById[hId]?.let { sb.appendLine("1 HUSB @$it@") } }
            fam.wifeId?.let { wId -> indiTagById[wId]?.let { sb.appendLine("1 WIFE @$it@") } }

            val marrDateGed = formatGedcomDate(fam.marriageDate)
            if (fam.isMarried || marrDateGed.isNotBlank()) {
                sb.appendLine("1 MARR")
                if (marrDateGed.isNotBlank()) sb.appendLine("2 DATE $marrDateGed")
            }

            val endDateGed = formatGedcomDate(fam.endDate)
            if (fam.status.equals("Divorced", ignoreCase = true)) {
                sb.appendLine("1 DIV")
                if (endDateGed.isNotBlank()) sb.appendLine("2 DATE $endDateGed")
            } else if (fam.status.equals("Annulled", ignoreCase = true)) {
                sb.appendLine("1 ANUL")
                if (endDateGed.isNotBlank()) sb.appendLine("2 DATE $endDateGed")
            }

            val orderedChildIds = fam.childIds
                .mapNotNull { personById[it] }
                .let { com.example.btproject2.engine.BirthOrderEngine.sortSiblings(it) }
                .map { it.id }
            orderedChildIds.forEach { cId ->
                indiTagById[cId]?.let { sb.appendLine("1 CHIL @$it@") }
            }
        }

        sb.appendLine("0 TRLR")
        return sb.toString()
    }

    /**
     * Appends a GEDCOM text value obeying the 255-character line limit via `CONT` (new line)
     * and word-boundary `CONC` (same paragraph continuation without splitting words mid-character).
     */
    private fun appendWrappedTag(sb: StringBuilder, level: Int, tag: String, rawText: String) {
        val paragraphs = rawText.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val subLevel = level + 1
        paragraphs.forEachIndexed { pIdx, paragraph ->
            val chunks = splitOnWordBoundary(paragraph, MAX_GEDCOM_VALUE_LEN)
            if (chunks.isEmpty()) {
                if (pIdx == 0) sb.appendLine("$level $tag") else sb.appendLine("$subLevel CONT")
            } else {
                chunks.forEachIndexed { cIdx, chunk ->
                    when {
                        pIdx == 0 && cIdx == 0 -> sb.appendLine("$level $tag $chunk")
                        cIdx == 0 -> sb.appendLine("$subLevel CONT $chunk")
                        else -> sb.appendLine("$subLevel CONC $chunk")
                    }
                }
            }
        }
    }

    private fun splitOnWordBoundary(text: String, maxLen: Int): List<String> {
        if (text.isEmpty()) return emptyList()
        if (text.length <= maxLen) return listOf(text)
        val out = mutableListOf<String>()
        var idx = 0
        while (idx < text.length) {
            val remaining = text.length - idx
            if (remaining <= maxLen) {
                out.add(text.substring(idx))
                break
            }
            val limit = idx + maxLen
            var splitAt = text.lastIndexOf(' ', limit - 1)
            if (splitAt <= idx) {
                splitAt = limit
            } else {
                // Keep trailing space on the first chunk so CONC rejoins without gluing words together
                splitAt += 1
            }
            out.add(text.substring(idx, splitAt))
            idx = splitAt
        }
        return out
    }
}
