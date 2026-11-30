package com.example.btproject2.utils

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * 4-Layer Email Verification Engine for KinTrace Account Creation:
 * 1. Syntax & format check
 * 2. Smart typo detection with 1-tap fix suggestion
 * 3. Disposable / burner domain blocker
 * 4. Live mail-server (DNS MX) existence check with short in-memory caching
 */
object EmailDeliverabilityVerifier {

    enum class EmailCheckStatus {
        EMPTY,
        INVALID_FORMAT,
        TYPO_SUGGESTED,
        DISPOSABLE_BLOCKED,
        MAIL_SERVER_NOT_FOUND,
        VERIFIED,
        OFFLINE_FALLBACK_ALLOWED
    }

    enum class MxLookupOutcome {
        HAS_MAIL_SERVER,
        NO_MAIL_SERVER,
        NETWORK_ERROR
    }

    data class EmailVerificationResult(
        val normalizedEmail: String,
        val status: EmailCheckStatus,
        val message: String,
        val suggestedEmail: String? = null
    ) {
        val allowsContinuation: Boolean
            get() = status == EmailCheckStatus.VERIFIED ||
                status == EmailCheckStatus.OFFLINE_FALLBACK_ALLOWED
    }

    fun interface DnsMxResolver {
        fun lookupMx(domain: String): MxLookupOutcome
    }

    private const val CONNECT_TIMEOUT_MS = 3500
    private const val READ_TIMEOUT_MS = 3500
    private const val MAX_CACHE_SIZE = 200

    private val mxCache = ConcurrentHashMap<String, MxLookupOutcome>()
    private val backgroundExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "KinTraceEmailMxLookup").apply { isDaemon = true }
    }

    private val STATUS_REGEX = Regex("\"Status\"\\s*:\\s*(\\d+)")
    private val ANSWER_ARRAY_REGEX = Regex("\"Answer\"\\s*:\\s*\\[([\\s\\S]*?)\\]")
    private val TYPE_MX_REGEX = Regex("\"type\"\\s*:\\s*15\\b")
    private val DATA_FIELD_REGEX = Regex("\"data\"\\s*:\\s*\"([^\"]*)\"")

    val DefaultDnsMxResolver = DnsMxResolver { domain ->
        val cleanDomain = domain.trim().lowercase()
        if (cleanDomain.isEmpty()) return@DnsMxResolver MxLookupOutcome.NO_MAIL_SERVER

        mxCache[cleanDomain]?.let { return@DnsMxResolver it }

        val encoded = URLEncoder.encode(cleanDomain, "UTF-8")
        val endpoints = listOf(
            "https://dns.google/resolve?name=$encoded&type=MX",
            "https://cloudflare-dns.com/dns-query?name=$encoded&type=MX"
        )

        for (endpoint in endpoints) {
            val outcome = queryEndpoint(endpoint)
            if (outcome != MxLookupOutcome.NETWORK_ERROR) {
                if (mxCache.size >= MAX_CACHE_SIZE) {
                    mxCache.clear()
                }
                mxCache[cleanDomain] = outcome
                return@DnsMxResolver outcome
            }
        }
        MxLookupOutcome.NETWORK_ERROR
    }

    private fun queryEndpoint(urlString: String): MxLookupOutcome {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(urlString)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/dns-json")
            }
            if (connection.responseCode !in 200..299) {
                return MxLookupOutcome.NETWORK_ERROR
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parseDnsOverHttpsMxJson(body)
        } catch (_: Exception) {
            MxLookupOutcome.NETWORK_ERROR
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Pure-Kotlin parser for DNS-over-HTTPS JSON responses (no Android org.json stubs required).
     */
    fun parseDnsOverHttpsMxJson(json: String): MxLookupOutcome {
        val statusMatch = STATUS_REGEX.find(json) ?: return MxLookupOutcome.NETWORK_ERROR
        val statusCode = statusMatch.groupValues[1].toIntOrNull() ?: return MxLookupOutcome.NETWORK_ERROR

        // DNS RCODE 3 = NXDOMAIN (domain does not exist at all)
        if (statusCode == 3) {
            return MxLookupOutcome.NO_MAIL_SERVER
        }
        if (statusCode != 0) {
            return MxLookupOutcome.NO_MAIL_SERVER
        }

        val answerMatch = ANSWER_ARRAY_REGEX.find(json) ?: return MxLookupOutcome.NO_MAIL_SERVER
        val answerBody = answerMatch.groupValues[1]
        if (!TYPE_MX_REGEX.containsMatchIn(answerBody)) {
            return MxLookupOutcome.NO_MAIL_SERVER
        }

        val dataValues = DATA_FIELD_REGEX.findAll(answerBody)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .toList()

        // RFC 7505 null-MX ("0 .") explicitly signals that the domain accepts zero email
        val hasUsableMx = if (dataValues.isEmpty()) {
            true
        } else {
            dataValues.any { value ->
                val normalized = value.replace("\\s+".toRegex(), " ")
                normalized != "0 ." && normalized != "0."
            }
        }
        return if (hasUsableMx) {
            MxLookupOutcome.HAS_MAIL_SERVER
        } else {
            MxLookupOutcome.NO_MAIL_SERVER
        }
    }

    /**
     * Runs the complete 4-layer verification pipeline synchronously on the caller thread.
     */
    fun verifySync(
        email: String,
        resolver: DnsMxResolver = DefaultDnsMxResolver
    ): EmailVerificationResult {
        val normalized = email.trim().lowercase()
        if (normalized.isEmpty()) {
            return EmailVerificationResult(
                normalizedEmail = "",
                status = EmailCheckStatus.EMPTY,
                message = "Please enter your email address."
            )
        }

        val validation = RegistrationValidator.validateEmail(normalized)
        if (validation is RegistrationValidator.FieldResult.Invalid) {
            val isDisposable = validation.errorMessage.contains("Disposable", ignoreCase = true)
            if (isDisposable) {
                val domain = normalized.substringAfter("@")
                return EmailVerificationResult(
                    normalizedEmail = normalized,
                    status = EmailCheckStatus.DISPOSABLE_BLOCKED,
                    message = "Temporary or burner inbox ($domain) is not allowed for family records."
                )
            }
            return EmailVerificationResult(
                normalizedEmail = normalized,
                status = EmailCheckStatus.INVALID_FORMAT,
                message = validation.errorMessage
            )
        }

        val suggestion = RegistrationValidator.suggestEmailTypoCorrection(normalized)
        if (suggestion != null) {
            return EmailVerificationResult(
                normalizedEmail = normalized,
                status = EmailCheckStatus.TYPO_SUGGESTED,
                message = "Did you mean $suggestion?",
                suggestedEmail = suggestion
            )
        }

        val domain = normalized.substringAfter("@")
        if (RegistrationValidator.isDisposableDomain(domain)) {
            return EmailVerificationResult(
                normalizedEmail = normalized,
                status = EmailCheckStatus.DISPOSABLE_BLOCKED,
                message = "Temporary or burner inbox ($domain) is not allowed for family records."
            )
        }

        return when (resolver.lookupMx(domain)) {
            MxLookupOutcome.HAS_MAIL_SERVER -> EmailVerificationResult(
                normalizedEmail = normalized,
                status = EmailCheckStatus.VERIFIED,
                message = "Mail server verified for $domain — ready for activation link."
            )
            MxLookupOutcome.NO_MAIL_SERVER -> EmailVerificationResult(
                normalizedEmail = normalized,
                status = EmailCheckStatus.MAIL_SERVER_NOT_FOUND,
                message = "No active mail server found for $domain. Check spelling or use a real email provider."
            )
            MxLookupOutcome.NETWORK_ERROR -> EmailVerificationResult(
                normalizedEmail = normalized,
                status = EmailCheckStatus.OFFLINE_FALLBACK_ALLOWED,
                message = "Email format verified (could not reach DNS — full check completes via verification link)."
            )
        }
    }

    /**
     * Runs [verifySync] asynchronously on a dedicated daemon worker thread.
     */
    fun verifyAsync(
        email: String,
        resolver: DnsMxResolver = DefaultDnsMxResolver,
        onResult: (EmailVerificationResult) -> Unit
    ) {
        backgroundExecutor.execute {
            val result = verifySync(email, resolver)
            onResult(result)
        }
    }

    internal fun clearCacheForTesting() {
        mxCache.clear()
    }
}
