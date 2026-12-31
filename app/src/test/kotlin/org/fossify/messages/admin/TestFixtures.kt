package org.fossify.messages.admin

/** Test-only fixtures. Never use the fleet password in tests or fixtures. */
internal object TestFixtures {
    val salt = ByteArray(16) { (it + 1).toByte() }

    fun configFor(password: String, iterations: Int = 1000): VerifierConfig {
        val hash = Verifier.derive(password.toCharArray(), salt, iterations)
        return VerifierConfig(
            configured = true,
            saltHex = Verifier.hex(salt),
            hashHex = Verifier.hex(hash),
            iterations = iterations,
        )
    }
}
