package com.example.btproject2.ui.views

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.btproject2.R
import com.example.btproject2.models.Person
import com.example.btproject2.ui.activities.FamilyTreeView
import com.example.btproject2.utils.ThemePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Live Android device/emulator visual + interactive audit for Zero-Crossing Linked Reference Cards,
 * Tap-to-Trace Glowing Gold Arc Spotlight, Floating Banner controls, and Tree Legend parity
 * in BOTH Light Linen and Dark Obsidian themes.
 */
@RunWith(AndroidJUnit4::class)
class LinkedReferenceVisualAuditInstrumentationTest {

    private fun ojedaSapitanFamily(): List<Person> = listOf(
        Person(id = "ro", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1977", spouseId = "jsc"),
        Person(id = "jsc", firstName = "Jocelyn S.", lastName = "Compuesto", gender = "Female", birthDate = "1977", spouseId = "ro"),
        Person(id = "jco", firstName = "Juante C.", lastName = "Ojeda", gender = "Male", birthDate = "2000", fatherId = "ro", motherId = "jsc"),
        Person(id = "rco", firstName = "Rizaldy O.", lastName = "Ojeda Jr.", gender = "Male", birthDate = "2001", fatherId = "ro", motherId = "jsc", spouseId = "dan"),
        Person(id = "dan", firstName = "Daniella", lastName = "Tuazon", gender = "Female", birthDate = "2002", spouseId = "rco"),
        Person(id = "rica", firstName = "Rica", lastName = "Ojeda", gender = "Female", birthDate = "1999", fatherId = "ro", motherId = "jsc", spouseId = "fs"),
        Person(id = "fs", firstName = "Felix", lastName = "Sapitan", gender = "Male", birthDate = "1998", spouseId = "rica"),
        Person(id = "pcs", firstName = "Poe O.", lastName = "Sapitan", gender = "Female", birthDate = "2020", fatherId = "fs", motherId = "jsc"),
        Person(id = "js", firstName = "Jake", lastName = "Sapitan", gender = "Male", birthDate = "2021", fatherId = "fs", motherId = "rica"),
        Person(id = "fos", firstName = "Felix Jr.", lastName = "Sapitan", gender = "Male", birthDate = "2022", fatherId = "fs", motherId = "rica"),
        Person(id = "jp", firstName = "John Michael", lastName = "Ojeda", gender = "Male", birthDate = "2020", fatherId = "rco"),
        Person(id = "pdo", firstName = "Pieri D.", lastName = "Ojeda", gender = "Female", birthDate = "2021", fatherId = "rco", motherId = "dan"),
        Person(
            id = "dcp", firstName = "Dinis C.", lastName = "Populetion", gender = "Male", birthDate = "2026",
            fatherId = "jp", motherId = "jsc", isVerifiedConsanguineousBirth = true
        ),
        Person(
            id = "soo", firstName = "Select O.", lastName = "Ojeda", gender = "Male", birthDate = "2026",
            fatherId = "ro", motherId = "pdo", isVerifiedConsanguineousBirth = true
        )
    )

    private fun readField(obj: Any, name: String): Any? {
        val f = obj.javaClass.getDeclaredField(name)
        f.isAccessible = true
        return f.get(obj)
    }

    private fun readFloatField(obj: Any, name: String): Float {
        val f = obj.javaClass.getDeclaredField(name)
        f.isAccessible = true
        return f.getFloat(obj)
    }

    private fun invokeHandleTap(view: FamilyTreeView, sx: Float, sy: Float) {
        val m = view.javaClass.getDeclaredMethod("handleTap", Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        m.isAccessible = true
        m.invoke(view, sx, sy)
    }

    private fun worldToScreen(view: FamilyTreeView, wx: Float, wy: Float): Pair<Float, Float> {
        val scale = readFloatField(view, "scaleFactor")
        val offsetX = readFloatField(view, "offsetX")
        val offsetY = readFloatField(view, "offsetY")
        val canvasW = readFloatField(view, "canvasW")
        val margin = readFloatField(view, "MARGIN")
        val originX = offsetX + (view.width - canvasW) / 2f
        val originY = offsetY + margin / 2f
        val pivotX = view.width / 2f
        val pivotY = view.height / 2f
        val sx = (wx + originX - pivotX) * scale + pivotX
        val sy = (wy + originY - pivotY) * scale + pivotY
        return sx to sy
    }

    private fun saveBitmap(dir: File, filename: String, bmp: Bitmap) {
        val outFile = File(dir, filename)
        FileOutputStream(outFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
    }

    private fun renderTreeBitmap(view: FamilyTreeView, bgColor: Int): Bitmap {
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(bgColor)
        view.draw(c)
        return bmp
    }

    @Test
    fun renderOjedaSapitanLinkedRefAudit_lightAndDark_restAndTapToTrace() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val outDir = requireNotNull(ctx.getExternalFilesDir("visual_audit"))
        outDir.mkdirs()

        val family = ojedaSapitanFamily()
        var openedPersonId: String? = null
        var lightLinkedOriginAfterTap: String? = null
        var darkLinkedOriginAfterTap: String? = null
        var originAfterClose: String? = null
        var linkedRefCount = 0

        inst.runOnMainSync {
            val prevMode = ThemePreferences.getThemeMode(ctx)
            try {
                // ===== 1. LIGHT LINEN THEME =====
                ThemePreferences.setThemeMode(ctx, ThemePreferences.THEME_LIGHT)
                val lightView = FamilyTreeView(ctx, onOpenPerson = { openedPersonId = it })
                lightView.applyLightPalette()
                lightView.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
                )
                lightView.layout(0, 0, 1080, 1920)
                lightView.setPersons(family)
                lightView.resetView()

                @Suppress("UNCHECKED_CAST")
                val refs = readField(lightView, "precomputedLinkedRefs") as List<Any>
                linkedRefCount = refs.size

                // 1a. Light at rest (full overview)
                saveBitmap(outDir, "audit_linked_light_rest.png", renderTreeBitmap(lightView, Color.parseColor("#F5F2EB")))

                // 1b. Light Tap-to-Trace: tap JSC's ↗ Gen 1 Linked Reference Card beside JP
                val jscRefBesideJp = refs.first { ref ->
                    val spec = readField(ref, "spec")!!
                    readField(spec, "originPersonId") == "jsc" && readField(spec, "anchorParentId") == "jp"
                }
                val rx = readFloatField(jscRefBesideJp, "cx")
                val ry = readFloatField(jscRefBesideJp, "cy")
                val (tapSx, tapSy) = worldToScreen(lightView, rx, ry)
                invokeHandleTap(lightView, tapSx, tapSy)
                lightLinkedOriginAfterTap = readField(lightView, "activeLinkedOriginId") as String?
                saveBitmap(outDir, "audit_linked_light_tap_arc.png", renderTreeBitmap(lightView, Color.parseColor("#F5F2EB")))

                // Verify [Profile] button tap opens JSC's single profile, and [✕] dismisses spotlight
                val profileRect = readField(lightView, "linkedProfileBtnRect") as android.graphics.RectF
                val closeRect = readField(lightView, "linkedCloseBtnRect") as android.graphics.RectF
                assertTrue("Floating banner Profile button must be laid out after draw", !profileRect.isEmpty)
                assertTrue("Floating banner Close button must be laid out after draw", !closeRect.isEmpty)
                invokeHandleTap(lightView, profileRect.centerX(), profileRect.centerY())
                invokeHandleTap(lightView, closeRect.centerX(), closeRect.centerY())
                originAfterClose = readField(lightView, "activeLinkedOriginId") as String?

                // 1c. Light Close-up zoomed in on Gen 2-4 (scale 0.85) so details are razor sharp
                val scaleField = lightView.javaClass.getDeclaredField("scaleFactor").apply { isAccessible = true }
                scaleField.setFloat(lightView, 0.82f)
                saveBitmap(outDir, "audit_linked_light_closeup.png", renderTreeBitmap(lightView, Color.parseColor("#F5F2EB")))

                // ===== 2. DARK OBSIDIAN THEME =====
                ThemePreferences.setThemeMode(ctx, ThemePreferences.THEME_DARK)
                val darkView = FamilyTreeView(ctx)
                darkView.applyDarkPalette()
                darkView.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
                )
                darkView.layout(0, 0, 1080, 1920)
                darkView.setPersons(family)
                darkView.resetView()

                // 2a. Dark at rest
                saveBitmap(outDir, "audit_linked_dark_rest.png", renderTreeBitmap(darkView, Color.parseColor("#11100E")))

                // 2b. Dark Tap-to-Trace: tap RO's ↗ Gen 1 Linked Reference Card beside PDO
                @Suppress("UNCHECKED_CAST")
                val darkRefs = readField(darkView, "precomputedLinkedRefs") as List<Any>
                val roRefBesidePdo = darkRefs.first { ref ->
                    val spec = readField(ref, "spec")!!
                    readField(spec, "originPersonId") == "ro" && readField(spec, "anchorParentId") == "pdo"
                }
                val (roSx, roSy) = worldToScreen(darkView, readFloatField(roRefBesidePdo, "cx"), readFloatField(roRefBesidePdo, "cy"))
                invokeHandleTap(darkView, roSx, roSy)
                darkLinkedOriginAfterTap = readField(darkView, "activeLinkedOriginId") as String?
                saveBitmap(outDir, "audit_linked_dark_tap_arc.png", renderTreeBitmap(darkView, Color.parseColor("#11100E")))

                // ===== 3. TREE LEGEND DIALOG (LIGHT & DARK — bottom section with new entries) =====
                fun renderLegend(nightModeFlag: Int, filename: String, bgHex: String) {
                    val cfg = Configuration(ctx.resources.configuration).apply {
                        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightModeFlag
                    }
                    val themedCtx = ContextThemeWrapper(ctx.createConfigurationContext(cfg), R.style.Theme_BTProject2)
                    val root = LayoutInflater.from(themedCtx).inflate(R.layout.dialog_tree_legend, null)
                    // Expand the ScrollView content fully so we inspect the entire bottom section cleanly
                    val scroll = (0 until (root as LinearLayout).childCount)
                        .map { root.getChildAt(it) }
                        .filterIsInstance<ScrollView>()
                        .firstOrNull()
                    val inner = scroll?.getChildAt(0) as? LinearLayout
                    val target = inner ?: root
                    target.measure(
                        View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                    )
                    target.layout(0, 0, 960, target.measuredHeight)
                    // Capture the bottom 1500px containing Section 2 (Unmarried Co-Parents Chip, Pedigree Collapse, Linked Reference Card)
                    val totalH = target.measuredHeight
                    val cropH = minOf(totalH, 1650)
                    val cropStartY = (totalH - cropH).coerceAtLeast(0)
                    val bmp = Bitmap.createBitmap(960, cropH, Bitmap.Config.ARGB_8888)
                    val c = Canvas(bmp)
                    c.drawColor(Color.parseColor(bgHex))
                    c.translate(0f, -cropStartY.toFloat())
                    target.draw(c)
                    saveBitmap(outDir, filename, bmp)
                }

                renderLegend(Configuration.UI_MODE_NIGHT_NO, "audit_legend_light.png", "#FAF8F5")
                renderLegend(Configuration.UI_MODE_NIGHT_YES, "audit_legend_dark.png", "#1A1816")
            } finally {
                ThemePreferences.setThemeMode(ctx, prevMode)
            }
        }

        assertEquals("Expected 3 Linked Reference Cards for Ojeda/Sapitan clan", 3, linkedRefCount)
        assertEquals("Tapping JSC ref card must spotlight JSC", "jsc", lightLinkedOriginAfterTap)
        assertEquals("Tapping [Profile] on floating banner must open JSC's single profile", "jsc", openedPersonId)
        assertNull("Tapping [✕] on floating banner must dismiss spotlight", originAfterClose)
        assertEquals("Tapping RO ref card in Dark mode must spotlight RO", "ro", darkLinkedOriginAfterTap)
        assertNotNull(File(outDir, "audit_linked_light_rest.png").takeIf { it.exists() && it.length() > 1000 })
    }

    @Test
    fun renderPersonalVsMergedClanAudit_lightAndDark_andStemAboveMotherBadge() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val outDir = requireNotNull(ctx.getExternalFilesDir("visual_audit"))
        outDir.mkdirs()

        val maloneVance = listOf(
            Person(id = "arthur", firstName = "Arthur", lastName = "Malone", gender = "Male", birthDate = "1935", deathDate = "2015-08-19", isLiving = false, spouseId = "eleanor"),
            Person(id = "eleanor", firstName = "Eleanor", lastName = "Malone", gender = "Female", birthDate = "1938", spouseId = "arthur"),
            Person(id = "vance_dad", firstName = "Edward", lastName = "Vance", gender = "Male", birthDate = "1936", spouseId = "vance_mom"),
            Person(id = "vance_mom", firstName = "Clara", lastName = "Vance", gender = "Female", birthDate = "1939", spouseId = "vance_dad"),
            Person(id = "elena", firstName = "Elena", lastName = "Malone", gender = "Female", birthDate = "1957", fatherId = "arthur", motherId = "eleanor"),
            Person(id = "mark", firstName = "Mark", lastName = "Malone", gender = "Male", birthDate = "1958", fatherId = "arthur", motherId = "eleanor"),
            Person(id = "robert", firstName = "Robert", lastName = "Malone", gender = "Male", birthDate = "1960", fatherId = "arthur", motherId = "eleanor", spouseId = "grace"),
            Person(id = "grace", firstName = "Grace", lastName = "Vance", gender = "Female", birthDate = "1963", deathDate = "2021-05-14", isLiving = false, fatherId = "vance_dad", motherId = "vance_mom", spouseId = "robert"),
            Person(id = "vance_sib", firstName = "Victor", lastName = "Vance", gender = "Male", birthDate = "1966", fatherId = "vance_dad", motherId = "vance_mom"),
            Person(id = "karl", firstName = "Karl", lastName = "Malone", gender = "Male", birthDate = "1990", fatherId = "robert", motherId = "grace")
        )

        var personalClanPillCount = -1
        var mergedClanPillCount = -1

        inst.runOnMainSync {
            val prevMode = ThemePreferences.getThemeMode(ctx)
            try {
                // 1. PERSONAL TREE MODE (Dark & Light) -> ZERO "Open Vance Tree" pills, all 3 Vance relatives visible directly
                ThemePreferences.setThemeMode(ctx, ThemePreferences.THEME_DARK)
                val personalDark = FamilyTreeView(ctx)
                personalDark.applyDarkPalette()
                personalDark.setMergedClanSpaceMode(false)
                personalDark.setShowKinshipLabels(true)
                personalDark.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
                )
                personalDark.layout(0, 0, 1080, 1920)
                personalDark.setDataAndMode(maloneVance, "MAIN", emptySet(), null, "karl")
                personalDark.resetView()
                @Suppress("UNCHECKED_CAST")
                personalClanPillCount = (readField(personalDark, "precomputedClanPills") as List<Any>).size
                saveBitmap(outDir, "audit_personal_malone_dark.png", renderTreeBitmap(personalDark, Color.parseColor("#11100E")))

                ThemePreferences.setThemeMode(ctx, ThemePreferences.THEME_LIGHT)
                personalDark.applyLightPalette()
                saveBitmap(outDir, "audit_personal_malone_light.png", renderTreeBitmap(personalDark, Color.parseColor("#F5F2EB")))

                // 2. MERGED CLAN SPACE MODE (Dark & Light, zoomed on Grace Vance) -> "Open Vance Tree (3)" visible, stem clears "Mother" badge!
                ThemePreferences.setThemeMode(ctx, ThemePreferences.THEME_DARK)
                val mergedView = FamilyTreeView(ctx)
                mergedView.applyDarkPalette()
                mergedView.setMergedClanSpaceMode(true)
                mergedView.setShowKinshipLabels(true)
                mergedView.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
                )
                mergedView.layout(0, 0, 1080, 1920)
                mergedView.setDataAndMode(maloneVance, "MAIN", emptySet(), null, "karl")
                mergedView.resetView()
                @Suppress("UNCHECKED_CAST")
                mergedClanPillCount = (readField(mergedView, "precomputedClanPills") as List<Any>).size
                saveBitmap(outDir, "audit_merged_malone_dark.png", renderTreeBitmap(mergedView, Color.parseColor("#11100E")))

                ThemePreferences.setThemeMode(ctx, ThemePreferences.THEME_LIGHT)
                mergedView.applyLightPalette()
                saveBitmap(outDir, "audit_merged_malone_light.png", renderTreeBitmap(mergedView, Color.parseColor("#F5F2EB")))
            } finally {
                ThemePreferences.setThemeMode(ctx, prevMode)
            }
        }

        assertEquals("Personal Tree must have ZERO 'Open ... Tree' clan pills", 0, personalClanPillCount)
        assertEquals("Merged Clan Space must have 1 'Open Vance Tree' clan pill", 1, mergedClanPillCount)
    }

    @Test
    fun renderBloodlineTracingLiveAudit_lightAndDark_midWaveAndComplete() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val outDir = requireNotNull(ctx.getExternalFilesDir("visual_audit"))
        outDir.mkdirs()

        val maloneLive = listOf(
            Person(id = "am", firstName = "Arthur", lastName = "Malone", gender = "Male", birthDate = "1935", spouseId = "bh"),
            Person(id = "bh", firstName = "Beatrice", lastName = "Hayes", gender = "Female", birthDate = "1938", spouseId = "am"),
            Person(id = "tm", firstName = "Thomas", lastName = "Malone", gender = "Male", birthDate = "1958", fatherId = "am", motherId = "bh"),
            Person(id = "cm", firstName = "Clara", lastName = "Malone", gender = "Female", birthDate = "1960", fatherId = "am", motherId = "bh"),
            Person(id = "dm", firstName = "David", lastName = "Malone", gender = "Male", birthDate = "1962", fatherId = "am", motherId = "bh"),
            Person(id = "rm", firstName = "Richard", lastName = "Malone", gender = "Male", birthDate = "1964", fatherId = "am"),
            Person(id = "km", firstName = "Karl", lastName = "Malone", gender = "Male", birthDate = "1990", fatherId = "rm"),
            Person(id = "em", firstName = "Elena", lastName = "Malone", gender = "Female", birthDate = "1992", fatherId = "rm"),
            Person(id = "lm", firstName = "Lucas", lastName = "Malone", gender = "Male", birthDate = "1989", fatherId = "tm"),
            Person(id = "sm", firstName = "Sofia", lastName = "Malone", gender = "Female", birthDate = "1991", fatherId = "tm")
        )
        val explorerState = requireNotNull(
            com.example.btproject2.engine.GenerationBloodlineExplorerEngine.buildState(
                persons = maloneLive,
                anchorId = "am",
                requestedDirection = com.example.btproject2.engine.GenerationBloodlineExplorerEngine.TraceDirection.DESCENDANTS,
                requestedGenDepth = 3
            )
        )

        inst.runOnMainSync {
            val prevMode = ThemePreferences.getThemeMode(ctx)
            try {
                fun captureCanvas(dark: Boolean, prefix: String) {
                    ThemePreferences.setThemeMode(ctx, if (dark) ThemePreferences.THEME_DARK else ThemePreferences.THEME_LIGHT)
                    val cfg = Configuration(ctx.resources.configuration).apply {
                        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                            (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
                    }
                    val themedCtx = ContextThemeWrapper(ctx.createConfigurationContext(cfg), R.style.Theme_BTProject2)
                    val v = GenerationBloodlineCanvasView(themedCtx)
                    v.refreshThemeColors()
                    v.measure(
                        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY)
                    )
                    v.layout(0, 0, 1080, 1400)
                    v.setExplorerState(explorerState, restartAnimation = false)
                    v.fitEntireTree()
                    // Snap camera immediately so full tree is framed crisply
                    val snap = v.javaClass.getDeclaredMethod("snapCameraToTarget").apply { isAccessible = true }
                    snap.invoke(v)

                    // Mid-wave Stage 0 (t = 0.24: orbs splitting left & right cleanly!)
                    v.scrubTo(0.24f)
                    snap.invoke(v)
                    val bmpMid = Bitmap.createBitmap(1080, 1400, Bitmap.Config.ARGB_8888)
                    v.draw(Canvas(bmpMid))
                    saveBitmap(outDir, "${prefix}_midwave.png", bmpMid)

                    // Completed wave (t = 1.0: full golden/copper uniform glow!)
                    v.scrubTo(1.0f)
                    snap.invoke(v)
                    val bmpFull = Bitmap.createBitmap(1080, 1400, Bitmap.Config.ARGB_8888)
                    v.draw(Canvas(bmpFull))
                    saveBitmap(outDir, "${prefix}_complete.png", bmpFull)
                }

                captureCanvas(dark = true, prefix = "audit_bloodline_live_dark")
                captureCanvas(dark = false, prefix = "audit_bloodline_live_light")
            } finally {
                ThemePreferences.setThemeMode(ctx, prevMode)
            }
        }
        assertNotNull(File(outDir, "audit_bloodline_live_dark_midwave.png").takeIf { it.exists() && it.length() > 1000 })
    }

    @Test
    fun renderRealUnmarriedOjedaAndStressTestAudit_darkAndLight() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val outDir = requireNotNull(ctx.getExternalFilesDir("visual_audit"))
        outDir.mkdirs()

        // Exact real-world Ojeda/Sapitan branch (Felvin & Rica UNMARRIED + Jocelyn S. cross-gen + DS solo + Lana sole + Felvin adopts Lana!)
        val realOjedaUnmarried = listOf(
            Person(id = "ro", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1977", spouseId = "jsc"),
            Person(id = "jsc", firstName = "Jocelyn S.", lastName = "Compuesto", gender = "Female", birthDate = "1977", spouseId = "ro"),
            Person(id = "fs_dad", firstName = "Roberto", lastName = "Sapitan Sr.", gender = "Male", birthDate = "1975"),
            Person(id = "rica", firstName = "Rica C.", lastName = "Ojeda", gender = "Female", birthDate = "2000", fatherId = "ro", motherId = "jsc"),
            Person(id = "fs", firstName = "Felvin", lastName = "Sapitan", gender = "Male", birthDate = "1999", fatherId = "fs_dad"),
            Person(id = "ds", firstName = "D.", lastName = "Sapitan", gender = "Male", birthDate = "2021", fatherId = "fs"),
            Person(id = "poe", firstName = "Poe", lastName = "Sapitan", gender = "Male", birthDate = "2020", fatherId = "fs", motherId = "jsc"),
            Person(id = "fos", firstName = "Felvin O.", lastName = "Sapitan", gender = "Male", birthDate = "2022", fatherId = "fs", motherId = "rica"),
            Person(id = "so", firstName = "Sarah", lastName = "Ojeda", gender = "Female", birthDate = "2024", fatherId = "fs", motherId = "rica"),
            Person(id = "los", firstName = "Lana O.", lastName = "Sapitan", gender = "Female", birthDate = "2023", motherId = "rica", adoptiveFatherId = "fs")
        )

        // Panelist Stress Test: 3 simultaneous RA 11642 adoptions + unmarried co-parents + cross-gen linked ref + solo kids!
        val stressTree = listOf(
            Person(id = "ro", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1977", spouseId = "jsc"),
            Person(id = "jsc", firstName = "Jocelyn S.", lastName = "Compuesto", gender = "Female", birthDate = "1977", spouseId = "ro"),
            Person(id = "fs_dad", firstName = "Roberto", lastName = "Sapitan Sr.", gender = "Male", birthDate = "1975"),
            Person(id = "rica", firstName = "Rica C.", lastName = "Ojeda", gender = "Female", birthDate = "2000", fatherId = "ro", motherId = "jsc"),
            Person(id = "fs", firstName = "Felvin", lastName = "Sapitan", gender = "Male", birthDate = "1999", fatherId = "fs_dad"),
            Person(id = "ds", firstName = "D.", lastName = "Sapitan", gender = "Male", birthDate = "2021", fatherId = "fs", adoptiveMotherId = "rica"),
            Person(id = "poe", firstName = "Poe", lastName = "Sapitan", gender = "Male", birthDate = "2020", fatherId = "fs", motherId = "jsc"),
            Person(id = "fos", firstName = "Felvin O.", lastName = "Sapitan", gender = "Male", birthDate = "2022", fatherId = "fs", motherId = "rica"),
            Person(id = "so", firstName = "Sarah", lastName = "Ojeda", gender = "Female", birthDate = "2024", fatherId = "fs", motherId = "rica"),
            Person(id = "los", firstName = "Lana O.", lastName = "Sapitan", gender = "Female", birthDate = "2023", motherId = "rica", adoptiveFatherId = "fs"),
            Person(id = "ex", firstName = "Maya", lastName = "Ojeda", gender = "Female", birthDate = "2025", motherId = "rica", adoptiveFatherId = "fs")
        )

        var routedAdoptiveCount = 0
        var stressAdoptiveCount = 0

        inst.runOnMainSync {
            val prevMode = ThemePreferences.getThemeMode(ctx)
            try {
                fun captureTree(family: List<Person>, dark: Boolean, filename: String, closeUpFile: String? = null): Int {
                    ThemePreferences.setThemeMode(ctx, if (dark) ThemePreferences.THEME_DARK else ThemePreferences.THEME_LIGHT)
                    val v = FamilyTreeView(ctx)
                    if (dark) v.applyDarkPalette() else v.applyLightPalette()
                    v.measure(
                        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY)
                    )
                    v.layout(0, 0, 1080, 1600)
                    v.setPersons(family)
                    v.resetView()
                    val bg = if (dark) Color.parseColor("#11100E") else Color.parseColor("#F5F2EB")
                    saveBitmap(outDir, filename, renderTreeBitmap(v, bg))

                    if (closeUpFile != null) {
                        val scaleF = v.javaClass.getDeclaredField("scaleFactor").apply { isAccessible = true }
                        scaleF.setFloat(v, 0.92f)
                        saveBitmap(outDir, closeUpFile, renderTreeBitmap(v, bg))
                    }
                    @Suppress("UNCHECKED_CAST")
                    val routed = readField(v, "precomputedRoutedAdoptives") as List<Any>
                    return routed.size
                }

                routedAdoptiveCount = captureTree(realOjedaUnmarried, dark = true, filename = "audit_unmarried_90deg_dark.png", closeUpFile = "audit_unmarried_90deg_dark_closeup.png")
                captureTree(realOjedaUnmarried, dark = false, filename = "audit_unmarried_90deg_light.png", closeUpFile = "audit_unmarried_90deg_light_closeup.png")

                stressAdoptiveCount = captureTree(stressTree, dark = true, filename = "audit_stress_90deg_dark.png")
                captureTree(stressTree, dark = false, filename = "audit_stress_90deg_light.png")
            } finally {
                ThemePreferences.setThemeMode(ctx, prevMode)
            }
        }

        assertEquals("Real Ojeda unmarried tree must render 1 formal 90° stepped adoptive path", 1, routedAdoptiveCount)
        assertEquals("Stress test tree must render 3 stacked 90° stepped adoptive paths", 3, stressAdoptiveCount)
        assertNotNull(File(outDir, "audit_unmarried_90deg_dark.png").takeIf { it.exists() && it.length() > 1000 })
        assertNotNull(File(outDir, "audit_unmarried_90deg_light.png").takeIf { it.exists() && it.length() > 1000 })
        assertNotNull(File(outDir, "audit_stress_90deg_dark.png").takeIf { it.exists() && it.length() > 1000 })
    }

    @Test
    fun renderUnifiedZeroOverlapAllScenarios_lightAndDark() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val outDir = requireNotNull(ctx.getExternalFilesDir("visual_audit"))
        outDir.mkdirs()

        // Scenario A: Exact Live Bug Screenshot — Gen 1 Solid Bio Bus vs. Gen 2 Dashed Relative Adoption!
        val relativeAdoptionGen1To2 = listOf(
            Person(id = "ro", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1977", spouseId = "jsc"),
            Person(id = "jsc", firstName = "Jocelyn S.", lastName = "Compuesto", gender = "Female", birthDate = "1977", spouseId = "ro"),
            Person(id = "uncle", firstName = "Juante C.", lastName = "Ojeda", gender = "Male", birthDate = "1998", fatherId = "ro", motherId = "jsc"),
            Person(id = "rica", firstName = "Rica C.", lastName = "Ojeda", gender = "Female", birthDate = "2000", fatherId = "ro", motherId = "jsc"),
            Person(id = "marco", firstName = "Marco", lastName = "Ojeda", gender = "Male", birthDate = "2002", fatherId = "ro", motherId = "jsc"),
            Person(id = "c1", firstName = "Aldrin", lastName = "Ojeda", gender = "Male", birthDate = "2020", fatherId = "uncle"),
            Person(id = "c2", firstName = "Bea", lastName = "Ojeda", gender = "Female", birthDate = "2021", motherId = "rica"),
            Person(id = "niece", firstName = "Lana O.", lastName = "Ojeda", gender = "Female", birthDate = "2022", fatherId = "marco", adoptiveFatherId = "uncle"),
            Person(id = "g4", firstName = "Baby", lastName = "Ojeda", gender = "Female", birthDate = "2025", motherId = "niece")
        )

        // Scenario B: Real Ojeda/Sapitan Unmarried + Jocelyn Linked Ref + Underneath 0-Crossing Bottom Highway (Felvin -> Lana!)
        val ojedaUnderneathZeroCrossing = listOf(
            Person(id = "ro", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1977", spouseId = "jsc"),
            Person(id = "jsc", firstName = "Jocelyn S.", lastName = "Compuesto", gender = "Female", birthDate = "1977", spouseId = "ro"),
            Person(id = "fs_dad", firstName = "Roberto", lastName = "Sapitan Sr.", gender = "Male", birthDate = "1975"),
            Person(id = "rica", firstName = "Rica C.", lastName = "Ojeda", gender = "Female", birthDate = "2000", fatherId = "ro", motherId = "jsc"),
            Person(id = "fs", firstName = "Felvin", lastName = "Sapitan", gender = "Male", birthDate = "1999", fatherId = "fs_dad"),
            Person(id = "ds", firstName = "D.", lastName = "Sapitan", gender = "Male", birthDate = "2021", fatherId = "fs"),
            Person(id = "poe", firstName = "Poe", lastName = "Sapitan", gender = "Male", birthDate = "2020", fatherId = "fs", motherId = "jsc"),
            Person(id = "fos", firstName = "Felvin O.", lastName = "Sapitan", gender = "Male", birthDate = "2022", fatherId = "fs", motherId = "rica"),
            Person(id = "so", firstName = "Sarah", lastName = "Ojeda", gender = "Female", birthDate = "2024", fatherId = "fs", motherId = "rica"),
            Person(id = "los", firstName = "Lana O.", lastName = "Sapitan", gender = "Female", birthDate = "2023", motherId = "rica", adoptiveFatherId = "fs")
        )

        // Scenario C: Ojeda/Sapitan + Gen 4 Grandchild Added -> Smart 3-Highway Auto-Switch to Unified Upper Highway!
        val ojedaWithGen4 = ojedaUnderneathZeroCrossing + listOf(
            Person(id = "g4_kid", firstName = "Liam", lastName = "Sapitan", gender = "Male", birthDate = "2026", motherId = "los")
        )

        // Scenario D: Grandparent Gen 1 -> Grandchild Gen 3 Skip Over Gen 2 + Same-Row Sibling Adoption!
        val multiGenAndSameRow = listOf(
            Person(id = "gp", firstName = "Eduardo", lastName = "Cruz", gender = "Male", birthDate = "1955", spouseId = "gm"),
            Person(id = "gm", firstName = "Lucia", lastName = "Cruz", gender = "Female", birthDate = "1958", spouseId = "gp"),
            Person(id = "s1", firstName = "Mateo", lastName = "Cruz", gender = "Male", birthDate = "1980", fatherId = "gp", motherId = "gm"),
            Person(id = "s2", firstName = "Elena", lastName = "Cruz", gender = "Female", birthDate = "1983", fatherId = "gp", motherId = "gm"),
            Person(id = "s3", firstName = "Sofia", lastName = "Cruz", gender = "Female", birthDate = "1996", fatherId = "gp", motherId = "gm", adoptiveFatherId = "s1"),
            Person(id = "gc1", firstName = "Noel", lastName = "Cruz", gender = "Male", birthDate = "2008", fatherId = "s1"),
            Person(id = "gc2", firstName = "Mina", lastName = "Cruz", gender = "Female", birthDate = "2010", motherId = "s2", adoptiveFatherId = "gp"),
            Person(id = "g4x", firstName = "Theo", lastName = "Cruz", gender = "Male", birthDate = "2026", motherId = "gc2")
        )

        // Scenario E: Triple X-Crossing Adoptive Stress Test
        val tripleXStress = listOf(
            Person(id = "ro", firstName = "Rizaldy", lastName = "Ojeda Sr.", gender = "Male", birthDate = "1977", spouseId = "jsc"),
            Person(id = "jsc", firstName = "Jocelyn S.", lastName = "Compuesto", gender = "Female", birthDate = "1977", spouseId = "ro"),
            Person(id = "fs_dad", firstName = "Roberto", lastName = "Sapitan Sr.", gender = "Male", birthDate = "1975"),
            Person(id = "rica", firstName = "Rica C.", lastName = "Ojeda", gender = "Female", birthDate = "2000", fatherId = "ro", motherId = "jsc"),
            Person(id = "fs", firstName = "Felvin", lastName = "Sapitan", gender = "Male", birthDate = "1999", fatherId = "fs_dad"),
            Person(id = "ds", firstName = "D.", lastName = "Sapitan", gender = "Male", birthDate = "2021", fatherId = "fs", adoptiveMotherId = "rica"),
            Person(id = "poe", firstName = "Poe", lastName = "Sapitan", gender = "Male", birthDate = "2020", fatherId = "fs", motherId = "jsc"),
            Person(id = "fos", firstName = "Felvin O.", lastName = "Sapitan", gender = "Male", birthDate = "2022", fatherId = "fs", motherId = "rica"),
            Person(id = "so", firstName = "Sarah", lastName = "Ojeda", gender = "Female", birthDate = "2024", fatherId = "fs", motherId = "rica"),
            Person(id = "los", firstName = "Lana O.", lastName = "Sapitan", gender = "Female", birthDate = "2023", motherId = "rica", adoptiveFatherId = "fs"),
            Person(id = "ex", firstName = "Maya", lastName = "Ojeda", gender = "Female", birthDate = "2025", motherId = "rica", adoptiveFatherId = "fs")
        )

        val auditFailures = mutableListOf<String>()

        inst.runOnMainSync {
            val prevMode = ThemePreferences.getThemeMode(ctx)
            try {
                fun captureScenario(
                    tag: String,
                    persons: List<Person>,
                    dark: Boolean,
                    zoomCloseUp: Boolean = false
                ) {
                    ThemePreferences.setThemeMode(ctx, if (dark) ThemePreferences.THEME_DARK else ThemePreferences.THEME_LIGHT)
                    val v = FamilyTreeView(ctx)
                    if (dark) v.applyDarkPalette() else v.applyLightPalette()
                    v.measure(
                        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY)
                    )
                    v.layout(0, 0, 1080, 1600)
                    v.setPersons(persons)
                    v.resetView()
                    val bg = if (dark) Color.parseColor("#11100E") else Color.parseColor("#F5F2EB")
                    val themeSuffix = if (dark) "dark" else "light"
                    saveBitmap(outDir, "unified_${tag}_${themeSuffix}.png", renderTreeBitmap(v, bg))

                    val audit = v.getLastRoutingAudit()
                    if (audit == null || !audit.isClean) {
                        auditFailures.add(
                            "[$tag/$themeSuffix] audit=$audit"
                        )
                    }

                    if (zoomCloseUp) {
                        val scaleF = v.javaClass.getDeclaredField("scaleFactor").apply { isAccessible = true }
                        scaleF.setFloat(v, 1.05f)
                        saveBitmap(outDir, "unified_${tag}_${themeSuffix}_closeup.png", renderTreeBitmap(v, bg))
                    }
                }

                captureScenario("s1_relative_adopt", relativeAdoptionGen1To2, dark = false, zoomCloseUp = true)
                captureScenario("s1_relative_adopt", relativeAdoptionGen1To2, dark = true, zoomCloseUp = true)

                // Scenario B (BOTH Live Toggle States!):
                //   s2b_ojeda_unfolded_minus -> "+2" OPEN ("−"): Center-anchored T-brackets + Flush Rim Upper Highway!
                //   s2a_ojeda_folded_plus2   -> "+2" FOLDED ("+2"): 0-Crossing Underneath Bottom Highway + Solid Collar!
                //   AND re-tap "+2" back to OPEN to verify the exact user click transition!
                fun captureOjedaFoldToggleBothStates(dark: Boolean) {
                    ThemePreferences.setThemeMode(ctx, if (dark) ThemePreferences.THEME_DARK else ThemePreferences.THEME_LIGHT)
                    val v = FamilyTreeView(ctx)
                    if (dark) v.applyDarkPalette() else v.applyLightPalette()
                    v.measure(
                        View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY)
                    )
                    v.layout(0, 0, 1080, 1600)
                    v.setPersons(ojedaUnderneathZeroCrossing)
                    v.resetView()
                    val bg = if (dark) Color.parseColor("#11100E") else Color.parseColor("#F5F2EB")
                    val themeSuffix = if (dark) "dark" else "light"

                    fun findUnmarriedFoldBubble(): Any {
                        @Suppress("UNCHECKED_CAST")
                        val unmList = readField(v, "precomputedUnmarriedUnions") as List<Any>
                        val unm = unmList.first()
                        val chipCx = readFloatField(unm, "chipCx")
                        @Suppress("UNCHECKED_CAST")
                        val bubbles = readField(v, "precomputedFoldBubbles") as List<Any>
                        return bubbles.minBy { kotlin.math.abs(readFloatField(it, "cx") - chipCx) }
                    }

                    // Ensure we capture UNFOLDED ("−") first
                    var fb = findUnmarriedFoldBubble()
                    if (readField(fb, "isFolded") as Boolean) {
                        val (fx, fy) = worldToScreen(v, readFloatField(fb, "cx"), readFloatField(fb, "cy"))
                        invokeHandleTap(v, fx, fy)
                        v.resetView()
                    }
                    saveBitmap(outDir, "unified_s2b_ojeda_unfolded_minus_${themeSuffix}.png", renderTreeBitmap(v, bg))
                    v.getLastRoutingAudit().let { audit ->
                        if (audit == null || !audit.isClean) auditFailures.add("[s2b_ojeda_unfolded_minus/$themeSuffix] audit=$audit")
                    }
                    val scaleF = v.javaClass.getDeclaredField("scaleFactor").apply { isAccessible = true }
                    val prevScale = scaleF.getFloat(v)
                    scaleF.setFloat(v, 1.05f)
                    saveBitmap(outDir, "unified_s2b_ojeda_unfolded_minus_${themeSuffix}_closeup.png", renderTreeBitmap(v, bg))
                    scaleF.setFloat(v, prevScale)

                    // Tap "−" to FOLD into "+2"
                    fb = findUnmarriedFoldBubble()
                    val (fx1, fy1) = worldToScreen(v, readFloatField(fb, "cx"), readFloatField(fb, "cy"))
                    invokeHandleTap(v, fx1, fy1)
                    v.resetView()
                    fb = findUnmarriedFoldBubble()
                    if (!(readField(fb, "isFolded") as Boolean)) {
                        auditFailures.add("[s2a_ojeda_folded_plus2/$themeSuffix] expected Unmarried union to fold to +2 after tap")
                    }
                    saveBitmap(outDir, "unified_s2a_ojeda_folded_plus2_${themeSuffix}.png", renderTreeBitmap(v, bg))
                    v.getLastRoutingAudit().let { audit ->
                        if (audit == null || !audit.isClean) auditFailures.add("[s2a_ojeda_folded_plus2/$themeSuffix] audit=$audit")
                    }
                    scaleF.setFloat(v, 1.05f)
                    saveBitmap(outDir, "unified_s2a_ojeda_folded_plus2_${themeSuffix}_closeup.png", renderTreeBitmap(v, bg))
                    scaleF.setFloat(v, prevScale)

                    // Tap "+2" again to UNFOLD back open (exact user click flow!) and assert 100% clean!
                    fb = findUnmarriedFoldBubble()
                    val (fx2, fy2) = worldToScreen(v, readFloatField(fb, "cx"), readFloatField(fb, "cy"))
                    invokeHandleTap(v, fx2, fy2)
                    v.resetView()
                    fb = findUnmarriedFoldBubble()
                    if (readField(fb, "isFolded") as Boolean) {
                        auditFailures.add("[s2b_reopen/$themeSuffix] expected Unmarried union to reopen after clicking +2")
                    }
                    v.getLastRoutingAudit().let { audit ->
                        if (audit == null || !audit.isClean) auditFailures.add("[s2b_reopen/$themeSuffix] audit=$audit")
                    }
                }
                captureOjedaFoldToggleBothStates(dark = false)
                captureOjedaFoldToggleBothStates(dark = true)

                captureScenario("s3_ojeda_gen4", ojedaWithGen4, dark = false, zoomCloseUp = true)
                captureScenario("s3_ojeda_gen4", ojedaWithGen4, dark = true, zoomCloseUp = true)

                captureScenario("s4_multigen_samerow", multiGenAndSameRow, dark = false, zoomCloseUp = false)
                captureScenario("s4_multigen_samerow", multiGenAndSameRow, dark = true, zoomCloseUp = false)

                captureScenario("s5_triple_x_stress", tripleXStress, dark = false, zoomCloseUp = true)
                captureScenario("s5_triple_x_stress", tripleXStress, dark = true, zoomCloseUp = true)
            } finally {
                ThemePreferences.setThemeMode(ctx, prevMode)
            }
        }

        assertTrue(
            "Stage-6 Zero-Overlap Inspector found violations on REAL Android FamilyTreeView:\n${auditFailures.joinToString("\n")}",
            auditFailures.isEmpty()
        )
    }
}
