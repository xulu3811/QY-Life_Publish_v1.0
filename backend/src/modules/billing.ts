import { Router } from 'express';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';
import {
  createQrPaymentOrder,
  getMerchantWechatQrConfig,
  listCommercialSkus,
  submitUserPaymentProof,
} from '../services/payment.js';

const router = Router();

/** GET /api/billing/skus — 公开商品 SKU 定价表（全由服务端统一定价） */
router.get(
  '/skus',
  asyncHandler(async (_req, res) => {
    return ok(
      res,
      listCommercialSkus().map((s) => ({
        ...s,
        priceYuan: (s.priceCents / 100).toFixed(2),
      })),
    );
  }),
);

/** GET /api/billing/wechat-qr — 获取商户微信收款二维码配置 */
router.get(
  '/wechat-qr',
  requireAuth,
  asyncHandler(async (_req, res) => {
    const qr = await getMerchantWechatQrConfig();
    return ok(res, qr);
  }),
);

/** POST /api/billing/orders (兼容旧路径 /create-order) — 创建服务端计价的微信收款码订单 */
const createOrderHandler = asyncHandler(async (req, res) => {
  const body = z
    .object({
      skuCode: z.string().min(1),
      targetPostId: z.string().optional(),
    })
    .parse(req.body);

  const order = await createQrPaymentOrder({
    userId: req.userId!,
    skuCode: body.skuCode,
    targetPostId: body.targetPostId,
  });
  return ok(res, order, '支付订单已生成，请扫码付款并备注核对码');
});

router.post('/orders', requireAuth, createOrderHandler);
router.post('/create-order', requireAuth, createOrderHandler);

/** POST /api/billing/orders/:id/submit-proof — 用户点击“我已完成微信付款”并可选附私有付款截图，实时提醒后台核销 */
router.post(
  '/orders/:id/submit-proof',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        paymentProofUrl: z.string().trim().max(300).optional(),
      })
      .parse(req.body ?? {});

    const result = await submitUserPaymentProof({
      orderId: req.params.id,
      userId: req.userId!,
      paymentProofUrl: body.paymentProofUrl,
    });
    return ok(res, result, result.message);
  }),
);

/** GET /api/billing/orders/my — 我的支付订单列表与核销状态 */
router.get(
  '/orders/my',
  requireAuth,
  asyncHandler(async (req, res) => {
    const orders = await prisma.billingOrder.findMany({
      where: { userId: req.userId! },
      orderBy: { createdAt: 'desc' },
      take: 30,
      select: {
        id: true,
        outTradeNo: true,
        type: true,
        skuCode: true,
        amountCents: true,
        status: true,
        payChannel: true,
        payRemarkCode: true,
        verifiedAt: true,
        rejectReason: true,
        expiresAt: true,
        createdAt: true,
      },
    });
    return ok(res, orders);
  }),
);

/** 彻底禁用旧版无验签客户端自助回调接口 */
router.post(
  '/callback',
  requireAuth,
  asyncHandler(async (_req, _res) => {
    throw new ApiError(403, '安全限制：禁止客户端自助确认收款，请提交付款凭证等待商户确认到账后自动开通');
  }),
);

export default router;
