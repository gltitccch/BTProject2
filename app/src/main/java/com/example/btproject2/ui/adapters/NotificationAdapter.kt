package com.example.btproject2.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.btproject2.R
import com.example.btproject2.models.NotificationRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NotificationAdapter(
    private var items: List<NotificationRecord>,
    private val onItemClick: (NotificationRecord) -> Unit
) : RecyclerView.Adapter<NotificationAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivIcon: ImageView = view.findViewById(R.id.ivNotifIcon)
        val tvCategory: TextView = view.findViewById(R.id.tvNotifCategory)
        val tvTime: TextView = view.findViewById(R.id.tvNotifTime)
        val tvTitle: TextView = view.findViewById(R.id.tvNotifTitle)
        val tvMessage: TextView = view.findViewById(R.id.tvNotifMessage)
        val viewUnreadDot: View = view.findViewById(R.id.viewUnreadDot)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_notification, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context

        // Crisp vector category icon & label (zero raw Android emojis)
        val (iconRes, categoryLabel, isWarn) = when (item.type.uppercase()) {
            "ADVISORY" -> Triple(R.drawable.ic_kintrace_alert_shield_warn, "ADVISORY", true)
            "ACCESS", "JOIN_REQUEST", "ROLE_UPGRADE_REQUEST", "CLAN_MERGE_REQUEST" -> Triple(R.drawable.ic_clan_key, "ACCESS", false)
            "SECURITY" -> Triple(R.drawable.ic_clan_shield, "SECURITY", true)
            "VALIDATION" -> Triple(R.drawable.ic_kintrace_alert_shield_warn, "VALIDATION", true)
            "EDUCATIONAL" -> Triple(R.drawable.ic_pillar_compass, "ACADEMY", false)
            "MOMENTS" -> Triple(R.drawable.ic_clan_tree, "MOMENTS", false)
            "PAYMENT" -> Triple(R.drawable.ic_clan_check, "PAYMENT", false)
            else -> Triple(R.drawable.ic_doc_minimal, "RECORDS", false)
        }
        holder.ivIcon.setImageResource(iconRes)
        val tintColor = ContextCompat.getColor(ctx, if (isWarn) R.color.alert_danger_tint else R.color.gold_accent)
        ImageViewCompat.setImageTintList(holder.ivIcon, ColorStateList.valueOf(tintColor))
        holder.tvCategory.text = categoryLabel

        holder.tvTitle.text = com.example.btproject2.utils.NotificationHelper.sanitizeNotificationTitle(item.title)
        holder.tvMessage.text = item.message
        holder.tvTime.text = formatTimestamp(item.timestamp)
        holder.viewUnreadDot.visibility = if (item.isRead) View.GONE else View.VISIBLE

        holder.itemView.setOnClickListener {
            onItemClick(item)
        }
    }

    override fun getItemCount() = items.size

    fun updateList(newItems: List<NotificationRecord>) {
        items = newItems
        notifyDataSetChanged()
    }

    private fun formatTimestamp(timeMs: Long): String {
        if (timeMs <= 0) return "Recently"
        val diff = System.currentTimeMillis() - timeMs
        val minutes = diff / (1000 * 60)
        val hours = diff / (1000 * 60 * 60)
        val days = diff / (1000 * 60 * 60 * 24)

        return when {
            minutes < 1 -> "Just now"
            minutes < 60 -> "${minutes}m ago"
            hours < 24 -> "${hours}h ago"
            days < 7 -> "${days}d ago"
            else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timeMs))
        }
    }
}

