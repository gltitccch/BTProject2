package com.example.btproject2.utils

import android.app.Activity
import android.view.View
import android.widget.Switch
import android.widget.TextView
import com.example.btproject2.R
import com.example.btproject2.engine.BirthOrderEngine
import com.example.btproject2.models.Person

/**
 * Shared UI binder for the optional Birth Order & Multiple-Birth (PSA Municipal Form No. 102
 * Items 5a, 5b, 5c) collapsible section inside [AddMemberActivity] and [EditMemberActivity].
 */
class BirthOrderFormBinder(activity: Activity) {

    var selectedBirthOrder: Int? = null
        private set
    var selectedBirthType: String = "Single"
        private set
    var selectedMultipleBirthOrder: Int? = null
        private set
    var isIdenticalTwin: Boolean = false
        private set

    private var isExpanded: Boolean = false

    private val btnToggle: View? = activity.findViewById(R.id.btnToggleBirthOrderSection)
    private val layoutBody: View? = activity.findViewById(R.id.layoutBirthOrderBody)
    private val tvSummary: TextView? = activity.findViewById(R.id.tvBirthOrderSummary)
    private val tvChevron: TextView? = activity.findViewById(R.id.tvBirthOrderChevron)
    private val layoutMultipleDetails: View? = activity.findViewById(R.id.layoutMultipleBirthDetails)
    private val switchIdentical: Switch? = activity.findViewById(R.id.switchIdenticalTwin)

    private val orderChips: List<Pair<TextView?, Int?>> = listOf(
        activity.findViewById<TextView?>(R.id.chipBirthOrderAuto) to null,
        activity.findViewById<TextView?>(R.id.chipBirthOrder1) to 1,
        activity.findViewById<TextView?>(R.id.chipBirthOrder2) to 2,
        activity.findViewById<TextView?>(R.id.chipBirthOrder3) to 3,
        activity.findViewById<TextView?>(R.id.chipBirthOrder4) to 4,
        activity.findViewById<TextView?>(R.id.chipBirthOrder5) to 5,
        activity.findViewById<TextView?>(R.id.chipBirthOrder6) to 6,
        activity.findViewById<TextView?>(R.id.chipBirthOrder7) to 7,
        activity.findViewById<TextView?>(R.id.chipBirthOrder8) to 8
    )

    private val typeChips: List<Pair<TextView?, String>> = listOf(
        activity.findViewById<TextView?>(R.id.chipBirthTypeSingle) to "Single",
        activity.findViewById<TextView?>(R.id.chipBirthTypeTwin) to "Twin",
        activity.findViewById<TextView?>(R.id.chipBirthTypeTriplet) to "Triplet"
    )

    private val multiOrderChips: List<Pair<TextView?, Int>> = listOf(
        activity.findViewById<TextView?>(R.id.chipMultiOrder1) to 1,
        activity.findViewById<TextView?>(R.id.chipMultiOrder2) to 2,
        activity.findViewById<TextView?>(R.id.chipMultiOrder3) to 3
    )

    init {
        btnToggle?.setOnClickListener {
            setExpanded(!isExpanded)
        }
        orderChips.forEach { (view, value) ->
            view?.setOnClickListener {
                selectedBirthOrder = value
                refreshUi()
            }
        }
        typeChips.forEach { (view, type) ->
            view?.setOnClickListener {
                selectedBirthType = type
                if (type.equals("Single", ignoreCase = true)) {
                    selectedMultipleBirthOrder = null
                    isIdenticalTwin = false
                    switchIdentical?.isChecked = false
                } else if (selectedMultipleBirthOrder == null) {
                    selectedMultipleBirthOrder = 1
                }
                refreshUi()
            }
        }
        multiOrderChips.forEach { (view, seq) ->
            view?.setOnClickListener {
                selectedMultipleBirthOrder = seq
                refreshUi()
            }
        }
        switchIdentical?.setOnCheckedChangeListener { _, checked ->
            isIdenticalTwin = checked && !selectedBirthType.equals("Single", ignoreCase = true)
            refreshSummaryText()
        }
        refreshUi()
    }

    fun populateFromPerson(person: Person) {
        selectedBirthOrder = person.birthOrder?.takeIf { it > 0 }
        selectedBirthType = person.birthType.trim().ifEmpty { "Single" }
        selectedMultipleBirthOrder = if (person.isMultipleBirth()) {
            person.multipleBirthOrder?.takeIf { it > 0 } ?: 1
        } else {
            null
        }
        isIdenticalTwin = person.isMultipleBirth() && person.isIdenticalTwin
        switchIdentical?.isChecked = isIdenticalTwin
        if (selectedBirthOrder != null || person.isMultipleBirth()) {
            setExpanded(true)
        }
        refreshUi()
    }

    fun applyTo(person: Person): Person {
        val cleanType = selectedBirthType.trim().ifEmpty { "Single" }
        val isMulti = !cleanType.equals("Single", ignoreCase = true)
        return person.copy(
            birthOrder = selectedBirthOrder?.takeIf { it > 0 },
            birthType = cleanType,
            multipleBirthOrder = if (isMulti) selectedMultipleBirthOrder?.takeIf { it > 0 } ?: 1 else null,
            isIdenticalTwin = isMulti && isIdenticalTwin
        )
    }

    private fun setExpanded(expanded: Boolean) {
        isExpanded = expanded
        layoutBody?.visibility = if (expanded) View.VISIBLE else View.GONE
        tvChevron?.text = if (expanded) "Hide ▴" else "Edit ▾"
    }

    private fun refreshUi() {
        orderChips.forEach { (view, value) ->
            MemberFormUiHelper.styleSelectableChip(view, selectedBirthOrder == value)
        }
        typeChips.forEach { (view, type) ->
            MemberFormUiHelper.styleSelectableChip(view, selectedBirthType.equals(type, ignoreCase = true))
        }
        val isMulti = !selectedBirthType.equals("Single", ignoreCase = true)
        layoutMultipleDetails?.visibility = if (isMulti) View.VISIBLE else View.GONE
        val showThirdChip = selectedBirthType.equals("Triplet", ignoreCase = true)
        multiOrderChips.forEach { (view, seq) ->
            val showChip = showThirdChip || seq <= 2
            view?.visibility = if (showChip) View.VISIBLE else View.GONE
            if (seq == 2 && view != null) {
                val lp = view.layoutParams as? android.view.ViewGroup.MarginLayoutParams
                if (lp != null) {
                    val endPx = if (showThirdChip) (6f * view.resources.displayMetrics.density).toInt() else 0
                    if (lp.marginEnd != endPx) {
                        lp.marginEnd = endPx
                        view.layoutParams = lp
                    }
                }
            }
            MemberFormUiHelper.styleSelectableChip(view, isMulti && selectedMultipleBirthOrder == seq)
        }
        refreshSummaryText()
    }

    private fun refreshSummaryText() {
        val parts = mutableListOf<String>()
        val ord = selectedBirthOrder?.takeIf { it > 0 }
        if (ord != null) {
            parts.add("${BirthOrderEngine.formatOrdinal(ord)} Child")
        } else {
            parts.add("Auto-ordered by birth date")
        }
        val isMulti = !selectedBirthType.equals("Single", ignoreCase = true)
        if (isMulti) {
            val seq = selectedMultipleBirthOrder?.takeIf { it > 0 }
            val label = if (selectedBirthType.equals("Twin", ignoreCase = true) && isIdenticalTwin) {
                "Identical Twin"
            } else {
                selectedBirthType
            }
            parts.add(if (seq != null) "$label (${BirthOrderEngine.formatOrdinal(seq)} born)" else label)
        } else {
            parts.add("Single birth")
        }
        tvSummary?.text = parts.joinToString(" · ")
    }
}
