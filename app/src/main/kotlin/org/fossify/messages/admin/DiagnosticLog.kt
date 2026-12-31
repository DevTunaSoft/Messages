package org.fossify.messages.admin

/**
 * Bounded in-memory event log. Field values are restricted to short, safe
 * tokens so message bodies, attachment paths and phone numbers can never be
 * persisted through this API. Redaction is defense in depth.
 */
data class DiagnosticEntry(
    val timestampMillis: Long,
    val event: String,
    val fields: Map<String, String>,
)

class DiagnosticLog(private val capacity: Int = MAX_ENTRIES) {
    private val entries = ArrayDeque<DiagnosticEntry>()
    private val lock = Any()

    fun record(
        event: String,
        fields: Map<String, String> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val safeEvent = sanitize(event, MAX_KEY_LENGTH)
        val safeFields = fields.entries
            .sortedBy { it.key }
            .associate { sanitize(it.key, MAX_KEY_LENGTH) to sanitize(it.value, MAX_FIELD_LENGTH) }
        val entry = DiagnosticEntry(nowMillis, safeEvent, safeFields)
        return synchronized(lock) {
            entries.addLast(entry)
            while (entries.size > capacity) entries.removeFirst()
            serializeEntry(entry)
        }
    }

    fun snapshot(): List<DiagnosticEntry> = synchronized(lock) { entries.toList() }

    fun clear() = synchronized(lock) {
        entries.clear()
    }

    fun serialize(): String = snapshot().joinToString("\n") { serializeEntry(it) }

    private fun serializeEntry(entry: DiagnosticEntry): String = buildString {
        append(entry.timestampMillis).append('|').append(entry.event)
        entry.fields.entries.sortedBy { it.key }.forEach { (key, value) ->
            append('|').append(key).append('=').append(value)
        }
    }

    companion object {
        const val MAX_ENTRIES = 500
        const val MAX_FIELD_LENGTH = 120
        const val MAX_KEY_LENGTH = 40

        private val SAFE_TOKEN = Regex("[A-Za-z0-9_.:\\-\\[\\]]{1,120}")
        private const val PHONE_MIN_DIGITS = 7
        private val PHONE = Regex("(?:\\+)?(?:[0-9][ .()\\-]*){7,15}")
        private val URI = Regex("(?:content|file|https?)://[^\\s,|]+|(?:/[A-Za-z0-9._~/+@%\\-]+)+")

        /** Defense-in-depth redaction; the field token filter below is the real guard. */
        fun redact(value: String): String {
            val withoutUris = value.replace(URI, "[path]")
            return withoutUris.replace(PHONE) { match ->
                if (match.value.count { it.isDigit() } >= PHONE_MIN_DIGITS) "[number]" else match.value
            }
        }

        private fun sanitize(value: String, maxLength: Int): String {
            val redacted = redact(value).take(maxLength)
            return if (SAFE_TOKEN.matches(redacted)) redacted else "[redacted]"
        }
    }
}
