package org.fossify.messages.admin

import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Salt + verifier + KDF parameters embedded at build time (never the password). */
data class VerifierConfig(
    val configured: Boolean,
    val saltHex: String,
    val hashHex: String,
    val iterations: Int,
)

object Verifier {
    private const val KEY_LENGTH_BITS = 256
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val HEX_RADIX = 16
    private const val HEX_NIBBLE_BITS = 4
    private const val HEX_PAIR = 2
    private const val HEX_LOW_OFFSET = 1

    fun derive(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun unhex(value: String): ByteArray {
        require(value.length % HEX_PAIR == 0) { "Hex string must have an even length" }
        return ByteArray(value.length / HEX_PAIR) { i ->
            val high = Character.digit(value[i * HEX_PAIR], HEX_RADIX)
            val low = Character.digit(value[i * HEX_PAIR + HEX_LOW_OFFSET], HEX_RADIX)
            ((high shl HEX_NIBBLE_BITS) or low).toByte()
        }
    }

    /** Constant-time comparison; a missing or unconfigured verifier never matches. */
    fun matches(password: CharArray, config: VerifierConfig): Boolean {
        if (!config.configured) return false
        val salt = runCatching { unhex(config.saltHex) }.getOrNull() ?: return false
        val expected = runCatching { unhex(config.hashHex) }.getOrNull() ?: return false
        if (expected.isEmpty()) return false
        return MessageDigest.isEqual(expected, derive(password, salt, config.iterations))
    }
}
