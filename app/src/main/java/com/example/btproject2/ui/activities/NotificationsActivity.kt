package com.example.btproject2.ui.activities

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.models.NotificationRecord
import com.example.btproject2.ui.adapters.NotificationAdapter
import com.example.btproject2.utils.NotificationHelper

class NotificationsActivity : AppCompatActivity() {

    private val firestoreHelper = FirestoreHelper()
    private val authHelper = AuthHelper()
    private var treeId = ""
    private var allNotifications = listOf<NotificationRecord>()
    private var selectedCategory = NotificationHelper.CATEGORY_ALL
    private var announcementListener: com.google.firebase.firestore.ListenerRegistration? = null
    private var userNotificationsListener: com.google.firebase.firestore.ListenerRegistration? = null

    override fun onDestroy() {
        super.onDestroy()
        announcementListener?.remove()
        announcementListener = null
        userNotificationsListener?.remove()
        userNotificationsListener = null
    }

    private lateinit var adapter: NotificationAdapter
    private lateinit var rvNotifications: RecyclerView
    private lateinit var layoutEmpty: View
    private lateinit var tvSubtitle: TextView

    private lateinit var chipAll: TextView
    private lateinit var chipAccess: TextView
    private lateinit var chipRecords: TextView
    private lateinit var chipValidation: TextView
    private lateinit var chipSecurity: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_notifications)

        treeId = intent.getStringExtra("TREE_ID")
            ?: intent.getStringExtra("treeId")
            ?: com.example.btproject2.utils.TreePreferences.getActiveTreeId(this)

        val btnBack = findViewById<TextView>(R.id.btnBack)
        val btnMarkAllRead = findViewById<TextView>(R.id.btnMarkAllRead)
        tvSubtitle = findViewById(R.id.tvNotifSubtitle)
        rvNotifications = findViewById(R.id.rvNotifications)
        layoutEmpty = findViewById(R.id.layoutEmptyNotifications)

        chipAll = findViewById(R.id.chipAll)
        chipAccess = findViewById(R.id.chipAccess)
        chipRecords = findViewById(R.id.chipRecords)
        chipValidation = findViewById(R.id.chipValidation)
        chipSecurity = findViewById(R.id.chipSecurity)

        btnBack.setOnClickListener { finish() }

        adapter = NotificationAdapter(
            items = emptyList(),
            onMergePrimaryAction = { item -> handleMergeNotificationPrimaryAction(item) },
            onMergeSecondaryAction = { item -> handleMergeNotificationTryAnotherCode(item) },
            onItemClick = { item -> showNotificationDetail(item) }
        )
        rvNotifications.layoutManager = LinearLayoutManager(this)
        rvNotifications.adapter = adapter

        btnMarkAllRead.setOnClickListener {
            markAllAsRead()
        }

        setupFilterChips()
        loadNotifications()
    }

    private fun setupFilterChips() {
        val chips = listOf(
            Triple(chipAll, NotificationHelper.CATEGORY_ALL, "All"),
            Triple(chipAccess, NotificationHelper.CATEGORY_ACCESS, "Access"),
            Triple(chipRecords, NotificationHelper.CATEGORY_RECORDS, "Records"),
            Triple(chipValidation, NotificationHelper.CATEGORY_VALIDATION, "Validation"),
            Triple(chipSecurity, NotificationHelper.CATEGORY_SECURITY, "Security")
        )

        chips.forEach { (view, category, _) ->
            view.setOnClickListener {
                selectedCategory = category
                updateChipStyles()
                applyFilter()
            }
        }
    }

    private fun updateChipStyles() {
        val chips = listOf(
            Pair(chipAll, NotificationHelper.CATEGORY_ALL),
            Pair(chipAccess, NotificationHelper.CATEGORY_ACCESS),
            Pair(chipRecords, NotificationHelper.CATEGORY_RECORDS),
            Pair(chipValidation, NotificationHelper.CATEGORY_VALIDATION),
            Pair(chipSecurity, NotificationHelper.CATEGORY_SECURITY)
        )

        chips.forEach { (view, cat) ->
            if (cat.equals(selectedCategory, ignoreCase = true)) {
                view.setBackgroundResource(R.drawable.badge_pill_gold)
                view.setTextColor(ContextCompat.getColor(this, R.color.btn_gold_text))
            } else {
                view.setBackgroundResource(R.drawable.badge_pill_dark)
                view.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            }
        }
    }

    private fun loadNotifications() {
        val currentUserId = authHelper.getCurrentUserId().orEmpty()
        firestoreHelper.getNotifications(treeId, currentUserId,
            onSuccess = { list ->
                val baseList = list.ifEmpty {
                    val initialNotif = NotificationRecord(
                        treeId = treeId,
                        userId = currentUserId,
                        title = "Welcome to KinTrace Notifications",
                        message = "System alerts, tree updates, and access requests will appear here in real-time.",
                        type = NotificationHelper.CATEGORY_SECURITY,
                        isRead = false
                    )
                    listOf(initialNotif)
                }

                announcementListener?.remove()
                announcementListener = firestoreHelper.listenToActiveSystemAnnouncement { announcement ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        var combinedList = baseList.filter { !it.id.startsWith("SYS_ANN_") }
                        if (announcement != null && announcement.isActive && !announcement.isExpired) {
                            val isRead = com.example.btproject2.utils.AnnouncementPreferences.isAdvisoryReadInNotifications(
                                this@NotificationsActivity,
                                announcement.id,
                                announcement.createdAt
                            )
                            val windowText = if (announcement.timeWindow.isNotBlank()) "\n\n⏱️ Schedule: ${announcement.timeWindow}" else ""
                            val advisoryNotif = NotificationRecord(
                                id = "SYS_ANN_${announcement.id}_${announcement.createdAt}",
                                treeId = treeId,
                                userId = currentUserId,
                                title = "⚠️ [SYSTEM ADVISORY] ${announcement.title}",
                                message = "${announcement.message}$windowText",
                                type = "ADVISORY",
                                isRead = isRead,
                                targetId = announcement.id,
                                timestamp = announcement.createdAt
                            )
                            combinedList = listOf(advisoryNotif) + combinedList
                        }
                        allNotifications = combinedList
                        applyFilter()
                        checkInactivityReminders(currentUserId)
                    }
                }
                userNotificationsListener?.remove()
                userNotificationsListener = firestoreHelper.listenToUserNotifications(currentUserId) { liveUserNotifs ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        val advisoryItems = allNotifications.filter { it.id.startsWith("SYS_ANN_") }
                        val merged = (advisoryItems + liveUserNotifs + allNotifications.filter { !it.id.startsWith("SYS_ANN_") })
                            .distinctBy { it.id }
                            .sortedByDescending { it.timestamp }
                        allNotifications = merged
                        applyFilter()
                    }
                }
            },
            onFailure = {
                layoutEmpty.visibility = View.VISIBLE
                rvNotifications.visibility = View.GONE
            }
        )
    }

    /**
     * Module 8.e — Inactivity Reminder Notifications:
     * Notifies tree owner when an editor/viewer has no recent activity and prompts review/contribution.
     */
    private fun checkInactivityReminders(currentUserId: String) {
        firestoreHelper.getTree(treeId,
            onSuccess = { tree ->
                val isOwner = tree == null || tree.isOwnedBy(currentUserId)
                if (isOwner) {
                    firestoreHelper.getTreeMembers(treeId,
                        onSuccess = { members ->
                            firestoreHelper.getRecentActivities(treeId, limit = 50,
                                onSuccess = { activities ->
                                    val reminders = NotificationHelper.evaluateMemberInactivity(
                                        treeId = treeId,
                                        ownerId = currentUserId,
                                        members = members,
                                        activities = activities,
                                        thresholdDays = 14
                                    )

                                    for (reminder in reminders) {
                                        val exists = allNotifications.any {
                                            it.title == reminder.title && it.targetId == reminder.targetId
                                        }
                                        if (!exists) {
                                            firestoreHelper.addNotification(reminder, onSuccess = { newId ->
                                                allNotifications = listOf(reminder.copy(id = newId)) + allNotifications
                                                applyFilter()
                                            })
                                        }
                                    }
                                },
                                onFailure = {}
                            )
                        },
                        onFailure = {}
                    )
                }
            },
            onFailure = {}
        )
    }

    private fun applyFilter() {
        val filtered = NotificationHelper.filterNotifications(allNotifications, selectedCategory)
        adapter.updateList(filtered)

        val unreadCount = NotificationHelper.getUnreadCount(allNotifications)
        tvSubtitle.text = if (unreadCount > 0) "$unreadCount unread notification${if (unreadCount > 1) "s" else ""}"
                          else "All caught up"

        if (filtered.isEmpty()) {
            layoutEmpty.visibility = View.VISIBLE
            rvNotifications.visibility = View.GONE
        } else {
            layoutEmpty.visibility = View.GONE
            rvNotifications.visibility = View.VISIBLE
        }
    }

    private fun showNotificationDetail(item: NotificationRecord) {
        if (!item.isRead) {
            if (item.id.startsWith("SYS_ANN_")) {
                com.example.btproject2.utils.AnnouncementPreferences.setAdvisoryReadInNotifications(
                    this,
                    item.targetId,
                    item.timestamp
                )
            } else {
                firestoreHelper.markNotificationAsRead(item.id)
            }
            allNotifications = allNotifications.map {
                if (it.id == item.id) it.copy(isRead = true) else it
            }
            applyFilter()
        }

        // Automatic Redirect to Privacy & Access when clicking a Join Request or Role Upgrade notification
        val isJoinRequestNotif = item.type.equals("join_request", ignoreCase = true) ||
            item.title.contains("Join Request Pending Approval", ignoreCase = true) ||
            item.title.contains("New Join Request", ignoreCase = true)
        val isRoleUpgradeNotif = item.type.equals("role_upgrade_request", ignoreCase = true)

        if (isJoinRequestNotif || isRoleUpgradeNotif) {
            val targetTreeId = item.treeId.ifBlank { item.targetId }.ifBlank { treeId }
            val intent = android.content.Intent(this, PrivacyControlsActivity::class.java).apply {
                if (targetTreeId.isNotBlank()) putExtra("TREE_ID", targetTreeId)
                putExtra("OPEN_JOIN_REQUESTS", true)
                putExtra("OPEN_ROLE_TAB", isRoleUpgradeNotif)
            }
            startActivity(intent)
            return
        }

        if (item.type.equals(NotificationHelper.CATEGORY_MOMENTS, ignoreCase = true)) {
            val targetTreeId = item.treeId.ifBlank { treeId }
            val intent = android.content.Intent(this, FamilyMomentsActivity::class.java).apply {
                if (targetTreeId.isNotBlank()) putExtra("TREE_ID", targetTreeId)
                if (item.targetId.isNotBlank()) putExtra("FOCUS_MOMENT_ID", item.targetId)
            }
            startActivity(intent)
            return
        }

        if (item.type.equals("CLAN_MERGE_REQUEST", ignoreCase = true)) {
            val cleanTitle = NotificationHelper.sanitizeNotificationTitle(item.title)
            if (cleanTitle.contains("Approved", ignoreCase = true) ||
                cleanTitle.contains("Received", ignoreCase = true)
            ) {
                handleMergeNotificationPrimaryAction(item)
                return
            }
            if (cleanTitle.contains("Declined", ignoreCase = true)) {
                com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
                    .setTitle(cleanTitle)
                    .setMessage(item.message)
                    .setPositiveButton("Send Request Again") { d, _ ->
                        d.dismiss()
                        handleMergeNotificationPrimaryAction(item)
                    }
                    .setNegativeButton("Try Another Code") { d, _ ->
                        d.dismiss()
                        handleMergeNotificationTryAnotherCode(item)
                    }
                    .show()
                return
            }
        }

        val builder = com.example.btproject2.utils.KinTraceModalDialog.Builder(this)
            .setTitle(com.example.btproject2.utils.NotificationHelper.sanitizeNotificationTitle(item.title))
            .setMessage(item.message)

        if (item.type == "role_upgrade_request" && item.targetId.isNotBlank()) {
            builder.setPositiveButton("Approve as Editor ✓") { d, _ ->
                d.dismiss()
                val targetMemberId = "${item.treeId}_${item.targetId}"
                firestoreHelper.updateTreeMemberRole(
                    memberId = targetMemberId,
                    role = "Editor",
                    status = "Approved",
                    onSuccess = {
                        val decisionNotif = com.example.btproject2.utils.NotificationHelper.createAccessDecisionNotification(
                            treeId = item.treeId,
                            applicantUserId = item.targetId,
                            treeName = "your family tree",
                            approved = true,
                            assignedRole = "Editor"
                        )
                        firestoreHelper.addNotification(decisionNotif)
                        com.example.btproject2.sync.CentralTreeSynchronizer.getInstance().notifyTreeLayoutChanged(
                            treeId = item.treeId,
                            sourceScreen = "NotificationsActivity"
                        )
                        com.example.btproject2.utils.KinTraceAlert.show(this, "Member approved as Editor!")
                    },
                    onFailure = {
                        com.example.btproject2.utils.KinTraceAlert.show(this, "Approval failed: ${it.message}")
                    }
                )
            }
            builder.setNegativeButton("Close", null)
        } else if (item.type.equals(NotificationHelper.CATEGORY_SECURITY, ignoreCase = true) &&
            item.title.contains("30-Day Recovery", ignoreCase = true)
        ) {
            builder.setPositiveButton("Open Recovery Vault") { d, _ ->
                d.dismiss()
                startActivity(android.content.Intent(this, DeletedTreesRecoveryActivity::class.java).apply {
                    if (item.treeId.isNotBlank()) putExtra("TREE_ID", item.treeId)
                })
            }
            builder.setNegativeButton("Close", null)
        } else if (item.type.equals("CLAN_MERGE_COMPLETED", ignoreCase = true)) {
            builder.setPositiveButton("Got It") { d, _ -> d.dismiss() }
            builder.setNegativeButton("← Back", null)
        } else {
            builder.setPositiveButton("Got It") { d, _ -> d.dismiss() }
        }

        builder.show()
    }

    private fun markAllAsRead() {
        val unreadList = allNotifications.filter { !it.isRead }
        if (unreadList.isEmpty()) return

        unreadList.forEach {
            if (it.id.startsWith("SYS_ANN_")) {
                com.example.btproject2.utils.AnnouncementPreferences.setAdvisoryReadInNotifications(
                    this,
                    it.targetId,
                    it.timestamp
                )
            } else {
                firestoreHelper.markNotificationAsRead(it.id)
            }
        }
        allNotifications = allNotifications.map { it.copy(isRead = true) }
        applyFilter()
    }

    private fun markSingleNotificationRead(item: NotificationRecord) {
        if (item.isRead) return
        if (!item.id.startsWith("SYS_ANN_")) {
            firestoreHelper.markNotificationAsRead(item.id)
        }
        allNotifications = allNotifications.map {
            if (it.id == item.id) it.copy(isRead = true) else it
        }
        applyFilter()
    }

    private fun handleMergeNotificationPrimaryAction(item: NotificationRecord) {
        markSingleNotificationRead(item)
        val cleanTitle = NotificationHelper.sanitizeNotificationTitle(item.title)
        val targetTreeId = item.treeId.ifBlank { treeId }

        when {
            cleanTitle.contains("Approved", ignoreCase = true) -> {
                val jumpIntent = android.content.Intent(this, MergeBranchesActivity::class.java).apply {
                    if (targetTreeId.isNotBlank()) putExtra("TREE_ID", targetTreeId)
                    if (item.targetId.isNotBlank()) {
                        putExtra(MergeBranchesActivity.EXTRA_APPROVED_MERGE_REQUEST_ID, item.targetId)
                    } else {
                        putExtra(MergeBranchesActivity.EXTRA_OPEN_REQUESTS_TAB, 1)
                    }
                }
                startActivity(jumpIntent)
            }
            cleanTitle.contains("Declined", ignoreCase = true) -> {
                val requestId = item.targetId.trim()
                if (requestId.isBlank()) {
                    handleMergeNotificationTryAnotherCode(item)
                    return
                }
                firestoreHelper.getClanMergeRequestById(
                    requestId = requestId,
                    onSuccess = { prevReq ->
                        if (prevReq == null) {
                            runOnUiThread {
                                com.example.btproject2.utils.KinTraceAlert.show(
                                    this,
                                    "Previous request expired. Enter the relative's current Share Code."
                                )
                                handleMergeNotificationTryAnotherCode(item)
                            }
                            return@getClanMergeRequestById
                        }
                        firestoreHelper.resendDeclinedClanMergeRequest(
                            previousRequest = prevReq,
                            onSuccess = {
                                runOnUiThread {
                                    allNotifications = allNotifications.map { n ->
                                        if (n.id == item.id) {
                                            n.copy(
                                                title = "Merge Request Sent Again",
                                                message = "Fresh invitation sent to ${prevReq.targetTreeName.ifBlank { "the tree owner" }} (${prevReq.code}). Waiting for the tree owner to review.",
                                                isRead = true
                                            )
                                        } else n
                                    }
                                    applyFilter()
                                    com.example.btproject2.utils.KinTraceAlert.mergeUpdate(
                                        context = this,
                                        title = "Request Sent Again",
                                        message = "A fresh merge request was sent to ${prevReq.targetTreeName.ifBlank { "your relative" }}. You will be notified as soon as they respond."
                                    )
                                }
                            },
                            onCodeRotatedFallback = { reason ->
                                runOnUiThread {
                                    com.example.btproject2.utils.KinTraceAlert.warning(
                                        this,
                                        "New Share Code Needed",
                                        reason
                                    )
                                    handleMergeNotificationTryAnotherCode(item)
                                }
                            },
                            onFailure = { err ->
                                runOnUiThread {
                                    com.example.btproject2.utils.KinTraceAlert.show(
                                        this,
                                        "Could not resend request: ${err.message}"
                                    )
                                }
                            }
                        )
                    },
                    onFailure = { err ->
                        runOnUiThread {
                            com.example.btproject2.utils.KinTraceAlert.show(
                                this,
                                "Could not load request: ${err.message}"
                            )
                        }
                    }
                )
            }
            else -> {
                // Incoming request for tree owner -> Merge Requests -> Incoming tab
                val jumpIntent = android.content.Intent(this, MergeBranchesActivity::class.java).apply {
                    if (targetTreeId.isNotBlank()) putExtra("TREE_ID", targetTreeId)
                    putExtra(MergeBranchesActivity.EXTRA_OPEN_REQUESTS_TAB, 0)
                }
                startActivity(jumpIntent)
            }
        }
    }

    private fun handleMergeNotificationTryAnotherCode(item: NotificationRecord) {
        markSingleNotificationRead(item)
        val targetTreeId = item.treeId.ifBlank { treeId }
        val jumpIntent = android.content.Intent(this, MergeBranchesActivity::class.java).apply {
            if (targetTreeId.isNotBlank()) putExtra("TREE_ID", targetTreeId)
            putExtra(MergeBranchesActivity.EXTRA_OPEN_ENTER_CODE, true)
        }
        startActivity(jumpIntent)
    }
}
