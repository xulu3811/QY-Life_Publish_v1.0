import { Router } from 'express';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';
import { moderateContent, recordModerationHit } from '../services/moderation.js';

const router = Router();

/** GET /api/friend/list — 好友列表（不返回手机号） */
router.get(
  '/list',
  requireAuth,
  asyncHandler(async (req, res) => {
    const rows = await prisma.friendship.findMany({
      where: { userId: req.userId! },
      orderBy: { createdAt: 'desc' },
      include: {
        friend: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
      },
    });
    return ok(res, { friends: rows.map((r) => r.friend) });
  }),
);

/** GET /api/friend/requests — 收到的好友申请 */
router.get(
  '/requests',
  requireAuth,
  asyncHandler(async (req, res) => {
    const rows = await prisma.friendRequest.findMany({
      where: { receiverId: req.userId!, status: 'PENDING' },
      orderBy: { createdAt: 'desc' },
      include: {
        sender: { select: { id: true, nickname: true, avatar: true, realNameStatus: true } },
      },
    });
    return ok(res, { requests: rows });
  }),
);

/** POST /api/friend/request — 发送好友申请 */
router.post(
  '/request',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        receiverId: z.string().min(1).nullish(),
        friendId: z.string().min(1).nullish(),
        message: z.string().trim().max(120).nullish(),
      })
      .parse(req.body);

    const receiverId = body.receiverId || body.friendId;
    if (!receiverId) throw new ApiError(400, '缺少目标用户 ID');

    const senderId = req.userId!;
    if (receiverId === senderId) throw new ApiError(400, '不能添加自己为好友');

    const target = await prisma.user.findUnique({ where: { id: receiverId }, select: { id: true } });
    if (!target) throw new ApiError(404, '目标用户不存在');

    if (body.message) {
      const mod = moderateContent(body.message, '', undefined, { skipCategoryRiskCheck: true });
      if (mod.status === 'REJECTED') {
        await recordModerationHit({
          userId: senderId,
          action: 'FRIEND_REQUEST',
          content: body.message,
          result: mod,
        });
        throw new ApiError(400, mod.note || '验证消息包含违法违规敏感词，已拦截');
      }
    }

    const existing = await prisma.friendRequest.findFirst({
      where: { senderId, receiverId, status: 'PENDING' },
    });
    if (existing) return ok(res, existing, '申请已发送，请等待对方通过');

    const created = await prisma.friendRequest.create({
      data: { senderId, receiverId, message: body.message ?? null },
    });
    return ok(res, created, '好友申请已发送');
  }),
);

async function respondFriendRequest(requestId: string, currentUserId: string, accept: boolean) {
  const fr = await prisma.friendRequest.findUnique({ where: { id: requestId } });
  if (!fr || fr.receiverId !== currentUserId) throw new ApiError(404, '申请记录不存在');
  if (fr.status !== 'PENDING') throw new ApiError(400, '该申请已处理');

  if (!accept) {
    await prisma.friendRequest.update({ where: { id: fr.id }, data: { status: 'REJECTED' } });
    return { status: 'REJECTED', msg: '已拒绝' };
  }

  await prisma.$transaction([
    prisma.friendRequest.update({ where: { id: fr.id }, data: { status: 'ACCEPTED' } }),
    prisma.friendship.upsert({
      where: { userId_friendId: { userId: fr.senderId, friendId: fr.receiverId } },
      create: { userId: fr.senderId, friendId: fr.receiverId },
      update: {},
    }),
    prisma.friendship.upsert({
      where: { userId_friendId: { userId: fr.receiverId, friendId: fr.senderId } },
      create: { userId: fr.receiverId, friendId: fr.senderId },
      update: {},
    }),
  ]);
  return { status: 'ACCEPTED', msg: '已添加好友' };
}

/** POST /api/friend/handle — 兼容客户端处理好友申请 */
router.post(
  '/handle',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z.object({ requestId: z.string().min(1), action: z.string().min(1) }).parse(req.body);
    const accept = body.action.toUpperCase() === 'ACCEPT';
    const result = await respondFriendRequest(body.requestId, req.userId!, accept);
    return ok(res, { status: result.status }, result.msg);
  }),
);

/** POST /api/friend/requests/:id/respond — 同意或拒绝好友申请 */
router.post(
  '/requests/:id/respond',
  requireAuth,
  asyncHandler(async (req, res) => {
    const { accept } = z.object({ accept: z.boolean() }).parse(req.body);
    const result = await respondFriendRequest(req.params.id, req.userId!, accept);
    return ok(res, { status: result.status }, result.msg);
  }),
);

export default router;
