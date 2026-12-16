package com.example.btproject2.utils

import com.example.btproject2.models.AdminAuditLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

/**
 * Unit test suite verifying the redesigned Super Admin Activity Log domain engine:
 * - Plain-English title & tone mapping (zero raw SCREAMING_SNAKE_CASE leaks)
 * - Legacy NODES & blank admin category normalization
 * - Dual-dropdown (Category + Time Range) filtering and exact live counts
 * - Zero-loss history preservation past the old 20-item screen cap and 150-item fetch cap
 * - Chronological Today / Yesterday / Date grouping
 * - Complete formula-safe CSV export across 100% of filtered entries
 */
class AdminActivityLogFormatterTest {

    private fun sampleTime(year: Int, monthZeroBased: Int, day: Int, hour: Int, min: Int): Long {
        return Calendar.getInstance().apply {
            set(year, monthZeroBased, day, hour, min, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun plainEnglishDescribe_mapsCoreUserAndAdminActionsCleanly() {
        val traceLog = AdminAuditLog(
            id = "USER_1",
            actorType = "USER",
            category = "TRACING",
            actionType = "BLOODLINE_TRACE_RUN",
            details = "User ren***@gmail.com ran a bloodline trace."
        )
        val traceMeta = AdminActivityLogFormatter.describe(traceLog)
        assertEquals("Bloodline Trace Run", traceMeta.plainTitle)
        assertEquals(AdminActivityLogFormatter.SemanticTone.TRACING, traceMeta.tone)
        assertEquals(AdminActivityLogFormatter.SCOPE_USER, traceMeta.effectiveActor)
        assertEquals(AdminActivityLogFormatter.CAT_TRACING, traceMeta.effectiveCategory)

        val restoreLog = AdminAuditLog(
            id = "USER_2",
            actorType = "USER",
            category = "NODES", // legacy category label
            actionType = "MEMBER_SELF_RESTORED",
            details = "User val***@gmail.com self-restored 1 member."
        )
        val restoreMeta = AdminActivityLogFormatter.describe(restoreLog)
        assertEquals("Member Self-Restored", restoreMeta.plainTitle)
        assertEquals(AdminActivityLogFormatter.CAT_MEMBERS, restoreMeta.effectiveCategory)
        assertEquals(AdminActivityLogFormatter.SemanticTone.ACCOUNTS, restoreMeta.tone)

        val adminLog = AdminAuditLog(
            id = "AUDIT_3",
            actorType = "ADMIN",
            category = "", // older admin logs had blank category
            actionType = "OTA_RELEASE_DEPLOYED",
            details = "Published signed release."
        )
        val adminMeta = AdminActivityLogFormatter.describe(adminLog)
        assertEquals("App Update Published", adminMeta.plainTitle)
        assertEquals(AdminActivityLogFormatter.CAT_ADMIN, adminMeta.effectiveCategory)
        assertEquals(AdminActivityLogFormatter.SemanticTone.ADMIN, adminMeta.tone)
    }

    @Test
    fun dualDropdownFiltering_andLiveCounts_preserveAllEntriesPast150() {
        val now = sampleTime(2026, Calendar.DECEMBER, 16, 20, 0)
        val logs = mutableListOf<AdminAuditLog>()
        // Create 185 logs spanning Today, 3 days ago, 12 days ago, and 45 days ago
        repeat(185) { i ->
            val daysAgo = when {
                i < 25 -> 0
                i < 80 -> 3
                i < 140 -> 12
                else -> 45
            }
            val ts = now - daysAgo * 24L * 3600_000L - (i * 60_000L)
            val isAdmin = (i % 10 == 0)
            val (cat, action) = when {
                isAdmin -> "ADMIN" to "BROADCAST_PUBLISHED"
                i % 4 == 0 -> "TRACING" to "BLOODLINE_TRACE_RUN"
                i % 4 == 1 -> "NODES" to "MEMBER_ADDED"
                i % 4 == 2 -> "EXPORTS" to "EXPORT_PDF_REPORT"
                else -> "ACCOUNTS" to "USER_SIGN_IN"
            }
            logs.add(
                AdminAuditLog(
                    id = "${if (isAdmin) "AUDIT" else "USER"}_${i}",
                    adminEmail = if (isAdmin) "admin@kintrace.ph" else "usr$i***@gmail.com",
                    actorType = if (isAdmin) "ADMIN" else "USER",
                    category = cat,
                    actionType = action,
                    details = "Event #$i details",
                    checkHash = "SHA256:abcd1234...ef$i",
                    timestamp = ts
                )
            )
        }

        // All 185 logs preserved (no 20 or 150 truncation)
        val all = AdminActivityLogFormatter.filterLogs(logs, nowMs = now)
        assertEquals(185, all.size)

        // Category dropdown counts sum cleanly to total
        val catCounts = AdminActivityLogFormatter.countByCategory(logs, nowMs = now)
        assertEquals(185, catCounts[AdminActivityLogFormatter.CAT_ALL])
        val sumCategories = listOf(
            AdminActivityLogFormatter.CAT_TRACING,
            AdminActivityLogFormatter.CAT_MEMBERS,
            AdminActivityLogFormatter.CAT_ACCOUNTS,
            AdminActivityLogFormatter.CAT_EXPORTS,
            AdminActivityLogFormatter.CAT_ADMIN
        ).sumOf { catCounts[it] ?: 0 }
        assertEquals(185, sumCategories)

        // Time Range dropdown counts strictly monotonic: Today <= 7d <= 30d <= All
        val timeCounts = AdminActivityLogFormatter.countByTimeRange(logs, nowMs = now)
        assertEquals(25, timeCounts[AdminActivityLogFormatter.TimeRange.TODAY_24H])
        assertEquals(80, timeCounts[AdminActivityLogFormatter.TimeRange.LAST_7_DAYS])
        assertEquals(140, timeCounts[AdminActivityLogFormatter.TimeRange.LAST_30_DAYS])
        assertEquals(185, timeCounts[AdminActivityLogFormatter.TimeRange.ALL_TIME])

        // Filtering by MEMBERS includes legacy NODES entries
        val membersOnly = AdminActivityLogFormatter.filterLogs(
            logs = logs,
            category = AdminActivityLogFormatter.CAT_MEMBERS,
            nowMs = now
        )
        assertEquals(catCounts[AdminActivityLogFormatter.CAT_MEMBERS], membersOnly.size)
        assertTrue(membersOnly.isNotEmpty())
    }

    @Test
    fun keywordSearch_matchesPlainEnglishTitleActionCodeAndMaskedEmail() {
        val now = sampleTime(2026, Calendar.DECEMBER, 16, 20, 0)
        val logs = listOf(
            AdminAuditLog(
                id = "USER_1",
                adminEmail = "ren***@gmail.com",
                actorType = "USER",
                category = "MEMBERS",
                actionType = "MEMBER_SELF_RESTORED",
                details = "User ren***@gmail.com restored 1 archived relative.",
                timestamp = now
            ),
            AdminAuditLog(
                id = "USER_2",
                adminEmail = "val***@gmail.com",
                actorType = "USER",
                category = "TRACING",
                actionType = "BLOODLINE_TRACE_RUN",
                details = "User val***@gmail.com ran Ascendant trace.",
                timestamp = now - 10_000L
            )
        )

        // Matches plain English title ("Self-Restored")
        val byPlainTitle = AdminActivityLogFormatter.filterLogs(logs, searchQuery = "Self-Restored", nowMs = now)
        assertEquals(1, byPlainTitle.size)
        assertEquals("USER_1", byPlainTitle.first().id)

        // Matches masked email ("val***")
        val byEmail = AdminActivityLogFormatter.filterLogs(logs, searchQuery = "val***", nowMs = now)
        assertEquals(1, byEmail.size)
        assertEquals("USER_2", byEmail.first().id)
    }

    @Test
    fun groupByDate_createsTodayYesterdayAndFormattedDateGroups() {
        val now = sampleTime(2026, Calendar.DECEMBER, 16, 18, 0)
        val todayTs = sampleTime(2026, Calendar.DECEMBER, 16, 10, 30)
        val yesterdayTs = sampleTime(2026, Calendar.DECEMBER, 15, 14, 15)
        val olderTs = sampleTime(2026, Calendar.NOVEMBER, 29, 9, 0)

        val logs = listOf(
            AdminAuditLog(id = "1", timestamp = todayTs),
            AdminAuditLog(id = "2", timestamp = yesterdayTs),
            AdminAuditLog(id = "3", timestamp = olderTs)
        )

        val groups = AdminActivityLogFormatter.groupByDate(logs, nowMs = now, locale = Locale.US)
        assertEquals(3, groups.size)
        assertTrue(groups[0].label.startsWith("TODAY"))
        assertTrue(groups[1].label.startsWith("YESTERDAY"))
        assertEquals("NOV 29, 2026", groups[2].label)
    }

    @Test
    fun buildSafeCsv_exportsAllRowsAndNeutralizesFormulaInjection() {
        val logs = listOf(
            AdminAuditLog(
                id = "USER_1",
                adminEmail = "ren***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_SIGN_IN",
                details = "=HYPERLINK(\"http://evil.test\")",
                checkHash = "SHA256:11223344...5566",
                timestamp = sampleTime(2026, Calendar.DECEMBER, 16, 12, 0)
            ),
            AdminAuditLog(
                id = "AUDIT_2",
                adminEmail = "admin@kintrace.ph",
                actorType = "ADMIN",
                category = "ADMIN",
                actionType = "OTA_RELEASE_DEPLOYED",
                details = "Published signed APK update.",
                checkHash = "SHA256:99887766...1122",
                timestamp = sampleTime(2026, Calendar.DECEMBER, 15, 9, 0)
            )
        )

        val csv = AdminActivityLogFormatter.buildSafeCsv(logs, Locale.US)
        val lines = csv.trim().lines()
        assertEquals(3, lines.size) // header + 2 rows
        assertEquals("Date & Time,Role,Account (Masked),Category,Activity,Details", lines[0])
        assertTrue("Formula payload must be neutralized with leading apostrophe", lines[1].contains("\"'=HYPERLINK("))
        assertTrue("Role should use clean User label", lines[1].contains(",\"User\","))
        assertTrue("Category should use plain English label", lines[1].contains(",\"Accounts\","))
        assertFalse("Raw developer ActionCode must be omitted", lines[1].contains("USER_SIGN_IN"))
        assertFalse("Internal SHA-256 hash must be omitted", lines[1].contains("SHA256:"))
        assertTrue("Admin row uses clean Admin role", lines[2].contains(",\"Admin\","))
        assertTrue(
            "Filename builder creates clean .csv filename",
            AdminActivityLogFormatter.buildCsvFileName(AdminActivityLogFormatter.CAT_ACCOUNTS, "", sampleTime(2026, Calendar.DECEMBER, 16, 21, 50), Locale.US)
                .endsWith(".csv")
        )
        assertFalse(AdminActivityLogFormatter.hasActiveFilters("ALL", "ALL", AdminActivityLogFormatter.TimeRange.ALL_TIME, ""))
        assertTrue(AdminActivityLogFormatter.hasActiveFilters("ALL", "TRACING", AdminActivityLogFormatter.TimeRange.ALL_TIME, ""))
        assertTrue(
            AdminActivityLogFormatter.hasActiveFilters(
                "ALL",
                "ALL",
                AdminActivityLogFormatter.TimeRange.ALL_TIME,
                "",
                AdminActivityLogFormatter.AccountSubFilter.CREATED
            )
        )
        assertTrue(
            AdminActivityLogFormatter.hasActiveFilters(
                "ALL",
                "ALL",
                AdminActivityLogFormatter.TimeRange.ALL_TIME,
                "",
                AdminActivityLogFormatter.AccountSubFilter.ALL,
                "Dec 12, 2026"
            )
        )
    }

    @Test
    fun mergeWithHistoricalRegistrations_deduplicatesWithin5MinAndKeepsPreAuditProfiles() {
        val dec12Time = sampleTime(2026, Calendar.DECEMBER, 12, 10, 0)
        val dec03Time = sampleTime(2026, Calendar.DECEMBER, 3, 14, 22)

        val liveAuditLogs = listOf(
            AdminAuditLog(
                id = "USER_100",
                adminEmail = "jua***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_REGISTERED",
                details = "New user account jua***@gmail.com registered.",
                timestamp = dec12Time
            ),
            AdminAuditLog(
                id = "USER_101",
                adminEmail = "jua***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_SIGN_IN",
                details = "User jua***@gmail.com signed into KinTrace.",
                timestamp = dec12Time + 120_000L
            )
        )

        val historicalProfiles = listOf(
            // Duplicate of post-Dec 11 live registration (15 seconds earlier) -> MUST be skipped
            AdminAuditLog(
                id = "PROFILE_REG_u1",
                adminEmail = "jua***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_REGISTERED",
                targetId = AdminActivityLogFormatter.TARGET_PROFILE_HISTORY,
                details = "Account jua***@gmail.com created on KinTrace (recorded from Firestore user profile).",
                timestamp = dec12Time - 15_000L
            ),
            // Pre-Dec 11 authentic registration -> MUST be preserved
            AdminAuditLog(
                id = "PROFILE_REG_u2",
                adminEmail = "mar***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_REGISTERED",
                targetId = AdminActivityLogFormatter.TARGET_PROFILE_HISTORY,
                details = "Account mar***@gmail.com created on KinTrace (recorded from Firestore user profile).",
                timestamp = dec03Time
            ),
            // Legacy profile with missing timestamp (0L) -> MUST be preserved honestly as Earlier Registration
            AdminAuditLog(
                id = "PROFILE_REG_u3",
                adminEmail = "old***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_REGISTERED",
                targetId = AdminActivityLogFormatter.TARGET_PROFILE_HISTORY,
                details = "Account old***@gmail.com created on KinTrace (recorded from Firestore user profile).",
                timestamp = 0L
            ),
            // Super admin email -> MUST be excluded
            AdminAuditLog(
                id = "PROFILE_REG_admin",
                adminEmail = "admin@kintrace.ph",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_REGISTERED",
                targetId = AdminActivityLogFormatter.TARGET_PROFILE_HISTORY,
                details = "Admin profile.",
                timestamp = dec03Time
            )
        )

        val merged = AdminActivityLogFormatter.mergeWithHistoricalRegistrations(liveAuditLogs, historicalProfiles)
        // Expected: 2 live logs + 2 unique historical profiles = 4 (duplicate jua*** and admin excluded)
        assertEquals(4, merged.size)
        assertEquals("USER_101", merged[0].id) // newest first
        assertEquals("USER_100", merged[1].id)
        assertEquals("PROFILE_REG_u2", merged[2].id)
        assertEquals("PROFILE_REG_u3", merged[3].id)
        assertTrue(AdminActivityLogFormatter.isProfileHistoryRecord(merged[2]))
        assertFalse(AdminActivityLogFormatter.isProfileHistoryRecord(merged[1]))

        // Verify clean 6-column CSV preserves Earlier Registration cleanly without raw hashes
        val csv = AdminActivityLogFormatter.buildSafeCsv(merged, Locale.US)
        assertTrue(csv.contains(AdminActivityLogFormatter.DATE_KEY_EARLIER))
        assertTrue(csv.contains("\"Account Registered\""))
        assertFalse(csv.contains("SHA256:"))
    }

    @Test
    fun accountSubFilters_dateSummary_andZeroTimestampSafety_workConsistently() {
        val now = sampleTime(2026, Calendar.DECEMBER, 16, 20, 0)
        val dec12 = sampleTime(2026, Calendar.DECEMBER, 12, 11, 30)
        val dec03 = sampleTime(2026, Calendar.DECEMBER, 3, 9, 15)

        val logs = listOf(
            AdminAuditLog(
                id = "L1",
                adminEmail = "ana***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_REGISTERED",
                timestamp = dec12
            ),
            AdminAuditLog(
                id = "L2",
                adminEmail = "ana***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_SIGN_IN",
                timestamp = dec12 + 300_000L
            ),
            AdminAuditLog(
                id = "L3",
                adminEmail = "ana***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "PASSWORD_RESET_SENT",
                timestamp = dec12 + 600_000L
            ),
            AdminAuditLog(
                id = "H1",
                adminEmail = "old***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_REGISTERED",
                targetId = AdminActivityLogFormatter.TARGET_PROFILE_HISTORY,
                timestamp = dec03
            ),
            AdminAuditLog(
                id = "H0",
                adminEmail = "leg***@gmail.com",
                actorType = "USER",
                category = "ACCOUNTS",
                actionType = "USER_REGISTERED",
                targetId = AdminActivityLogFormatter.TARGET_PROFILE_HISTORY,
                timestamp = 0L
            )
        )

        // Sign-In uses dedicated sky-blue SIGN_IN semantic tone
        assertEquals(AdminActivityLogFormatter.SemanticTone.SIGN_IN, AdminActivityLogFormatter.describe(logs[1]).tone)

        // Account sub-filter counts
        val subCounts = AdminActivityLogFormatter.countAccountSubFilters(logs, nowMs = now, locale = Locale.US)
        assertEquals(5, subCounts[AdminActivityLogFormatter.AccountSubFilter.ALL])
        assertEquals(3, subCounts[AdminActivityLogFormatter.AccountSubFilter.CREATED])
        assertEquals(1, subCounts[AdminActivityLogFormatter.AccountSubFilter.SIGN_IN])
        assertEquals(1, subCounts[AdminActivityLogFormatter.AccountSubFilter.SECURITY])

        // Zero-timestamp record is safely excluded from Last 7 Days / 30 Days, included in All Time
        val last7 = AdminActivityLogFormatter.filterLogs(
            logs = logs,
            timeRange = AdminActivityLogFormatter.TimeRange.LAST_7_DAYS,
            nowMs = now,
            locale = Locale.US
        )
        assertEquals(3, last7.size)
        assertFalse(last7.any { it.id == "H0" })

        // Zero-timestamp formatting & grouping
        assertEquals(AdminActivityLogFormatter.DATE_KEY_EARLIER, AdminActivityLogFormatter.formatDateKey(0L, Locale.US))
        assertEquals(AdminActivityLogFormatter.DATE_KEY_EARLIER, AdminActivityLogFormatter.formatCardDateTime(0L, Locale.US))
        assertEquals("EARLIER REGISTRATION", AdminActivityLogFormatter.formatDayHeader(0L, now, Locale.US))

        // Account Date Summary aggregates Created, Sign-Ins, and Historical counts accurately
        val summary = AdminActivityLogFormatter.buildAccountDateSummary(logs, Locale.US)
        assertEquals(3, summary.size)
        assertEquals("Dec 12, 2026", summary[0].dateKey)
        assertEquals(1, summary[0].createdCount)
        assertEquals(1, summary[0].signInCount)
        assertEquals(0, summary[0].historicalCount)

        assertEquals("Dec 3, 2026", summary[1].dateKey)
        assertEquals(1, summary[1].createdCount)
        assertEquals(0, summary[1].signInCount)
        assertEquals(1, summary[1].historicalCount)

        assertEquals(AdminActivityLogFormatter.DATE_KEY_EARLIER, summary[2].dateKey)
        assertEquals(1, summary[2].createdCount)
        assertEquals(1, summary[2].historicalCount)

        // Exact date drill-down returns only that day's account entries
        val dec12Only = AdminActivityLogFormatter.filterLogs(
            logs = logs,
            category = AdminActivityLogFormatter.CAT_ACCOUNTS,
            specificDateKey = "Dec 12, 2026",
            nowMs = now,
            locale = Locale.US
        )
        assertEquals(3, dec12Only.size)
    }
}
