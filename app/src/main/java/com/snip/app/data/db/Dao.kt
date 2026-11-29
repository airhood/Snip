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
}
