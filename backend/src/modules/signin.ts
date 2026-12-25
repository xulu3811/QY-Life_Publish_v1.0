import { Router } from 'express';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';
import { userWalletService } from '../services/UserWalletService.js';

const router = Router();

/** 严格按中国标准时间 Asia/Shanghai (UTC+8) 计算今日与昨日零点，不受容器 UTC 时区影响 */
function getChinaDayBoundaries(now = new Date()): { todayZero: Date; yesterdayZero: Date } {
  const offsetMs = 8 * 3600_000;
  const cnTime = new Date(now.getTime() + offsetMs);
  const y = cnTime.getUTCFullYear();
  const m = cnTime.getUTCMonth();
  const d = cnTime.getUTCDate();
  const todayZero = new Date(Date.UTC(y, m, d, 0, 0, 0) - offsetMs);
  const yesterdayZero = new Date(todayZero.getTime() - 86_400_000);
  return { todayZero, yesterdayZero };
}

function getSignInRewardCoins(continuousDays: number): number {
  const dayInCycle = ((continuousDays - 1) % 7) + 1;
  const table = [5, 8, 10, 12, 15, 20, 35];
  return table[dayInCycle - 1] ?? 5;
}

/** GET /api/user/signin/status — 查询今日签到状态 */
router.get(
  '/status',
  requireAuth,
  asyncHandler(async (req, res) => {
    const userId = req.userId!;
    const { todayZero } = getChinaDayBoundaries();
    const record = await prisma.userSignInRecord.findUnique({ where: { userId } });
    const signedToday = Boolean(record?.lastSignInDate && record.lastSignInDate >= todayZero);
    return ok(res, {
      is_signed_today: signedToday,
      continuous_days: record?.continuousDays ?? 0,
      signedToday,
      continuousDays: record?.continuousDays ?? 0,
      totalSignInDays: record?.totalSignInDays ?? 0,
      nextRewardCoins: getSignInRewardCoins((record?.continuousDays ?? 0) + 1),
    });
  }),
);

/**
 * POST /api/user/signin & POST /api/user/signin/execute — 每日签到领清远币（PC）
 * 单一原子事务 + 条件 CAS 防并发重复签到 + 同事务入账绝不丢币
 */
const executeSignInHandler = asyncHandler(async (req, res) => {
  const userId = req.userId!;
  const now = new Date();
  const { todayZero, yesterdayZero } = getChinaDayBoundaries(now);

  const result = await prisma.$transaction(async (tx) => {
    let record = await tx.userSignInRecord.findUnique({ where: { userId } });
    if (!record) {
      record = await tx.userSignInRecord.create({
        data: { userId, continuousDays: 0, totalSignInDays: 0, lastSignInDate: null },
      });
    }

    if (record.lastSignInDate && record.lastSignInDate >= todayZero) {
      throw new ApiError(400, '今日已签到，明天再来领取清远币吧');
    }

    const isConsecutive = Boolean(record.lastSignInDate && record.lastSignInDate >= yesterdayZero);
    const nextContinuous = isConsecutive ? record.continuousDays + 1 : 1;
    const rewardCoins = getSignInRewardCoins(nextContinuous);

    // 原子条件 CAS：确保并发签到仅有 1 个请求成功
    const cas = await tx.userSignInRecord.updateMany({
      where: {
        userId,
        OR: [{ lastSignInDate: null }, { lastSignInDate: { lt: todayZero } }],
      },
      data: {
        continuousDays: nextContinuous,
        totalSignInDays: { increment: 1 },
        lastSignInDate: now,
      },
    });
    if (cas.count === 0) {
      throw new ApiError(400, '今日已签到');
    }

    const walletRes = await userWalletService.rewardCoins(
      userId,
      rewardCoins,
      'SIGNIN_REWARD',
      undefined,
      `连续签到第 ${nextContinuous} 天奖励`,
      0,
      tx,
    );

    return {
      success: true,
      reward_coins: rewardCoins,
      current_continuous_days: nextContinuous,
      balance_after: walletRes.balanceAfter,
      continuousDays: nextContinuous,
      totalSignInDays: record.totalSignInDays + 1,
      rewardCoins,
      coinBalance: walletRes.balanceAfter,
    };
  });

  return ok(res, result, `签到成功！获得 ${result.rewardCoins} 清远币`);
});

router.post('/', requireAuth, executeSignInHandler);
router.post('/execute', requireAuth, executeSignInHandler);

export default router;
