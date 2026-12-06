package com.example.btproject2.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.btproject2.R
import com.example.btproject2.firebase.AuthHelper
import com.example.btproject2.firebase.FirestoreHelper
import com.example.btproject2.ui.activities.DeletedTreesRecoveryActivity
import com.example.btproject2.ui.activities.MergeBranchesActivity
import com.example.btproject2.ui.activities.NotificationsActivity
import com.example.btproject2.utils.NotificationHelper

/**
 * Native Android heads-up and lock-screen notification manager for urgent Clan Security Alerts
 * and Real-Time Family Merge Request updates:
 * - When a clan is moved to the 30-Day Recovery Vault (alerts Owner + shared-clan relatives)
 * - When the Owner's 4-Digit Security PIN is reset via secret recovery question
 * - When a Clan Merge Request is received, approved (1-tap jump to Step 2), or declined
 */
object SecurityAlertNotificationManager {

    const val CHANNEL_ID = "kintrace_security_alerts"
    const val CHANNEL_NAME = "KinTrace Security Alerts"
    const val MERGE_CHANNEL_ID = "kintrace_merge_alerts"
    const val MERGE_CHANNEL_NAME = "KinTrace Merge Alerts"
    private const val PREFS_NAME = "kintrace_security_alert_prefs"
    private const val KEY_NOTIFIED_IDS = "notified_alert_ids"

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Immediate lock-screen alerts when a family tree moves to 30-Day Recovery or your Security PIN changes."
                enableLights(true)
                lightColor = Color.parseColor("#A94D0B")
                enableVibration(true)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            nm?.createNotificationChannel(channel)

            val mergeChannel = NotificationChannel(
                MERGE_CHANNEL_ID,
                MERGE_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Live heads-up alerts when a relative sends, approves, or declines a family tree merge invitation."
                enableLights(true)
                lightColor = Color.parseColor("#1C7059")
                enableVibration(true)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            nm?.createNotificationChannel(mergeChannel)
        }
    }

    /**
     * Posts a high-priority Android system notification (heads-up banner + lock screen)
     * deduplicated by [alertId] so identical events are not repeated.
     */
    fun showSecurityAlert(
        context: Context,
        alertId: String,
        title: String,
        body: String,
        openRecoveryVault: Boolean = false,
        treeId: String = ""
    ) {
        createNotificationChannel(context)

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val notifiedSet = prefs.getStringSet(KEY_NOTIFIED_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        val dedupeKey = alertId.ifBlank { "${title.hashCode()}_${System.currentTimeMillis() / 60_000L}" }
        if (notifiedSet.contains(dedupeKey)) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val targetIntent = if (openRecoveryVault) {
            Intent(context, DeletedTreesRecoveryActivity::class.java).apply {
                if (treeId.isNotBlank()) putExtra("TREE_ID", treeId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        } else {
            Intent(context, NotificationsActivity::class.java).apply {
                if (treeId.isNotBlank()) putExtra("TREE_ID", treeId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }

        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        val pendingIntent = PendingIntent.getActivity(
            context,
            dedupeKey.hashCode(),
            targetIntent,
            pendingFlags
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kintrace_notif_crest)
            .setColor(android.graphics.Color.parseColor("#A94D0B"))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        if (openRecoveryVault) {
            builder.addAction(0, "Open Recovery Vault", pendingIntent)
        }

        try {
            NotificationManagerCompat.from(context).notify(dedupeKey.hashCode(), builder.build())
            notifiedSet.add(dedupeKey)
            if (notifiedSet.size > 50) {
                notifiedSet.remove(notifiedSet.first())
            }
            prefs.edit().putStringSet(KEY_NOTIFIED_IDS, notifiedSet).apply()
        } catch (_: SecurityException) {
            // Ignored when OS blocks notification permission
        }
    }

    /**
     * Posts a high-priority Android top-bar / heads-up notification for Clan Merge Request updates
     * (Approved, Declined, or Incoming) with 1-tap routing straight into Step 2 or Merge Requests.
     */
    fun showMergeRequestAlert(
        context: Context,
        alertId: String,
        title: String,
        body: String,
        requestId: String,
        status: String,
        treeId: String = ""
    ) {
        createNotificationChannel(context)

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val notifiedSet = prefs.getStringSet(KEY_NOTIFIED_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        val dedupeKey = "merge_${alertId.ifBlank { "${requestId}_${status}_${System.currentTimeMillis() / 60_000L}" }}"
        if (notifiedSet.contains(dedupeKey)) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val normStatus = status.trim().uppercase()
        val targetIntent = Intent(context, MergeBranchesActivity::class.java).apply {
            if (treeId.isNotBlank()) putExtra("TREE_ID", treeId)
            when (normStatus) {
                "APPROVED" -> {
                    if (requestId.isNotBlank()) {
                        putExtra(MergeBranchesActivity.EXTRA_APPROVED_MERGE_REQUEST_ID, requestId)
                    } else {
                        putExtra(MergeBranchesActivity.EXTRA_OPEN_REQUESTS_TAB, 1)
                    }
                }
                "DECLINED" -> putExtra(MergeBranchesActivity.EXTRA_OPEN_REQUESTS_TAB, 1)
                else -> putExtra(MergeBranchesActivity.EXTRA_OPEN_REQUESTS_TAB, 0)
            }
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        val pendingIntent = PendingIntent.getActivity(
            context,
            dedupeKey.hashCode(),
            targetIntent,
            pendingFlags
        )

        val accentHex = when (normStatus) {
            "APPROVED" -> "#1C7059"
            "DECLINED" -> "#B42318"
            else -> "#A94D0B"
        }
        val actionLabel = when (normStatus) {
            "APPROVED" -> "Continue to Step 2"
            "DECLINED" -> "View Sent Requests"
            else -> "Review Request"
        }

        val builder = NotificationCompat.Builder(context, MERGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_kintrace_notif_crest)
            .setColor(Color.parseColor(accentHex))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .addAction(0, actionLabel, pendingIntent)

        try {
            NotificationManagerCompat.from(context).notify(dedupeKey.hashCode(), builder.build())
            notifiedSet.add(dedupeKey)
            if (notifiedSet.size > 80) {
                notifiedSet.remove(notifiedSet.first())
            }
            prefs.edit().putStringSet(KEY_NOTIFIED_IDS, notifiedSet).apply()
        } catch (_: SecurityException) {
            // Ignored when OS blocks notification permission
        }
    }

    /**
     * Checks Firestore for recent unread Security Alerts and Merge Request updates so background
     * alarm wakes also surface lock-screen notifications even if the app was closed.
     */
    fun checkAndNotifyPendingSecurityAlerts(context: Context) {
        val uid = try {
            AuthHelper().getCurrentUserId().orEmpty()
        } catch (_: Throwable) {
            ""
        }
        if (uid.isBlank()) return

        val now = System.currentTimeMillis()
        val windowMs = 48L * 60L * 60L * 1000L
        try {
            FirestoreHelper().listenToUserNotifications(uid) { list ->
                for (item in list) {
                    val isRecentUnread = !item.isRead && (now - item.timestamp in 0L..windowMs)
                    if (!isRecentUnread) continue
                    val isRecentUnreadSecurity = item.type.equals(NotificationHelper.CATEGORY_SECURITY, ignoreCase = true)
                    val isClanVaultEvent = item.title.contains("30-Day Recovery", ignoreCase = true) ||
                        item.title.contains("Security PIN Reset", ignoreCase = true)
                    if (isRecentUnreadSecurity && isClanVaultEvent) {
                        val openRecovery = item.title.contains("Moved to 30-Day Recovery", ignoreCase = true)
                        showSecurityAlert(
                            context = context,
                            alertId = item.id,
                            title = NotificationHelper.sanitizeNotificationTitle(item.title),
                            body = item.message,
                            openRecoveryVault = openRecovery,
                            treeId = item.treeId
                        )
                    } else if (item.type.equals("CLAN_MERGE_REQUEST", ignoreCase = true)) {
                        val mergeStatus = when {
                            item.title.contains("Approved", ignoreCase = true) -> "APPROVED"
                            item.title.contains("Declined", ignoreCase = true) -> "DECLINED"
                            else -> "INCOMING"
                        }
                        showMergeRequestAlert(
                            context = context,
                            alertId = item.id,
                            title = NotificationHelper.sanitizeNotificationTitle(item.title),
                            body = item.message,
                            requestId = item.targetId,
                            status = mergeStatus,
                            treeId = item.treeId
                        )
                    }
                }
            }
        } catch (_: Throwable) {
            // Background-safe guard
        }
    }
}
