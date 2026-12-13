package com.example.btproject2.ui.dialogs

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.example.btproject2.utils.ThemePreferences
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Shared Direction-A Tabbed Bottom Sheet for KinTrace's "Tree Legend & Guide".
 * Used globally by both InteractiveTreeActivity and FamilyTreeActivity so every
 * symbol, badge, line style, and merged-clan Venn frame stays 100% synced in
 * both Warm Obsidian Dark and Light Linen themes.
 */
object TreeLegendBottomSheetHelper {

    internal enum class LegendCategory(val label: String) {
        ALL("All (16)"),
        LINES("Lines (8)"),
        PEOPLE("People (5)"),
        CLANS("Clans (3)")
    }

    internal enum class SwatchKind {
        MALE_FEMALE,
        DECEASED,
        FOCUS_YOU,
        ADOPTIVE_BADGE,
        VERIFIED_AND_ADD,
        BIO_SOLID_LINE,
        ADOPTIVE_DASHED_GOLD,
        MARRIAGE_HEART,
        UNMARRIED_CHIP,
        PEDIGREE_COLLAPSE_DOUBLE_RED,
        AFFINITY_SINGLE_RED_ALERT,
        LINKED_REF_CHIP,
        TWIN_V_FORK,
        VENN_CLAN_BOXES,
        OPEN_CLAN_PILL,
        FOLD_AND_PEDIGREE_SLOT
    }

    internal enum class TitleTone { NORMAL, AMBER, RED, MINT }

    internal data class LegendItem(
        val swatch: SwatchKind,
        val shortLabel: String,
        val title: String,
        val desc: String,
        val category: LegendCategory,
        val tone: TitleTone = TitleTone.NORMAL,
        val isUpdated: Boolean = false
    )

    internal data class LegendPalette(
        val isDark: Boolean,
        val surface: Int,
        val surface2: Int,
        val border: Int,
        val dividerSoft: Int,
        val text: Int,
        val muted: Int,
        val amber: Int,
        val amberSoft: Int,
        val mint: Int,
        val mintSoft: Int,
        val gold: Int,
        val goldSoft: Int,
        val red: Int,
        val maleRing: Int,
        val maleFill: Int,
        val femaleRing: Int,
        val femaleFill: Int,
        val decRing: Int,
        val decFill: Int,
        val bioLine: Int,
        val pillActiveTxt: Int
    )

    internal fun resolvePalette(isDark: Boolean): LegendPalette = if (isDark) {
        LegendPalette(
            isDark = true,
            surface = Color.parseColor("#17130F"),
            surface2 = Color.parseColor("#211B15"),
            border = Color.parseColor("#332A21"),
            dividerSoft = Color.parseColor("#14FFFFFF"),
            text = Color.parseColor("#F6F1E9"),
            muted = Color.parseColor("#A99E91"),
            amber = Color.parseColor("#D98A4E"),
            amberSoft = Color.parseColor("#29D98A4E"),
            mint = Color.parseColor("#5FA882"),
            mintSoft = Color.parseColor("#295FA882"),
            gold = Color.parseColor("#D4A359"),
            goldSoft = Color.parseColor("#29D4A359"),
            red = Color.parseColor("#E04840"),
            maleRing = Color.parseColor("#6894BD"),
            maleFill = Color.parseColor("#1A2633"),
            femaleRing = Color.parseColor("#C97698"),
            femaleFill = Color.parseColor("#2E1A24"),
            decRing = Color.parseColor("#88827A"),
            decFill = Color.parseColor("#23201D"),
            bioLine = Color.parseColor("#8C8275"),
            pillActiveTxt = Color.parseColor("#160F08")
        )
    } else {
        LegendPalette(
            isDark = false,
            surface = Color.parseColor("#FFFDF8"),
            surface2 = Color.parseColor("#F7F2E8"),
            border = Color.parseColor("#DFD4C3"),
            dividerSoft = Color.parseColor("#172D2218"),
            text = Color.parseColor("#231B14"),
            muted = Color.parseColor("#6E6154"),
            amber = Color.parseColor("#B45309"),
            amberSoft = Color.parseColor("#1FB45309"),
            mint = Color.parseColor("#1D6F55"),
            mintSoft = Color.parseColor("#1F1D6F55"),
            gold = Color.parseColor("#B45309"),
            goldSoft = Color.parseColor("#1FB45309"),
            red = Color.parseColor("#C62E27"),
            maleRing = Color.parseColor("#35608C"),
            maleFill = Color.parseColor("#E8F0F8"),
            femaleRing = Color.parseColor("#B04A73"),
            femaleFill = Color.parseColor("#FAECF2"),
            decRing = Color.parseColor("#78716C"),
            decFill = Color.parseColor("#EAE6DF"),
            bioLine = Color.parseColor("#B45309"),
            pillActiveTxt = Color.parseColor("#FFFDF8")
        )
    }

    fun show(context: Context) {
        val isDark = ThemePreferences.isDarkTheme(context)
        val pal = resolvePalette(isDark)
        val dp = context.resources.displayMetrics.density
        fun Int.dpPx(): Int = (this * dp).toInt()

        val dialog = BottomSheetDialog(context)
        val screenH = context.resources.displayMetrics.heightPixels
        val sheetTargetH = (screenH * 0.84f).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, sheetTargetH)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(pal.surface)
                cornerRadii = floatArrayOf(
                    26f * dp, 26f * dp,
                    26f * dp, 26f * dp,
                    0f, 0f, 0f, 0f
                )
            }
        }

        // Top drag handle
        val handle = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(40.dpPx(), 4.dpPx()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = 10.dpPx()
                bottomMargin = 6.dpPx()
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 99f * dp
                setColor(pal.border)
            }
        }
        root.addView(handle)

        // Header Row (Vector Book Icon + Title + Subtitle + Circular Close X)
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18.dpPx(), 6.dpPx(), 18.dpPx(), 12.dpPx())
        }

        val iconBox = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(38.dpPx(), 38.dpPx())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * dp
                setColor(pal.amberSoft)
                setStroke(1.dpPx().coerceAtLeast(1), pal.border)
            }
            addView(
                LegendBookIconView(context, pal.amber).apply {
                    layoutParams = FrameLayout.LayoutParams(20.dpPx(), 20.dpPx(), Gravity.CENTER)
                }
            )
        }
        headerRow.addView(iconBox)

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = 12.dpPx()
            }
        }
        titleCol.addView(TextView(context).apply {
            text = "Tree Legend & Guide"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(pal.text)
        })
        titleCol.addView(TextView(context).apply {
            text = "Synced with your active tree & theme"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(pal.muted)
        })
        headerRow.addView(titleCol)

        val closeBtn = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(36.dpPx(), 36.dpPx())
            gravity = Gravity.CENTER
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(pal.muted)
            contentDescription = "Close Tree Legend"
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pal.surface2)
                setStroke(1.dpPx().coerceAtLeast(1), pal.border)
            }
            setOnClickListener { dialog.dismiss() }
        }
        headerRow.addView(closeBtn)
        root.addView(headerRow)

        // Horizontal Quick-Filter Pill Bar (All / People & Badges / Lines & Unions / Merged Clans)
        var selectedCategory = LegendCategory.ALL
        val filterScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(18.dpPx(), 0, 18.dpPx(), 12.dpPx())
            clipToPadding = false
        }
        val filterRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val filterButtons = mutableMapOf<LegendCategory, TextView>()
        filterScroll.addView(filterRow)
        root.addView(filterScroll)

        // Subtle Divider below Filter Pills
        root.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpPx().coerceAtLeast(1))
            setBackgroundColor(pal.dividerSoft)
        })

        // Scrollable Body Container
        val scrollBody = NestedScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = false
        }
        val bodyCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dpPx(), 14.dpPx(), 16.dpPx(), 18.dpPx())
        }
        scrollBody.addView(bodyCol)
        root.addView(scrollBody)

        // Pinned Footer with Full-Width Amber CTA
        root.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1.dpPx().coerceAtLeast(1))
            setBackgroundColor(pal.dividerSoft)
        })
        val footer = FrameLayout(context).apply {
            setPadding(16.dpPx(), 10.dpPx(), 16.dpPx(), 16.dpPx())
            setBackgroundColor(pal.surface)
        }
        val gotItBtn = TextView(context).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 44.dpPx())
            gravity = Gravity.CENTER
            text = "Got It"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(pal.pillActiveTxt)
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * dp
                setColor(pal.amber)
            }
            setOnClickListener { dialog.dismiss() }
        }
        footer.addView(gotItBtn)
        root.addView(footer)

        // Data Items (100% synchronized single source of truth shared with FloatingMagneticLegendRailView!)
        val peopleItems = getPeopleItems()
        val lineItems = getLineItems(isDark)
        val clanItems = getClanItems()

        fun buildSection(title: String, items: List<LegendItem>, addBottomGap: Boolean) {
            val secHead = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 7.dpPx() }
            }
            secHead.addView(TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                text = title.uppercase()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTypeface(typeface, Typeface.BOLD)
                letterSpacing = 0.08f
                setTextColor(pal.amber)
            })
            secHead.addView(TextView(context).apply {
                text = "${items.size} items"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(pal.muted)
                setPadding(8.dpPx(), 2.dpPx(), 8.dpPx(), 2.dpPx())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 99f * dp
                    setColor(pal.surface2)
                    setStroke(1.dpPx().coerceAtLeast(1), pal.border)
                }
            })
            bodyCol.addView(secHead)

            val cardGroup = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (addBottomGap) bottomMargin = 16.dpPx() }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 16f * dp
                    setColor(pal.surface2)
                    setStroke(1.dpPx().coerceAtLeast(1), pal.border)
                }
            }

            items.forEachIndexed { idx, item ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(12.dpPx(), 10.dpPx(), 12.dpPx(), 10.dpPx())
                }

                val swatchContainer = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(62.dpPx(), 36.dpPx())
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 10f * dp
                        setColor(pal.surface)
                        setStroke(1.dpPx().coerceAtLeast(1), pal.dividerSoft)
                    }
                    addView(
                        LegendSwatchView(context, item.swatch, pal).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    )
                }
                row.addView(swatchContainer)

                val textCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = 12.dpPx()
                    }
                }

                val titleLine = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val titleColor = when (item.tone) {
                    TitleTone.AMBER -> pal.amber
                    TitleTone.RED -> pal.red
                    TitleTone.MINT -> pal.mint
                    TitleTone.NORMAL -> pal.text
                }
                titleLine.addView(TextView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    text = item.title
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(titleColor)
                })
                if (item.isUpdated) {
                    titleLine.addView(TextView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { marginStart = 6.dpPx() }
                        text = "UPDATED"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(pal.mint)
                        setPadding(6.dpPx(), 1.dpPx(), 6.dpPx(), 1.dpPx())
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = 99f * dp
                            setColor(pal.mintSoft)
                        }
                    })
                }
                textCol.addView(titleLine)

                textCol.addView(TextView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = 2.dpPx() }
                    text = item.desc
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f)
                    setTextColor(pal.muted)
                    setLineSpacing(2f * dp, 1f)
                })

                row.addView(textCol)
                cardGroup.addView(row)

                if (idx < items.lastIndex) {
                    cardGroup.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            1.dpPx().coerceAtLeast(1)
                        ).apply {
                            marginStart = 12.dpPx()
                            marginEnd = 12.dpPx()
                        }
                        setBackgroundColor(pal.dividerSoft)
                    })
                }
            }
            bodyCol.addView(cardGroup)
        }

        fun refreshContent() {
            filterButtons.forEach { (cat, tv) ->
                val active = cat == selectedCategory
                tv.setTextColor(if (active) pal.pillActiveTxt else pal.muted)
                tv.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 99f * dp
                    setColor(if (active) pal.amber else pal.surface2)
                    setStroke(1.dpPx().coerceAtLeast(1), if (active) pal.amber else pal.border)
                }
            }
            bodyCol.removeAllViews()
            when (selectedCategory) {
                LegendCategory.ALL -> {
                    buildSection("People & Badges", peopleItems, addBottomGap = true)
                    buildSection("Lines & Unions", lineItems, addBottomGap = true)
                    buildSection("Merged Clans & Folding", clanItems, addBottomGap = false)
                }
                LegendCategory.PEOPLE -> buildSection("People & Badges", peopleItems, addBottomGap = false)
                LegendCategory.LINES -> buildSection("Lines & Unions", lineItems, addBottomGap = false)
                LegendCategory.CLANS -> buildSection("Merged Clans & Folding", clanItems, addBottomGap = false)
            }
            scrollBody.scrollTo(0, 0)
        }

        LegendCategory.values().forEachIndexed { idx, cat ->
            val pill = TextView(context).apply {
                text = cat.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(13.dpPx(), 7.dpPx(), 13.dpPx(), 7.dpPx())
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (idx > 0) marginStart = 6.dpPx() }
                setOnClickListener {
                    selectedCategory = cat
                    refreshContent()
                }
            }
            filterButtons[cat] = pill
            filterRow.addView(pill)
        }

        refreshContent()

        dialog.setContentView(root)
        dialog.setOnShowListener {
            val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            sheet?.setBackgroundColor(Color.TRANSPARENT)
            if (sheet != null) {
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
                behavior.isDraggable = true
            }
        }
        dialog.show()
    }

    /** Shared 16-item legend catalog ordered for quick visual scanning (Lines -> People -> Clans). */
    internal fun getLineItems(isDark: Boolean): List<LegendItem> = listOf(
        LegendItem(
            SwatchKind.BIO_SOLID_LINE,
            "Biological",
            if (isDark) "Biological Line (Solid Warm Stone)" else "Biological Line (Solid Amber-Brown)",
            "Direct biological parent-to-child bloodline link.",
            LegendCategory.LINES
        ),
        LegendItem(
            SwatchKind.ADOPTIVE_DASHED_GOLD,
            "Adoptive",
            "Dashed Gold Line · Legal Adoption (RA 11642)",
            "Non-biological legal adoption or step-adoption link with gold endpoint dots.",
            LegendCategory.LINES,
            tone = TitleTone.AMBER,
            isUpdated = true
        ),
        LegendItem(
            SwatchKind.MARRIAGE_HEART,
            "Married",
            "Marriage [ \u2665\uFE0E ] · Late [ † ] · Ended [ × ]",
            "Active marriage (solid amber + \u2665\uFE0E), widowed (muted + †), or annulled/ended (dashed + ×).",
            LegendCategory.LINES
        ),
        LegendItem(
            SwatchKind.AFFINITY_SINGLE_RED_ALERT,
            "Non-Marital",
            "Single Red Line (─) + [ ! ] · Non-Marital",
            "0% biological blood, born out of wedlock where marriage is barred by law (in-law, step, or adoptive ties).",
            LegendCategory.LINES,
            tone = TitleTone.RED,
            isUpdated = true
        ),
        LegendItem(
            SwatchKind.PEDIGREE_COLLAPSE_DOUBLE_RED,
            "Pedigree ══",
            "Double Red Line (══) · Pedigree Collapse",
            "Real shared biological blood between closely related parents (Family Code Arts. 37–38).",
            LegendCategory.LINES,
            tone = TitleTone.RED
        ),
        LegendItem(
            SwatchKind.UNMARRIED_CHIP,
            "Unmarried",
            "Unmarried Co-Parents Chip",
            "Two unmarried biological parents (no heart); both drop solid bloodline lines to their child.",
            LegendCategory.LINES
        ),
        LegendItem(
            SwatchKind.LINKED_REF_CHIP,
            "↗ Gen Ref",
            "Linked Reference Card (↗ Gen N)",
            "Same person placed beside a distant partner to prevent crossing lines. Tap to trace or jump.",
            LegendCategory.LINES,
            tone = TitleTone.AMBER
        ),
        LegendItem(
            SwatchKind.TWIN_V_FORK,
            "Twin Fork",
            "Twin V-Fork & Radiant Golden Trace",
            "V-fork joins twins (horizontal bar = identical); glowing gold highlights bloodline traces.",
            LegendCategory.LINES
        )
    )

    internal fun getPeopleItems(): List<LegendItem> = listOf(
        LegendItem(
            SwatchKind.MALE_FEMALE,
            "Male / Fem",
            "Male & Female Medallions",
            "Blue ring for male, rose-pink ring for female (frames uploaded portrait photo).",
            LegendCategory.PEOPLE
        ),
        LegendItem(
            SwatchKind.DECEASED,
            "Deceased †",
            "Deceased Member (†)",
            "Muted memorial portrait or center with cross badge (†) and soft gender ring.",
            LegendCategory.PEOPLE
        ),
        LegendItem(
            SwatchKind.FOCUS_YOU,
            "Focus You",
            "Focus Person (\"You\") / Shared Ancestor",
            "Warm gold outer halo framing the selected focus person or common ancestor.",
            LegendCategory.PEOPLE,
            tone = TitleTone.AMBER
        ),
        LegendItem(
            SwatchKind.ADOPTIVE_BADGE,
            "ADOPTIVE",
            "ADOPTIVE · RELATIVE ADOPT · STEP-ADOPTED",
            "Gold badge beneath an adopted child's card showing their RA 11642 adoption type.",
            LegendCategory.PEOPLE,
            tone = TitleTone.AMBER,
            isUpdated = true
        ),
        LegendItem(
            SwatchKind.VERIFIED_AND_ADD,
            "Verified ✓",
            "Verified Record (✓) & Quick Add (+)",
            "Green checkmark = PSA or identity document attached; green + button adds relatives.",
            LegendCategory.PEOPLE
        )
    )

    internal fun getClanItems(): List<LegendItem> = listOf(
        LegendItem(
            SwatchKind.VENN_CLAN_BOXES,
            "Venn Clans",
            "2-Box Venn Clan Frames (Orange & Green)",
            "Each merged family has its own dashed frame. Married couples & shared children sit inside both frames; unmarried partners stay outside.",
            LegendCategory.CLANS,
            tone = TitleTone.MINT,
            isUpdated = true
        ),
        LegendItem(
            SwatchKind.OPEN_CLAN_PILL,
            "+ Open Clan",
            "Open Clan Tree & − Fold Controls",
            "Tap \"+ Open <Clan> Tree (N) ▸\" to unfold a connected family, or \"− Fold\" to collapse it back.",
            LegendCategory.CLANS,
            isUpdated = true
        ),
        LegendItem(
            SwatchKind.FOLD_AND_PEDIGREE_SLOT,
            "Fold +3/+",
            "Branch Fold (+N / −) & Empty Pedigree (+)",
            "Tap − or +N under a couple to hide/show descendants. Tap dashed + in Pedigree to add parents.",
            LegendCategory.CLANS
        )
    )

    internal fun getAllLegendItems(isDark: Boolean): List<LegendItem> =
        getLineItems(isDark) + getPeopleItems() + getClanItems()

    internal fun createSwatchView(context: Context, kind: SwatchKind, pal: LegendPalette, compact: Boolean = false): View =
        LegendSwatchView(context, kind, pal, compact)

    /** Crisp vector guide-book header icon (replaces raw emoji). */
    private class LegendBookIconView(context: Context, color: Int) : View(context) {
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val dp = resources.displayMetrics.density
            strokePaint.strokeWidth = 1.8f * dp
            val pad = 2.5f * dp
            rect.set(pad, pad, w - pad, h - pad)
            canvas.drawRoundRect(rect, 3f * dp, 3f * dp, strokePaint)
            // Spine line
            val spineX = pad + 4.2f * dp
            canvas.drawLine(spineX, pad, spineX, h - pad, strokePaint)
            // Two text lines inside book
            canvas.drawLine(spineX + 3f * dp, h * 0.38f, w - pad - 3f * dp, h * 0.38f, strokePaint)
            canvas.drawLine(spineX + 3f * dp, h * 0.62f, w - pad - 5f * dp, h * 0.62f, strokePaint)
        }
    }

    /** High-DPI miniature vector Canvas swatches matching the live InteractiveTreeActivity paints 1-to-1. */
    internal class LegendSwatchView(
        context: Context,
        private val kind: SwatchKind,
        private val pal: LegendPalette,
        private val compact: Boolean = false
    ) : View(context) {

        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val rect = RectF()
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val dp = resources.displayMetrics.density
            // Scale cleanly when rendered in compact rail/chip containers (e.g. 34x18dp vs full 62x36dp)
            if (compact) {
                val baseW = 62f * dp
                val baseH = 36f * dp
                val scale = minOf(w / baseW, h / baseH).coerceIn(0.42f, 1f)
                canvas.save()
                canvas.translate((w - baseW * scale) / 2f, (h - baseH * scale) / 2f)
                canvas.scale(scale, scale)
                drawAtCanvasSize(canvas, baseW, baseH, dp)
                canvas.restore()
            } else {
                drawAtCanvasSize(canvas, w, h, dp)
            }
        }

        private fun drawAtCanvasSize(canvas: Canvas, w: Float, h: Float, dp: Float) {
            val cx = w / 2f
            val cy = h / 2f
            strokePaint.pathEffect = null

            when (kind) {
                SwatchKind.MALE_FEMALE -> {
                    val r = 9.5f * dp
                    val x1 = cx - 10.5f * dp
                    val x2 = cx + 10.5f * dp
                    fillPaint.color = pal.maleFill
                    strokePaint.color = pal.maleRing
                    strokePaint.strokeWidth = 2.1f * dp
                    canvas.drawCircle(x1, cy, r, fillPaint)
                    canvas.drawCircle(x1, cy, r, strokePaint)

                    fillPaint.color = pal.femaleFill
                    strokePaint.color = pal.femaleRing
                    canvas.drawCircle(x2, cy, r, fillPaint)
                    canvas.drawCircle(x2, cy, r, strokePaint)

                    textPaint.color = pal.text
                    textPaint.textSize = 7.5f * dp
                    canvas.drawText("M", x1, cy + 2.8f * dp, textPaint)
                    canvas.drawText("F", x2, cy + 2.8f * dp, textPaint)
                }

                SwatchKind.DECEASED -> {
                    val r = 10.5f * dp
                    fillPaint.color = pal.decFill
                    strokePaint.color = pal.decRing
                    strokePaint.strokeWidth = 2f * dp
                    canvas.drawCircle(cx, cy, r, fillPaint)
                    canvas.drawCircle(cx, cy, r, strokePaint)
                    textPaint.color = pal.text
                    textPaint.textSize = 10f * dp
                    canvas.drawText("†", cx, cy + 3.5f * dp, textPaint)
                }

                SwatchKind.FOCUS_YOU -> {
                    val outerR = 12f * dp
                    val innerR = 9f * dp
                    strokePaint.color = pal.gold
                    strokePaint.strokeWidth = 1.6f * dp
                    canvas.drawCircle(cx, cy, outerR, strokePaint)

                    fillPaint.color = pal.femaleFill
                    strokePaint.color = pal.femaleRing
                    strokePaint.strokeWidth = 1.9f * dp
                    canvas.drawCircle(cx, cy, innerR, fillPaint)
                    canvas.drawCircle(cx, cy, innerR, strokePaint)

                    textPaint.color = pal.text
                    textPaint.textSize = 6.2f * dp
                    canvas.drawText("YOU", cx, cy + 2.2f * dp, textPaint)
                }

                SwatchKind.ADOPTIVE_BADGE -> {
                    val bw = 50f * dp
                    val bh = 16f * dp
                    rect.set(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f)
                    fillPaint.color = pal.goldSoft
                    strokePaint.color = pal.gold
                    strokePaint.strokeWidth = 1.2f * dp
                    canvas.drawRoundRect(rect, bh / 2f, bh / 2f, fillPaint)
                    canvas.drawRoundRect(rect, bh / 2f, bh / 2f, strokePaint)
                    textPaint.color = pal.gold
                    textPaint.textSize = 7.2f * dp
                    canvas.drawText("ADOPTIVE", cx, cy + 2.6f * dp, textPaint)
                }

                SwatchKind.VERIFIED_AND_ADD -> {
                    val r = 9f * dp
                    val x1 = cx - 11f * dp
                    val x2 = cx + 11f * dp
                    fillPaint.color = Color.parseColor("#2E8B57")
                    canvas.drawCircle(x1, cy, r, fillPaint)
                    fillPaint.color = pal.mint
                    canvas.drawCircle(x2, cy, r, fillPaint)
                    textPaint.color = Color.WHITE
                    textPaint.textSize = 10f * dp
                    canvas.drawText("✓", x1, cy + 3.5f * dp, textPaint)
                    textPaint.textSize = 12f * dp
                    canvas.drawText("+", x2, cy + 4.2f * dp, textPaint)
                }

                SwatchKind.BIO_SOLID_LINE -> {
                    strokePaint.color = pal.bioLine
                    strokePaint.strokeWidth = 3f * dp
                    canvas.drawLine(10f * dp, cy, w - 10f * dp, cy, strokePaint)
                }

                SwatchKind.ADOPTIVE_DASHED_GOLD -> {
                    strokePaint.color = pal.gold
                    strokePaint.strokeWidth = 2.3f * dp
                    strokePaint.pathEffect = DashPathEffect(floatArrayOf(5f * dp, 3.5f * dp), 0f)
                    canvas.drawLine(11f * dp, cy, w - 11f * dp, cy, strokePaint)
                    strokePaint.pathEffect = null
                    fillPaint.color = pal.gold
                    canvas.drawCircle(11f * dp, cy, 3f * dp, fillPaint)
                    canvas.drawCircle(w - 11f * dp, cy, 3f * dp, fillPaint)
                }

                SwatchKind.MARRIAGE_HEART -> {
                    strokePaint.color = pal.amber
                    strokePaint.strokeWidth = 2.2f * dp
                    canvas.drawLine(7f * dp, cy, w - 7f * dp, cy, strokePaint)
                    val r = 8.5f * dp
                    fillPaint.color = pal.surface
                    strokePaint.strokeWidth = 1.4f * dp
                    canvas.drawCircle(cx, cy, r, fillPaint)
                    canvas.drawCircle(cx, cy, r, strokePaint)
                    textPaint.color = pal.amber
                    textPaint.textSize = 9.5f * dp
                    canvas.drawText("\u2665\uFE0E", cx, cy + 3.3f * dp, textPaint)
                }

                SwatchKind.UNMARRIED_CHIP -> {
                    val bw = 50f * dp
                    val bh = 16f * dp
                    rect.set(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f)
                    fillPaint.color = pal.surface2
                    strokePaint.color = pal.amber
                    strokePaint.strokeWidth = 1.2f * dp
                    canvas.drawRoundRect(rect, bh / 2f, bh / 2f, fillPaint)
                    canvas.drawRoundRect(rect, bh / 2f, bh / 2f, strokePaint)
                    textPaint.color = pal.amber
                    textPaint.textSize = 7.4f * dp
                    canvas.drawText("Unmarried", cx, cy + 2.6f * dp, textPaint)
                }

                SwatchKind.PEDIGREE_COLLAPSE_DOUBLE_RED -> {
                    strokePaint.color = pal.red
                    strokePaint.strokeWidth = 2.3f * dp
                    canvas.drawLine(10f * dp, cy - 3.2f * dp, w - 10f * dp, cy - 3.2f * dp, strokePaint)
                    canvas.drawLine(10f * dp, cy + 3.2f * dp, w - 10f * dp, cy + 3.2f * dp, strokePaint)
                }

                SwatchKind.AFFINITY_SINGLE_RED_ALERT -> {
                    strokePaint.color = pal.red
                    strokePaint.strokeWidth = 2.3f * dp
                    canvas.drawLine(8f * dp, cy, w - 8f * dp, cy, strokePaint)
                    fillPaint.color = pal.red
                    canvas.drawCircle(cx, cy, 8f * dp, fillPaint)
                    textPaint.color = Color.WHITE
                    textPaint.textSize = 10f * dp
                    canvas.drawText("!", cx, cy + 3.5f * dp, textPaint)
                }

                SwatchKind.LINKED_REF_CHIP -> {
                    val bw = 46f * dp
                    val bh = 16f * dp
                    rect.set(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f)
                    fillPaint.color = pal.goldSoft
                    strokePaint.color = pal.gold
                    strokePaint.strokeWidth = 1.2f * dp
                    canvas.drawRoundRect(rect, bh / 2f, bh / 2f, fillPaint)
                    canvas.drawRoundRect(rect, bh / 2f, bh / 2f, strokePaint)
                    textPaint.color = pal.gold
                    textPaint.textSize = 8f * dp
                    canvas.drawText("↗ Gen 1", cx, cy + 2.8f * dp, textPaint)
                }

                SwatchKind.TWIN_V_FORK -> {
                    strokePaint.color = pal.gold
                    strokePaint.strokeWidth = 2f * dp
                    path.reset()
                    path.moveTo(cx, cy - 10f * dp)
                    path.lineTo(cx - 12f * dp, cy + 9f * dp)
                    path.moveTo(cx, cy - 10f * dp)
                    path.lineTo(cx + 12f * dp, cy + 9f * dp)
                    path.moveTo(cx - 7.5f * dp, cy + 2f * dp)
                    path.lineTo(cx + 7.5f * dp, cy + 2f * dp)
                    canvas.drawPath(path, strokePaint)
                }

                SwatchKind.VENN_CLAN_BOXES -> {
                    strokePaint.strokeWidth = 1.4f * dp
                    strokePaint.pathEffect = DashPathEffect(floatArrayOf(3.5f * dp, 2.5f * dp), 0f)
                    // Left Orange Box
                    rect.set(7f * dp, 6f * dp, 38f * dp, h - 8f * dp)
                    fillPaint.color = pal.amberSoft
                    strokePaint.color = pal.amber
                    canvas.drawRoundRect(rect, 5f * dp, 5f * dp, fillPaint)
                    canvas.drawRoundRect(rect, 5f * dp, 5f * dp, strokePaint)
                    // Right Green Box overlapping cleanly
                    rect.set(24f * dp, 8f * dp, w - 7f * dp, h - 6f * dp)
                    fillPaint.color = pal.mintSoft
                    strokePaint.color = pal.mint
                    canvas.drawRoundRect(rect, 5f * dp, 5f * dp, fillPaint)
                    canvas.drawRoundRect(rect, 5f * dp, 5f * dp, strokePaint)
                    strokePaint.pathEffect = null
                }

                SwatchKind.OPEN_CLAN_PILL -> {
                    val bw = 50f * dp
                    val bh = 16f * dp
                    rect.set(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f)
                    fillPaint.color = pal.mint
                    canvas.drawRoundRect(rect, bh / 2f, bh / 2f, fillPaint)
                    textPaint.color = Color.WHITE
                    textPaint.textSize = 7.4f * dp
                    canvas.drawText("+ Open ▸", cx, cy + 2.6f * dp, textPaint)
                }

                SwatchKind.FOLD_AND_PEDIGREE_SLOT -> {
                    val r = 8.5f * dp
                    val x1 = cx - 11.5f * dp
                    val x2 = cx + 11.5f * dp
                    fillPaint.color = pal.surface2
                    strokePaint.color = pal.amber
                    strokePaint.strokeWidth = 1.4f * dp
                    canvas.drawCircle(x1, cy, r, fillPaint)
                    canvas.drawCircle(x1, cy, r, strokePaint)
                    textPaint.color = pal.amber
                    textPaint.textSize = 8f * dp
                    canvas.drawText("+3", x1, cy + 2.8f * dp, textPaint)

                    strokePaint.color = pal.muted
                    strokePaint.pathEffect = DashPathEffect(floatArrayOf(3f * dp, 2f * dp), 0f)
                    canvas.drawCircle(x2, cy, r, strokePaint)
                    strokePaint.pathEffect = null
                    textPaint.color = pal.muted
                    textPaint.textSize = 11f * dp
                    canvas.drawText("+", x2, cy + 3.8f * dp, textPaint)
                }
            }
        }
    }
}
