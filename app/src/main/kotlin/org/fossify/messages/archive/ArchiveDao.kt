package org.fossify.messages.archive

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery

@Dao
interface ArchiveDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insert(record: ArchivedMessage)

    @Query("SELECT COUNT(*) FROM archived_messages WHERE key = :key")
    fun contains(key: String): Int

    @Query("SELECT * FROM archived_messages WHERE key = :key")
    fun get(key: String): ArchivedMessage?

    @Query("SELECT * FROM archived_messages ORDER BY dateMillis DESC LIMIT :limit")
    fun latest(limit: Int): List<ArchivedMessage>

    @RawQuery
    fun search(query: SupportSQLiteQuery): List<ArchivedMessage>

    @Query("SELECT * FROM archived_messages WHERE dateMillis < :cutoff")
    fun olderThan(cutoff: Long): List<ArchivedMessage>

    @Query("DELETE FROM archived_messages WHERE dateMillis < :cutoff")
    fun prune(cutoff: Long): Int

    @Query("DELETE FROM archived_messages WHERE key = :key")
    fun delete(key: String)

    @Query("UPDATE archived_messages SET status = :status WHERE key = :key")
    fun updateStatus(key: String, status: Int): Int

    @Query("SELECT COUNT(*) FROM archived_messages")
    fun count(): Int
}
