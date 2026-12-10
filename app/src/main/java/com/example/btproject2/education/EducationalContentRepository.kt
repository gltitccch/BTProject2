package com.example.btproject2.education

/**
 * EducationalContentRepository: The centralized, single source of truth for all
 * educational content, pro tips, legal guardrails, and genealogical reference materials
 * across KinTrace (Mobile-Based Genealogical Bloodline Tracing System).
 *
 * Designed under Proposal 25 (The Unified KinTrace 360° Educational Suite):
 * - Pure Kotlin in-memory repository (0% Firestore write risk, 0% latency).
 * - Serves both the universal in-situ QuickAssist Bottom Sheet and the dedicated KinAcademy screen.
 * - Comprehensive 360° coverage: Covers all 12 app modules from bloodline tracing and legal adoption to merged clans, privacy, export, and KinClash trivia.
 */
object EducationalContentRepository {

    enum class QuickAssistContext {
        HOME_DASHBOARD,
        TREE_HUB,
        LEARN_HUB,
        MANAGE_VAULT,
        CANVAS,
        PEDIGREE_FAN_CHART,
        FAN_CHART,
        TRACE,
        RELATIONSHIP_REPORT,
        RELATIONSHIP_PATH,
        ADD_MEMBER,
        EDIT_MEMBER,
        RECORDS,
        MERGE_BRANCHES,
        PRIVACY_CONTROLS,
        TREE_AUDIT,
        EXPORT_TREE,
        INSIGHTS,
        CREATE_TREE,
        JOIN_TREE,
        KIN_ACADEMY,
        RELATIONSHIP_RULES,
        KIN_CLASH_HOST,
        KIN_CLASH_PLAYER,
        VAULT_PIN,
        DELETED_TREES_RECOVERY,
        MEMBER_DETAIL
    }

    data class QuickAssistPayload(
        val context: QuickAssistContext,
        val title: String,
        val subtitle: String,
        val proTips: List<String>,
        val legalGuardrails: List<String>?,
        val targetAcademyModuleId: Int,
        val actionCtaText: String
    )

    data class KinAcademyModule(
        val id: Int,
        val title: String,
        val category: String,
        val tagline: String,
        val iconEmoji: String,
        val summary: String,
        val detailedSections: List<ModuleSection>,
        val deepLinkTarget: String? = null,
        val deepLinkActionText: String? = null
    )

    data class ModuleSection(
        val heading: String,
        val paragraphs: List<String>,
        val bulletPoints: List<String> = emptyList()
    )

    data class KamagAnakTerm(
        val tagalogTerm: String,
        val englishTranslation: String,
        val civilDegree: String,
        val legalClassification: String,
        val definition: String,
        val practicalExample: String
    )

    // ─────────────────────────────────────────────────────────────────────────
    // 1. CONTEXTUAL QUICKASSIST PAYLOADS (For In-Situ Bottom Sheet)
    // ─────────────────────────────────────────────────────────────────────────

    fun getQuickAssistPayload(context: QuickAssistContext): QuickAssistPayload {
        return when (context) {
            QuickAssistContext.HOME_DASHBOARD -> QuickAssistPayload(
                context = context,
                title = "Home Screen Guide",
                subtitle = "Your family overview, stream cards & bottom navigation bar",
                proTips = listOf(
                    "Switch Family Trees Anytime: Tap your family tree name pill at the top to switch trees, start a new one, or join a relative's tree.",
                    "5 Bottom Buttons: Home covers your main overview; Tree opens your visual charts; TRACE checks how any two relatives connect; Learn teaches family terms & trivia; Manage handles sharing & backups.",
                    "Role Permissions: Your role (Owner, Editor, or Viewer) automatically controls what you can edit on every screen."
                ),
                legalGuardrails = listOf(
                    "All member updates, 4-digit delete PIN locks, and 30-day tree recovery states stay synced securely online."
                ),
                targetAcademyModuleId = 1,
                actionCtaText = "Open Getting Started Lessons →"
            )

            QuickAssistContext.TREE_HUB -> QuickAssistPayload(
                context = context,
                title = "Family Tree Hub Guide",
                subtitle = "Interactive Blue & Pink tree, ancestors, fan wheel & health check",
                proTips = listOf(
                    "Blue & Pink Circles: Male relatives appear in Steel Blue circles and female relatives in Rose Pink circles — adding a photo shows their face right on the circle.",
                    "3 Ways to View Your Tree: Open the Interactive Tree for zooming and editing, Ancestor Pedigree for parents & grandparents, or Radial Fan Chart for a round wheel view.",
                    "Tree Health Check: Run a quick checkup anytime to spot accidental date mistakes or missing parent links."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 2,
                actionCtaText = "Open Family Tree Lessons →"
            )

            QuickAssistContext.LEARN_HUB -> QuickAssistPayload(
                context = context,
                title = "Learn & Gather Guide",
                subtitle = "Shared blood chart, Filipino family word cards, lessons & trivia",
                proTips = listOf(
                    "How Shared Blood Halves: See clearly how shared blood halves at each generation step — from Parents (50%) to Grandparents (25%) and First Cousins (12.5%).",
                    "Filipino Family Word Cards: Tap any card to flip it over and read plain-English meanings for terms like Pinsan Buo, Manugang, and Bilas.",
                    "KinClash Live Trivia: Host a fun quiz automatically generated from your real family tree during reunions."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 3,
                actionCtaText = "Open All 10 Family Lessons →"
            )

            QuickAssistContext.MANAGE_VAULT -> QuickAssistPayload(
                context = context,
                title = "Manage Family Guide",
                subtitle = "Switch trees, merge branches, privacy, backups & Security PIN",
                proTips = listOf(
                    "Combine Branches Safely: Merge your father's and mother's trees across a shared relative with a live preview first — original trees stay safe.",
                    "Privacy & Invite Codes: Keep your tree private, hide living relatives' exact birthdays, and invite family as Viewers or Editors.",
                    "Security PIN & 30-Day Recovery: Protect permanent deletion with a 4-digit PIN and restore deleted trees anytime within 30 days."
                ),
                legalGuardrails = listOf(
                    "Living family members' exact birthdays and personal details can be hidden from viewers under Philippine Data Privacy rules (RA 10173)."
                ),
                targetAcademyModuleId = 6,
                actionCtaText = "Open Privacy & Sharing Lessons →"
            )

            QuickAssistContext.CANVAS -> QuickAssistPayload(
                context = context,
                title = "Interactive Tree Guide",
                subtitle = "Blue & Pink circles, live photos, quick adding & moving cards",
                proTips = listOf(
                    "Blue & Pink Circles With Photos: Male relatives have Blue rings and female relatives have Pink rings. Uploading a photo replaces initials right on the circle.",
                    "Tap or + Button: Tap any relative to inspect their stories & documents, or tap their green + badge to add a parent, spouse, or child.",
                    "Move Cards Freely: Use the pencil Organize button to drag family cards wherever you want and save your custom layout online."
                ),
                legalGuardrails = listOf(
                    "Adding a relative automatically links both sides of the relationship and checks for date or marriage conflicts."
                ),
                targetAcademyModuleId = 2,
                actionCtaText = "Open Family Tree Lessons →"
            )

            QuickAssistContext.PEDIGREE_FAN_CHART -> QuickAssistPayload(
                context = context,
                title = "Ancestor Pedigree Guide",
                subtitle = "Parents, grandparents & older generations in order",
                proTips = listOf(
                    "Generation Rows: Organizes your family from oldest founders at the top down to children and grandchildren.",
                    "Tap Any Card: Open any ancestor's full profile, photos, and documented memories in one tap.",
                    "Switch to Fan Chart: Tap the Fan Chart button at the top anytime for a 360-degree round family wheel."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 2,
                actionCtaText = "Open Family Tree Lessons →"
            )

            QuickAssistContext.FAN_CHART -> QuickAssistPayload(
                context = context,
                title = "360° Family Wheel Guide",
                subtitle = "Center person, outward rings & father/mother sides",
                proTips = listOf(
                    "Center Hub: The center shows your starting relative, with older generations spreading outward ring by ring.",
                    "Tap Any Block: Tap any relative's colored wedge on the wheel to see their life years, parents, and quick details.",
                    "Center on Anyone: Tap All Clan at the top to focus the round wheel on any specific person, or pinch to zoom in."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 2,
                actionCtaText = "Open Family Tree Lessons →"
            )

            QuickAssistContext.TRACE -> QuickAssistPayload(
                context = context,
                title = "Bloodline Trace Guide",
                subtitle = "Choose a member, trace 2nd–4th Gen & inspect overlapping paths",
                proTips = listOf(
                    "Choose a Family Member & Generation: Pick any starting relative, select 2nd Gen, 3rd Gen, or 4th Gen, and tap Trace Bloodline to watch their biological paths light up.",
                    "Focus Any Relative: Tap Choose in the Focus bar (or tap any highlighted circle) to isolate the exact shared ancestor route and blood percentage to one relative.",
                    "How Connected, Tree & Report: Tap How Connected for a plain-English step breakdown, Tree to jump to the main canvas, or Report to open a printable summary."
                ),
                legalGuardrails = listOf(
                    "Philippine Family Code Rules: Marriages between direct parents/children, siblings, and relatives within 4 steps (including first cousins) are restricted by law."
                ),
                targetAcademyModuleId = 3,
                actionCtaText = "Open Bloodline Lessons →"
            )

            QuickAssistContext.RELATIONSHIP_REPORT -> QuickAssistPayload(
                context = context,
                title = "Relationship Summary Guide",
                subtitle = "Shared ancestor, family closeness steps & printable PDF",
                proTips = listOf(
                    "Step-by-Step Ladder: See the exact path going up from the first person to the shared ancestor and down to the second person.",
                    "Plain-English Legal Standing: Explains clearly whether Philippine family law allows or restricts marriage between the two relatives.",
                    "Save or Share: Download a clean printable PDF summary or share the written explanation directly with family."
                ),
                legalGuardrails = listOf(
                    "Relationship summaries follow Philippine Civil Code step counting and Family Code marriage rules."
                ),
                targetAcademyModuleId = 3,
                actionCtaText = "Open Bloodline Lessons →"
            )

            QuickAssistContext.RELATIONSHIP_PATH -> QuickAssistPayload(
                context = context,
                title = "Visual Family Path Guide",
                subtitle = "Animated flow from Person A up to the shared ancestor and down",
                proTips = listOf(
                    "Scrub or Step Through: Drag the slider or tap Prev/Next to watch each family connection light up step by step.",
                    "Highlight on Tree: Tap the tree button at top right to see this exact path highlighted directly on your main chart.",
                    "Full Written Summary: Tap Report anytime to open the complete plain-English explanation and PDF export."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 3,
                actionCtaText = "Open Bloodline Lessons →"
            )

            QuickAssistContext.ADD_MEMBER, QuickAssistContext.EDIT_MEMBER -> QuickAssistPayload(
                context = context,
                title = "Add & Edit Relative Guide",
                subtitle = "Names, photos, parent links & automatic safety checks",
                proTips = listOf(
                    "Automatic Two-Way Linking: Selecting a father, mother, spouse, or child connects both profiles together right away.",
                    "Live Tree Photos: Uploading or changing a profile picture updates the Blue or Pink circle across the whole app automatically.",
                    "Full Remarriage & Adoption Support: Record both birth parents and legal adoptive parents, plus past or current marriages cleanly."
                ),
                legalGuardrails = listOf(
                    "Age & Marriage Safety Checks: Warns against impossible parent/child age gaps, child marriage under age 18, and prohibited close-relative marriages."
                ),
                targetAcademyModuleId = 4,
                actionCtaText = "Open Adding Relatives Lessons →"
            )

            QuickAssistContext.RECORDS -> QuickAssistPayload(
                context = context,
                title = "Family Records Directory Guide",
                subtitle = "Search relatives, stories, certificates, voice notes & missing info",
                proTips = listOf(
                    "5 Organized Tabs: Switch between People, Timeline, Documents, Voice Notes, and Missing Info to find anything fast.",
                    "Instant Search & Filters: Filter by name, surname, generation, living status, or gender.",
                    "Privacy Masking: When birthday protection is turned on, living relatives' exact birth dates show as protected to viewers."
                ),
                legalGuardrails = listOf(
                    "Removing a relative cleanly updates all connected parent, spouse, and child links across your tree."
                ),
                targetAcademyModuleId = 4,
                actionCtaText = "Open Records Lessons →"
            )

            QuickAssistContext.MERGE_BRANCHES -> QuickAssistPayload(
                context = context,
                title = "Merge Branches Guide",
                subtitle = "Combine two family trees safely with a live preview first",
                proTips = listOf(
                    "Safe Combine Preview: See exactly how two trees will connect before making any permanent change.",
                    "4 Ways to Connect: Link across a Spouse, Parent-Child, Shared Ancestor, or Sibling connection.",
                    "Share 6-Letter Merge Code: Send your tree link code to a relative when connecting separate family branches."
                ),
                legalGuardrails = listOf(
                    "Merging checks all Philippine Family Code marriage and parent rules before finalizing and keeps your original trees protected."
                ),
                targetAcademyModuleId = 5,
                actionCtaText = "Open Branch Merging Lessons →"
            )

            QuickAssistContext.PRIVACY_CONTROLS -> QuickAssistPayload(
                context = context,
                title = "Privacy & Access Guide",
                subtitle = "Invite codes, viewer/editor roles & living birthday protection",
                proTips = listOf(
                    "Private vs. Public: Keep your family tree private so only relatives with your invite code can see your family stories.",
                    "Hide Living Birthdays: Automatically hides exact birth dates of living relatives while keeping older ancestors visible.",
                    "Control Roles Anytime: Promote trusted family members to Editor or keep guests as Viewers."
                ),
                legalGuardrails = listOf(
                    "Designed to protect living relatives' personal information under the Philippine Data Privacy Act (RA 10173)."
                ),
                targetAcademyModuleId = 6,
                actionCtaText = "Open Privacy Lessons →"
            )

            QuickAssistContext.TREE_AUDIT -> QuickAssistPayload(
                context = context,
                title = "Family Tree Health Check Guide",
                subtitle = "Spot date mistakes, missing links & marriage warnings",
                proTips = listOf(
                    "Automatic Full Scan: Checks every person for impossible parent ages, duplicate entries, or conflicting marriage links.",
                    "Color Severity Tags: Red items need attention right away; yellow items are helpful reminders to double check.",
                    "Guided Fix Helper: Tap any flagged issue or launch the Guided Helper to fix mistakes cleanly step by step."
                ),
                legalGuardrails = listOf(
                    "Flags underage marriage entries and prohibited close-relative marriages under Philippine family law."
                ),
                targetAcademyModuleId = 7,
                actionCtaText = "Open Tree Health Lessons →"
            )

            QuickAssistContext.EXPORT_TREE -> QuickAssistPayload(
                context = context,
                title = "Export & Print Guide",
                subtitle = "5 formats: PDF book, HD photo chart, fan poster, spreadsheet & backup",
                proTips = listOf(
                    "Pick Your Format: Save a printable PDF family book for reunions, an HD tree image, a round fan poster, a CSV list, or a standard backup file.",
                    "Choose Generation Depth: Pick 3 generations, 4 generations, or everyone for clean readable printing.",
                    "Respects Privacy Settings: Protected birthdays stay hidden automatically inside shared files."
                ),
                legalGuardrails = listOf(
                    "Exported files follow your tree's privacy mask so living relatives' private dates are protected when enabled."
                ),
                targetAcademyModuleId = 8,
                actionCtaText = "Open Export Lessons →"
            )

            QuickAssistContext.INSIGHTS -> QuickAssistPayload(
                context = context,
                title = "Family Insights Guide",
                subtitle = "Member counts, tree completeness score & gender balance",
                proTips = listOf(
                    "Tree Completeness Score (0–100%): Shows how many profiles already have full names, gender, birth year, parent links, and stories.",
                    "Generation & Living Breakdown: See how many generations deep your tree reaches and how many relatives are living.",
                    "Jump Straight to Fixes: Tap Check Tree Health anytime to clean up missing links."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 9,
                actionCtaText = "Open Family Insights Lessons →"
            )

            QuickAssistContext.CREATE_TREE -> QuickAssistPayload(
                context = context,
                title = "Starting Your Family Tree",
                subtitle = "Confirm yourself first & name your tree in 2 quick steps",
                proTips = listOf(
                    "Start With Yourself: Place your own profile card first so your tree anchors naturally around you.",
                    "Grow in Any Order: Next you can add your parents, your spouse, or your children — in whatever order is easiest.",
                    "Private by Default: Only people you approve can view or edit your new tree."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 1,
                actionCtaText = "Open Getting Started Lessons →"
            )

            QuickAssistContext.JOIN_TREE -> QuickAssistPayload(
                context = context,
                title = "Join a Relative's Tree",
                subtitle = "Use a 6-letter invite code shared by your family",
                proTips = listOf(
                    "Enter the 6-Letter Code: Ask a relative who already uses KinTrace for their invite code (for example M2A4SX).",
                    "Owner Approval: Your request goes directly to the tree owner so your family archive stays private.",
                    "Multiple Trees Supported: You can belong to trees on both your mother's and father's sides."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 1,
                actionCtaText = "Open Getting Started Lessons →"
            )

            QuickAssistContext.KIN_ACADEMY -> QuickAssistPayload(
                context = context,
                title = "KinAcademy Guide",
                subtitle = "Search 12 plain-English lessons & 18 Filipino family words",
                proTips = listOf(
                    "Search Anything: Type keywords like cousin, adoption, marriage, PSA scan, or merge in the search bar to filter right away.",
                    "Filter by Topic: Tap topic chips (Tree & Merge, Bloodline & Law, Adoption & Records, Play & Export) or tap Filipino Words (18) to browse Tagalog kinship terms.",
                    "Expand Any Lesson: Tap a lesson card to read step-by-step guides, rules, and jump directly to that screen."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 1,
                actionCtaText = "Browse All Lessons →"
            )

            QuickAssistContext.RELATIONSHIP_RULES -> QuickAssistPayload(
                context = context,
                title = "Marriage & Closeness Guide",
                subtitle = "Direct line, side relatives & counting steps explained simply",
                proTips = listOf(
                    "Direct Family Line: Parents, grandparents, and children sit in a straight upward/downward line and can never marry.",
                    "4-Step Rule for Side Relatives: Under Philippine law, siblings (2 steps), aunts/uncles with nieces/nephews (3 steps), and first cousins (4 steps) cannot marry.",
                    "5 Steps or Further: Second cousins (6 steps) and first cousins once removed (5 steps) are beyond the 4-step blood limit."
                ),
                legalGuardrails = listOf(
                    "Matches Philippine Family Code Articles 37 & 38 and Civil Code step counting."
                ),
                targetAcademyModuleId = 3,
                actionCtaText = "Open Bloodline Lessons →"
            )

            QuickAssistContext.KIN_CLASH_HOST -> QuickAssistPayload(
                context = context,
                title = "KinClash Host Guide",
                subtitle = "Share your 4-digit Game PIN & manage live reunion trivia",
                proTips = listOf(
                    "Share the Room PIN: Copy or share the PIN code so family members can join from their own phones.",
                    "Add Family Jokes or Custom Questions: Customize the quiz alongside auto-generated questions from your real tree.",
                    "Wait for Everyone in Lobby: Watch joined players appear live, then tap Start Game whenever ready."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 12,
                actionCtaText = "Open KinClash Trivia Guide →"
            )

            QuickAssistContext.KIN_CLASH_PLAYER -> QuickAssistPayload(
                context = context,
                title = "KinClash Player Guide",
                subtitle = "Lobby, live score streaks & answering fast",
                proTips = listOf(
                    "Check Your Room Badge: Make sure the room code at the top matches your family host's screen.",
                    "Watch the Timer & Streak: Faster correct answers build streak bonuses and lift your score.",
                    "Wait for Host Start: While in the lobby, keep the screen open — questions appear automatically as soon as the host begins."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 12,
                actionCtaText = "Open KinClash Trivia Guide →"
            )

            QuickAssistContext.VAULT_PIN -> QuickAssistPayload(
                context = context,
                title = "Security PIN Guide",
                subtitle = "Protect tree deletion with a 4-digit PIN & recovery question",
                proTips = listOf(
                    "Stops Accidental Deletion: Requires your 4-digit PIN before any family tree can be deleted.",
                    "Recovery Question: Choose a secret question you will remember so you can reset your PIN anytime with your password.",
                    "Change PIN Anytime: Return to Manage Family → Security PIN whenever you want to update it."
                ),
                legalGuardrails = listOf(
                    "Even if a tree is deleted using your PIN, it remains recoverable for 30 days in Deleted Tree Recovery."
                ),
                targetAcademyModuleId = 6,
                actionCtaText = "Open Security & Privacy Lessons →"
            )

            QuickAssistContext.DELETED_TREES_RECOVERY -> QuickAssistPayload(
                context = context,
                title = "30-Day Recovery Guide",
                subtitle = "Bring back any accidentally deleted tree within 30 days",
                proTips = listOf(
                    "30-Day Safety Window: Deleted family trees wait safely here for 30 days before permanent removal.",
                    "One-Tap Restore: Tap Restore on any listed tree to put every member, photo, and relationship back on Home right away.",
                    "Everything Comes Back Intact: Restoring brings back all relatives, saved documents, voice stories, and privacy settings automatically."
                ),
                legalGuardrails = null,
                targetAcademyModuleId = 6,
                actionCtaText = "Open Security & Privacy Lessons →"
            )

            QuickAssistContext.MEMBER_DETAIL -> QuickAssistPayload(
                context = context,
                title = "Member Profile Guide",
                subtitle = "Photos synced live to tree, stories, documents & voice notes",
                proTips = listOf(
                    "Live Tree Photo Sync: Tap the camera or photo circle to add or crop a photo — their face immediately updates on the tree.",
                    "Tap Any Connected Relative: Jump straight to their mother, father, spouse, or child profile.",
                    "Save Memories Forever: Attach birth/wedding documents, record voice stories, or tap Edit to update details."
                ),
                legalGuardrails = listOf(
                    "Marking someone as deceased lets you honor their passing date and resting place respectfully across the tree."
                ),
                targetAcademyModuleId = 4,
                actionCtaText = "Open Member Profiles Lessons →"
            )
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. KINACADEMY 12 COMPREHENSIVE CURRICULUM MODULES
    // ─────────────────────────────────────────────────────────────────────────

    const val FILTER_ALL = "ALL"
    const val FILTER_TREE_MERGE = "TREE_MERGE"
    const val FILTER_BLOODLINE_LAW = "BLOODLINE_LAW"
    const val FILTER_ADOPTION_RECORDS = "ADOPTION_RECORDS"
    const val FILTER_PLAY_EXPORT = "PLAY_EXPORT"
    const val FILTER_LEXICON = "LEXICON"

    fun getAllModules(): List<KinAcademyModule> {
        return listOf(
            KinAcademyModule(
                id = 1,
                title = "Getting Started & Clan Initiation",
                category = "Tree & Merge",
                tagline = "Planting your tree, 5-tab navigation, invite codes, and Owner/Editor/Viewer roles",
                iconEmoji = "🌱",
                summary = "Everything you need to start your family archive in minutes: create your own family tree or join a relative's tree with a 6-character code, switch between multiple trees, and collaborate safely with clear roles.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Two Ways to Begin",
                        paragraphs = listOf(
                            "KinTrace adapts automatically whether you are starting from scratch or joining a tree your cousin already built:"
                        ),
                        bulletPoints = listOf(
                            "Create a New Tree: Name your family tree (for example, Santos Family), confirm your own profile card first, then add parents, spouses, or children in any order.",
                            "Join with a 6-Character Code: Ask a relative for their Invite Code (such as M2A4SX). Your request goes to the Tree Owner for approval so strangers can never enter.",
                            "Multiple Trees Supported: Keep separate trees for your father's side and mother's side under one account, and switch anytime from the top selector pill on Home."
                        )
                    ),
                    ModuleSection(
                        heading = "Navigating the 5 Bottom Tabs",
                        paragraphs = listOf(
                            "Once your tree is active, five clear tabs connect every tool in KinTrace:"
                        ),
                        bulletPoints = listOf(
                            "Home: Your family dashboard, recent edits, quick shortcuts, and active tree switcher.",
                            "Tree: Opens your Interactive Family Tree, Ancestor Pedigree, Radial Fan Chart, and Tree Health Check.",
                            "TRACE: Checks how any two relatives are connected by blood, marriage, or adoption.",
                            "Learn: Houses KinAcademy lessons, Filipino family word flip cards, Storybook, and KinClash trivia.",
                            "Manage: Controls Privacy Switches, Member Roles, Security PIN, Export, and 30-Day Deleted Tree Recovery."
                        )
                    ),
                    ModuleSection(
                        heading = "Roles & Live Cloud Sync",
                        paragraphs = listOf(
                            "Every edit syncs automatically to the cloud so everyone in your family sees updates in real time without restarting the app. Owners manage invites, privacy, and deletion; Editors can add and edit members; Viewers can browse and trace safely without accidental edits."
                        )
                    )
                ),
                deepLinkTarget = "CreateTreeActivity",
                deepLinkActionText = "Plant a New Family Tree"
            ),

            KinAcademyModule(
                id = 2,
                title = "Interactive Tree Canvas, Legend & Ancestor Views",
                category = "Tree & Merge",
                tagline = "Blue/Pink circles, every line color & badge, Organize Mode, Pedigree & Fan Chart",
                iconEmoji = "🌳",
                summary = "Read every circle, line color, and badge on the Interactive Family Tree at a glance. Learn touch gestures, Organize Mode, Pure Bloodline Lens, Twin V-Forks, Linked Reference Cards, and how Pedigree and Fan Chart views work.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Reading Circles, Line Colors & Union Badges",
                        paragraphs = listOf(
                            "Tap the Legend book icon at the top of the tree anytime to review every symbol. Here is what each color and line means:"
                        ),
                        bulletPoints = listOf(
                            "Steel Blue & Rose Pink Circles: Male relatives appear in Steel Blue circles and female relatives in Rose Pink circles. Adding a portrait places their face right inside the circle.",
                            "Amber Line + [ ♥ ] Badge: Legally married couple (active marriage).",
                            "Dashed Gray Line + [ ✕ ] or [ ✦ ]: Former spouse (separated/annulled) or late spouse (widowed), tucked cleanly beside the person.",
                            "Dashed Gold Line + [ ADOPTIVE ]: Legal adoption under RA 11642. Relative adoptions show [ RELATIVE ADOPT ] and step-parent adoptions show [ STEP-ADOPTED ].",
                            "Single Red Line + [ ! ] + [ NON-MARITAL · ART. 38 ]: Unmarried biological co-parents who are not allowed to marry under Philippine law (for example, in-laws or close relatives).",
                            "Double Red Line (══) + [ PEDIGREE COLLAPSE ]: Biological parents who share blood ancestry, meaning their child inherits shared blood through two overlapping paths.",
                            "Twin V-Fork (⋀): Twins branch from a shared V-shaped fork under their parents."
                        )
                    ),
                    ModuleSection(
                        heading = "Gestures, Organize Mode & Smart Lenses",
                        paragraphs = listOf(
                            "The tree canvas responds smoothly to natural phone gestures and includes tools for large multi-generation families:"
                        ),
                        bulletPoints = listOf(
                            "Pinch to Zoom & Drag to Pan: Move effortlessly from a full-clan overview down to individual cards.",
                            "Tap Any Card: Highlights that person as your focus ('You') and updates every relative's pill label (Father, Mother, Wife, 1st Cousin, In-Law) relative to them.",
                            "Tap the [ + ] Quick Button: Add a Parent, Spouse, Child, or Adoptive Child right from that card.",
                            "Linked Reference Card (↗ Gen N): When someone belongs in two spots (such as marrying into another branch), KinTrace shows a compact reference card with a jump arrow instead of duplicating the person.",
                            "Organize Mode & Pure Bloodline Lens: Drag to tidy branch order, or toggle Pure Bloodline to dim in-laws and spotlight pure biological lines."
                        )
                    ),
                    ModuleSection(
                        heading = "Ancestor Pedigree & 5-Generation Fan Chart",
                        paragraphs = listOf(
                            "Switch to Ancestor Pedigree for a clean upward chart of Parents, Grandparents, and Great-Grandparents, or open the Circular Fan Chart to see up to 5 generations radiating outward in rings so missing ancestor slots stand out immediately."
                        )
                    )
                ),
                deepLinkTarget = "InteractiveTreeActivity",
                deepLinkActionText = "Open Interactive Family Tree"
            ),

            KinAcademyModule(
                id = 3,
                title = "Trace Bloodline, Generations & Degree Math",
                category = "Bloodline & Law",
                tagline = "Generation Bloodline Explorer (2nd–4th Gen), Focus path isolation, shared blood % & Reports",
                iconEmoji = "🩸",
                summary = "Pick any relative and trace their biological bloodline across 2nd, 3rd, and 4th generations on an animated canvas—discovering shared ancestors, exact blood percentages, overlapping pedigree-collapse roles, and printable reports.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Using the Trace Bloodline Generation Explorer",
                        paragraphs = listOf(
                            "Tap the center TRACE tab to visually map a family member's biological bloodline step by step:"
                        ),
                        bulletPoints = listOf(
                            "1. Choose a Family Member: Pick anyone in your tree as the starting anchor.",
                            "2. Pick Generation Depth (2nd, 3rd, or 4th Gen): Choose how many generations to trace (downward for founders or upward for younger generations), then tap Trace Bloodline.",
                            "3. Watch & Replay the Animated Wave: Use Replay, 0.5x / 1x / 2x speed, or Skip to watch biological connections flow from generation to generation.",
                            "4. Focus a Single Relative: Tap Choose in the Focus bar (or tap any highlighted circle) to isolate the exact shared ancestor path to one person."
                        )
                    ),
                    ModuleSection(
                        heading = "How Shared Blood & Civil Steps Are Counted",
                        paragraphs = listOf(
                            "Philippine law (Civil Code Articles 963–966) counts family closeness by counting parent-to-child steps, while shared blood halves with each step:"
                        ),
                        bulletPoints = listOf(
                            "1 Step (50% blood): Parent and Child.",
                            "2 Steps (50% full / 25% half): Siblings (1 step up to parent + 1 step down).",
                            "3 Steps (25% blood): Uncle/Aunt (Amain/Ale) and Nephew/Niece (Pamangkin).",
                            "4 Steps (12.5% blood): First Cousins (Pinsan Buo — 2 steps up to grandparents + 2 steps down).",
                            "5 Steps (6.25% blood): First Cousin Once Removed.",
                            "6 Steps (3.125% blood): Second Cousins (Pinsan Makalawa — 3 steps up + 3 steps down).",
                            "Pedigree Collapse Dual Roles: If two relatives share blood through more than one ancestor path (for example, Grandfather · Half-Brother or Daughter · Great-Granddaughter), KinTrace adds both paths automatically and shows both roles together."
                        )
                    ),
                    ModuleSection(
                        heading = "How Connected, Main Tree & Official PDF Report",
                        paragraphs = listOf(
                            "From the Trace Bloodline canvas, tap 'How Connected' to read the plain-English step-by-step explanation and Philippine marriage standing, tap 'Tree' to jump back to the full Interactive Tree, or tap 'Report' to open and export a printable Relationship Report."
                        )
                    )
                ),
                deepLinkTarget = "TraceActivity",
                deepLinkActionText = "Launch Bloodline Tracer"
            ),

            KinAcademyModule(
                id = 4,
                title = "Member Profiles, PSA Birth Scan & Smart Picker",
                category = "Adoption & Records",
                tagline = "PSA Birth Certificate OCR scanning, Eligible vs. Restricted picker, twins & cloud portraits",
                iconEmoji = "📋",
                summary = "Add accurate family profiles in seconds. Scan PSA Birth Certificates to auto-fill names and dates, pick parents or spouses safely with the Eligible/Restricted picker, record twins and birth order, and sync portraits live.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "PSA Birth Certificate OCR Scanning",
                        paragraphs = listOf(
                            "Instead of typing long names and dates by hand, tap 'Scan PSA Certificate' on the Add Member screen:"
                        ),
                        bulletPoints = listOf(
                            "Auto-Reads Key Fields: Uses on-device text scanning to extract First Name, Middle Name, Last Name, Birth Date, Birth Place, and Gender from a clear photo of a PSA Birth Certificate.",
                            "Review Before Saving: Every scanned field stays editable so you can double-check spelling before saving to your tree.",
                            "Philippine Naming Custom: Record married women using their maiden (birth) surname so maternal bloodlines stay unbroken across generations."
                        )
                    ),
                    ModuleSection(
                        heading = "Smart Eligible vs. Restricted Relationship Picker",
                        paragraphs = listOf(
                            "When choosing a Father, Mother, Spouse, or Adoptive Parent, KinTrace opens a searchable Smart Picker split into two clear sections:"
                        ),
                        bulletPoints = listOf(
                            "Eligible Section (Top): Shows valid candidates first, with a person's linked spouse starred at the top for one-tap co-parent selection.",
                            "Restricted Section (Locked Below): Lists relatives who cannot be picked — with a clear plain-English reason (for example, too young by age gap, already married, blood relative within 4 steps under Art. 38, or circular ancestor loop).",
                            "Twins & PSA Birth Order: Toggle Multiple Birth (Twins/Triplets) and Birth Order (1st, 2nd, 3rd) so siblings appear in true birth order and twins draw with a clean V-fork."
                        )
                    ),
                    ModuleSection(
                        heading = "Portraits, Documents, Voice Stories & Safe Deletion",
                        paragraphs = listOf(
                            "Open any person's Member Detail screen to crop a cloud-synced portrait, attach birth/marriage records, record a voice memory, or mark a deceased relative respectfully with their passing date. Deleting a member automatically cleans up all connected parent, spouse, and child links across the whole tree."
                        )
                    )
                ),
                deepLinkTarget = "FamilyRecordsActivity",
                deepLinkActionText = "Open Family Records Directory"
            ),

            KinAcademyModule(
                id = 5,
                title = "Merging Two Clans & Merged Clan Space",
                category = "Tree & Merge",
                tagline = "4 bridge modes, Marriage Union Bigamy Lock, 2-Box Venn frames & + Open / − Fold",
                iconEmoji = "🔗",
                summary = "Connect your father's and mother's trees—or merge with a relative's clan—without risking your original data. Understand Marriage Union spouse auto-matching, Venn clan boxes, and one-tap branch folding.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "4 Bridge Modes & Marriage Union Bigamy Lock",
                        paragraphs = listOf(
                            "In Merge Branches, pick two trees (or enter a relative's Merge Code), choose an anchor person from each side, and select how they connect:"
                        ),
                        bulletPoints = listOf(
                            "Marriage Union (Spouse Bridge): Automatically checks if the selected person already has a recorded spouse. If yes, it auto-matches that spouse and locks everyone else as Restricted so accidental bigamy is impossible. If no spouse is recorded yet, KinTrace prompts you to create and link their spouse right away and checks for profile mismatches.",
                            "Parent + Child Bridge: Links a parent from one tree to their biological child in another tree (works even when the parents are unmarried).",
                            "Shared Ancestor Bridge: Connects two trees that trace back to the same grandparent or founder.",
                            "Sibling Lineage Bridge: Joins brothers and sisters whose branches were recorded in separate trees."
                        )
                    ),
                    ModuleSection(
                        heading = "Exploring Merged Clan Space",
                        paragraphs = listOf(
                            "Merged Clan Space displays both clans side by side with clear visual boundaries:"
                        ),
                        bulletPoints = listOf(
                            "2-Box Venn Clan Frames: Each clan sits inside its own soft tinted border (for example, Cremen Clan in warm amber and Santos Clan in emerald teal). When two people from opposite clans are married, their shared children sit naturally inside the overlapping region of BOTH parents' boxes.",
                            "+ Open / − Fold Clan Buttons: Tap '+ Open [Clan Name]' to expand an entire connected clan right onto the canvas, or '− Fold' to tuck it back cleanly whenever you want a focused view.",
                            "Safe Non-Destructive Merging: Your original solo trees remain intact and editable—changes sync smoothly without deleting your separate family archives."
                        )
                    )
                ),
                deepLinkTarget = "MergeBranchesActivity",
                deepLinkActionText = "Open Branch Merging Portal"
            ),

            KinAcademyModule(
                id = 6,
                title = "Privacy Switches, Security PIN & 30-Day Recovery",
                category = "Play & Export",
                tagline = "Hide living birthdays (RA 10173), private notes, Security PIN & 30-day deleted tree recovery",
                iconEmoji = "🛡️",
                summary = "Keep living relatives' personal information safe under Philippine Data Privacy principles (RA 10173), lock tree deletion behind a Security PIN, and recover accidentally deleted trees within 30 days.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Protecting Living Relatives (RA 10173)",
                        paragraphs = listOf(
                            "KinTrace separates historical records of passed ancestors from private details of living family members:"
                        ),
                        bulletPoints = listOf(
                            "Private Tree Switch: Restricts access strictly to invited relatives approved by the Tree Owner.",
                            "Hide Living Birthdays: Replaces exact birth dates of living members with 'Date Protected' across Records, Trace, Reports, and Exports.",
                            "Hide Private Notes & Cause of Death: Keeps sensitive medical details and personal biography notes hidden from Viewers and guests.",
                            "Passed Ancestors Stay Visible: Historical birth and passing dates for deceased ancestors remain visible so families can preserve their heritage."
                        )
                    ),
                    ModuleSection(
                        heading = "Security PIN & 30-Day Deleted Tree Recovery",
                        paragraphs = listOf(
                            "Owners have two layers of protection against accidental deletion:"
                        ),
                        bulletPoints = listOf(
                            "Security PIN Lock: Set a personal PIN with a recovery question in Manage → Security PIN so no one can delete your tree by mistake.",
                            "30-Day Recovery Vault: Even if a tree is deleted with your PIN, it waits safely for 30 days in Deleted Tree Recovery. Tap Restore anytime to bring back every member, portrait, document, and link intact."
                        )
                    )
                ),
                deepLinkTarget = "PrivacyControlsActivity",
                deepLinkActionText = "Configure Privacy Controls"
            ),

            KinAcademyModule(
                id = 7,
                title = "Tree Health Check & Philippine Marriage Rules",
                category = "Bloodline & Law",
                tagline = "Articles 37 & 38, RA 11596 (18+), Pedigree Collapse vs. Non-Marital · Art. 38 & Safe Date Repair",
                iconEmoji = "⚖️",
                summary = "Understand every Philippine marriage rule built into KinTrace, why Red Lines appear on the tree, and how Tree Health Check helps you spot and safely repair date or link errors.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Philippine Family Code Rules Built Into KinTrace",
                        paragraphs = listOf(
                            "Every time you link a spouse or biological parents, KinTrace checks Philippine legal and biological standards automatically:"
                        ),
                        bulletPoints = listOf(
                            "Article 37 (Direct Line & Siblings): Marriage between parents/grandparents and children/grandchildren, or between full or half siblings, is strictly prohibited.",
                            "Article 38 (Side Blood up to 4 Steps & Affinity): Marriage between blood uncles/aunts and nieces/nephews (3 steps), first cousins / Pinsan Buo (4 steps), or step-parents / parents-in-law and children-in-law is prohibited under Philippine law.",
                            "RA 11596 (Minimum Age 18): Verifies both spouses were at least 18 years old on their wedding date and both were living on that date.",
                            "Parent Age & Loop Safety: Enforces realistic parent-child age gaps (minimum 12 years) and blocks impossible circular loops (such as making someone their own grandparent)."
                        )
                    ),
                    ModuleSection(
                        heading = "Pedigree Collapse (══) vs. Non-Marital · Art. 38 (─ !)",
                        paragraphs = listOf(
                            "KinTrace draws two distinct red indicators so you never confuse shared blood with non-marital in-law relationships:"
                        ),
                        bulletPoints = listOf(
                            "Double Red Line (══) + [ PEDIGREE COLLAPSE ]: Appears ONLY when a child's biological parents share blood ancestry (for example, first cousins). Because both parents descend from the same ancestor, the child's tree collapses onto a shared root.",
                            "Single Red Line (─) + [ ! ] + [ NON-MARITAL · ART. 38 ]: Appears when unmarried biological parents are NOT blood relatives, but are still barred from marrying under Art. 38 (for example, a father-in-law and daughter-in-law). The child is recorded honestly without falsely calling it pedigree collapse."
                        )
                    ),
                    ModuleSection(
                        heading = "Running Tree Health Check & Safe Date Repair",
                        paragraphs = listOf(
                            "Open Tree Health Check from the Tree tab anytime to scan your whole clan. Red Alerts flag serious date or rule conflicts; Amber Notes highlight missing birth years or unlinked branches. If an unmarried person still has an old wedding date left over, KinTrace cleans it safely without unlinking married couples."
                        )
                    )
                ),
                deepLinkTarget = "TreeAuditActivity",
                deepLinkActionText = "Run Tree Health Audit"
            ),

            KinAcademyModule(
                id = 8,
                title = "Tree Export, Print Posters & Archival Formats",
                category = "Play & Export",
                tagline = "5 export formats: PDF Books, HD PNG Charts with Legend, Fan Posters, CSV & GEDCOM",
                iconEmoji = "📤",
                summary = "Turn your digital tree into crisp printable reunion posters, formal PDF family books, spreadsheets, or universal GEDCOM files—with automatic privacy protection for living relatives.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "5 Export Formats Built In",
                        paragraphs = listOf(
                            "Choose the format that fits your family reunion, school project, or personal backup:"
                        ),
                        bulletPoints = listOf(
                            "Printable PDF Book: Multi-page family directory and structured pedigree report ready for printing or sharing.",
                            "High-Definition PNG Chart: Sharp visual family tree image complete with a matching relationship legend (Active Marriage, Former/Late Spouse, Dashed Gold Adoption, and Red Alert lines).",
                            "Circular Fan Chart Poster: Concentric multi-generation ancestor wheel designed for framing at reunions.",
                            "CSV Spreadsheet: Full roster of names, dates, birthplaces, and parent/spouse links for Excel or Google Sheets.",
                            "GEDCOM (5.5.1 / 7.0): Standard international genealogy file so your family data is never locked into one app."
                        )
                    ),
                    ModuleSection(
                        heading = "Generation Depth & Privacy Masking",
                        paragraphs = listOf(
                            "Before exporting, choose how many generations to include (3, 4, or full clan). If 'Hide Living Birthdays' is enabled in Privacy Controls, KinTrace automatically masks living relatives' exact birth dates inside every exported file."
                        )
                    )
                ),
                deepLinkTarget = "ExportTreeActivity",
                deepLinkActionText = "Export Family Tree"
            ),

            KinAcademyModule(
                id = 9,
                title = "Family Insights, Completeness & Activity Log",
                category = "Play & Export",
                tagline = "Profile Completeness Scorecard (0–100%), generational depth, longevity & edit history",
                iconEmoji = "📊",
                summary = "See the big picture of your family archive. Track how complete your records are, measure how many generations deep your tree reaches, explore age and longevity stats, and review collaborative edit history.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Profile Completeness Scorecard (0–100%)",
                        paragraphs = listOf(
                            "At the top of Family Insights, KinTrace grades your clan's documentation quality across 6 key fields for every member: First Name, Last Name, Gender, Birth Date, Biological Parent Links, and Biography."
                        ),
                        bulletPoints = listOf(
                            "80% – 100%: Excellent archive completeness — ready for reunion printing and reliable bloodline tracing.",
                            "50% – 79%: Moderate completeness — a few birth years or parent links are still missing.",
                            "Below 50%: Highlights which branches need interviews with elders or PSA records."
                        )
                    ),
                    ModuleSection(
                        heading = "Generations, Balance & Collaborative History",
                        paragraphs = listOf(
                            "Explore your deepest generational count, male-to-female balance, average recorded lifespan across past generations, and a chronological Activity Log showing which relatives added or updated profiles."
                        )
                    )
                ),
                deepLinkTarget = "InsightsActivity",
                deepLinkActionText = "View Clan Insights"
            ),

            KinAcademyModule(
                id = 10,
                title = "Filipino Family Words (Kamag-anak Culture)",
                category = "Bloodline & Law",
                tagline = "18 everyday Tagalog kinship terms matched to blood steps, in-law ties & marriage rules",
                iconEmoji = "🇵🇭",
                summary = "Filipino families honor both the mother's side and father's side equally—plus close in-laws, step-family, adopted children, and godparents. Browse all 18 words in the Filipino Words tab or flip cards in Learn & Gather.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Bilateral Family Ties (Mother & Father Side Equally)",
                        paragraphs = listOf(
                            "Unlike cultures that only trace the father's surname, Filipino kinship gives equal weight to both maternal and paternal relatives, and gives special names to in-laws who unite two clans:"
                        ),
                        bulletPoints = listOf(
                            "Blood Relatives: Ninuno (ancestor), Amain / Ale (uncle/aunt), Pinsan Buo (1st cousin, 4 steps), Pinsan Makalawa (2nd cousin, 6 steps), Apo (grandchild), and Kapatid sa Labas (half-sibling).",
                            "In-Law Bonds: Biyenan (parent-in-law), Manugang (child-in-law), Bayaw / Hipag (brother/sister-in-law), Balae (co-parent-in-law), and Bilas (co-sibling-in-law).",
                            "Legal & Spiritual Bonds: Ampon (legally adopted child under RA 11642) and Ninong / Ninang / Inaanak (godparents and godchildren)."
                        )
                    ),
                    ModuleSection(
                        heading = "How to Browse All 18 Words",
                        paragraphs = listOf(
                            "Tap the 'Filipino Words (18)' chip at the top of this screen to search any Tagalog or English term, see its exact step distance, and check whether marriage is allowed under Philippine law."
                        )
                    )
                ),
                deepLinkTarget = "LearnHubActivity",
                deepLinkActionText = "Open Learn & Gather Flip Cards"
            ),

            KinAcademyModule(
                id = 11,
                title = "Legal Adoption (RA 11642) & Blended Families",
                category = "Adoption & Records",
                tagline = "4-parent support, Dashed Gold lines, Smart 3-Highway Auto-Adjuster & former/late spouses",
                iconEmoji = "💛",
                summary = "Honor both biological roots and legal adoptive parents together without erasing either side. Learn how KinTrace follows Republic Act 11642, draws clean Dashed Gold lines, and handles remarriages and step-families.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "4-Parent Support (Biological + Adoptive Together)",
                        paragraphs = listOf(
                            "Under Philippine Domestic Administrative Adoption (RA 11642), an adopted child gains full legal rights in their adoptive family while their biological heritage remains an important medical and bloodline fact:"
                        ),
                        bulletPoints = listOf(
                            "Separate Slots: Every member profile can store Biological Father, Biological Mother, Adoptive Father, and Adoptive Mother simultaneously—so bloodline tracing stays 100% accurate while the tree honors their adoptive home.",
                            "3 Clear Adoption Badges: Standard adoptions display [ ADOPTIVE ], adoption by an aunt/uncle/grandparent displays [ RELATIVE ADOPT ], and adoption by a spouse displays [ STEP-ADOPTED ].",
                            "RA 11642 Legal Guardrails: KinTrace automatically checks adoptive age-gap rules and prevents illegal marriages between adoptive parents and adopted children."
                        )
                    ),
                    ModuleSection(
                        heading = "Dashed Gold Lines & Smart 3-Highway Auto-Adjuster",
                        paragraphs = listOf(
                            "Because an adopted child may connect to parents in different branches or clans, KinTrace uses Dashed Gold lines with an automatic collision-avoiding router:"
                        ),
                        bulletPoints = listOf(
                            "Highway 1 (Clean Middle Drop): Drops straight down inside the parent's clan whenever the path is clear, gently shifting sideways if another line is nearby.",
                            "Highway 2 (Underneath Track): Routes neatly below the row when bloodline stems block the middle corridor.",
                            "Highway 3 (Upper Sky Bridge): Arches cleanly overhead for cross-generation or cross-clan adoptions so lines never slice through faces or cards."
                        )
                    ),
                    ModuleSection(
                        heading = "Former Spouses, Late Spouses & Blended Families",
                        paragraphs = listOf(
                            "If someone remarried after being widowed or annulled, KinTrace keeps former spouses ([ ✕ ]) and late spouses ([ ✦ ]) neatly on side wings with dashed gray lines while keeping their active marriage ([ ♥ ]) front and center—preserving half-siblings and step-children clearly."
                        )
                    )
                ),
                deepLinkTarget = "InteractiveTreeActivity",
                deepLinkActionText = "View Adoption & Blended Tree"
            ),

            KinAcademyModule(
                id = 12,
                title = "Storybook, Family Moments & KinClash Trivia",
                category = "Play & Export",
                tagline = "Shared-blood storybook chapters, reunion photo moments & live multiplayer KinClash game",
                iconEmoji = "🎮",
                summary = "Bring your family tree to life at reunions! Turn your lineage into interactive Storybook chapters, save shared photo Moments, and host a live multiplayer KinClash trivia game generated straight from your real relatives.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Family Storybook & Reunion Moments",
                        paragraphs = listOf(
                            "Numbers and charts tell who is related—Storybook and Moments capture why your family matters:"
                        ),
                        bulletPoints = listOf(
                            "Interactive Storybook: Organizes your tree into readable family chapters showing founders, generations, and shared-blood milestones.",
                            "Family Moments: Upload reunion photos, anniversary snapshots, and captions so younger cousins can put warm memories beside every name on the tree."
                        )
                    ),
                    ModuleSection(
                        heading = "Hosting & Playing KinClash Family Trivia",
                        paragraphs = listOf(
                            "KinClash turns your real family tree into a fast, live multiplayer quiz game perfect for holidays and reunions:"
                        ),
                        bulletPoints = listOf(
                            "Auto-Generated Questions: KinTrace automatically creates questions from your actual relatives (for example, 'Who is the mother of Carmella?' or 'How many steps apart are Miguel and Louiss?').",
                            "Add Custom Family Jokes: Hosts can mix in personal trivia questions alongside auto-generated tree questions.",
                            "Live Room PIN & Streak Scoring: Share the Room PIN so relatives join on their own phones. Faster correct answers earn streak bonuses and crown the family champion on the live leaderboard."
                        )
                    )
                ),
                deepLinkTarget = "LearnHubActivity",
                deepLinkActionText = "Open Learn & Gather Hub"
            )
        )
    }

    fun getModulesForFilter(filterKey: String): List<KinAcademyModule> {
        val all = getAllModules()
        return when (filterKey) {
            FILTER_TREE_MERGE -> all.filter { it.category.equals("Tree & Merge", ignoreCase = true) }
            FILTER_BLOODLINE_LAW -> all.filter { it.category.equals("Bloodline & Law", ignoreCase = true) }
            FILTER_ADOPTION_RECORDS -> all.filter { it.category.equals("Adoption & Records", ignoreCase = true) }
            FILTER_PLAY_EXPORT -> all.filter { it.category.equals("Play & Export", ignoreCase = true) }
            else -> all
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. FILIPINO FAMILY WORDS ("KAMAG-ANAK DICTIONARY")
    // ─────────────────────────────────────────────────────────────────────────

    fun getKamagAnakDictionary(): List<KamagAnakTerm> {
        return listOf(
            KamagAnakTerm(
                tagalogTerm = "Pinsan Buo",
                englishTranslation = "First Cousin",
                civilDegree = "4 steps · Side branch",
                legalClassification = "Not allowed to marry under Philippine law",
                definition = "The child of your aunt or uncle. Both of you share the same grandparents.",
                practicalExample = "Your mother's brother's daughter is your Pinsan Buo (4 steps apart)."
            ),
            KamagAnakTerm(
                tagalogTerm = "Pinsan Makalawa",
                englishTranslation = "Second Cousin",
                civilDegree = "6 steps · Side branch",
                legalClassification = "Allowed to marry under Philippine law",
                definition = "The grandchild of your great-aunt or great-uncle. You share common great-grandparents.",
                practicalExample = "The child of your parent's first cousin is your Pinsan Makalawa (6 steps apart)."
            ),
            KamagAnakTerm(
                tagalogTerm = "Pinsan Makaitlo",
                englishTranslation = "Third Cousin",
                civilDegree = "8 steps · Side branch",
                legalClassification = "Allowed to marry under Philippine law",
                definition = "Distant cousins whose great-great-grandparents were siblings.",
                practicalExample = "Cousins who share the same great-great-grandparents."
            ),
            KamagAnakTerm(
                tagalogTerm = "Bilas",
                englishTranslation = "Co-Sibling-in-Law",
                civilDegree = "Through marriage · No shared blood",
                legalClassification = "Allowed (connected only through marriage)",
                definition = "Two people whose husbands or wives are siblings to each other.",
                practicalExample = "If two brothers marry two women, the two wives are 'Bilas' to each other."
            ),
            KamagAnakTerm(
                tagalogTerm = "Balae",
                englishTranslation = "Co-Parent-in-Law",
                civilDegree = "Through marriage · No shared blood",
                legalClassification = "Allowed (connected only through marriage)",
                definition = "How the parents of the husband and the parents of the wife refer to each other.",
                practicalExample = "Your parents and your spouse's parents are 'Balae' to one another."
            ),
            KamagAnakTerm(
                tagalogTerm = "Hipag",
                englishTranslation = "Sister-in-Law",
                civilDegree = "In-law · Through marriage",
                legalClassification = "In-law relationship through marriage",
                definition = "Your spouse's sister, or your brother's wife.",
                practicalExample = "Your wife's sister is your Hipag."
            ),
            KamagAnakTerm(
                tagalogTerm = "Bayaw",
                englishTranslation = "Brother-in-Law",
                civilDegree = "In-law · Through marriage",
                legalClassification = "In-law relationship through marriage",
                definition = "Your spouse's brother, or your sister's husband.",
                practicalExample = "Your husband's brother is your Bayaw."
            ),
            KamagAnakTerm(
                tagalogTerm = "Amain",
                englishTranslation = "Uncle (Father's or Mother's Side)",
                civilDegree = "3 steps · Side branch",
                legalClassification = "Not allowed to marry under Philippine law",
                definition = "The brother of your father or mother.",
                practicalExample = "Your father's brother is your Amain (3 steps apart)."
            ),
            KamagAnakTerm(
                tagalogTerm = "Ale",
                englishTranslation = "Aunt (Father's or Mother's Side)",
                civilDegree = "3 steps · Side branch",
                legalClassification = "Not allowed to marry under Philippine law",
                definition = "The sister of your father or mother.",
                practicalExample = "Your mother's sister is your Ale (3 steps apart)."
            ),
            KamagAnakTerm(
                tagalogTerm = "Ninong / Ninang",
                englishTranslation = "Godfather / Godmother",
                civilDegree = "Godparent · Church bond",
                legalClassification = "Godparent bond (not a blood tie)",
                definition = "Family friends or trusted sponsors in baptism, confirmation, or marriage who help guide a child.",
                practicalExample = "A trusted friend or relative chosen to stand as sponsor at a child's baptism."
            ),
            KamagAnakTerm(
                tagalogTerm = "Inaanak",
                englishTranslation = "Godchild",
                civilDegree = "Godchild · Church bond",
                legalClassification = "Godchild bond (not a blood tie)",
                definition = "A child sponsored by a Ninong or Ninang at baptism or confirmation.",
                practicalExample = "The child whom a godparent promises to support and guide."
            ),
            KamagAnakTerm(
                tagalogTerm = "Ninuno",
                englishTranslation = "Ancestor / Elder Founder",
                civilDegree = "Direct straight line (Upward)",
                legalClassification = "Direct straight-line ancestor",
                definition = "Your direct grandparents, great-grandparents, and the earlier ancestors you descend from.",
                practicalExample = "The earliest ancestors at the roots of your family tree."
            ),
            KamagAnakTerm(
                tagalogTerm = "Ka-angkan",
                englishTranslation = "Clan Member / Relative",
                civilDegree = "Same family tree",
                legalClassification = "Members belonging to the same extended family",
                definition = "People who belong to the same extended family line or share common roots.",
                practicalExample = "All relatives tracing back to the same founding grandparents."
            ),
            KamagAnakTerm(
                tagalogTerm = "Biyenan",
                englishTranslation = "Parent-in-Law (Father- or Mother-in-Law)",
                civilDegree = "In-law · Direct affinity (1 step)",
                legalClassification = "Not allowed to marry under Philippine law (Art. 38)",
                definition = "The father or mother of your husband or wife.",
                practicalExample = "Your husband's father is your Biyenan na Lalaki (Father-in-Law)."
            ),
            KamagAnakTerm(
                tagalogTerm = "Manugang",
                englishTranslation = "Child-in-Law (Son- or Daughter-in-Law)",
                civilDegree = "In-law · Direct affinity (1 step)",
                legalClassification = "Not allowed to marry under Philippine law (Art. 38)",
                definition = "The husband or wife of your son or daughter.",
                practicalExample = "Your son's wife is your Manugang (Daughter-in-Law)."
            ),
            KamagAnakTerm(
                tagalogTerm = "Apo",
                englishTranslation = "Grandchild (Apo sa Tuhod = Great-Grandchild)",
                civilDegree = "2 steps · Direct straight line (Downward)",
                legalClassification = "Not allowed to marry under Philippine law (Art. 37)",
                definition = "The child of your son or daughter. An Apo sa Tuhod is the child of your grandchild.",
                practicalExample = "Your daughter's son is your Apo (25% shared blood)."
            ),
            KamagAnakTerm(
                tagalogTerm = "Ampon",
                englishTranslation = "Legally Adopted Child (RA 11642)",
                civilDegree = "Legal parent-child bond",
                legalClassification = "Not allowed to marry adoptive parent under Philippine law (Art. 38 & RA 11642)",
                definition = "A child legally adopted into a family with full legal rights as a legitimate child, shown in KinTrace with a Dashed Gold line.",
                practicalExample = "A child legally adopted by a married couple or relative under RA 11642."
            ),
            KamagAnakTerm(
                tagalogTerm = "Kapatid sa Labas",
                englishTranslation = "Half-Sibling (Half-Brother / Half-Sister)",
                civilDegree = "2 steps · Side branch (25% shared blood)",
                legalClassification = "Not allowed to marry under Philippine law (Art. 37)",
                definition = "A brother or sister who shares one biological parent with you (same father or same mother, different other parent).",
                practicalExample = "Two children who share the same father from different mothers are half-siblings."
            )
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. SEARCH & FILTER UTILITIES
    // ─────────────────────────────────────────────────────────────────────────

    fun searchModules(query: String): List<KinAcademyModule> {
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) return getAllModules()
        return getAllModules().filter { module ->
            module.title.lowercase().contains(trimmed) ||
            module.summary.lowercase().contains(trimmed) ||
            module.category.lowercase().contains(trimmed) ||
            module.detailedSections.any { section ->
                section.heading.lowercase().contains(trimmed) ||
                section.paragraphs.any { it.lowercase().contains(trimmed) } ||
                section.bulletPoints.any { it.lowercase().contains(trimmed) }
            }
        }
    }

    fun searchGlossary(query: String): List<KamagAnakTerm> {
        val trimmed = query.trim().lowercase()
        if (trimmed.isEmpty()) return getKamagAnakDictionary()
        return getKamagAnakDictionary().filter { term ->
            term.tagalogTerm.lowercase().contains(trimmed) ||
            term.englishTranslation.lowercase().contains(trimmed) ||
            term.definition.lowercase().contains(trimmed) ||
            term.civilDegree.lowercase().contains(trimmed) ||
            term.legalClassification.lowercase().contains(trimmed)
        }
    }
}
