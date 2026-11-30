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
import com.example.btproject2.ui.activities.NotificationsActivity
import com.example.btproject2.utils.NotificationHelper

/**
 * Native Android heads-up and lock-screen notification manager for urgent Clan Security Alerts:
 * - When a clan is moved to the 30-Day Recovery Vault (alerts Owner + shared-clan relatives)
 * - When the Owner's 4-Digit Security PIN is reset via secret recovery question
 */
object SecurityAlertNotificationManager {

    const val CHANNEL_ID = "kintrace_security_alerts"
    const val CHANNEL_NAME = "KinTrace Security Alerts"
    private const val PREFS_NAME = "kintrace_security_alert_prefs"
    private const val KEY_NOTIFIED_IDS = "notified_alert_ids"

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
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
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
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
     * Checks Firestore for recent unread Security Alerts so background alarm wakes also surface
     * lock-screen notifications on shared-clan collaborators' devices even if the app was closed.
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
                    val isRecentUnreadSecurity = !item.isRead &&
                        item.type.equals(NotificationHelper.CATEGORY_SECURITY, ignoreCase = true) &&
                        (now - item.timestamp in 0L..windowMs)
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
                    }
                }
            }
        } catch (_: Throwable) {
            // Background-safe guard
        }
    }
}
