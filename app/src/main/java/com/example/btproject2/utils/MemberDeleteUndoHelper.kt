package com.example.btproject2.utils

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.ArchivedMemberRecord
import com.example.btproject2.models.Person
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Self-service Undo & Recently Deleted Member Restoration helper.
 * Lets Tree Owners and authorized Editors immediately undo accidental member deletes
 * or restore recently deleted members themselves without flooding Super Admin.
 */
object MemberDeleteUndoHelper {

    const val EXTRA_DELETED_PERSON_ID = "EXTRA_DELETED_PERSON_ID"
    const val EXTRA_DELETED_PERSON_NAME = "EXTRA_DELETED_PERSON_NAME"

    private const val UNDO_TAG = "kintrace_member_delete_undo_bar"
    private const val UNDO_DURATION_SECONDS = 10

    @Volatile private var pendingUndoPersonId: String? = null
    @Volatile private var pendingUndoPersonName: String? = null
    @Volatile private var pendingUndoRecordedAtMs: Long = 0L

    /** Records a just-deleted member so whichever screen resumes next (Interactive Tree, Records, or Home) pops the 10s Undo bar. */
    fun recordPendingUndo(personId: String, personName: String) {
        if (personId.isBlank()) return
        pendingUndoPersonId = personId.trim()
        pendingUndoPersonName = personName.trim().ifBlank { "Member" }
        pendingUndoRecordedAtMs = System.currentTimeMillis()
    }

    /** Consumes and displays any fresh pending Undo bar on the resuming screen (within 15s of deletion). */
    fun consumePendingUndoIfAny(
        activity: Activity,
        firestoreHelper: FirestoreHelper,
        onRestored: (Person) -> Unit = {}
    ) {
        val pid = pendingUndoPersonId ?: return
        val pname = pendingUndoPersonName ?: "Member"
        val ageMs = System.currentTimeMillis() - pendingUndoRecordedAtMs
        pendingUndoPersonId = null
        pendingUndoPersonName = null
        if (ageMs in 0L..15_000L) {
            showUndoDeleteBar(activity, pid, pname, firestoreHelper, onRestored)
        }
    }

    fun showUndoDeleteBar(
        activity: Activity,
        personId: String,
        personName: String,
        firestoreHelper: FirestoreHelper,
        onRestored: (Person) -> Unit = {}
    ) {
        if (activity.isFinishing || activity.isDestroyed || personId.isBlank()) return
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            showUndoDeleteBarOnUi(activity, personId, personName, firestoreHelper, onRestored)
        }
    }

    private fun showUndoDeleteBarOnUi(
        activity: Activity,
        personId: String,
        personName: String,
        firestoreHelper: FirestoreHelper,
        onRestored: (Person) -> Unit = {}
    ) {
        val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content) ?: return

        // Remove any existing undo bar first
        contentRoot.findViewWithTag<View>(UNDO_TAG)?.let { contentRoot.removeView(it) }

        val dp = activity.resources.displayMetrics.density
        val displayName = personName.trim().ifBlank { "Member" }

        val bgDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14f * dp
            setColor(Color.parseColor("#231F1A"))
            setStroke((1.5f * dp).toInt(), Color.parseColor("#D98A4E"))
        }

        val bar = LinearLayout(activity).apply {
            tag = UNDO_TAG
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bgDrawable
            elevation = 24f * dp
            setPadding((14 * dp).toInt(), (11 * dp).toInt(), (12 * dp).toInt(), (11 * dp).toInt())
        }

        val textCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (10 * dp).toInt()
            }
        }

        val tvTitle = TextView(activity).apply {
            text = "⚠️ Deleted $displayName"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
        }

        val tvSub = TextView(activity).apply {
            text = "Accidental delete? Tap Undo (${UNDO_DURATION_SECONDS}s)"
            setTextColor(Color.parseColor("#D4C9B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
        }
        textCol.addView(tvTitle)
        textCol.addView(tvSub)

        val undoBtnBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * dp
            setColor(Color.parseColor("#D98A4E"))
        }
        val btnUndo = TextView(activity).apply {
            text = "↩ Undo"
            setTextColor(Color.parseColor("#12100E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            background = undoBtnBg
            setPadding((14 * dp).toInt(), (7 * dp).toInt(), (14 * dp).toInt(), (7 * dp).toInt())
            isClickable = true
            isFocusable = true
        }

        bar.addView(textCol)
        bar.addView(btnUndo)

        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply {
            leftMargin = (14 * dp).toInt()
            rightMargin = (14 * dp).toInt()
            bottomMargin = (84 * dp).toInt()
        }
        contentRoot.addView(bar, lp)
        bar.bringToFront()

        val handler = Handler(Looper.getMainLooper())
        var secondsLeft = UNDO_DURATION_SECONDS
        var isRestoring = false
        var dismissed = false

        val dismissBar = {
            if (!dismissed) {
                dismissed = true
                handler.removeCallbacksAndMessages(null)
                if (bar.parent === contentRoot) {
                    contentRoot.removeView(bar)
                }
            }
        }

        val tick = object : Runnable {
            override fun run() {
                if (dismissed || activity.isFinishing || activity.isDestroyed) {
                    dismissBar()
                    return
                }
                secondsLeft--
                if (secondsLeft <= 0) {
                    dismissBar()
                } else {
                    if (!isRestoring) {
                        tvSub.text = "Accidental delete? Tap Undo (${secondsLeft}s)"
                    }
                    handler.postDelayed(this, 1000L)
                }
            }
        }
        handler.postDelayed(tick, 1000L)

        btnUndo.setOnClickListener {
            if (isRestoring) return@setOnClickListener
            isRestoring = true
            handler.removeCallbacksAndMessages(null)
            btnUndo.text = "Restoring..."
            btnUndo.isEnabled = false
            tvSub.text = "Reconnecting family links..."

            firestoreHelper.restoreArchivedMember(
                recordId = personId,
                onSuccess = { restored ->
                    activity.runOnUiThread {
                        dismissBar()
                        KinTraceAlert.show(
                            activity,
                            "$displayName and their family links have been restored."
                        )
                        onRestored(restored)
                    }
                },
                onFailure = { ex ->
                    activity.runOnUiThread {
                        dismissBar()
                        KinTraceAlert.warning(
                            activity,
                            "Restore Failed",
                            ex.message ?: "Could not restore $displayName right now."
                        )
                    }
                }
            )
        }
    }

    fun showRecentlyDeletedMembersSheet(
        activity: Activity,
        treeId: String,
        firestoreHelper: FirestoreHelper,
        onRestored: (Person) -> Unit = {}
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val dp = activity.resources.displayMetrics.density
        val textPrimary = ContextCompat.getColor(activity, R.color.text_primary)
        val textSecondary = ContextCompat.getColor(activity, R.color.text_secondary)
        val accentColor = ContextCompat.getColor(activity, R.color.pillar_accent)

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
        }

        val tvStatus = TextView(activity).apply {
            text = "Loading recently deleted members..."
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, (8 * dp).toInt(), 0, (12 * dp).toInt())
        }
        container.addView(tvStatus)

        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (340 * dp).toInt()
            )
            addView(container)
        }

        val dialog = KinTraceModalDialog.Builder(activity)
            .setTitle("↩ Recently Deleted Members")
            .setMessage("Restore accidentally deleted members and reconnect their family links directly—no Admin request needed.")
            .setView(scroll)
            .setNegativeButton("Close", null)
            .create()
        dialog.show()

        val dateFmt = SimpleDateFormat("MMM d, yyyy · h:mm a", Locale.getDefault())

        fun renderList(records: List<ArchivedMemberRecord>) {
            container.removeAllViews()
            if (records.isEmpty()) {
                val emptyTv = TextView(activity).apply {
                    text = "No recently deleted members in this family tree."
                    setTextColor(textSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    gravity = Gravity.CENTER
                    setPadding((8 * dp).toInt(), (24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt())
                }
                container.addView(emptyTv)
                return
            }

            for (record in records) {
                val fullName = "${record.person.firstName} ${record.person.lastName}".trim()
                    .ifBlank { record.person.standardDisplayName.ifBlank { "Deleted Member" } }
                val deletedWhen = if (record.deletedAt > 0L) dateFmt.format(Date(record.deletedAt)) else "Recently"

                val cardBg = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 12f * dp
                    setColor(ContextCompat.getColor(activity, R.color.forest_card))
                    setStroke((1 * dp).toInt(), Color.parseColor("#44D98A4E"))
                }

                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = cardBg
                    setPadding((12 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt(), (10 * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = (8 * dp).toInt()
                    }
                }

                val infoCol = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = (8 * dp).toInt()
                    }
                }
                infoCol.addView(TextView(activity).apply {
                    text = fullName
                    setTextColor(textPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    setTypeface(null, Typeface.BOLD)
                })
                infoCol.addView(TextView(activity).apply {
                    text = "Deleted $deletedWhen"
                    setTextColor(textSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                })

                val restoreBg = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 8f * dp
                    setColor(accentColor)
                }
                val btnRestore = TextView(activity).apply {
                    text = "↩ Restore"
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    setTypeface(null, Typeface.BOLD)
                    background = restoreBg
                    setPadding((12 * dp).toInt(), (7 * dp).toInt(), (12 * dp).toInt(), (7 * dp).toInt())
                    isClickable = true
                    isFocusable = true
                }

                btnRestore.setOnClickListener {
                    btnRestore.isEnabled = false
                    btnRestore.text = "Restoring..."
                    firestoreHelper.restoreArchivedMember(
                        recordId = record.id,
                        onSuccess = { restored ->
                            activity.runOnUiThread {
                                dialog.dismiss()
                                KinTraceAlert.show(
                                    activity,
                                    "$fullName has been restored with their family links intact."
                                )
                                onRestored(restored)
                            }
                        },
                        onFailure = { ex ->
                            activity.runOnUiThread {
                                btnRestore.isEnabled = true
                                btnRestore.text = "↩ Restore"
                                KinTraceAlert.warning(
                                    activity,
                                    "Restore Failed",
                                    ex.message ?: "Could not restore $fullName."
                                )
                            }
                        }
                    )
                }

                row.addView(infoCol)
                row.addView(btnRestore)
                container.addView(row)
            }
        }

        firestoreHelper.getArchivedDeletedMembersForTree(
            treeId = treeId,
            onSuccess = { list ->
                activity.runOnUiThread {
                    if (!activity.isFinishing && !activity.isDestroyed) renderList(list)
                }
            },
            onFailure = { ex ->
                activity.runOnUiThread {
                    tvStatus.text = "Could not load recently deleted members: ${ex.message}"
                }
            }
        )
    }
}
