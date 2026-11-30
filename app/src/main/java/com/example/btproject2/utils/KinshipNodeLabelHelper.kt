package com.example.btproject2.utils

/**
 * Pure-Kotlin helper powering Concept 1 compact floating relationship pills
 * above circular family tree nodes (Interactive Tree, Pedigree, and PNG/PDF Exports).
 */
object KinshipNodeLabelHelper {

    /**
     * Produces a concise, plain-English relationship title for a tree node pill
     * without duplicating deceased prefixes (since the top-left † badge marks late relatives).
     */
    fun formatShortNodeLabel(
        rawTitle: String,
        isFocal: Boolean,
        hideIdentity: Boolean
    ): String {
        if (isFocal) return "You"
        if (hideIdentity) return "Relative"

        val cleaned = rawTitle
            .trim()
            .replace(Regex("^(?i)late\\s*[·\\-:]\\s*"), "")
            .trim()

        if (cleaned.isEmpty()) return ""
        if (cleaned.equals("YOU", ignoreCase = true) || cleaned.equals("SELF", ignoreCase = true)) return "You"
        if (cleaned.equals("Family Member", ignoreCase = true) || cleaned.equals("Member", ignoreCase = true)) return "Relative"
        return toReadableTitleCase(cleaned)
    }

    private val ORDINAL_REGEX = Regex("^\\d+(st|nd|rd|th)$", RegexOption.IGNORE_CASE)
    private val MINOR_CONNECTORS = setOf("in", "of", "the", "by")

    private fun toReadableTitleCase(input: String): String {
        val words = input.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return words.mapIndexed { wordIdx, word ->
            val hyphenParts = word.split("-")
            hyphenParts.mapIndexed { partIdx, part ->
                val lower = part.lowercase(java.util.Locale.US)
                when {
                    lower.isEmpty() -> ""
                    ORDINAL_REGEX.matches(lower) -> lower
                    (wordIdx > 0 || partIdx > 0) && lower in MINOR_CONNECTORS -> lower
                    else -> lower.replaceFirstChar { it.uppercase(java.util.Locale.US) }
                }
            }.joinToString("-")
        }.joinToString(" ")
    }

    /**
     * Smoothly fades non-focal relationship pills out when zoomed far out on large trees
     * (below 0.62x -> fades down to 0 at 0.48x), while keeping the focal "You" pill and
     * high-resolution exports at full opacity.
     */
    fun computeZoomFadeAlpha(
        scaleFactor: Float,
        isFocal: Boolean,
        isExportPass: Boolean = false
    ): Int {
        if (isExportPass || isFocal) return 255
        if (scaleFactor >= 0.62f) return 255
        if (scaleFactor <= 0.48f) return 0
        val ratio = (scaleFactor - 0.48f) / (0.62f - 0.48f)
        return (ratio * 255f).toInt().coerceIn(0, 255)
    }
}
