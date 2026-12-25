import { Router } from 'express';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { optionalAuth, requireAuth } from '../middleware/auth.js';
import { moderateContent, recordModerationHit } from '../services/moderation.js';

const router = Router();

/** PUT /api/users/me — 修改昵称/头像（过 L1 DFA 敏感词检测） */
router.put(
  '/me',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        nickname: z.string().trim().min(1).max(24).optional(),
        avatar: z.string().trim().max(500).optional(),
      })
      .parse(req.body);

    if (body.nickname) {
      const mod = moderateContent(body.nickname, '', undefined, { skipCategoryRiskCheck: true });
      if (mod.status === 'REJECTED') {
        await recordModerationHit({
          userId: req.userId!,
          action: 'UPDATE_NICKNAME',
          content: body.nickname,
          result: mod,
        });
        throw new ApiError(400, mod.note || '昵称包含违法违规敏感词，请更换');
      }
    }

    const updated = await prisma.user.update({
      where: { id: req.userId! },
      data: {
        ...(body.nickname ? { nickname: body.nickname } : {}),
        ...(body.avatar !== undefined ? { avatar: body.avatar } : {}),
      },
      select: { id: true, nickname: true, avatar: true, realNameStatus: true, membershipTier: true },
    });

    return ok(res, updated, '资料已更新');
  }),
);

/** GET /api/users/search?q= — 需要登录防匿名扫号，按昵称模糊检索（绝不返回手机号） */
router.get(
  '/search',
  requireAuth,
  asyncHandler(async (req, res) => {
    const q = typeof req.query.q === 'string' ? req.query.q.trim() : '';
    if (!q || q.length < 2) return ok(res, []);

    const users = await prisma.user.findMany({
      where: {
        status: 'active',
        deletedAt: null,
        nickname: { contains: q, mode: 'insensitive' },
      },
      select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true },
      take: 20,
    });
    return ok(res, users);
  }),
);

/** GET /api/users/blacklist — 我的拉黑名单 */
router.get(
  '/blacklist',
  requireAuth,
  asyncHandler(async (req, res) => {
    const rows = await prisma.userBlacklist.findMany({
      where: { userId: req.userId! },
      orderBy: { createdAt: 'desc' },
      include: {
        blockedUser: { select: { id: true, nickname: true, avatar: true } },
      },
    });
    return ok(res, rows.map((r) => ({ id: r.id, createdAt: r.createdAt, user: r.blockedUser })));
  }),
);

/** POST /api/users/blacklist/:targetId — 拉黑用户（同时阻断私聊消息） */
router.post(
  '/blacklist/:targetId',
  requireAuth,
  asyncHandler(async (req, res) => {
    const targetId = req.params.targetId;
    if (targetId === req.userId) throw new ApiError(400, '不能拉黑自己');
    const target = await prisma.user.findUnique({ where: { id: targetId }, select: { id: true } });
    if (!target) throw new ApiError(404, '目标用户不存在');

    await prisma.userBlacklist.upsert({
      where: { userId_blockedUserId: { userId: req.userId!, blockedUserId: targetId } },
      create: { userId: req.userId!, blockedUserId: targetId },
      update: {},
    });
    return ok(res, { blocked: true }, '已加入黑名单');
  }),
);

/** DELETE /api/users/blacklist/:targetId — 解除拉黑 */
router.delete(
  '/blacklist/:targetId',
  requireAuth,
  asyncHandler(async (req, res) => {
    await prisma.userBlacklist.deleteMany({
      where: { userId: req.userId!, blockedUserId: req.params.targetId },
    });
    return ok(res, { blocked: false }, '已移出黑名单');
  }),
);

/** GET /api/users/:id/public — 用户公开主页（绝不暴露手机号、身份证号、营业执照私有图） */
router.get(
  '/:id/public',
  optionalAuth,
  asyncHandler(async (req, res) => {
    const targetId = req.params.id;
    const user = await prisma.user.findUnique({
      where: { id: targetId },
      select: {
        id: true,
        nickname: true,
        avatar: true,
        role: true,
        realNameStatus: true,
        identityType: true,
        creditScore: true,
        followersCount: true,
        followingCount: true,
        createdAt: true,
        deletedAt: true,
        merchantCertification: {
          select: { status: true, storeName: true, categoryId: true, certType: true },
        },
      },
    });
    if (!user || user.deletedAt) throw new ApiError(404, '用户不存在');

    const isFollowing = req.userId
      ? Boolean(await prisma.follow.findUnique({ where: { followerId_followingId: { followerId: req.userId, followingId: targetId } } }))
      : false;

    const postsCount = await prisma.post.count({
      where: { userId: targetId, status: 'PUBLISHED', isShadowBanned: false },
    });

    const isMerchant = user.role === 'MERCHANT_VERIFIED' || user.merchantCertification?.status === 'APPROVED';
    const authLabel = isMerchant ? '认证商家' : user.realNameStatus === 'verified' ? '已实名个人' : '清远用户';
    return ok(res, {
      ...user,
      isMerchant,
      authLabel,
      storeName: user.merchantCertification?.storeName ?? null,
      certType: user.merchantCertification?.certType ?? null,
      isFollowing,
      postsCount,
    });
  }),
);

/** GET /api/users/:id/showcase — 用户公开展示的已发布信息（已统一使用大写 PUBLISHED） */
router.get(
  '/:id/showcase',
  optionalAuth,
  asyncHandler(async (req, res) => {
    const posts = await prisma.post.findMany({
      where: { userId: req.params.id, status: 'PUBLISHED', isShadowBanned: false },
      orderBy: [{ isTop: 'desc' }, { refreshedAt: 'desc' }],
      take: 30,
      select: {
        id: true,
        title: true,
        category: true,
        priceType: true,
        priceCents: true,
        priceUnit: true,
        images: true,
        district: true,
        town: true,
        isTop: true,
        isUrgent: true,
        createdAt: true,
      },
    });

    return ok(
      res,
      posts.map((p) => {
        let images: string[] = [];
        try {
          const parsed = JSON.parse(p.images);
          if (Array.isArray(parsed)) images = parsed;
        } catch {
          images = [];
        }
        return {
          ...p,
          price: p.priceCents !== null ? Number((p.priceCents / 100).toFixed(2)) : null,
          images,
        };
      }),
    );
  }),
);

/** POST /api/users/:id/follow — 关注/取消关注 */
router.post(
  '/:id/follow',
  requireAuth,
  asyncHandler(async (req, res) => {
    const targetId = req.params.id;
    const userId = req.userId!;
    if (targetId === userId) throw new ApiError(400, '不能关注自己');

    const existing = await prisma.follow.findUnique({
      where: { followerId_followingId: { followerId: userId, followingId: targetId } },
    });

    if (existing) {
      await prisma.$transaction([
        prisma.follow.delete({ where: { id: existing.id } }),
        prisma.user.update({ where: { id: userId }, data: { followingCount: { decrement: 1 } } }),
        prisma.user.update({ where: { id: targetId }, data: { followersCount: { decrement: 1 } } }),
      ]);
      return ok(res, { isFollowing: false, following: false });
    }

    await prisma.$transaction([
      prisma.follow.create({ data: { followerId: userId, followingId: targetId } }),
      prisma.user.update({ where: { id: userId }, data: { followingCount: { increment: 1 } } }),
      prisma.user.update({ where: { id: targetId }, data: { followersCount: { increment: 1 } } }),
    ]);
    return ok(res, { isFollowing: true, following: true });
  }),
);

/** GET /api/users/:id/followers & /:id/following */
router.get(
  '/:id/followers',
  asyncHandler(async (req, res) => {
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 50) || 50), 100);
    const [rows, total] = await Promise.all([
      prisma.follow.findMany({
        where: { followingId: req.params.id },
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: { follower: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, identityType: true } } },
      }),
      prisma.follow.count({ where: { followingId: req.params.id } }),
    ]);
    return ok(res, { total, page, pageSize, list: rows.map((r) => r.follower) });
  }),
);

router.get(
  '/:id/following',
  asyncHandler(async (req, res) => {
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 50) || 50), 100);
    const [rows, total] = await Promise.all([
      prisma.follow.findMany({
        where: { followerId: req.params.id },
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: { following: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, identityType: true } } },
      }),
      prisma.follow.count({ where: { followerId: req.params.id } }),
    ]);
    return ok(res, { total, page, pageSize, list: rows.map((r) => r.following) });
  }),
);

export default router;
