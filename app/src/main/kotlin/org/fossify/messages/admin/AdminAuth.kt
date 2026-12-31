package org.fossify.messages.admin

import org.fossify.messages.BuildConfig
import java.util.UUID

/**
 * An opaque, time-bounded authorization result. Privileged callers must hold a
 * live token; there is no process-global "unlocked" boolean that stays true.
 */
class AdminToken internal constructor(
    val id: String,
    val expiresAtMillis: Long,
    private val clock: () -> Long,
) {
    fun isValid(nowMillis: Long = clock()): Boolean = nowMillis < expiresAtMillis
}

class AdminAuth(
    private val config: VerifierConfig,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sessionTimeoutMillis: Long = DEFAULT_SESSION_TIMEOUT_MILLIS,
) {
    fun authenticate(password: CharArray): AdminToken? {
        if (!Verifier.matches(password, config)) return null
        return AdminToken(UUID.randomUUID().toString(), clock() + sessionTimeoutMillis, clock)
    }

    fun isValid(token: AdminToken?): Boolean = token?.isValid(clock()) == true

    companion object {
        const val DEFAULT_SESSION_TIMEOUT_MILLIS = 180_000L

        /** Production instance; parameters are generated at build time. */
        val instance: AdminAuth by lazy {
            AdminAuth(
                VerifierConfig(
                    configured = BuildConfig.ADMIN_VERIFIER_CONFIGURED,
                    saltHex = BuildConfig.ADMIN_VERIFIER_SALT,
                    hashHex = BuildConfig.ADMIN_VERIFIER_HASH,
                    iterations = BuildConfig.ADMIN_VERIFIER_ITERATIONS,
                ),
            )
        }
    }
}
