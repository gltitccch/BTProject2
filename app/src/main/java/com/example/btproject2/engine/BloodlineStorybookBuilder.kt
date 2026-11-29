package com.example.btproject2.engine

import com.example.btproject2.models.Person
import java.util.Locale

enum class StorybookChapterKind {
    OVERVIEW,
    DIRECT_50,
    CLOSE_25_12,
    EXTENDED_5_PLUS,
    MARRIAGE
}

data class StorybookMemberItem(
    val person: Person,
    val entry: BloodlineStateEngine.ScannedRelativeEntry,
    val initials: String,
    val displayName: String,
    val shortRoleLine: String,
    val bloodPercentText: String,
    val stepTokens: List<String>,
    val formulaExplanation: String
)

data class StorybookDiagramSpec(
    val kind: StorybookChapterKind,
    val focal: Person,
    val headerBadgeText: String,
    val focusGenNumber: Int,
    val totalGenerations: Int,
    val father: Person? = null,
    val mother: Person? = null,
    val spouse: Person? = null,
    val siblings: List<Person> = emptyList(),
    val children: List<Person> = emptyList(),
    val overviewExtras: List<StorybookMemberItem> = emptyList(),
    val gpMale: Person? = null,
    val gpFemale: Person? = null,
    val connectingParent: Person? = null,
    val auntOrUncle: Person? = null,
    val firstCousin: Person? = null,
    val closeSampleItem: StorybookMemberItem? = null,
    val extendedExamples: List<StorybookMemberItem> = emptyList(),
    val marriageSpouse: Person? = null,
    val inLawRepresentative: Person? = null,
    val marriageTotalCount: Int = 0
)

data class StorybookChapter(
    val kind: StorybookChapterKind,
    val tabLabel: String,
    val eyebrow: String,
    val title: String,
    val plateMetaBold: String,
    val plateMetaTail: String,
    val plateHint: String,
    val bodyText: String,
    val boldHighlights: List<String>,
    val noteLeadBold: String,
    val noteText: String,
    val coverStats: List<Triple<String, String, Boolean>>?,
    val diagramSpec: StorybookDiagramSpec,
    val members: List<StorybookMemberItem>,
    val nextButtonLabel: String,
    val isFinal: Boolean
)

data class BloodlineStorybookModel(
    val focalPerson: Person,
    val totalTreeMembers: Int,
    val totalBloodCount: Int,
    val totalNonBloodCount: Int,
    val totalGenerations: Int,
    val chapters: List<StorybookChapter>
) {
    fun findMemberById(personId: String): StorybookMemberItem? {
        return chapters.asSequence()
            .flatMap { it.members.asSequence() }
            .firstOrNull { it.person.id == personId }
    }
}

/**
 * Transforms [BloodlineStateEngine.WholeBloodlineScan] into an adaptive, paginated
 * Bloodline Storybook matched 1-to-1 to the approved editorial prototype.
 */
object BloodlineStorybookBuilder {

    fun build(
        scan: BloodlineStateEngine.WholeBloodlineScan,
        personMap: Map<String, Person>
    ): BloodlineStorybookModel {
        val focal = scan.focalPerson
        val allPersonsList = personMap.values.toList()
        val gen1Map = if (allPersonsList.isNotEmpty()) {
            GenerationHierarchyEngine.computeGenerations1Based(allPersonsList)
        } else {
            emptyMap()
        }
        val totalGenerations = (gen1Map.values.maxOrNull() ?: 1).coerceAtLeast(1)
        val focusGen = GenerationHierarchyEngine.getGeneration(gen1Map, focal.id) ?: 1

        val totalTreeMembers = (scan.totalScanned + 1).coerceAtLeast(personMap.size).coerceAtLeast(1)
        val allBlood = scan.allBloodRelatives
        val nonBlood = scan.nonBloodlineMembers

        // Partition biological blood relatives into the 3 storybook blood chapters (zero overlap, zero loss)
        val direct50Entries = mutableListOf<BloodlineStateEngine.ScannedRelativeEntry>()
        val close25Entries = mutableListOf<BloodlineStateEngine.ScannedRelativeEntry>()
        val extendedEntries = mutableListOf<BloodlineStateEngine.ScannedRelativeEntry>()

        for (entry in allBlood) {
            when {
                entry.civilDegree == 1 ||
                    (entry.category != "Lineal" && entry.stepsUp == 1 && entry.stepsDown == 1 && entry.sharedBloodPercentage >= 37.5) ||
                    entry.sharedBloodPercentage >= 37.5 -> direct50Entries.add(entry)
                entry.civilDegree in 2..4 -> close25Entries.add(entry)
                else -> extendedEntries.add(entry)
            }
        }

        val comparatorBlood = compareBy<BloodlineStateEngine.ScannedRelativeEntry> { it.civilDegree }
            .thenByDescending { it.sharedBloodPercentage }
            .thenBy { it.person.firstName }

        val sortedDirect50 = direct50Entries.sortedWith(
            compareBy<BloodlineStateEngine.ScannedRelativeEntry> {
                when {
                    it.stepsUp > 0 && it.stepsDown == 0 -> 0 // Parents first
                    it.stepsUp == 1 && it.stepsDown == 1 -> 1 // Full siblings
                    else -> 2 // Children
                }
            }.thenBy { it.person.birthDate }.thenBy { it.person.firstName }
        )
        val sortedClose25 = close25Entries.sortedWith(comparatorBlood)
        val sortedExtended = extendedEntries.sortedWith(comparatorBlood)
        val sortedNonBlood = nonBlood.sortedWith(
            compareBy<BloodlineStateEngine.ScannedRelativeEntry> {
                when {
                    focal.allSpouseIds().contains(it.person.id) || it.relationshipLabel.contains("Spouse", ignoreCase = true) -> 0
                    it.relationshipLabel.contains("Adoptive", ignoreCase = true) || it.relationshipLabel.contains("Step", ignoreCase = true) -> 1
                    else -> 2
                }
            }.thenBy { it.person.firstName }
        )

        val bioFather = focal.fatherId?.takeIf { it.isNotBlank() && BloodlineStateEngine.isBiologicalEdge(focal.fatherRelationshipType) }
            ?.let { personMap[it] }
        val bioMother = focal.motherId?.takeIf { it.isNotBlank() && BloodlineStateEngine.isBiologicalEdge(focal.motherRelationshipType) }
            ?.let { personMap[it] }
        val primarySpouse = focal.spouseId?.takeIf { it.isNotBlank() }?.let { personMap[it] }
            ?: focal.allSpouseIds().firstOrNull()?.let { personMap[it] }
            ?: sortedNonBlood.firstOrNull { it.relationshipLabel.contains("Spouse", ignoreCase = true) }?.person

        val directSiblings = sortedDirect50
            .filter { it.stepsUp == 1 && it.stepsDown == 1 }
            .map { it.person }
        val directChildren = sortedDirect50
            .filter { it.stepsUp == 0 && it.stepsDown >= 1 }
            .map { it.person }

        val directItems = sortedDirect50.map { toMemberItem(focal, it, personMap, bioFather, bioMother, primarySpouse) }
        val closeItems = sortedClose25.map { toMemberItem(focal, it, personMap, bioFather, bioMother, primarySpouse) }
        val extendedItems = sortedExtended.map { toMemberItem(focal, it, personMap, bioFather, bioMother, primarySpouse) }
        val marriageItems = sortedNonBlood.map { toMemberItem(focal, it, personMap, bioFather, bioMother, primarySpouse) }

        val focalFirst = focal.firstName.ifBlank { focal.standardDisplayName }.ifBlank { "Member" }
        val possessive = if (focalFirst.endsWith("s", ignoreCase = true)) "$focalFirst’" else "$focalFirst’s"
        val bloodCount = allBlood.size
        val nonBloodCount = nonBlood.size

        // Determine active chapters first so chapter numbers ("CHAPTER X · ...") & Next labels stay 100% accurate
        data class DraftChapter(
            val kind: StorybookChapterKind,
            val tabLabel: String,
            val eyebrowTail: String,
            val title: String,
            val plateMetaBold: String,
            val plateMetaTail: String,
            val plateHint: String,
            val bodyText: String,
            val boldHighlights: List<String>,
            val noteLeadBold: String,
            val noteText: String,
            val coverStats: List<Triple<String, String, Boolean>>?,
            val diagramSpec: StorybookDiagramSpec,
            val members: List<StorybookMemberItem>,
            val buttonTopic: String
        )

        val drafts = mutableListOf<DraftChapter>()

        // 1. OVERVIEW (always present)
        val overviewBadge = if (totalGenerations <= 2) {
            "DIRECT BLOOD · $bloodCount"
        } else {
            "$totalGenerations GENERATIONS · $bloodCount BLOOD"
        }
        val overviewBody = when {
            bloodCount == 0 && nonBloodCount == 0 ->
                "$focalFirst is currently the only recorded member in this tree. Add parents, siblings, children, or a spouse to grow their bloodline story."
            bloodCount > 0 && nonBloodCount > 0 && bioFather == null && bioMother == null && primarySpouse != null -> {
                val spFirst = primarySpouse.firstName.ifBlank { primarySpouse.standardDisplayName }
                "$focalFirst joined the family through marriage. Out of $totalTreeMembers family members, she/he shares direct biological blood with $bloodCount relative${if (bloodCount == 1) "" else "s"}, while $nonBloodCount relative${if (nonBloodCount == 1) "" else "s"} connect through spouse $spFirst’s family."
                    .replace("she/he shares", if (focal.gender.equals("Female", ignoreCase = true)) "she shares" else if (focal.gender.equals("Male", ignoreCase = true)) "he shares" else "they share")
            }
            bloodCount > 0 ->
                "Out of $totalTreeMembers people in this family tree, $bloodCount relative${if (bloodCount == 1) "" else "s"} share biological blood with $focalFirst across $totalGenerations generation${if (totalGenerations == 1) "" else "s"}, while $nonBloodCount connect through marriage or other family ties."
            else ->
                "Out of $totalTreeMembers people in this family tree, $nonBloodCount connect with $focalFirst through marriage or non-biological family ties. Adding birth parents or children later will light up shared blood chapters."
        }
        val overviewHighlights = listOfNotNull(
            "$totalTreeMembers people",
            "$totalTreeMembers family members",
            "$bloodCount relative${if (bloodCount == 1) "" else "s"}",
            "$bloodCount relative",
            nonBloodCount.takeIf { it > 0 }?.toString()
        )
        val adaptiveNote = if (close25Entries.isEmpty() && extendedEntries.isEmpty() && bloodCount > 0) {
            "Tailored automatically:" to " Empty chapters are skipped — adding $possessive parents later will unlock ancestor and cousin chapters."
        } else {
            "How to read this book:" to " Turn each chapter to follow how biological blood flows outward — starting closest at 50% and halving at every step."
        }

        val overviewExtras = (directItems.take(4) + marriageItems.take(1)).distinctBy { it.person.id }
        drafts.add(
            DraftChapter(
                kind = StorybookChapterKind.OVERVIEW,
                tabLabel = "Overview",
                eyebrowTail = "OVERVIEW",
                title = "$possessive Bloodline Story",
                plateMetaBold = "$bloodCount blood relative${if (bloodCount == 1) "" else "s"}",
                plateMetaTail = " · $nonBloodCount by marriage/other",
                plateHint = if (overviewExtras.isNotEmpty()) "Tap a medallion" else "$totalGenerations gen span",
                bodyText = overviewBody,
                boldHighlights = overviewHighlights,
                noteLeadBold = adaptiveNote.first,
                noteText = adaptiveNote.second,
                coverStats = listOf(
                    Triple(bloodCount.toString(), "Blood Relatives", true),
                    Triple(nonBloodCount.toString(), "By Marriage / Other", false),
                    Triple("$totalGenerations Gen", if (totalGenerations <= 2) "Recorded Span" else "Family Span", false)
                ),
                diagramSpec = StorybookDiagramSpec(
                    kind = StorybookChapterKind.OVERVIEW,
                    focal = focal,
                    headerBadgeText = overviewBadge,
                    focusGenNumber = focusGen,
                    totalGenerations = totalGenerations,
                    father = bioFather,
                    mother = bioMother,
                    spouse = primarySpouse,
                    siblings = directSiblings,
                    children = directChildren,
                    overviewExtras = overviewExtras
                ),
                members = emptyList(), // Overview keeps the clean editorial cover (mirrors prototype)
                buttonTopic = ""
            )
        )

        // 2. CHAPTER 2 · 50% DIRECT CIRCLE (shown only if non-empty)
        if (directItems.isNotEmpty()) {
            val onlyChildren = bioFather == null && bioMother == null && directSiblings.isEmpty() && directChildren.isNotEmpty()
            val directTitle = if (onlyChildren) {
                val childWord = if (directChildren.size == 1) "Child" else "Children"
                val pron = when {
                    focal.gender.equals("Female", ignoreCase = true) -> "Her"
                    focal.gender.equals("Male", ignoreCase = true) -> "His"
                    else -> focalFirst
                }
                "Direct Line to $pron ${directChildren.size} $childWord"
            } else {
                "Parents, Siblings & Children"
            }
            val directMetaTail = if (onlyChildren) " · 1 step directly down" else " · 1 to 2 steps away"
            val directBody = if (onlyChildren && primarySpouse != null) {
                val spName = primarySpouse.firstName.ifBlank { "spouse" }
                "Each child inherits 50% of their biological blood from $focalFirst and 50% from $spName. Every child sits 1 step directly down in the first degree."
            } else {
                "Every biological parent passes down half (50%) of their blood to each child. Full siblings inherit from the same father and mother, so they share 50% as well."
            }
            val directNote = if (onlyChildren) {
                "Grow the story:" to " Adding $possessive own father or mother to the tree will immediately reveal ancestors, siblings, and cousins here."
            } else {
                "Direct & sibling ties:" to " Parents, children, and full siblings form the innermost circle of shared biological blood."
            }

            drafts.add(
                DraftChapter(
                    kind = StorybookChapterKind.DIRECT_50,
                    tabLabel = "50%",
                    eyebrowTail = if (onlyChildren) "DIRECT LINE (50%)" else "CLOSEST CIRCLE (50%)",
                    title = directTitle,
                    plateMetaBold = "${directItems.size} ${if (onlyChildren) "biological" else "closest"} relative${if (directItems.size == 1) "" else "s"}",
                    plateMetaTail = directMetaTail,
                    plateHint = "Live blood stream",
                    bodyText = directBody,
                    boldHighlights = listOf("50%", "half (50%)", "1 step directly down"),
                    noteLeadBold = directNote.first,
                    noteText = directNote.second,
                    coverStats = null,
                    diagramSpec = StorybookDiagramSpec(
                        kind = StorybookChapterKind.DIRECT_50,
                        focal = focal,
                        headerBadgeText = "${directItems.size} CLOSE (50%)",
                        focusGenNumber = focusGen,
                        totalGenerations = totalGenerations,
                        father = bioFather,
                        mother = bioMother,
                        spouse = primarySpouse,
                        siblings = directSiblings,
                        children = directChildren
                    ),
                    members = directItems,
                    buttonTopic = if (onlyChildren && directChildren.size > 1) "${directChildren.size} Children (50%)" else "50% Direct Circle"
                )
            )
        }

        // 3. CHAPTER 3 · 25%–12.5% CLOSE BRANCH (shown only if non-empty)
        if (closeItems.isNotEmpty()) {
            val closeSpec = extractCloseBranchSpec(
                focal = focal,
                focusGen = focusGen,
                totalGenerations = totalGenerations,
                bioFather = bioFather,
                bioMother = bioMother,
                closeItems = closeItems,
                personMap = personMap
            )
            val gpPairLabel = listOfNotNull(
                closeSpec.gpMale?.firstName,
                closeSpec.gpFemale?.firstName
            ).joinToString(" & ").ifBlank { "shared grandparents" }

            val exampleClause = buildString {
                closeSpec.auntOrUncle?.let { au ->
                    append(" — ${au.firstName} shares 25%")
                    closeSpec.firstCousin?.let { fc ->
                        append(", and ${fc.firstName} (1st Cousin) shares 12.5%")
                    }
                }
            }

            val closeBody = if (closeSpec.auntOrUncle != null || closeSpec.firstCousin != null) {
                "Climbing up to $gpPairLabel connects $focalFirst to their wider family. Each step away cuts shared blood in half$exampleClause."
            } else {
                "Stepping outward through grandparents, grandchildren, or half-siblings cuts shared biological blood cleanly in half with every step (from 50% to 25% and 12.5%)."
            }

            drafts.add(
                DraftChapter(
                    kind = StorybookChapterKind.CLOSE_25_12,
                    tabLabel = "25%–12.5%",
                    eyebrowTail = "GRANDPARENTS’ BRANCH",
                    title = "How Blood Cuts in Half",
                    plateMetaBold = "${closeItems.size} close relative${if (closeItems.size == 1) "" else "s"}",
                    plateMetaTail = " · 2 to 4 steps away",
                    plateHint = "Shared root flow",
                    bodyText = closeBody,
                    boldHighlights = listOfNotNull(
                        gpPairLabel,
                        closeSpec.auntOrUncle?.let { "${it.firstName} shares 25%" },
                        closeSpec.firstCousin?.let { "${it.firstName} (1st Cousin) shares 12.5%" },
                        "25%",
                        "12.5%"
                    ),
                    noteLeadBold = "Philippine 4th-Degree Rule:",
                    noteText = " Up through First Cousins (4 steps / 12.5%), relatives fall inside the close-blood circle where marriage is not allowed.",
                    coverStats = null,
                    diagramSpec = closeSpec,
                    members = closeItems,
                    buttonTopic = "Grandparents & Cousins"
                )
            )
        }

        // 4. CHAPTER 4 · 5°+ EXTENDED BLOODLINE (shown only if non-empty)
        if (extendedItems.isNotEmpty()) {
            // Pick up to 2 extended examples showcasing distinct blood percentages when available (e.g. 6.25% -> 3.13%)
            val exFirst = extendedItems.first()
            val exSecond = extendedItems.firstOrNull { it.bloodPercentText != exFirst.bloodPercentText }
                ?: extendedItems.getOrNull(1)
            val extExamples = listOfNotNull(exFirst, exSecond)

            val firstPct = exFirst.bloodPercentText
            val secondPct = exSecond?.bloodPercentText
            val extBody = if (secondPct != null && secondPct != firstPct) {
                "Watch the stream narrow as it crosses the 4th-degree boundary: shared blood drops below 12.5% to $firstPct and $secondPct, connecting $focalFirst to distant branches of the same ancestors."
            } else {
                "Watch the stream narrow as it crosses the 4th-degree boundary: shared blood drops below 12.5% (such as $firstPct at 5+ steps away), connecting $focalFirst to distant branches of the same ancestors."
            }
            drafts.add(
                DraftChapter(
                    kind = StorybookChapterKind.EXTENDED_5_PLUS,
                    tabLabel = "5°+ Kin",
                    eyebrowTail = "EXTENDED BLOODLINE",
                    title = "Past the 4th-Degree Line",
                    plateMetaBold = "${extendedItems.size} extended relative${if (extendedItems.size == 1) "" else "s"}",
                    plateMetaTail = " · 5+ steps away",
                    plateHint = "Halving cascade",
                    bodyText = extBody,
                    boldHighlights = listOfNotNull(firstPct, secondPct?.takeIf { it != firstPct }, "12.5%"),
                    noteLeadBold = "Side-branch rules beyond 4 steps:",
                    noteText = " Under the Philippine Family Code, extended side-branch cousins at the 5th degree and beyond may marry — except direct ancestors and descendants (always prohibited at any degree) or any adopted, step, or direct in-law tie.",
                    coverStats = null,
                    diagramSpec = StorybookDiagramSpec(
                        kind = StorybookChapterKind.EXTENDED_5_PLUS,
                        focal = focal,
                        headerBadgeText = "${extendedItems.size} EXTENDED (5°+)",
                        focusGenNumber = focusGen,
                        totalGenerations = totalGenerations,
                        extendedExamples = extExamples
                    ),
                    members = extendedItems,
                    buttonTopic = "Extended Bloodline"
                )
            )
        }

        // 5. CHAPTER 5 · MARRIAGE / NON-BLOOD TIES (shown only if non-empty)
        if (marriageItems.isNotEmpty()) {
            // Never fall back to an in-law when focus person has no spouse (prevents child-to-aunt heart)
            val repSpouse = primarySpouse
            val repInLaw = marriageItems.firstOrNull { it.person.id != repSpouse?.id }?.person
            val hasAdoptiveOrStep = marriageItems.any {
                val lbl = it.entry.relationshipLabel
                lbl.contains("Adoptive", ignoreCase = true) || lbl.contains("Step", ignoreCase = true)
            }
            val marriageBody = when {
                bioFather == null && bioMother == null && repSpouse != null -> {
                    val spFirst = repSpouse.firstName.ifBlank { repSpouse.standardDisplayName }
                    "$possessive marriage to $spFirst bridges into ${nonBloodCount} family members by marriage. In-laws are linked by marriage bond rather than birth, keeping biological blood at 0%."
                }
                repSpouse == null && hasAdoptiveOrStep ->
                    "In-laws, legal adoptive relatives, and step-family members are part of $possessive family story through marriage or legal family ties, while biological blood remains distinct at 0%."
                repSpouse == null ->
                    "Relatives by marriage connect into $possessive family story through married parents, siblings, or extended branches, while biological blood stays distinct at 0%."
                hasAdoptiveOrStep ->
                    "Spouses, in-laws, legal adoptive parents/children, and step-family join lineages together through marriage or legal family bonds, while biological blood stays distinct at 0%."
                else ->
                    "Spouses and in-laws join two separate lineages together through marriage. They are vital members of $possessive family story, while biological blood stays distinct at 0%."
            }
            val marriageNote = if (bioFather == null && bioMother == null && repSpouse != null) {
                "How both trees connect:" to " Their children inherit biological blood from BOTH sides — linking both family lines together."
            } else {
                "Explore on the full chart:" to " Highlight $possessive $bloodCount biological relative${if (bloodCount == 1) "" else "s"} directly on the Interactive Family Tree below."
            }
            val repInLawShortTitle = if (repInLaw != null && repSpouse != null && bioFather == null && bioMother == null) {
                val spLast = repSpouse.lastName.ifBlank { "In-Law" }
                "$spLast Clan ($nonBloodCount)"
            } else if (hasAdoptiveOrStep) {
                "Family Ties ($nonBloodCount)"
            } else {
                "In-Law Relatives ($nonBloodCount)"
            }
            drafts.add(
                DraftChapter(
                    kind = StorybookChapterKind.MARRIAGE,
                    tabLabel = if (hasAdoptiveOrStep) "Family Ties" else "Marriage",
                    eyebrowTail = "0% SHARED BLOOD",
                    title = when {
                        bioFather == null && bioMother == null && repSpouse != null -> "Joined Through ${repSpouse.firstName}’s Clan"
                        hasAdoptiveOrStep -> "In-Laws, Adopted & Step Family"
                        else -> "Family Joined by Marriage"
                    },
                    plateMetaBold = if (hasAdoptiveOrStep) "$nonBloodCount family by marriage or legal bond" else "$nonBloodCount family by marriage",
                    plateMetaTail = " · 0% shared blood",
                    plateHint = if (repSpouse != null) "Marriage bridge" else if (hasAdoptiveOrStep) "Legal & family ties" else "In-law family",
                    bodyText = marriageBody,
                    boldHighlights = listOfNotNull(repSpouse?.firstName, "0%"),
                    noteLeadBold = marriageNote.first,
                    noteText = marriageNote.second,
                    coverStats = null,
                    diagramSpec = StorybookDiagramSpec(
                        kind = StorybookChapterKind.MARRIAGE,
                        focal = focal,
                        headerBadgeText = repInLawShortTitle,
                        focusGenNumber = focusGen,
                        totalGenerations = totalGenerations,
                        marriageSpouse = repSpouse,
                        inLawRepresentative = repInLaw,
                        marriageTotalCount = nonBloodCount
                    ),
                    members = marriageItems,
                    buttonTopic = if (hasAdoptiveOrStep) "Family Ties" else "Family by Marriage"
                )
            )
        }

        val chapters = drafts.mapIndexed { idx, draft ->
            val isLast = idx == drafts.lastIndex
            val nextDraft = drafts.getOrNull(idx + 1)
            val nextBtn = when {
                isLast -> "Highlight on Interactive Tree ↗"
                idx == drafts.lastIndex - 1 -> "Final Chapter: ${nextDraft?.buttonTopic ?: "Finish"} →"
                else -> "Chapter ${idx + 2}: ${nextDraft?.buttonTopic ?: "Next"} →"
            }
            StorybookChapter(
                kind = draft.kind,
                tabLabel = draft.tabLabel,
                eyebrow = "CHAPTER ${idx + 1} · ${draft.eyebrowTail}",
                title = draft.title,
                plateMetaBold = draft.plateMetaBold,
                plateMetaTail = draft.plateMetaTail,
                plateHint = draft.plateHint,
                bodyText = draft.bodyText,
                boldHighlights = draft.boldHighlights,
                noteLeadBold = draft.noteLeadBold,
                noteText = draft.noteText,
                coverStats = draft.coverStats,
                diagramSpec = draft.diagramSpec,
                members = draft.members,
                nextButtonLabel = nextBtn,
                isFinal = isLast
            )
        }

        return BloodlineStorybookModel(
            focalPerson = focal,
            totalTreeMembers = totalTreeMembers,
            totalBloodCount = bloodCount,
            totalNonBloodCount = nonBloodCount,
            totalGenerations = totalGenerations,
            chapters = chapters
        )
    }

    private fun extractCloseBranchSpec(
        focal: Person,
        focusGen: Int,
        totalGenerations: Int,
        bioFather: Person?,
        bioMother: Person?,
        closeItems: List<StorybookMemberItem>,
        personMap: Map<String, Person>
    ): StorybookDiagramSpec {
        // Prefer finding a First Cousin (stepsUp == 2, stepsDown == 2) so the 3-tier shared-root diagram tells the richest story!
        val cousinItem = closeItems.firstOrNull { it.entry.stepsUp == 2 && it.entry.stepsDown == 2 }
        val auntItem = cousinItem?.let { ci ->
            val parentId = ci.entry.stepNodeIds.getOrNull(ci.entry.stepsUp + 1)
            parentId?.let { id -> closeItems.firstOrNull { it.person.id == id } }
                ?: parentId?.let { personMap[it] }?.let { p ->
                    closeItems.firstOrNull { it.person.id == p.id }
                }
        } ?: closeItems.firstOrNull { it.entry.stepsUp == 2 && it.entry.stepsDown == 1 }

        val targetItem = cousinItem ?: auntItem ?: closeItems.firstOrNull()
        val pathIds = targetItem?.entry?.stepNodeIds.orEmpty()
        val connectingParent = pathIds.getOrNull(1)?.takeIf { targetItem != null && targetItem.entry.stepsUp >= 2 }?.let { personMap[it] }
            ?: bioFather ?: bioMother

        val peakId = targetItem?.entry?.sharedAncestorId
        val peakPerson = peakId?.let { personMap[it] }
        val peakSpouse = peakPerson?.allSpouseIds()?.firstOrNull()?.let { personMap[it] }
            ?: connectingParent?.let { cp ->
                val otherId = if (cp.fatherId == peakId) cp.motherId else if (cp.motherId == peakId) cp.fatherId else null
                otherId?.let { personMap[it] }
            }

        var gpMale: Person? = null
        var gpFemale: Person? = null
        listOfNotNull(peakPerson, peakSpouse).forEach { gp ->
            if (gp.gender.equals("Female", ignoreCase = true) && gpFemale == null) gpFemale = gp
            else if (gpMale == null) gpMale = gp
            else if (gpFemale == null) gpFemale = gp
        }

        val auntPerson = auntItem?.person ?: cousinItem?.entry?.stepNodeIds?.getOrNull(cousinItem.entry.stepsUp + 1)?.let { personMap[it] }

        return StorybookDiagramSpec(
            kind = StorybookChapterKind.CLOSE_25_12,
            focal = focal,
            headerBadgeText = "${closeItems.size} CLOSE (25%–12.5%)",
            focusGenNumber = focusGen,
            totalGenerations = totalGenerations,
            father = bioFather,
            mother = bioMother,
            gpMale = gpMale,
            gpFemale = gpFemale,
            connectingParent = connectingParent,
            auntOrUncle = auntPerson,
            firstCousin = cousinItem?.person,
            closeSampleItem = targetItem
        )
    }

    private fun toMemberItem(
        focal: Person,
        entry: BloodlineStateEngine.ScannedRelativeEntry,
        personMap: Map<String, Person>,
        bioFather: Person?,
        bioMother: Person?,
        primarySpouse: Person?
    ): StorybookMemberItem {
        val p = entry.person
        val initials = listOfNotNull(
            p.firstName.trim().firstOrNull()?.uppercaseChar(),
            p.lastName.trim().firstOrNull()?.uppercaseChar()
        ).joinToString("").ifEmpty { "?" }
        val fullName = p.standardDisplayName.ifBlank { "${p.firstName} ${p.lastName}".trim() }
        val pctText = if (entry.isBloodRelated && entry.sharedBloodPercentage > 0.0) {
            BloodlineStateEngine.formatPct(entry.sharedBloodPercentage) + "%"
        } else {
            "0%"
        }

        val cleanLabel = entry.relationshipLabel
            .replace(Regex("\\s*\\(0%\\s*Blood\\)", RegexOption.IGNORE_CASE), "")
            .trim()
        val totalSteps = entry.stepsUp + entry.stepsDown

        val shortRoleLine = if (!entry.isBloodRelated) {
            when {
                primarySpouse?.id == p.id || focal.allSpouseIds().contains(p.id) -> {
                    val word = when {
                        p.gender.equals("Female", ignoreCase = true) -> "Wife"
                        p.gender.equals("Male", ignoreCase = true) -> "Husband"
                        else -> "Spouse"
                    }
                    "$word · Joined by marriage"
                }
                else -> "$cleanLabel · 0% blood tie"
            }
        } else {
            when {
                entry.stepsUp == 1 && entry.stepsDown == 0 -> "$cleanLabel · 1 step up"
                entry.stepsUp == 0 && entry.stepsDown == 1 -> "$cleanLabel · 1 step down"
                entry.stepsUp == 1 && entry.stepsDown == 1 && entry.sharedBloodPercentage >= 37.5 ->
                    "Full ${if (p.gender.equals("Female", true)) "Sister" else if (p.gender.equals("Male", true)) "Brother" else "Sibling"} · Same parents"
                entry.stepsUp == 2 && entry.stepsDown == 0 -> "$cleanLabel · 2 steps up"
                entry.stepsUp == 0 && entry.stepsDown == 2 -> "$cleanLabel · 2 steps down"
                entry.stepsUp == 2 && entry.stepsDown == 1 -> {
                    val parentFirst = bioFather?.takeIf { it.id == entry.stepNodeIds.getOrNull(1) }?.firstName
                        ?: bioMother?.takeIf { it.id == entry.stepNodeIds.getOrNull(1) }?.firstName
                    if (parentFirst != null) "$cleanLabel · $parentFirst’s sibling" else "$cleanLabel · 3 steps"
                }
                entry.stepsUp == 2 && entry.stepsDown == 2 -> {
                    val viaAunt = entry.stepNodeIds.getOrNull(entry.stepsUp + 1)?.let { personMap[it] }
                    val auntWord = if (viaAunt?.gender.equals("Female", true)) "Aunt" else if (viaAunt?.gender.equals("Male", true)) "Uncle" else ""
                    if (viaAunt != null) "$cleanLabel · ${auntWord} ${viaAunt.firstName}’s child".trim() else "$cleanLabel · 4 steps"
                }
                else -> "$cleanLabel · $totalSteps step${if (totalSteps == 1) "" else "s"}"
            }
        }

        val (tokens, formulaText) = buildStepChainAndFormula(focal, entry, p, personMap, pctText, primarySpouse)

        return StorybookMemberItem(
            person = p,
            entry = entry,
            initials = initials,
            displayName = fullName,
            shortRoleLine = shortRoleLine,
            bloodPercentText = pctText,
            stepTokens = tokens,
            formulaExplanation = formulaText
        )
    }

    private fun buildStepChainAndFormula(
        focal: Person,
        entry: BloodlineStateEngine.ScannedRelativeEntry,
        target: Person,
        personMap: Map<String, Person>,
        pctText: String,
        primarySpouse: Person?
    ): Pair<List<String>, String> {
        val focalFirst = focal.firstName.ifBlank { "You" }
        val targetFirst = target.firstName.ifBlank { target.lastName }.ifBlank { "Relative" }

        if (!entry.isBloodRelated) {
            val isDirectSpouse = primarySpouse?.id == target.id || focal.allSpouseIds().contains(target.id)
            if (isDirectSpouse) {
                return listOf(focalFirst, "♥ Married", targetFirst) to
                    "Spouses connect by marriage bond — 0% shared biological blood."
            }
            val lbl = entry.relationshipLabel
            if (lbl.contains("Adoptive", ignoreCase = true)) {
                return listOf(focalFirst, "→ Legal Adoption", targetFirst) to
                    "Connected through legal adoption under Philippine law — 0% shared biological blood unless a birth link also exists."
            }
            if (lbl.contains("Step", ignoreCase = true)) {
                return listOf(focalFirst, "→ Step-Family", targetFirst) to
                    "Connected as step-family through a parent or child's marriage — 0% shared biological blood."
            }
            val spFirst = primarySpouse?.firstName?.takeIf { it.isNotBlank() }
            val tokens = if (spFirst != null) {
                listOf(focalFirst, "♥ Married", spFirst, "→ Clan", targetFirst)
            } else {
                listOf(focalFirst, "→ Family Tie", targetFirst)
            }
            return tokens to "Connected through an in-law family branch — 0% shared biological blood."
        }

        val chainIds = entry.stepNodeIds
        val tokens = mutableListOf<String>()
        if (chainIds.size >= 2) {
            tokens.add(personMap[chainIds.first()]?.firstName?.ifBlank { focalFirst } ?: focalFirst)
            var hop = 0
            for (idx in 1 until chainIds.size) {
                hop++
                val isGoingUp = idx <= entry.stepsUp
                val arrow = if (isGoingUp) "↑ ($hop)" else "↓ ($hop)"
                tokens.add(arrow)
                val node = personMap[chainIds[idx]]
                val label = node?.firstName?.ifBlank { node.lastName } ?: "Relative"
                tokens.add(label)
            }
        } else {
            tokens.add(focalFirst)
            tokens.add(if (entry.stepsUp > 0) "↑ (${entry.stepsUp})" else "↓ (${entry.stepsDown.coerceAtLeast(1)})")
            tokens.add(targetFirst)
        }

        val deg = entry.civilDegree.coerceAtLeast(entry.stepsUp + entry.stepsDown)
        val ord = ordinalSuffix(deg)
        val formula = when {
            entry.stepsUp > 0 && entry.stepsDown == 0 ->
                "${entry.stepsUp} step${if (entry.stepsUp == 1) "" else "s"} directly up = $deg$ord Civil Degree · $pctText shared biological blood."
            entry.stepsUp == 0 && entry.stepsDown > 0 ->
                "${entry.stepsDown} step${if (entry.stepsDown == 1) "" else "s"} directly down = $deg$ord Civil Degree · $pctText shared biological blood."
            else ->
                "${entry.stepsUp} step${if (entry.stepsUp == 1) "" else "s"} up + ${entry.stepsDown} step${if (entry.stepsDown == 1) "" else "s"} down = $deg$ord Civil Degree · $pctText shared biological blood."
        }
        return tokens to formula
    }

    private fun ordinalSuffix(n: Int): String = when {
        n % 100 in 11..13 -> "th"
        n % 10 == 1 -> "st"
        n % 10 == 2 -> "nd"
        n % 10 == 3 -> "rd"
        else -> "th"
    }
}
