package com.example.btproject2.engine

import com.example.btproject2.models.Person
import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin Philippine PSA Municipal Form No. 102 (Certificate of Live Birth) Reference
 * Validation, Real SECPA Boxed-Table Parser & 3-Level Clerical Typo Engine.
 *
 * Designed strictly for offline on-device use under RA 10173 (Data Privacy Act of 2012) and
 * RA 9048 (Clerical Error Law):
 * - Explicitly blocks other PSA civil registry documents (Certificate of Marriage Form 97,
 *   Certificate of Death Form 103, CENOMAR) as well as unrelated selfies/posters.
 * - Parses BOTH clean single-line ("1. NAME: ...") AND real PSA SECPA multi-column boxed tables
 *   ("1. NAME (First) (Middle) (Last)" with values on the line underneath, "X 2 Female",
 *   "18 DECEMBER 1965", "6. MAIDEN NAME", "13. NAME", "Registry No." below label, etc.).
 * - Filters out redactions ("XXXXX", "****", "----") and enforces a strict Core Identity Read Guard:
 *   NEVER grants a Verified badge if the child's name is redacted or unreadable on a faded copy;
 *   instead returns [MatchOutcome.PARTIAL_UNREADABLE] showing whichever fields were read cleanly.
 */
object PsaBirthCertificateEngine {

    enum class MatchOutcome {
        WRONG_PSA_FORM,          // Genuine PSA form, but Marriage (Form 97), Death (Form 103), or CENOMAR
        NOT_FORM_102,            // Random photo / non-PSA document
        PARTIAL_UNREADABLE,      // Genuine Form 102, but core name is redacted (XXXXX) or too faint to verify
        MICROFILM_CLOSEUP_NEEDED,// Genuine Form 102 with matching surname & fuzzy-close first name; needs tighter top-half crop
        AUTO_FILL_READY,         // Empty draft + readable Child Name on Form 102
        VERIFIED_EXACT,          // Core identity read and matched cleanly
        MINOR_TYPO_REVIEW,       // 1-2 letter clerical typo (RA 9048) while core identity aligns
        HARD_MISMATCH            // Real Form 102 belonging to a different person / sex / birth date
    }

    enum class FieldDiffSeverity {
        EXACT,
        MINOR_TYPO,
        HARD_MISMATCH,
        OPTIONAL_SKIPPED
    }

    data class FieldComparison(
        val fieldKey: String,        // "firstName", "lastName", "sex", "birthDate"
        val fieldLabel: String,      // "First Name", "Last Name", "Sex", "Birth Date"
        val treeValue: String,
        val certValue: String,
        val severity: FieldDiffSeverity,
        val editDistance: Int = 0
    )

    data class ParsedBirthCertificate(
        val isForm102Document: Boolean,
        val wrongFormType: String = "", // "", "MARRIAGE_FORM_97", "DEATH_FORM_103", "CENOMAR"
        val detectedMarkers: List<String> = emptyList(),
        val rawSnippet: String = "",
        val registryNumber: String = "",
        val childFirstName: String = "",
        val childMiddleName: String = "",
        val childLastName: String = "",
        val childSuffix: String = "",
        val sex: String = "",            // "Male", "Female", or ""
        val birthDateIso: String = "",   // "YYYY-MM-DD" or ""
        val birthPlace: String = "",
        val birthType: String = "Single",// "Single", "Twin", "Triplet"
        val multipleBirthOrder: Int? = null,
        val birthOrder: Int? = null,
        val motherFullName: String = "",
        val fatherFullName: String = "",
        val nameAppearsRedacted: Boolean = false
    ) {
        val childFullName: String
            get() = listOf(childFirstName, childMiddleName, childLastName, childSuffix)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" ")

        fun hasReadableCoreName(): Boolean {
            val f = childFirstName.trim()
            val l = childLastName.trim()
            if (f.length < 2 || l.length < 2) return false
            if (looksRedacted(f) || looksRedacted(l)) return false
            // No real human name contains digits mixed into letters (e.g., OCR noise "U8e", "0nly", "5a")
            if (f.any { it.isDigit() } || l.any { it.isDigit() }) return false
            val fTokens = f.split(Regex("\\s+")).filter { it.isNotBlank() }
            val lTokens = l.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (fTokens.isEmpty() || lTokens.isEmpty()) return false
            if (fTokens.all { isLikelyFormOrOcrgNoiseToken(it) } || lTokens.all { isLikelyFormOrOcrgNoiseToken(it) }) return false
            if (fTokens.any { isLikelyFormOrOcrgNoiseToken(it) } && lTokens.any { isLikelyFormOrOcrgNoiseToken(it) }) return false
            return true
        }

        fun readableFieldsSummaryLines(): List<String> {
            val out = mutableListOf<String>()
            if (registryNumber.isNotBlank()) out.add("Registry No.: $registryNumber")
            if (childFullName.isNotBlank()) out.add("Name: $childFullName")
            if (sex.isNotBlank()) out.add("Sex: $sex")
            if (birthDateIso.isNotBlank()) out.add("Birth Date: $birthDateIso")
            if (birthPlace.isNotBlank()) out.add("Birth Place: $birthPlace")
            if (birthOrder != null) out.add("Birth Order: ${BirthOrderEngine.formatOrdinal(birthOrder)} ($birthType)")
            if (motherFullName.isNotBlank()) out.add("Mother: $motherFullName")
            if (fatherFullName.isNotBlank()) out.add("Father: $fatherFullName")
            return out
        }
    }

    data class SuggestedParents(
        val father: Person? = null,
        val mother: Person? = null
    )

    data class CrossCheckReport(
        val outcome: MatchOutcome,
        val parsed: ParsedBirthCertificate,
        val coreMatchedCount: Int,
        val coreEvaluatedCount: Int,
        val comparisons: List<FieldComparison>,
        val minorTypoField: FieldComparison? = null,
        val hardMismatchFields: List<FieldComparison> = emptyList(),
        val headline: String,
        val plainSummary: String
    )

    private val MONTH_MAP = mapOf(
        "JAN" to 1, "JANUARY" to 1, "ENERO" to 1,
        "FEB" to 2, "FEBRUARY" to 2, "PEBRERO" to 2,
        "MAR" to 3, "MARCH" to 3, "MARSO" to 3,
        "APR" to 4, "APRIL" to 4, "ABRIL" to 4,
        "MAY" to 5, "MAYO" to 5,
        "JUN" to 6, "JUNE" to 6, "HUNYO" to 6,
        "JUL" to 7, "JULY" to 7, "HULYO" to 7,
        "AUG" to 8, "AUGUST" to 8, "AGOSTO" to 8,
        "SEP" to 9, "SEPT" to 9, "SEPTEMBER" to 9, "SETYEMBRE" to 9,
        "OCT" to 10, "OCTOBER" to 10, "OKTUBRE" to 10,
        "NOV" to 11, "NOVEMBER" to 11, "NOBYEMBRE" to 11,
        "DEC" to 12, "DECEMBER" to 12, "DISYEMBRE" to 12
    )

    private val KNOWN_SUFFIXES = setOf("JR", "JR.", "SR", "SR.", "II", "III", "IV", "V")

    private val MARRIAGE_BLOCK_MARKERS = listOf(
        "CERTIFICATE OF MARRIAGE",
        "MUNICIPAL FORM NO. 97",
        "MUNICIPAL FORM NO 97",
        "FORM NO. 97",
        "FORM NO 97",
        "CONTRACTING PARTIES",
        "SOLEMNIZING OFFICER",
        "PLACE OF MARRIAGE",
        "MARRIAGE LICENSE NO"
    )

    private val DEATH_BLOCK_MARKERS = listOf(
        "CERTIFICATE OF DEATH",
        "MUNICIPAL FORM NO. 103",
        "MUNICIPAL FORM NO 103",
        "FORM NO. 103",
        "FORM NO 103",
        "CAUSE OF DEATH",
        "DATE OF DEATH",
        "PLACE OF DEATH",
        "CORPSE DISPOSAL"
    )

    private val CENOMAR_BLOCK_MARKERS = listOf(
        "CERTIFICATE OF NO MARRIAGE",
        "ADVISORY ON MARRIAGES",
        "CENOMAR"
    )

    private val FORM_102_PRIMARY_MARKERS = listOf(
        "CERTIFICATE OF LIVE BIRTH",
        "MUNICIPAL FORM NO. 102",
        "MUNICIPAL FORM NO 102",
        "FORM NO. 102",
        "FORM NO 102",
        "LIVE BIRTH"
    )

    private val FORM_102_BIRTH_SPECIFIC_MARKERS = listOf(
        "TYPE OF BIRTH",
        "BIRTH ORDER",
        "WEIGHT AT BIRTH",
        "IF MULTIPLE BIRTH",
        "CERTIFICATION OF BIRTH",
        "TOTAL NUMBER OF CHILDREN BORN ALIVE",
        "ATTENDANT"
    )

    private val FORM_102_GENERAL_PSA_MARKERS = listOf(
        "REPUBLIC OF THE PHILIPPINES",
        "OFFICE OF THE CIVIL REGISTRAR",
        "CIVIL REGISTRAR GENERAL",
        "PHILIPPINE STATISTICS AUTHORITY",
        "NATIONAL STATISTICS OFFICE",
        "REGISTRY NO"
    )

    // PSA Birth Reference Number (BReN) is printed exclusively on modern PSA SECPA Certificates of Live Birth.
    private val BREN_KEYWORD_REGEX = Regex("\\bB\\s*R\\s*[E3]\\s*N\\b")
    private val BREN_CODE_REGEX = Regex("\\b\\d{5,7}-[A-Z0-9]{4,9}-\\d\\b")
    private val SECPA_AUTH_CLUES = listOf(
        "STATISTIC",
        "STA TISTIC",
        "DOCUMENTARY STAMP",
        "DOCUMENTANA",
        "STAMP TAX",
        "FAX PAID",
        "TAX PAID",
        "CIVIL REGISTRAR",
        "PAGE 1"
    )

    /**
     * Parses raw on-device OCR text extracted by Google ML Kit into structured Municipal Form No. 102
     * fields, rejecting wrong PSA civil registry forms (Form 97 Marriage, Form 103 Death, CENOMAR)
     * and non-PSA photos.
     */
    fun parseOcrText(rawText: String): ParsedBirthCertificate {
        val lines = rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotEmpty() }

        val firstReadableSnippet = lines.firstOrNull { it.length >= 4 }?.take(64).orEmpty()
        if (lines.isEmpty()) {
            return ParsedBirthCertificate(isForm102Document = false, rawSnippet = "")
        }

        val upperFull = lines.joinToString("\n").uppercase(Locale.ROOT)
        val detectedMarkers = mutableListOf<String>()

        // 1. Explicit Negative Civil-Registry Blocklist (Marriage Form 97, Death Form 103, CENOMAR)
        val hasPrimaryBirthHeader = FORM_102_PRIMARY_MARKERS.any { upperFull.contains(it) }
        if (!hasPrimaryBirthHeader) {
            val marriageHits = MARRIAGE_BLOCK_MARKERS.filter { upperFull.contains(it) }
            if (marriageHits.isNotEmpty()) {
                return ParsedBirthCertificate(
                    isForm102Document = false,
                    wrongFormType = "MARRIAGE_FORM_97",
                    detectedMarkers = marriageHits,
                    rawSnippet = firstReadableSnippet
                )
            }
            val deathHits = DEATH_BLOCK_MARKERS.filter { upperFull.contains(it) }
            if (deathHits.isNotEmpty()) {
                return ParsedBirthCertificate(
                    isForm102Document = false,
                    wrongFormType = "DEATH_FORM_103",
                    detectedMarkers = deathHits,
                    rawSnippet = firstReadableSnippet
                )
            }
            val cenomarHits = CENOMAR_BLOCK_MARKERS.filter { upperFull.contains(it) }
            if (cenomarHits.isNotEmpty()) {
                return ParsedBirthCertificate(
                    isForm102Document = false,
                    wrongFormType = "CENOMAR",
                    detectedMarkers = cenomarHits,
                    rawSnippet = firstReadableSnippet
                )
            }
        }

        // 2. Strict Birth Certificate Form 102 Gate:
        // Requires either:
        //  (a) a primary Live Birth / Form 102 marker, OR
        //  (b) a general PSA header AND >=2 birth-specific landmarks, OR
        //  (c) an authentic PSA Birth Reference Number ("BReN") paired with a BReN code or SECPA stamp clue.
        val primaryHits = FORM_102_PRIMARY_MARKERS.filter { upperFull.contains(it) }
        val birthSpecificHits = FORM_102_BIRTH_SPECIFIC_MARKERS.filter { upperFull.contains(it) }
        val generalHits = FORM_102_GENERAL_PSA_MARKERS.filter { upperFull.contains(it) }
        val hasBrenKeyword = BREN_KEYWORD_REGEX.containsMatchIn(upperFull)
        val hasBrenCode = BREN_CODE_REGEX.containsMatchIn(upperFull)
        val hasSecpaClue = SECPA_AUTH_CLUES.any { upperFull.contains(it) }
        val hasBrenBirthMarker = hasBrenKeyword && (hasBrenCode || hasSecpaClue)

        detectedMarkers.addAll(primaryHits)
        detectedMarkers.addAll(birthSpecificHits)
        detectedMarkers.addAll(generalHits)
        if (hasBrenBirthMarker) {
            detectedMarkers.add("PSA BReN (Birth Reference Number)")
        }

        val isForm102 = primaryHits.isNotEmpty() ||
            (generalHits.isNotEmpty() && birthSpecificHits.size >= 2) ||
            hasBrenBirthMarker
        if (!isForm102) {
            return ParsedBirthCertificate(
                isForm102Document = false,
                detectedMarkers = detectedMarkers.distinct(),
                rawSnippet = firstReadableSnippet
            )
        }

        val registryNo = extractRegistryNumber(lines)
        val childNameResult = extractChildName(lines)
        val sex = extractSex(lines)
        val birthDateIso = extractBirthDateIso(lines)
        val birthPlace = extractBirthPlace(lines)
        val (birthType, multiOrder, birthOrder) = extractBirthOrderDetails(lines)
        val motherName = extractParentName(lines, isMother = true)
        val fatherName = extractParentName(lines, isMother = false)

        return ParsedBirthCertificate(
            isForm102Document = true,
            detectedMarkers = detectedMarkers.distinct(),
            rawSnippet = firstReadableSnippet,
            registryNumber = registryNo,
            childFirstName = childNameResult.first,
            childMiddleName = childNameResult.middle,
            childLastName = childNameResult.last,
            childSuffix = childNameResult.suffix,
            sex = sex,
            birthDateIso = birthDateIso,
            birthPlace = birthPlace,
            birthType = birthType,
            multipleBirthOrder = multiOrder,
            birthOrder = birthOrder,
            motherFullName = motherName,
            fatherFullName = fatherName,
            nameAppearsRedacted = childNameResult.appearsRedacted
        )
    }

    /**
     * Merges a verified Pass 1 full-page Form 102 parse with a focused Pass 2 zoomed-in crop of
     * the Item 1–4 top identity strip. Keeps all Pass 1 full-page details (parents, birth place,
     * birth order) while upgrading Child Name, Sex, Birth Date, or Registry No. if the zoomed pass
     * read them more cleanly. Never weakens the redaction/honesty guard.
     */
    fun mergeWithIdentityZoomPass(
        pass1: ParsedBirthCertificate,
        zoomedIdentityRawText: String,
        preferZoomedFields: Boolean = false
    ): ParsedBirthCertificate {
        if (!pass1.isForm102Document) return pass1
        val bandLines = zoomedIdentityRawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotEmpty() }
        if (bandLines.isEmpty()) return pass1

        val bandName = extractChildName(bandLines)
        val bandSex = extractSex(bandLines)
        val bandDate = extractBirthDateIso(bandLines)
        val bandReg = extractRegistryNumber(bandLines)

        val candidateFromBand = pass1.copy(
            childFirstName = bandName.first,
            childMiddleName = bandName.middle,
            childLastName = bandName.last,
            childSuffix = bandName.suffix,
            nameAppearsRedacted = pass1.nameAppearsRedacted || bandName.appearsRedacted
        )

        val pass1WordCount = listOf(pass1.childFirstName, pass1.childMiddleName, pass1.childLastName)
            .filter { it.isNotBlank() }.sumOf { it.split(Regex("\\s+")).size }
        val bandWordCount = listOf(bandName.first, bandName.middle, bandName.last)
            .filter { it.isNotBlank() }.sumOf { it.split(Regex("\\s+")).size }

        // Prefer the sharper zoomed Pass 2 name when explicitly cropped by the user,
        // when Pass 1 failed, or when Pass 2 recovered a fuller First + Middle + Last name.
        val useBandName = !bandName.appearsRedacted && candidateFromBand.hasReadableCoreName() && (
            preferZoomedFields ||
            !pass1.hasReadableCoreName() ||
            (pass1.childMiddleName.isBlank() && bandName.middle.isNotBlank()) ||
            bandWordCount > pass1WordCount
        )

        return pass1.copy(
            registryNumber = if (preferZoomedFields && bandReg.isNotBlank()) bandReg else pass1.registryNumber.ifBlank { bandReg },
            childFirstName = if (useBandName) bandName.first else pass1.childFirstName,
            childMiddleName = if (useBandName) bandName.middle else pass1.childMiddleName,
            childLastName = if (useBandName) bandName.last else pass1.childLastName,
            childSuffix = if (useBandName) bandName.suffix else pass1.childSuffix,
            sex = if (preferZoomedFields && bandSex.isNotBlank()) bandSex else pass1.sex.ifBlank { bandSex },
            birthDateIso = if (preferZoomedFields && bandDate.isNotBlank()) bandDate else pass1.birthDateIso.ifBlank { bandDate },
            nameAppearsRedacted = pass1.nameAppearsRedacted || bandName.appearsRedacted
        )
    }

    /**
     * Cross-checks a parsed Form 102 certificate against a family member's profile (or draft inputs).
     *
     * Strict Honesty Rules:
     * - Wrong PSA civil form (Marriage 97 / Death 103 / CENOMAR) -> [MatchOutcome.WRONG_PSA_FORM].
     * - Non-PSA photo -> [MatchOutcome.NOT_FORM_102].
     * - Genuine Form 102 whose child name is redacted (`XXXXX`) or unreadable -> [MatchOutcome.PARTIAL_UNREADABLE]
     *   (NEVER rubber-stamps a fake Verified badge when OCR couldn't read the child's name!).
     * - Empty draft + readable child name -> [MatchOutcome.AUTO_FILL_READY].
     * - Filled profile + readable Form 102 -> 3-level evaluation (`VERIFIED_EXACT`, `MINOR_TYPO_REVIEW`, `HARD_MISMATCH`).
     */
    fun crossCheck(
        treeFirstName: String,
        treeLastName: String,
        treeSex: String,
        treeBirthDate: String,
        parsed: ParsedBirthCertificate
    ): CrossCheckReport {
        if (parsed.wrongFormType.isNotEmpty()) {
            val (headline, docName) = when (parsed.wrongFormType) {
                "MARRIAGE_FORM_97" -> "That's a PSA Marriage Certificate (Form 97)" to "a PSA Certificate of Marriage (Municipal Form No. 97)"
                "DEATH_FORM_103" -> "That's a PSA Death Certificate (Form 103)" to "a PSA Certificate of Death (Municipal Form No. 103)"
                else -> "That's a PSA CENOMAR, Not a Birth Certificate" to "a PSA CENOMAR / Advisory on Marriages"
            }
            return CrossCheckReport(
                outcome = MatchOutcome.WRONG_PSA_FORM,
                parsed = parsed,
                coreMatchedCount = 0,
                coreEvaluatedCount = 0,
                comparisons = emptyList(),
                headline = headline,
                plainSummary = "KinTrace detected $docName, not a Certificate of Live Birth (Form 102). You can still archive it under Proof Documents using \"Attach Other Document\", or scan a Birth Certificate instead."
            )
        }

        if (!parsed.isForm102Document) {
            val snippetText = parsed.rawSnippet.takeIf { it.isNotBlank() }
                ?.let { "Detected text: \"$it\". " }
                ?: ""
            return CrossCheckReport(
                outcome = MatchOutcome.NOT_FORM_102,
                parsed = parsed,
                coreMatchedCount = 0,
                coreEvaluatedCount = 0,
                comparisons = emptyList(),
                headline = "Not a PSA Birth Certificate",
                plainSummary = "${snippetText}No Municipal Form No. 102 headers were found. KinTrace refuses to mark unrelated photos as Verified—you can scan a real copy or save normally as Self-Entered."
            )
        }

        // Strict Core Identity Read Guard: never grant Verified or pretend auto-fill succeeded
        // when Item 1 (Child's Name) is redacted (XXXXX) or unreadable on a tiny/faded scan!
        if (!parsed.hasReadableCoreName()) {
            val readableLines = parsed.readableFieldsSummaryLines()
            val reasonText = if (parsed.nameAppearsRedacted) {
                "Item 1 (Child's Name) appears redacted or masked (e.g., XXXXX) on this copy."
            } else {
                "Item 1 (Child's Name) print is too small or faint to read reliably from this copy."
            }
            val foundPart = if (readableLines.isNotEmpty()) {
                " Readable details found: ${readableLines.joinToString(" · ")}."
            } else {
                ""
            }
            return CrossCheckReport(
                outcome = MatchOutcome.PARTIAL_UNREADABLE,
                parsed = parsed,
                coreMatchedCount = 0,
                coreEvaluatedCount = 0,
                comparisons = emptyList(),
                headline = if (parsed.nameAppearsRedacted) "Name Is Redacted on This Copy" else "Genuine Form 102 — Name Print Too Faint",
                plainSummary = "This is a genuine PSA Certificate of Live Birth, but $reasonText KinTrace will not grant a Verified seal without reading the full name.$foundPart"
            )
        }

        val cleanTreeFirst = treeFirstName.trim()
        val cleanTreeLast = treeLastName.trim()
        val cleanTreeSex = normalizeSex(treeSex)
        val cleanTreeDate = normalizeBirthDateToIso(treeBirthDate)

        // Step 1 Auto-Fill mode: user hasn't typed identity yet and we DO have a real readable child name!
        if (cleanTreeFirst.isEmpty() && cleanTreeLast.isEmpty()) {
            return CrossCheckReport(
                outcome = MatchOutcome.AUTO_FILL_READY,
                parsed = parsed,
                coreMatchedCount = 3,
                coreEvaluatedCount = 3,
                comparisons = emptyList(),
                headline = "Form 102 Read Offline",
                plainSummary = "Ready to auto-fill ${parsed.childFullName} across Steps 1–3 cleanly. No photo is saved unless you turn Save Copy ON."
            )
        }

        val comparisons = mutableListOf<FieldComparison>()

        // 1. First Name
        if (cleanTreeFirst.isNotEmpty() && parsed.childFirstName.isNotBlank()) {
            comparisons.add(compareNameField("firstName", "First Name", cleanTreeFirst, parsed.childFirstName))
        }

        // 2. Last Name
        if (cleanTreeLast.isNotEmpty() && parsed.childLastName.isNotBlank()) {
            comparisons.add(compareNameField("lastName", "Last Name", cleanTreeLast, parsed.childLastName))
        }

        // 3. Sex
        val parsedSex = normalizeSex(parsed.sex)
        if (cleanTreeSex.isNotEmpty() && parsedSex.isNotEmpty()) {
            val sev = if (cleanTreeSex.equals(parsedSex, ignoreCase = true)) {
                FieldDiffSeverity.EXACT
            } else {
                FieldDiffSeverity.HARD_MISMATCH
            }
            comparisons.add(FieldComparison("sex", "Sex", cleanTreeSex, parsedSex, sev, if (sev == FieldDiffSeverity.EXACT) 0 else 1))
        }

        // 4. Birth Date
        if (cleanTreeDate.isNotEmpty() && parsed.birthDateIso.isNotBlank()) {
            val dateSev = compareBirthDates(cleanTreeDate, parsed.birthDateIso)
            comparisons.add(FieldComparison("birthDate", "Birth Date", cleanTreeDate, parsed.birthDateIso, dateSev))
        } else if (treeBirthDate.trim().matches(Regex("^\\d{4}$")) && parsed.birthDateIso.length >= 4) {
            val yearMatch = parsed.birthDateIso.startsWith(treeBirthDate.trim())
            comparisons.add(
                FieldComparison(
                    "birthDate",
                    "Birth Year",
                    treeBirthDate.trim(),
                    parsed.birthDateIso,
                    if (yearMatch) FieldDiffSeverity.EXACT else FieldDiffSeverity.HARD_MISMATCH
                )
            )
        }

        val nameEvaluated = comparisons.any { it.fieldKey == "firstName" || it.fieldKey == "lastName" }
        if (!nameEvaluated) {
            return CrossCheckReport(
                outcome = MatchOutcome.PARTIAL_UNREADABLE,
                parsed = parsed,
                coreMatchedCount = 0,
                coreEvaluatedCount = comparisons.size,
                comparisons = comparisons,
                headline = "Could Not Confirm Name on Certificate",
                plainSummary = "KinTrace needs to read and match the child's name on Form 102 before granting a Verified seal. Try a closer, sharper photo or continue manually."
            )
        }

        val hardMismatches = comparisons.filter { it.severity == FieldDiffSeverity.HARD_MISMATCH }
        val minorTypos = comparisons.filter { it.severity == FieldDiffSeverity.MINOR_TYPO }
        val exactCount = comparisons.count { it.severity == FieldDiffSeverity.EXACT }
        val evaluated = comparisons.size

        if (hardMismatches.isNotEmpty()) {
            val profileLabel = "$cleanTreeFirst $cleanTreeLast".trim().ifEmpty { "this profile" }
            if (isMicrofilmNearMatch(cleanTreeFirst, cleanTreeLast, parsed, hardMismatches)) {
                return CrossCheckReport(
                    outcome = MatchOutcome.MICROFILM_CLOSEUP_NEEDED,
                    parsed = parsed,
                    coreMatchedCount = exactCount,
                    coreEvaluatedCount = evaluated,
                    comparisons = comparisons,
                    hardMismatchFields = hardMismatches,
                    headline = "Faint Microfilm — Frame Top Half Closer",
                    plainSummary = "This is a real PSA Birth Certificate and parts of $profileLabel align, but vintage microfilm ink smudged a few letters. Use \"Crop Top Half\" below to zoom tightly onto Items 1–3 and re-scan offline."
                )
            }
            return CrossCheckReport(
                outcome = MatchOutcome.HARD_MISMATCH,
                parsed = parsed,
                coreMatchedCount = exactCount,
                coreEvaluatedCount = evaluated,
                comparisons = comparisons,
                hardMismatchFields = hardMismatches,
                headline = "Different Person or Birth Date",
                plainSummary = "This is a real PSA Form 102, but it does not match $profileLabel—so KinTrace blocks verification to prevent linking another relative's certificate by mistake."
            )
        }

        if (minorTypos.isNotEmpty()) {
            val primaryTypo = minorTypos.firstOrNull { it.fieldKey == "lastName" } ?: minorTypos.first()
            val letterWord = if (primaryTypo.editDistance <= 1) "1 letter apart" else "${primaryTypo.editDistance} letters apart"
            return CrossCheckReport(
                outcome = MatchOutcome.MINOR_TYPO_REVIEW,
                parsed = parsed,
                coreMatchedCount = exactCount,
                coreEvaluatedCount = evaluated,
                comparisons = comparisons,
                minorTypoField = primaryTypo,
                headline = "Minor Spelling Difference (${primaryTypo.fieldLabel})",
                plainSummary = "Only $letterWord — likely a clerical typo on the birth certificate (RA 9048), not a different person. Keeping \"${primaryTypo.treeValue}\" preserves your family spelling, or you can update it to \"${primaryTypo.certValue}\"."
            )
        }

        return CrossCheckReport(
            outcome = MatchOutcome.VERIFIED_EXACT,
            parsed = parsed,
            coreMatchedCount = exactCount,
            coreEvaluatedCount = evaluated,
            comparisons = comparisons,
            headline = "Core Identity Matched (Form 102)",
            plainSummary = "Name, Sex, and Birth Date align with the PSA Birth Certificate reference. Optional blank fields are never penalized."
        )
    }

    fun crossCheckPerson(person: Person, parsed: ParsedBirthCertificate): CrossCheckReport {
        return crossCheck(
            treeFirstName = person.firstName,
            treeLastName = person.lastName,
            treeSex = person.gender,
            treeBirthDate = person.birthDate,
            parsed = parsed
        )
    }

    fun matchExistingParents(parsed: ParsedBirthCertificate, allPersons: List<Person>): SuggestedParents {
        if (allPersons.isEmpty()) return SuggestedParents()
        val father = findBestParentMatch(parsed.fatherFullName, expectedGender = "Male", allPersons)
        val mother = findBestParentMatch(parsed.motherFullName, expectedGender = "Female", allPersons)
        return SuggestedParents(father = father, mother = mother)
    }

    fun formatClericalTypoNote(typo: FieldComparison, registryNo: String = ""): String {
        val regPart = registryNo.trim().takeIf { it.isNotEmpty() }?.let { " · Reg. $it" } ?: ""
        return "PSA Form 102 lists ${typo.fieldLabel.lowercase(Locale.ROOT)} as \"${typo.certValue}\" (RA 9048 clerical note$regPart)"
    }

    fun damerauLevenshtein(aRaw: String, bRaw: String): Int {
        val a = normalizeNameToken(aRaw)
        val b = normalizeNameToken(bRaw)
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        val lenA = a.length
        val lenB = b.length
        val dp = Array(lenA + 1) { IntArray(lenB + 1) }
        for (i in 0..lenA) dp[i][0] = i
        for (j in 0..lenB) dp[0][j] = j

        for (i in 1..lenA) {
            for (j in 1..lenB) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var best = min(min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    best = min(best, dp[i - 2][j - 2] + 1)
                }
                dp[i][j] = best
            }
        }
        return dp[lenA][lenB]
    }

    fun normalizeBirthDateToIso(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return ""

        // YYYY-MM-DD
        Regex("\\b(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})\\b").find(cleaned)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val d = m.groupValues[3].toIntOrNull() ?: return@let
            if (isValidYmd(y, mo, d)) return formatYmd(y, mo, d)
        }

        // DD MON YYYY (Official PSA Form 102 order: Day Month Year, e.g. "18 DECEMBER 1965" or "25 NOV 2019")
        Regex("\\b(\\d{1,2})[\\s,.-]+([A-Za-z]{3,12})[\\s,.-]+(\\d{4})\\b").find(cleaned)?.let { m ->
            val d = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = MONTH_MAP[m.groupValues[2].uppercase(Locale.ROOT)] ?: return@let
            val y = m.groupValues[3].toIntOrNull() ?: return@let
            if (isValidYmd(y, mo, d)) return formatYmd(y, mo, d)
        }

        // MON DD, YYYY (e.g. "Nov 25, 2019")
        Regex("\\b([A-Za-z]{3,12})[.\\s]+(\\d{1,2})[,\\s]+(\\d{4})\\b").find(cleaned)?.let { m ->
            val mo = MONTH_MAP[m.groupValues[1].uppercase(Locale.ROOT)] ?: return@let
            val d = m.groupValues[2].toIntOrNull() ?: return@let
            val y = m.groupValues[3].toIntOrNull() ?: return@let
            if (isValidYmd(y, mo, d)) return formatYmd(y, mo, d)
        }

        // MM/DD/YYYY
        Regex("\\b(\\d{1,2})[-/](\\d{1,2})[-/](\\d{4})\\b").find(cleaned)?.let { m ->
            val p1 = m.groupValues[1].toIntOrNull() ?: return@let
            val p2 = m.groupValues[2].toIntOrNull() ?: return@let
            val y = m.groupValues[3].toIntOrNull() ?: return@let
            val (mo, d) = if (p1 > 12 && p2 <= 12) Pair(p2, p1) else Pair(p1, p2)
            if (isValidYmd(y, mo, d)) return formatYmd(y, mo, d)
        }

        return ""
    }

    // ---------------------------------------------------------------------------------------------
    // REAL PSA SECPA BOXED-TABLE EXTRACTION HELPERS
    // ---------------------------------------------------------------------------------------------

    private data class NameExtractionResult(
        val first: String = "",
        val middle: String = "",
        val last: String = "",
        val suffix: String = "",
        val appearsRedacted: Boolean = false
    )

    private fun extractRegistryNumber(lines: List<String>): String {
        for (i in lines.indices) {
            val line = lines[i]
            val inline = Regex("(?:REGISTRY\\s*NO\\.?|REG\\.?\\s*NO\\.?)\\s*[:#-]?\\s*([0-9]{2,4}-[0-9A-Z]{2,12})", RegexOption.IGNORE_CASE)
                .find(line)
            if (inline != null) return inline.groupValues[1].trim()

            // Real PSA SECPA prints "Registry No." on one line and "1965-2397" directly below it
            if (line.uppercase(Locale.ROOT).contains("REGISTRY NO")) {
                val next = lines.getOrNull(i + 1).orEmpty()
                Regex("\\b([0-9]{4}-[0-9]{2,8})\\b").find(next)?.let { return it.groupValues[1].trim() }
                Regex("\\b([0-9]{4}-[0-9]{2,8})\\b").find(line)?.let { return it.groupValues[1].trim() }
            }
        }
        // Fallback: look in top 12 lines for PSA YYYY-NNNN pattern
        for (line in lines.take(12)) {
            Regex("\\b((?:19|20)\\d{2}-\\d{3,8})\\b").find(line)?.let { return it.groupValues[1].trim() }
        }
        // Fallback: extract modern PSA SECPA Birth Reference Number (BReN) code if visible
        for (line in lines) {
            val upper = line.uppercase(Locale.ROOT)
            BREN_CODE_REGEX.find(upper)?.let { return "BReN ${it.value}" }
        }
        return ""
    }

    private fun extractChildName(lines: List<String>): NameExtractionResult {
        // Pattern A: Single-line with colon/dash ("1. NAME: ARIA HAYES RUSSELL")
        for (i in lines.indices) {
            val line = lines[i]
            val inlineMatch = Regex("^(?:CHILD\\s+)?(?:[1I]\\.?\\s*)?(?:CHILD'?S?\\s*)?NAME\\s*[:\\-]\\s*(.+)$", RegexOption.IGNORE_CASE)
                .find(line)
            if (inlineMatch != null) {
                val rawVal = inlineMatch.groupValues[1]
                if (looksRedacted(rawVal)) return NameExtractionResult(appearsRedacted = true)
                val candidate = cleanExtractedNameValue(stripRightMarginCodes(rawVal))
                if (candidate.isNotBlank() && !isFormLabelOnly(candidate)) {
                    val split = splitFullName(candidate)
                    if (split.first.length >= 2 && split.last.length >= 2) return split
                }
            }
        }

        // Pattern B: Real PSA SECPA Boxed Item 1 (1965 / 1993 / 2007 / 2016+ editions):
        // Handles:
        //  1) Inline without colon: "1. NAME RENZY ADRA BUGARIN" or "1 NAME (First) RENZY ADRA BUGARIN"
        //  2) Standard boxed row below header: "1. NAME (First) (Middle) (Last)" -> "MARIA SANTOS REYES"
        //  3) Tilted phone photo splitting First / Middle / Last onto 2-4 consecutive lines before "2. SEX"
        //  4) Modern SECPA where "(First) (Middle) (Last)" prints BELOW the typed name!
        //  5) Tiny "1." dropped by OCR -> only "(First)" or "(First) (Middle)" visible in top half
        for (i in lines.indices) {
            val upper = lines[i].uppercase(Locale.ROOT)
            if (isParentHeaderLine(upper)) continue

            val isExplicitItem1 =
                (Regex("(?:^|\\s)(?:CHILD\\s+)?[1I][.)]?\\s*NAME\\b").containsMatchIn(upper) && !upper.contains("13") && !upper.contains("14") && !upper.contains("MAIDEN") && !upper.contains("HOSPITAL")) ||
                (upper == "NAME" && i < 16)
            val isSubLabelAnchor = i < 20 && (
                (upper.contains("(FIRST)") && (upper.contains("(MIDDLE)") || upper.contains("(LAST)"))) ||
                (upper.contains("FIRST") && upper.contains("MIDDLE") && upper.contains("LAST")) ||
                (upper.contains("(FIRST)") && !upper.contains("MULTIPLE"))
            )

            if (isExplicitItem1 || isSubLabelAnchor) {
                val collectedTokens = mutableListOf<String>()

                // Check inline trailing text on the Item 1 header line itself (e.g., "1. NAME RENZY ADRA BUGARIN")
                val inlineRest = stripItem1HeaderPrefixes(lines[i])
                if (looksRedacted(inlineRest)) return NameExtractionResult(appearsRedacted = true)
                val cleanedInline = cleanExtractedNameValue(stripRightMarginCodes(inlineRest))
                if (cleanedInline.isNotBlank() && !isFormLabelOnly(cleanedInline)) {
                    collectedTokens.addAll(extractCleanNameWords(cleanedInline))
                }

                // If anchor is "(First) (Middle) (Last)", check 1 line ABOVE it in case sub-labels sit under the typed name!
                if (collectedTokens.size < 2 && isSubLabelAnchor && i > 0) {
                    val prevLine = lines[i - 1]
                    if (!isTopHeaderOrBoundary(prevLine.uppercase(Locale.ROOT))) {
                        if (looksRedacted(prevLine)) return NameExtractionResult(appearsRedacted = true)
                        val prevClean = cleanExtractedNameValue(stripRightMarginCodes(stripItem1HeaderPrefixes(prevLine)))
                        if (prevClean.isNotBlank() && !isFormLabelOnly(prevClean)) {
                            val prevWords = extractCleanNameWords(prevClean)
                            if (prevWords.size >= 2) {
                                val splitPrev = splitFullName(prevWords.joinToString(" "))
                                if (splitPrev.first.length >= 2 && splitPrev.last.length >= 2) return splitPrev
                            }
                        }
                    }
                }

                // Scan up to 9 lines below Item 1 header until Item 2 (SEX) / Item 3 (DATE OF BIRTH) / Item 4.
                // 9 lines cleanly handles vertical column-by-column OCR ("(First)\nRENZY\n(Middle)\nADRA\n(Last)\nBUGARIN").
                for (offset in 1..9) {
                    val candLine = lines.getOrNull(i + offset) ?: break
                    val candUpper = candLine.uppercase(Locale.ROOT)
                    if (isItem1StopBoundary(candUpper)) break
                    if (looksRedacted(candLine)) return NameExtractionResult(appearsRedacted = true)
                    if (isSubLabelLineOnly(candUpper)) continue

                    val stripped = stripItem1HeaderPrefixes(stripRightMarginCodes(candLine))
                    val cleaned = cleanExtractedNameValue(stripped)
                    if (cleaned.isNotBlank() && !isFormLabelOnly(cleaned)) {
                        val words = extractCleanNameWords(cleaned)
                        if (words.isNotEmpty()) {
                            collectedTokens.addAll(words)
                            if (collectedTokens.size >= 6) break
                        }
                    }
                }

                // Drop any leading 1-letter vertical margin artifact (e.g., sideways "C H I L D" letter "C"/"H"/"I"/"L"/"D")
                while (collectedTokens.size >= 3 && collectedTokens.first().length == 1) {
                    collectedTokens.removeAt(0)
                }

                if (collectedTokens.size >= 2) {
                    val capped = collectedTokens.take(6).joinToString(" ")
                    val result = splitFullName(capped)
                    if (result.first.length >= 2 && result.last.length >= 2) return result
                }
            }
        }

        // Pattern C: Header-to-Sex Structural Zone Fallback
        // When tiny gray "1. NAME" and "(First) (Middle) (Last)" were BOTH too faint on SECPA paper,
        // inspect the clean vertical slot strictly between top Form 102 header ("City/Municipality" / "Registry No.")
        // and "2. SEX" / "3. DATE OF BIRTH".
        var topHeaderEndIdx = -1
        for (idx in 0 until min(14, lines.size)) {
            val u = lines[idx].uppercase(Locale.ROOT)
            if (u.contains("CITY/MUNICIPALITY") || u.contains("MUNICIPALITY") || u.contains("PROVINCE") || u.contains("REGISTRY NO") || u.contains("CERTIFICATE OF LIVE BIRTH")) {
                topHeaderEndIdx = idx
            }
        }
        val sexStartIdx = lines.indexOfFirst { line ->
            isItem1StopBoundary(line.uppercase(Locale.ROOT))
        }
        if (topHeaderEndIdx >= 0 && sexStartIdx > topHeaderEndIdx + 1 && sexStartIdx <= topHeaderEndIdx + 10) {
            val zoneTokens = mutableListOf<String>()
            for (k in (topHeaderEndIdx + 1) until sexStartIdx) {
                val candLine = lines[k]
                val candUpper = candLine.uppercase(Locale.ROOT)
                if (looksRedacted(candLine)) return NameExtractionResult(appearsRedacted = true)
                if (isSubLabelLineOnly(candUpper) || isTopHeaderOrBoundary(candUpper)) continue
                // Skip pure registry numbers like "1965-2397" or "2003-14821"
                if (Regex("^\\s*(?:19|20)\\d{2}-\\d{2,8}\\s*$").matches(candLine)) continue
                val cleaned = cleanExtractedNameValue(stripRightMarginCodes(stripItem1HeaderPrefixes(candLine)))
                if (cleaned.isNotBlank() && !isFormLabelOnly(cleaned)) {
                    zoneTokens.addAll(extractCleanNameWords(cleaned))
                    if (zoneTokens.size >= 6) break
                }
            }
            while (zoneTokens.size >= 3 && zoneTokens.first().length == 1) {
                zoneTokens.removeAt(0)
            }
            if (zoneTokens.size >= 2) {
                val result = splitFullName(zoneTokens.take(6).joinToString(" "))
                if (result.first.length >= 2 && result.last.length >= 2) return result
            }
        }

        return NameExtractionResult()
    }

    private fun isItem1StopBoundary(upper: String): Boolean {
        return Regex("(?:^|\\s)2\\.?\\s*SEX\\b").containsMatchIn(upper) ||
            upper == "SEX" ||
            upper.startsWith("SEX ") ||
            Regex("\\b(?:1\\s*MALE|2\\s*FEMALE|MALE\\s*/\\s*FEMALE)\\b").containsMatchIn(upper) ||
            upper.contains("DATE OF BIRTH") ||
            upper.contains("PLACE OF BIRTH") ||
            upper.contains("TYPE OF BIRTH") ||
            Regex("(?:^|\\s)3\\.?\\s*DATE\\b").containsMatchIn(upper) ||
            isParentHeaderLine(upper)
    }

    private fun isTopHeaderOrBoundary(upper: String): Boolean {
        return upper.contains("REPUBLIC OF THE PHILIPPINES") ||
            upper.contains("CIVIL REGISTRAR") ||
            upper.contains("MUNICIPAL FORM") ||
            upper.contains("CERTIFICATE OF LIVE BIRTH") ||
            upper.contains("PROVINCE") ||
            upper.contains("CITY/MUNICIPALITY") ||
            upper.contains("MUNICIPALITY") ||
            upper.contains("REGISTRY NO") ||
            upper.contains("STATISTICS AUTHORITY") ||
            upper.contains("STATISTICS OFFICE") ||
            upper.contains("TO BE FILLED UP") ||
            upper.contains("OCRG USE ONLY") ||
            upper.contains("POPULATION REFERENCE")
    }

    private fun isParentHeaderLine(upper: String): Boolean {
        return (upper.contains("MAIDEN") && upper.contains("NAME")) ||
            Regex("(?:^|\\s)(?:6|7)\\.?\\s*MAIDEN\\b").containsMatchIn(upper) ||
            Regex("(?:^|\\s)(?:13|14)\\.?\\s*NAME\\b").containsMatchIn(upper)
    }

    private fun isSubLabelLineOnly(upper: String): Boolean {
        val stripped = upper
            .replace(Regex("\\((?:FIRST|MIDDLE|LAST|GIVEN|SURNAME|FAMILY|NAME|DAY|MONTH|YEAR)[^)]*\\)"), " ")
            .replace(Regex("\\b(?:FIRST|MIDDLE|LAST|GIVEN|SURNAME|CHILD|NAME|1\\.?|I\\.?)\\b"), " ")
            .replace(Regex("[^A-Z]"), "")
        return stripped.length < 2
    }

    private fun stripItem1HeaderPrefixes(line: String): String {
        return line
            .replace(Regex("^(?:CHILD\\s+)?(?:[1I]\\.?\\s*)?(?:CHILD'?S?\\s*)?NAME\\b\\s*[:\\-]?", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\bCHILD\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\((?:First|Middle|Last|Given|Surname|Family\\s*Name)[^)]*\\)", RegexOption.IGNORE_CASE), " ")
            .trim()
    }

    private fun isLikelyFormOrOcrgNoiseToken(rawTok: String): Boolean {
        val tok = rawTok.trim('.', ',', ';', ':', '-', '_', '|', '/', '(', ')', '[', ']')
        if (tok.isEmpty()) return true
        // Mixed letters + digits (e.g., "U8e", "0nly", "5a", "Midd1e") are ALWAYS OCR noise, never human names
        if (tok.any { it.isDigit() }) return true
        val u = tok.uppercase(Locale.ROOT)
        val exactNoise = setOf(
            "FIRST", "MIDDLE", "LAST", "GIVEN", "SURNAME", "NAME", "CHILD", "SEX", "MALE", "FEMALE",
            "PROVINCE", "CITY", "MUNICIPALITY", "REGISTRY", "NO", "NA", "NUMBER", "FORM", "BIRTH", "LIVE",
            "CERTIFICATE", "REPUBLIC", "PHILIPPINES", "OCRG", "OCAG", "CCRG", "POPULATION", "REFERENCE",
            "NEFERENC", "REMARKS", "ANNOTATION", "DAY", "MONTH", "YEAR", "BREN", "TISTIC", "STASTIC",
            "FOR", "USE", "ONLY", "OLY", "ONIY", "MIDDIE", "MIDDIA", "MIDDLA", "MIDDLO", "MLDDLE",
            "FLRST", "FIRSF", "LASF", "LEST", "POPUTATTO", "POPULATTO", "POPULATN", "DOCUMENTANA",
            "TO", "BE", "FILLED", "UP", "BY", "THE", "OF", "IN", "AT", "ON", "IF", "IS", "TYPE", "PLACE", "DATE"
        )
        if (u in exactNoise) return true
        // Fuzzy OCR garble guard against Form 102 header & OCRG sidebar keywords
        if (u.length >= 4) {
            // 1) Guard "MIDDLE" garbles like "Middia" / "Middla" (dist <= 2 when anchored on MID/MLD)
            if ((u.startsWith("MID") || u.startsWith("MLD")) && kotlin.math.abs(u.length - 6) <= 1 && damerauLevenshtein(u, "MIDDLE") <= 2) {
                return true
            }
            // 2) Guard long form words like "POPULATION" -> "Poputatto" (dist <= 3, similarity >= 0.68)
            val longHeaders = listOf("POPULATION", "REFERENCE", "ANNOTATION", "MUNICIPALITY", "CERTIFICATE", "DOCUMENTARY")
            for (hdr in longHeaders) {
                if (kotlin.math.abs(u.length - hdr.length) <= 2) {
                    val d = damerauLevenshtein(u, hdr)
                    val sim = 1.0 - (d.toDouble() / max(u.length, hdr.length).toDouble())
                    if (d <= 3 && sim >= 0.68) return true
                }
            }
            // 3) Standard 1-letter guard for shorter header keywords
            val fuzzyHeaders = listOf(
                "FIRST", "MIDDLE", "OCRG", "ONLY", "REMARKS", "REGISTRY", "PROVINCE"
            )
            for (hdr in fuzzyHeaders) {
                if (kotlin.math.abs(u.length - hdr.length) <= 1 && damerauLevenshtein(u, hdr) <= 1) {
                    return true
                }
            }
        }
        return false
    }

    private fun extractCleanNameWords(cleaned: String): List<String> {
        return cleaned.split(Regex("\\s+"))
            .map { it.trim('.', ',', ';', ':', '-', '_', '|', '/', '(', ')', '[', ']') }
            .filter { tok ->
                if (tok.isEmpty()) return@filter false
                val u = tok.uppercase(Locale.ROOT)
                if (u in KNOWN_SUFFIXES) return@filter true
                // Drop pure numeric tokens AND mixed letter+digit OCR noise ("U8e", "0nly", "41", "2003")
                if (tok.any { it.isDigit() }) return@filter false
                if (isLikelyFormOrOcrgNoiseToken(tok)) return@filter false
                // Allow valid alphabetic words (including 1-letter middle initials like "A" or "C")
                val letterCount = tok.count { it.isLetter() }
                letterCount >= 2 || (tok.length == 1 && tok[0].isLetter())
            }
    }

    private fun extractSex(lines: List<String>): String {
        for (i in lines.indices) {
            val line = lines[i]
            val upper = line.uppercase(Locale.ROOT)
            if (upper.contains("SEX") || upper.startsWith("2.") || upper.startsWith("2 ")) {
                val rawWindow = listOfNotNull(line, lines.getOrNull(i + 1), lines.getOrNull(i + 2))
                    .joinToString(" ")
                    .uppercase(Locale.ROOT)

                // Real PSA SECPA checkbox patterns: "X 2 FEMALE", "X2 FEMALE", "X 1 MALE", "[X] 2 FEMALE"
                val xFemale = Regex("(?:\\[X\\]|✓|✔|(?:^|[\\s_\\[(])X)[\\s._-]*2?[\\s._-]*FEMALE\\b").containsMatchIn(rawWindow)
                val xMale = Regex("(?:\\[X\\]|✓|✔|(?:^|[\\s_\\[(])X)[\\s._-]*1?[\\s._-]*MALE\\b").containsMatchIn(rawWindow)
                if (xFemale && !xMale) return "Female"
                if (xMale && !xFemale) return "Male"

                // Modern 2007/2016 PSA Form 102: "2. SEX (Male/Female)" with standalone "MALE" or "FEMALE" on line i+1 or inline!
                // Strip parenthetical prompt "(Male/Female)" / "(M/F)" so both words don't cancel each other out.
                val cleanedWindow = rawWindow
                    .replace(Regex("\\(\\s*MALE\\s*/\\s*FEMALE\\s*\\)"), " ")
                    .replace(Regex("\\(\\s*FEMALE\\s*/\\s*MALE\\s*\\)"), " ")
                    .replace(Regex("\\bMALE\\s*/\\s*FEMALE\\b"), " ")

                val hasFemale = Regex("\\bFEMALE\\b").containsMatchIn(cleanedWindow)
                val hasMale = Regex("\\bMALE\\b").containsMatchIn(cleanedWindow)
                if (hasFemale && !hasMale) return "Female"
                if (hasMale && !hasFemale) return "Male"
            }
        }
        return ""
    }

    private fun extractBirthDateIso(lines: List<String>): String {
        // Priority 1: Next 1..4 lines under "3. DATE OF BIRTH" (handles "(day) (month) (year)" sub-header & slight camera tilt!)
        for (i in lines.indices) {
            val upper = lines[i].uppercase(Locale.ROOT)
            if (upper.contains("DATE OF BIRTH") || upper.contains("3. BIRTH") || upper.contains("3. DATE")) {
                val window = listOfNotNull(
                    lines[i],
                    lines.getOrNull(i + 1),
                    lines.getOrNull(i + 2),
                    lines.getOrNull(i + 3)
                ).joinToString(" ")
                val iso = normalizeBirthDateToIso(window)
                if (iso.isNotEmpty()) return iso
            }
        }
        // Priority 2: First valid birth date in top half of certificate (skipping bottom attestation dates!)
        val topHalf = lines.take((lines.size / 2).coerceIn(8, 22))
        for (line in topHalf) {
            val upper = line.uppercase(Locale.ROOT)
            if (upper.contains("MARRIAGE") || upper.contains("RECEIVED") || upper.contains("REGISTERED") || upper.contains("REVISED")) continue
            val iso = normalizeBirthDateToIso(line)
            if (iso.isNotEmpty()) return iso
        }
        return ""
    }

    private fun extractBirthPlace(lines: List<String>): String {
        for (i in lines.indices) {
            val line = lines[i]
            val upper = line.uppercase(Locale.ROOT)
            val m = Regex("(?:4\\.?\\s*)?PLACE\\s*OF\\s*BIRTH\\s*[:\\-]?\\s*(.*)$", RegexOption.IGNORE_CASE).find(line)
            if (m != null) {
                val inline = cleanExtractedPlace(m.groupValues[1])
                if (inline.isNotEmpty() && !isFormLabelOnly(inline)) return titleCasePlace(inline)
                // Real PSA SECPA puts "(Name of Hospital...) (City/Municipality) (Province)" on line i+1 and actual place on i+2!
                for (offset in 1..3) {
                    val next = lines.getOrNull(i + offset) ?: break
                    val nextUpper = next.uppercase(Locale.ROOT)
                    if (nextUpper.contains("5A.") || nextUpper.contains("TYPE OF BIRTH")) break
                    if (nextUpper.contains("HOSPITAL") && nextUpper.contains("MUNICIPALITY")) continue
                    if (nextUpper.contains("HOUSE NO.") && nextUpper.contains("BARANGAY")) continue
                    val cleaned = cleanExtractedPlace(stripRightMarginCodes(next))
                    if (cleaned.isNotEmpty() && !isFormLabelOnly(cleaned)) {
                        return titleCasePlace(cleaned)
                    }
                }
            }
        }
        return ""
    }

    private fun extractBirthOrderDetails(lines: List<String>): Triple<String, Int?, Int?> {
        var birthType = "Single"
        var multiOrder: Int? = null
        var birthOrder: Int? = null

        for (i in lines.indices) {
            val upper = lines[i].uppercase(Locale.ROOT)
            if (upper.contains("TYPE OF BIRTH") || upper.contains("5A")) {
                val window = listOfNotNull(lines[i], lines.getOrNull(i + 1), lines.getOrNull(i + 2))
                    .joinToString(" ")
                    .uppercase(Locale.ROOT)
                // On real PSA Form 102, "Single", "Twin", and "Triplets" ALL appear as printed options!
                // Check which option has the X / checkmark next to it!
                val xSingle = Regex("(?:\\[X\\]|✓|✔|\\bX\\b)[\\s._-]*1?[\\s._-]*SINGLE\\b").containsMatchIn(window)
                val xTwin = Regex("(?:\\[X\\]|✓|✔|\\bX\\b)[\\s._-]*2?[\\s._-]*TWIN\\b").containsMatchIn(window)
                val xTriplet = Regex("(?:\\[X\\]|✓|✔|\\bX\\b)[\\s._-]*3?[\\s._-]*TRIPLET").containsMatchIn(window)

                birthType = when {
                    xTriplet -> "Triplet"
                    xTwin -> "Twin"
                    xSingle -> "Single"
                    // Clean inline format ("5a. TYPE OF BIRTH: TWIN") where only one word appears
                    window.contains("TRIPLET") && !window.contains("SINGLE") -> "Triplet"
                    window.contains("TWIN") && !window.contains("SINGLE") -> "Twin"
                    else -> "Single"
                }
            }
            if ((upper.contains("MULTIPLE BIRTH") || upper.contains("5B")) && !birthType.equals("Single", ignoreCase = true)) {
                val window = listOfNotNull(lines[i], lines.getOrNull(i + 1)).joinToString(" ").uppercase(Locale.ROOT)
                multiOrder = parseOrdinalFromText(window)
            }
            if (upper.contains("BIRTH ORDER") || upper.contains("5C")) {
                val window = listOfNotNull(lines[i], lines.getOrNull(i + 1), lines.getOrNull(i + 2))
                    .joinToString(" ")
                    .uppercase(Locale.ROOT)
                // Ignore the parenthetical hint "(First, second, third, etc.)" by matching explicit 1ST/2ND/3RD or standalone ordinal before hint
                val cleanedWin = window.replace(Regex("\\([^)]*\\)"), " ")
                birthOrder = parseOrdinalFromText(cleanedWin)
            }
        }
        if (birthType.equals("Single", ignoreCase = true)) {
            multiOrder = null
        }
        return Triple(birthType, multiOrder, birthOrder)
    }

    private fun extractParentName(lines: List<String>, isMother: Boolean): String {
        // Pattern A: Explicit single-line "6/7. MOTHER: ..." or "13/16. FATHER: ..."
        val inlinePattern = if (isMother) {
            Regex("(?:6/?7\\.?\\s*|7\\.?\\s*)?(?:MOTHER(?:'S)?(?:\\s+MAIDEN)?\\s*NAME|MOTHER|MAIDEN\\s*NAME)\\s*[:\\-]\\s*(.+)$", RegexOption.IGNORE_CASE)
        } else {
            Regex("(?:13/?14\\.?\\s*|13/?16\\.?\\s*|14\\.?\\s*)?(?:FATHER(?:'S)?\\s*NAME|FATHER)\\s*[:\\-]\\s*(.+)$", RegexOption.IGNORE_CASE)
        }
        for (i in lines.indices) {
            val m = inlinePattern.find(lines[i])
            if (m != null) {
                val raw = m.groupValues[1]
                if (looksRedacted(raw)) return ""
                val cand = cleanExtractedNameValue(raw)
                if (cand.isNotBlank() && !isFormLabelOnly(cand)) return titleCaseName(cand)
            }
        }

        // Pattern B: Real PSA SECPA Boxed Row:
        //  - 1993 Edition: "6. MAIDEN NAME" (Mother) / "13. NAME" (Father)
        //  - 2007+ Edition: "7. MAIDEN NAME" (Mother) / "14. NAME" (Father)
        for (i in lines.indices) {
            val upper = lines[i].uppercase(Locale.ROOT)
            val isTargetHeader = if (isMother) {
                (Regex("(?:^|\\s)(?:6|7)\\.?\\s*MAIDEN\\b").containsMatchIn(upper)) || upper.startsWith("MAIDEN NAME")
            } else {
                Regex("(?:^|\\s)(?:13|14)\\.?\\s*NAME\\b").containsMatchIn(upper)
            }
            if (isTargetHeader) {
                val collected = mutableListOf<String>()
                for (offset in 1..6) {
                    val next = lines.getOrNull(i + offset) ?: break
                    val nextUpper = next.uppercase(Locale.ROOT)
                    if (isParentBoxBoundary(nextUpper)) break
                    if (looksRedacted(next)) return ""
                    if (isSubLabelLineOnly(nextUpper)) continue
                    val stripped = stripRightMarginCodes(next)
                    if (stripped.any { it.isDigit() }) continue
                    val cleaned = cleanExtractedNameValue(stripped)
                    if (cleaned.isNotBlank() && !isFormLabelOnly(cleaned)) {
                        collected.addAll(extractCleanNameWords(cleaned))
                        if (collected.size >= 6) break
                    }
                }
                while (collected.size >= 3 && collected.first().length == 1) {
                    collected.removeAt(0)
                }
                if (collected.size >= 2) {
                    return titleCaseName(collected.take(6).joinToString(" "))
                }
            }
        }
        return ""
    }

    private fun isParentBoxBoundary(upperLine: String): Boolean {
        val boundaryHints = listOf(
            "CITIZ", "CTZEN", "ZENSH", "RELIG", "RELIC", "RELC",
            "OCCUP", "RESID", "FILIPINO", "CATHOLIC", "ROMAN",
            "ALIVE", "STILL LIVING", "AGE AT", "DATE AND PLACE OF MARRIAGE"
        )
        return isParentHeaderLine(upperLine) ||
            boundaryHints.any { upperLine.contains(it) } ||
            Regex("^\\s*(?:7|8|9|10|11|12|13|14|15|16|17|18)[A-Z]?\\s*[.)]").containsMatchIn(upperLine)
    }

    private fun looksRedacted(raw: String): Boolean {
        val tokens = raw.uppercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .map { it.replace(Regex("[^A-Z0-9*]"), "") }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false

        // Reject redaction masks like "XXXXX", "IIII", "LLLL", "****", while NEVER mistaking
        // legitimate Roman numeral name suffix "III" (e.g., "JOSE RIZAL III") for a redaction bar!
        val repeatedMaskRegex = Regex("^([A-Z0-9*])\\1{2,}$")
        val redactedTokenCount = tokens.count { tok ->
            if (tok == "III") return@count false
            repeatedMaskRegex.matches(tok) || Regex("(?:X{3,}|I{4,}|\\*{3,})").containsMatchIn(tok)
        }
        return redactedTokenCount > 0 && redactedTokenCount * 2 >= tokens.size
    }

    private fun stripRightMarginCodes(line: String): String {
        // Real PSA Form 102 has numeric OCRG coding boxes on the right margin ("41", "45", "48 50", "62 64")
        return line.replace(Regex("\\s+\\d{2}(?:\\s+\\d{2})*\\s*$"), "").trim()
    }

    private fun compareNameField(
        fieldKey: String,
        fieldLabel: String,
        treeValue: String,
        certValue: String
    ): FieldComparison {
        val normTree = normalizeNameToken(treeValue)
        val normCert = normalizeNameToken(certValue)
        if (normTree == normCert) {
            return FieldComparison(fieldKey, fieldLabel, treeValue, certValue, FieldDiffSeverity.EXACT, 0)
        }
        val expandedTree = expandFilipinoPrefix(normTree)
        val expandedCert = expandFilipinoPrefix(normCert)
        if (expandedTree == expandedCert) {
            return FieldComparison(fieldKey, fieldLabel, treeValue, certValue, FieldDiffSeverity.EXACT, 0)
        }

        val dist = damerauLevenshtein(expandedTree, expandedCert)
        val maxLen = max(expandedTree.length, expandedCert.length).coerceAtLeast(1)
        val similarity = 1.0 - (dist.toDouble() / maxLen.toDouble())
        val maxAllowedDist = if (maxLen >= 6) 2 else 1
        val isMinorTypo = dist in 1..maxAllowedDist && similarity >= 0.72

        return FieldComparison(
            fieldKey = fieldKey,
            fieldLabel = fieldLabel,
            treeValue = treeValue,
            certValue = certValue,
            severity = if (isMinorTypo) FieldDiffSeverity.MINOR_TYPO else FieldDiffSeverity.HARD_MISMATCH,
            editDistance = dist
        )
    }

    private fun compareBirthDates(treeIso: String, certIso: String): FieldDiffSeverity {
        return if (treeIso == certIso) FieldDiffSeverity.EXACT else FieldDiffSeverity.HARD_MISMATCH
    }

    /**
     * Distinguishes faint/grainy vintage microfilm OCR smears (e.g., "Ackilry Gabrist Doromal"
     * for "Ackerley Gabriel Doromal") from a genuinely different person or sibling.
     *
     * Security invariants (never loosened):
     * 1. Any hard mismatch on Sex or Birth Date ALWAYS remains HARD_MISMATCH.
     * 2. Last Name must genuinely align (edit distance <= 1) with a token on the certificate.
     * 3. At least one core First Name token (length >= 4) must be >= 62% similar AND overall
     *    First Name token similarity must be >= 60% so a sibling sharing the same surname
     *    (e.g., "Juan Carlos Doromal") STILL triggers HARD_MISMATCH.
     */
    private fun isMicrofilmNearMatch(
        treeFirstName: String,
        treeLastName: String,
        parsed: ParsedBirthCertificate,
        hardMismatches: List<FieldComparison>
    ): Boolean {
        if (hardMismatches.any { it.fieldKey == "sex" || it.fieldKey == "birthDate" }) return false
        val certTokens = normalizeNameToken(parsed.childFullName)
            .split(" ")
            .map { expandFilipinoPrefix(it) }
            .filter { it.length >= 2 }
        if (certTokens.size < 2) return false

        val lastTokens = normalizeNameToken(treeLastName)
            .split(" ")
            .map { expandFilipinoPrefix(it) }
            .filter { it.length >= 2 }
        val firstTokens = normalizeNameToken(treeFirstName)
            .split(" ")
            .map { expandFilipinoPrefix(it) }
            .filter { it.length >= 2 }
        if (lastTokens.isEmpty() || firstTokens.isEmpty()) return false

        // 1. Every significant Last Name token must match a certificate token cleanly (dist <= 1)
        val lastAligned = lastTokens.all { lt ->
            certTokens.any { ct ->
                val d = damerauLevenshtein(lt, ct)
                d <= 1 && (1.0 - d.toDouble() / max(lt.length, ct.length).coerceAtLeast(1)) >= 0.75
            }
        }
        if (!lastAligned) return false

        // 2. First Name tokens must show genuine microfilm near-alignment (blocks siblings!)
        val bestSims = firstTokens.map { ft ->
            certTokens.maxOf { ct ->
                val d = damerauLevenshtein(ft, ct)
                1.0 - (d.toDouble() / max(ft.length, ct.length).coerceAtLeast(1).toDouble())
            }
        }
        val avgSim = bestSims.average()
        val hasCoreFirstMatch = firstTokens.indices.any { idx ->
            firstTokens[idx].length >= 4 && bestSims[idx] >= 0.62
        } || (firstTokens.all { it.length < 4 } && avgSim >= 0.70)

        return hasCoreFirstMatch && avgSim >= 0.60
    }

    private fun findBestParentMatch(
        parentFullName: String,
        expectedGender: String,
        allPersons: List<Person>
    ): Person? {
        val clean = parentFullName.trim()
        if (clean.isEmpty()) return null
        val tokens = normalizeNameToken(clean).split(" ").filter { it.length >= 2 }
        if (tokens.isEmpty()) return null

        val firstToken = tokens.first()
        val lastToken = tokens.last()

        return allPersons
            .filter { p ->
                expectedGender.isEmpty() || p.gender.isBlank() || p.gender.equals(expectedGender, ignoreCase = true)
            }
            .mapNotNull { p ->
                val pFirst = normalizeNameToken(p.firstName)
                val pLast = normalizeNameToken(p.lastName)
                val pMaiden = normalizeNameToken(p.maidenName)
                if (pFirst.isEmpty()) return@mapNotNull null

                val firstDist = damerauLevenshtein(firstToken, pFirst)
                val lastDist = min(
                    damerauLevenshtein(lastToken, pLast),
                    if (pMaiden.isNotEmpty()) damerauLevenshtein(lastToken, pMaiden) else 99
                )

                val firstMatches = firstDist <= 1 || pFirst.startsWith(firstToken) || firstToken.startsWith(pFirst)
                val lastMatches = tokens.size == 1 || lastDist <= 2
                if (firstMatches && lastMatches) {
                    val score = (if (firstDist == 0) 50 else 35) + (if (lastDist == 0) 50 else if (lastDist <= 2) 30 else 0)
                    p to score
                } else {
                    null
                }
            }
            .maxByOrNull { it.second }
            ?.first
    }

    private fun splitFullName(raw: String): NameExtractionResult {
        val parts = raw.trim().split(Regex("\\s+")).filter { it.isNotBlank() && !looksRedacted(it) }.toMutableList()
        if (parts.isEmpty()) return NameExtractionResult()

        var suffix = ""
        if (parts.size >= 2 && KNOWN_SUFFIXES.contains(parts.last().uppercase(Locale.ROOT))) {
            suffix = parts.removeAt(parts.lastIndex)
        }

        if (parts.size == 1) {
            return NameExtractionResult(first = titleCaseName(parts[0]), suffix = suffix)
        }

        // Preserve compound Philippine/Spanish surnames ("DE LA CRUZ", "DE LOS SANTOS", "DEL ROSARIO", "DELA CRUZ", "SAN JOSE", "DE GUZMAN")
        val compoundSurnameParts = mutableListOf(parts.removeAt(parts.lastIndex))
        val singleParticles = setOf("DE", "DEL", "DELA", "SAN", "SANTA", "STA", "STA.", "STO", "STO.", "LA", "LAS", "LOS")
        while (parts.size >= 2) {
            val prevUpper = parts.last().uppercase(Locale.ROOT)
            if (prevUpper in singleParticles) {
                compoundSurnameParts.add(0, parts.removeAt(parts.lastIndex))
                // Stop after grabbing a leading root particle (keep "DE LA" together, stop before middle name)
                if (prevUpper in setOf("DE", "DEL", "DELA", "SAN", "SANTA", "STA", "STA.", "STO", "STO.")) break
            } else {
                break
            }
        }
        val last = titleCaseName(compoundSurnameParts.joinToString(" "))

        return when (parts.size) {
            0 -> NameExtractionResult(first = last, suffix = suffix)
            1 -> NameExtractionResult(first = titleCaseName(parts[0]), last = last, suffix = suffix)
            else -> {
                // Also preserve compound Filipino middle names (e.g., "MARIA DEL ROSARIO SANTOS" -> first="Maria", middle="Del Rosario", last="Santos")
                val compoundMiddleParts = mutableListOf(parts.removeAt(parts.lastIndex))
                while (parts.size >= 2) {
                    val prevUpper = parts.last().uppercase(Locale.ROOT)
                    if (prevUpper in singleParticles) {
                        compoundMiddleParts.add(0, parts.removeAt(parts.lastIndex))
                        if (prevUpper in setOf("DE", "DEL", "DELA", "SAN", "SANTA", "STA", "STA.", "STO", "STO.")) break
                    } else {
                        break
                    }
                }
                val middle = titleCaseName(compoundMiddleParts.joinToString(" "))
                val first = titleCaseName(parts.joinToString(" "))
                NameExtractionResult(first = first, middle = middle, last = last, suffix = suffix)
            }
        }
    }

    private fun parseOrdinalFromText(upperText: String): Int? {
        Regex("\\b(1ST|FIRST)\\b").find(upperText)?.let { return 1 }
        Regex("\\b(2ND|SECOND)\\b").find(upperText)?.let { return 2 }
        Regex("\\b(3RD|THIRD)\\b").find(upperText)?.let { return 3 }
        Regex("\\b(4TH|FOURTH)\\b").find(upperText)?.let { return 4 }
        Regex("\\b(5TH|FIFTH)\\b").find(upperText)?.let { return 5 }
        Regex("\\b(6TH|SIXTH)\\b").find(upperText)?.let { return 6 }
        Regex("\\b(7TH|SEVENTH)\\b").find(upperText)?.let { return 7 }
        Regex("\\b(8TH|EIGHTH)\\b").find(upperText)?.let { return 8 }
        return null
    }

    private fun normalizeSex(raw: String): String {
        val u = raw.trim().uppercase(Locale.ROOT)
        return when {
            u == "M" || u == "MALE" -> "Male"
            u == "F" || u == "FEMALE" -> "Female"
            else -> ""
        }
    }

    private fun normalizeNameToken(raw: String): String {
        val nfd = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun expandFilipinoPrefix(normUpper: String): String {
        return when {
            normUpper == "MA" -> "MARIA"
            normUpper.startsWith("MA ") -> "MARIA " + normUpper.removePrefix("MA ")
            else -> normUpper
        }
    }

    private fun cleanExtractedNameValue(raw: String): String {
        return raw
            .replace(Regex("\\((?:First|Middle|Last)\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[|_]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim(' ', ':', '-', ',', '.')
    }

    private fun cleanExtractedPlace(raw: String): String {
        return raw
            .replace(Regex("\\((?:City|Municipality|Province|Hospital|Name of)[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim(' ', ':', '-', '.')
            .take(64)
    }

    private fun isFormLabelOnly(text: String): Boolean {
        val u = text.uppercase(Locale.ROOT)
        val letterCount = u.count { it in 'A'..'Z' }
        val digitCount = u.count { it in '0'..'9' }
        return u.length < 2 ||
            letterCount < 2 ||
            (digitCount > 0 && digitCount >= letterCount) ||
            (u.contains("FIRST") && u.contains("LAST")) ||
            (u.contains("CITY") && u.contains("PROVINCE")) ||
            u.contains("TO BE FILLED UP") ||
            u.contains("FOR OCRG USE ONLY") ||
            u.contains("POPULATION REFERENCE") ||
            u.contains("CITIZ") || u.contains("CTZEN") || u.contains("ZENSH") ||
            u.contains("RELIG") || u.contains("RELIC") || u.contains("RELC") ||
            u.contains("OCCUPATION") || u.contains("RESIDENCE") ||
            u.contains("FILIPINO") || u.contains("CATHOLIC") ||
            u == "NAME" || u == "SEX" || u == "DATE OF BIRTH" || u == "PLACE OF BIRTH" ||
            u.startsWith("MUNICIPAL FORM") || u.startsWith("CERTIFICATE OF") ||
            u.startsWith("HOUSE NO")
    }

    private fun titleCaseName(raw: String): String {
        return raw.trim().split(Regex("\\s+")).joinToString(" ") { word ->
            if (word.isEmpty()) ""
            else word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }

    private fun titleCasePlace(raw: String): String {
        return raw.trim().split(Regex("\\s+")).joinToString(" ") { word ->
            when (word.uppercase(Locale.ROOT)) {
                "UK", "USA", "NCR", "PH" -> word.uppercase(Locale.ROOT)
                "BRGY.", "BRGY" -> "Brgy."
                else -> word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
        }
    }

    private fun isValidYmd(year: Int, month: Int, day: Int): Boolean {
        return year in 1850..2100 && month in 1..12 && day in 1..31
    }

    private fun formatYmd(year: Int, month: Int, day: Int): String {
        return String.format(Locale.ROOT, "%04d-%02d-%02d", year, month, day)
    }
}
