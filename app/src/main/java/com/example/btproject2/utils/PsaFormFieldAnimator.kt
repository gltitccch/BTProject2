package com.example.btproject2.utils

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * Restrained native heritage animations for Milestone 2 matching the approved
 * `psa_birth_certificate_final_ux.html` motion specs 1-to-1:
 * - Animation 2: Soft Field Auto-Fill Cascade Wash (40ms / 140ms / 240ms stagger)
 * - Animation 3: Smooth Mismatch Resolve Collapse (280ms slide-up + fade) & Card Entrance (320ms)
 * - Gentle Horizontal Halt Shake (420ms) on blurry / wrong / mismatched documents
 */
object PsaFormFieldAnimator {

    fun animateAutoFillCascade(views: List<View>) {
        val density = views.firstOrNull()?.resources?.displayMetrics?.density ?: 2f
        views.forEachIndexed { idx, v ->
            if (v.visibility != View.VISIBLE) return@forEachIndexed
            val delay = 40L + idx * 100L
            v.alpha = 0.45f
            v.translationY = 4f * density
            v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delay)
                .setDuration(550L)
                .setInterpolator(DecelerateInterpolator(1.8f))
                .start()
        }
    }

    fun animateCardEntrance(view: View) {
        val density = view.resources.displayMetrics.density
        view.alpha = 0f
        view.translationY = 8f * density
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(320L)
            .setInterpolator(DecelerateInterpolator(2.0f))
            .start()
    }

    fun animateMismatchResolve(view: View, onFinished: () -> Unit) {
        val density = view.resources.displayMetrics.density
        view.animate()
            .alpha(0f)
            .translationY(-6f * density)
            .scaleX(0.97f)
            .scaleY(0.97f)
            .setDuration(280L)
            .withEndAction {
                view.alpha = 1f
                view.translationY = 0f
                view.scaleX = 1f
                view.scaleY = 1f
                onFinished()
            }
            .start()
    }

    fun animateGentleShake(view: View) {
        val d = view.resources.displayMetrics.density
        ObjectAnimator.ofFloat(
            view,
            View.TRANSLATION_X,
            0f, -5f * d, 5f * d, -3f * d, 3f * d, 0f
        ).apply {
            duration = 420L
            start()
        }
    }

    fun animateSealPop(view: View) {
        view.alpha = 0f
        view.scaleX = 0.92f
        view.scaleY = 0.92f
        AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(view, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(view, View.SCALE_X, 0.92f, 1f),
                ObjectAnimator.ofFloat(view, View.SCALE_Y, 0.92f, 1f)
            )
            startDelay = 420L
            duration = 450L
            interpolator = DecelerateInterpolator(2.0f)
            start()
        }
    }
}
