import crypto from 'node:crypto';
import type { Server } from 'node:http';
import { WebSocketServer, WebSocket } from 'ws';
import { verifyAdminToken, verifyAppToken } from '../lib/jwt.js';
import { prisma } from '../lib/prisma.js';
import { ApiError } from '../lib/http.js';
import { decryptChatMessage } from '../lib/crypto.js';
import {
  consumeAdminWsTicket,
  consumeWsTicket,
  getCachedAdminAuthState,
  getCachedUserAuthState,
} from '../lib/redis.js';
import { persistAndDispatchChatMessage } from '../services/chatService.js';
import { verifyAdminDeviceRequest } from '../middleware/adminDeviceGuard.js';

const userClients = new Map<string, Set<WebSocket>>();
const adminClients = new Map<string, Set<WebSocket>>();

function sendSafe(ws: WebSocket, payload: unknown): void {
  if (ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify(payload));
  }
}

export function pushToUser(userId: string, payload: unknown): void {
  const sockets = userClients.get(userId);
  if (!sockets) return;
  const serialized = JSON.stringify(payload);
  for (const ws of sockets) {
    if (ws.readyState === WebSocket.OPEN) {
      ws.send(serialized);
    }
  }
}

export function pushToAdmins(payload: unknown): void {
  const serialized = JSON.stringify(payload);
  for (const sockets of adminClients.values()) {
    for (const ws of sockets) {
      if (ws.readyState === WebSocket.OPEN) {
        ws.send(serialized);
      }
    }
  }
}

export function broadcastToAll(payload: unknown): void {
  const serialized = JSON.stringify(payload);
  for (const sockets of userClients.values()) {
    for (const ws of sockets) {
      if (ws.readyState === WebSocket.OPEN) {
        ws.send(serialized);
      }
    }
  }
}

/** 封号 / 改密 / 全局强制下线时立即断开该用户所有活跃 WebSocket 连接 */
export function disconnectUserSockets(userId: string, reason = '您的会话已失效，请重新登录'): void {
  const sockets = userClients.get(userId);
  if (!sockets) return;
  for (const ws of Array.from(sockets)) {
    sendSafe(ws, { event: 'FORCE_LOGOUT', data: { reason } });
    try {
      ws.close(4003, reason);
    } catch {
      /* ignore */
    }
  }
  userClients.delete(userId);
}

export function disconnectAllUserSockets(reason = '系统触发全局强制重新登录'): number {
  let count = 0;
  for (const userId of Array.from(userClients.keys())) {
    count += userClients.get(userId)?.size ?? 0;
    disconnectUserSockets(userId, reason);
  }
  return count;
}

/** 管理员改密 / 停用 / 吊销会话时立即断开其全部活跃 WebSocket 连接 */
export function disconnectAdminSockets(adminId: string, reason = '管理员会话已失效，请重新登录'): number {
  const sockets = adminClients.get(adminId);
  if (!sockets) return 0;
  let count = 0;
  for (const ws of Array.from(sockets)) {
    count += 1;
    sendSafe(ws, { event: 'FORCE_LOGOUT', data: { reason } });
    try {
      ws.close(4003, reason);
    } catch {
      /* ignore */
    }
  }
  adminClients.delete(adminId);
  return count;
}

export function getOnlineStats(): { onlineUsers: number; onlineAdmins: number; totalSockets: number } {
  let totalSockets = 0;
  for (const s of userClients.values()) totalSockets += s.size;
  for (const s of adminClients.values()) totalSockets += s.size;
  return {
    onlineUsers: userClients.size,
    onlineAdmins: adminClients.size,
    totalSockets,
  };
}

async function authenticateUserWs(url: URL): Promise<string | null> {
  const ticket = url.searchParams.get('ticket');
  if (ticket) {
    const userId = await consumeWsTicket(ticket);
    if (!userId) return null;
    const state = await getCachedUserAuthState(userId, async () => {
      const u = await prisma.user.findUnique({
        where: { id: userId },
        select: { status: true, tokenVersion: true, deletedAt: true },
      });
      return u ? { status: u.status, tokenVersion: u.tokenVersion, deletedAt: u.deletedAt?.toISOString() ?? null } : null;
    });
    if (!state || state.deletedAt || state.status === 'banned') return null;
    return userId;
  }

  const token = url.searchParams.get('token');
  if (!token) return null;
  try {
    const payload = verifyAppToken(token, 'app_access');
    const state = await getCachedUserAuthState(payload.sub, async () => {
      const u = await prisma.user.findUnique({
        where: { id: payload.sub },
        select: { status: true, tokenVersion: true, deletedAt: true },
      });
      return u ? { status: u.status, tokenVersion: u.tokenVersion, deletedAt: u.deletedAt?.toISOString() ?? null } : null;
    });
    if (!state || state.deletedAt || state.status === 'banned' || state.tokenVersion !== payload.tokenVersion) {
      return null;
    }
    return payload.sub;
  } catch {
    return null;
  }
}

async function authenticateAdminWs(url: URL): Promise<string | null> {
  // 优先校验 30 秒一次性管理端票据（彻底杜绝在 URL 中传输长效 Admin JWT）
  const adminTicket = url.searchParams.get('adminTicket');
  if (adminTicket) {
    const adminId = await consumeAdminWsTicket(adminTicket);
    if (!adminId) return null;
    const admin = await getCachedAdminAuthState(adminId, async () => {
      return prisma.adminUser.findUnique({
        where: { id: adminId },
        select: { role: true, isActive: true, tokenVersion: true, totpEnabled: true },
      });
    });
    if (!admin || !admin.isActive) return null;
    return adminId;
  }

  const adminToken = url.searchParams.get('adminToken');
  if (!adminToken) return null;
  try {
    const payload = verifyAdminToken(adminToken);
    const admin = await getCachedAdminAuthState(payload.sub, async () => {
      return prisma.adminUser.findUnique({
        where: { id: payload.sub },
        select: { role: true, isActive: true, tokenVersion: true, totpEnabled: true },
      });
    });
    if (!admin || !admin.isActive || admin.tokenVersion !== payload.tokenVersion) return null;
    if (admin.totpEnabled && !payload.mfaVerified) return null;
    return payload.sub;
  } catch {
    return null;
  }
}

export function attachRealtime(server: Server) {
  const wss = new WebSocketServer({
    server,
    path: '/ws',
    maxPayload: 64 * 1024, // 严格限制单帧 64KB，杜绝大包 DoS
  });

  wss.on('connection', async (ws, req) => {
    const url = new URL(req.url ?? '/ws', 'http://localhost');

    // 管理后台实时通道（强制三台授权硬件设备 mTLS 校验 + 一次性 adminTicket / adminToken）
    if (url.searchParams.has('adminTicket') || url.searchParams.has('adminToken')) {
      const deviceCheck = verifyAdminDeviceRequest(req.headers);
      if (!deviceCheck.allowed) {
        console.warn(
          JSON.stringify({
            event: 'ADMIN_WS_DEVICE_BLOCKED',
            reason: deviceCheck.reason,
            ip: req.socket.remoteAddress ?? '',
            time: new Date().toISOString(),
          }),
        );
        ws.close(4003, 'Unauthorized admin hardware device');
        return;
      }
      const adminId = await authenticateAdminWs(url);
      if (!adminId) {
        ws.close(4001, 'Unauthorized admin WebSocket');
        return;
      }
      if (!adminClients.has(adminId)) adminClients.set(adminId, new Set());
      adminClients.get(adminId)!.add(ws);
      sendSafe(ws, { event: 'connected', data: { scope: 'admin', adminId } });

      ws.on('message', (raw) => {
        try {
          const msg = JSON.parse(raw.toString()) as { action?: string };
          if (msg.action === 'ping') sendSafe(ws, { event: 'pong', time: Date.now() });
        } catch {
          /* ignore */
        }
      });

      ws.on('close', () => {
        const set = adminClients.get(adminId);
        set?.delete(ws);
        if (set && set.size === 0) adminClients.delete(adminId);
      });
      return;
    }

    // C 端用户实时通道
    const userId = await authenticateUserWs(url);
    if (!userId) {
      ws.close(4001, 'Unauthorized WebSocket');
      return;
    }

    if (!userClients.has(userId)) userClients.set(userId, new Set());
    userClients.get(userId)!.add(ws);
    sendSafe(ws, { event: 'connected', data: { userId, time: Date.now() } });

    ws.on('message', async (raw) => {
      try {
        const msg = JSON.parse(raw.toString()) as Record<string, unknown>;
        const action = typeof msg.action === 'string' ? msg.action : '';

        if (action === 'ping') {
          sendSafe(ws, { event: 'pong', time: Date.now() });
          return;
        }

        if (action === 'read_ack') {
          const sessionId = typeof msg.sessionId === 'string' ? msg.sessionId : '';
          if (!sessionId) return;
          const session = await prisma.chatSession.findFirst({
            where: { id: sessionId, OR: [{ user1Id: userId }, { user2Id: userId }] },
          });
          if (!session) return;
          const isU1 = session.user1Id === userId;
          await prisma.chatSession.update({
            where: { id: session.id },
            data: isU1 ? { unread1: 0 } : { unread2: 0 },
          });
          const peerId = isU1 ? session.user2Id : session.user1Id;
          pushToUser(peerId, { event: 'chat_read', data: { sessionId: session.id, readerId: userId } });
          return;
        }

        if (action === 'sync_offline') {
          const conversationId = typeof msg.conversationId === 'string' ? msg.conversationId : undefined;
          let sessions;
          if (conversationId && conversationId !== 'all') {
            const s = await prisma.chatSession.findFirst({
              where: { id: conversationId, OR: [{ user1Id: userId }, { user2Id: userId }] },
            });
            if (!s) {
              sendSafe(ws, { event: 'error', message: '无权同步该会话或会话不存在' });
              return;
            }
            sessions = [s];
          } else {
            sessions = await prisma.chatSession.findMany({
              where: { OR: [{ user1Id: userId }, { user2Id: userId }] },
              orderBy: { updatedAt: 'desc' },
              take: 30,
            });
          }

          for (const s of sessions) {
            const deletedCursor = s.user1Id === userId ? s.user1DeletedAt : s.user2DeletedAt;
            const msgs = await prisma.chatMessage.findMany({
              where: {
                sessionId: s.id,
                ...(deletedCursor ? { createdAt: { gt: deletedCursor } } : {}),
              },
              orderBy: { seq: 'desc' },
              take: 50,
            });
            const formatted = msgs.reverse().map((m) => ({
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
            sendSafe(ws, { event: 'offline_messages', data: { sessionId: s.id, messages: formatted } });
          }
          return;
        }

        if (action === 'recall') {
          const messageId = typeof msg.messageId === 'string' ? msg.messageId : '';
          if (!messageId) return;
          const existing = await prisma.chatMessage.findUnique({
            where: { id: messageId },
            include: { session: true },
          });
          if (!existing || existing.senderId !== userId) {
            sendSafe(ws, { event: 'error', message: '无权撤回该消息' });
            return;
          }
          if (Date.now() - existing.createdAt.getTime() > 5 * 60_000) {
            sendSafe(ws, { event: 'error', message: '超过 5 分钟的消息不可撤回' });
            return;
          }
          // 保留原密文与哈希链完整性，仅标记撤回状态
          await prisma.chatMessage.update({
            where: { id: existing.id },
            data: { isRecalled: true, recalledAt: new Date() },
          });
          const peerId = existing.session.user1Id === userId ? existing.session.user2Id : existing.session.user1Id;
          const payload = { event: 'chat_recalled', data: { sessionId: existing.sessionId, messageId: existing.id } };
          sendSafe(ws, payload);
          pushToUser(peerId, payload);
          return;
        }

        if (action === 'typing') {
          const toUserId = typeof msg.toUserId === 'string' ? msg.toUserId.trim() : '';
          const sessionId = typeof msg.sessionId === 'string' ? msg.sessionId.trim() : '';
          if (toUserId && toUserId !== userId) {
            pushToUser(toUserId, {
              event: 'chat_typing',
              data: { sessionId, senderId: userId, time: Date.now() },
            });
          }
          return;
        }

        if (action === 'chat') {
          const toUserId = typeof msg.toUserId === 'string' ? msg.toUserId.trim() : '';
          const rawContent = typeof msg.content === 'string' ? msg.content.trim() : '';
          const mediaHash = typeof msg.mediaHash === 'string' ? msg.mediaHash.slice(0, 128) : null;
          const clientMsgId =
            typeof msg.clientMsgId === 'string' && msg.clientMsgId.trim()
              ? msg.clientMsgId.trim().slice(0, 64)
              : crypto.randomUUID();

          try {
            const { wireMessage, duplicate } = await persistAndDispatchChatMessage({
              senderId: userId,
              toUserId,
              rawType: msg.type,
              rawContent,
              clientMsgId,
              mediaHash,
            });

            sendSafe(ws, { event: 'chat_ack', data: wireMessage });
            if (!duplicate) {
              pushToUser(toUserId, { event: 'chat_message', data: wireMessage });
              // 多端同步：向发送方其他在线终端回传确认消息
              const senderSockets = userClients.get(userId);
              if (senderSockets) {
                for (const peerWs of senderSockets) {
                  if (peerWs !== ws) {
                    sendSafe(peerWs, { event: 'chat_message', data: wireMessage });
                  }
                }
              }
            }
          } catch (err) {
            const errMsg = err instanceof ApiError ? err.message : '消息发送失败，请稍后重试';
            sendSafe(ws, {
              event: 'error',
              clientMsgId,
              code: 'CHAT_SEND_FAILED',
              message: errMsg,
            });
          }
        }
      } catch (err) {
        console.error('[WS] message handler error:', err);
        sendSafe(ws, { event: 'error', message: '消息处理失败' });
      }
    });

    ws.on('close', () => {
      const set = userClients.get(userId);
      set?.delete(ws);
      if (set && set.size === 0) userClients.delete(userId);
    });
  });

  return wss;
}
