package com.example.btproject2.utils

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.example.btproject2.engine.FanChartLayoutEngine
import com.example.btproject2.engine.GenerationHierarchyEngine
import com.example.btproject2.models.CustomTreeLayout
import com.example.btproject2.models.Person
import com.example.btproject2.ui.activities.FamilyTreeView
import com.example.btproject2.ui.views.FanChartView
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates an heirloom-quality, pure-vector multi-page A4 PDF family book:
 * - Page 1: Editorial Cover & Clan Chronicle (stats, generation bar distribution, zero overlapping text, TOC)
 * - Page 2+ (Landscape A4): True vector Radial Fan Chart (auto for 25+ members), Light/Dark Pedigree Diagram, or Tiled Printable Wall Sheets
 * - Family Group Sheets & Marriage Units Register (preserving remarriages & adoptive children)
 * - Complete Multi-Line Wrapped Member Directory (readable lifespans like `1890 – 1974`, zero truncated death dates)
 * - Alphabetical Surname Cross-Reference Index
 */
object HeirloomPdfBookGenerator {

    enum class PdfChartMode(val label: String) {
        AUTO("Auto Chart"),
        FAN_360("360° Fan Chart"),
        TILED_WALL("Tiled Wall Pages")
    }

    data class PdfBookOptions(
        val treeId: String,
        val treeName: String,
        val isDarkPaper: Boolean = false,
        val chartMode: PdfChartMode = PdfChartMode.AUTO,
        val includeFamilySheets: Boolean = true,
        val includeSurnameIndex: Boolean = true,
        val customLayout: CustomTreeLayout? = null,
        val privacyPolicy: ExportPrivacySanitizer.ExportPrivacyPolicy = ExportPrivacySanitizer.ExportPrivacyPolicy(
            protectLiving = false,
            hideBirthDates = false,
            hideNotes = false,
            hideDeceasedStatus = false,
            hideLivingProfiles = false,
            lockedByOwner = false
        )
    )

    data class SurnameIndexEntry(
        val surname: String,
        val count: Int,
        val pagesLabel: String
    )

    private data class Palette(
        val paperBg: Int,
        val tintBg: Int,
        val ink: Int,
        val inkMuted: Int,
        val accent: Int,
        val sage: Int,
        val sageSoft: Int,
        val memSoft: Int,
        val hairline: Int,
        val border: Int,
        val barTrack: Int
    )

    private fun palette(dark: Boolean): Palette = if (dark) {
        Palette(
            paperBg = Color.parseColor("#11100E"),
            tintBg = Color.parseColor("#1A1816"),
            ink = Color.parseColor("#F2EDE6"),
            inkMuted = Color.parseColor("#A89F94"),
            accent = Color.parseColor("#D98A4E"),
            sage = Color.parseColor("#5FA882"),
            sageSoft = Color.parseColor("#18241D"),
            memSoft = Color.parseColor("#23201D"),
            hairline = Color.parseColor("#2E2A25"),
            border = Color.parseColor("#403932"),
            barTrack = Color.parseColor("#23201D")
        )
    } else {
        Palette(
            paperBg = Color.parseColor("#FAF7F0"),
            tintBg = Color.parseColor("#F3ECE0"),
            ink = Color.parseColor("#221B15"),
            inkMuted = Color.parseColor("#665B4F"),
            accent = Color.parseColor("#A94D0B"),
            sage = Color.parseColor("#35664D"),
            sageSoft = Color.parseColor("#E6F1EB"),
            memSoft = Color.parseColor("#EDE6DA"),
            hairline = Color.parseColor("#E4DAC9"),
            border = Color.parseColor("#D5C7B0"),
            barTrack = Color.parseColor("#EAE1D0")
        )
    }

    /**
     * Pure-Kotlin helper computing the alphabetical surname cross-reference index for unit testing and PDF rendering.
     */
    fun computeSurnameIndex(
        sortedPersons: List<Person>,
        pageNumberByIndex: (Int) -> Int
    ): List<SurnameIndexEntry> {
        if (sortedPersons.isEmpty()) return emptyList()
        val pagesBySurname = linkedMapOf<String, MutableSet<Int>>()
        val countsBySurname = linkedMapOf<String, Int>()
        sortedPersons.forEachIndexed { idx, p ->
            val rawSurname = p.effectiveBirthSurname.ifBlank { p.lastName }.trim().ifBlank { "Unspecified" }
            val key = rawSurname.uppercase(Locale.getDefault())
            countsBySurname[key] = (countsBySurname[key] ?: 0) + 1
            pagesBySurname.getOrPut(key) { sortedSetOf() }.add(pageNumberByIndex(idx))
        }
        return countsBySurname.keys.sorted().map { surname ->
            val pages = pagesBySurname[surname].orEmpty().toList()
            val pagesStr = when {
                pages.isEmpty() -> "—"
                pages.size == 1 -> "p. ${pages.first()}"
                pages.last() - pages.first() == pages.size - 1 -> "pp. ${pages.first()}–${pages.last()}"
                else -> "pp. ${pages.take(5).joinToString(", ")}${if (pages.size > 5) "…" else ""}"
            }
            SurnameIndexEntry(surname = surname, count = countsBySurname[surname] ?: 0, pagesLabel = pagesStr)
        }
    }

    fun generateBookToStream(
        context: Context,
        rawPersons: List<Person>,
        options: PdfBookOptions,
        out: OutputStream,
        onStep: (Int) -> Unit = {},
        preBuiltTreeView: FamilyTreeView? = null,
        preBuiltFanView: FanChartView? = null
    ) {
        val safePersons = ExportPrivacySanitizer.sanitizePersons(rawPersons, options.privacyPolicy)
        val genMap = GenerationHierarchyEngine.computeGenerations1Based(safePersons)
        val sortedPersons = safePersons.sortedWith(
            compareBy<Person> { GenerationHierarchyEngine.getGeneration(genMap, it.id) ?: 1 }
                .thenBy { it.lastName }
                .thenBy { it.firstName }
        )
        val familyUnits = if (options.includeFamilySheets) {
            ExportPrivacySanitizer.buildFamilyUnits(safePersons, genMap)
        } else {
            emptyList()
        }

        val pal = palette(options.isDarkPaper)
        val pdfDoc = PdfDocument()
        val (treeView, fanView) = if (preBuiltTreeView != null && preBuiltFanView != null) {
            preBuiltTreeView to preBuiltFanView
        } else {
            buildViewsSafely(context, preBuiltTreeView, preBuiltFanView)
        }

        val portraitW = 595
        val portraitH = 842
        val landscapeW = 842
        val landscapeH = 595
        val margin = 38f

        try {
            // Step 1: Cover & Chronicle Page 1 (estimate section starts cleanly after computing units & tiled chart count)
            onStep(1)

            // Determine chart page count cleanly first if tiled
            val useFanChart = when (options.chartMode) {
                PdfChartMode.FAN_360 -> true
                PdfChartMode.TILED_WALL -> false
                PdfChartMode.AUTO -> safePersons.size >= 25
            }

            // Build directory chunks using dynamic height estimation so zero death dates truncate
            val dirChunks = paginateDirectoryRows(sortedPersons, safePersons.associateBy { it.id }, options.privacyPolicy)
            val unitsPerPage = 6
            val familySheetPages = if (familyUnits.isEmpty()) 0 else ((familyUnits.size + unitsPerPage - 1) / unitsPerPage)

            // Reserve Page 1 for Cover -> Draw Page 2+ Chart first? Android PdfDocument outputs pages in creation order,
            // so we compute estimated chart pages cleanly before Page 1 TOC!
            val chartPageCount = if (options.chartMode == PdfChartMode.TILED_WALL) {
                estimateTileCount(safePersons.size)
            } else {
                1
            }
            val famStartPage = 2 + chartPageCount
            val dirStartPage = famStartPage + familySheetPages
            val indexStartPage = dirStartPage + dirChunks.size

            // ── PAGE 1: Cover & Clan Chronicle ─────────────────────────────────────────────
            drawCoverPage(
                pdfDoc = pdfDoc,
                pageWidth = portraitW,
                pageHeight = portraitH,
                margin = margin,
                pal = pal,
                safePersons = safePersons,
                genMap = genMap,
                options = options,
                chartStartPage = 2,
                famStartPage = if (familySheetPages > 0) famStartPage else null,
                dirStartPage = dirStartPage,
                indexStartPage = if (options.includeSurnameIndex) indexStartPage else null
            )

            // ── PAGE 2+: Landscape A4 Vector Visual Chart ──────────────────────────────────
            onStep(2)
            var currentPage = 2
            if (options.chartMode == PdfChartMode.TILED_WALL) {
                val added = treeView.renderTiledTreePagesToPdf(
                    pdfDoc = pdfDoc,
                    startPageNumber = currentPage,
                    persons = safePersons,
                    treeName = options.treeName,
                    customLayout = options.customLayout,
                    isDarkMode = options.isDarkPaper
                )
                currentPage += added
            } else {
                val pInfo = PdfDocument.PageInfo.Builder(landscapeW, landscapeH, currentPage).create()
                val page = pdfDoc.startPage(pInfo)
                val canvas = page.canvas
                canvas.drawColor(pal.paperBg)

                val pKicker = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = pal.accent; textSize = 8.5f; typeface = Typeface.DEFAULT_BOLD
                }
                val pHead = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = pal.ink; textSize = 15.5f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                }
                val pRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = pal.sage; textSize = 8.5f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT
                }
                val pRule = Paint().apply { color = pal.accent; strokeWidth = 1.6f }

                canvas.drawText(
                    if (useFanChart) "SECTION 2  ·  LANDSCAPE VECTOR RADIAL FAN CHART" else "SECTION 2  ·  LANDSCAPE VECTOR LINEAGE DIAGRAM",
                    margin,
                    32f,
                    pKicker
                )
                canvas.drawText("${options.treeName} — Visual Lineage Overview", margin, 50f, pHead)
                canvas.drawText("VECTOR GRAPHIC · PRINT SHARP", landscapeW - margin, 36f, pRight)
                canvas.drawLine(margin, 58f, landscapeW - margin, 58f, pRule)

                val chartFrame = RectF(margin, 66f, landscapeW - margin, landscapeH - 36f)
                val pFrameFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.tintBg; style = Paint.Style.FILL }
                val pFrameStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.border; style = Paint.Style.STROKE; strokeWidth = 1f }
                canvas.drawRoundRect(chartFrame, 8f, 8f, pFrameFill)
                canvas.drawRoundRect(chartFrame, 8f, 8f, pFrameStroke)

                val innerRect = RectF(chartFrame.left + 8f, chartFrame.top + 8f, chartFrame.right - 8f, chartFrame.bottom - 8f)
                if (useFanChart) {
                    fanView.renderVectorFanOnCanvas(
                        canvas = canvas,
                        targetRect = innerRect,
                        persons = safePersons,
                        mode = FanChartLayoutEngine.FanMode.ALL_CLAN,
                        focalPersonId = null,
                        shape = FanChartLayoutEngine.FanShape.FULL_WHEEL_360,
                        lens = FanChartLayoutEngine.FanColorLens.GENERATION,
                        isDarkMode = options.isDarkPaper,
                        includeLegendStrip = true
                    )
                } else {
                    treeView.renderVectorTreeOnPdfCanvas(
                        canvas = canvas,
                        targetRect = innerRect,
                        persons = safePersons,
                        customLayout = options.customLayout,
                        isDarkMode = options.isDarkPaper
                    )
                }

                drawPageFooter(canvas, landscapeW.toFloat(), landscapeH.toFloat(), margin, pal, "KinTrace Vector Chart Plate", currentPage)
                pdfDoc.finishPage(page)
                currentPage++
            }

            // ── SECTION 3: Family Group Sheets & Marriages Register ───────────────────────
            onStep(3)
            if (familyUnits.isNotEmpty()) {
                val unitChunks = familyUnits.chunked(unitsPerPage)
                unitChunks.forEach { chunk ->
                    drawFamilyUnitsPage(
                        pdfDoc = pdfDoc,
                        pageNumber = currentPage++,
                        pageWidth = portraitW,
                        pageHeight = portraitH,
                        margin = margin,
                        pal = pal,
                        units = chunk,
                        treeName = options.treeName,
                        policy = options.privacyPolicy
                    )
                }
            }

            // ── SECTION 4: Wrapped Member Directory ───────────────────────────────────────
            val pageByPersonIndex = mutableMapOf<Int, Int>()
            val byId = safePersons.associateBy { it.id }
            var runningIdx = 0
            dirChunks.forEach { chunk ->
                val pageNum = currentPage++
                chunk.indices.forEach { localIdx ->
                    pageByPersonIndex[runningIdx + localIdx] = pageNum
                }
                drawDirectoryPage(
                    pdfDoc = pdfDoc,
                    pageNumber = pageNum,
                    pageWidth = portraitW,
                    pageHeight = portraitH,
                    margin = margin,
                    pal = pal,
                    rows = chunk,
                    startIndex = runningIdx,
                    genMap = genMap,
                    byId = byId,
                    treeName = options.treeName,
                    policy = options.privacyPolicy
                )
                runningIdx += chunk.size
            }

            // ── SECTION 5: Alphabetical Surname Index ─────────────────────────────────────
            if (options.includeSurnameIndex) {
                val indexEntries = computeSurnameIndex(sortedPersons) { idx -> pageByPersonIndex[idx] ?: dirStartPage }
                drawSurnameIndexPage(
                    pdfDoc = pdfDoc,
                    pageNumber = currentPage,
                    pageWidth = portraitW,
                    pageHeight = portraitH,
                    margin = margin,
                    pal = pal,
                    entries = indexEntries,
                    treeName = options.treeName,
                    totalMembers = sortedPersons.size
                )
            }

            onStep(4)
            pdfDoc.writeTo(out)
        } finally {
            pdfDoc.close()
        }
    }

    private fun estimateTileCount(memberCount: Int): Int = when {
        memberCount >= 90 -> 4
        memberCount >= 28 -> 2
        else -> 1
    }

    private fun drawCoverPage(
        pdfDoc: PdfDocument,
        pageWidth: Int,
        pageHeight: Int,
        margin: Float,
        pal: Palette,
        safePersons: List<Person>,
        genMap: Map<String, Int>,
        options: PdfBookOptions,
        chartStartPage: Int,
        famStartPage: Int?,
        dirStartPage: Int,
        indexStartPage: Int?
    ) {
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
        val page = pdfDoc.startPage(pageInfo)
        val canvas = page.canvas
        val contentW = pageWidth - margin * 2f

        canvas.drawColor(pal.paperBg)

        // Top editorial copper/gold rule
        val pRuleAccent = Paint().apply { color = pal.accent; strokeWidth = 3f }
        canvas.drawLine(margin, margin, pageWidth - margin, margin, pRuleAccent)

        val dateStr = SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()).format(Date())
        val pKicker = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.accent; textSize = 8.5f; typeface = Typeface.DEFAULT_BOLD
        }
        val pH1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.ink; textSize = 24f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.inkMuted; textSize = 10f }

        var y = margin + 22f
        canvas.drawText("KINTRACE GENEALOGICAL HERITAGE VOLUME", margin, y, pKicker)

        // Edition Stamp Box top-right
        val stampRect = RectF(pageWidth - margin - 108f, margin + 8f, pageWidth - margin, margin + 44f)
        val pStampFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.tintBg; style = Paint.Style.FILL }
        val pStampStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.border; style = Paint.Style.STROKE; strokeWidth = 1f }
        canvas.drawRoundRect(stampRect, 5f, 5f, pStampFill)
        canvas.drawRoundRect(stampRect, 5f, 5f, pStampStroke)
        val pStampTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.accent; textSize = 8f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
        }
        val pStampSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.inkMuted; textSize = 7.5f; textAlign = Paint.Align.CENTER
        }
        canvas.drawText("ARCHIVAL EDITION", stampRect.centerX(), stampRect.top + 15f, pStampTitle)
        canvas.drawText("True Vector · A4", stampRect.centerX(), stampRect.top + 28f, pStampSub)

        y += 24f
        val safeTitle = TextUtils.ellipsize(
            "The ${options.treeName.ifBlank { "Family Tree" }}",
            TextPaint(pH1),
            contentW - 120f,
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(safeTitle, margin, y, pH1)
        y += 16f
        val privDesc = if (options.privacyPolicy.protectLiving) "Living Privacy Protected (RA 10173)" else "Complete Family Archive"
        canvas.drawText("Compiled $dateStr  ·  $privDesc", margin, y, pSub)
        y += 18f

        // 4-Column Hairline Metrics Strip
        val totalMembers = safePersons.size
        val livingCount = safePersons.count { it.isLiving }
        val deceasedCount = totalMembers - livingCount
        val maxGen = safePersons.maxOfOrNull { GenerationHierarchyEngine.getGeneration(genMap, it.id) ?: 1 } ?: 1
        val marriages = ExportPrivacySanitizer.buildFamilyUnits(safePersons, genMap).count { it.partnerA != null && it.partnerB != null }
        val surnames = safePersons.mapNotNull { it.effectiveBirthSurname.ifBlank { it.lastName }.trim().uppercase(Locale.getDefault()).ifEmpty { null } }.distinct().size

        val stripTop = y
        val stripBot = y + 54f
        val pHair = Paint().apply { color = pal.border; strokeWidth = 1f }
        canvas.drawLine(margin, stripTop, pageWidth - margin, stripTop, pHair)
        canvas.drawLine(margin, stripBot, pageWidth - margin, stripBot, pHair)

        val colW = contentW / 4f
        val metrics = listOf(
            "MEMBERS" to totalMembers.toString(),
            "GENERATIONS" to maxGen.toString(),
            "FAMILY UNITS" to marriages.toString(),
            "SURNAMES" to surnames.toString()
        )
        val pMVal = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pal.accent; textSize = 18f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        metrics.forEachIndexed { idx, (lbl, v) ->
            val cx = margin + idx * colW
            if (idx > 0) canvas.drawLine(cx, stripTop + 6f, cx, stripBot - 6f, pHair)
            canvas.drawText(lbl, cx + 10f, stripTop + 18f, Paint(pKicker).apply { color = pal.inkMuted; textSize = 7.5f })
            canvas.drawText(v, cx + 10f, stripTop + 42f, pMVal)
        }
        y = stripBot + 16f

        // 2-Column Chronicle Box (strict width clamping so values NEVER overlap right column!)
        val boxRect = RectF(margin, y, pageWidth - margin, y + 74f)
        canvas.drawRoundRect(boxRect, 6f, 6f, pStampFill)
        canvas.drawRoundRect(boxRect, 6f, 6f, pStampStroke)

        val oldest = safePersons.filter { it.birthDate.isNotEmpty() }.minByOrNull { it.birthDate }
        val oldestYear = oldest?.let { ExportPrivacySanitizer.extractYear(it.birthDate) }.orEmpty()
        val oldestStr = if (oldest != null) {
            "${oldest.standardDisplayName}${if (oldestYear.isNotEmpty()) " ($oldestYear)" else ""}"
        } else "Not recorded"
        val docCount = safePersons.sumOf { it.documents.size }
        val voiceCount = safePersons.sumOf { it.voiceCapsules.size }

        val colMid = margin + contentW * 0.5f
        val pK = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.inkMuted; textSize = 9f }
        val pV = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.ink; textSize = 9f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT }

        fun drawMetaRow(colLeft: Float, colRight: Float, rowY: Float, label: String, value: String) {
            canvas.drawText(label, colLeft, rowY, pK)
            val labelW = pK.measureText(label) + 10f
            val availForVal = (colRight - colLeft - labelW).coerceAtLeast(40f)
            val fitted = TextUtils.ellipsize(value, TextPaint(pV), availForVal, TextUtils.TruncateAt.END).toString()
            canvas.drawText(fitted, colRight, rowY, pV)
        }

        val vitalSummaryValue = if (options.privacyPolicy.hideDeceasedStatus) {
            "$totalMembers Members · Vital status protected"
        } else {
            "$livingCount Living · $deceasedCount Memorial"
        }
        drawMetaRow(margin + 12f, colMid - 12f, y + 20f, "Oldest Ancestor", oldestStr)
        drawMetaRow(margin + 12f, colMid - 12f, y + 40f, "Living / Memorial", vitalSummaryValue)
        drawMetaRow(margin + 12f, colMid - 12f, y + 60f, "Archive ID", options.treeId.take(16).ifBlank { "KinTrace" })

        drawMetaRow(colMid + 12f, pageWidth - margin - 12f, y + 20f, "Archive Documents", "$docCount records")
        drawMetaRow(colMid + 12f, pageWidth - margin - 12f, y + 40f, "Voice Capsules", "$voiceCount recordings")
        drawMetaRow(colMid + 12f, pageWidth - margin - 12f, y + 60f, "Privacy Shield", if (options.privacyPolicy.protectLiving) "RA 10173 Active" else "Full Dates")

        y = boxRect.bottom + 22f

        // Generation Depth Distribution Bars
        canvas.drawText("GENERATION DEPTH DISTRIBUTION", margin, y, pKicker)
        y += 14f

        val countsByGen = (1..maxGen).map { g ->
            g to safePersons.count { (GenerationHierarchyEngine.getGeneration(genMap, it.id) ?: 1) == g }
        }
        val peak = countsByGen.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
        val pBarTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.barTrack; style = Paint.Style.FILL }
        val pBarFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.accent; style = Paint.Style.FILL }
        val pGenLbl = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.ink; textSize = 9.5f; typeface = Typeface.DEFAULT_BOLD }
        val pGenCnt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.ink; textSize = 9.5f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT }

        countsByGen.take(8).forEach { (g, count) ->
            canvas.drawText("Generation $g", margin, y + 8f, pGenLbl)
            val trackLeft = margin + 90f
            val trackRight = pageWidth - margin - 46f
            val trackW = (trackRight - trackLeft).coerceAtLeast(80f)
            val barR = RectF(trackLeft, y + 1f, trackRight, y + 9f)
            canvas.drawRoundRect(barR, 4f, 4f, pBarTrack)
            val fillW = (count.toFloat() / peak.toFloat()) * trackW
            if (fillW > 2f) {
                canvas.drawRoundRect(RectF(trackLeft, y + 1f, trackLeft + fillW, y + 9f), 4f, 4f, pBarFill)
            }
            canvas.drawText("$count", pageWidth - margin, y + 8f, pGenCnt)
            y += 19f
        }

        y += 14f
        canvas.drawLine(margin, y, pageWidth - margin, y, pHair)
        y += 20f

        // Table of Contents
        canvas.drawText("VOLUME CONTENTS", margin, y, pKicker)
        y += 18f
        val tocItems = mutableListOf<Pair<String, String>>()
        tocItems.add("1. Clan Chronicle & Generation Breakdown" to "Page 1")
        val chartTitle = when (options.chartMode) {
            PdfChartMode.TILED_WALL -> "2. Tiled Printable Lineage Wall Poster (Landscape)"
            PdfChartMode.FAN_360 -> "2. 360° Radial Clan Fan Chart (Landscape Vector)"
            PdfChartMode.AUTO -> if (safePersons.size >= 25) "2. 360° Radial Clan Fan Chart (Landscape Vector)" else "2. Family Tree Lineage Diagram (Landscape Vector)"
        }
        tocItems.add(chartTitle to "Page $chartStartPage")
        if (famStartPage != null) {
            tocItems.add("3. Family Group Sheets & Marriage Units Register" to "Page $famStartPage")
        }
        val dirNum = if (famStartPage != null) 4 else 3
        tocItems.add("$dirNum. Complete Generational Member Directory" to "Page $dirStartPage")
        if (indexStartPage != null) {
            tocItems.add("${dirNum + 1}. Alphabetical Surname Cross-Reference Index" to "Page $indexStartPage")
        }

        val pTocText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.ink; textSize = 10.5f }
        val pTocPage = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.accent; textSize = 10.5f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT }
        val pTocDot = Paint().apply { color = pal.hairline; strokeWidth = 0.8f }
        tocItems.forEach { (title, pg) ->
            canvas.drawText(title, margin, y, pTocText)
            canvas.drawText(pg, pageWidth - margin, y, pTocPage)
            canvas.drawLine(margin, y + 6f, pageWidth - margin, y + 6f, pTocDot)
            y += 22f
        }

        drawPageFooter(canvas, pageWidth.toFloat(), pageHeight.toFloat(), margin, pal, "KinTrace Heritage Volume · Chronicle", 1)
        pdfDoc.finishPage(page)
    }

    private fun drawFamilyUnitsPage(
        pdfDoc: PdfDocument,
        pageNumber: Int,
        pageWidth: Int,
        pageHeight: Int,
        margin: Float,
        pal: Palette,
        units: List<ExportPrivacySanitizer.FamilyUnitSummary>,
        treeName: String,
        policy: ExportPrivacySanitizer.ExportPrivacyPolicy
    ) {
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
        val page = pdfDoc.startPage(pageInfo)
        val canvas = page.canvas
        val contentW = pageWidth - margin * 2f

        canvas.drawColor(pal.paperBg)
        drawSectionHeader(canvas, pageWidth.toFloat(), margin, pal, "FAMILY GROUP SHEETS & MARRIAGES REGISTER", treeName)

        var y = 78f
        val pCardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.tintBg; style = Paint.Style.FILL }
        val pCardBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.border; style = Paint.Style.STROKE; strokeWidth = 1f }
        val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.ink; textSize = 10.5f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
        val pBadge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.accent; textSize = 8.5f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT }
        val tpBody = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.ink; textSize = 9f }
        val pSubBody = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.inkMuted; textSize = 8.5f }

        for (u in units) {
            val partnersStr = buildString {
                u.partnerA?.let { append("Partner 1: ${it.standardDisplayName} (${ExportPrivacySanitizer.formatLifespan(it, policy)})") }
                if (u.partnerA != null && u.partnerB != null) append("\n")
                u.partnerB?.let { append("Partner 2: ${it.standardDisplayName} (${ExportPrivacySanitizer.formatLifespan(it, policy)})") }
            }.ifBlank { "Recorded Lineage Unit" }

            val sortedChildren = u.children.sortedWith { (cA, _), (cB, _) ->
                com.example.btproject2.engine.BirthOrderEngine.compareSiblings(cA, cB)
            }
            val childStr = if (sortedChildren.isEmpty()) {
                "Children: None recorded"
            } else {
                "Children (${sortedChildren.size}): " + sortedChildren.take(8).mapIndexed { i, (c, isAdopt) ->
                    val tags = mutableListOf<String>()
                    if (isAdopt) tags.add("Adoptive")
                    if (c.isMultipleBirth()) {
                        val seq = c.multipleBirthOrder?.takeIf { it > 0 }
                        tags.add(if (seq != null) "${c.birthType} $seq" else c.birthType)
                    }
                    val tag = if (tags.isNotEmpty()) " (${tags.joinToString(" · ")})" else ""
                    "${i + 1}. ${c.standardDisplayName}$tag"
                }.joinToString("  ·  ") + if (sortedChildren.size > 8) " … (+${sortedChildren.size - 8} more)" else ""
            }

            val partnerLayout = StaticLayout.Builder.obtain(partnersStr, 0, partnersStr.length, tpBody, (contentW - 22f).toInt())
                .setLineSpacing(2f, 1f).build()
            val childLayout = StaticLayout.Builder.obtain(childStr, 0, childStr.length, pSubBody, (contentW - 22f).toInt())
                .setLineSpacing(1.5f, 1f).build()

            val cardH = 26f + partnerLayout.height + childLayout.height + 16f
            if (y + cardH > pageHeight - 40f) break

            val rect = RectF(margin, y, pageWidth - margin, y + cardH)
            canvas.drawRoundRect(rect, 7f, 7f, pCardFill)
            canvas.drawRoundRect(rect, 7f, 7f, pCardBorder)

            val remarriageTag = if (u.isRemarriage) " · Remarriage" else ""
            canvas.drawText("Family Unit #${u.index}  (Gen ${u.generation})$remarriageTag", margin + 11f, y + 17f, pTitle)
            val dateInfo = if (u.marriageDate.isNotBlank()) "m. ${ExportPrivacySanitizer.extractYear(u.marriageDate).ifBlank { u.marriageDate }} · ${u.marriageStatus}" else u.marriageStatus
            canvas.drawText(dateInfo, pageWidth - margin - 11f, y + 17f, pBadge)

            canvas.save()
            canvas.translate(margin + 11f, y + 24f)
            partnerLayout.draw(canvas)
            canvas.translate(0f, partnerLayout.height + 6f)
            childLayout.draw(canvas)
            canvas.restore()

            y += cardH + 10f
        }

        drawPageFooter(canvas, pageWidth.toFloat(), pageHeight.toFloat(), margin, pal, "KinTrace Family Group Register", pageNumber)
        pdfDoc.finishPage(page)
    }

    private fun paginateDirectoryRows(
        sortedPersons: List<Person>,
        byId: Map<String, Person>,
        policy: ExportPrivacySanitizer.ExportPrivacyPolicy
    ): List<List<Person>> {
        if (sortedPersons.isEmpty()) return listOf(emptyList())
        val pages = mutableListOf<List<Person>>()
        var currentChunk = mutableListOf<Person>()
        var usedHeight = 0f
        val maxBodyHeight = 682f

        for (p in sortedPersons) {
            val rowH = estimateDirectoryRowHeight(p, byId, policy)
            if (usedHeight + rowH > maxBodyHeight && currentChunk.isNotEmpty()) {
                pages.add(currentChunk)
                currentChunk = mutableListOf()
                usedHeight = 0f
            }
            currentChunk.add(p)
            usedHeight += rowH
        }
        if (currentChunk.isNotEmpty()) {
            pages.add(currentChunk)
        }
        return pages
    }

    private fun estimateDirectoryRowHeight(
        p: Person,
        byId: Map<String, Person>,
        policy: ExportPrivacySanitizer.ExportPrivacyPolicy
    ): Float {
        val spouseCount = p.allSpouseIds().count { byId.containsKey(it) }
        val hasAdopt = p.effectiveAdoptiveFatherId() != null || p.effectiveAdoptiveMotherId() != null
        val lines = maxOf(2, spouseCount + 1, if (hasAdopt) 3 else 2)
        val placeExtra = if (p.birthPlace.isNotBlank() && !policy.hideAllBirthDates && (!p.isLiving || (!policy.protectLiving && !policy.hideBirthDates))) 1 else 0
        return (20f + maxOf(lines, 2 + placeExtra) * 10.5f).coerceIn(36f, 68f)
    }

    private fun drawDirectoryPage(
        pdfDoc: PdfDocument,
        pageNumber: Int,
        pageWidth: Int,
        pageHeight: Int,
        margin: Float,
        pal: Palette,
        rows: List<Person>,
        startIndex: Int,
        genMap: Map<String, Int>,
        byId: Map<String, Person>,
        treeName: String,
        policy: ExportPrivacySanitizer.ExportPrivacyPolicy
    ) {
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
        val page = pdfDoc.startPage(pageInfo)
        val canvas = page.canvas

        canvas.drawColor(pal.paperBg)
        drawSectionHeader(canvas, pageWidth.toFloat(), margin, pal, "GENERATIONAL MEMBER DIRECTORY", treeName)

        // Columns inside 519pt total width (`38 .. 557`):
        // Gen (30), Member & Origin (144), Lifespan & Status (88), Spouse(s) & Union (130), Parents (127)
        val colX = floatArrayOf(margin, margin + 32f, margin + 176f, margin + 266f, margin + 396f)
        val colW = floatArrayOf(30f, 140f, 86f, 126f, 122f)
        val colTitles = arrayOf("GEN", "MEMBER & ORIGIN", "LIFESPAN", "SPOUSE(S) & STATUS", "PARENTS")

        var y = 74f
        val pThBorder = Paint().apply { color = pal.ink; strokeWidth = 1.4f }
        val pThText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.inkMuted; textSize = 7.8f; typeface = Typeface.DEFAULT_BOLD }
        canvas.drawLine(margin, y, pageWidth - margin, y, pThBorder)
        colTitles.forEachIndexed { idx, t -> canvas.drawText(t, colX[idx] + 3f, y + 13f, pThText) }
        y += 18f
        canvas.drawLine(margin, y, pageWidth - margin, y, Paint().apply { color = pal.border; strokeWidth = 0.9f })

        val tpName = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.ink; textSize = 8.6f; typeface = Typeface.DEFAULT_BOLD }
        val tpCell = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.ink; textSize = 8.2f }
        val tpMuted = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.inkMuted; textSize = 7.6f }
        val pHair = Paint().apply { color = pal.hairline; strokeWidth = 0.6f }
        val pOddBg = Paint().apply { color = pal.tintBg; style = Paint.Style.FILL }

        rows.forEachIndexed { localIdx, p ->
            val genNum = GenerationHierarchyEngine.getGeneration(genMap, p.id) ?: 1
            val surnameUpper = p.lastName.trim().uppercase(Locale.getDefault())
            val givenPart = listOf(p.firstName.trim(), p.middleInitial, surnameUpper, PhilippineNameRules.normalizeSuffix(p.suffix))
                .filter { it.isNotEmpty() }.joinToString(" ")
            val originPlace = if (!policy.hideAllBirthDates && (!p.isLiving || (!policy.protectLiving && !policy.hideBirthDates))) p.birthPlace.trim() else ""
            val memberBlock = if (originPlace.isNotEmpty()) "$givenPart\n${p.gender} · $originPlace" else "$givenPart\n${p.gender.ifBlank { "—" }}"

            val lifespan = ExportPrivacySanitizer.formatLifespan(p, policy)
            val statusLine = when {
                policy.hideDeceasedStatus -> "Protected"
                p.isLiving && (policy.protectLiving || p.isPrivate) -> "Living · Protected"
                p.isLiving -> "Living"
                else -> "† Memorial"
            }
            val lifeBlock = "$lifespan\n$statusLine"

            val spouseLines = p.allSpouseIds().mapNotNull { sid ->
                val sp = byId[sid] ?: return@mapNotNull null
                val rec = p.marriageRecordFor(sid) ?: sp.marriageRecordFor(p.id)
                val st = rec?.status?.takeIf { it.isNotBlank() } ?: if (sid == p.spouseId) "Active" else "Prior"
                "${sp.standardDisplayName} ($st)"
            }
            val spouseBlock = if (spouseLines.isEmpty()) "None" else spouseLines.joinToString("\n")

            val bioParents = listOfNotNull(byId[p.fatherId]?.firstName, byId[p.motherId]?.firstName)
                .filter { it.isNotBlank() }.joinToString(" & ")
            val adoptParents = listOfNotNull(byId[p.effectiveAdoptiveFatherId()]?.firstName, byId[p.effectiveAdoptiveMotherId()]?.firstName)
                .filter { it.isNotBlank() }.joinToString(" & ")
            val parentsBlock = when {
                bioParents.isNotEmpty() && adoptParents.isNotEmpty() -> "$bioParents\n(Adop: $adoptParents)"
                bioParents.isNotEmpty() -> bioParents
                adoptParents.isNotEmpty() -> "Adop: $adoptParents"
                else -> "—"
            }

            val lMember = StaticLayout.Builder.obtain(memberBlock, 0, memberBlock.length, tpName, (colW[1] - 4f).toInt()).setLineSpacing(1.5f, 1f).build()
            val lLife = StaticLayout.Builder.obtain(lifeBlock, 0, lifeBlock.length, tpCell, (colW[2] - 4f).toInt()).setLineSpacing(1.5f, 1f).build()
            val lSpouse = StaticLayout.Builder.obtain(spouseBlock, 0, spouseBlock.length, tpCell, (colW[3] - 4f).toInt()).setLineSpacing(1.5f, 1f).build()
            val lParents = StaticLayout.Builder.obtain(parentsBlock, 0, parentsBlock.length, tpMuted, (colW[4] - 4f).toInt()).setLineSpacing(1.5f, 1f).build()

            val rowH = maxOf(lMember.height, lLife.height, lSpouse.height, lParents.height) + 12f
            if (localIdx % 2 == 1) {
                canvas.drawRect(margin, y, pageWidth - margin, y + rowH, pOddBg)
            }

            canvas.drawText("G$genNum", colX[0] + 3f, y + 14f, tpName)
            drawStaticAt(canvas, lMember, colX[1] + 2f, y + 6f)
            drawStaticAt(canvas, lLife, colX[2] + 2f, y + 6f)
            drawStaticAt(canvas, lSpouse, colX[3] + 2f, y + 6f)
            drawStaticAt(canvas, lParents, colX[4] + 2f, y + 6f)

            y += rowH
            canvas.drawLine(margin, y, pageWidth - margin, y, pHair)
        }

        drawPageFooter(canvas, pageWidth.toFloat(), pageHeight.toFloat(), margin, pal, "KinTrace Member Directory · ${rows.size} entries shown (from #${startIndex + 1})", pageNumber)
        pdfDoc.finishPage(page)
    }

    private fun drawStaticAt(canvas: Canvas, layout: StaticLayout, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawSurnameIndexPage(
        pdfDoc: PdfDocument,
        pageNumber: Int,
        pageWidth: Int,
        pageHeight: Int,
        margin: Float,
        pal: Palette,
        entries: List<SurnameIndexEntry>,
        treeName: String,
        totalMembers: Int
    ) {
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
        val page = pdfDoc.startPage(pageInfo)
        val canvas = page.canvas
        val contentW = pageWidth - margin * 2f

        canvas.drawColor(pal.paperBg)
        drawSectionHeader(canvas, pageWidth.toFloat(), margin, pal, "ALPHABETICAL SURNAME CROSS-REFERENCE INDEX", treeName)

        val pSub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.inkMuted; textSize = 9.5f }
        canvas.drawText("${entries.size} family surnames indexed across $totalMembers documented members.", margin, 84f, pSub)

        val pSurname = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.ink; textSize = 10f; typeface = Typeface.DEFAULT_BOLD }
        val pPg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.accent; textSize = 9.5f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT }
        val pDot = Paint().apply { color = pal.hairline; strokeWidth = 0.8f }

        val half = (entries.size + 1) / 2
        val colWidth = (contentW - 26f) / 2f

        entries.forEachIndexed { idx, entry ->
            val col = if (idx < half) 0 else 1
            val rowInCol = if (col == 0) idx else idx - half
            val xLeft = margin + col * (colWidth + 26f)
            val xRight = xLeft + colWidth
            val rowY = 112f + rowInCol * 22f
            if (rowY > pageHeight - 46f) return@forEachIndexed

            canvas.drawText("${entry.surname} (${entry.count})", xLeft, rowY, pSurname)
            canvas.drawText(entry.pagesLabel, xRight, rowY, pPg)
            canvas.drawLine(xLeft, rowY + 5f, xRight, rowY + 5f, pDot)
        }

        drawPageFooter(canvas, pageWidth.toFloat(), pageHeight.toFloat(), margin, pal, "KinTrace Surname Index · End of Volume", pageNumber)
        pdfDoc.finishPage(page)
    }

    private fun drawSectionHeader(canvas: Canvas, pageWidth: Float, margin: Float, pal: Palette, kicker: String, treeName: String) {
        val pRule = Paint().apply { color = pal.accent; strokeWidth = 2f }
        canvas.drawLine(margin, 28f, pageWidth - margin, 28f, pRule)
        val pKicker = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.accent; textSize = 8f; typeface = Typeface.DEFAULT_BOLD }
        val pTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.ink; textSize = 14.5f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD) }
        val pDate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.inkMuted; textSize = 8.5f; textAlign = Paint.Align.RIGHT }
        val dateStr = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date())
        canvas.drawText(kicker, margin, 42f, pKicker)
        canvas.drawText(treeName, margin, 58f, pTitle)
        canvas.drawText(dateStr, pageWidth - margin, 58f, pDate)
    }

    private fun drawPageFooter(canvas: Canvas, pageWidth: Float, pageHeight: Float, margin: Float, pal: Palette, leftLabel: String, pageNum: Int) {
        val lineY = pageHeight - 30f
        canvas.drawLine(margin, lineY, pageWidth - margin, lineY, Paint().apply { color = pal.hairline; strokeWidth = 0.8f })
        val pL = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.inkMuted; textSize = 8f }
        val pR = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.inkMuted; textSize = 8f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT }
        canvas.drawText(leftLabel, margin, pageHeight - 16f, pL)
        canvas.drawText("Page $pageNum", pageWidth - margin, pageHeight - 16f, pR)
    }

    private fun buildViewsSafely(
        context: Context,
        preBuiltTree: FamilyTreeView?,
        preBuiltFan: FanChartView?
    ): Pair<FamilyTreeView, FanChartView> {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return (preBuiltTree ?: FamilyTreeView(context)) to (preBuiltFan ?: FanChartView(context))
        }
        var built: Pair<FamilyTreeView, FanChartView>? = null
        val latch = java.util.concurrent.CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            try {
                built = (preBuiltTree ?: FamilyTreeView(context)) to (preBuiltFan ?: FanChartView(context))
            } finally {
                latch.countDown()
            }
        }
        latch.await()
        return built ?: error("Could not initialize chart views on main thread")
    }
}
