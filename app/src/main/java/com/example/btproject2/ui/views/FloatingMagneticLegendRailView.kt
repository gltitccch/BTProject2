package com.example.btproject2.ui.views

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.btproject2.ui.dialogs.TreeLegendBottomSheetHelper
import com.example.btproject2.ui.dialogs.TreeLegendBottomSheetHelper.LegendCategory
import com.example.btproject2.ui.dialogs.TreeLegendBottomSheetHelper.LegendItem
import com.example.btproject2.ui.dialogs.TreeLegendBottomSheetHelper.LegendPalette
import com.example.btproject2.ui.dialogs.TreeLegendBottomSheetHelper.TitleTone
import com.example.btproject2.ui.views.FloatingLegendDockCalculator.Bounds
import com.example.btproject2.ui.views.FloatingLegendDockCalculator.DisplayMode
import com.example.btproject2.ui.views.FloatingLegendDockCalculator.DockEdge
import com.example.btproject2.ui.views.FloatingLegendDockCalculator.ZoomDodgeMode
import com.example.btproject2.utils.ThemePreferences
import kotlin.math.hypot

/**
 * Draggable Magnetic Morphing Tree Legend Overlay (Approved Direction 1 + 5 Hybrid v3).
 *
 * - Always exposed by default as a slim vertical side rail showing all 16 real KinTrace vector
 *   Canvas symbols (zero click needed).
 * - Long-press anywhere (~260ms) on the rail or bottom bar — or drag immediately on the tucked
 *   "Tree Legend" pill — to lift and snap magnetically to Left Edge, Right Edge (Top through
 *   Bottom-Right with smart Zoom stack dodging), or Bottom Horizontal Bar above the dock.
 * - Tapping any symbol pops an inline plain-English meaning card right beside the legend.
 * - Tapping "All 16" opens an auto-mirroring translucent 16-item drawer with category filters.
 * - Touches outside the floating legend pass 100% through to the interactive tree canvas.
 */
class FloatingMagneticLegendRailView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    companion object {
        private const val PREFS_NAME = "kintrace_floating_tree_legend_prefs"
        private const val KEY_DOCK_EDGE = "dock_edge"
        private const val KEY_TOP_RATIO = "top_ratio"
        private const val KEY_IS_TUCKED = "is_tucked"
    }

    var onZoomDodgeChanged: ((ZoomDodgeMode) -> Unit)? = null
    var onOpenClassicGuide: (() -> Unit)? = null

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dp: Float get() = resources.displayMetrics.density
    private fun Int.dpPx(): Int = (this * dp).toInt()
    private fun Float.dpPx(): Int = (this * dp).toInt()

    private var dockEdge: DockEdge = DockEdge.LEFT
    private var displayMode: DisplayMode = DisplayMode.EXPOSED
    private var verticalRatio: Float = 0f
    private var activeCategory: LegendCategory = LegendCategory.ALL
    private var selectedSwatch: TreeLegendBottomSheetHelper.SwatchKind? = null

    // Configurable safe insets (defaults tuned for InteractiveTreeActivity Main Tree)
    private var topSafeDp: Int = 56
    private var bottomSafeDp: Int = 84
    private var zoomBottomSafeDp: Int = 84
    private var zoomHeightDp: Int = 136

    // Persistent snap preview overlays & lift banner
    private lateinit var snapLeftView: FrameLayout
    private lateinit var snapRightView: FrameLayout
    private lateinit var snapBottomView: FrameLayout
    private lateinit var moveToastView: TextView
    private lateinit var contentLayer: FrameLayout

    private var lastReportedDodge: ZoomDodgeMode? = null
    private var currentPalette: LegendPalette =
        TreeLegendBottomSheetHelper.resolvePalette(ThemePreferences.isDarkTheme(context))

    init {
        clipChildren = false
        clipToPadding = false
        loadSavedState()
        buildStaticOverlays()
    }

    private fun loadSavedState() {
        val savedEdge = prefs.getString(KEY_DOCK_EDGE, DockEdge.LEFT.name)
        dockEdge = runCatching { DockEdge.valueOf(savedEdge ?: DockEdge.LEFT.name) }
            .getOrDefault(DockEdge.LEFT)
        verticalRatio = prefs.getFloat(KEY_TOP_RATIO, 0f).coerceIn(0f, 1f)
        val tucked = prefs.getBoolean(KEY_IS_TUCKED, false)
        displayMode = if (tucked) DisplayMode.PILL else DisplayMode.EXPOSED
    }

    private fun saveState() {
        prefs.edit()
            .putString(KEY_DOCK_EDGE, dockEdge.name)
            .putFloat(KEY_TOP_RATIO, verticalRatio.coerceIn(0f, 1f))
            .putBoolean(KEY_IS_TUCKED, displayMode == DisplayMode.PILL)
            .apply()
    }

    fun setSafeInsets(
        topDp: Int = 56,
        bottomDp: Int = 72,
        zoomBottomDp: Int = bottomDp + 6
    ) {
        val changed = topSafeDp != topDp || bottomSafeDp != bottomDp || zoomBottomSafeDp != zoomBottomDp
        topSafeDp = topDp
        bottomSafeDp = bottomDp
        zoomBottomSafeDp = zoomBottomDp
        if (changed) {
            updateStaticSnapOverlayBounds()
            rebuildActiveContent()
        }
    }

    fun refreshTheme() {
        loadSavedState()
        currentPalette = TreeLegendBottomSheetHelper.resolvePalette(ThemePreferences.isDarkTheme(context))
        buildStaticOverlays()
        rebuildActiveContent()
    }

    fun openExpandedDrawer() {
        displayMode = DisplayMode.DRAWER
        rebuildActiveContent()
    }

    fun collapseToExposed() {
        displayMode = DisplayMode.EXPOSED
        selectedSwatch = null
        saveState()
        rebuildActiveContent()
    }

    fun snapTo(edge: DockEdge, ratio: Float = verticalRatio, mode: DisplayMode = DisplayMode.EXPOSED) {
        dockEdge = edge
        verticalRatio = ratio.coerceIn(0f, 1f)
        displayMode = mode
        if (mode == DisplayMode.PILL) selectedSwatch = null
        saveState()
        rebuildActiveContent()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            updateStaticSnapOverlayBounds()
            post { rebuildActiveContent() }
        }
    }

    private fun currentBounds(): Bounds = Bounds(
        parentWidth = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels,
        parentHeight = height.takeIf { it > 0 } ?: (resources.displayMetrics.heightPixels * 0.72f).toInt(),
        topSafePx = topSafeDp.dpPx(),
        bottomSafePx = bottomSafeDp.dpPx(),
        sideMarginPx = 10.dpPx()
    )

    private fun glassColor(pal: LegendPalette): Int =
        if (pal.isDark) Color.parseColor("#F017130F") else Color.parseColor("#F5FFFDF8")

    private fun buildStaticOverlays() {
        removeAllViews()
        val pal = currentPalette

        fun createSnapZone(label: String, strokeColor: Int, fillColor: Int, verticalLabel: Boolean): FrameLayout {
            return FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 16f * dp
                    setColor(fillColor)
                    setStroke(2.dpPx().coerceAtLeast(2), strokeColor, 6f * dp, 4f * dp)
                }
                visibility = View.GONE
                alpha = 0f
                addView(TextView(context).apply {
                    text = label
                    setTextColor(strokeColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (verticalLabel) 9.5f else 10f)
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    if (verticalLabel) {
                        rotation = 90f
                    }
                    layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                })
            }
        }

        val amberFill = if (pal.isDark) Color.parseColor("#26D98A4E") else Color.parseColor("#24B45309")
        val mintFill = if (pal.isDark) Color.parseColor("#295FA882") else Color.parseColor("#241D6F55")

        snapLeftView = createSnapZone("LEFT EDGE", pal.amber, amberFill, verticalLabel = true)
        snapRightView = createSnapZone("RIGHT EDGE", pal.amber, amberFill, verticalLabel = true)
        snapBottomView = createSnapZone("⬇ Drop to Switch to Bottom Bar", pal.mint, mintFill, verticalLabel = false)

        moveToastView = TextView(context).apply {
            text = "Moving Tree Legend — Drop on Left, Right, or Bottom"
            setTextColor(pal.pillActiveTxt)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTypeface(null, Typeface.BOLD)
            setPadding(13.dpPx(), 5.dpPx(), 13.dpPx(), 5.dpPx())
            elevation = 8f * dp
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 99f * dp
                setColor(pal.amber)
            }
        }

        contentLayer = FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            clipChildren = false
            clipToPadding = false
        }

        addView(snapLeftView)
        addView(snapRightView)
        addView(snapBottomView)
        addView(contentLayer)
        addView(moveToastView)
        updateStaticSnapOverlayBounds()
    }

    private fun updateStaticSnapOverlayBounds() {
        val topM = topSafeDp.dpPx()
        val botM = bottomSafeDp.dpPx()
        snapLeftView.layoutParams = LayoutParams(72.dpPx(), LayoutParams.MATCH_PARENT, Gravity.START).apply {
            marginStart = 8.dpPx()
            topMargin = topM
            bottomMargin = botM
        }
        snapRightView.layoutParams = LayoutParams(72.dpPx(), LayoutParams.MATCH_PARENT, Gravity.END).apply {
            marginEnd = 8.dpPx()
            topMargin = topM
            bottomMargin = botM
        }
        snapBottomView.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 52.dpPx(), Gravity.BOTTOM).apply {
            marginStart = 10.dpPx()
            marginEnd = 10.dpPx()
            bottomMargin = botM
        }
        moveToastView.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = topM
        }
    }

    private fun showSnapPreview(zone: DockEdge?) {
        fun setZoneVisible(v: View, show: Boolean) {
            if (show) {
                if (v.visibility != View.VISIBLE) {
                    v.visibility = View.VISIBLE
                    v.alpha = 0f
                    v.animate().alpha(1f).setDuration(120).start()
                }
            } else if (v.visibility == View.VISIBLE) {
                v.visibility = View.GONE
                v.alpha = 0f
            }
        }
        setZoneVisible(snapLeftView, zone == DockEdge.LEFT)
        setZoneVisible(snapRightView, zone == DockEdge.RIGHT)
        setZoneVisible(snapBottomView, zone == DockEdge.BOTTOM)
    }

    private fun rebuildActiveContent() {
        contentLayer.removeAllViews()
        currentPalette = TreeLegendBottomSheetHelper.resolvePalette(ThemePreferences.isDarkTheme(context))
        val pal = currentPalette
        val allItems = TreeLegendBottomSheetHelper.getAllLegendItems(pal.isDark)
        val bounds = currentBounds()

        when (displayMode) {
            DisplayMode.DRAWER -> buildExpandedDrawer(pal, allItems, bounds)
            DisplayMode.PILL -> buildTuckedPill(pal, bounds)
            DisplayMode.EXPOSED -> {
                if (dockEdge == DockEdge.BOTTOM) {
                    buildBottomHorizontalBar(pal, allItems, bounds)
                } else {
                    buildVerticalSideRail(pal, allItems, bounds)
                }
            }
        }
    }

    private fun notifyZoomDodge(hostTopPx: Int, hostHeightPx: Int) {
        val bounds = currentBounds()
        val dodge = FloatingLegendDockCalculator.resolveZoomDodge(
            dock = dockEdge,
            mode = displayMode,
            hostTopPx = hostTopPx,
            hostHeightPx = hostHeightPx,
            parentHeightPx = bounds.parentHeight,
            zoomStackBottomSafePx = zoomBottomSafeDp.dpPx(),
            zoomStackHeightPx = zoomHeightDp.dpPx()
        )
        if (dodge != lastReportedDodge) {
            lastReportedDodge = dodge
            onZoomDodgeChanged?.invoke(dodge)
        }
    }

    // =========================================================================
    // MODE 1A: EXPOSED VERTICAL SIDE RAIL (LEFT OR RIGHT — TOP TO BOTTOM-RIGHT!)
    // =========================================================================
    private fun buildVerticalSideRail(pal: LegendPalette, items: List<LegendItem>, bounds: Bounds) {
        val railWidth = 72.dpPx()
        val availH = (bounds.parentHeight - bounds.topSafePx - bounds.bottomSafePx).coerceAtLeast(180.dpPx())
        val railMaxH = minOf(336.dpPx(), availH)
        val clampedTop = FloatingLegendDockCalculator.normalizedRatioToTop(verticalRatio, railMaxH, bounds)
        val leftX = if (dockEdge == DockEdge.LEFT) bounds.sideMarginPx else (bounds.parentWidth - railWidth - bounds.sideMarginPx)

        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 17f * dp
                setColor(glassColor(pal))
                setStroke(1.5f.dpPx().coerceAtLeast(2), pal.amber)
            }
            elevation = 6f * dp
            setPadding(4.dpPx(), 6.dpPx(), 4.dpPx(), 6.dpPx())
        }

        // Top Header: "LEGEND" + compact "−" tuck button (NO tiny dots!)
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(2.dpPx(), 0, 2.dpPx(), 5.dpPx())
            tag = "HEADER_DRAG"
        }
        headerRow.addView(TextView(context).apply {
            text = "LEGEND"
            setTextColor(pal.amber)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.6f)
            setTypeface(null, Typeface.BOLD)
            letterSpacing = 0.04f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        })
        val btnTuck = TextView(context).apply {
            text = "−"
            tag = "NO_DRAG"
            gravity = Gravity.CENTER
            setTextColor(pal.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 5f * dp
                setColor(pal.surface2)
                setStroke(1.dpPx().coerceAtLeast(1), pal.border)
            }
            layoutParams = LinearLayout.LayoutParams(18.dpPx(), 18.dpPx())
            setOnClickListener {
                displayMode = DisplayMode.PILL
                selectedSwatch = null
                saveState()
                rebuildActiveContent()
            }
        }
        headerRow.addView(btnTuck)
        shell.addView(headerRow)

        // Subtle Divider
        shell.addView(View(context).apply {
            setBackgroundColor(pal.border)
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1.dpPx().coerceAtLeast(1)).apply {
                bottomMargin = 3.dpPx()
            }
        })

        // Scrollable 16-Item Vertical Swatch List
        val scrollList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        items.forEach { item ->
            val isSelected = selectedSwatch == item.swatch
            val itemTile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(2.dpPx(), 4.dpPx(), 2.dpPx(), 4.dpPx())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 10f * dp
                    setColor(if (isSelected) pal.goldSoft else Color.TRANSPARENT)
                    if (isSelected) setStroke(1.dpPx().coerceAtLeast(1), pal.amber)
                }
                layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = 2.dpPx()
                }
                isClickable = true
                setOnClickListener {
                    selectedSwatch = if (selectedSwatch == item.swatch) null else item.swatch
                    rebuildActiveContent()
                }
            }
            val swatchView = TreeLegendBottomSheetHelper.createSwatchView(context, item.swatch, pal, compact = true).apply {
                layoutParams = LinearLayout.LayoutParams(38.dpPx(), 19.dpPx())
            }
            val labelTv = TextView(context).apply {
                text = item.shortLabel
                setTextColor(if (isSelected) pal.amber else pal.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.6f)
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = 1.dpPx()
                }
            }
            itemTile.addView(swatchView)
            itemTile.addView(labelTv)
            scrollList.addView(itemTile)
        }

        val scrollView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            val listMaxH = (railMaxH - 64.dpPx()).coerceAtLeast(90.dpPx())
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, listMaxH)
            addView(scrollList)
        }
        shell.addView(scrollView)

        // Bottom CTA: "All 16 ▸" (Left) or "◂ All 16" (Right)
        val btnAll = TextView(context).apply {
            text = if (dockEdge == DockEdge.LEFT) "All 16 ▸" else "◂ All 16"
            tag = "NO_DRAG"
            gravity = Gravity.CENTER
            setTextColor(pal.pillActiveTxt)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.6f)
            setTypeface(null, Typeface.BOLD)
            setPadding(2.dpPx(), 5.dpPx(), 2.dpPx(), 5.dpPx())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f * dp
                setColor(pal.amber)
            }
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = 4.dpPx()
            }
            setOnClickListener {
                displayMode = DisplayMode.DRAWER
                rebuildActiveContent()
            }
        }
        shell.addView(btnAll)

        val dragHost = DraggableLegendContainer(
            context = context,
            instantDrag = false,
            onTapRestore = null
        ).apply {
            addView(shell, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            layoutParams = LayoutParams(railWidth, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                leftMargin = leftX
                topMargin = clampedTop
            }
        }
        contentLayer.addView(dragHost)

        // Inline Meaning Tooltip if user tapped a swatch
        val selItem = items.find { it.swatch == selectedSwatch }
        if (selItem != null) {
            val tipW = minOf(228.dpPx(), (bounds.parentWidth - railWidth - 28.dpPx()).coerceAtLeast(160.dpPx()))
            val tipX = if (dockEdge == DockEdge.LEFT) {
                leftX + railWidth + 8.dpPx()
            } else {
                (leftX - tipW - 8.dpPx()).coerceAtLeast(10.dpPx())
            }
            val tipY = clampedTop.coerceIn(bounds.topSafePx, (bounds.parentHeight - bounds.bottomSafePx - 120.dpPx()).coerceAtLeast(bounds.topSafePx))
            contentLayer.addView(buildInlineTooltipCard(pal, selItem).apply {
                layoutParams = LayoutParams(tipW, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                    leftMargin = tipX
                    topMargin = tipY
                }
            })
        }

        notifyZoomDodge(clampedTop, railMaxH)
    }

    // =========================================================================
    // MODE 1B: AUTO-MORPHED BOTTOM HORIZONTAL BAR (ABOVE LENS / GEN / FOLD!)
    // =========================================================================
    private fun buildBottomHorizontalBar(pal: LegendPalette, items: List<LegendItem>, bounds: Bounds) {
        val barHeight = 50.dpPx()
        val barTop = (bounds.parentHeight - bounds.bottomSafePx - barHeight).coerceAtLeast(bounds.topSafePx)
        val barWidth = (bounds.parentWidth - 20.dpPx()).coerceAtLeast(220.dpPx())

        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 15f * dp
                setColor(glassColor(pal))
                setStroke(1.5f.dpPx().coerceAtLeast(2), pal.amber)
            }
            elevation = 6f * dp
            setPadding(8.dpPx(), 4.dpPx(), 7.dpPx(), 4.dpPx())
        }

        // Left "Tree Legend" Label (acts as fast header drag zone too!)
        val lbl = TextView(context).apply {
            text = "Tree Legend"
            tag = "HEADER_DRAG"
            setTextColor(pal.amber)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            setPadding(0, 0, 6.dpPx(), 0)
        }
        shell.addView(lbl)

        shell.addView(View(context).apply {
            setBackgroundColor(pal.border)
            layoutParams = LinearLayout.LayoutParams(1.dpPx().coerceAtLeast(1), 22.dpPx()).apply {
                marginEnd = 5.dpPx()
            }
        })

        // Horizontally scrollable chips for all 16 items
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        items.forEach { item ->
            val isSelected = selectedSwatch == item.swatch
            val chip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(6.dpPx(), 4.dpPx(), 7.dpPx(), 4.dpPx())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 9f * dp
                    setColor(if (isSelected) pal.goldSoft else pal.surface2)
                    setStroke(1.dpPx().coerceAtLeast(1), if (isSelected) pal.amber else Color.TRANSPARENT)
                }
                layoutParams = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = 5.dpPx()
                }
                isClickable = true
                setOnClickListener {
                    selectedSwatch = if (selectedSwatch == item.swatch) null else item.swatch
                    rebuildActiveContent()
                }
            }
            chip.addView(TreeLegendBottomSheetHelper.createSwatchView(context, item.swatch, pal, compact = true).apply {
                layoutParams = LinearLayout.LayoutParams(28.dpPx(), 16.dpPx())
            })
            chip.addView(TextView(context).apply {
                text = item.shortLabel
                setTextColor(if (isSelected) pal.amber else pal.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.2f)
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                setPadding(4.dpPx(), 0, 0, 0)
            })
            row.addView(chip)
        }

        val hsv = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            addView(row)
        }
        shell.addView(hsv)

        // "All 16 ▲" Button
        val btnAll = TextView(context).apply {
            text = "All 16 ▲"
            tag = "NO_DRAG"
            gravity = Gravity.CENTER
            setTextColor(pal.pillActiveTxt)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            setTypeface(null, Typeface.BOLD)
            setPadding(8.dpPx(), 6.dpPx(), 8.dpPx(), 6.dpPx())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 9f * dp
                setColor(pal.amber)
            }
            layoutParams = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = 5.dpPx()
                marginEnd = 4.dpPx()
            }
            setOnClickListener {
                displayMode = DisplayMode.DRAWER
                rebuildActiveContent()
            }
        }
        shell.addView(btnAll)

        // Compact "−" Tuck Button
        val btnTuck = TextView(context).apply {
            text = "−"
            tag = "NO_DRAG"
            gravity = Gravity.CENTER
            setTextColor(pal.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 7f * dp
                setColor(pal.surface2)
                setStroke(1.dpPx().coerceAtLeast(1), pal.border)
            }
            layoutParams = LinearLayout.LayoutParams(24.dpPx(), 26.dpPx())
            setOnClickListener {
                displayMode = DisplayMode.PILL
                selectedSwatch = null
                saveState()
                rebuildActiveContent()
            }
        }
        shell.addView(btnTuck)

        // Inline tooltip floating right above the Bottom Bar if tapped
        val selItem = items.find { it.swatch == selectedSwatch }
        if (selItem != null) {
            contentLayer.addView(buildInlineTooltipCard(pal, selItem).apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                    marginStart = 10.dpPx()
                    marginEnd = 10.dpPx()
                    bottomMargin = bounds.bottomSafePx + barHeight + 6.dpPx()
                }
            })
        }

        val dragHost = DraggableLegendContainer(
            context = context,
            instantDrag = false,
            onTapRestore = null
        ).apply {
            addView(shell, LayoutParams(LayoutParams.MATCH_PARENT, barHeight))
            layoutParams = LayoutParams(barWidth, barHeight, Gravity.TOP or Gravity.START).apply {
                leftMargin = 10.dpPx()
                topMargin = barTop
            }
        }
        contentLayer.addView(dragHost)

        notifyZoomDodge(barTop, barHeight)
    }

    // =========================================================================
    // MODE 2: TUCKED DRAGGABLE "Tree Legend" PILL (LEFT / RIGHT / BOTTOM!)
    // =========================================================================
    private fun buildTuckedPill(pal: LegendPalette, bounds: Bounds) {
        val pillH = 36.dpPx()
        val arrow = when (dockEdge) {
            DockEdge.BOTTOM -> "▲"
            DockEdge.LEFT -> "▸"
            DockEdge.RIGHT -> "◂"
        }
        val textVal = if (dockEdge == DockEdge.RIGHT) "$arrow  Tree Legend" else "Tree Legend  $arrow"
        val pillTv = TextView(context).apply {
            text = textVal
            setTextColor(pal.amber)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(13.dpPx(), 0, 13.dpPx(), 0)
            elevation = 6f * dp
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 99f * dp
                setColor(glassColor(pal))
                setStroke(1.5f.dpPx().coerceAtLeast(2), pal.amber)
            }
        }
        pillTv.measure(
            MeasureSpec.makeMeasureSpec(bounds.parentWidth, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(pillH, MeasureSpec.EXACTLY)
        )
        val pillW = pillTv.measuredWidth.coerceAtLeast(108.dpPx())
        val leftX = when (dockEdge) {
            DockEdge.BOTTOM -> ((bounds.parentWidth - pillW) / 2).coerceAtLeast(10.dpPx())
            DockEdge.LEFT -> bounds.sideMarginPx
            DockEdge.RIGHT -> (bounds.parentWidth - pillW - bounds.sideMarginPx).coerceAtLeast(10.dpPx())
        }
        val topY = if (dockEdge == DockEdge.BOTTOM) {
            (bounds.parentHeight - bounds.bottomSafePx - pillH).coerceAtLeast(bounds.topSafePx)
        } else {
            FloatingLegendDockCalculator.normalizedRatioToTop(verticalRatio, pillH, bounds)
        }

        val dragHost = DraggableLegendContainer(
            context = context,
            instantDrag = true,
            onTapRestore = {
                displayMode = DisplayMode.EXPOSED
                saveState()
                rebuildActiveContent()
            }
        ).apply {
            addView(pillTv, LayoutParams(pillW, pillH))
            layoutParams = LayoutParams(pillW, pillH, Gravity.TOP or Gravity.START).apply {
                leftMargin = leftX
                topMargin = topY
            }
        }
        contentLayer.addView(dragHost)
        notifyZoomDodge(topY, pillH)
    }

    // =========================================================================
    // MODE 3: EXPANDED AUTO-MIRRORING ALL-16 TREE LEGEND DRAWER
    // =========================================================================
    private fun buildExpandedDrawer(pal: LegendPalette, allItems: List<LegendItem>, bounds: Bounds) {
        val isBottom = dockEdge == DockEdge.BOTTOM
        val filtered = when (activeCategory) {
            LegendCategory.ALL -> allItems
            LegendCategory.LINES -> allItems.filter { it.category == LegendCategory.LINES }
            LegendCategory.PEOPLE -> allItems.filter { it.category == LegendCategory.PEOPLE }
            LegendCategory.CLANS -> allItems.filter { it.category == LegendCategory.CLANS }
        }

        val drawer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            elevation = 9f * dp
            isClickable = true
            clipToOutline = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18f * dp
                setColor(glassColor(pal))
                setStroke(1.5f.dpPx().coerceAtLeast(2), pal.amber)
            }
        }

        // Header Row with Quick Dock Switchers (⇤ ⤓ ⇥) + Collapse
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12.dpPx(), 10.dpPx(), 10.dpPx(), 8.dpPx())
        }
        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(context).apply {
            text = "Tree Legend (All 16)"
            setTextColor(pal.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
        })
        titleCol.addView(TextView(context).apply {
            val dockName = when (dockEdge) {
                DockEdge.LEFT -> "Left"
                DockEdge.RIGHT -> "Right"
                DockEdge.BOTTOM -> "Bottom"
            }
            text = "Docked $dockName · Hold rail anytime to move"
            setTextColor(pal.muted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
        })
        header.addView(titleCol)

        fun createCircleBtn(glyph: String, isActive: Boolean = false, onClick: () -> Unit): TextView {
            return TextView(context).apply {
                text = glyph
                gravity = Gravity.CENTER
                setTextColor(if (isActive) pal.pillActiveTxt else pal.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTypeface(null, Typeface.BOLD)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (isActive) pal.amber else pal.surface2)
                    setStroke(1.dpPx().coerceAtLeast(1), if (isActive) pal.amber else pal.border)
                }
                layoutParams = LinearLayout.LayoutParams(26.dpPx(), 26.dpPx()).apply {
                    marginStart = 4.dpPx()
                }
                setOnClickListener { onClick() }
            }
        }

        header.addView(createCircleBtn("⇤", dockEdge == DockEdge.LEFT) {
            dockEdge = DockEdge.LEFT
            selectedSwatch = null
            saveState()
            rebuildActiveContent()
        })
        header.addView(createCircleBtn("⤓", dockEdge == DockEdge.BOTTOM) {
            dockEdge = DockEdge.BOTTOM
            selectedSwatch = null
            saveState()
            rebuildActiveContent()
        })
        header.addView(createCircleBtn("⇥", dockEdge == DockEdge.RIGHT) {
            dockEdge = DockEdge.RIGHT
            selectedSwatch = null
            saveState()
            rebuildActiveContent()
        })
        val collapseGlyph = when (dockEdge) {
            DockEdge.LEFT -> "‹"
            DockEdge.RIGHT -> "›"
            DockEdge.BOTTOM -> "▼"
        }
        header.addView(createCircleBtn(collapseGlyph) {
            displayMode = DisplayMode.EXPOSED
            selectedSwatch = null
            saveState()
            rebuildActiveContent()
        })
        drawer.addView(header)

        // Category Filter Pills
        val catRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10.dpPx(), 0, 10.dpPx(), 8.dpPx())
        }
        LegendCategory.values().forEachIndexed { idx, cat ->
            val active = cat == activeCategory
            catRow.addView(TextView(context).apply {
                text = cat.label
                setTextColor(if (active) pal.pillActiveTxt else pal.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                setTypeface(null, Typeface.BOLD)
                setPadding(10.dpPx(), 4.dpPx(), 10.dpPx(), 4.dpPx())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 99f * dp
                    setColor(if (active) pal.amber else pal.surface2)
                    setStroke(1.dpPx().coerceAtLeast(1), if (active) pal.amber else pal.border)
                }
                layoutParams = LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    if (idx > 0) marginStart = 5.dpPx()
                }
                setOnClickListener {
                    activeCategory = cat
                    rebuildActiveContent()
                }
            })
        }
        drawer.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(catRow)
        })

        drawer.addView(View(context).apply {
            setBackgroundColor(pal.dividerSoft)
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1.dpPx().coerceAtLeast(1))
        })

        // Scrollable Items Container (1-col Detailed on Left/Right, Crisp 2-col Grid on Bottom!)
        val itemsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8.dpPx(), 8.dpPx(), 8.dpPx(), 10.dpPx())
        }

        if (isBottom) {
            filtered.chunked(2).forEach { pair ->
                val gridRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = 6.dpPx()
                    }
                }
                pair.forEachIndexed { colIdx, item ->
                    val isSel = selectedSwatch == item.swatch
                    val tile = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(7.dpPx(), 6.dpPx(), 7.dpPx(), 6.dpPx())
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = 11f * dp
                            setColor(if (isSel) pal.goldSoft else pal.surface2)
                            setStroke(1.dpPx().coerceAtLeast(1), if (isSel) pal.amber else pal.border)
                        }
                        layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (colIdx == 0) marginEnd = 3.dpPx() else marginStart = 3.dpPx()
                        }
                        setOnClickListener {
                            selectedSwatch = if (selectedSwatch == item.swatch) null else item.swatch
                            rebuildActiveContent()
                        }
                    }
                    tile.addView(FrameLayout(context).apply {
                        layoutParams = LinearLayout.LayoutParams(40.dpPx(), 24.dpPx())
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = 7f * dp
                            setColor(pal.surface)
                        }
                        addView(TreeLegendBottomSheetHelper.createSwatchView(context, item.swatch, pal, compact = true).apply {
                            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                        })
                    })
                    tile.addView(TextView(context).apply {
                        text = item.shortLabel
                        setTextColor(toneColor(item.tone, pal))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f)
                        setTypeface(null, Typeface.BOLD)
                        maxLines = 2
                        layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginStart = 7.dpPx()
                        }
                    })
                    gridRow.addView(tile)
                }
                if (pair.size == 1) {
                    gridRow.addView(View(context).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = 3.dpPx() }
                    })
                }
                itemsContainer.addView(gridRow)
            }
        } else {
            filtered.forEach { item ->
                val isSel = selectedSwatch == item.swatch
                val rowCard = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(8.dpPx(), 7.dpPx(), 8.dpPx(), 7.dpPx())
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 11f * dp
                        setColor(if (isSel) pal.goldSoft else pal.surface2)
                        setStroke(1.dpPx().coerceAtLeast(1), if (isSel) pal.amber else Color.TRANSPARENT)
                    }
                    layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = 5.dpPx()
                    }
                    setOnClickListener {
                        selectedSwatch = if (selectedSwatch == item.swatch) null else item.swatch
                        rebuildActiveContent()
                    }
                }
                rowCard.addView(FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(48.dpPx(), 28.dpPx())
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 8f * dp
                        setColor(pal.surface)
                        setStroke(1.dpPx().coerceAtLeast(1), pal.border)
                    }
                    addView(TreeLegendBottomSheetHelper.createSwatchView(context, item.swatch, pal, compact = true).apply {
                        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                    })
                })
                val col = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = 9.dpPx()
                    }
                }
                col.addView(TextView(context).apply {
                    text = item.title
                    setTextColor(toneColor(item.tone, pal))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    setTypeface(null, Typeface.BOLD)
                })
                col.addView(TextView(context).apply {
                    text = item.desc
                    setTextColor(pal.muted)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.2f)
                    setLineSpacing(1.5f * dp, 1f)
                    layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                        topMargin = 1.dpPx()
                    }
                })
                rowCard.addView(col)
                itemsContainer.addView(rowCard)
            }
        }

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            addView(itemsContainer)
        }
        drawer.addView(scroll)

        // Bottom live explanation footer when Bottom 2-col drawer has a tapped tile
        if (isBottom) {
            val sel = allItems.find { it.swatch == selectedSwatch }
            drawer.addView(View(context).apply {
                setBackgroundColor(pal.dividerSoft)
                layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 1.dpPx().coerceAtLeast(1))
            })
            drawer.addView(TextView(context).apply {
                text = if (sel != null) "${sel.title}: ${sel.desc}" else "Tap any symbol above to read its plain-English explanation."
                setTextColor(if (sel != null) pal.text else pal.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f)
                setPadding(12.dpPx(), 8.dpPx(), 12.dpPx(), 9.dpPx())
                layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    val inset = 2.dpPx()
                    marginStart = inset
                    marginEnd = inset
                    bottomMargin = inset
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setColor(pal.surface)
                    cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, 16f * dp, 16f * dp, 16f * dp, 16f * dp)
                }
            })
        }

        val drawerLp = if (isBottom) {
            val maxH = minOf(355.dpPx(), (bounds.parentHeight - bounds.topSafePx - bounds.bottomSafePx).coerceAtLeast(220.dpPx()))
            LayoutParams(LayoutParams.MATCH_PARENT, maxH, Gravity.BOTTOM).apply {
                marginStart = 10.dpPx()
                marginEnd = 10.dpPx()
                bottomMargin = bounds.bottomSafePx
            }
        } else {
            val drawerW = minOf(268.dpPx(), (bounds.parentWidth * 0.72f).toInt())
            val gravity = if (dockEdge == DockEdge.LEFT) Gravity.START else Gravity.END
            LayoutParams(drawerW, LayoutParams.MATCH_PARENT, gravity).apply {
                if (dockEdge == DockEdge.LEFT) marginStart = 10.dpPx() else marginEnd = 10.dpPx()
                topMargin = bounds.topSafePx
                bottomMargin = bounds.bottomSafePx
            }
        }
        contentLayer.addView(drawer, drawerLp)
        notifyZoomDodge(bounds.topSafePx, bounds.parentHeight - bounds.topSafePx - bounds.bottomSafePx)
    }

    private fun buildInlineTooltipCard(pal: LegendPalette, item: LegendItem): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            elevation = 8f * dp
            isClickable = true
            setPadding(10.dpPx(), 9.dpPx(), 10.dpPx(), 9.dpPx())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * dp
                setColor(glassColor(pal))
                setStroke(1.5f.dpPx().coerceAtLeast(2), pal.amber)
            }
            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topRow.addView(FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(42.dpPx(), 24.dpPx())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 7f * dp
                    setColor(pal.surface2)
                }
                addView(TreeLegendBottomSheetHelper.createSwatchView(context, item.swatch, pal, compact = true).apply {
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                })
            })
            topRow.addView(TextView(context).apply {
                text = item.title
                setTextColor(toneColor(item.tone, pal))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.8f)
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = 8.dpPx()
                    marginEnd = 6.dpPx()
                }
            })
            topRow.addView(TextView(context).apply {
                text = "✕"
                gravity = Gravity.CENTER
                setTextColor(pal.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTypeface(null, Typeface.BOLD)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(pal.surface2)
                    setStroke(1.dpPx().coerceAtLeast(1), pal.border)
                }
                layoutParams = LinearLayout.LayoutParams(22.dpPx(), 22.dpPx())
                setOnClickListener {
                    selectedSwatch = null
                    rebuildActiveContent()
                }
            })
            addView(topRow)
            addView(TextView(context).apply {
                text = item.desc
                setTextColor(pal.muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f)
                setLineSpacing(1.5f * dp, 1f)
                layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = 5.dpPx()
                }
            })
        }
    }

    private fun toneColor(tone: TitleTone, pal: LegendPalette): Int = when (tone) {
        TitleTone.AMBER -> pal.amber
        TitleTone.RED -> pal.red
        TitleTone.MINT -> pal.mint
        TitleTone.NORMAL -> pal.text
    }

    // =========================================================================
    // HOLD-ANYWHERE DRAG CONTAINER WITH 3-ZONE MAGNETIC SNAP
    // =========================================================================
    private inner class DraggableLegendContainer(
        context: Context,
        private val instantDrag: Boolean,
        private val onTapRestore: (() -> Unit)?
    ) : FrameLayout(context) {

        private val handler = Handler(Looper.getMainLooper())
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var downRawX = 0f
        private var downRawY = 0f
        private var origLeft = 0
        private var origTop = 0
        private var armed = false
        private var dragging = false
        private var canceledToChildren = false
        private var ignoringTouch = false
        private var startedOnHeader = false
        private var pendingZone: DockEdge = dockEdge

        private val holdRunnable = Runnable {
            if (!ignoringTouch && !armed) {
                armDrag()
            }
        }

        private fun armDrag() {
            armed = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            animate().scaleX(1.04f).scaleY(1.04f).setDuration(110).start()
            elevation = 12f * dp
            moveToastView.visibility = View.VISIBLE
            parent?.requestDisallowInterceptTouchEvent(true)
        }

        private fun hitTaggedDescendant(view: View, rawX: Float, rawY: Float, tagName: String): Boolean {
            if (view.visibility != View.VISIBLE) return false
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            val inside = rawX >= loc[0] && rawX <= loc[0] + view.width && rawY >= loc[1] && rawY <= loc[1] + view.height
            if (!inside) return false
            if (view.tag == tagName) return true
            if (view is ViewGroup) {
                for (i in view.childCount - 1 downTo 0) {
                    if (hitTaggedDescendant(view.getChildAt(i), rawX, rawY, tagName)) return true
                }
            }
            return false
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    armed = false
                    dragging = false
                    canceledToChildren = false
                    pendingZone = dockEdge
                    ignoringTouch = hitTaggedDescendant(this, ev.rawX, ev.rawY, "NO_DRAG")
                    if (ignoringTouch) {
                        return super.dispatchTouchEvent(ev)
                    }
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    val lp = layoutParams as LayoutParams
                    origLeft = lp.leftMargin
                    origTop = lp.topMargin

                    startedOnHeader = hitTaggedDescendant(this, ev.rawX, ev.rawY, "HEADER_DRAG")
                    val delayMs = if (instantDrag || startedOnHeader) 140L else 260L
                    handler.removeCallbacks(holdRunnable)
                    handler.postDelayed(holdRunnable, delayMs)
                    super.dispatchTouchEvent(ev)
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (ignoringTouch) return super.dispatchTouchEvent(ev)
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    val dist = hypot(dx.toDouble(), dy.toDouble())

                    if (!armed) {
                        if (dist > touchSlop) {
                            handler.removeCallbacks(holdRunnable)
                            if (instantDrag || startedOnHeader) {
                                armDrag()
                            } else {
                                // User swiped quickly to scroll the 16 legend items -> hand off cleanly!
                                ignoringTouch = true
                                return super.dispatchTouchEvent(ev)
                            }
                        } else {
                            return super.dispatchTouchEvent(ev)
                        }
                    }

                    // Armed: cancel any child press/scroll once, then move host smoothly!
                    if (!canceledToChildren) {
                        canceledToChildren = true
                        val cancelEv = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancelEv)
                        cancelEv.recycle()
                    }
                    dragging = true

                    val bounds = currentBounds()
                    val lp = layoutParams as LayoutParams
                    val maxLeft = (bounds.parentWidth - width - 8.dpPx()).coerceAtLeast(8.dpPx())
                    val maxTop = (bounds.parentHeight - height - 66.dpPx()).coerceAtLeast(bounds.topSafePx)
                    val newLeft = (origLeft + dx).toInt().coerceIn(8.dpPx(), maxLeft)
                    val newTop = (origTop + dy).toInt().coerceIn(bounds.topSafePx, maxTop)
                    lp.leftMargin = newLeft
                    lp.topMargin = newTop
                    layoutParams = lp

                    val parentLoc = IntArray(2)
                    contentLayer.getLocationOnScreen(parentLoc)
                    val fingerXInParent = (ev.rawX - parentLoc[0]).coerceIn(0f, bounds.parentWidth.toFloat())
                    val isWideBar = width > bounds.parentWidth / 2
                    val dropHostLeft = if (isWideBar) fingerXInParent else newLeft.toFloat()
                    val dropHostWidth = if (isWideBar) 1 else width

                    pendingZone = FloatingLegendDockCalculator.resolveDropZone(
                        hostLeftPx = dropHostLeft,
                        hostTopPx = newTop.toFloat(),
                        hostWidthPx = dropHostWidth,
                        hostHeightPx = height,
                        bounds = bounds,
                        bottomZoneBandPx = 56.dpPx(),
                        sideGuardPx = 74.dpPx()
                    )
                    showSnapPreview(pendingZone)
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(holdRunnable)
                    moveToastView.visibility = View.GONE
                    showSnapPreview(null)
                    animate().scaleX(1f).scaleY(1f).setDuration(100).start()
                    parent?.requestDisallowInterceptTouchEvent(false)

                    if (ignoringTouch) {
                        ignoringTouch = false
                        return super.dispatchTouchEvent(ev)
                    }

                    if (dragging) {
                        val bounds = currentBounds()
                        val lp = layoutParams as LayoutParams
                        dockEdge = pendingZone
                        if (dockEdge != DockEdge.BOTTOM) {
                            val targetH = if (displayMode == DisplayMode.PILL) 36.dpPx() else minOf(
                                336.dpPx(),
                                (bounds.parentHeight - bounds.topSafePx - bounds.bottomSafePx).coerceAtLeast(180.dpPx())
                            )
                            val clamped = FloatingLegendDockCalculator.clampVerticalTop(lp.topMargin.toFloat(), targetH, bounds)
                            verticalRatio = FloatingLegendDockCalculator.topToNormalizedRatio(clamped, targetH, bounds)
                        }
                        selectedSwatch = null
                        saveState()
                        dragging = false
                        armed = false
                        rebuildActiveContent()
                        return true
                    }

                    if (armed) {
                        // User held until lift glow but released without dragging
                        armed = false
                        return true
                    }

                    if (ev.actionMasked == MotionEvent.ACTION_UP && onTapRestore != null) {
                        onTapRestore.invoke()
                        return true
                    }
                    return super.dispatchTouchEvent(ev)
                }
            }
            return super.dispatchTouchEvent(ev)
        }
    }
}
