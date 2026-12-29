package org.fossify.messages.activities

import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import androidx.core.content.FileProvider
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.R
import org.fossify.messages.admin.AdminAuthUi
import org.fossify.messages.admin.AdminSession
import org.fossify.messages.admin.Diagnostics
import org.fossify.messages.archive.ArchivedMessage
import org.fossify.messages.archive.ArchiveExporter
import org.fossify.messages.archive.MessageArchive

/** Read-only browsing plus IT-authenticated export and deletion of the private archive. */
class ArchiveActivity : SimpleActivity() {
    private lateinit var records: List<ArchivedMessage>
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var listView: ListView
    private lateinit var searchField: EditText
    private lateinit var emptyLabel: TextView
    private lateinit var failureLabel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_archive)
        records = emptyList()
        listView = findViewById(R.id.archiveList)
        searchField = findViewById(R.id.archiveSearch)
        emptyLabel = findViewById(R.id.archiveEmpty)
        failureLabel = findViewById(R.id.archiveFailures)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, mutableListOf<String>())
        listView.adapter = adapter

        findViewById<Button>(R.id.archiveSearchButton).setOnClickListener { load() }
        findViewById<Button>(R.id.archiveExport).setOnClickListener { exportSelected() }
        findViewById<Button>(R.id.archiveDelete).setOnClickListener { deleteSelected() }
    }

    override fun onResume() {
        super.onResume()
        if (AdminSession.isUnlocked()) {
            load()
        } else {
            AdminAuthUi.require(this) { load() }
        }
    }

    override fun onPause() {
        super.onPause()
        AdminSession.lock()
    }

    private fun load() {
        if (!AdminSession.isUnlocked()) {
            AdminAuthUi.require(this) { load() }
            return
        }
        val term = searchField.text.toString()
        ensureBackgroundThread {
            MessageArchive.pruneIfDue(this)
            val found = MessageArchive.list(this, term, AdminSession.currentToken())
            val failures = Diagnostics.hasArchiveFailures()
            runOnUiThread {
                records = found
                adapter.clear()
                adapter.addAll(found.map(::describe))
                adapter.notifyDataSetChanged()
                emptyLabel.visibility = if (found.isEmpty()) View.VISIBLE else View.GONE
                failureLabel.visibility = if (failures) View.VISIBLE else View.GONE
            }
        }
    }

    private fun describe(record: ArchivedMessage): String {
        val whenText = DateFormat.format("yyyy-MM-dd HH:mm", record.dateMillis)
        val direction = if (record.incoming) "IN" else "OUT"
        val kind = if (record.isMms) "MMS" else "SMS"
        val snippet = record.body.replace('\n', ' ').take(MAX_SNIPPET)
        return "$whenText | $direction | $kind | ${record.participants} | $snippet"
    }

    private fun selectedRecords(): List<ArchivedMessage> {
        val checked = listView.checkedItemPositions
        return records.filterIndexed { index, _ -> checked[index] }
    }

    private fun exportSelected() {
        if (!AdminSession.isUnlocked()) {
            AdminAuthUi.require(this) { exportSelected() }
            return
        }
        val selected = selectedRecords().ifEmpty { records }
        if (selected.isEmpty()) {
            toast(R.string.it_archive_empty)
            return
        }
        ensureBackgroundThread {
            val file = ArchiveExporter.exportZip(this, selected, AdminSession.currentToken())
            runOnUiThread {
                if (file == null) {
                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                    return@runOnUiThread
                }
                val uri = FileProvider.getUriForFile(this, "$packageName.provider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(intent, getString(R.string.it_archive_export)))
            }
        }
    }

    private fun deleteSelected() {
        if (!AdminSession.isUnlocked()) {
            AdminAuthUi.require(this) { deleteSelected() }
            return
        }
        val selected = selectedRecords()
        if (selected.isEmpty()) {
            toast(R.string.it_archive_empty)
            return
        }
        ConfirmationDialog(this, getString(R.string.it_archive_delete_confirmation)) {
            ensureBackgroundThread {
                val deleted = MessageArchive.delete(this, selected.map { it.key })
                runOnUiThread {
                    toast(getString(R.string.it_archive_deleted, deleted))
                    load()
                }
            }
        }
    }

    companion object {
        private const val MAX_SNIPPET = 80
    }
}
