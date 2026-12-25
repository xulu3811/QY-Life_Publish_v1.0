package com.qingyuan.lslife.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

// 1. 本地消息实体（商业级 IM：支持 clientMsgId 幂等对账、本地预览图零闪烁平滑过渡、已读回执与失败重发）
@Entity(tableName = "local_messages")
data class LocalMessageEntity(
    @PrimaryKey val msgId: String,
    val clientMsgId: String? = null,
    val conversationId: String,
    val senderId: String,
    val msgType: String, // normalized lowercase: text, image, audio, post_card, location, recalled
    val content: String, // 解密后的展示文本、图片 URL 或结构化 JSON
    val localPath: String? = null, // 发送端本地压缩图片/语音路径（上传中与重发零闪烁）
    val seq: Int = 0,
    val createdAt: Long,
    val sendStatus: String, // SENDING, SENT, FAILED
    val errorNote: String? = null,
    val isPeerRead: Boolean = false,
)

// 2. 本地会话实体
@Entity(tableName = "local_conversations")
data class LocalConversationEntity(
    @PrimaryKey val conversationId: String,
    val peerId: String,
    val peerName: String,
    val peerAvatar: String?,
    val peerAuthLabel: String? = null,
    val targetId: String?,
    val lastMessage: String,
    val lastMessageAt: Long,
    val unreadCount: Int
)
