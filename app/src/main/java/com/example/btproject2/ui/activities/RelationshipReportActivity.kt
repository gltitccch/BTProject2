package com.example.btproject2.ui.activities

import com.example.btproject2.utils.KinTraceAlert

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import android.content.res.ColorStateList
import com.google.android.material.button.MaterialButton
import com.example.btproject2.R
import com.example.btproject2.engine.BloodlineTracer
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.TraceResult
import com.example.btproject2.utils.PdfReportGenerator
import com.example.btproject2.utils.ThemePreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RelationshipReportActivity : AppCompatActivity() {

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = com.example.btproject2.firebase.AuthHelper()
    private val bloodlineTracer = BloodlineTracer()

    private var personAId: String = ""
    private var personBId: String = ""
    private var treeId: String = ""
    private var currentResult: TraceResult? = null
    private var treeName: String = "Family Tree"
    private var isViewer: Boolean = false
    private var treePrivacy = com.example.btproject2.models.PrivacySettings()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_relationship_report)

        personAId = intent.getStringExtra("personAId") ?: ""
        personBId = intent.getStringExtra("personBId") ?: ""
        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)

        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }

        if (personAId.isEmpty() || personBId.isEmpty()) {
            KinTraceAlert.show(this, "Invalid report parameters")
            finish()
            return
        }

        // Action Buttons
        findViewById<TextView>(R.id.btnShareText)?.setOnClickListener { shareReportText() }
        findViewById<TextView>(R.id.btnShareTextBottom)?.setOnClickListener { shareReportText() }
        findViewById<TextView>(R.id.btnExportPdf)?.setOnClickListener { generateAndOpenPdf() }
        findViewById<TextView>(R.id.btnSavePrintPdfBottom)?.setOnClickListener { generateAndOpenPdf() }

        findViewById<TextView>(R.id.btnQuickAssistReport)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.newInstance(
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.RELATIONSHIP_REPORT
            ).show(supportFragmentManager, "QuickAssistReport")
        }

        findViewById<TextView>(R.id.btnOpenVisualPath)?.setOnClickListener {
            val intent = Intent(this, RelationshipPathActivity::class.java).apply {
                putExtra("personAId", personAId)
                putExtra("personBId", personBId)
                putExtra("TREE_ID", treeId)
                putExtra("treeId", treeId)
            }
            startActivity(intent)
        }

        findViewById<View>(R.id.btnViewTraceOnTree)?.setOnClickListener {
            val r = currentResult
            if (r != null && r.isRelated) {
                val pathIds = ArrayList<String>()
                pathIds.addAll(r.pathFromA.map { it.id })
                r.commonAncestors.forEach { pathIds.add(it.id) }
                r.commonAncestor?.id?.let { if (!pathIds.contains(it)) pathIds.add(it) }
                pathIds.addAll(r.pathFromB.map { it.id })

                val mrcaIdList = ArrayList<String>()
                r.commonAncestors.forEach { mrcaIdList.add(it.id) }
                r.commonAncestor?.id?.let { if (!mrcaIdList.contains(it)) mrcaIdList.add(it) }
                val isAffinity = r.relationshipCategory.contains("Affinity", ignoreCase = true) ||
                    r.relationshipCategory.contains("Spousal", ignoreCase = true)

                val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
                    putExtra("highlightPersonAId", r.personA.id)
                    putExtra("highlightPersonBId", r.personB.id)
                    putExtra("mrcaId", r.commonAncestor?.id)
                    putStringArrayListExtra("mrcaIds", mrcaIdList)
                    putExtra("isAffinityTrace", isAffinity)
                    putStringArrayListExtra("highlightPathIds", pathIds)
                    putExtra("viewMode", "TRACE_HIGHLIGHT")
                    putExtra("TREE_ID", treeId)
                    putExtra("treeId", treeId)
                }
                startActivity(intent)
            } else {
                val intent = Intent(this, InteractiveTreeActivity::class.java).apply {
                    putExtra("highlightPersonAId", personAId)
                    putExtra("highlightPersonBId", personBId)
                    putExtra("viewMode", "TRACE_HIGHLIGHT")
                    putExtra("TREE_ID", treeId)
                    putExtra("treeId", treeId)
                }
                startActivity(intent)
            }
        }

        findViewById<View>(R.id.cardReferenceSupport)?.setOnClickListener {
            startActivity(Intent(this, RelationshipTypesActivity::class.java))
        }

        val isDark = ThemePreferences.isDarkTheme(this)
        val density = resources.displayMetrics.density
        (findViewById<View>(R.id.btnViewTraceOnTree) as? MaterialButton)?.let { mb ->
            if (isDark) {
                mb.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#23201D"))
                mb.strokeColor = ColorStateList.valueOf(Color.parseColor("#D98A4E"))
                mb.strokeWidth = (1.5f * density).toInt()
                mb.cornerRadius = (24 * density).toInt()
                mb.setTextColor(Color.parseColor("#D98A4E"))
            } else {
                mb.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FEF3C7"))
                mb.strokeColor = ColorStateList.valueOf(Color.parseColor("#B45309"))
                mb.strokeWidth = (1.5f * density).toInt()
                mb.cornerRadius = (24 * density).toInt()
                mb.setTextColor(Color.parseColor("#B45309"))
            }
        }

        loadReportData()
    }

    private fun loadReportData() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.getTree(treeId,
            onSuccess = { tree ->
                if (tree != null) {
                    if (tree.name.isNotEmpty()) {
                        treeName = tree.name
                        val timestamp = SimpleDateFormat("MMMM dd, yyyy 'at' hh:mm a", Locale.getDefault()).format(Date())
                        findViewById<TextView>(R.id.tvCertDetails)?.text = "Tree: $treeName • Certified on $timestamp"
                    }
                    if (tree.isOwnedBy(uid)) {
                        isViewer = false
                        currentResult?.let { displayReport(it) }
                    } else {
                        firestoreHelper.getUserMembership(uid, treeId,
                            onSuccess = { member ->
                                isViewer = !member?.role.equals("Editor", ignoreCase = true)
                                currentResult?.let { displayReport(it) }
                            },
                            onFailure = {
                                isViewer = true
                                currentResult?.let { displayReport(it) }
                            }
                        )
                    }
                }
            },
            onFailure = { /* fallback to default */ }
        )

        firestoreHelper.getPrivacySettings(treeId,
            onSuccess = { settings ->
                treePrivacy = settings
                currentResult?.let { displayReport(it) }
            },
            onFailure = {}
        )

        firestoreHelper.loadEntireTree(treeId,
            onSuccess = { personMap ->
                val result = bloodlineTracer.trace(personAId, personBId, personMap)
                currentResult = result
                displayReport(result)
            },
            onFailure = { error ->
                KinTraceAlert.show(this, "Failed to generate report: ${error.message}")
            }
        )
    }

    private fun styleGenderAvatar(tv: TextView?, person: com.example.btproject2.models.Person) {
        if (tv == null) return
        com.example.btproject2.utils.GenderMedallionPalette.bindAvatarMedallion(
            context = this,
            textView = tv,
            photoView = null,
            person = person,
            initialsFallback = "?",
            sizeDp = 48,
            strokeDp = 2.4f
        )
    }

    private fun formatVitalAndBirthLine(p: com.example.btproject2.models.Person): String {
        val role = if (isViewer) {
            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.VIEWER
        } else {
            com.example.btproject2.utils.TreePrivacyPolicyEngine.EffectiveTreeRole.EDITOR
        }
        val hideBirth = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideBirthDate(p, treePrivacy, role)
        val hideDeceased = com.example.btproject2.utils.TreePrivacyPolicyEngine.shouldHideVitalStatus(treePrivacy, role)
        val genderStr = p.gender.ifBlank { "Member" }
        val livingStr = when {
            hideDeceased -> "Protected"
            p.isLiving -> "Living"
            !hideBirth && p.deathDate.isNotEmpty() -> "Deceased (d. ${p.deathDate})"
            else -> "Deceased"
        }
        val bDate = when {
            hideBirth -> "Date Protected"
            p.birthDate.isNotEmpty() -> "b. ${p.birthDate}"
            else -> "Birthdate unrecorded"
        }
        return "$genderStr • $livingStr\n$bDate"
    }

    private fun displayReport(result: TraceResult) {
        val pA = result.personA
        val pB = result.personB

        // 1. Header & Certificate
        val timestamp = SimpleDateFormat("MMMM dd, yyyy 'at' hh:mm a", Locale.getDefault()).format(Date())
        findViewById<TextView>(R.id.tvCertDetails)?.text = "Tree: $treeName • Certified on $timestamp"

        // 2. Person A
        val initA = "${pA.firstName.firstOrNull() ?: ""}${pA.lastName.firstOrNull() ?: ""}".uppercase()
        findViewById<TextView>(R.id.tvAvatarA)?.apply {
            text = initA
            styleGenderAvatar(this, pA)
        }
        findViewById<TextView>(R.id.tvNameA)?.text = "${pA.firstName} ${pA.lastName}".trim()
        findViewById<TextView>(R.id.tvDetailsA)?.text = formatVitalAndBirthLine(pA)

        // 3. Person B
        val initB = "${pB.firstName.firstOrNull() ?: ""}${pB.lastName.firstOrNull() ?: ""}".uppercase()
        findViewById<TextView>(R.id.tvAvatarB)?.apply {
            text = initB
            styleGenderAvatar(this, pB)
        }
        findViewById<TextView>(R.id.tvNameB)?.text = "${pB.firstName} ${pB.lastName}".trim()
        findViewById<TextView>(R.id.tvDetailsB)?.text = formatVitalAndBirthLine(pB)

        // Steps summary
        val isActiveSpouse = result.legalStatus == "Active Legal Marriage"
        val totalSteps = result.distanceA + result.distanceB
        findViewById<TextView>(R.id.tvConnectionArrow)?.text = if (result.isRelated) "⇄" else "·"
        findViewById<TextView>(R.id.tvStepsSummary)?.text = when {
            !result.isRelated -> "Unlinked"
            isActiveSpouse -> "1 step"
            totalSteps > 0 -> "$totalSteps step${if (totalSteps == 1) "" else "s"}"
            else -> "Direct"
        }

        // 4. Consanguinity Degree Hero
        val tvDegreePill = findViewById<TextView>(R.id.tvDegreePill)
        val tvRelTitle = findViewById<TextView>(R.id.tvRelationshipTitle)
        val tvConsanguinityDetails = findViewById<TextView>(R.id.tvConsanguinityDetails)

        if (result.degreeOfConsanguinity > 0) {
            tvDegreePill.text = "${result.degreeOfConsanguinity}${getOrdinal(result.degreeOfConsanguinity)} Degree"
        } else {
            tvDegreePill.text = if (!result.isRelated) "Unconnected" else result.relationshipCategory
        }
        tvRelTitle.text = when {
            result.bloodlineSubtype.isBlank() || result.relationshipCategory != "Collateral" ->
                result.relationshipType
            result.relationshipType.equals("First Cousins", ignoreCase = true) &&
                result.bloodlineSubtype.contains("Cousin", ignoreCase = true) ->
                result.bloodlineSubtype
            result.relationshipType.equals("Uncle/Aunt and Niece/Nephew", ignoreCase = true) &&
                result.bloodlineSubtype.isNotBlank() ->
                result.bloodlineSubtype
            result.bloodlineSubtype.startsWith(result.relationshipType, ignoreCase = true) ->
                result.bloodlineSubtype
            result.relationshipType.contains(result.bloodlineSubtype, ignoreCase = true) ->
                result.relationshipType
            else ->
                "${result.relationshipType} (${result.bloodlineSubtype})"
        }
        val isAffinity = result.relationshipCategory.contains("Affinity", ignoreCase = true) ||
            result.relationshipCategory.contains("Spousal", ignoreCase = true)
        val subtypeDetail = if (result.bloodlineSubtype.isNotBlank()) " • ${result.bloodlineSubtype}" else ""
        val bloodPctStr = if (result.isBiologicalBloodRelated && result.sharedBloodPercentage > 0.0) {
            String.format(Locale.US, "%.2f%% Shared Blood", result.sharedBloodPercentage)
                .replace(".00%", "%")
                .replace(Regex("(\\.\\d)0%"), "$1%")
        } else {
            "0% Shared Blood"
        }
        val bioFlag = if (pA.isVerifiedConsanguineousBirth || pB.isVerifiedConsanguineousBirth ||
            result.inspectedNodes.any { it.person.isVerifiedConsanguineousBirth }
        ) " • Verified Biological · Not Married" else ""
        tvConsanguinityDetails.text = when {
            !result.isRelated -> "$bloodPctStr • ${result.confidenceScore}% Conf.$bioFlag"
            !result.isBiologicalBloodRelated -> "${result.relationshipCategory}$subtypeDetail • $bloodPctStr • ${result.confidenceScore}% Conf.$bioFlag"
            else -> {
                val sidePart = if (result.lineageSide.isNotBlank()) " (${result.lineageSide})" else ""
                "${result.relationshipCategory} Line$subtypeDetail • ${result.degreeOfConsanguinity}${getOrdinal(result.degreeOfConsanguinity)} Civil Degree • $bloodPctStr$sidePart • ${result.confidenceScore}% Conf.$bioFlag"
            }
        }

        // 5. Marriage & Legal Verdict (Unified with Bloodline Tracer)
        val tvLegalBadge = findViewById<TextView>(R.id.tvLegalBadge)
        val tvLegalTitle = findViewById<TextView>(R.id.tvLegalTitle)
        val tvLegalDesc = findViewById<TextView>(R.id.tvLegalDescription)
        val tvLegalArticle = findViewById<TextView>(R.id.tvLegalArticle)

        val naturalSummary = if (result.isBiologicalBloodRelated) {
            com.example.btproject2.engine.RelationshipExplainer.buildNaturalSummary(result)
        } else null

        val deg = result.degreeOfConsanguinity
        val ord = getOrdinal(deg)
        when {
            result.isBiologicalBloodRelated && deg in 1..4 -> {
                tvLegalBadge.text = "CLOSE BLOOD · MARRIAGE NOT ALLOWED ($deg°)"
                tvLegalBadge.setBackgroundResource(R.drawable.badge_pill_dark)
                tvLegalBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.danger))
                tvLegalTitle.text = naturalSummary?.lawTitle ?: "Close Blood Relatives ($deg$ord Degree) — Marriage Not Allowed"
                tvLegalDesc.text = naturalSummary?.lawDescription ?: result.legalDescription
                tvLegalArticle.text = if (result.secondaryRelationships.isNotEmpty()) {
                    "Civil Code Arts. 963–966 · Family Code Art. 37 & ${result.secondaryRelationships.joinToString(", ") { it.legalArticle }}"
                } else {
                    naturalSummary?.lawReference ?: "Family Code Arts. 37–38 · Civil Code Arts. 963–966"
                }
            }
            result.isBiologicalBloodRelated && deg > 4 && result.relationshipCategory.equals("Lineal", ignoreCase = true) -> {
                tvLegalBadge.text = "DIRECT BLOODLINE · MARRIAGE NOT ALLOWED ($deg°)"
                tvLegalBadge.setBackgroundResource(R.drawable.badge_pill_dark)
                tvLegalBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.danger))
                tvLegalTitle.text = "Direct Ancestors & Descendants ($deg$ord Degree) — Can Never Marry"
                tvLegalDesc.text = "Even beyond the 4th degree, ${pA.firstName} and ${pB.firstName} are directly connected up or down the same bloodline. Under Philippine law, marriage between direct ancestors and descendants at any degree is strictly not allowed."
                tvLegalArticle.text = "Family Code Art. 37(1) · Civil Code Arts. 963–966"
            }
            result.isBiologicalBloodRelated && deg > 4 -> {
                val blockingSec = result.secondaryRelationships.filter { it.isMarriageProhibited }
                val blockingTag = blockingSec.joinToString(" & ") {
                    it.legalArticle.replace("Family Code", "", ignoreCase = true).trim()
                }.ifBlank { "Civil Law" }
                tvLegalBadge.text = if (result.isMarriageProhibited && blockingSec.isNotEmpty()) {
                    "BLOCKED BY CIVIL LAW (${blockingTag.uppercase(Locale.US)})"
                } else {
                    "BEYOND 4TH DEGREE ($deg°)"
                }
                tvLegalBadge.setBackgroundResource(R.drawable.badge_pill_dark)
                tvLegalBadge.setTextColor(
                    androidx.core.content.ContextCompat.getColor(
                        this,
                        if (result.isMarriageProhibited && blockingSec.isNotEmpty()) R.color.danger else R.color.gold_accent
                    )
                )
                tvLegalTitle.text = if (result.isMarriageProhibited && blockingSec.isNotEmpty()) {
                    "Extended Bloodline ($deg$ord Degree) — Marriage Blocked ($blockingTag)"
                } else {
                    "Beyond 4th Degree of Consanguinity ($deg$ord Degree)"
                }
                tvLegalDesc.text = if (result.isMarriageProhibited && blockingSec.isNotEmpty()) {
                    val secFirst = blockingSec.first()
                    "${pA.firstName} and ${pB.firstName} share a distant ancestor ($deg$ord Civil Degree), AND hold a separate legal status that blocks marriage: ${secFirst.explanation}"
                } else {
                    naturalSummary?.lawDescription ?: "${pA.firstName} and ${pB.firstName} are $deg$ord civil degree blood relatives, placing them outside the 4th-degree close-family marriage limit."
                }
                tvLegalArticle.text = if (result.isMarriageProhibited && blockingSec.isNotEmpty()) {
                    "Civil Code Arts. 963–966 · Family Code ${blockingSec.joinToString(", ") { it.legalArticle }}"
                } else {
                    "Extended Clan Lineage • Beyond 4th Civil Degree Limit (Articles 963–966)"
                }
            }
            result.isRelated -> {
                if (isActiveSpouse) {
                    tvLegalBadge.text = "ACTIVE MARRIAGE · 0% BLOOD"
                    tvLegalBadge.setBackgroundResource(R.drawable.badge_pill_dark)
                    tvLegalBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.gold_accent))
                    tvLegalTitle.text = "Already Legally Married to Each Other"
                    tvLegalDesc.text = result.legalDescription
                    tvLegalArticle.text = "Legal Basis: Philippine Family Code (${result.legalArticle})"
                } else if (result.isMarriageProhibited) {
                    tvLegalBadge.text = "MARRIAGE NOT ALLOWED · LEGAL RULE"
                    tvLegalBadge.setBackgroundResource(R.drawable.badge_pill_dark)
                    tvLegalBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.danger))
                    tvLegalTitle.text = "${result.relationshipType} — Marriage Not Allowed"
                    tvLegalDesc.text = result.legalDescription
                    tvLegalArticle.text = "Legal Basis: ${result.legalArticle}"
                } else {
                    tvLegalBadge.text = "NO BIOLOGICAL BLOODLINE (0%)"
                    tvLegalBadge.setBackgroundResource(R.drawable.bg_legal_valid_pill)
                    tvLegalBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.status_mint_text))
                    tvLegalTitle.text = "${result.relationshipType} (${result.relationshipCategory} Connection)"
                    tvLegalDesc.text = result.legalDescription.ifBlank {
                        "${pA.firstName} and ${pB.firstName} are connected through ${result.relationshipCategory.lowercase()} family ties (${result.relationshipType}) with 0% biological blood."
                    }
                    tvLegalArticle.text = "Family Record Connection • ${result.legalArticle}"
                }
            }
            else -> {
                tvLegalBadge.text = "UNCONNECTED"
                tvLegalBadge.setBackgroundResource(R.drawable.badge_pill_dark)
                tvLegalBadge.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary))
                tvLegalTitle.text = "No Shared Blood or Marriage Path Found"
                tvLegalDesc.text = result.disconnectedBranchNote.ifBlank {
                    "No shared ancestor or marriage link currently connects ${pA.firstName} and ${pB.firstName} in this family tree."
                }
                tvLegalArticle.text = "Scope Check: 0 Shared Ancestors Detected"
            }
        }

        // Guardrail 4 (Direction 1 Dual-Ledger Hairline): Legal / Civil Role (strictly GONE for pure bloodlines)
        val layoutSecondaryLegalRoles = findViewById<LinearLayout>(R.id.layoutSecondaryLegalRoles)
        val tvSecondaryMarriageOverride = findViewById<TextView>(R.id.tvSecondaryMarriageOverride)
        val containerSecondaryLegalRows = findViewById<LinearLayout>(R.id.containerSecondaryLegalRows)
        if (layoutSecondaryLegalRoles != null && containerSecondaryLegalRows != null) {
            containerSecondaryLegalRows.removeAllViews()
            if (result.secondaryRelationships.isEmpty()) {
                layoutSecondaryLegalRoles.visibility = View.GONE
            } else {
                layoutSecondaryLegalRoles.visibility = View.VISIBLE
                val blockingSec = result.secondaryRelationships.filter { it.isMarriageProhibited }
                val anyBlocking = blockingSec.isNotEmpty() || result.isMarriageProhibited
                if (tvSecondaryMarriageOverride != null) {
                    if (anyBlocking) {
                        val artSummary = blockingSec.joinToString(" · ") {
                            it.legalArticle.replace("Family Code", "", ignoreCase = true).trim()
                        }.ifBlank { "CIVIL LAW" }.uppercase(Locale.US)
                        tvSecondaryMarriageOverride.visibility = View.VISIBLE
                        tvSecondaryMarriageOverride.text = "MARRIAGE NOT ALLOWED ($artSummary)"
                        tvSecondaryMarriageOverride.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.danger))
                    } else {
                        tvSecondaryMarriageOverride.visibility = View.GONE
                    }
                }
                val density = resources.displayMetrics.density
                result.secondaryRelationships.forEachIndexed { idx, sec ->
                    if (idx > 0) {
                        val div = View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                (1 * density).toInt().coerceAtLeast(1)
                            ).apply {
                                topMargin = (8 * density).toInt()
                                bottomMargin = (8 * density).toInt()
                            }
                            setBackgroundColor(androidx.core.content.ContextCompat.getColor(this@RelationshipReportActivity, R.color.card_border_subtle))
                        }
                        containerSecondaryLegalRows.addView(div)
                    }
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(TextView(this@RelationshipReportActivity).apply {
                            text = if ((sec.legalArticle.isNotBlank() && sec.legalArticle != "N/A")) "${sec.relationshipLabel} · ${sec.legalArticle}" else sec.relationshipLabel
                            textSize = 13.5f
                            setTypeface(null, android.graphics.Typeface.BOLD)
                            setTextColor(androidx.core.content.ContextCompat.getColor(this@RelationshipReportActivity, R.color.gold_accent))
                        })
                        addView(TextView(this@RelationshipReportActivity).apply {
                            text = sec.explanation
                            textSize = 12.5f
                            setLineSpacing(0f, 1.25f)
                            setTextColor(androidx.core.content.ContextCompat.getColor(this@RelationshipReportActivity, R.color.text_secondary))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = (3 * density).toInt() }
                        })
                    }
                    containerSecondaryLegalRows.addView(row)
                }
            }
        }

        // 6. Closest Shared Ancestor or Connecting Family Member (no MRCA jargon)
        val tvMrcaSectionTitle = findViewById<TextView?>(R.id.tvMrcaSectionTitle)
        val tvMrcaName = findViewById<TextView>(R.id.tvMrcaName)
        val tvMrcaGen = findViewById<TextView>(R.id.tvMrcaGenerations)
        if (result.isBiologicalBloodRelated && result.commonAncestor != null) {
            tvMrcaSectionTitle?.text = "CLOSEST SHARED ANCESTOR"
            tvMrcaName.text = "★ ${result.commonAncestorDisplayName}"
            val genWordA = if (result.distanceA == 1) "generation" else "generations"
            val genWordB = if (result.distanceB == 1) "generation" else "generations"
            tvMrcaGen.text = "${result.distanceA} $genWordA from ${pA.firstName} • ${result.distanceB} $genWordB from ${pB.firstName} (Sum = ${result.degreeOfConsanguinity}°)"
        } else if (isAffinity && result.commonAncestor != null) {
            val ca = result.commonAncestor
            tvMrcaSectionTitle?.text = "CONNECTING FAMILY MEMBER"
            tvMrcaName.text = "${ca.firstName} ${ca.lastName} (Marriage Link)".trim()
            val stepWordA = if (result.distanceA == 1) "step" else "steps"
            val stepWordB = if (result.distanceB == 1) "step" else "steps"
            tvMrcaGen.text = "${result.distanceA} $stepWordA from ${pA.firstName} • ${result.distanceB} $stepWordB from ${pB.firstName} (0% Biological Blood)"
        } else if (!result.isBiologicalBloodRelated && result.commonAncestor != null) {
            val ca = result.commonAncestor
            tvMrcaSectionTitle?.text = "CONNECTING FAMILY MEMBER"
            tvMrcaName.text = "${ca.firstName} ${ca.lastName}".trim()
            val stepWordA = if (result.distanceA == 1) "step" else "steps"
            val stepWordB = if (result.distanceB == 1) "step" else "steps"
            tvMrcaGen.text = "${result.distanceA} $stepWordA from ${pA.firstName} • ${result.distanceB} $stepWordB from ${pB.firstName} (0% Biological Blood)"
        } else {
            tvMrcaSectionTitle?.text = if (result.isRelated) "FAMILY CONNECTION" else "ANCESTOR CHECK"
            tvMrcaName.text = "No Shared Biological Ancestor"
            tvMrcaGen.text = if (result.isRelated) {
                "0% biological blood link (connected via marriage or legal family record)."
            } else {
                "No shared ancestor or marriage currently links these two members."
            }
        }

        // 7. Natural Language Explanation + Metrics Summary (Unified with Generation Explorer)
        val enrichedExplanation = buildString {
            if (naturalSummary != null) {
                append(naturalSummary.twoWayRole)
                append("\n\n")
                append(naturalSummary.plainStory)
            } else {
                append(result.explanation)
            }
            if (result.compoundRoles.isNotEmpty()) {
                append("\n\nCombined Family Paths: ${result.compoundRoles.joinToString(" + ")}")
            }
            if (result.confidenceSummary.isNotBlank()) {
                append("\n\nTree Confidence (${result.confidenceScore}%): ${result.confidenceSummary}")
            }
            if (result.missingParentHints.isNotEmpty()) {
                result.missingParentHints.take(3).forEach { append("\n• $it") }
            }
            if (bioFlag.isNotBlank()) {
                append("\n\nNote: At least one recorded child in this path is flagged \"Verified Biological · Not Married\" (biological parent-child link documented without any marriage link).")
            }
        }
        findViewById<TextView>(R.id.tvNarrativeExplanation)?.text = enrichedExplanation

        // 8. Descent Path Ladder
        val tvPathLadder = findViewById<TextView>(R.id.tvPathLadderText)
        val hideDeceased = isViewer && treePrivacy.hideDeceasedStatus
        fun deceasedMark(p: com.example.btproject2.models.Person): String =
            if (!p.isLiving && !hideDeceased) " (†)" else ""
        val pathAStr = result.pathFromA.joinToString(" ➔ ") { it.firstName + deceasedMark(it) }
        val pathBStr = result.pathFromB.joinToString(" ➔ ") { it.firstName + deceasedMark(it) }
        val mrcaLabel = when {
            result.isBiologicalBloodRelated && result.commonAncestors.size >= 2 ->
                "★ " + result.commonAncestors.joinToString(" & ") { it.firstName + deceasedMark(it) }
            result.isBiologicalBloodRelated && result.commonAncestor != null ->
                "★ ${result.commonAncestor.firstName}" + deceasedMark(result.commonAncestor)
            isAffinity && result.commonAncestor != null ->
                "${result.commonAncestor.firstName} (Marriage Link)"
            else -> "Direct / Non-Biological Link"
        }

        if (result.pathFromA.isNotEmpty() || result.pathFromB.isNotEmpty()) {
            tvPathLadder.text = "Path from A: $pathAStr\nJunction: $mrcaLabel\nPath to B: $pathBStr"
        } else {
            tvPathLadder.text = "${pA.firstName} and ${pB.firstName} (Direct non-biological or unconnected evaluation)"
        }
    }

    private fun shareReportText() {
        val r = currentResult ?: return
        val pA = r.personA
        val pB = r.personB
        val deg = r.degreeOfConsanguinity
        val ord = getOrdinal(deg)
        val scopeLabel = when {
            r.isBiologicalBloodRelated && deg in 1..4 -> "WITHIN 4TH DEGREE — MARRIAGE NOT ALLOWED ($deg$ord Degree)"
            r.isBiologicalBloodRelated && deg > 4 && r.relationshipCategory.equals("Lineal", true) ->
                "DIRECT BLOODLINE — MARRIAGE NOT ALLOWED ($deg$ord Degree, Art. 37(1))"
            r.isBiologicalBloodRelated && deg > 4 -> "BEYOND 4TH DEGREE OF CONSANGUINITY ($deg$ord Degree)"
            r.legalStatus == "Active Legal Marriage" -> "ACTIVE LEGAL MARRIAGE (0% Blood)"
            r.isRelated -> "${r.relationshipType.uppercase()} (${if (r.isMarriageProhibited) "Marriage Not Allowed" else "0% Blood"})"
            else -> "NO SHARED BLOODLINE DETECTED"
        }

        val shareContent = buildString {
            appendLine("═══════════════════════════════════════════════")
            appendLine("       KINTRACE BLOODLINE TRACING REPORT       ")
            appendLine("═══════════════════════════════════════════════")
            appendLine("• Subjects: ${pA.firstName} ${pA.lastName} & ${pB.firstName} ${pB.lastName}")
            appendLine("• Relationship: ${r.relationshipType}")
            appendLine("• Shared Biological Blood: ${String.format(Locale.US, "%.2f", r.sharedBloodPercentage)}%")
            if (deg > 0) {
                appendLine("• Civil Degree: ${deg}${ord} Civil Degree (Roman Method)")
            }
            appendLine("• Marriage & Kinship Scope: $scopeLabel")
            appendLine("• Line: ${r.relationshipCategory} Line • Tree Confidence: ${r.confidenceScore}%")
            if (r.secondaryRelationships.isNotEmpty()) {
                appendLine("• Legal / Civil Roles: ${r.secondaryRelationships.joinToString("; ") { "${it.relationshipLabel} (${it.legalArticle})" }}")
                if (r.isMarriageProhibited) {
                    appendLine("• Civil Marriage Status: ${r.legalStatus}")
                }
            }
            if (pA.isVerifiedConsanguineousBirth || pB.isVerifiedConsanguineousBirth || r.inspectedNodes.any { it.person.isVerifiedConsanguineousBirth }) {
                appendLine("• Verification Tag: Verified Biological · Not Married")
            }
            if (r.isBiologicalBloodRelated && r.commonAncestor != null) {
                appendLine("• Closest Shared Ancestor(s): ★ ${r.commonAncestorDisplayName}")
                appendLine("• Generational Steps: ${r.distanceA} from ${pA.firstName}, ${r.distanceB} from ${pB.firstName}")
            }
            appendLine("───────────────────────────────────────────────")
            appendLine("STEP-BY-STEP EXPLANATION:")
            appendLine(r.explanation)
            appendLine("═══════════════════════════════════════════════")
            appendLine("Generated by KinTrace — STI College Marikina Capstone")
        }

        val sendIntent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, shareContent)
            putExtra(Intent.EXTRA_SUBJECT, "KinTrace Relationship Report: ${pA.firstName} & ${pB.firstName}")
            type = "text/plain"
        }
        startActivity(Intent.createChooser(sendIntent, "Share Genealogical Report via"))
    }

    private fun generateAndOpenPdf() {
        val r = currentResult ?: return
        try {
            val (pdfFile, contentUri) = PdfReportGenerator.generateReport(
                context = this,
                result = r,
                treeName = treeName,
                privacySettings = treePrivacy,
                isViewer = isViewer
            )
            KinTraceAlert.show(this, "PDF generated: ${pdfFile.name}")

            // Open with View or Send Intent
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/pdf")
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NO_HISTORY
            }

            // Fallback chooser that also allows sharing
            val chooser = Intent.createChooser(viewIntent, "Open / Print PDF Report")
            startActivity(chooser)
        } catch (e: Exception) {
            KinTraceAlert.show(this, "Failed to generate PDF: ${e.message}")
        }
    }

    private fun getOrdinal(number: Int): String {
        return when {
            number % 100 in 11..13 -> "th"
            number % 10 == 1 -> "st"
            number % 10 == 2 -> "nd"
            number % 10 == 3 -> "rd"
            else -> "th"
        }
    }
}

