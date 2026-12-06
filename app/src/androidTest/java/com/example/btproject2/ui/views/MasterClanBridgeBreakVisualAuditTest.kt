package com.example.btproject2.ui.views

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.btproject2.engine.MasterClanBridgeGuard
import com.example.btproject2.engine.MergeBridgeValidator
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.MasterClanBridgeRecord
import com.example.btproject2.ui.dialogs.MasterClanBridgeBreakDialogHelper
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class MasterClanBridgeBreakVisualAuditTest {

    @Test
    fun renderBridgeBreakSheetAndKeystoneBadge_lightAndDark() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val outDir = requireNotNull(ctx.getExternalFilesDir("visual_audit"))
        outDir.mkdirs()

        val clan = FamilyTree(
            id = "master_cremen_ojeda",
            name = "Cremen Family - Ojeda Family Master Clan Tree",
            treeType = FamilyTree.TREE_TYPE_MERGED_CLAN,
            connectedSourceNames = listOf("Cremen Family", "Ojeda Family")
        )
        val marriageResult = MasterClanBridgeGuard.BridgeBreakResult(
            clanTree = clan,
            bridge = MasterClanBridgeRecord(
                bridgeMode = MergeBridgeValidator.BridgeMode.SPOUSAL_UNION.name,
                mergedPersonAName = "Samantha Nicole Cremen",
                mergedPersonBName = "Rizaldy Ojeda Jr."
            ),
            actionKind = MasterClanBridgeGuard.BridgeBreakActionKind.UNLINK_OR_REPLACE,
            bridgeTypeLabel = "Original Connecting Link · Marriage Union",
            bridgeSummary = "Samantha Nicole Cremen ♥ Rizaldy Ojeda Jr.",
            affectedPersonName = "Samantha Nicole Cremen",
            explanation = "Removing this original Marriage Union separates Cremen Family and Ojeda Family with no founding connection left. If you proceed, 'Cremen Family - Ojeda Family Master Clan Tree' will be deleted and you will return to Clan Merge Space."
        )

        fun renderAndSave(isDark: Boolean, filename: String) {
            val dp = ctx.resources.displayMetrics.density
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setBackgroundColor(if (isDark) Color.parseColor("#11100E") else Color.parseColor("#F5F2EB"))
                setPadding((18 * dp).toInt(), (24 * dp).toInt(), (18 * dp).toInt(), (24 * dp).toInt())
            }
            val header = TextView(ctx).apply {
                text = if (isDark) "Direction A · Dark Obsidian · Keystone Badge + Dissolution Sheet" else "Direction A · Light Linen · Keystone Badge + Dissolution Sheet"
                textSize = 12f
                setTextColor(if (isDark) Color.parseColor("#9D958B") else Color.parseColor("#78716C"))
                setPadding(0, 0, 0, (12 * dp).toInt())
            }
            root.addView(header)

            val badge = MasterClanBridgeBreakDialogHelper.createKeystoneBadge(
                context = ctx,
                label = "★ Original Clan Union · Marriage",
                forceDark = isDark
            )
            root.addView(
                badge,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (18 * dp).toInt() }
            )

            val sheet = MasterClanBridgeBreakDialogHelper.inflateAndBindSheetView(
                context = ctx,
                result = marriageResult,
                forceDark = isDark
            )
            root.addView(
                sheet,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )

            val widthPx = 1080
            root.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val heightPx = root.measuredHeight.coerceAtLeast(600)
            root.layout(0, 0, widthPx, heightPx)

            val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            root.draw(canvas)

            val file = File(outDir, filename)
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
        }

        inst.runOnMainSync {
            renderAndSave(isDark = false, filename = "audit_bridge_break_sheet_light.png")
            renderAndSave(isDark = true, filename = "audit_bridge_break_sheet_dark.png")
        }

        assertTrue(File(outDir, "audit_bridge_break_sheet_light.png").length() > 1000)
        assertTrue(File(outDir, "audit_bridge_break_sheet_dark.png").length() > 1000)
    }
}
