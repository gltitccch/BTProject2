package com.example.btproject2.ui.activities

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.utils.AdaptiveLayoutHelper
import com.example.btproject2.utils.ClanVaultPinManager
import com.example.btproject2.utils.KinTraceAlert

/**
 * Editorial Style C Recovery Vault listing soft-deleted family trees owned by the signed-in user,
 * with a clean 1-tap Restore action and zero instant permanent-wipe bypass.
 */
class DeletedTreesRecoveryActivity : AppCompatActivity() {

    private val authHelper = AuthHelper()
    private val firestoreHelper = FirestoreHelper()

    private lateinit var containerRecoveryItems: LinearLayout
    private lateinit var layoutRecoveryEmpty: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_deleted_trees_recovery)

        AdaptiveLayoutHelper.applyMaxContentWidth(findViewById(R.id.layoutRecoveryRoot))
        AdaptiveLayoutHelper.applySerifHeading(findViewById(R.id.tvRecoveryHeading))

        containerRecoveryItems = findViewById(R.id.containerRecoveryItems)
        layoutRecoveryEmpty = findViewById(R.id.layoutRecoveryEmpty)

        findViewById<View>(R.id.btnBackRecovery).setOnClickListener { finish() }
        findViewById<View?>(R.id.btnGuidedTourRecovery)?.setOnClickListener {
            com.example.btproject2.ui.dialogs.KinTraceQuickAssistBottomSheet.show(
                this,
                com.example.btproject2.education.EducationalContentRepository.QuickAssistContext.DELETED_TREES_RECOVERY
            )
        }
        loadRecoverableTrees()
    }

    override fun onResume() {
        super.onResume()
        loadRecoverableTrees()
    }

    private fun loadRecoverableTrees() {
        val uid = authHelper.getCurrentUserId().orEmpty()
        if (uid.isBlank()) {
            finish()
            return
        }
        firestoreHelper.getSoftDeletedTreesForOwner(uid,
            onSuccess = { trees ->
                if (isFinishing || isDestroyed) return@getSoftDeletedTreesForOwner
                renderRecoverableList(trees)
            },
            onFailure = { err ->
                if (!isFinishing && !isDestroyed) {
                    layoutRecoveryEmpty.visibility = View.VISIBLE
                    KinTraceAlert.show(this, err.message ?: "Could not load recovery vault.")
                }
            }
        )
    }

    private fun renderRecoverableList(trees: List<FamilyTree>) {
        containerRecoveryItems.removeAllViews()
        if (trees.isEmpty()) {
            layoutRecoveryEmpty.visibility = View.VISIBLE
            return
        }
        layoutRecoveryEmpty.visibility = View.GONE

        val uid = authHelper.getCurrentUserId().orEmpty()
        val actorName = authHelper.getCurrentUser()?.displayName?.takeIf { it.isNotBlank() } ?: "Owner"

        for (tree in trees) {
            val card = layoutInflater.inflate(R.layout.item_deleted_tree_recovery, containerRecoveryItems, false)
            val tvName = card.findViewById<TextView>(R.id.tvRecoveryClanName)
            val tvDaysLeft = card.findViewById<TextView>(R.id.tvRecoveryDaysLeft)
            val tvProfilesCount = card.findViewById<TextView>(R.id.tvRecoveryProfilesCount)
            val tvMovedBy = card.findViewById<TextView>(R.id.tvRecoveryMovedBy)
            val btnRestore = card.findViewById<Button>(R.id.btnRestoreDeletedClan)

            AdaptiveLayoutHelper.applySerifHeading(tvName)
            tvName.text = tree.name
            val days = ClanVaultPinManager.daysRemainingInRecovery(tree.purgeAfter)
            tvDaysLeft.text = if (days == 1) "1 day left" else "$days days left"
            tvProfilesCount.text = if (tree.memberCount == 1) "1 person" else "${tree.memberCount} people"
            tvMovedBy.text = tree.deletedByName.ifBlank { "Owner" }
            btnRestore.text = "Restore ${tree.name}"

            btnRestore.setOnClickListener {
                btnRestore.isEnabled = false
                btnRestore.text = "Restoring…"
                firestoreHelper.restoreSoftDeletedTree(
                    treeId = tree.id,
                    actorUserId = uid,
                    actorName = actorName,
                    isAdmin = false,
                    context = this,
                    onSuccess = { restored ->
                        if (isFinishing || isDestroyed) return@restoreSoftDeletedTree
                        KinTraceAlert.show(this, "${restored.name} restored completely!")
                        val intent = Intent(this, HomeActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        startActivity(intent)
                        finish()
                    },
                    onFailure = { err ->
                        if (!isFinishing && !isDestroyed) {
                            btnRestore.isEnabled = true
                            btnRestore.text = "Restore ${tree.name}"
                            KinTraceAlert.show(this, err.message ?: "Restore failed. Try again.")
                        }
                    }
                )
            }

            containerRecoveryItems.addView(card)
        }
    }
}
