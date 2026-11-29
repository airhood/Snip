package com.snip.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Insert
    suspend fun insert(conversation: ConversationEntity): Long

    @Update
    suspend fun update(conversation: ConversationEntity)

    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getById(id: Long): ConversationEntity?

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE conversations SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: Long, title: String)
}

@Dao
interface MessageDao {
    @Insert
    suspend fun insert(message: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun observeForConversation(conversationId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    suspend fun getForConversation(conversationId: Long): List<MessageEntity>

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteForConversation(conversationId: Long)
}

data class ModelUsageTotals(
    val provider: String,
    val model: String,
    val totalInputTokens: Int,
    val totalOutputTokens: Int,
    val turnCount: Int,
)

/** One row per usage record, with its calendar day precomputed — kept un-grouped (unlike
 * ModelUsageTotals) because cost depends on each record's own model, and SQL has no idea what
 * a model costs. Grouping by day *and* turning tokens into dollars both happen in Kotlin,
 * over this. */
data class UsageRecordForChart(
    val day: String,
    val provider: String,
    val model: String,
    val inputTokens: Int,
    val outputTokens: Int,
)

@Dao
interface UsageDao {
    @Insert
    suspend fun insert(record: UsageRecordEntity): Long

    @Query(
        """
        SELECT provider, model,
               SUM(inputTokens) AS totalInputTokens,
               SUM(outputTokens) AS totalOutputTokens,
               COUNT(*) AS turnCount
        FROM usage_records
        GROUP BY provider, model
        ORDER BY (totalInputTokens + totalOutputTokens) DESC
        """
    )
    fun observeTotalsByModel(): Flow<List<ModelUsageTotals>>

    // 'localtime' so a day's bucket matches the device's own calendar day, not UTC's.
    @Query(
        """
        SELECT strftime('%Y-%m-%d', createdAt / 1000, 'unixepoch', 'localtime') AS day,
               provider, model, inputTokens, outputTokens
        FROM usage_records
        ORDER BY createdAt ASC
        """
    )
    fun observeRecordsForChart(): Flow<List<UsageRecordForChart>>
}
