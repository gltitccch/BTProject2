package com.example.btproject2.utils

import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.models.Person

/**
 * Produces UTF-8 BOM Excel-compatible 36-column genealogical CSV directories with complete
 * KinTrace fields (remarriage history, biological/adoptive link types, biographies, voice capsules,
 * documents, RA 10173 privacy flags) and CSV formula-injection neutralization.
 */
object CsvExporter {

    private val HEADERS = listOf(
        "Record No",
        "Generation",
        "Person ID",
        "First Name",
        "Middle Name",
        "Last Name",
        "Suffix",
        "Maiden Name",
        "Full Name",
        "Gender",
        "Vital Status",
        "Birth Date",
        "Birth Place",
        "Death Date",
        "Death Place",
        "Civil Status",
        "Marriage Date",
        "Active Spouse ID",
        "Active Spouse Name",
        "Former Spouses",
        "Marriage History",
        "Father ID",
        "Father Name",
        "Father Link Type",
        "Mother ID",
        "Mother Name",
        "Mother Link Type",
        "Adoptive Father ID",
        "Adoptive Father Name",
        "Adoptive Mother ID",
        "Adoptive Mother Name",
        "Children Count",
        "Children Names",
        "Documents Count",
        "Voice Capsules Count",
        "Verified Bio Not Married",
        "Biography",
        "Privacy Status",
        "Tree ID"
    )

    fun buildCsv(
        persons: List<Person>,
        treeId: String,
        includeBiography: Boolean = true,
        policy: ExportPrivacySanitizer.ExportPrivacyPolicy = ExportPrivacySanitizer.ExportPrivacyPolicy(
            protectLiving = false,
            hideBirthDates = false,
            hideNotes = false,
            hideDeceasedStatus = false,
            hideLivingProfiles = false,
            lockedByOwner = false
        )
    ): String {
        val safePersons = ExportPrivacySanitizer.sanitizePersons(persons, policy)
        val personMap = safePersons.associateBy { it.id }
        val genMap = GenerationHierarchyEngine.computeGenerations1Based(safePersons)
        val sorted = safePersons.sortedWith(
            compareBy<Person> { GenerationHierarchyEngine.getGeneration(genMap, it.id) ?: 1 }
                .thenBy { it.lastName }
                .thenBy { it.firstName }
        )

        val sb = StringBuilder()
        // Prepend UTF-8 BOM for automatic Microsoft Excel UTF-8 detection
        sb.append("\uFEFF")
        sb.appendLine(HEADERS.joinToString(",") { escapeCsv(it) })

        sorted.forEachIndexed { index, p ->
            val genNum = GenerationHierarchyEngine.getGeneration(genMap, p.id) ?: 1
            val father = personMap[p.fatherId]
            val mother = personMap[p.motherId]
            val adoptFather = personMap[p.effectiveAdoptiveFatherId()]
            val adoptMother = personMap[p.effectiveAdoptiveMotherId()]
            val activeSpouse = p.spouseId?.let { personMap[it] }
            val formerSpouseNames = p.formerSpouseIds.mapNotNull { personMap[it]?.standardDisplayName }
                .joinToString("; ")
            val marriageHistory = p.allSpouseIds().mapNotNull { sid ->
                val sp = personMap[sid] ?: return@mapNotNull null
                val rec = p.marriageRecordFor(sid) ?: sp.marriageRecordFor(p.id)
                val status = rec?.status?.takeIf { it.isNotBlank() } ?: if (sid == p.spouseId) "Active" else "Prior"
                val span = listOfNotNull(
                    rec?.startDate?.takeIf { it.isNotBlank() } ?: p.marriageDate.takeIf { sid == p.spouseId && it.isNotBlank() },
                    rec?.endDate?.takeIf { it.isNotBlank() }
                ).joinToString(" - ")
                if (span.isNotEmpty()) "${sp.standardDisplayName} ($span · $status)" else "${sp.standardDisplayName} ($status)"
            }.joinToString("; ")

            val children = safePersons.filter { it.hasAnyParent(p.id) }
            val childrenNames = children.joinToString("; ") { c ->
                if (c.hasAdoptiveParent(p.id) && !c.hasBiologicalParent(p.id)) {
                    "${c.standardDisplayName} (Adopted)"
                } else {
                    c.standardDisplayName
                }
            }

            val vitalText = when {
                policy.hideDeceasedStatus -> "Protected"
                p.isLiving && policy.hideLivingProfiles -> "Protected"
                p.isLiving -> "Living"
                else -> "Deceased"
            }
            val birthDateCell = if ((p.isLiving && (policy.protectLiving || policy.hideBirthDates)) || policy.hideAllBirthDates) {
                "Protected"
            } else {
                p.birthDate
            }
            val privacyFlag = when {
                p.isLiving && (policy.protectLiving || p.isPrivate) -> "Protected (RA 10173)"
                p.isPrivate -> "Private"
                else -> "Standard"
            }
            val bioCell = if (includeBiography && !policy.hideNotes && (!p.isLiving || !policy.protectLiving)) {
                p.biography
            } else {
                ""
            }

            val row = listOf(
                (index + 1).toString(),
                "Gen $genNum",
                p.id,
                p.firstName,
                p.middleName,
                p.lastName,
                PhilippineNameRules.normalizeSuffix(p.suffix),
                p.maidenName,
                p.standardDisplayName,
                p.gender,
                vitalText,
                birthDateCell,
                p.birthPlace,
                if (policy.hideDeceasedStatus) "" else p.deathDate,
                if (policy.hideDeceasedStatus) "" else p.deathPlace,
                p.maritalStatus,
                p.marriageDate,
                p.spouseId ?: "",
                activeSpouse?.standardDisplayName ?: "",
                formerSpouseNames,
                marriageHistory,
                p.fatherId ?: "",
                father?.standardDisplayName ?: "",
                if (p.fatherId != null) p.fatherRelationshipType else "",
                p.motherId ?: "",
                mother?.standardDisplayName ?: "",
                if (p.motherId != null) p.motherRelationshipType else "",
                p.effectiveAdoptiveFatherId() ?: "",
                adoptFather?.standardDisplayName ?: "",
                p.effectiveAdoptiveMotherId() ?: "",
                adoptMother?.standardDisplayName ?: "",
                children.size.toString(),
                childrenNames,
                p.documents.size.toString(),
                p.voiceCapsules.size.toString(),
                if (com.example.btproject2.engine.FamilyLinkValidator.isActivelyProhibitedBirth(p, personMap)) "Yes" else "No",
                bioCell,
                privacyFlag,
                treeId
            ).map { escapeCsv(it) }

            sb.appendLine(row.joinToString(","))
        }

        return sb.toString()
    }

    /**
     * Escapes quotes/newlines per RFC 4180 and neutralizes spreadsheet formula injection (`=`, `+`, `-`, `@`).
     */
    fun escapeCsv(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        val firstChar = value.firstOrNull()
        val safe = if (firstChar == '=' || firstChar == '+' || firstChar == '-' || firstChar == '@' || firstChar == '\t' || firstChar == '\r') {
            "'$value"
        } else {
            value
        }
        val needsQuotes = safe.contains(',') || safe.contains('"') || safe.contains('\n') || safe.contains('\r')
        val escaped = safe.replace("\"", "\"\"")
        return if (needsQuotes) "\"$escaped\"" else escaped
    }
}
