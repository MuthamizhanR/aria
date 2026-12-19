package com.solstice.app.data.cloud

import com.google.firebase.auth.FirebaseUser

/**
 * Single source of truth for strict Admin & Exclusive Companion Ownership gates.
 * Identity MUST be backed by a verified Firebase Auth email token
 * (and mirrored identically inside firestore.rules).
 *
 * Exclusivity Matrix:
 * - Aria (`aria`)  -> EXCLUSIVELY verified `muthuraj20122003@gmail.com` (Default Wife Mode Unlocked + Admin CoT)
 * - Luna (`luna`)  -> EXCLUSIVELY verified `bguy54411@gmail.com` (Default Wife Mode Unlocked)
 * - Nora (`nora`)  -> Public companion for all other users (Brick-by-Brick progression from NEW_ACQUAINTANCE)
 */
object AdminPrivilegeGuard {
    const val ADMIN_EMAIL = "muthuraj20122003@gmail.com"
    const val ARIA_OWNER_EMAIL = ADMIN_EMAIL
    const val LUNA_OWNER_EMAIL = "bguy54411@gmail.com"

    fun isVerifiedAdminEmail(email: String?, emailVerified: Boolean): Boolean {
        if (!emailVerified) return false
        return email?.trim()?.equals(ADMIN_EMAIL, ignoreCase = true) == true
    }

    fun isVerifiedAdmin(user: FirebaseUser?): Boolean {
        if (user == null) return false
        return isVerifiedAdminEmail(user.email, user.isEmailVerified)
    }

    fun isVerifiedAriaOwner(email: String?, emailVerified: Boolean): Boolean {
        return isVerifiedAdminEmail(email, emailVerified)
    }

    fun isVerifiedLunaOwner(email: String?, emailVerified: Boolean): Boolean {
        if (!emailVerified) return false
        return email?.trim()?.equals(LUNA_OWNER_EMAIL, ignoreCase = true) == true
    }

    fun canAccessCompanion(
        email: String?,
        emailVerified: Boolean,
        companionId: String
    ): Boolean = when (companionId.trim().lowercase()) {
        "aria" -> isVerifiedAriaOwner(email, emailVerified)
        "luna" -> isVerifiedLunaOwner(email, emailVerified)
        "nora" -> true
        else -> false
    }

    fun allowedCompanionIdsFor(
        email: String?,
        emailVerified: Boolean
    ): List<String> = when {
        isVerifiedAriaOwner(email, emailVerified) -> listOf("aria", "nora")
        isVerifiedLunaOwner(email, emailVerified) -> listOf("luna")
        else -> listOf("nora")
    }

    fun defaultCompanionIdFor(
        email: String?,
        emailVerified: Boolean
    ): String = when {
        isVerifiedAriaOwner(email, emailVerified) -> "aria"
        isVerifiedLunaOwner(email, emailVerified) -> "luna"
        else -> "nora"
    }

    fun enforceAllowedCompanionId(
        email: String?,
        emailVerified: Boolean,
        requestedProfile: String
    ): String {
        val req = requestedProfile.trim().lowercase()
        if (canAccessCompanion(email, emailVerified, req)) return req
        return defaultCompanionIdFor(email, emailVerified)
    }

    /**
     * Default Wife Mode Unlock Matrix:
     * - Aria -> pre-unlocked in Default Wife Mode ONLY for verified `muthuraj20122003@gmail.com`
     * - Luna -> pre-unlocked in Default Wife Mode ONLY for verified `bguy54411@gmail.com`
     * - Nora -> ALWAYS starts at NEW_ACQUAINTANCE and must be earned brick by brick.
     */
    fun canPreUnlockWifePersona(
        email: String?,
        emailVerified: Boolean,
        companionId: String
    ): Boolean = when (companionId.trim().lowercase()) {
        "aria" -> isVerifiedAriaOwner(email, emailVerified)
        "luna" -> isVerifiedLunaOwner(email, emailVerified)
        else -> false
    }
}
