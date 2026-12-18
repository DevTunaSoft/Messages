package org.fossify.messages.admin

/**
 * One place for the retention/delete rule: crew deletion is always denied;
 * only a live IT token permits a deletion. Every decision is reported so it
 * can be audited without recording message content.
 */
class DeletionPolicy(
    private val auth: AdminAuth,
    private val onDecision: (allowed: Boolean, operation: String) -> Unit = { _, _ -> Unit },
) {
    fun canDelete(token: AdminToken?): Boolean = auth.isValid(token)

    fun requireDeletionAllowed(token: AdminToken?, operation: String): Boolean {
        val allowed = canDelete(token)
        onDecision(allowed, operation)
        return allowed
    }

    companion object {
        val instance: DeletionPolicy by lazy {
            DeletionPolicy(AdminAuth.instance) { allowed, operation ->
                Diagnostics.record(
                    event = if (allowed) "it_delete_granted" else "delete_denied",
                    fields = mapOf("operation" to operation),
                )
            }
        }
    }
}
