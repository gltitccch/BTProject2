package com.example.btproject2.utils

import com.example.btproject2.models.AdminAuditLog
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Pure domain helper for the redesigned Super Admin System Activity Log.
 *
 * Responsibilities:
 * - Translates raw action codes (e.g. MEMBER_SELF_RESTORED) into plain-English titles & tones
 * - Normalizes legacy categories (e.g. NODES -> MEMBERS, blank admin category -> ADMIN)
 * - Merges live `admin_audit_logs` with verified historical `users.createdAt` profiles (zero duplicates)
 * - Filters logs across Scope, Category dropdown, Account sub-filter, Time Range, Date drill-down, and Search
 * - Computes live item counts for dropdowns, Account breakdown, and Date-by-Date summary table
 * - Groups visible trails chronologically under Today / Yesterday / Date / Earlier Registration headings
 * - Exports complete, zero-cap CSV with spreadsheet formula-injection sanitization & transparent Source column
 */
object AdminActivityLogFormatter {

    const val SCOPE_ALL = "ALL"
    const val SCOPE_USER = "USER"
    const val SCOPE_ADMIN = "ADMIN"

    const val CAT_ALL = "ALL"
    const val CAT_TRACING = "TRACING"
    const val CAT_MEMBERS = "MEMBERS"
    const val CAT_ACCOUNTS = "ACCOUNTS"
    const val CAT_EXPORTS = "EXPORTS"
    const val CAT_ADMIN = "ADMIN"

    const val TARGET_PROFILE_HISTORY = "profile_history"
    const val DATE_KEY_EARLIER = "Earlier Registration"
    const val DEFAULT_PAGE_CHUNK = 25

    private const val DEDUP_WINDOW_MS = 5L * 60L * 1000L

    enum class SemanticTone {
        TRACING,
        MEMBERS,
        ACCOUNTS,
        SIGN_IN,
        EXPORTS,
        DANGER,
        ADMIN
    }

    enum class AccountSubFilter {
        ALL,
        CREATED,
        SIGN_IN,
        SECURITY
    }

    enum class TimeRange(val key: Int, val label: String, val durationMs: Long) {
        ALL_TIME(0, "All Time", 0L),
        TODAY_24H(1, "Today (24h)", 24L * 60L * 60L * 1000L),
        LAST_7_DAYS(2, "Last 7 Days", 7L * 24L * 60L * 60L * 1000L),
        LAST_30_DAYS(3, "Last 30 Days", 30L * 24L * 60L * 60L * 1000L);

        companion object {
            fun fromKey(key: Int): TimeRange = values().firstOrNull { it.key == key } ?: ALL_TIME
        }
    }

    data class CategoryOption(
        val key: String,
        val label: String,
        val tone: SemanticTone?
    )

    val CATEGORY_OPTIONS: List<CategoryOption> = listOf(
        CategoryOption(CAT_ALL, "All Types", null),
        CategoryOption(CAT_ACCOUNTS, "Accounts", SemanticTone.ACCOUNTS),
        CategoryOption(CAT_TRACING, "Bloodline Tracing", SemanticTone.TRACING),
        CategoryOption(CAT_MEMBERS, "Members & Trees", SemanticTone.MEMBERS),
        CategoryOption(CAT_EXPORTS, "Exports", SemanticTone.EXPORTS),
        CategoryOption(CAT_ADMIN, "Admin Actions", SemanticTone.ADMIN)
    )

    data class DisplayMeta(
        val plainTitle: String,
        val effectiveActor: String,
        val effectiveCategory: String,
        val tone: SemanticTone
    )

    data class DateGroup(
        val label: String,
        val items: List<AdminAuditLog>
    )

    data class AccountDateSummaryRow(
        val dateKey: String,
        val representativeTs: Long,
        val createdCount: Int,
        val signInCount: Int,
        val securityCount: Int,
        val historicalCount: Int
    )

    fun isProfileHistoryRecord(log: AdminAuditLog): Boolean {
        return log.targetId == TARGET_PROFILE_HISTORY || log.id.startsWith("HIST_USER_")
    }

    /**
     * Combines live signed `admin_audit_logs` with verified historical `users` registration records
     * without double-counting accounts that already have a native `USER_REGISTERED` audit trail.
     */
    fun mergeWithHistoricalRegistrations(
        auditLogs: List<AdminAuditLog>,
        historicalUsers: List<AdminAuditLog>
    ): List<AdminAuditLog> {
        if (historicalUsers.isEmpty()) {
            return auditLogs.sortedByDescending { it.timestamp }
        }
        val nativeRegistrations = auditLogs.filter {
            it.actionType.equals("USER_REGISTERED", ignoreCase = true) && !isProfileHistoryRecord(it)
        }
        val consumedNativeIds = mutableSetOf<String>()
        val extraHistorical = mutableListOf<AdminAuditLog>()

        for (hist in historicalUsers) {
            val histEmail = hist.adminEmail.trim().lowercase(Locale.US)
            if (histEmail.isBlank() || histEmail == "admin@kintrace.ph") continue

            // Prefer exact timestamp window match (+/- 5 minutes) for same masked email
            val matchedNative = nativeRegistrations.firstOrNull { native ->
                native.id !in consumedNativeIds &&
                    native.adminEmail.trim().lowercase(Locale.US) == histEmail &&
                    (hist.timestamp <= 0L || abs(native.timestamp - hist.timestamp) <= DEDUP_WINDOW_MS)
            }
            if (matchedNative != null) {
                consumedNativeIds.add(matchedNative.id)
                continue
            }
            extraHistorical.add(hist)
        }

        return (auditLogs + extraHistorical).sortedByDescending { it.timestamp }
    }

    fun effectiveActor(log: AdminAuditLog): String {
        return if (
            log.actorType.equals("USER", ignoreCase = true) ||
            log.id.startsWith("USER_") ||
            isProfileHistoryRecord(log)
        ) {
            SCOPE_USER
        } else {
            SCOPE_ADMIN
        }
    }

    fun effectiveCategory(log: AdminAuditLog): String {
        val raw = log.category.trim().uppercase(Locale.US)
        if (raw == "NODES" || raw == CAT_MEMBERS) return CAT_MEMBERS
        if (raw == CAT_TRACING || raw == CAT_ACCOUNTS || raw == CAT_EXPORTS || raw == CAT_ADMIN) {
            return raw
        }
        val act = log.actionType.trim().uppercase(Locale.US)
        return when {
            act.contains("TRACE") -> CAT_TRACING
            act.contains("EXPORT") || act.contains("CERT") -> CAT_EXPORTS
            act.contains("ACCOUNT") || act.contains("PASSWORD") || act.contains("SIGN_IN") || act.contains("REGISTERED") -> CAT_ACCOUNTS
            act.contains("MEMBER") || act.contains("TREE_") || act.contains("NODE") -> CAT_MEMBERS
            effectiveActor(log) == SCOPE_ADMIN -> CAT_ADMIN
            else -> CAT_ACCOUNTS
        }
    }

    fun describe(log: AdminAuditLog): DisplayMeta {
        val actor = effectiveActor(log)
        val cat = effectiveCategory(log)
        val action = log.actionType.trim().uppercase(Locale.US)

        val (title, tone) = when (action) {
            "BLOODLINE_TRACE_RUN" -> "Bloodline Trace Run" to SemanticTone.TRACING
            "BLOODLINE_CERT_EXPORTED" -> "Bloodline Certificate Opened" to SemanticTone.EXPORTS
            "EXPORT_PDF_REPORT" -> "PDF Family Report Exported" to SemanticTone.EXPORTS
            "EXPORT_PNG" -> "Family Tree Poster Exported" to SemanticTone.EXPORTS
            "EXPORT_GEDCOM" -> "GEDCOM Backup Exported" to SemanticTone.EXPORTS
            "EXPORT_CSV" -> "CSV Directory Exported" to SemanticTone.EXPORTS
            "MEMBER_ADDED" -> "Family Member Added" to SemanticTone.MEMBERS
            "MEMBER_DELETED" -> "Member Moved to Archive" to SemanticTone.DANGER
            "MEMBER_SELF_RESTORED" -> "Member Self-Restored" to SemanticTone.ACCOUNTS
            "TREE_CREATED" -> "Family Tree Created" to SemanticTone.MEMBERS
            "TREE_DELETED" -> "Tree Moved to 30-Day Recovery" to SemanticTone.DANGER
            "TREE_RESTORED" -> "Deleted Tree Restored" to SemanticTone.ACCOUNTS
            "USER_REGISTERED" -> (if (isProfileHistoryRecord(log)) "Account Registered" else "New Account Registered") to SemanticTone.ACCOUNTS
            "USER_SIGN_IN" -> "Account Signed In" to SemanticTone.SIGN_IN
            "PASSWORD_CHANGED" -> "Password Updated" to SemanticTone.ACCOUNTS
            "ACCOUNT_DELETED" -> "Account Permanently Deleted" to SemanticTone.DANGER
            "OTA_RELEASE_DEPLOYED" -> "App Update Published" to SemanticTone.ADMIN
            "BROADCAST_PUBLISHED" -> "System Notice Broadcasted" to SemanticTone.ADMIN
            "BROADCAST_LOCAL_SIM" -> "System Notice Previewed" to SemanticTone.ADMIN
            "BROADCAST_RETRACTED" -> "System Notice Retracted" to SemanticTone.ADMIN
            "INACTIVE_TREES_PURGED" -> "Dormant Empty Trees Cleaned" to SemanticTone.ADMIN
            "CLAN_CAP_EXPANDED" -> "Tree Capacity Expanded" to SemanticTone.ADMIN
            "NODE_RESTORED" -> "Archived Member Restored" to SemanticTone.ADMIN
            "ARCHIVED_NODE_PURGED" -> "Archived Record Purged" to SemanticTone.DANGER
            "COLLISION_RESOLVED", "COLLISION_BATCH_RESOLVED" -> "Merge Conflict Resolved" to SemanticTone.ADMIN
            "DEMO_SANDBOX_SEEDED", "BUGARIN_CLAN_SEEDED" -> "Sample Tree Seeded" to SemanticTone.ADMIN
            "DEMO_SANDBOX_FLUSHED", "BUGARIN_CLAN_FLUSHED" -> "Sample Tree Reset" to SemanticTone.ADMIN
            else -> {
                val friendly = action.split("_")
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { part ->
                        part.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) }
                    }
                    .ifBlank { "System Activity" }
                val fallbackTone = when {
                    action.contains("DELETE") || action.contains("PURGE") -> SemanticTone.DANGER
                    cat == CAT_TRACING -> SemanticTone.TRACING
                    cat == CAT_MEMBERS -> SemanticTone.MEMBERS
                    cat == CAT_EXPORTS -> SemanticTone.EXPORTS
                    cat == CAT_ADMIN || actor == SCOPE_ADMIN -> SemanticTone.ADMIN
                    else -> SemanticTone.ACCOUNTS
                }
                friendly to fallbackTone
            }
        }
        return DisplayMeta(
            plainTitle = title,
            effectiveActor = actor,
            effectiveCategory = cat,
            tone = tone
        )
    }

    fun matchesAccountSubFilter(log: AdminAuditLog, sub: AccountSubFilter): Boolean {
        val action = log.actionType.trim().uppercase(Locale.US)
        return when (sub) {
            AccountSubFilter.ALL -> true
            AccountSubFilter.CREATED -> action == "USER_REGISTERED"
            AccountSubFilter.SIGN_IN -> action == "USER_SIGN_IN"
            AccountSubFilter.SECURITY -> action != "USER_REGISTERED" && action != "USER_SIGN_IN"
        }
    }

    fun formatDateKey(timestampMs: Long, locale: Locale = Locale.US): String {
        if (timestampMs <= 0L) return DATE_KEY_EARLIER
        return SimpleDateFormat("MMM d, yyyy", locale).format(Date(timestampMs))
    }

    fun formatCardDateTime(timestampMs: Long, locale: Locale = Locale.US): String {
        if (timestampMs <= 0L) return DATE_KEY_EARLIER
        val datePart = SimpleDateFormat("MMM d, yyyy", locale).format(Date(timestampMs))
        val timePart = SimpleDateFormat("h:mm a", locale).format(Date(timestampMs))
        return "$datePart · $timePart"
    }

    fun filterLogs(
        logs: List<AdminAuditLog>,
        scope: String = SCOPE_ALL,
        category: String = CAT_ALL,
        timeRange: TimeRange = TimeRange.ALL_TIME,
        searchQuery: String = "",
        nowMs: Long = System.currentTimeMillis(),
        accountSub: AccountSubFilter = AccountSubFilter.ALL,
        specificDateKey: String = "",
        locale: Locale = Locale.US
    ): List<AdminAuditLog> {
        val cutoff = if (timeRange.durationMs > 0L) nowMs - timeRange.durationMs else 0L
        val q = searchQuery.trim().lowercase(Locale.US)
        val dateFilter = specificDateKey.trim()

        return logs.filter { log ->
            val meta = describe(log)
            if (scope != SCOPE_ALL && meta.effectiveActor != scope) return@filter false
            if (category != CAT_ALL && meta.effectiveCategory != category) return@filter false
            if (category == CAT_ACCOUNTS && !matchesAccountSubFilter(log, accountSub)) return@filter false
            if (cutoff > 0L && (log.timestamp <= 0L || log.timestamp < cutoff)) return@filter false
            if (dateFilter.isNotEmpty() && !formatDateKey(log.timestamp, locale).equals(dateFilter, ignoreCase = true)) {
                return@filter false
            }
            if (q.isNotEmpty()) {
                val dateLabel = formatDateKey(log.timestamp, locale)
                val haystack = "${meta.plainTitle} ${log.actionType} ${log.details} ${log.adminEmail} ${meta.effectiveCategory} $dateLabel".lowercase(Locale.US)
                if (!haystack.contains(q)) return@filter false
            }
            true
        }
    }

    fun countByCategory(
        logs: List<AdminAuditLog>,
        scope: String = SCOPE_ALL,
        timeRange: TimeRange = TimeRange.ALL_TIME,
        searchQuery: String = "",
        nowMs: Long = System.currentTimeMillis(),
        specificDateKey: String = "",
        locale: Locale = Locale.US
    ): Map<String, Int> {
        val base = filterLogs(
            logs = logs,
            scope = scope,
            category = CAT_ALL,
            timeRange = timeRange,
            searchQuery = searchQuery,
            nowMs = nowMs,
            specificDateKey = specificDateKey,
            locale = locale
        )
        val counts = LinkedHashMap<String, Int>()
        counts[CAT_ALL] = base.size
        for (opt in CATEGORY_OPTIONS) {
            if (opt.key != CAT_ALL) counts[opt.key] = 0
        }
        for (log in base) {
            val cat = effectiveCategory(log)
            counts[cat] = (counts[cat] ?: 0) + 1
        }
        return counts
    }

    fun countByTimeRange(
        logs: List<AdminAuditLog>,
        scope: String = SCOPE_ALL,
        category: String = CAT_ALL,
        searchQuery: String = "",
        nowMs: Long = System.currentTimeMillis(),
        accountSub: AccountSubFilter = AccountSubFilter.ALL,
        locale: Locale = Locale.US
    ): Map<TimeRange, Int> {
        val base = filterLogs(
            logs = logs,
            scope = scope,
            category = category,
            timeRange = TimeRange.ALL_TIME,
            searchQuery = searchQuery,
            nowMs = nowMs,
            accountSub = accountSub,
            locale = locale
        )
        val counts = LinkedHashMap<TimeRange, Int>()
        for (range in TimeRange.values()) {
            if (range.durationMs <= 0L) {
                counts[range] = base.size
            } else {
                val cutoff = nowMs - range.durationMs
                counts[range] = base.count { it.timestamp > 0L && it.timestamp >= cutoff }
            }
        }
        return counts
    }

    fun countAccountSubFilters(
        logs: List<AdminAuditLog>,
        scope: String = SCOPE_ALL,
        timeRange: TimeRange = TimeRange.ALL_TIME,
        searchQuery: String = "",
        nowMs: Long = System.currentTimeMillis(),
        specificDateKey: String = "",
        locale: Locale = Locale.US
    ): Map<AccountSubFilter, Int> {
        val base = filterLogs(
            logs = logs,
            scope = scope,
            category = CAT_ACCOUNTS,
            timeRange = timeRange,
            searchQuery = searchQuery,
            nowMs = nowMs,
            accountSub = AccountSubFilter.ALL,
            specificDateKey = specificDateKey,
            locale = locale
        )
        val map = LinkedHashMap<AccountSubFilter, Int>()
        for (sub in AccountSubFilter.values()) {
            map[sub] = base.count { matchesAccountSubFilter(it, sub) }
        }
        return map
    }

    fun buildAccountDateSummary(
        logs: List<AdminAuditLog>,
        locale: Locale = Locale.US
    ): List<AccountDateSummaryRow> {
        val accountLogs = logs.filter { effectiveCategory(it) == CAT_ACCOUNTS }
        class MutableBucket(var repTs: Long, var created: Int = 0, var signIns: Int = 0, var security: Int = 0, var historical: Int = 0)
        val map = LinkedHashMap<String, MutableBucket>()

        for (log in accountLogs) {
            val key = formatDateKey(log.timestamp, locale)
            val b = map.getOrPut(key) { MutableBucket(log.timestamp) }
            if (log.timestamp > b.repTs) b.repTs = log.timestamp
            when (log.actionType.trim().uppercase(Locale.US)) {
                "USER_REGISTERED" -> {
                    b.created++
                    if (isProfileHistoryRecord(log)) b.historical++
                }
                "USER_SIGN_IN" -> b.signIns++
                else -> b.security++
            }
        }

        return map.entries
            .map { (k, v) ->
                AccountDateSummaryRow(
                    dateKey = k,
                    representativeTs = v.repTs,
                    createdCount = v.created,
                    signInCount = v.signIns,
                    securityCount = v.security,
                    historicalCount = v.historical
                )
            }
            .sortedByDescending { it.representativeTs }
    }

    fun categoryLabel(key: String): String {
        return CATEGORY_OPTIONS.firstOrNull { it.key == key }?.label ?: "All Types"
    }

    fun formatDayHeader(timestampMs: Long, nowMs: Long = System.currentTimeMillis(), locale: Locale = Locale.US): String {
        if (timestampMs <= 0L) return DATE_KEY_EARLIER.uppercase(locale)
        val formattedDate = formatDateKey(timestampMs, locale)

        val calNow = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val calTarget = Calendar.getInstance().apply {
            timeInMillis = timestampMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffDays = ((calNow.timeInMillis - calTarget.timeInMillis) / (24L * 60L * 60L * 1000L)).toInt()
        return when {
            diffDays <= 0 -> "TODAY · $formattedDate"
            diffDays == 1 -> "YESTERDAY · $formattedDate"
            else -> formattedDate.uppercase(locale)
        }
    }

    fun groupByDate(
        logs: List<AdminAuditLog>,
        nowMs: Long = System.currentTimeMillis(),
        locale: Locale = Locale.US
    ): List<DateGroup> {
        val map = LinkedHashMap<String, MutableList<AdminAuditLog>>()
        for (log in logs) {
            val label = formatDayHeader(log.timestamp, nowMs, locale)
            map.getOrPut(label) { mutableListOf() }.add(log)
        }
        return map.entries.map { DateGroup(it.key, it.value) }
    }

    fun hasActiveFilters(
        scope: String,
        category: String,
        timeRange: TimeRange,
        searchQuery: String,
        accountSub: AccountSubFilter = AccountSubFilter.ALL,
        specificDateKey: String = ""
    ): Boolean {
        return scope != SCOPE_ALL ||
            category != CAT_ALL ||
            timeRange != TimeRange.ALL_TIME ||
            searchQuery.isNotBlank() ||
            accountSub != AccountSubFilter.ALL ||
            specificDateKey.isNotBlank()
    }

    private fun csvCell(raw: String): String {
        val cleaned = raw.replace("\"", "'").replace("\r", " ").replace("\n", " ")
        val safe = if (cleaned.isNotEmpty() && cleaned[0] in charArrayOf('=', '+', '-', '@')) {
            "'$cleaned"
        } else {
            cleaned
        }
        return "\"$safe\""
    }

    fun buildSafeCsv(logs: List<AdminAuditLog>, locale: Locale = Locale.US): String {
        val fmt = SimpleDateFormat("MMM d, yyyy h:mm a", locale)
        return buildString {
            appendLine("Date & Time,Role,Account (Masked),Category,Activity,Details")
            for (log in logs) {
                val meta = describe(log)
                val tsLabel = if (log.timestamp > 0L) fmt.format(Date(log.timestamp)) else DATE_KEY_EARLIER
                val roleLabel = if (meta.effectiveActor == SCOPE_ADMIN) "Admin" else "User"
                val categoryText = categoryLabel(meta.effectiveCategory)
                appendLine(
                    listOf(
                        csvCell(tsLabel),
                        csvCell(roleLabel),
                        csvCell(log.adminEmail.ifBlank { "user@kintrace.ph" }),
                        csvCell(categoryText),
                        csvCell(meta.plainTitle),
                        csvCell(log.details)
                    ).joinToString(",")
                )
            }
        }
    }

    fun buildCsvFileName(
        categoryFilter: String,
        specificDateKey: String = "",
        nowMs: Long = System.currentTimeMillis(),
        locale: Locale = Locale.US
    ): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", locale).format(Date(nowMs))
        val scopeSlug = when {
            specificDateKey.isNotBlank() -> specificDateKey.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_')
            categoryFilter != CAT_ALL -> categoryLabel(categoryFilter).replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_')
            else -> "All"
        }
        return "KinTrace_Activity_Log_${scopeSlug}_$stamp.csv"
    }
}
