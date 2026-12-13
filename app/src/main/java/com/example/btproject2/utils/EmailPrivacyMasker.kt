package com.example.btproject2.utils

/**
 * Single source of truth for privacy-safe email masking and friendly auth error copy
 * across password reset, email verification, and account recovery notifications (RA 10173).
 */
object EmailPrivacyMasker {

    /**
     * Masks the local part of an email address, showing only the first character
     * followed by "***" and the domain (e.g., "juan.delacruz@gmail.com" -> "j***@gmail.com").
     */
    fun mask(email: String?): String {
        val clean = email?.trim().orEmpty()
        if (clean.isBlank()) return "your email"
        val atIndex = clean.indexOf('@')
        if (atIndex <= 0 || atIndex >= clean.length - 1) return "your email"
        val firstChar = clean[0]
        val domain = clean.substring(atIndex)
        return "$firstChar***$domain"
    }

    /**
     * Validates an in-app password change before calling Firebase Auth.
     * Enforces current password entry, PasswordSecurityPolicy strength,
     * password-reuse prevention (TC-005), and confirmation matching.
     */
    fun validatePasswordChange(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String
    ): String? {
        if (currentPassword.isBlank()) {
            return "Please enter your current password to verify your identity."
        }
        val strength = PasswordSecurityPolicy.validate(newPassword)
        if (strength is RegistrationValidator.FieldResult.Invalid) {
            return strength.errorMessage
        }
        if (newPassword == currentPassword) {
            return "New password cannot be the same as your current password."
        }
        if (newPassword != confirmPassword) {
            return "New passwords do not match."
        }
        return null
    }

    /**
     * Translates raw Firebase Auth exceptions or error messages into clear, understandable user copy.
     */
    fun friendlyReauthError(err: Exception?): String = friendlyReauthError(err?.message)

    fun friendlyReauthError(rawMessage: String?): String {
        val raw = rawMessage.orEmpty().lowercase()
        return when {
            raw.contains("credential is incorrect") ||
                raw.contains("wrong-password") ||
                raw.contains("invalid_login_credentials") ||
                raw.contains("invalid credential") ||
                raw.contains("password is invalid") ->
                "Current password is incorrect. Please try again."
            raw.contains("too-many-requests") || raw.contains("blocked all requests") ->
                "Too many attempts. Please wait a few minutes and try again."
            raw.contains("network") ->
                "Network error. Please check your internet connection and try again."
            else ->
                "Could not verify your current password. Please check it and try again."
        }
    }
}
