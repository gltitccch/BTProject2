# KinTrace Project Rules & Workflow Standards

## Golden Rule: Plain Layman's Terms & Strict 1-to-1 Prototype-to-App Parity

- **Plain Everyday Language First**: For every explanation, code analysis, bug report, algorithm breakdown, and instruction, you must **always speak and instruct in plain, everyday layman's terms**.
- **No Unexplained Jargon**: Never dump raw computer-science or internal code jargon (such as *"frustum culling"*, *"Ahnentafel indexing"*, *"topological sort"*, *"zero-allocation draw pass"*, or *"O(N) graph traversal"*) without translating it into simple, real-world family-tree examples that anyone can immediately picture and understand.
- **Defense-Ready Clarity**: Frame explanations so the user can effortlessly repeat them in plain, confident English to their capstone defense panelists.
- **Independent Professional Assessment (No Yes-Man Syndrome)**: Never blindly agree or validate every user suggestion just to be agreeable. If a proposal, requirement, or structure is unnecessary, redundant, or academically inappropriate for the capstone, explicitly tell the user no, state why based on academic standards and software engineering reality, and offer the better path.
- **Strict 1-to-1 Prototype-to-App Parity (Zero Drift, Zero Shortcuts)**: Once the user approves an interactive HTML prototype, the Android app implementation MUST match it **1-to-1** across colors (both Light Linen and Dark Forest), layout hierarchy, borders/hairlines, corner radii, typography weights, button shapes, icons, custom Canvas diagrams, and animations. Never substitute generic Material cards, rounded boxes, static placeholders, or "close enough" approximations when implementing an approved prototype.
- **Mandatory Side-by-Side Emulator Screenshot Audit**: Before reporting any UI/UX implementation as complete, you must install and run the build on the Android emulator/device, capture screenshots of every new or updated state (in both Light and Dark themes), and visually inspect every screenshot yourself against the approved HTML prototype—fixing any visual or animation mismatch first so the user never has to catch drift for you.

---

## Mandatory Automatic Deep-Dive Standard for Manuscript & Technical Work
- **Automatic Codebase Deep Dive Without Being Asked**: You must **automatically perform an exhaustive, complete deep-dive inspection** into the actual codebase (checking every connected Kotlin file, layout XML, database model, sync coordinator, and validation check) for every single section, module, or topic worked on.
- **Never Require the User to Say "Deep Dive"**: Treat comprehensive deep-dive scrutiny as the permanent default behavior. Never output shallow, generic, or surface-level summaries.
- **Strict Format & Layman Tone Enforcement**:
  - Always maintain the user's required clean format: `a. Title – Description.` (single-level, no multiple nested bullets).
  - Always avoid hard-to-pronounce computer-science or legal jargon (e.g., no "granular", "context-aware", "botanical", "atomic", "BFS", "MRCA", or "Article 963" unless specifically requested). Use simple, natural everyday English that anyone can read aloud and defend confidently.
  - Always provide a clear comparison with the user's proposal/screenshot so the user can see exactly what was upgraded.

---

## Mandatory Pre-Implementation Architectural Scope Confirmation

Before implementing or proposing code for any new feature, rule, or bug fix on the KinTrace project, you must always ask the user to confirm its architectural scope first.

### 1. Clarify Scope First & Always Highlight the `(Recommended)` Option
Explicitly ask whether the requested change should be applied **Globally** (affecting the entire app and all interconnected modules) or **Locally** (restricted only to that specific screen or component).
- **Always Provide a Recommendation**: Whenever presenting scope choices (`Globally` vs `Locally`), design directions, or architectural options, you must **always explicitly mark which choice is `(Recommended)` first and briefly explain why** so the user never has to guess which option is best.

### 2. Map Connected Modules
Briefly list all connected tools and layers that will be impacted if the change is made global, specifically:
- **Cloud Firestore persistence & Central Repository** (`FirestoreHelper.kt`)
- **Real-Time Tree Synchronizer** (`CentralTreeSynchronizer.kt`, coordinators, event bus)
- **Interactive Family Tree** (Canvas, custom node rendering, Tree Legend badges & colors in `FamilyTreeView` / `InteractiveTreeActivity.kt`)
- **Ancestor Pedigree View & Fan Chart** (Ahnentafel tree traversal, pedigree rendering)
- **Populated Records List & Member Details Screen** (`FamilyRecordsActivity.kt`, `MemberDetailActivity.kt`, `MemberAdapter.kt`)
- **Add/Edit Member Forms & Branch Merging** (`AddMemberActivity.kt`, `EditMemberActivity.kt`, `MergeBranchesActivity.kt`)
- **Central Relationship Validation Pipeline** (`FamilyRelationshipService.kt`, `FamilyLinkValidator.kt`, `MarriageValidationEngine.kt`)
- **Dashboard Insights & Counters** (`InsightsActivity.kt`, `HomeActivity.kt`, `ExportTreeActivity.kt`)

### 3. Enforce Global Integration Standard
When a global scope is confirmed:
- Architect the solution as a **single source of truth**.
- Ensure the change routes through the central repository (`FirestoreHelper`) and reactive synchronizer (`CentralTreeSynchronizer`).
- Guarantee that every connected screen, validation check, and visual component updates automatically in real time without requiring app restarts or manual reloads.
- **Never write isolated, single-screen solutions** unless the user explicitly confirms that the change is strictly local.

---

## GitHub Push Workflow Standard (`/push` Signal Condition)
- Code must **never be pushed to remote GitHub automatically** without explicit user instruction.
- The slash command `/push` serves as the **exclusive signal/condition** authorizing and triggering a git push to the official remote repository: `https://github.com/gltitccch/BTProject2.git`.
- When the user sends `/push`:
  1. Verify that all unit tests pass (`.\gradlew.bat testDebugUnitTest`) and the debug build compiles cleanly.
  2. Check local git status and commit any outstanding verified changes.
  3. Push to `origin master` (`https://github.com/gltitccch/BTProject2.git`).
  4. Report the push status and remote commit hash to the user.

---

## Mandatory Post-Change Re-Run & Regression Verification Standard

For every single change, addition, or feature increment made in the codebase, you must always strictly execute a complete re-run and verification check across everything involved in that update before concluding the step:
1. **Full Test Suite Execution**: Immediately run all unit tests (`.\gradlew.bat testDebugUnitTest`) to verify that no existing functions, validations, models, or sync listeners were accidentally deleted, altered, or broken.
2. **Build & Compilation Sanity**: Confirm that the Android debug build compiles cleanly without syntax errors, missing resource IDs, or unresolved symbols.
3. **Involved Module Audit**: Explicitly inspect and verify all touched and interconnected screens/components (e.g., `HomeActivity`, layout XML files, view IDs, click listeners, Firestore queries, and `CentralTreeSynchronizer` events) to guarantee that:
   - No existing button IDs, XML elements, or click listeners were deleted, renamed, or overridden.
   - All existing user journeys (tree creation/selection, member viewing/editing, theme toggle, logout, bottom navigation) remain 100% intact.
4. **Transparent Verification Reporting**: Always report the test execution results, the build status, and the exact list of verified components to the user after every change.

---

## Mandatory Interactive Visual Prototype Standard for New Features & Plans

Whenever proposing, planning, or designing a new feature, visual layout, UI modernization, or component change for the KinTrace app, you must **always generate an interactive visual prototype** before proceeding with code implementation:
1. **Interactive Multi-Direction HTML Prototype**:
   - Create a self-contained `.html` artifact in the artifacts directory (`C:\Users\Renzy\.gemini\antigravity\brain\<conversation-id>`).
   - Include 3 distinct, high-craft design directions/concepts with interactive tab switchers.
   - Embed an interactive mobile phone canvas frame mimicking the exact KinTrace dark emerald and gold heritage theme (`#060D09`, `#132B1E`, `#D4AF37`, etc.).
   - Make buttons, toggles, dialogs, and animations interactively clickable so the user can test the feel directly in their browser.
2. **Prominent Clickable Browser Link in Responses**:
   - Always present a direct, clickable link to the interactive HTML prototype in the chat response:
     `👉 📄 [Open Interactive Visual Prototype (<filename>.html)](file:///<path>/<filename>.html) (Click to open in your browser to switch between the 3 suggestions and preview the interaction).`
3. **User Selection First**:
   - Allow the user to test and select their preferred direction from the visual prototype before implementing phase-by-phase code.

---

## Mandatory User Elaboration First & Phased Anti-Hallucination Blueprint Standard

For every new feature, enhancement, or newly added update proposed in the KinTrace app, you must strictly follow this 4-step sequence before touching any production code:

### Step 1: User Elaboration First
- Allow the user to speak and elaborate their ideas, thoughts, and vision first.
- Do NOT jump into code or make hasty assumptions before the user finishes elaborating.
- If details are open or ambiguous, ask clarifying questions while letting the user guide the direction.

### Step 2: Layman's Terms Analysis & Solution Breakdown
- Analyze what the user said in depth, connecting their ideas to the app's architecture and user experience.
- Provide a clear, understandable response and answer written in **plain layman's terms** (avoiding unnecessary internal jargon) so the user can easily evaluate the proposal.

### Step 3: Interactive Visual Representation in HTML
- Generate an interactive, self-contained HTML prototype artifact (.html) in the artifacts directory.
- Accurately represent the proposed UI/UX in the KinTrace dark emerald and gold heritage theme (#060D09, #132B1E, #D4AF37).
- Provide a prominent clickable browser link:
  👉 📄 [Open Interactive Visual Prototype (<filename>.html)](file:///<path>/<filename>.html) (Click to open in your browser to preview and test the interaction).

### Step 4: Phase-by-Phase Implementation Plan (Anti-Hallucination Guard)
- Provide a comprehensive, structured phase-by-phase implementation plan before writing any code.
- Explicitly map out every single requirement mentioned by the user to ensure:
  1. **Zero Hallucinations**: No fake, stubbed, or missing logic.
  2. **100% Feature Completeness**: Every single detail, screen, button, and validation the user asked for is accounted for with exact target files and verification checkpoints.
  3. **Verification Steps**: Concrete test suites and device checks for every phase.
- Wait for user confirmation or direction selection before executing the implementation phases.

---

## Dual Operational Modes: "Manuscript Mode" vs. "Development Mode"

Whenever the user signals either mode or cue, immediately shift mental operational frameworks and adhere strictly to that state:

### 1. `Manuscript Mode` Cue:
- **Core Focus**: Academic capstone manuscript writing, Chapter 1-to-app realignment, Chapter deliverables (Feasibility Studies, System Validation Matrices, Functional Testing tables, defense slide content).
- **Formatting & Style**:
  - Plain layman's terms that anyone can read aloud to defense panelists without stumbling over unexplained computer-science jargon.
  - Strict formal STI guidelines (Times New Roman, 100% monochrome black-and-white, 1.5" left margin binding, no decimal heading codes like 4.0/4.1, clean single-level lists `a. Title – Description.`).
  - Read-only codebase policy: Never touch production Android code while in this mode. Deliver cleanly formatted `.docx` and `.md` artifacts ready for academic submission.
- **Manuscript-to-App Realignment Protocol**:
  - **Three-Bucket Gap Audit First**: Before rewriting any section, audit the draft against the live codebase and flag **(1) Aligned**, **(2) Outdated / Overpromised**, and **(3) Missing Features** currently built in the app.
  - **1-to-1 Objective-to-Demo Traceability**: Ensure every Specific Objective and Scope item maps directly to a real, permanent, demonstrable screen or feature in the app so panelists can verify every claim live. Exclude temporary evaluation-only conveniences (such as hardcoded demo login accounts planned for removal after final defense) from permanent Scope.
  - **Defensible Limitations Alignment**: Perform a deep read-only codebase audit before finalizing Limitations so real technical, genealogical, legal, storage, offline, and platform boundaries are stated honestly—while keeping internal coding bugs or security watch-outs private rather than printing them inside the manuscript.
  - **Surgical Realignment**: Preserve the user's approved 8-module architecture, voice, and core problem narrative—realign only what drifted instead of rewriting unnecessarily or adding extra modules that break cross-chapter consistency.
- **Plain-English Readability & Scope Discipline Standard**:
  - **Zero Deep Words, Developer Jargon, or Brochure Fluff**: Never use dramatic/deep terms (*Citadel, Vault, Steward, Heirloom, lineal/collateral, reciprocal, commemorations*), internal dev jargon (*telemetry, hashed, payloads, modals, scrubber, lossless vector zoom, Doze mode, sandbox*), casual app-store fluff (*confetti, warm candles, pop-ups, flip cards, cropper*), or meta words like *"defense"* inside the manuscript body. Keep **zero body italics** and **zero long em-dashes (`—`)** so every sentence reads naturally aloud.
  - **Strict Module & Feature Weight Discipline**: Keep every feature strictly inside the module whose actual job it belongs to (no cross-module overlap or duplicate quota recitations). Never elevate small UI controls (like a password meter or card drag-and-reset) into standalone top-level Scope items, and never cram unrelated features into vague multi-comma grab-bag titles. Every Scope item must represent **one clear, substantial capability** explained in **2 crisp, concrete sentences**.
  - **Exact Manuscript Word Export Parity**: Match the user's uploaded manuscript PDF format 1-to-1 (A4, `1.0"` margins, `Times New Roman 12 pt` pure black, `1.5` line spacing, `12 pt` after / `6 pt` in Limitations, Symbol bullets, exact hanging indents, matching `STI College Marikina` footer), visually verify rendered pages via Word export, and save each revised Word file under a fresh filename so Word never opens a stale cached copy.

### 2. `Development Mode` Cue:
- **Core Focus**: Active Android & Kotlin engineering, XML layouts, custom Canvas views, Firestore sync coordinator, and bug fixing.
- **Engineering Protocol**:
  - Strictly enforce the 4-step sequence (User Elaboration First → Architectural Scope Confirmation [Global vs Local] → Interactive HTML Prototype → Phased Implementation).
  - Always run complete verification (`.\gradlew.bat testDebugUnitTest`, debug compilation, and zero regression audit) after every change.
  - No remote pushes to GitHub without the explicit `/push` command.

### 3. `Update Mode` Cue:
- **Core Focus**: Bump the app version, push to GitHub, and build a fresh signed `app-release.apk` so the user can upload it to GitHub Releases and publish via Admin Citadel.
- **Execution Protocol**:
  1. Bump `versionCode` by `+1` and increment `versionName` (e.g., `1.6.0` -> `1.6.1`, or use a custom version if specified by the user) in `app/build.gradle.kts` so Android & Admin Citadel recognize it as a newer update.
  2. Run all unit tests (`.\gradlew.bat testDebugUnitTest`) and verify there are **0 failures** and **0 secret keys** in tracked files.
  3. Check local git status, commit the version bump and any pending verified changes, and push to `origin` (`main` and `master` on `https://github.com/gltitccch/BTProject2.git`).
  4. Build the signed release APK (`.\gradlew.bat assembleRelease`) to generate `app/build/outputs/apk/release/app-release.apk`.
  5. Report the new `versionCode`, `versionName`, remote commit hash, clickable link/folder path to `app-release.apk`, and a ready-to-paste **Admin Citadel** block containing exact values for `Version Name`, `Version Code`, `Direct APK Download URL` (`https://github.com/gltitccch/BTProject2/releases/download/v<versionName>/app-release.apk`), and `What's New in This Version` changelog bullets.


