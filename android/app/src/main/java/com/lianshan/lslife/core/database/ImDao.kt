package com.qingyuan.lslife.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ImDao {
    @Query("SELECT * FROM local_messages WHERE conversationId = :convId ORDER BY createdAt ASC, seq ASC")
    fun getMessagesFlow(convId: String): Flow<List<LocalMessageEntity>>

    @Query("SELECT * FROM local_messages WHERE conversationId IN (:convIds) ORDER BY createdAt ASC, seq ASC")
    fun getMessagesFlowByConvIds(convIds: List<String>): Flow<List<LocalMessageEntity>>

    @Query("SELECT COUNT(*) FROM local_messages WHERE conversationId = :convId")
    suspend fun getMessageCount(convId: String): Int

    @Query("SELECT * FROM local_messages WHERE msgId = :id OR clientMsgId = :id LIMIT 1")
    suspend fun findByMsgOrClientId(id: String): LocalMessageEntity?

    @Query("SELECT * FROM local_conversations ORDER BY lastMessageAt DESC")
    fun getConversationsFlow(): Flow<List<LocalConversationEntity>>

    @Query("SELECT * FROM local_conversations WHERE conversationId = :convId")
    suspend fun getConversation(convId: String): LocalConversationEntity?

    @Query("SELECT * FROM local_conversations WHERE peerId = :peerId LIMIT 1")
    suspend fun getConversationByPeerId(peerId: String): LocalConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<LocalMessageEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: LocalMessageEntity)

    @Query("DELETE FROM local_messages WHERE msgId = :msgId")
    suspend fun deleteMessageById(msgId: String)

    /** 原子将本地乐观消息（以 clientMsgId 为主键）平滑替换为服务端已确认的真实消息，零重复零闪烁 */
    @Transaction
    suspend fun reconcileServerMessage(confirmed: LocalMessageEntity) {
        var preservedLocalPath = confirmed.localPath
        var preservedPeerRead = confirmed.isPeerRead
        val existingByServerId = findByMsgOrClientId(confirmed.msgId)
        if (existingByServerId != null) {
            if (preservedLocalPath.isNullOrBlank()) preservedLocalPath = existingByServerId.localPath
            if (existingByServerId.isPeerRead) preservedPeerRead = true
        }
        val cId = confirmed.clientMsgId
        if (!cId.isNullOrBlank() && cId != confirmed.msgId) {
            val optimistic = findByMsgOrClientId(cId)
            if (optimistic != null && optimistic.msgId != confirmed.msgId) {
                if (preservedLocalPath.isNullOrBlank()) preservedLocalPath = optimistic.localPath
                deleteMessageById(optimistic.msgId)
            }
        }
        upsertMessage(
            confirmed.copy(
                localPath = preservedLocalPath,
                isPeerRead = preservedPeerRead
            )
        )
    }

    @Transaction
    suspend fun reconcileServerMessages(messages: List<LocalMessageEntity>) {
        for (msg in messages) {
            reconcileServerMessage(msg)
        }
    }

    @Query("UPDATE local_messages SET sendStatus = :status WHERE msgId = :msgId OR clientMsgId = :msgId")
    suspend fun updateMessageStatus(msgId: String, status: String)

    @Query("UPDATE local_messages SET sendStatus = :status, conversationId = :convId WHERE msgId = :msgId OR clientMsgId = :msgId")
    suspend fun updateMessageStatusAndConvId(msgId: String, status: String, convId: String)

    @Query("UPDATE local_messages SET content = :content, sendStatus = :status, errorNote = NULL WHERE msgId = :id OR clientMsgId = :id")
    suspend fun updateMessageContentAndStatus(id: String, content: String, status: String)

    @Query("UPDATE local_messages SET sendStatus = 'FAILED', errorNote = :errorNote WHERE msgId = :clientMsgId OR clientMsgId = :clientMsgId")
    suspend fun markMessageFailed(clientMsgId: String, errorNote: String?)

    @Query("UPDATE local_messages SET isPeerRead = 1 WHERE conversationId = :convId AND senderId = :myUserId")
    suspend fun markOutgoingRead(convId: String, myUserId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(conversation: LocalConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversations(conversations: List<LocalConversationEntity>)

    @Transaction
    suspend fun replaceAllConversations(conversations: List<LocalConversationEntity>) {
        clearConversations()
        upsertConversations(conversations)
    }

    @Query("SELECT SUM(unreadCount) FROM local_conversations")
    fun observeTotalUnread(): Flow<Int?>

    @Query("UPDATE local_conversations SET unreadCount = 0 WHERE conversationId = :convId")
    suspend fun clearUnreadCount(convId: String)

    @Query("DELETE FROM local_conversations")
    suspend fun clearConversations()

    @Query("DELETE FROM local_messages")
    suspend fun clearMessages()

    @Query("DELETE FROM local_messages WHERE msgId IN (:msgIds)")
    suspend fun deleteMessages(msgIds: Set<String>)

    @Query("DELETE FROM local_conversations WHERE conversationId = :convId")
    suspend fun deleteConversation(convId: String)

    @Query("DELETE FROM local_messages WHERE conversationId = :convId")
    suspend fun deleteMessagesByConvId(convId: String)

    @Query("UPDATE local_messages SET msgType = 'recalled', content = :recallText WHERE msgId = :msgId OR clientMsgId = :msgId")
    suspend fun recallMessage(msgId: String, recallText: String)
}
