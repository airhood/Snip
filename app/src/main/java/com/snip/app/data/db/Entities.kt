package com.snip.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val provider: String,
    val model: String,
    val updatedAt: Long,
)

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    val role: String, // "USER" | "ASSISTANT"
    val text: String,
    val imagePath: String?,
    val createdAt: Long,
)

/** One row per assistant turn that reported usage. Kept separate from MessageEntity (rather
 * than adding columns to it) so deleting a conversation doesn't erase its contribution to the
 * per-model stats — no FK/cascade to conversations on purpose. */
@Entity(tableName = "usage_records")
data class UsageRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val provider: String,
    val model: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val createdAt: Long,
)
