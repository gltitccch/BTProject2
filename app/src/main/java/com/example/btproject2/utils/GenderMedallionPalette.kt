package com.example.btproject2.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.example.btproject2.models.Person

/**
 * Single source of truth for KinTrace's Direction A Heritage Dual-Ring Medallions:
 * - Living Male: Slate Blue ring & fill with crisp blue initials (frames uploaded portraits in Blue)
 * - Living Female: Rose Pink ring & fill with crisp rose initials (frames uploaded portraits in Pink)
 * - Unspecified Gender: Heritage Gold/Amber neutral medallion
 * - Deceased (†): Memorial Slate center / grayscale portrait with softer Male/Female gender ring
 */
object GenderMedallionPalette {

    data class MedallionColors(
        val ring: Int,
        val fill: Int,
        val ink: Int,
        val innerHair: Int,
        val separatorRim: Int
    )

    private val framedAvatarCache = object : LruCache<String, Bitmap>(160) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }

    /**
     * Resolves exact ARGB colors for a medallion using pure integer constants so JVM unit tests
     * can validate all Light Linen / Dark Forest rules without requiring Android framework mocks.
     */
    fun resolveColors(gender: String?, isLiving: Boolean, isDark: Boolean): MedallionColors {
        val g = gender?.trim().orEmpty()
        val isFemale = g.equals("Female", ignoreCase = true)
        val isMale = g.equals("Male", ignoreCase = true)

        return if (isDark) {
            val sep = 0xFF11100E.toInt()
            if (!isLiving) {
                val fill = 0xFF1D1D1E.toInt()
                val ink = 0xFFD4CFC7.toInt()
                when {
                    isFemale -> MedallionColors(
                        ring = 0xFF9C6D80.toInt(),
                        fill = fill,
                        ink = ink,
                        innerHair = 0x269C6D80.toInt(),
                        separatorRim = sep
                    )
                    isMale -> MedallionColors(
                        ring = 0xFF657C94.toInt(),
                        fill = fill,
                        ink = ink,
                        innerHair = 0x26657C94.toInt(),
                        separatorRim = sep
                    )
                    else -> MedallionColors(
                        ring = 0xFF7D7872.toInt(),
                        fill = fill,
                        ink = ink,
                        innerHair = 0x267D7872.toInt(),
                        separatorRim = sep
                    )
                }
            } else {
                when {
                    isFemale -> MedallionColors(
                        ring = 0xFFC97893.toInt(),
                        fill = 0xFF291B21.toInt(),
                        ink = 0xFFF0C9D6.toInt(),
                        innerHair = 0x38C97893.toInt(),
                        separatorRim = sep
                    )
                    isMale -> MedallionColors(
                        ring = 0xFF6C9AC4.toInt(),
                        fill = 0xFF17212B.toInt(),
                        ink = 0xFFC5DCEF.toInt(),
                        innerHair = 0x386C9AC4.toInt(),
                        separatorRim = sep
                    )
                    else -> MedallionColors(
                        ring = 0xFFD98A4E.toInt(),
                        fill = 0xFF25201B.toInt(),
                        ink = 0xFFE9AE7D.toInt(),
                        innerHair = 0x38D98A4E.toInt(),
                        separatorRim = sep
                    )
                }
            }
        } else {
            val sep = 0xFFFFFFFF.toInt()
            if (!isLiving) {
                val fill = 0xFFE9EDF2.toInt()
                val ink = 0xFF475569.toInt()
                when {
                    isFemale -> MedallionColors(
                        ring = 0xFFAB7488.toInt(),
                        fill = fill,
                        ink = ink,
                        innerHair = 0x26AB7488.toInt(),
                        separatorRim = sep
                    )
                    isMale -> MedallionColors(
                        ring = 0xFF6A89A6.toInt(),
                        fill = fill,
                        ink = ink,
                        innerHair = 0x266A89A6.toInt(),
                        separatorRim = sep
                    )
                    else -> MedallionColors(
                        ring = 0xFF64748B.toInt(),
                        fill = fill,
                        ink = ink,
                        innerHair = 0x2664748B.toInt(),
                        separatorRim = sep
                    )
                }
            } else {
                when {
                    isFemale -> MedallionColors(
                        ring = 0xFFB84A70.toInt(),
                        fill = 0xFFFDF1F5.toInt(),
                        ink = 0xFF8C2B4E.toInt(),
                        innerHair = 0x38B84A70.toInt(),
                        separatorRim = sep
                    )
                    isMale -> MedallionColors(
                        ring = 0xFF2B5B84.toInt(),
                        fill = 0xFFEDF5FC.toInt(),
                        ink = 0xFF1B4163.toInt(),
                        innerHair = 0x382B5B84.toInt(),
                        separatorRim = sep
                    )
                    else -> MedallionColors(
                        ring = 0xFFB45309.toInt(),
                        fill = 0xFFFFF8EC.toInt(),
                        ink = 0xFF92400E.toInt(),
                        innerHair = 0x38B45309.toInt(),
                        separatorRim = sep
                    )
                }
            }
        }
    }

    /**
     * Compact deterministic fingerprint of an encoded member photo so caches detect additions,
     * replacements, and removals without retaining duplicate full Base64 strings.
     */
    fun photoSignature(base64: String?): String {
        if (base64.isNullOrBlank()) return ""
        return "${base64.length}_${base64.hashCode()}"
    }

    /**
     * Builds or fetches a cached circular portrait framed with Direction A's separator rim and
     * Male (Blue) / Female (Pink) / Memorial border ring.
     */
    fun getFramedPortraitBitmap(
        photoBase64: String,
        gender: String?,
        isLiving: Boolean,
        isDark: Boolean,
        sizePx: Int,
        ringWidthPx: Float
    ): Bitmap? {
        val sig = photoSignature(photoBase64)
        if (sig.isEmpty() || sizePx <= 0) return null
        val gTag = when {
            gender.equals("Female", ignoreCase = true) -> "F"
            gender.equals("Male", ignoreCase = true) -> "M"
            else -> "N"
        }
        val ringInt = ringWidthPx.coerceAtLeast(2f).toInt()
        val cacheKey = "${sig}_${gTag}_${isLiving}_${isDark}_${sizePx}_$ringInt"
        synchronized(framedAvatarCache) {
            val cached = framedAvatarCache.get(cacheKey)
            if (cached != null && !cached.isRecycled) return cached
        }

        val innerPx = (sizePx - ringInt * 2 - 2).coerceAtLeast(32)
        val circ = DocumentHelper.getCachedCircularAvatar(photoBase64, innerPx) ?: return null
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val spec = resolveColors(gender, isLiving, isDark)
        val cx = sizePx * 0.5f
        val cy = sizePx * 0.5f
        val ringR = (sizePx * 0.5f - ringWidthPx * 0.5f).coerceAtLeast(8f)
        val photoR = (ringR - ringWidthPx * 0.5f - 1.2f).coerceAtLeast(6f)

        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            if (!isLiving) {
                colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
            }
        }
        canvas.drawBitmap(circ, null, RectF(cx - photoR, cy - photoR, cx + photoR, cy + photoR), bmpPaint)

        val sepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = spec.separatorRim
            strokeWidth = 2f
        }
        canvas.drawCircle(cx, cy, (ringR - ringWidthPx * 0.5f).coerceAtLeast(6f), sepPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = spec.ring
            strokeWidth = ringWidthPx.coerceAtLeast(2f)
        }
        canvas.drawCircle(cx, cy, ringR, ringPaint)

        synchronized(framedAvatarCache) {
            framedAvatarCache.put(cacheKey, out)
        }
        return out
    }

    /**
     * Binds Direction A's Male (Blue) / Female (Pink) medallion and circular portrait framing onto
     * standard UI avatar views across Directory, Pickers, Trace cards, Detail headers, and Report.
     */
    fun bindAvatarMedallion(
        context: Context,
        textView: TextView?,
        photoView: ImageView? = null,
        person: Person?,
        initialsFallback: String = "?",
        sizeDp: Int = 44,
        strokeDp: Float = 2.2f,
        hideDeceasedStyling: Boolean = false
    ) {
        if (textView == null) return
        val density = context.resources.displayMetrics.density
        val isDark = ThemePreferences.isDarkTheme(context)
        val effectiveLiving = if (hideDeceasedStyling) true else (person?.isLiving ?: true)
        val spec = resolveColors(person?.gender, effectiveLiving, isDark)
        val initials = person?.let {
            it.avatarMonogram.ifBlank {
                listOfNotNull(
                    it.firstName.trim().firstOrNull()?.uppercaseChar(),
                    it.lastName.trim().firstOrNull()?.uppercaseChar()
                ).joinToString("")
            }
        }?.ifBlank { initialsFallback } ?: initialsFallback

        val sizePx = (sizeDp * density).toInt().coerceAtLeast(64)
        val ringW = (strokeDp * density).coerceAtLeast(2.5f)
        val framed = if (person != null && person.photoBase64.isNotBlank()) {
            getFramedPortraitBitmap(person.photoBase64, person.gender, effectiveLiving, isDark, sizePx, ringW)
        } else null

        if (framed != null) {
            if (photoView != null) {
                photoView.setImageBitmap(framed)
                photoView.colorFilter = null
                photoView.visibility = View.VISIBLE
                textView.visibility = View.INVISIBLE
            } else {
                textView.text = ""
                textView.background = BitmapDrawable(context.resources, framed)
                textView.visibility = View.VISIBLE
            }
            return
        }

        if (photoView != null) {
            photoView.setImageDrawable(null)
            photoView.colorFilter = null
            photoView.visibility = View.GONE
        }
        textView.text = initials
        textView.setTextColor(spec.ink)
        textView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(spec.fill)
            setStroke(ringW.toInt().coerceAtLeast(2), spec.ring)
        }
        textView.visibility = View.VISIBLE
    }
}
