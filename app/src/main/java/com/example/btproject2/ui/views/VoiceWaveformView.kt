package com.example.btproject2.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import kotlin.math.sin

/**
 * Lightweight 18-bar archival waveform view for inline Voice Capsule playback inside Family Records.
 */
class VoiceWaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val barHeights = floatArrayOf(
        0.38f, 0.65f, 0.92f, 0.54f, 0.78f, 0.42f, 0.88f, 0.96f, 0.62f,
        0.48f, 0.84f, 0.70f, 0.44f, 0.90f, 0.60f, 0.52f, 0.76f, 0.40f
    )

    private var isPlaying = false
    private var progressRatio = 0f
    private var pulsePhase = 0f
    private var pulseAnimator: ValueAnimator? = null

    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.pillar_accent)
        style = Paint.Style.FILL
    }

    private val idlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.pillar_border)
        style = Paint.Style.FILL
    }

    private val rect = RectF()

    fun setPlaybackState(playing: Boolean, progress: Float) {
        val clamped = progress.coerceIn(0f, 1f)
        val stateChanged = (isPlaying != playing)
        isPlaying = playing
        progressRatio = clamped

        if (stateChanged) {
            if (playing) startPulse() else stopPulse()
        }
        invalidate()
    }

    private fun startPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
            duration = 950L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                pulsePhase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        pulsePhase = 0f
    }

    override fun onDetachedFromWindow() {
        stopPulse()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val count = barHeights.size
        val slot = w / count
        val barW = (slot * 0.52f).coerceAtLeast(3f)
        val corner = barW / 2f
        val filledBars = if (isPlaying) (progressRatio * count).toInt().coerceAtLeast(1) else 0

        for (i in 0 until count) {
            val baseRatio = barHeights[i]
            val animatedRatio = if (isPlaying && i <= filledBars) {
                val mod = 0.85f + 0.15f * sin(pulsePhase + i * 0.65f)
                (baseRatio * mod).coerceIn(0.24f, 1f)
            } else {
                baseRatio
            }
            val barH = (h * animatedRatio).coerceAtLeast(barW)
            val left = i * slot + (slot - barW) / 2f
            val top = (h - barH) / 2f
            rect.set(left, top, left + barW, top + barH)
            val paint = if (isPlaying && i <= filledBars) activePaint else idlePaint
            canvas.drawRoundRect(rect, corner, corner, paint)
        }
    }
}
