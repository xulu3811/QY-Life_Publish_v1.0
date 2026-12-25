import crypto from 'node:crypto';
import { prisma } from '../lib/prisma.js';
import { ApiError } from '../lib/http.js';
import { encryptChatMessage, generateEvidenceHash } from '../lib/crypto.js';
import { moderateContent, recordModerationHit } from './moderation.js';

export type CanonicalChatMsgType = 'text' | 'image' | 'audio' | 'post_card' | 'location';

export interface WireChatMessage {
  id: string;
  sessionId: string;
  seq: number;
  clientMsgId: string;
  senderId: string;
  senderName: string;
  senderAvatar: string | null;
  toUserId: string;
  type: string;
  content: string;
  isRecalled: boolean;
  evidenceHash: string | null;
  mediaHash: string | null;
  createdAt: Date;
}

/** 统一消息类型映射（兼容客户端大小写及历史别名，彻底避免图片/卡片降级为纯文本） */
export function normalizeChatMessageType(rawType: unknown): CanonicalChatMsgType {
  const normalized = typeof rawType === 'string' ? rawType.trim().toLowerCase() : 'text';
  if (normalized === 'image' || normalized === 'img' || normalized === 'photo') return 'image';
  if (normalized === 'audio' || normalized === 'voice') return 'audio';
  if (normalized === 'post_card' || normalized === 'product' || normalized === 'product_card' || normalized === 'card') {
    return 'post_card';
  }
  if (normalized === 'location') return 'location';
  return 'text';
}

/** 会话列表末条消息摘要（与客户端预览规则保持一致） */
export function buildSessionPreview(msgType: string, rawContent: string): string {
  const t = msgType.trim().toLowerCase();
  if (t === 'image') return '[图片]';
  if (t === 'audio' || t === 'voice') return '[语音消息]';
  if (t === 'location') return '[位置]';
  if (t === 'post_card') {
    try {
      const parsed = JSON.parse(rawContent) as { title?: unknown };
      if (typeof parsed.title === 'string' && parsed.title.trim()) {
        return `[信息卡片] ${parsed.title.trim().slice(0, 24)}`;
      }
    } catch {
      /* ignore invalid JSON */
    }
    return '[信息卡片]';
  }
  return rawContent.trim().slice(0, 60);
}

/**
 * 统一聊天消息持久化引擎（同时供 WebSocket `action: "chat"` 与 HTTP `POST /api/chat/messages` 调用）：
 * 1. 参数与收件人校验 + 双向黑名单拦截；
 * 2. 文本消息走商业级敏感词/规则引擎审核与违规落盘；
 * 3. 事务内基于 `(sessionId, senderId, clientMsgId)` 幂等去重、原子单调递增 `seq`、AES-256-GCM 加密与 SHA-256 司法级存证哈希链计算。
 */
export async function persistAndDispatchChatMessage(params: {
  senderId: string;
  toUserId: string;
  rawType?: unknown;
  rawContent: string;
  clientMsgId?: string;
  mediaHash?: string | null;
}): Promise<{ wireMessage: WireChatMessage; duplicate: boolean }> {
  const senderId = params.senderId.trim();
  const toUserId = params.toUserId.trim();
  const msgType = normalizeChatMessageType(params.rawType);
  const trimmedContent = (params.rawContent ?? '').trim();
  const mediaHash = params.mediaHash ? params.mediaHash.slice(0, 128) : null;
  const clientMsgId =
    params.clientMsgId && params.clientMsgId.trim()
      ? params.clientMsgId.trim().slice(0, 64)
      : crypto.randomUUID();

  if (!toUserId || toUserId === senderId || !trimmedContent || trimmedContent.length > 2000) {
    throw new ApiError(400, '消息参数无效或长度超限（最大 2000 字）');
  }

  // 校验目标用户存在且未封禁/注销
  const targetUser = await prisma.user.findUnique({
    where: { id: toUserId },
    select: { id: true, status: true, deletedAt: true },
  });
  if (!targetUser || targetUser.deletedAt || targetUser.status === 'banned') {
    throw new ApiError(404, '对方账号不存在或暂不可联系');
  }

  // 校验双向黑名单
  const blocked = await prisma.userBlacklist.findFirst({
    where: {
      OR: [
        { userId: toUserId, blockedUserId: senderId },
        { userId: senderId, blockedUserId: toUserId },
      ],
    },
  });
  if (blocked) {
    throw new ApiError(403, '消息已拒收（双方存在拉黑关系）');
  }

  // 文本消息走商业级全量敏感词 + 规则引擎审核
  if (msgType === 'text') {
    const mod = moderateContent(trimmedContent, '', undefined, { skipCategoryRiskCheck: true });
    if (mod.status === 'REJECTED') {
      await recordModerationHit({
        userId: senderId,
        action: 'CHAT_MESSAGE',
        content: trimmedContent,
        result: mod,
      });
      throw new ApiError(400, mod.note || '消息包含违法违规敏感词，已被系统拦截');
    }
  }

  const sender = await prisma.user.findUnique({
    where: { id: senderId },
    select: { nickname: true, avatar: true },
  });

  const [u1, u2] = [senderId, toUserId].sort();
  const now = new Date();
  const encryptedContent = encryptChatMessage(trimmedContent);
  const previewPlain = buildSessionPreview(msgType, trimmedContent);

  const saved = await prisma.$transaction(async (tx) => {
    let session = await tx.chatSession.findUnique({
      where: { user1Id_user2Id: { user1Id: u1, user2Id: u2 } },
    });
    if (!session) {
      session = await tx.chatSession.create({
        data: { user1Id: u1, user2Id: u2, lastSeq: 0 },
      });
    }

    // 按 clientMsgId 幂等去重（支持 WS 超时降级 HTTP 自动重发零重复）
    const dup = await tx.chatMessage.findFirst({
      where: { sessionId: session.id, senderId, clientMsgId },
    });
    if (dup) {
      return { session, message: dup, duplicate: true };
    }

    // 原子递增会话单调序号 seq（PostgreSQL 行级排他锁杜绝并发存证链分叉）
    const updatedSession = await tx.chatSession.update({
      where: { id: session.id },
      data: {
        lastSeq: { increment: 1 },
        lastMessage: encryptChatMessage(previewPlain),
        ...(session.user1Id === toUserId
          ? { unread1: { increment: 1 } }
          : { unread2: { increment: 1 } }),
      },
    });

    const seq = updatedSession.lastSeq;
    const prevMsg =
      seq > 1
        ? await tx.chatMessage.findUnique({
            where: { sessionId_seq: { sessionId: session.id, seq: seq - 1 } },
            select: { evidenceHash: true },
          })
        : null;

    // 严格保持原有存证哈希字段顺序，确保历史会话验真链 100% 兼容
    const evidenceHash = generateEvidenceHash({
      sessionId: session.id,
      seq,
      senderId,
      timestamp: now,
      plaintext: trimmedContent,
      prevHash: prevMsg?.evidenceHash ?? null,
      mediaHash,
    });

    const message = await tx.chatMessage.create({
      data: {
        id: crypto.randomUUID(),
        sessionId: session.id,
        seq,
        clientMsgId,
        senderId,
        type: msgType,
        content: encryptedContent,
        isEncrypted: true,
        evidenceHash,
        mediaHash,
        createdAt: now,
      },
    });

    return { session: updatedSession, message, duplicate: false };
  });

  const wireMessage: WireChatMessage = {
    id: saved.message.id,
    sessionId: saved.session.id,
    seq: saved.message.seq,
    clientMsgId: saved.message.clientMsgId ?? clientMsgId,
    senderId,
    senderName: sender?.nickname || '清远用户',
    senderAvatar: sender?.avatar ?? null,
    toUserId,
    type: saved.message.type,
    content: trimmedContent,
    isRecalled: false,
    evidenceHash: saved.message.evidenceHash,
    mediaHash: saved.message.mediaHash,
    createdAt: saved.message.createdAt,
  };

  return { wireMessage, duplicate: saved.duplicate };
}
