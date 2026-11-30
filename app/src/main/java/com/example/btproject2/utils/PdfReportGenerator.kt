package com.example.btproject2.utils

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.models.TraceResult
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfReportGenerator {

    /**
     * Generates an official, printable A4 PDF Genealogical & Legal Relationship Report
     * styled in KinTrace's warm editorial ivory parchment, copper/gold, and sage archival look.
     */
    fun generateReport(
        context: Context,
        result: TraceResult,
        treeName: String = "Family Tree",
        privacySettings: PrivacySettings? = null,
        isViewer: Boolean = false
    ): Pair<File, Uri> {
        val pdfDocument = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = pdfDocument.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val pageWidth = 595f
        val pageHeight = 842f
        val margin = 40f
        val contentWidth = pageWidth - (margin * 2)

        // Warm Editorial Parchment Palette
        val paperIvory = Color.parseColor("#FAF7F0")
        val cardTint = Color.parseColor("#F3ECE0")
        val inkPrimary = Color.parseColor("#221B15")
        val inkSecondary = Color.parseColor("#665B4F")
        val copperAccent = Color.parseColor("#A94D0B")
        val sageAccent = Color.parseColor("#35664D")
        val sageFill = Color.parseColor("#E6F1EB")
        val copperFill = Color.parseColor("#F7E8D2")
        val borderColor = Color.parseColor("#D5C7B0")

        canvas.drawColor(paperIvory)

        val pKicker = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = copperAccent
            textSize = 9f
            typeface = Typeface.DEFAULT_BOLD
        }
        val pHeader = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            textSize = 18.5f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val pSubHeader = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSecondary
            textSize = 9.5f
        }
        val pAccentRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = copperAccent
            strokeWidth = 2.4f
            style = Paint.Style.STROKE
        }
        val pSectionTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = copperAccent
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        val pLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSecondary
            textSize = 8.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        val pValue = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            textSize = 10f
        }
        val pCardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cardTint
            style = Paint.Style.FILL
        }
        val pCardBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val pFooter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSecondary
            textSize = 8f
            textAlign = Paint.Align.CENTER
        }

        // Top editorial rule
        canvas.drawLine(margin, margin - 8f, pageWidth - margin, margin - 8f, pAccentRule)

        var curY = margin + 10f
        canvas.drawText("KINTRACE BLOODLINE TRACING & CONSANGUINITY REPORT", margin, curY, pKicker)
        curY += 18f
        canvas.drawText(treeName.ifBlank { "Family Tree" }, margin, curY, pHeader)
        curY += 14f
        val timestamp = SimpleDateFormat("MMMM dd, yyyy 'at' hh:mm a", Locale.getDefault()).format(Date())
        canvas.drawText("STI College Marikina  ·  Generated $timestamp", margin, curY, pSubHeader)
        curY += 12f
        canvas.drawLine(margin, curY, pageWidth - margin, curY, Paint().apply { color = borderColor; strokeWidth = 1f })
        curY += 18f

        // 2. Subject Summary Card
        val subjectsRect = RectF(margin, curY, pageWidth - margin, curY + 68f)
        canvas.drawRoundRect(subjectsRect, 8f, 8f, pCardBg)
        canvas.drawRoundRect(subjectsRect, 8f, 8f, pCardBorder)

        val halfCol = contentWidth / 2f
        val col1X = margin + 14f
        val col2X = margin + halfCol + 10f
        val pPersonName = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            textSize = 12f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }

        val hideLivingDetails = isViewer && (privacySettings?.protectLivingRelatives ?: true)
        val hideAllBirth = isViewer && (privacySettings?.hideBirthDates == true)
        val hideDeceased = isViewer && (privacySettings?.hideDeceasedStatus == true)
        fun formatDetails(p: com.example.btproject2.models.Person): String {
            val bStr = when {
                hideAllBirth || (p.isLiving && hideLivingDetails) || p.isPrivate -> "Date Protected"
                p.birthDate.isNotEmpty() -> "b. ${p.birthDate}"
                else -> "b. Unknown"
            }
            val vStr = when {
                hideDeceased -> "Protected"
                p.isLiving -> "Living"
                else -> "Memorial"
            }
            return "${p.gender.ifBlank { "Member" }}  ·  $bStr  ·  $vStr"
        }

        canvas.drawText("PERSON A (REFERENCE)", col1X, curY + 18f, pLabel)
        val nameA = result.personA.formalFullName.ifBlank { "${result.personA.firstName} ${result.personA.lastName}".trim() }
        canvas.drawText(nameA, col1X, curY + 35f, pPersonName)
        canvas.drawText(formatDetails(result.personA), col1X, curY + 51f, pSubHeader)

        canvas.drawText("PERSON B (RELATIVE)", col2X, curY + 18f, pLabel)
        val nameB = result.personB.formalFullName.ifBlank { "${result.personB.firstName} ${result.personB.lastName}".trim() }
        canvas.drawText(nameB, col2X, curY + 35f, pPersonName)
        canvas.drawText(formatDetails(result.personB), col2X, curY + 51f, pSubHeader)

        curY += 86f

        // 3. Official Consanguinity & Marriage Verdict Box (Aligned with Trace & Report)
        val deg = result.degreeOfConsanguinity
        val ord = getOrdinal(deg)
        val isWithin4th = result.isBiologicalBloodRelated && deg in 1..4
        val isDirectLineal5Plus = result.isBiologicalBloodRelated && deg > 4 && result.relationshipCategory.equals("Lineal", ignoreCase = true)
        val isBeyond4thPermitted = result.isBiologicalBloodRelated && deg > 4 && !isDirectLineal5Plus && !result.isMarriageProhibited
        val isActiveMarriage = result.legalStatus == "Active Legal Marriage"

        val dangerAccent = Color.parseColor("#B42318")
        val dangerFill = Color.parseColor("#FBEAE8")
        val useDangerPalette = isWithin4th || isDirectLineal5Plus || (result.isMarriageProhibited && !isActiveMarriage)
        val useSagePalette = isBeyond4thPermitted || (result.isRelated && !result.isMarriageProhibited)

        val pVerdictBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when {
                useDangerPalette -> dangerFill
                useSagePalette -> sageFill
                else -> copperFill
            }
            style = Paint.Style.FILL
        }
        val pVerdictBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when {
                useDangerPalette -> dangerAccent
                useSagePalette -> sageAccent
                else -> copperAccent
            }
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }

        val verdictRect = RectF(margin, curY, pageWidth - margin, curY + 94f)
        canvas.drawRoundRect(verdictRect, 9f, 9f, pVerdictBg)
        canvas.drawRoundRect(verdictRect, 9f, 9f, pVerdictBorder)

        canvas.drawText("CONSANGUINITY & MARRIAGE ELIGIBILITY VERDICT", margin + 14f, curY + 20f, pSectionTitle)

        val degreeLabel = if (result.isBiologicalBloodRelated && deg > 0) {
            "${result.relationshipType} ($deg$ord Civil Degree)"
        } else {
            result.relationshipType
        }
        val pDegreeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            textSize = when {
                degreeLabel.length > 44 -> 11f
                degreeLabel.length > 32 -> 12.5f
                else -> 15f
            }
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText(degreeLabel, margin + 14f, curY + 42f, pDegreeText)

        val bloodPct = String.format(Locale.US, "%.2f%%", result.sharedBloodPercentage)
            .replace(".00%", "%")
            .replace(Regex("(\\.\\d)0%"), "$1%")
        val bioNotMarriedPdf = if (result.personA.isVerifiedConsanguineousBirth || result.personB.isVerifiedConsanguineousBirth ||
            result.inspectedNodes.any { it.person.isVerifiedConsanguineousBirth }
        ) " · Verified Biological (Not Married)" else ""
        val categoryText = "Line: ${result.relationshipCategory} · Shared Blood: $bloodPct · Confidence: ${result.confidenceScore}%$bioNotMarriedPdf"
        canvas.drawText(categoryText, margin + 14f, curY + 60f, pSubHeader)

        val statusText = when {
            isWithin4th -> "MARRIAGE NOT ALLOWED ($deg°)"
            isDirectLineal5Plus -> "DIRECT LINE · NOT ALLOWED ($deg°)"
            result.isMarriageProhibited && !isActiveMarriage -> "MARRIAGE NOT ALLOWED"
            isActiveMarriage -> "ACTIVE MARRIAGE (0% BLOOD)"
            isBeyond4thPermitted -> "BEYOND 4TH DEGREE ($deg°)"
            result.isRelated -> "NON-BLOOD (0% BLOOD)"
            else -> "UNCONNECTED"
        }
        val pStatus = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = when {
                useDangerPalette -> dangerAccent
                useSagePalette -> sageAccent
                else -> copperAccent
            }
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(statusText, pageWidth - margin - 14f, curY + 38f, pStatus)

        val pArticle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkSecondary
            textSize = 8.5f
            textAlign = Paint.Align.RIGHT
        }
        val scopeSubLabel = when {
            isWithin4th -> "Marriage Not Allowed (Family Code Arts. 37–38)"
            isDirectLineal5Plus -> "Direct Lineal Bar at Any Degree (Art. 37(1))"
            isActiveMarriage -> "Already Legally Married to Each Other"
            result.isMarriageProhibited -> "Legal / Public Policy Bar (${result.legalArticle})"
            isBeyond4thPermitted -> "Outside 4th-Degree Close-Blood Limit"
            result.isRelated -> "${result.relationshipCategory} Family Tie (0% Blood)"
            else -> "No Shared Ancestor or Marriage Link"
        }
        canvas.drawText(
            if (result.legalArticle.isNotBlank() && result.legalArticle != "N/A") result.legalArticle else "Articles 963–966, Civil Code",
            pageWidth - margin - 14f,
            curY + 54f,
            pArticle
        )
        canvas.drawText(scopeSubLabel, pageWidth - margin - 14f, curY + 68f, pArticle)

        curY += 110f

        // 4. Closest Shared Biological Ancestor
        val mrcaRect = RectF(margin, curY, pageWidth - margin, curY + 58f)
        canvas.drawRoundRect(mrcaRect, 8f, 8f, pCardBg)
        canvas.drawRoundRect(mrcaRect, 8f, 8f, pCardBorder)

        canvas.drawText("CLOSEST SHARED BIOLOGICAL ANCESTOR", margin + 14f, curY + 18f, pSectionTitle)
        if (result.isBiologicalBloodRelated && result.commonAncestor != null) {
            val caName = result.commonAncestorDisplayName
            val subtypeSuffix = if (result.bloodlineSubtype.isNotBlank()) "  ·  ${result.bloodlineSubtype}" else ""
            val caInfo = "$caName$subtypeSuffix"
            canvas.drawText(caInfo, margin + 14f, curY + 35f, Paint(pValue).apply { typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) })
            canvas.drawText(
                "Generational Distance: ${result.distanceA} gen(s) from ${result.personA.firstName}, ${result.distanceB} gen(s) from ${result.personB.firstName}  ·  Total: ${result.distanceA + result.distanceB} steps",
                margin + 14f,
                curY + 50f,
                pSubHeader
            )
        } else {
            canvas.drawText("No shared biological common ancestor (0% bloodline transfer).", margin + 14f, curY + 36f, pValue)
        }

        curY += 76f

        // 5. Natural Language Explanation
        canvas.drawText("STEP-BY-STEP RELATIONSHIP EXPLANATION", margin, curY, pSectionTitle)
        curY += 12f

        val textPaint = TextPaint().apply {
            color = inkPrimary
            textSize = 10f
            isAntiAlias = true
        }

        val narrative = buildString {
            append(result.explanation)
            if (result.compoundRoles.isNotEmpty()) {
                append("\nCombined Family Paths: ${result.compoundRoles.joinToString(" + ")}")
            }
            if (result.secondaryRelationships.isNotEmpty()) {
                append("\nLegal / Civil Roles: ${result.secondaryRelationships.joinToString("; ") { "${it.relationshipLabel} (${it.legalArticle})" }}")
            }
            if (result.confidenceSummary.isNotBlank()) {
                append("\nRecord Confidence (${result.confidenceScore}%): ${result.confidenceSummary}")
            }
            if (bioNotMarriedPdf.isNotBlank()) {
                append("\nNote: Verified biological parent link recorded without an active marriage entry.")
            }
        }
        val staticLayout = StaticLayout.Builder.obtain(narrative, 0, narrative.length, textPaint, contentWidth.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(3f, 1f)
            .build()

        canvas.save()
        canvas.translate(margin, curY)
        staticLayout.draw(canvas)
        canvas.restore()

        curY += staticLayout.height + 20f

        // 6. Legal Computation Summary Box
        val lawRect = RectF(margin, curY, pageWidth - margin, curY + 72f)
        canvas.drawRoundRect(lawRect, 8f, 8f, pCardBg)
        canvas.drawRoundRect(lawRect, 8f, 8f, pCardBorder)

        canvas.drawText("CIVIL DEGREE COMPUTATION (ROMAN CIVIL METHOD)", margin + 14f, curY + 18f, pSectionTitle)
        val lawDetails = when {
            isWithin4th -> "Articles 963–966 (Civil Code) & Arts. 37–38 (Family Code): Counted at the $deg$ord Civil Degree (${result.distanceA} step(s) up from ${result.personA.firstName} plus ${result.distanceB} step(s) down to ${result.personB.firstName}). Marriage within this close-blood circle is not allowed."
            isDirectLineal5Plus -> "Article 37(1) (Family Code): Direct ancestors and descendants at the $deg$ord Civil Degree cannot marry at any degree under Philippine law."
            isActiveMarriage -> "Articles 35(4) & 41 (Family Code): ${result.personA.firstName} and ${result.personB.firstName} are already legally married to each other (0% biological blood)."
            result.isMarriageProhibited -> "${result.legalArticle}: ${result.legalDescription}"
            isBeyond4thPermitted -> "Articles 963–966 (Civil Code): Counted at the $deg$ord Civil Degree (${result.distanceA} step(s) up plus ${result.distanceB} step(s) down), beyond the 4th-degree close-blood marriage limit."
            else -> "Non-biological or unlinked family record (${result.relationshipType} — 0% shared blood)."
        }
        val lawLayout = StaticLayout.Builder.obtain(lawDetails, 0, lawDetails.length, textPaint, (contentWidth - 28f).toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f, 1f)
            .build()

        canvas.save()
        canvas.translate(margin + 14f, curY + 26f)
        lawLayout.draw(canvas)
        canvas.restore()

        curY += 90f

        // 7. Descent Ladder Summary
        if (result.pathFromA.isNotEmpty() || result.pathFromB.isNotEmpty()) {
            canvas.drawText("GENEALOGICAL DESCENT PATH", margin, curY, pSectionTitle)
            curY += 14f

            val pathAString = result.pathFromA.joinToString(" → ") { it.firstName }
            val pathBString = result.pathFromB.joinToString(" → ") { it.firstName }
            val mrcaName = if (result.commonAncestors.size >= 2) {
                result.commonAncestors.joinToString(" & ") { it.firstName }
            } else {
                result.commonAncestor?.firstName ?: "Root"
            }

            val ladderStr = "Person A Path: $pathAString\nShared Ancestor: $mrcaName\nPerson B Path: $pathBString"
            val ladderLayout = StaticLayout.Builder.obtain(ladderStr, 0, ladderStr.length, textPaint, contentWidth.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1f)
                .build()

            canvas.save()
            canvas.translate(margin, curY)
            ladderLayout.draw(canvas)
            canvas.restore()
        }

        // 8. Archival Attribution Footer
        val footerY = pageHeight - margin - 15f
        canvas.drawLine(margin, footerY - 14f, pageWidth - margin, footerY - 14f, pCardBorder)
        canvas.drawText("KinTrace: Mobile-Based Genealogical Bloodline Tracing System  ·  STI College Marikina", pageWidth / 2f, footerY, pFooter)
        canvas.drawText("Proponents: Renzy A. Bugarin & Ackerley Gabriel C. Doromal  ·  Adviser: Dr. Frederic Yulo", pageWidth / 2f, footerY + 11f, pFooter)
        canvas.drawText("KinTrace Lineage Tracing Engine  ·  Roman Civil Method (Articles 963–966, Civil Code of the Philippines)", pageWidth / 2f, footerY + 22f, pFooter)

        pdfDocument.finishPage(page)

        val reportsDir = File(context.cacheDir, "reports").apply { if (!exists()) mkdirs() }
        val timeStampSlug = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val pdfFile = File(reportsDir, "KinTrace_Report_${timeStampSlug}.pdf")

        FileOutputStream(pdfFile).use { out ->
            pdfDocument.writeTo(out)
        }
        pdfDocument.close()

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )

        return Pair(pdfFile, contentUri)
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
