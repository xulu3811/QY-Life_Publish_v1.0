import { Router } from 'express';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';
import {
  PC_PER_YUAN,
  createQrPaymentOrder,
  listCommercialSkus,
  splitCoinPackage,
} from '../services/payment.js';

const router = Router();

/** GET /api/wallet/info — 查询清远币（PC）余额、累计充值（分）与最近流水 */
router.get(
  '/info',
  requireAuth,
  asyncHandler(async (req, res) => {
    const userId = req.userId!;
    const [wallet, merchantWallet, logs] = await Promise.all([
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
      prisma.walletLog.findMany({
        where: { userId },
        orderBy: { createdAt: 'desc' },
        take: 30,
      }),
    ]);

    return ok(res, {
      coinBalance: wallet.coinBalance,
      exchangeRate: PC_PER_YUAN,
      balanceYuan: Number((wallet.coinBalance / PC_PER_YUAN).toFixed(2)),
      totalRecharged: Number((wallet.totalRechargedCents / 100).toFixed(2)),
      totalRechargedCents: wallet.totalRechargedCents,
      totalRechargedYuan: Number((wallet.totalRechargedCents / 100).toFixed(2)),
      retailCards: merchantWallet.retailCards,
      vipCards: merchantWallet.vipCards,
      logs,
    });
  }),
);

/** GET /api/wallet/logs — 清远币收支流水（分页） */
router.get(
  '/logs',
  requireAuth,
  asyncHandler(async (req, res) => {
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const limit = Math.min(Math.max(1, Number(req.query.limit ?? 20) || 20), 50);
    const [items, total] = await Promise.all([
      prisma.walletLog.findMany({
        where: { userId: req.userId! },
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * limit,
        take: limit,
      }),
      prisma.walletLog.count({ where: { userId: req.userId! } }),
    ]);

    return ok(res, {
      items,
      pagination: {
        page,
        limit,
        total,
        totalPages: Math.max(1, Math.ceil(total / limit)),
      },
    });
  }),
);

/** GET /api/wallet/packages — 清远币充值套餐列表（服务端整数分定价） */
router.get(
  '/packages',
  asyncHandler(async (_req, res) => {
    const dbPackages = await prisma.rechargePackage.findMany({
      where: { isActive: true },
      orderBy: { priceCents: 'asc' },
    });
    if (dbPackages.length > 0) {
      return ok(
        res,
        dbPackages.map((p) => {
          const split = splitCoinPackage(p.priceCents, p.coinsAmount + p.bonusCoins);
          return {
            id: p.id,
            skuCode: p.skuCode,
            name: p.name,
            priceCents: p.priceCents,
            price: Number((p.priceCents / 100).toFixed(2)),
            coinsAmount: split.baseCoins,
            bonusCoins: split.bonusCoins,
            totalCoins: split.totalCoins,
            saveYuan: split.saveYuan,
            exchangeRate: split.exchangeRate,
            isActive: p.isActive,
          };
        }),
      );
    }
    const skus = listCommercialSkus().filter((s) => s.orderType === 'COIN_RECHARGE');
    return ok(
      res,
      skus.map((s, idx) => {
        const split = splitCoinPackage(s.priceCents, s.coinsGrant ?? 0);
        return {
          id: idx + 1,
          skuCode: s.skuCode,
          name: s.name,
          description: s.description,
          priceCents: s.priceCents,
          price: Number((s.priceCents / 100).toFixed(2)),
          coinsAmount: split.baseCoins,
          bonusCoins: split.bonusCoins,
          totalCoins: split.totalCoins,
          saveYuan: split.saveYuan,
          exchangeRate: split.exchangeRate,
          isActive: true,
        };
      }),
    );
  }),
);

/**
 * POST /api/wallet/recharge — 创建微信收款码充值订单
 * 已彻底关闭旧版“调用即免费入账”漏洞：返回商户微信收款二维码与核对码，财务确认到账后即时发币
 */
router.post(
  '/recharge',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        skuCode: z.string().min(1).optional(),
        packageId: z.number().int().positive().optional(),
      })
      .parse(req.body);

    let skuCode = body.skuCode;
    if (!skuCode && body.packageId) {
      const pkg = await prisma.rechargePackage.findUnique({ where: { id: body.packageId } });
      if (!pkg || !pkg.isActive) throw new ApiError(404, '充值套餐不存在或已下架');
      skuCode = pkg.skuCode;
    }
    if (!skuCode) throw new ApiError(400, '请选择有效的充值套餐');

    const orderInfo = await createQrPaymentOrder({ userId: req.userId!, skuCode });
    return ok(res, orderInfo, '订单已生成，请使用微信扫描商户二维码完成付款');
  }),
);

export default router;
