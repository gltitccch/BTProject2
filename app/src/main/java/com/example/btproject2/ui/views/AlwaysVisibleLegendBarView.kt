package com.example.btproject2.ui.views

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.btproject2.R

/**
 * Always-Visible Legend Bar (Direction A + B Hybrid).
 * Explicitly displays core line & medallion swatches on screen with zero click required,
 * with pinned "All ▸" (full 3-tab Tree Legend) and "−" minimize toggle (tucks to "Legend ▸").
 */
class AlwaysVisibleLegendBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var onOpenFullLegend: (() -> Unit)? = null

    private var isMinimized: Boolean = false
    private lateinit var expandedShell: LinearLayout
    private lateinit var collapsedPill: TextView

    init {
        buildViews()
    }

    private fun buildViews() {
        removeAllViews()
        val dp = resources.displayMetrics.density
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

        val cardFill = if (isDark) Color.parseColor("#EE1B1815") else Color.parseColor("#F5FFFFFF")
        val borderColor = if (isDark) Color.parseColor("#47D98A4E") else Color.parseColor("#42A85116")
        val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
        val accentColor = if (isDark) Color.parseColor("#D98A4E") else Color.parseColor("#A85116")
        val bioLineColor = if (isDark) Color.parseColor("#C8BEB0") else Color.parseColor("#9C5A25")
        val amberColor = Color.parseColor("#C87A28")
        val redColor = Color.parseColor("#D93838")
        val minBtnBgColor = if (isDark) Color.parseColor("#2A2520") else Color.parseColor("#EFE8DA")

        val shellBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 11f * dp
            setColor(cardFill)
            setStroke((1 * dp).toInt().coerceAtLeast(1), borderColor)
        }

        // 1. Expanded Horizontal Legend Bar (Direction A)
        expandedShell = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = shellBg
            elevation = 3f * dp
            setPadding((9 * dp).toInt(), (5 * dp).toInt(), (7 * dp).toInt(), (5 * dp).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }

        val itemsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        fun addSwatchItem(label: String, swatch: View) {
            val chip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (11 * dp).toInt()
                }
            }
            chip.addView(swatch)
            chip.addView(TextView(context).apply {
                text = label
                setTextColor(textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                setPadding((4 * dp).toInt(), 0, 0, 0)
            })
            itemsRow.addView(chip)
        }

        addSwatchItem("Biological", LineSwatchView(context, SwatchKind.SOLID, bioLineColor))
        addSwatchItem("Adoptive", LineSwatchView(context, SwatchKind.DASHED, amberColor))
        addSwatchItem("Married", TextView(context).apply {
            text = "♥"
            setTextColor(amberColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
        })
        addSwatchItem("Non-Marital", LineSwatchView(context, SwatchKind.SOLID, redColor))
        addSwatchItem("Pedigree Collapse", LineSwatchView(context, SwatchKind.DOUBLE, redColor))
        addSwatchItem("Male / Female", LineSwatchView(context, SwatchKind.RINGS, bioLineColor))

        val hsv = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(itemsRow)
        }
        expandedShell.addView(hsv)

        // Vertical Divider
        val divider = View(context).apply {
            setBackgroundColor(borderColor)
            layoutParams = LinearLayout.LayoutParams((1 * dp).toInt().coerceAtLeast(1), (16 * dp).toInt()).apply {
                marginStart = (4 * dp).toInt()
                marginEnd = (7 * dp).toInt()
            }
        }
        expandedShell.addView(divider)

        // Pinned "All ▸" button (opens full 3-tab Tree Legend & Guide)
        val btnAll = TextView(context).apply {
            text = "All ▸"
            setTextColor(accentColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTypeface(null, Typeface.BOLD)
            setPadding((3 * dp).toInt(), (3 * dp).toInt(), (6 * dp).toInt(), (3 * dp).toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpenFullLegend?.invoke() }
        }
        expandedShell.addView(btnAll)

        // Pinned "−" minimize button (Direction B hybrid)
        val minBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 6f * dp
            setColor(minBtnBgColor)
            setStroke((1 * dp).toInt().coerceAtLeast(1), borderColor)
        }
        val btnMin = TextView(context).apply {
            text = "−"
            gravity = Gravity.CENTER
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            background = minBg
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams((22 * dp).toInt(), (22 * dp).toInt())
            setOnClickListener { setMinimized(true) }
        }
        expandedShell.addView(btnMin)

        // 2. Collapsed Compact Pill ("Legend ▸")
        val pillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * dp
            setColor(cardFill)
            setStroke((1 * dp).toInt().coerceAtLeast(1), borderColor)
        }
        collapsedPill = TextView(context).apply {
            text = "Legend ▸"
            setTextColor(accentColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTypeface(null, Typeface.BOLD)
            background = pillBg
            elevation = 3f * dp
            setPadding((11 * dp).toInt(), (5 * dp).toInt(), (11 * dp).toInt(), (5 * dp).toInt())
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.START)
            setOnClickListener { setMinimized(false) }
        }

        addView(expandedShell)
        addView(collapsedPill)
        applyVisibility()
    }

    fun setMinimized(minimized: Boolean) {
        isMinimized = minimized
        applyVisibility()
    }

    private fun applyVisibility() {
        expandedShell.visibility = if (isMinimized) View.GONE else View.VISIBLE
        collapsedPill.visibility = if (isMinimized) View.VISIBLE else View.GONE
    }

    private enum class SwatchKind { SOLID, DASHED, DOUBLE, RINGS }

    private class LineSwatchView(
        context: Context,
        private val kind: SwatchKind,
        color: Int
    ) : View(context) {
        private val dp = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = if (kind == SwatchKind.DOUBLE) 1.7f * dp else 2.2f * dp
            if (kind == SwatchKind.DASHED) {
                pathEffect = DashPathEffect(floatArrayOf(4f * dp, 3f * dp), 0f)
            }
        }
        private val malePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.parseColor("#3B82F6")
            style = Paint.Style.STROKE
            strokeWidth = 1.8f * dp
        }
        private val femalePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.parseColor("#EC4899")
            style = Paint.Style.STROKE
            strokeWidth = 1.8f * dp
        }

        init {
            layoutParams = LinearLayout.LayoutParams((19 * dp).toInt(), (12 * dp).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cy = height / 2f
            when (kind) {
                SwatchKind.SOLID, SwatchKind.DASHED -> {
                    canvas.drawLine(1.5f * dp, cy, width - 1.5f * dp, cy, paint)
                }
                SwatchKind.DOUBLE -> {
                    canvas.drawLine(1.5f * dp, cy - 2.4f * dp, width - 1.5f * dp, cy - 2.4f * dp, paint)
                    canvas.drawLine(1.5f * dp, cy + 2.4f * dp, width - 1.5f * dp, cy + 2.4f * dp, paint)
                }
                SwatchKind.RINGS -> {
                    val r = 4.2f * dp
                    canvas.drawCircle(5.5f * dp, cy, r, malePaint)
                    canvas.drawCircle(12.5f * dp, cy, r, femalePaint)
                }
            }
        }
    }
}
