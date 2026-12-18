package org.fossify.messages.admin

/**
 * Holds the current IT authorization as a short-lived opaque token. The token
 * expires automatically and is cleared when the IT surface is left. Callers
 * must re-validate at each privileged operation; there is no permanent
 * process-global "unlocked" flag.
 */
object AdminSession {
    @Volatile private var current: AdminToken? = null

    fun currentToken(): AdminToken? {
        val token = current ?: return null
        if (!AdminAuth.instance.isValid(token)) {
            current = null
            return null
        }
        return token
    }

    fun isUnlocked(): Boolean = currentToken() != null

    fun unlock(password: CharArray): Boolean {
        val token = AdminAuth.instance.authenticate(password) ?: run {
            Diagnostics.record("it_unlock_denied")
            return false
        }
        current = token
        Diagnostics.record("it_unlock_granted")
        return true
    }

    fun lock() {
        current = null
        Diagnostics.record("it_lock")
    }
}
