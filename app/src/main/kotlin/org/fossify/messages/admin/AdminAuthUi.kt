package org.fossify.messages.admin

import android.app.Activity
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R

/** Prompts for the fleet IT password before a privileged UI action is exposed or run. */
object AdminAuthUi {
    private const val MAX_ATTEMPTS = 3
    private const val BACKOFF_MILLIS = 5_000L
    private var failures = 0
    private var retryAtMillis = 0L

    fun require(activity: Activity, onAuthorized: () -> Unit) {
        if (AdminSession.isUnlocked()) {
            onAuthorized()
            return
        }
        if (System.currentTimeMillis() < retryAtMillis) {
            Toast.makeText(activity, R.string.it_access_too_many_attempts, Toast.LENGTH_SHORT).show()
            return
        }

        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = activity.getString(R.string.it_access_password_hint)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.it_access_title)
            .setView(input)
            .setCancelable(true)
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val password = input.text.toString().toCharArray()
                input.text?.clear()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                ensureBackgroundThread {
                    val authorized = AdminSession.unlock(password)
                    activity.runOnUiThread {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        if (authorized) {
                            failures = 0
                            retryAtMillis = 0L
                            dialog.dismiss()
                            onAuthorized()
                        } else {
                            failures++
                            if (failures >= MAX_ATTEMPTS) {
                                failures = 0
                                retryAtMillis = System.currentTimeMillis() + BACKOFF_MILLIS
                                Toast.makeText(
                                    activity, R.string.it_access_too_many_attempts, Toast.LENGTH_SHORT
                                ).show()
                                dialog.dismiss()
                            } else {
                                input.error = activity.getString(R.string.it_access_wrong_password)
                            }
                        }
                    }
                }
            }
        }
        dialog.show()
    }
}
