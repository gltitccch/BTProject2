package com.example.btproject2.education

/**
 * EducationalContentRepository: The centralized, single source of truth for all
 * educational content, pro tips, legal guardrails, and genealogical reference materials
 * across KinTrace (Mobile-Based Genealogical Bloodline Tracing System).
 *
 * Designed under Proposal 25 (The Unified KinTrace 360° Educational Suite):
 * - Pure Kotlin in-memory repository (0% Firestore write risk, 0% latency).
 * - Serves both the universal in-situ QuickAssist Bottom Sheet and the dedicated KinAcademy screen.
 * - Comprehensive 360° coverage: Covers all 10 app modules from bloodline tracing to export and privacy.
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
                subtitle = "Check a Pair, One to Everyone & plain-English marriage rules",
                proTips = listOf(
                    "Check a Pair: Pick any two specific relatives to see their exact relationship, shared ancestor, shared blood %, and marriage rules.",
                    "One to Everyone: Pick just one person to instantly see how they are related to everyone else in your whole family tree.",
                    "Swap & Summary: Tap the middle swap button to reverse direction, or tap the result card to open the full written summary."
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
                subtitle = "Search 10 plain-English lessons & Filipino family words",
                proTips = listOf(
                    "Search Anything: Type keywords like cousin, marriage, photo, or merge in the search bar to filter right away.",
                    "Filter by Topic: Tap topic chips at the top or tap Filipino Family Words to browse traditional Tagalog kinship terms.",
                    "Expand Any Lesson: Tap a lesson card to read simple examples and jump directly to that feature."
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
                targetAcademyModuleId = 10,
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
                targetAcademyModuleId = 10,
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
    // 2. KINACADEMY 10 COMPREHENSIVE CURRICULUM MODULES
    // ─────────────────────────────────────────────────────────────────────────

    fun getAllModules(): List<KinAcademyModule> {
        return listOf(
            KinAcademyModule(
                id = 1,
                title = "Getting Started & Clan Initiation",
                category = "Foundations",
                tagline = "Planting your tree, 5-pillar navigation, Vault PIN, and joining via invite code",
                iconEmoji = "🌱",
                summary = "Master the basics of KinTrace: start at any age, switch between your family trees, navigate using the 5-tab bar, and collaborate safely with Owner, Editor, and Viewer roles.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "The Two Phases of KinTrace",
                        paragraphs = listOf(
                            "KinTrace adapts automatically as your tree grows:",
                            "Phase 1 (Getting Started): When you create a new account, KinTrace helps you start a New Family Tree or join an existing relative's tree using a 6-character Invite Code.",
                            "Phase 2 (Active Family Hub): Once your tree is active, the 5-pillar bottom navigation bar gives instant access to Home, Family Tree, Bloodline Trace, Learn & Play, and Manage / Archive Vault."
                        ),
                        bulletPoints = listOf(
                            "Start at any age (users under 18 should participate with guardian guidance).",
                            "Live cloud sync keeps every screen updated automatically."
                        )
                    ),
                    ModuleSection(
                        heading = "Getting Your Family Tree Started",
                        paragraphs = listOf(
                            "Key first steps to bring your family archive to life:",
                            "1. Create or Join a Family Tree: Start your own lineage or enter an Invite Code.",
                            "2. Add Core Relatives: Connect parents, spouses, adoptive parents, and children.",
                            "3. Explore Visual Views: Open the Tree Canvas, Ancestor Pedigree, or 360° Fan Chart.",
                            "4. Share Invite Code: Invite relatives as Editors or Viewers with your Tree Owner PIN safeguards."
                        ),
                        bulletPoints = listOf(
                            "Deleted trees enter the 30-Day Tree Recovery Vault before permanent erasure.",
                            "Growing clans over 50 members can upgrade once with the ₱99 GCash Heritage Pass."
                        )
                    ),
                    ModuleSection(
                        heading = "Multi-Tree Management",
                        paragraphs = listOf(
                            "KinTrace lets you maintain separate family trees (such as paternal and maternal sides) under one account without mixing records.",
                            "To switch active trees anytime, tap the tree selector card on Home or open Archive Vault."
                        )
                    )
                ),
                deepLinkTarget = "CreateTreeActivity",
                deepLinkActionText = "Plant a New Family Tree"
            ),

            KinAcademyModule(
                id = 2,
                title = "Interactive Canvas & Pedigree Fan Chart",
                category = "Visual Navigation",
                tagline = "Touch gestures, 3 view modes, node badges, Ahnentafel math, and concentric fan charts",
                iconEmoji = "🌳",
                summary = "Explore family branches visually using KinTrace's hardware-accelerated rendering engine. Switch between Tree View, Pedigree View, and Fan Chart, use pinch-to-zoom gestures, decode color badges, and understand Ahnentafel ancestor numbering.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Mastering Canvas Gestures & 3 Visual Modes",
                        paragraphs = listOf(
                            "The Interactive Family Tree screen provides three synchronized visual lenses—Tree View, Pedigree View, and Fan Chart—with fluid touch controls:"
                        ),
                        bulletPoints = listOf(
                            "Pinch-to-Zoom: Pinch inward or outward to scale between a bird's-eye 5-generation overview and close-up member cards.",
                            "Two-Finger Pan / Drag: Slide across the screen to traverse wide horizontal generational tiers.",
                            "Double-Tap Recenter: Double-tap anywhere on the canvas to instantly center the camera back to your root progenitor ancestor.",
                            "Long-Press Context Menu: Owners and Editors can press and hold any member node to trigger quick action shortcuts (Add Spouse, Add Child, Add Parent, View Profile)."
                        )
                    ),
                    ModuleSection(
                        heading = "Understanding Card Colors & Branches",
                        paragraphs = listOf(
                            "Every card on the tree uses clear colors (adapted for both Light and Dark themes) so you can recognize roles and family lines quickly:"
                        ),
                        bulletPoints = listOf(
                            "Blue Avatar Ring: Male family members.",
                            "Pink Avatar Ring: Female family members.",
                            "Green Highlight: Married partners (spouses).",
                            "Warm Amber: Side-branch blood relatives (siblings, aunts, uncles, cousins).",
                            "Teal Accent: Connected points where two separate family trees link together."
                        )
                    ),
                    ModuleSection(
                        heading = "Parent-to-Grandparent Pedigree & Fan Chart",
                        paragraphs = listOf(
                            "Both the Pedigree list and Fan Chart organize your ancestors outward step by step:",
                            "Center: Selected person (Self).",
                            "Step 1: Father and Mother.",
                            "Step 2: Father's Parents and Mother's Parents.",
                            "The Circular Fan Chart shows up to 5 generations branching outward in rings so missing family branches stand out immediately."
                        )
                    )
                ),
                deepLinkTarget = "InteractiveTreeActivity",
                deepLinkActionText = "Open Interactive Family Tree"
            ),

            KinAcademyModule(
                id = 3,
                title = "How Bloodline Tracing Works",
                category = "Kinship Engine",
                tagline = "Name search, shared ancestors, blood percentages, civil steps, and in-law connections",
                iconEmoji = "🩸",
                summary = "Pick any two relatives in your tree to quickly see their shared ancestor, how many blood steps separate them, their in-law link if related by marriage, and whether Philippine law allows marriage.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Fast Name Search & Finding the Shared Ancestor",
                        paragraphs = listOf(
                            "In Trace, tap Person A or Person B to search by first name, surname, or birth year—or switch between Check a Pair and One to Everyone.",
                            "1. KinTrace walks up both family lines to find the closest grandparent or ancestor that both relatives share.",
                            "2. If two people do not share blood, KinTrace checks marriage connections automatically—like Husband/Wife, Parents-in-Law, Brother/Sister-in-Law (Bayaw / Hipag), Balae, and Bilas."
                        )
                    ),
                    ModuleSection(
                        heading = "Counting Steps Under Philippine Civil Rules (Art. 963–966)",
                        paragraphs = listOf(
                            "Philippine law counts family closeness by counting parent-to-child steps:",
                            "Straight Line (Parent to Child): Each generation is 1 step (Parent = 1, Grandparent = 2, Great-Grandparent = 3).",
                            "Side Branch (Brothers, Aunts & Cousins): Count up from Person A to the shared ancestor, then down to Person B:"
                        ),
                        bulletPoints = listOf(
                            "2 Steps: Full or Half Siblings (1 step up to Parent + 1 step down to Sibling).",
                            "3 Steps: Uncle / Aunt and Nephew / Niece (2 steps up to Grandparent + 1 step down).",
                            "4 Steps: First Cousins / Pinsan Buo (2 steps up to Grandparent + 2 steps down).",
                            "5 Steps: First Cousin Once Removed (2 steps up + 3 steps down).",
                            "6 Steps: Second Cousins / Pinsan Makalawa (3 steps up to Great-Grandparent + 3 steps down)."
                        )
                    ),
                    ModuleSection(
                        heading = "Visual Paths, Tree Highlight & Certified PDF Reports",
                        paragraphs = listOf(
                            "Once a trace is computed, you can explore three interactive outputs:",
                            "Highlight on Tree Canvas: Opens the Interactive Family Tree with the exact bloodline path and closest shared ancestor highlighted.",
                            "Interactive Path Ladder: Step-by-step generational breakdown between Person A and Person B.",
                            "Official Relationship Report: A formal genealogical certificate with verified civil degrees and Family Code legal standing, exportable to PDF."
                        )
                    )
                ),
                deepLinkTarget = "TraceActivity",
                deepLinkActionText = "Launch Bloodline Tracer"
            ),

            KinAcademyModule(
                id = 4,
                title = "Member Records & Biographical Archival",
                category = "Records & Archival",
                tagline = "Linked-spouse co-parent auto-selection, marriage dates, naming customs, and cloud portraits",
                iconEmoji = "📋",
                summary = "Capture rich family records while adhering to Philippine civil registry standards. Learn how Linked-Spouse Co-Parent Auto-Selection works, validate marriage dates, and search across multi-generational directories.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Linked-Spouse Co-Parent Auto-Selection & Cloud Portraits",
                        paragraphs = listOf(
                            "Smart Co-Parent Auto-Selection: When adding or editing a family member, selecting a Biological Father automatically highlights and pre-selects his linked wife as Biological Mother (marked with '★ Linked Spouse'), while keeping '-- None --' at the top if the child has a different mother. The same works in reverse when selecting the Mother first.",
                            "Cross-Device Cloud Portraits: Profile photos selected from your gallery are automatically compressed and encoded into portable cloud portraits that synchronize instantaneously across all clan members' devices.",
                            "Philippine Naming Customs: Record married female relatives by their maiden surname (birth surname) to preserve unbroken lineage lines."
                        )
                    ),
                    ModuleSection(
                        heading = "Vital Dates, Marriage Chronology & Biological Guardrails",
                        paragraphs = listOf(
                            "Flexible Date Parsing: Supports YYYY-MM-DD, MM/DD/YYYY, Month DD YYYY, or approximate birth years.",
                            "Parent-Child & Sibling Guardrails: Enforces a minimum 12-year parent-child age gap, realistic maternal (≤60 yrs) and paternal (≤80 yrs) childbearing windows, and prevents linking a child as a sibling of their own parent or ancestor.",
                            "Date of Marriage Validation: When linking spouses, entering the Date of Marriage verifies that both partners were at least 18 years old on their wedding date (RA 11596) and that the marriage occurred during both spouses' lifetimes."
                        )
                    ),
                    ModuleSection(
                        heading = "Searching, Filtering & Clean Deletion",
                        paragraphs = listOf(
                            "In Family Records, filter members by name, generation tier, or living status. Deleting a member automatically cleans up all reciprocal parent, child, spouse, and sibling links across the entire tree."
                        )
                    )
                ),
                deepLinkTarget = "FamilyRecordsActivity",
                deepLinkActionText = "Open Family Records Directory"
            ),

            KinAcademyModule(
                id = 5,
                title = "Multi-Tree Merging & Clan Federation",
                category = "Collaboration",
                tagline = "The 3-step merge wizard, smart duplicate deduplication, and zero-risk synthesis",
                iconEmoji = "🔗",
                summary = "Combine separate family trees with distant relatives without fear of data loss. Learn how the 3 bridge types and Smart Duplicate Deduplication reconcile overlapping relatives cleanly.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "The 4-Mode Merge Portal & Smart Deduplication",
                        paragraphs = listOf(
                            "Step 1: Choose two branches you own or link externally via Merge Code.",
                            "Step 2: Pick Anchor Members from both branches and run a dry-run preview simulation.",
                            "Step 3: Choose from 4 Bridge Modes (Spouse, Parent-Child, Shared Ancestor, or Sibling Lineage) with snapshot rollback safety.",
                            "Smart Duplicate Deduplication: Automatically reconciles overlapping members across both trees (matching name, birth year, gender, and suffix) without corrupting parental links."
                        )
                    ),
                    ModuleSection(
                        heading = "The 4 Bridge Types Explained",
                        paragraphs = listOf(
                            "1. Spouse Bridge: Connects two trees through a valid marriage (checking minimum age 18 and Legal Separation Art. 63(1)).",
                            "2. Parent-Child Bridge: Links an offshoot branch to a biological parent or ancestor.",
                            "3. Shared Ancestor Bridge: Merges two branches that trace back to the same recorded forebear.",
                            "4. Sibling Lineage Bridge: Connects brothers and sisters sharing recorded parental roots."
                        )
                    ),
                    ModuleSection(
                        heading = "The Zero-Risk Master Tree C Guarantee",
                        paragraphs = listOf(
                            "Tree A and Tree B remain 100% read-only throughout the merge process. KinTrace synthesizes the combined lineage safely and requires Owner or Editor permissions to commit."
                        )
                    )
                ),
                deepLinkTarget = "MergeBranchesActivity",
                deepLinkActionText = "Open Branch Merging Portal"
            ),

            KinAcademyModule(
                id = 6,
                title = "Privacy Switches & Family Safety",
                category = "Security & Legal",
                tagline = "Hide living birthdays, keep private notes safe, and control who can edit",
                iconEmoji = "🛡️",
                summary = "Keep sensitive family details safe and follow Philippine data privacy rules (RA 10173). Learn how hiding living birthdays, locking private notes, and setting Viewer or Editor roles protect your family.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Protecting Living Relatives (RA 10173)",
                        paragraphs = listOf(
                            "Passed Ancestors: Historical dates for passed ancestors remain open so families can remember their roots.",
                            "Living Relatives: Exact birth dates and personal notes for living relatives can be hidden automatically across every screen."
                        )
                    ),
                    ModuleSection(
                        heading = "Real-Time Privacy Switches",
                        paragraphs = listOf(
                            "1. Private Tree Switch: Limits who can open your tree strictly to relatives you invited.",
                            "2. Hide Living Birthdays: Replaces exact living birth dates with 'Date Protected' across Records, Trace, Reports, and Exports.",
                            "3. Hide Private Notes: Hides sensitive personal notes from viewers and guests.",
                            "4. Hide Cause of Death: Keeps sensitive medical details hidden from non-owners.",
                            "5. 6-Digit Vault PIN & 30-Day Tree Recovery: Guard sensitive owner controls and let owners restore deleted trees within 30 days."
                        )
                    ),
                    ModuleSection(
                        heading = "Tree Roles & Permissions",
                        paragraphs = listOf(
                            "Owner: Full control over privacy switches, member roles, invites, and tree deletion.",
                            "Editor: Allowed to add, edit, merge, and connect relatives in the tree.",
                            "Viewer: Read-only access to view charts and trace relationships without editing records."
                        )
                    )
                ),
                deepLinkTarget = "PrivacyControlsActivity",
                deepLinkActionText = "Configure Privacy Controls"
            ),

            KinAcademyModule(
                id = 7,
                title = "Tree Health & Philippine Marriage Rules",
                category = "Validation & Law",
                tagline = "Family Code Articles 37 & 38, 18+ marriage age checks, parent-child gaps, and loop safety",
                iconEmoji = "⚖️",
                summary = "Keep your family tree accurate and aligned with Philippine rules. KinTrace checks for closely related marriages blocked by law, underage wedding dates, impossible parent ages, and circular links.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Running the Tree Health Check",
                        paragraphs = listOf(
                            "KinTrace automatically scans your family records:",
                            "Red Alerts: Serious rule issues, circular parent-child loops, or a child listed older than their parent.",
                            "Amber Notes: Missing birth years, unlinked branches, or unusual parent age warnings."
                        )
                    ),
                    ModuleSection(
                        heading = "Philippine Family Code & 18+ Age Checks",
                        paragraphs = listOf(
                            "Article 37 (Straight Line & Siblings): Marriage between parents/grandparents and children/grandchildren, or between full or half siblings, is strictly not allowed.",
                            "Article 38 (Side Branches up to 4 Steps): Marriage between blood uncles/aunts and nieces/nephews (3 steps) or first cousins / pinsan buo (4 steps) is strictly not allowed.",
                            "RA 11596 (18+ Minimum Age): Checks that both partners were at least 18 years old on their marriage date and living when married.",
                            "Note: Checks follow the Family Code of the Philippines (EO 209), while recognizing PD 1083 for Muslim Filipino records."
                        )
                    ),
                    ModuleSection(
                        heading = "Built-In Family Tree Safety Checks",
                        paragraphs = listOf(
                            "Parent-Child Age Checks: Ensures parents are at least 12 years older than their child and checks realistic parent ages at birth.",
                            "Cycle / Loop Prevention: Detects and blocks circular ancestry loops or parent-sibling contradictions."
                        )
                    )
                ),
                deepLinkTarget = "TreeAuditActivity",
                deepLinkActionText = "Run Tree Health Audit"
            ),

            KinAcademyModule(
                id = 8,
                title = "Tree Export & Reunion Heritage",
                category = "Export & Archival",
                tagline = "5 export formats: PDF Books, HD PNG Charts, Fan Chart Posters, CSV & GEDCOM",
                iconEmoji = "📤",
                summary = "Save keepsake printable charts and structured archives across five export formats for reunions or backup.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "5 Supported Export Formats",
                        paragraphs = listOf(
                            "1. High-Resolution Vector PDF: Multi-page printable book and pedigree summary.",
                            "2. High-Definition Chart Image (PNG): Sharp visual diagram for digital sharing or printing.",
                            "3. Circular Fan Chart Poster: Concentric multi-generation wheel poster highlighting ancestors.",
                            "4. CSV Data Spreadsheet: Full roster with dates, places, and family links.",
                            "5. GEDCOM 5.5.1 / 7.0: Universal genealogy exchange file."
                        )
                    ),
                    ModuleSection(
                        heading = "Export Customization & Privacy Masking",
                        paragraphs = listOf(
                            "Generation Depth Filter: Restrict exports to 3, 4, or full clan generations.",
                            "Living Member Privacy Masking: Automatically redacts living relatives' exact birthdates in exported files when enabled."
                        )
                    )
                ),
                deepLinkTarget = "ExportTreeActivity",
                deepLinkActionText = "Export Family Tree"
            ),

            KinAcademyModule(
                id = 9,
                title = "Clan Analytics & Profile Completeness",
                category = "Analytics",
                tagline = "Profile Completeness Scorecard (0–100%), generational depth, gender balance, and longevity",
                iconEmoji = "📊",
                summary = "Discover deep insights into your family's demographic history and data health. Track your Clan Profile Completeness Scorecard, generational depth, gender distribution ratios, and ancestral longevity.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Data Quality & Profile Completeness Scorecard",
                        paragraphs = listOf(
                            "At the top of Clan Insights, the Profile Completeness Scorecard (0%–100%) evaluates every member in your tree across 6 core biographical fields: First Name, Last Name, Gender, Birth Date, Biological Parent Links, and Biography.",
                            "Scores of 80%+ earn an 'Excellent Profile Completeness' badge, 50%–79% indicate 'Moderate Profile Completeness', and below 50% highlight branches that need additional research."
                        )
                    ),
                    ModuleSection(
                        heading = "Demographic, Generational & Activity Metrics",
                        paragraphs = listOf(
                            "Generational Depth & Gender Balance: Measures the longest unbroken ancestral line and visualizes male/female distribution across branches.",
                            "Ancestral Longevity & Activity Log: Computes average lifespan across documented generations and displays a chronological audit trail of collaborative edits."
                        )
                    )
                ),
                deepLinkTarget = "InsightsActivity",
                deepLinkActionText = "View Clan Insights"
            ),

            KinAcademyModule(
                id = 10,
                title = "Filipino Family Words (Kamag-anak)",
                category = "Culture & Glossary",
                tagline = "Everyday Filipino family terms matched to simple blood steps and marriage rules",
                iconEmoji = "🇵🇭",
                summary = "An easy-to-search Filipino family word list matching terms like Pinsan Buo, Bilas, Balae, Hipag, and Bayaw to their plain English meaning and Philippine marriage rules.",
                detailedSections = listOf(
                    ModuleSection(
                        heading = "Mother's Side & Father's Side Together",
                        paragraphs = listOf(
                            "Filipino families treat both your mother's side and father's side equally and include close in-law and godparent bonds.",
                            "KinTrace explains every traditional Filipino family word in plain everyday English alongside Philippine marriage rules."
                        )
                    )
                ),
                deepLinkTarget = null,
                deepLinkActionText = null
            )
        )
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
