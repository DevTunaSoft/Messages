package org.fossify.messages.archive

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** An app-private, content-bearing record. Never exposed outside the IT area. */
@Entity(
    tableName = "archived_messages",
    indices = [Index(value = ["dateMillis"]), Index(value = ["threadId"])]
)
data class ArchivedMessage(
    @PrimaryKey val key: String,
    val body: String,
    val participants: String,
    val dateMillis: Long,
    val incoming: Boolean,
    val status: Int,
    val threadId: Long,
    val isMms: Boolean,
    /** Newline-separated names of files under the record's private attachment directory. */
    val attachments: String,
)
