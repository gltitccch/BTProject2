package com.example.btproject2.utils

import android.app.DatePickerDialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.engine.FamilyLinkValidator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Shared UI helpers for Heritage Passport Add & Edit Member forms.
 * Keeps dual-theme chip styling (Zero-Green Light Mode), calendar + year-only date picking,
 * and plain-English Philippine law guidance consistent across screens.
 */
object MemberFormUiHelper {

    fun styleSelectableChip(view: TextView?, isActive: Boolean) {
        view ?: return
        val ctx = view.context
        view.setBackgroundResource(
            if (isActive) R.drawable.bg_passport_chip_active else R.drawable.bg_passport_chip_idle
        )
        view.setTextColor(
            ContextCompat.getColor(
                ctx,
                if (isActive) R.color.beacon_chip_text else R.color.text_secondary
            )
        )
        view.setTypeface(null, if (isActive) Typeface.BOLD else Typeface.NORMAL)
    }

    fun formatDisplayDate(rawDate: String?): String {
        if (rawDate.isNullOrBlank()) return ""
        val trimmed = rawDate.trim()
        if (FamilyLinkValidator.isYearOnlyDate(trimmed)) {
            return FamilyLinkValidator.extractYear(trimmed)?.toString() ?: trimmed
        }
        val cal = FamilyLinkValidator.parseDateToCalendar(trimmed) ?: return trimmed
        return SimpleDateFormat("MMM d, yyyy", Locale.US).format(cal.time)
    }

    /**
     * Opens a standard Calendar DatePicker with an "Enter Year Only" neutral button so historical
     * or partial ancestors (e.g. "1789", "1945") can be entered without knowing month/day.
     */
    fun showDateOrYearPickerDialog(
        context: Context,
        title: String,
        initialDateRaw: String,
        maxToday: Boolean = true,
        onSelected: (normalizedRaw: String, displayText: String) -> Unit
    ) {
        val initCal = FamilyLinkValidator.parseDateToCalendar(initialDateRaw) ?: Calendar.getInstance()
        val dialog = DatePickerDialog(
            context,
            { _, y, m, d ->
                val c = Calendar.getInstance().apply { set(y, m, d) }
                val raw = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.time)
                val disp = SimpleDateFormat("MMM d, yyyy", Locale.US).format(c.time)
                onSelected(raw, disp)
            },
            initCal.get(Calendar.YEAR),
            initCal.get(Calendar.MONTH),
            initCal.get(Calendar.DAY_OF_MONTH)
        )
        dialog.setTitle(title)
        if (maxToday) {
            dialog.datePicker.maxDate = System.currentTimeMillis()
        }
        dialog.setButton(DialogInterface.BUTTON_NEUTRAL, "Enter Year Only") { _, _ ->
            showYearOnlyPrompt(context, title, initialDateRaw, maxToday, onSelected)
        }
        dialog.show()
    }

    private fun showYearOnlyPrompt(
        context: Context,
        title: String,
        initialDateRaw: String,
        maxToday: Boolean,
        onSelected: (normalizedRaw: String, displayText: String) -> Unit
    ) {
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(4))
            hint = "Enter 4-digit year (1500–${if (maxToday) Calendar.getInstance().get(Calendar.YEAR) else 2100})"
            setText(FamilyLinkValidator.extractYear(initialDateRaw)?.toString().orEmpty())
            setPadding(40, 28, 40, 28)
        }
        KinTraceModalDialog.Builder(context)
            .setTitle("$title (Year Only)")
            .setMessage("Useful for older ancestors when the exact month and day are not yet known.")
            .setView(input)
            .setPositiveButton("Use Year") { _, _ ->
                val yr = input.text?.toString()?.trim()?.toIntOrNull()
                val maxYear = if (maxToday) Calendar.getInstance().get(Calendar.YEAR) else 2100
                if (yr == null || yr < 1500 || yr > maxYear) {
                    KinTraceAlert.warning(context, "Invalid Year", "Please enter a valid year between 1500 and $maxYear.")
                } else {
                    val str = yr.toString()
                    onSelected(str, str)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun buildPhilippineLawBasisSummary(): String =
        "• Minimum Marriage Age (RA 11596): Both partners must be at least 18 years old on the actual wedding date.\n" +
            "• Valid Prior Bond (Arts. 35(4), 40, 41 & 63(1)): Legal Separation separates spouses without dissolving the marriage, so remarriage requires prior annulment, divorce (when legally valid), or passing of a spouse.\n" +
            "• Family Naming Convention: Children typically carry their mother's birth surname as middle name and father's surname as last name, or choose Single-Parent / Custom styles freely.\n" +
            "• Forbidden Unions & Dual Legal Adoption (Arts. 37–38 & RA 11642): Parent-child, full/half/adoptive sibling, step-parent/step-child, in-law, and close cousin marriages up to the 4th civil degree are blocked. A member can keep up to 2 birth parents and 2 legal adoptive parents (4 parents total), while confirmed biological exceptions stay clearly marked as Verified Biological Births without creating marriage rights."
}
