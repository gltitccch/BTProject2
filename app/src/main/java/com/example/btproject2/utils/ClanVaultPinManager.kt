package com.example.btproject2.utils

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Security engine for the Owner's 4-Digit Security PIN, Secret Recovery Question,
 * brute-force lockout protection, and 30-day recovery window math.
 *
 * Uses one-way salted SHA-256 hashing so neither the PIN nor the recovery answer
 * is ever stored in readable text locally or in Cloud Firestore.
 */
object ClanVaultPinManager {

    const val MAX_FAILED_ATTEMPTS = 5
    const val LOCKOUT_DURATION_MS = 15L * 60L * 1000L
    const val RECOVERY_WINDOW_DAYS = 30L
    const val RECOVERY_WINDOW_MS = RECOVERY_WINDOW_DAYS * 24L * 60L * 60L * 1000L

    private const val PREFS_NAME = "kintrace_vault_pin_lockout"
    private const val KEY_FAILED_COUNT_PREFIX = "failed_count_"
    private const val KEY_LOCKED_UNTIL_PREFIX = "locked_until_"

    val WEAK_PINS: Set<String> = setOf(
        "0000", "1111", "2222", "3333", "4444",
        "5555", "6666", "7777", "8888", "9999",
        "1234", "4321", "1122", "2024", "2025", "2026"
    )

    val RECOVERY_QUESTIONS: List<String> = listOf(
        "What town or city were you born in?",
        "What was your childhood nickname?",
        "What is your favorite family dish?"
    )

    /**
     * Returns true if [pin] is malformed, non-numeric, or easily guessed.
     */
    fun isWeakPin(pin: String): Boolean {
        val clean = pin.trim()
        if (clean.length != 4 || !clean.all { it.isDigit() }) return true
        if (clean in WEAK_PINS) return true
        // Also reject ascending/descending runs like 2345, 3456, 6543, 9876
        val d = clean.map { it.digitToInt() }
        val isAscendingRun = (0..2).all { d[it + 1] - d[it] == 1 }
        val isDescendingRun = (0..2).all { d[it] - d[it + 1] == 1 }
        return isAscendingRun || isDescendingRun
    }

    /**
     * Validates a newly chosen 4-digit PIN and returns a plain-English error or null when valid.
     */
    fun validateNewPin(pin: String): String? {
        val clean = pin.trim()
        if (clean.length != 4 || !clean.all { it.isDigit() }) {
            return "Please enter a 4-digit number."
        }
        if (isWeakPin(clean)) {
            return "Choose a less predictable 4-digit PIN."
        }
        return null
    }

    /**
     * Generates a random 16-byte cryptographic salt encoded as lowercase hex.
     */
    fun generateSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Hashes [raw] (trimmed and lowercased so recovery answers match case-insensitively)
     * combined with [salt] via SHA-256.
     */
    fun hashSecret(raw: String, salt: String): String {
        val normalized = "${salt.trim()}:${raw.trim().lowercase()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Verifies a 4-digit PIN against [storedHash] and [storedSalt].
     */
    fun verifyPin(pin: String, storedHash: String, storedSalt: String): Boolean {
        val clean = pin.trim()
        if (clean.length != 4 || storedHash.isBlank() || storedSalt.isBlank()) return false
        val candidate = hashSecret(clean, storedSalt)
        return MessageDigest.isEqual(
            candidate.toByteArray(Charsets.UTF_8),
            storedHash.trim().toByteArray(Charsets.UTF_8)
        )
    }

    /**
     * Verifies a secret recovery answer (case-insensitive, whitespace-trimmed) against [storedHash].
     */
    fun verifyRecoveryAnswer(answer: String, storedHash: String, storedSalt: String): Boolean {
        val clean = answer.trim()
        if (clean.isEmpty() || storedHash.isBlank() || storedSalt.isBlank()) return false
        val candidate = hashSecret(clean, storedSalt)
        return MessageDigest.isEqual(
            candidate.toByteArray(Charsets.UTF_8),
            storedHash.trim().toByteArray(Charsets.UTF_8)
        )
    }

    /**
     * Returns whole days remaining (1..30) before permanent removal, or 0 once expired.
     */
    fun daysRemainingInRecovery(purgeAfterMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        if (purgeAfterMs <= 0L) return 0
        val remainingMs = purgeAfterMs - nowMs
        if (remainingMs <= 0L) return 0
        val dayMs = 24L * 60L * 60L * 1000L
        val days = ((remainingMs + dayMs - 1L) / dayMs).toInt()
        return days.coerceIn(1, RECOVERY_WINDOW_DAYS.toInt())
    }

    /**
     * Returns true when the 30-day safety window has elapsed and automated cleanup may run.
     */
    fun isExpiredForPurge(purgeAfterMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        return purgeAfterMs > 0L && nowMs >= purgeAfterMs
    }

    fun getLockoutRemainingMs(
        context: Context,
        userId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        if (userId.isBlank()) return 0L
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lockedUntil = prefs.getLong(KEY_LOCKED_UNTIL_PREFIX + userId, 0L)
        if (lockedUntil <= nowMs) {
            if (lockedUntil > 0L) {
                prefs.edit()
                    .remove(KEY_LOCKED_UNTIL_PREFIX + userId)
                    .remove(KEY_FAILED_COUNT_PREFIX + userId)
                    .apply()
            }
            return 0L
        }
        return lockedUntil - nowMs
    }

    /**
     * Increments the failed attempt counter and returns remaining attempts before lockout (0..5).
     */
    fun recordFailedAttempt(
        context: Context,
        userId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        if (userId.isBlank()) return MAX_FAILED_ATTEMPTS
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextCount = prefs.getInt(KEY_FAILED_COUNT_PREFIX + userId, 0) + 1
        val editor = prefs.edit().putInt(KEY_FAILED_COUNT_PREFIX + userId, nextCount)
        if (nextCount >= MAX_FAILED_ATTEMPTS) {
            editor.putLong(KEY_LOCKED_UNTIL_PREFIX + userId, nowMs + LOCKOUT_DURATION_MS)
        }
        editor.apply()
        return (MAX_FAILED_ATTEMPTS - nextCount).coerceAtLeast(0)
    }

    fun clearFailedAttempts(context: Context, userId: String) {
        if (userId.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(KEY_FAILED_COUNT_PREFIX + userId)
            .remove(KEY_LOCKED_UNTIL_PREFIX + userId)
            .apply()
    }
}
