package com.example.btproject2.ui.views

import android.content.Context
import android.graphics.Typeface
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView

/**
 * Pure UI/UX typography view for Style C Serif headings (`font-family: Georgia/Serif`).
 * Prevents theme-level `@font/font_body_inter` async callbacks from overwriting explicit
 * classic Serif display typography on Activity launch or theme recreation.
 */
class HeritageSerifTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle
) : AppCompatTextView(context, attrs, defStyleAttr) {

    companion object {
        private val SERIF_BOLD: Typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    }

    init {
        super.setTypeface(SERIF_BOLD)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (typeface !== SERIF_BOLD) {
            super.setTypeface(SERIF_BOLD)
        }
    }

    override fun setTypeface(tf: Typeface?) {
        super.setTypeface(SERIF_BOLD)
    }

    override fun setTypeface(tf: Typeface?, style: Int) {
        super.setTypeface(SERIF_BOLD)
    }
}
