import { Router } from 'express';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';
import { decryptChatMessage } from '../lib/crypto.js';
import { createWsTicket } from '../lib/redis.js';
import { pushToUser } from '../realtime/hub.js';
import { persistAndDispatchChatMessage } from '../services/chatService.js';

const router = Router();

/** POST /api/chat/ws-ticket — 签发 30 秒一次性 WebSocket 握手票据（避免 URL 泄露长效 JWT） */
router.post(
  '/ws-ticket',
  requireAuth,
  asyncHandler(async (req, res) => {
    const ticket = await createWsTicket(req.userId!, 30);
    return ok(res, { ticket, expiresIn: 30 });
  }),
);

/** GET /api/chat/sessions — 获取当前用户的聊天会话列表（遵循单方软删除游标，严禁返回手机号） */
router.get(
  '/sessions',
  requireAuth,
  asyncHandler(async (req, res) => {
    const userId = req.userId!;
    const sessions = await prisma.chatSession.findMany({
      where: {
        OR: [{ user1Id: userId }, { user2Id: userId }],
      },
      orderBy: { updatedAt: 'desc' },
      take: 100,
    });

    const visibleSessions = sessions.filter((s) => {
      const deletedCursor = s.user1Id === userId ? s.user1DeletedAt : s.user2DeletedAt;
      if (!deletedCursor) return true;
      return s.updatedAt > deletedCursor;
    });

    const peerIds = visibleSessions.map((s) => (s.user1Id === userId ? s.user2Id : s.user1Id));
    const peers = await prisma.user.findMany({
      where: { id: { in: peerIds } },
      select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true },
    });
    const peerMap = new Map(peers.map((p) => [p.id, p]));

    const list = visibleSessions.map((s) => {
      const isU1 = s.user1Id === userId;
      const peerId = isU1 ? s.user2Id : s.user1Id;
      const peerObj = peerMap.get(peerId) ?? { id: peerId, nickname: '清远用户', avatar: null, realNameStatus: 'none', role: 'USER_PERSONAL' };
      const unreadVal = isU1 ? s.unread1 : s.unread2;
      return {
        id: s.id,
        targetUser: peerObj,
        peer: peerObj,
        lastMessage: s.lastMessage ? decryptChatMessage(s.lastMessage) : '',
        unread: unreadVal,
        unreadCount: unreadVal,
        updatedAt: s.updatedAt,
      };
    });

    return ok(res, list);
  }),
);

/** POST /api/chat/sessions — 发起或获取双人会话 */
router.post(
  '/sessions',
  requireAuth,
  asyncHandler(async (req, res) => {
    const { targetUserId } = z.object({ targetUserId: z.string().min(1) }).parse(req.body);
    const userId = req.userId!;
    if (targetUserId === userId) {
      throw new ApiError(400, '不能与自己发起聊天');
    }

    const target = await prisma.user.findUnique({
      where: { id: targetUserId },
      select: { id: true, nickname: true, avatar: true, status: true, deletedAt: true },
    });
    if (!target || target.deletedAt || target.status === 'banned') {
      throw new ApiError(404, '目标用户不存在或不可联系');
    }

    const blocked = await prisma.userBlacklist.findFirst({
      where: {
        OR: [
          { userId: targetUserId, blockedUserId: userId },
          { userId, blockedUserId: targetUserId },
        ],
      },
    });
    if (blocked) {
      throw new ApiError(403, '双方存在拉黑关系，无法发起会话');
    }

    const [u1, u2] = [userId, targetUserId].sort();
    const session = await prisma.chatSession.upsert({
      where: { user1Id_user2Id: { user1Id: u1, user2Id: u2 } },
      create: { user1Id: u1, user2Id: u2 },
      update: {},
    });

    return ok(res, { sessionId: session.id, peer: { id: target.id, nickname: target.nickname, avatar: target.avatar } });
  }),
);

/** POST /api/chat/messages — HTTP 兜底发消息通道（与 WS 共享幂等 clientMsgId 与 SHA-256 存证链，断网重连零丢单） */
router.post(
  '/messages',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        toUserId: z.string().trim().min(1),
        content: z.string().trim().min(1).max(2000),
        type: z.string().trim().max(32).default('text'),
        clientMsgId: z.string().trim().min(1).max(64).optional(),
        mediaHash: z.string().trim().max(128).optional().nullable(),
      })
      .parse(req.body);

    const { wireMessage, duplicate } = await persistAndDispatchChatMessage({
      senderId: req.userId!,
      toUserId: body.toUserId,
      rawType: body.type,
      rawContent: body.content,
      clientMsgId: body.clientMsgId,
      mediaHash: body.mediaHash ?? null,
    });

    if (!duplicate) {
      pushToUser(body.toUserId, { event: 'chat_message', data: wireMessage });
    }
    return ok(res, wireMessage, '发送成功');
  }),
);

/** GET /api/chat/sessions/:id/messages — 获取会话历史消息（自动校验参与方与软删除游标） */
router.get(
  '/sessions/:id/messages',
  requireAuth,
  asyncHandler(async (req, res) => {
    const userId = req.userId!;
    const sessionId = req.params.id;
    const limit = Math.min(Math.max(Number(req.query.limit ?? 50), 1), 100);
    const beforeSeq = req.query.beforeSeq ? Number(req.query.beforeSeq) : undefined;

    const session = await prisma.chatSession.findFirst({
      where: { id: sessionId, OR: [{ user1Id: userId }, { user2Id: userId }] },
    });
    if (!session) throw new ApiError(404, '会话不存在或无权访问');

    const isU1 = session.user1Id === userId;
    const deletedCursor = isU1 ? session.user1DeletedAt : session.user2DeletedAt;

    const messages = await prisma.chatMessage.findMany({
      where: {
        sessionId: session.id,
        ...(deletedCursor ? { createdAt: { gt: deletedCursor } } : {}),
        ...(beforeSeq && Number.isFinite(beforeSeq) ? { seq: { lt: beforeSeq } } : {}),
      },
      orderBy: { seq: 'desc' },
      take: limit,
    });

    await prisma.chatSession.update({
      where: { id: session.id },
      data: isU1 ? { unread1: 0 } : { unread2: 0 },
    });

    const formatted = messages.reverse().map((m) => ({
      id: m.id,
      sessionId: m.sessionId,
      seq: m.seq,
      clientMsgId: m.clientMsgId,
      senderId: m.senderId,
      type: m.isRecalled ? 'recalled' : m.type,
      content: m.isRecalled ? '对方撤回了一条消息' : decryptChatMessage(m.content),
      isRecalled: m.isRecalled,
      evidenceHash: m.evidenceHash,
      mediaHash: m.mediaHash,
      createdAt: m.createdAt,
    }));

    return ok(res, formatted);
  }),
);

/** POST /api/chat/messages/:id/recall & /sessions/:sessionId/messages/:id/recall — 5 分钟内撤回消息 */
const recallMessageHandler = asyncHandler(async (req, res) => {
  const userId = req.userId!;
  const msg = await prisma.chatMessage.findUnique({
    where: { id: req.params.id },
    include: { session: true },
  });
  if (!msg) throw new ApiError(404, '消息不存在');
  if (msg.senderId !== userId) throw new ApiError(403, '只能撤回自己发送的消息');
  if (Date.now() - msg.createdAt.getTime() > 5 * 60_000) {
    throw new ApiError(400, '发送超过 5 分钟的消息不可撤回');
  }

  await prisma.chatMessage.update({
    where: { id: msg.id },
    data: { isRecalled: true, recalledAt: new Date() },
  });

  const peerId = msg.session.user1Id === userId ? msg.session.user2Id : msg.session.user1Id;
  pushToUser(peerId, { event: 'chat_recalled', data: { sessionId: msg.sessionId, messageId: msg.id } });
  return ok(res, { id: msg.id, isRecalled: true }, '已撤回');
});

router.post('/messages/:id/recall', requireAuth, recallMessageHandler);
router.post('/sessions/:sessionId/messages/:id/recall', requireAuth, recallMessageHandler);

/** DELETE /api/chat/sessions/:id — 单方软删除游标（绝不物理删库，保护对方消息与司法存证链） */
router.delete(
  '/sessions/:id',
  requireAuth,
  asyncHandler(async (req, res) => {
    const userId = req.userId!;
    const session = await prisma.chatSession.findFirst({
      where: { id: req.params.id, OR: [{ user1Id: userId }, { user2Id: userId }] },
    });
    if (!session) throw new ApiError(404, '会话不存在或无权操作');

    const isU1 = session.user1Id === userId;
    await prisma.chatSession.update({
      where: { id: session.id },
      data: isU1
        ? { user1DeletedAt: new Date(), unread1: 0 }
        : { user2DeletedAt: new Date(), unread2: 0 },
    });

    return ok(res, { deleted: true }, '会话已从列表移除');
  }),
);

export default router;
