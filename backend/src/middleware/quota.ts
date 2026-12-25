import type { NextFunction, Request, Response } from 'express';
import { prisma } from '../lib/prisma.js';
import { ApiError } from '../lib/http.js';

export const MONTHLY_FREE_LIMIT: Record<string, number> = {
  free: 10,
  vip: 30,
  premium: 80,
  merchant_vip_month: 50,
  merchant_vip_quarter: 80,
};

export function resolveEffectiveTier(user: { membershipTier: string; membershipUntil: Date | null }): string {
  if (!user.membershipTier || user.membershipTier === 'free') return 'free';
  if (!user.membershipUntil || user.membershipUntil <= new Date()) return 'free';
  return user.membershipTier;
}

export async function getUserMonthlyQuotaSummary(userId: string) {
  const user = await prisma.user.findUnique({
    where: { id: userId },
    include: { merchantCertification: true },
  });
  if (!user) throw new ApiError(404, '用户不存在');

  const now = new Date();
  const monthStart = new Date(now.getFullYear(), now.getMonth(), 1);
  const usedThisMonth = await prisma.post.count({
    where: {
      userId,
      createdAt: { gte: monthStart },
      status: { notIn: ['REJECTED', 'DRAFT', 'TAKEN_DOWN'] },
    },
  });

  const effectiveTier = resolveEffectiveTier(user);
  const monthlyLimit = MONTHLY_FREE_LIMIT[effectiveTier] ?? MONTHLY_FREE_LIMIT.free;
  const remainingMonthly = Math.max(0, monthlyLimit - usedThisMonth);

  return {
    user,
    effectiveTier,
    monthlyLimit,
    usedThisMonth,
    remainingMonthly,
    paidQuota: user.paidQuota,
    totalAvailable: remainingMonthly + user.paidQuota,
  };
}

/** 校验发帖月度配额或付费加量额度（不再包含任何写死手机号特权后门） */
export async function requireQuota(req: Request, _res: Response, next: NextFunction) {
  try {
    const userId = req.userId;
    if (!userId) return next(new ApiError(401, '未登录'));

    const summary = await getUserMonthlyQuotaSummary(userId);
    if (summary.user.status === 'muted') {
      return next(new ApiError(403, '当前账号处于禁言状态，暂不可发布信息'));
    }

    // 草稿保存不消耗发帖额度
    if (req.body?.status === 'DRAFT' || req.body?.isDraft === true) {
      (req as unknown as Record<string, unknown>).quotaSummary = summary;
      return next();
    }

    if (summary.totalAvailable <= 0) {
      return next(
        new ApiError(
          403,
          `本月免费发帖额度（${summary.monthlyLimit} 条）已用完，请开通 VIP 会员或购买发帖额度包`,
        ),
      );
    }

    (req as unknown as Record<string, unknown>).quotaSummary = summary;
    next();
  } catch (err) {
    next(err);
  }
}
