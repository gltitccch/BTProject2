package com.example.btproject2.ui.views

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.btproject2.engine.GenerationBloodlineExplorerEngine
import com.example.btproject2.models.Person
import com.example.btproject2.ui.activities.FamilyTreeView
import com.example.btproject2.utils.ThemePreferences
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Live Android emulator visual & Stage-6 routing audit for Adaptive Direction D across
 * Interactive Tree (FamilyTreeView) and Bloodline Trace (GenerationBloodlineCanvasView)
 * in BOTH Light Linen and Dark Forest themes.
 */
@RunWith(AndroidJUnit4::class)
class AdaptiveDirectionDVisualAuditTest {

    private fun saveBitmap(dir: File, filename: String, bmp: Bitmap) {
        val outFile = File(dir, filename)
        FileOutputStream(outFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
    }

    private fun renderViewBitmap(view: View, bgColor: Int): Bitmap {
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(bgColor)
        view.draw(c)
        return bmp
    }

    private fun renderTreeScenario(
        dir: File,
        name: String,
        persons: List<Person>,
        focalId: String?,
        allAuditErrors: MutableList<String>,
        assertCleanAudit: Boolean = true
    ) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext

        inst.runOnMainSync {
            val prevMode = ThemePreferences.getThemeMode(ctx)
            try {
                // Light Linen
                ThemePreferences.setThemeMode(ctx, ThemePreferences.THEME_LIGHT)
                val lightView = FamilyTreeView(ctx, onOpenPerson = {})
                lightView.applyLightPalette()
                lightView.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY)
                )
                lightView.layout(0, 0, 1080, 1440)
                lightView.setPersons(persons)
                if (focalId != null) lightView.centerOnPerson(focalId, animate = false, updateFocal = true)
                lightView.resetView()
                saveBitmap(dir, "${name}_light.png", renderViewBitmap(lightView, Color.parseColor("#F5F2EB")))
                val lightAudit = lightView.getLastRoutingAudit()
                if (assertCleanAudit && lightAudit != null && !lightAudit.isClean) {
                    allAuditErrors.add(
                        "$name LIGHT audit failed: nonOrtho=${lightAudit.nonOrthogonalSegments}, " +
                            "hOver=${lightAudit.horizontalOverlaps}, vOver=${lightAudit.verticalOverlaps}, " +
                            "cardHits=${lightAudit.cardOrNameHits}, pillHits=${lightAudit.pillHits}, " +
                            "missingGaps=${lightAudit.uncoveredCrossings}"
                    )
                }

                // Dark Forest
                ThemePreferences.setThemeMode(ctx, ThemePreferences.THEME_DARK)
                val darkView = FamilyTreeView(ctx, onOpenPerson = {})
                darkView.applyDarkPalette()
                darkView.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY)
                )
                darkView.layout(0, 0, 1080, 1440)
                darkView.setPersons(persons)
                if (focalId != null) darkView.centerOnPerson(focalId, animate = false, updateFocal = true)
                darkView.resetView()
                saveBitmap(dir, "${name}_dark.png", renderViewBitmap(darkView, Color.parseColor("#0D1510")))
            } finally {
                ThemePreferences.setThemeMode(ctx, prevMode)
            }
        }
    }

    private fun renderBloodlineTrace(dir: File, name: String, persons: List<Person>, anchorId: String) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val state = requireNotNull(
            GenerationBloodlineExplorerEngine.buildState(
                persons = persons,
                anchorId = anchorId,
                requestedDirection = GenerationBloodlineExplorerEngine.TraceDirection.ASCENDANTS,
                requestedGenDepth = 2
            )
        )
        inst.runOnMainSync {
            val prevMode = ThemePreferences.getThemeMode(ctx)
            try {
                // Light
                ThemePreferences.setThemeMode(ctx, ThemePreferences.THEME_LIGHT)
                val lightTrace = GenerationBloodlineCanvasView(ctx)
                lightTrace.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY)
                )
                lightTrace.layout(0, 0, 1080, 1440)
                lightTrace.setExplorerState(state, restartAnimation = false)
                saveBitmap(dir, "${name}_light.png", renderViewBitmap(lightTrace, Color.parseColor("#F5F2EB")))

                // Dark
                ThemePreferences.setThemeMode(ctx, ThemePreferences.THEME_DARK)
                val darkTrace = GenerationBloodlineCanvasView(ctx)
                darkTrace.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY)
                )
                darkTrace.layout(0, 0, 1080, 1440)
                darkTrace.setExplorerState(state, restartAnimation = false)
                saveBitmap(dir, "${name}_dark.png", renderViewBitmap(darkTrace, Color.parseColor("#0D1510")))
            } finally {
                ThemePreferences.setThemeMode(ctx, prevMode)
            }
        }
    }

    @Test
    fun captureAllAdaptiveDirectionDScenarios_lightAndDark() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val outDir = File(ctx.filesDir, "visual_audit_dir_d")
        outDir.mkdirs()
        val allAuditErrors = mutableListOf<String>()

        // 1. Small G1+G2 In-Law (Clara -> Laon + Ana)
        val s1 = listOf(
            Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1955", spouseId = "maria"),
            Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1958", spouseId = "juan"),
            Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1982", fatherId = "juan", motherId = "maria", spouseId = "clara"),
            Person(id = "clara", firstName = "Clara", lastName = "Reyes", gender = "Female", birthDate = "1985", spouseId = "pedro"),
            Person(id = "laon", firstName = "Laon", lastName = "Santos", gender = "Male", birthDate = "2006", fatherId = "juan", motherId = "clara", isVerifiedConsanguineousBirth = true),
            Person(id = "ana", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "2008", fatherId = "pedro", motherId = "clara")
        )
        renderTreeScenario(outDir, "dir_d_01_g1_g2_clara_laon", s1, "pedro", allAuditErrors)
        renderBloodlineTrace(outDir, "dir_d_06_pedro_bloodline_trace", s1, "pedro")

        // 2. G1+G2 + Outside In-Law Parents (Reyes Sr. & Sra. prepended ABOVE Clara — 0 Juan clones!)
        val s2 = listOf(
            Person(id = "reyes_sr", firstName = "Reyes Sr.", lastName = "Reyes", gender = "Male", birthDate = "1956", spouseId = "reyes_sra"),
            Person(id = "reyes_sra", firstName = "Reyes Sra.", lastName = "Reyes", gender = "Female", birthDate = "1959", spouseId = "reyes_sr"),
            Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1955", spouseId = "maria"),
            Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1958", spouseId = "juan"),
            Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1982", fatherId = "juan", motherId = "maria", spouseId = "clara"),
            Person(id = "clara", firstName = "Clara", lastName = "Reyes", gender = "Female", birthDate = "1985", fatherId = "reyes_sr", motherId = "reyes_sra", spouseId = "pedro"),
            Person(id = "laon", firstName = "Laon", lastName = "Santos", gender = "Male", birthDate = "2006", fatherId = "juan", motherId = "clara", isVerifiedConsanguineousBirth = true),
            Person(id = "ana", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "2008", fatherId = "pedro", motherId = "clara")
        )
        renderTreeScenario(outDir, "dir_d_02_reyes_parents_above_clara", s2, "pedro", allAuditErrors)

        // 3. Small G1+G3 In-Law (Liza -> Marco + Nico)
        val s3 = listOf(
            Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1950", spouseId = "maria"),
            Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1953", spouseId = "juan"),
            Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1976", fatherId = "juan", motherId = "maria", spouseId = "elena"),
            Person(id = "elena", firstName = "Elena", lastName = "Cruz", gender = "Female", birthDate = "1978", spouseId = "pedro"),
            Person(id = "carlo", firstName = "Carlo", lastName = "Santos", gender = "Male", birthDate = "2002", fatherId = "pedro", motherId = "elena", spouseId = "liza"),
            Person(id = "liza", firstName = "Liza", lastName = "Diaz", gender = "Female", birthDate = "2005", spouseId = "carlo"),
            Person(id = "marco", firstName = "Marco", lastName = "Santos", gender = "Male", birthDate = "2024", fatherId = "juan", motherId = "liza", isVerifiedConsanguineousBirth = true),
            Person(id = "nico", firstName = "Nico", lastName = "Santos", gender = "Male", birthDate = "2025", fatherId = "carlo", motherId = "liza")
        )
        renderTreeScenario(outDir, "dir_d_03_g1_g3_liza_marco", s3, "carlo", allAuditErrors)

        // 4. Real 22-Person 4-Generation Tree (AO ♥ CO, Wife 2 -> Laon -> Auto-Switches to Intact Partner Ref!)
        val s4 = listOf(
            Person(id = "ao", firstName = "AO", lastName = "Ojeda", gender = "Male", birthDate = "1952", spouseId = "co"),
            Person(id = "co", firstName = "CO", lastName = "Ojeda", gender = "Female", birthDate = "1955", spouseId = "ao"),
            Person(id = "s1", firstName = "Son 1", lastName = "Ojeda", gender = "Male", birthDate = "1976", fatherId = "ao", motherId = "co", spouseId = "w1"),
            Person(id = "w1", firstName = "Wife 1", lastName = "Cruz", gender = "Female", birthDate = "1978", spouseId = "s1"),
            Person(id = "s2", firstName = "Son 2", lastName = "Ojeda", gender = "Male", birthDate = "1979", fatherId = "ao", motherId = "co", spouseId = "w2"),
            Person(id = "w2", firstName = "Wife 2", lastName = "Reyes", gender = "Female", birthDate = "1981", spouseId = "s2"),
            Person(id = "s3", firstName = "Son 3", lastName = "Ojeda", gender = "Male", birthDate = "1983", fatherId = "ao", motherId = "co", spouseId = "w3"),
            Person(id = "w3", firstName = "Wife 3", lastName = "Luna", gender = "Female", birthDate = "1985", spouseId = "s3"),
            Person(id = "laon", firstName = "Laon", lastName = "Ojeda", gender = "Male", birthDate = "2008", fatherId = "ao", motherId = "w2", isVerifiedConsanguineousBirth = true),
            Person(id = "c1a", firstName = "C1A", lastName = "Ojeda", gender = "Male", birthDate = "2000", fatherId = "s1", motherId = "w1", spouseId = "p1a"),
            Person(id = "p1a", firstName = "P1A", lastName = "Tan", gender = "Female", birthDate = "2001", spouseId = "c1a"),
            Person(id = "c2a", firstName = "Child 2A", lastName = "Ojeda", gender = "Female", birthDate = "2002", fatherId = "s2", motherId = "w2"),
            Person(id = "c2b", firstName = "Child 2B", lastName = "Ojeda", gender = "Female", birthDate = "2004", fatherId = "s2", motherId = "w2"),
            Person(id = "c3a", firstName = "C3A", lastName = "Ojeda", gender = "Male", birthDate = "2003", fatherId = "s3", motherId = "w3", spouseId = "p3a"),
            Person(id = "p3a", firstName = "P3A", lastName = "Go", gender = "Female", birthDate = "2004", spouseId = "c3a"),
            Person(id = "you", firstName = "You", lastName = "Ojeda", gender = "Male", birthDate = "2005", fatherId = "s3", motherId = "w3"),
            Person(id = "p4", firstName = "Partner 4", lastName = "Diaz", gender = "Female", birthDate = "2006"),
            Person(id = "yk1", firstName = "Your Kid 1", lastName = "Ojeda", gender = "Female", birthDate = "2024", fatherId = "you", motherId = "p4"),
            Person(id = "yk2", firstName = "Your Kid 2", lastName = "Ojeda", gender = "Female", birthDate = "2025", fatherId = "you", motherId = "p4")
        )
        renderTreeScenario(outDir, "dir_d_04_real_22p_partner_ref", s4, "you", allAuditErrors)

        // 5. True Lineal Blood Descendant (Juan Gen 1 + Ana Gen 3 -> Miguel Gen 4)
        val s5 = listOf(
            Person(id = "juan", firstName = "Juan", lastName = "Santos", gender = "Male", birthDate = "1950", spouseId = "maria"),
            Person(id = "maria", firstName = "Maria", lastName = "Santos", gender = "Female", birthDate = "1953", spouseId = "juan"),
            Person(id = "pedro", firstName = "Pedro", lastName = "Santos", gender = "Male", birthDate = "1976", fatherId = "juan", motherId = "maria", spouseId = "elena"),
            Person(id = "elena", firstName = "Elena", lastName = "Cruz", gender = "Female", birthDate = "1978", spouseId = "pedro"),
            Person(id = "ana", firstName = "Ana", lastName = "Santos", gender = "Female", birthDate = "2002", fatherId = "pedro", motherId = "elena"),
            Person(id = "miguel", firstName = "Miguel", lastName = "Santos", gender = "Male", birthDate = "2024", fatherId = "juan", motherId = "ana", isVerifiedConsanguineousBirth = true)
        )
        renderTreeScenario(outDir, "dir_d_05_lineal_ana_miguel", s5, "pedro", allAuditErrors)

        assertTrue(allAuditErrors.joinToString("\n"), allAuditErrors.isEmpty())
    }
}
