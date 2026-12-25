import { Router } from 'express';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';
import { userWalletService } from '../services/UserWalletService.js';

const router = Router();

const COINS_PER_TOP_DAY = 50; // 每日置顶需 50 清远币 或 1 张曝光卡
const COINS_PER_BUMP = 10; // 单次擦亮需 10 清远币
const COINS_PER_URGENT = 20; // 急售角标需 20 清远币

/** GET /api/promotions/stats — 我的曝光卡、清远币与生效中推广统计 */
router.get(
  '/stats',
  requireAuth,
  asyncHandler(async (req, res) => {
    const userId = req.userId!;
    const [wallet, merchantWallet, activeCount, postAgg] = await Promise.all([
      prisma.userWallet.upsert({
        where: { userId },
        create: { userId, coinBalance: 0, totalRechargedCents: 0, version: 0 },
        update: {},
      }),
      prisma.merchantWallet.upsert({
        where: { merchantId: userId },
        create: { merchantId: userId, retailCards: 0, vipCards: 0 },
        update: {},
      }),
      prisma.promotionTask.count({
        where: { userId, status: 'ACTIVE', endTime: { gt: new Date() } },
      }),
      prisma.post.aggregate({
        where: { userId },
        _sum: { viewCount: true, contactRevealCount: true, likeCount: true },
      }),
    ]);

    const totalCards = merchantWallet.vipCards + merchantWallet.retailCards;
    const totalViews = postAgg._sum.viewCount ?? 0;
    const contactViews = postAgg._sum.contactRevealCount ?? 0;
    const totalFavorites = postAgg._sum.likeCount ?? 0;

    return ok(res, {
      totalViews,
      contactViews,
      totalFavorites,
      beatRate: totalViews > 0 ? Math.min(99, 50 + Math.floor(Math.log10(totalViews + 1) * 15)) : 0,
      bumpCards: totalCards,
      pcBalance: wallet.coinBalance,
      coinBalance: wallet.coinBalance,
      vipCards: merchantWallet.vipCards,
      retailCards: merchantWallet.retailCards,
      totalCards,
      activePromotions: activeCount,
      pricing: {
        topCoinsPerDay: COINS_PER_TOP_DAY,
        bumpCoins: COINS_PER_BUMP,
        urgentTagCoins: COINS_PER_URGENT,
      },
    });
  }),
);

/** GET /api/promotions/my — 我的推广任务记录 */
router.get(
  '/my',
  requireAuth,
  asyncHandler(async (req, res) => {
    const tasks = await prisma.promotionTask.findMany({
      where: { userId: req.userId! },
      orderBy: { createdAt: 'desc' },
      take: 30,
      include: {
        post: { select: { id: true, title: true, images: true, category: true, status: true, isTop: true, topExpireAt: true } },
      },
    });
    return ok(res, tasks);
  }),
);

/**
 * POST /api/promotions/buy — 使用曝光卡或清远币（PC）购买帖子置顶/擦亮/急售角标
 * 全流程置于单一原子事务内 + 乐观锁/gte 校验，彻底消除 TOCTOU 并发双花与跨事务丢账
 */
router.post(
  '/buy',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        postId: z.string().min(1),
        type: z.enum(['TOP', 'BUMP', 'TAG']).default('TOP'),
        scope: z.enum(['TOWN', 'DISTRICT', 'CITY']).default('CITY'),
        days: z.number().int().min(1).max(30).nullish().transform((v) => v ?? 1),
        payWith: z.enum(['CARDS', 'COINS']).default('CARDS'),
      })
      .parse(req.body);

    const userId = req.userId!;
    const now = new Date();

    const result = await prisma.$transaction(async (tx) => {
      const post = await tx.post.findUnique({ where: { id: body.postId } });
      if (!post) throw new ApiError(404, '目标信息不存在');
      if (post.userId !== userId) throw new ApiError(403, '只能为自己发布的信息购买推广');
      if (post.status !== 'PUBLISHED') {
        throw new ApiError(400, '仅已审核发布的展示中信息可购买推广');
      }

      if (body.type === 'TOP') {
        if (body.payWith === 'CARDS') {
          const cardsNeeded = body.days;
          const mw = await tx.merchantWallet.findUnique({ where: { merchantId: userId } });
          const vipAvailable = mw?.vipCards ?? 0;
          const retailAvailable = mw?.retailCards ?? 0;
          if (vipAvailable + retailAvailable < cardsNeeded) {
            throw new ApiError(400, `曝光卡不足（需 ${cardsNeeded} 张，当前剩余 ${vipAvailable + retailAvailable} 张）`);
          }

          const deductVip = Math.min(vipAvailable, cardsNeeded);
          const deductRetail = cardsNeeded - deductVip;

          const cas = await tx.merchantWallet.updateMany({
            where: {
              merchantId: userId,
              vipCards: { gte: deductVip },
              retailCards: { gte: deductRetail },
            },
            data: {
              vipCards: { decrement: deductVip },
              retailCards: { decrement: deductRetail },
            },
          });
          if (cas.count === 0) {
            throw new ApiError(409, '账户并发扣费冲突，请重试');
          }

          await tx.cardTransaction.create({
            data: {
              userId,
              type: 'DEDUCT',
              amount: cardsNeeded,
              retailBefore: retailAvailable,
              retailAfter: retailAvailable - deductRetail,
              vipBefore: vipAvailable,
              vipAfter: vipAvailable - deductVip,
              reason: `帖子置顶 ${body.days} 天 (${post.id})`,
            },
          });
        } else {
          const coinCost = body.days * COINS_PER_TOP_DAY;
          try {
            await userWalletService.consumeCoins(userId, coinCost, 'CONSUME_TOP', post.id, `置顶 ${body.days} 天`, tx);
          } catch (err) {
            const msg = (err as Error).message;
            if (msg === 'INSUFFICIENT_BALANCE' || msg === 'WALLET_NOT_FOUND') {
              throw new ApiError(400, `清远币不足（需 ${coinCost} PC）`);
            }
            throw new ApiError(409, '清远币并发扣减冲突，请重试');
          }
        }

        const baseEnd = post.topExpireAt && post.topExpireAt > now ? post.topExpireAt : now;
        const endTime = new Date(baseEnd.getTime() + body.days * 86_400_000);

        await tx.post.update({
          where: { id: post.id },
          data: { isTop: true, topScope: body.scope, topExpireAt: endTime, refreshedAt: now },
        });

        const task = await tx.promotionTask.create({
          data: {
            postId: post.id,
            userId,
            type: 'TOP',
            scope: body.scope,
            status: 'ACTIVE',
            startTime: now,
            endTime,
            config: { days: body.days, payWith: body.payWith },
          },
        });
        return { task, topExpireAt: endTime };
      }

      if (body.type === 'BUMP') {
        try {
          await userWalletService.consumeCoins(userId, COINS_PER_BUMP, 'CONSUME_REFRESH', post.id, '付费擦亮刷新', tx);
        } catch {
          throw new ApiError(400, `清远币不足（擦亮需 ${COINS_PER_BUMP} PC）`);
        }
        await tx.post.update({ where: { id: post.id }, data: { refreshedAt: now } });
        const task = await tx.promotionTask.create({
          data: { postId: post.id, userId, type: 'BUMP', scope: body.scope, status: 'EXPIRED', startTime: now, endTime: now },
        });
        return { task, refreshedAt: now };
      }

      // TAG: 急售/急聘醒目标签
      try {
        await userWalletService.consumeCoins(userId, COINS_PER_URGENT, 'CONSUME_TAG', post.id, '急售醒目标签', tx);
      } catch {
        throw new ApiError(400, `清远币不足（醒目标签需 ${COINS_PER_URGENT} PC）`);
      }
      await tx.post.update({ where: { id: post.id }, data: { isUrgent: true } });
      const endTime = new Date(now.getTime() + 7 * 86_400_000);
      const task = await tx.promotionTask.create({
        data: { postId: post.id, userId, type: 'TAG', scope: body.scope, status: 'ACTIVE', startTime: now, endTime },
      });
      return { task, isUrgent: true };
    });

    return ok(res, result, '推广已立即生效');
  }),
);

/** POST /api/promotions/exchange-cards & /recharge_cards — 使用清远币（PC）兑换永久曝光卡 */
const exchangeCardsHandler = asyncHandler(async (req, res) => {
  const raw = z
    .object({
      count: z.number().int().min(1).max(100).optional(),
      quantity: z.number().int().min(1).max(100).optional(),
    })
    .parse(req.body);
  const count = raw.count ?? raw.quantity;
  if (!count) throw new ApiError(400, '请输入有效的兑换数量');
  const userId = req.userId!;
  const coinCost = count * COINS_PER_TOP_DAY;

  const updated = await prisma.$transaction(async (tx) => {
    try {
      await userWalletService.consumeCoins(userId, coinCost, 'EXCHANGE_CARDS', undefined, `兑换 ${count} 张永久曝光卡`, tx);
    } catch {
      throw new ApiError(400, `清远币不足（兑换 ${count} 张需 ${coinCost} PC）`);
    }

    const prev = await tx.merchantWallet.upsert({
      where: { merchantId: userId },
      create: { merchantId: userId, retailCards: 0, vipCards: 0 },
      update: {},
    });

    const next = await tx.merchantWallet.update({
      where: { merchantId: userId },
      data: { retailCards: { increment: count } },
    });

    await tx.cardTransaction.create({
      data: {
        userId,
        type: 'ADD',
        amount: count,
        retailBefore: prev.retailCards,
        retailAfter: next.retailCards,
        vipBefore: prev.vipCards,
        vipAfter: next.vipCards,
        reason: `消耗 ${coinCost} 清远币兑换永久曝光卡`,
      },
    });
    return next;
  });

  return ok(res, updated, `成功兑换 ${count} 张永久曝光卡`);
});

router.post('/exchange-cards', requireAuth, exchangeCardsHandler);
router.post('/recharge_cards', requireAuth, exchangeCardsHandler);

export default router;
