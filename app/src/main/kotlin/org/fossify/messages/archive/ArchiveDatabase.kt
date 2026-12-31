package org.fossify.messages.archive

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/** Separate from conversations.db so main-DB migrations cannot destroy the archive. */
@Database(entities = [ArchivedMessage::class], version = 1)
abstract class ArchiveDatabase : RoomDatabase() {
    abstract fun dao(): ArchiveDao

    companion object {
        @Volatile private var instance: ArchiveDatabase? = null

        fun getInstance(context: Context): ArchiveDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                ArchiveDatabase::class.java,
                "message-archive.db"
            ).build().also { instance = it }
        }
    }
}
