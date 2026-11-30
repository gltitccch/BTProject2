package com.example.btproject2.sync

import android.content.Intent
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.FamilyTree
import com.example.btproject2.models.PrivacySettings
import com.example.btproject2.models.TreeMember
import com.example.btproject2.services.MilestoneNotificationManager
import com.example.btproject2.ui.activities.HomeActivity
import com.example.btproject2.utils.TreePreferences
import com.example.btproject2.utils.TreePrivacyPolicyEngine
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

/**
 * Per-screen real-time membership & privacy guard.
 * Immediately evicts a revoked user from any open screen and clears offline caches,
 * or notifies the host Activity whenever the user's effective role or tree privacy changes.
 */
class ActiveTreeAccessGuard {

    private val firestoreHelper = FirestoreHelper()
    private var treeReg: ListenerRegistration? = null
    private var privacyReg: ListenerRegistration? = null
    private var membersReg: ListenerRegistration? = null

    private var boundTreeId: String = ""
    private var boundUid: String = ""
    private var latestTree: FamilyTree? = null
    private var latestTreeLoaded: Boolean = false
    private var latestPrivacy: PrivacySettings? = null
    private var latestMember: TreeMember? = null
    private var latestMembersLoaded: Boolean = false
    private var hasEvicted: Boolean = false
    private var lastRole: TreePrivacyPolicyEngine.EffectiveTreeRole? = null
    private var lastPrivacy: PrivacySettings? = null

    fun attach(
        activity: AppCompatActivity,
        treeId: String,
        onEvicted: (() -> Unit)? = null,
        onRoleOrPrivacyUpdated: (() -> Unit)? = null
    ) {
        detach()
        val uid = try {
            FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        } catch (_: Throwable) {
            ""
        }
        if (treeId.isBlank() || uid.isBlank()) return

        boundTreeId = treeId
        boundUid = uid
        latestTree = null
        latestTreeLoaded = false
        latestPrivacy = null
        latestMember = null
        latestMembersLoaded = false
        hasEvicted = false
        lastRole = null
        lastPrivacy = null

        val evaluate = {
            if (!hasEvicted && !activity.isFinishing && !activity.isDestroyed && latestTreeLoaded) {
                val tree = latestTree
                val treeMissingOrDeleted = tree == null || tree.isSoftDeleted
                val ready = treeMissingOrDeleted || tree!!.isOwnedBy(uid) || latestMembersLoaded
                if (ready) {
                    val effective = TreePrivacyPolicyEngine.resolveEffectiveRole(
                        currentUserId = uid,
                        tree = tree,
                        member = latestMember,
                        privacy = latestPrivacy
                    )
                    if (treeMissingOrDeleted || !effective.hasActiveAccess) {
                        evictFromTree(activity, treeId, uid, onEvicted)
                    } else {
                        val roleChanged = lastRole != null && lastRole != effective
                        val privacyChanged = lastPrivacy != null && lastPrivacy != latestPrivacy
                        lastRole = effective
                        lastPrivacy = latestPrivacy
                        if (roleChanged || privacyChanged) {
                            activity.runOnUiThread {
                                if (!activity.isFinishing && !activity.isDestroyed) {
                                    onRoleOrPrivacyUpdated?.invoke()
                                }
                            }
                        }
                    }
                }
            }
        }

        try {
            treeReg = FirebaseFirestore.getInstance()
                .collection("trees")
                .document(treeId)
                .addSnapshotListener { snap, err ->
                    if (err != null) return@addSnapshotListener
                    latestTreeLoaded = true
                    latestTree = if (snap != null && snap.exists()) {
                        snap.toObject(FamilyTree::class.java)?.copy(id = snap.id)
                    } else {
                        null
                    }
                    evaluate()
                }
        } catch (_: Throwable) {
        }

        privacyReg = firestoreHelper.listenToPrivacySettings(
            treeId = treeId,
            onUpdate = { privacy ->
                latestPrivacy = privacy
                evaluate()
            }
        )

        membersReg = firestoreHelper.listenToTreeMembersLive(
            treeId = treeId,
            onUpdate = { members ->
                latestMembersLoaded = true
                latestMember = members.firstOrNull { it.userId == uid }
                evaluate()
            }
        )
    }

    fun detach() {
        try {
            treeReg?.remove()
        } catch (_: Throwable) {
        }
        try {
            privacyReg?.remove()
        } catch (_: Throwable) {
        }
        try {
            membersReg?.remove()
        } catch (_: Throwable) {
        }
        treeReg = null
        privacyReg = null
        membersReg = null
    }

    private fun evictFromTree(
        activity: AppCompatActivity,
        treeId: String,
        uid: String,
        onEvicted: (() -> Unit)?
    ) {
        hasEvicted = true
        detach()
        CentralTreeSynchronizer.getInstance().stopRealtimeListener()
        FirestoreHelper.clearCache()
        MilestoneNotificationManager.clearForTree(activity, treeId)
        TreePreferences.removeRememberedTree(activity, uid, treeId)

        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            com.example.btproject2.utils.KinTraceAlert.show(
                activity,
                "Your access to this family tree was revoked or removed.",
                com.example.btproject2.utils.KinTraceAlert.LENGTH_LONG
            )
            if (activity is HomeActivity) {
                onEvicted?.invoke()
            } else {
                val intent = Intent(activity, HomeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                activity.startActivity(intent)
                activity.finish()
            }
        }
    }
}
