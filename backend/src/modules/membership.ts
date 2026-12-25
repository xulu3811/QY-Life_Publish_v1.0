import { Router } from 'express';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';
import { createQrPaymentOrder, listCommercialSkus } from '../services/payment.js';
import { MONTHLY_FREE_LIMIT, resolveEffectiveTier } from '../middleware/quota.js';

const router = Router();

/** GET /api/membership/plans — 获取全部商业会员套餐（VIP 与认证商家蓝 V） */
router.get(
  '/plans',
  asyncHandler(async (_req, res) => {
    const plans = listCommercialSkus().filter(
      (s) => s.orderType === 'MEMBERSHIP_VIP' || s.orderType === 'MEMBERSHIP_MERCHANT',
    );
    return ok(
      res,
      plans.map((p) => {
        const days = p.durationDays ?? 30;
        const period = days >= 360 ? '年' : days >= 90 ? '季' : '月';
        const limit = MONTHLY_FREE_LIMIT[p.membershipTier ?? 'free'] ?? 10;
        const benefits = [
          `每月享 ${limit} 条同城免费发布额度`,
          `开通即赠 ${p.vipCardsBonus ?? 0} 张月度置顶曝光卡`,
          p.orderType === 'MEMBERSHIP_MERCHANT' ? '认证商家蓝 V 专属标识与优先展示' : '专属 VIP 尊贵标识与优先审核通道',
        ];
        return {
          skuCode: p.skuCode,
          tier: p.membershipTier ?? 'vip',
          name: p.name,
          description: p.description,
          priceCents: p.priceCents,
          price: Number((p.priceCents / 100).toFixed(2)),
          period,
          benefits,
          durationDays: days,
          vipCardsBonus: p.vipCardsBonus ?? 0,
          monthlyPostLimit: limit,
        };
      }),
    );
  }),
);

/** GET /api/membership/status — 获取当前用户实时会员状态与历史订阅 */
router.get(
  '/status',
  requireAuth,
  asyncHandler(async (req, res) => {
    const [user, history] = await Promise.all([
      prisma.user.findUnique({
        where: { id: req.userId! },
        select: { membershipTier: true, membershipUntil: true, vipExpireAt: true },
      }),
      prisma.subscription.findMany({
        where: { userId: req.userId! },
        orderBy: { createdAt: 'desc' },
        take: 10,
      }),
    ]);

    const effectiveTier = user ? resolveEffectiveTier(user) : 'free';
    return ok(res, {
      tier: effectiveTier,
      rawTier: user?.membershipTier ?? 'free',
      membershipUntil: user?.membershipUntil ?? null,
      isActive: effectiveTier !== 'free',
      monthlyPostLimit: MONTHLY_FREE_LIMIT[effectiveTier] ?? 10,
      history,
    });
  }),
);

/**
 * POST /api/membership/subscribe — 创建会员微信二维码收款订单
 * 彻底杜绝 0 元自助刷会员与无限刷曝光卡漏洞；商户确认收款后秒级自动开通会员并 WS 推送
 */
router.post(
  '/subscribe',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        skuCode: z.string().min(1).optional(),
        tier: z.enum(['vip', 'premium', 'merchant_vip_month', 'merchant_vip_quarter']).optional(),
      })
      .parse(req.body);

    const tierToSku: Record<string, string> = {
      vip: 'vip_month',
      premium: 'premium_month',
      merchant_vip_month: 'merchant_vip_month',
      merchant_vip_quarter: 'merchant_vip_quarter',
    };

    const skuCode = body.skuCode || (body.tier ? tierToSku[body.tier] : 'vip_month');
    const orderInfo = await createQrPaymentOrder({ userId: req.userId!, skuCode });
    return ok(res, orderInfo, '会员订单已创建，请使用微信扫描商户收款码付款，确认到账后即刻开通会员');
  }),
);

export default router;
