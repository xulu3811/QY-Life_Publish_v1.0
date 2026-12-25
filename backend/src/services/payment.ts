import crypto from 'node:crypto';
import type { Prisma } from '@prisma/client';
import { prisma } from '../lib/prisma.js';
import { ApiError } from '../lib/http.js';
import { env } from '../config/env.js';
import { userWalletService } from './UserWalletService.js';
import { pushToUser } from '../realtime/hub.js';
import { emitAdminEvent } from './adminEvents.js';

export type CommercialOrderType =
  | 'COIN_RECHARGE'
  | 'MEMBERSHIP_VIP'
  | 'MEMBERSHIP_MERCHANT'
  | 'POST_QUOTA'
  | 'POST_TOP';

export interface CommercialSku {
  skuCode: string;
  name: string;
  description: string;
  orderType: CommercialOrderType;
  priceCents: number; // 服务端唯一计价（单位：分）
  membershipTier?: 'vip' | 'premium' | 'merchant_vip_month' | 'merchant_vip_quarter';
  durationDays?: number;
  vipCardsBonus?: number;
  coinsGrant?: number;
  quotaGrant?: number;
  topDays?: number;
}

/** 官方清远币汇率标准：10 PC = 1 元人民币（100 分 = 10 PC） */
export const PC_PER_YUAN = 10;

/** 按 10 PC = 1 元人民币拆分充值套餐的基础币与赠送币，确保前后端与数据库口径 100% 一致 */
export function splitCoinPackage(priceCents: number, totalCoins: number): {
  baseCoins: number;
  bonusCoins: number;
  totalCoins: number;
  saveYuan: number;
  exchangeRate: number;
} {
  const safeTotal = Math.max(0, Math.round(totalCoins));
  const expectedBase = Math.max(0, Math.round((priceCents / 100) * PC_PER_YUAN));
  const baseCoins = Math.min(safeTotal, expectedBase);
  const bonusCoins = Math.max(0, safeTotal - baseCoins);
  const saveYuan = Number((bonusCoins / PC_PER_YUAN).toFixed(2));
  return {
    baseCoins,
    bonusCoins,
    totalCoins: safeTotal,
    saveYuan,
    exchangeRate: PC_PER_YUAN,
  };
}

/** 服务端唯一可信商业 SKU 定价目录（严禁客户端传入价格） */
export const COMMERCIAL_SKUS: Record<string, CommercialSku> = {
  vip_month: {
    skuCode: 'vip_month',
    name: '清远同城 VIP 月卡',
    description: '30天尊贵标识 + 每月30条发帖额度 + 30张曝光卡',
    orderType: 'MEMBERSHIP_VIP',
    priceCents: 1990,
    membershipTier: 'vip',
    durationDays: 30,
    vipCardsBonus: 30,
  },
  premium_month: {
    skuCode: 'premium_month',
    name: '清远同城至尊会员月卡',
    description: '30天至尊标识 + 每月80条发帖额度 + 100张曝光卡',
    orderType: 'MEMBERSHIP_VIP',
    priceCents: 3990,
    membershipTier: 'premium',
    durationDays: 30,
    vipCardsBonus: 100,
  },
  vip_quarter: {
    skuCode: 'vip_quarter',
    name: '清远同城 VIP 季卡',
    description: '90天尊贵标识 + 每月30条发帖额度 + 90张曝光卡',
    orderType: 'MEMBERSHIP_VIP',
    priceCents: 4990,
    membershipTier: 'vip',
    durationDays: 90,
    vipCardsBonus: 90,
  },
  vip_year: {
    skuCode: 'vip_year',
    name: '清远同城年度尊享会员',
    description: '365天超级会员 + 每月80条发帖额度 + 360张曝光卡',
    orderType: 'MEMBERSHIP_VIP',
    priceCents: 16800,
    membershipTier: 'premium',
    durationDays: 365,
    vipCardsBonus: 360,
  },
  merchant_vip_month: {
    skuCode: 'merchant_vip_month',
    name: '认证商家蓝V月卡',
    description: '30天商家蓝V特权 + 每月50条商业发布 + 50张曝光卡',
    orderType: 'MEMBERSHIP_MERCHANT',
    priceCents: 9900,
    membershipTier: 'merchant_vip_month',
    durationDays: 30,
    vipCardsBonus: 50,
  },
  merchant_vip_quarter: {
    skuCode: 'merchant_vip_quarter',
    name: '认证商家蓝V季卡',
    description: '90天商家蓝V特权 + 每月80条商业发布 + 150张曝光卡',
    orderType: 'MEMBERSHIP_MERCHANT',
    priceCents: 26800,
    membershipTier: 'merchant_vip_quarter',
    durationDays: 90,
    vipCardsBonus: 150,
  },
  coin_10: {
    skuCode: 'coin_10',
    name: '100 清远币 (PC)',
    description: '标准汇率 10 PC = 1 元，用于擦亮、急售标签与置顶',
    orderType: 'COIN_RECHARGE',
    priceCents: 1000,
    coinsGrant: 100,
  },
  coin_50: {
    skuCode: 'coin_50',
    name: '550 清远币 (PC)',
    description: '500 PC + 赠 50 PC，立省 ¥5',
    orderType: 'COIN_RECHARGE',
    priceCents: 5000,
    coinsGrant: 550,
  },
  coin_100: {
    skuCode: 'coin_100',
    name: '1200 清远币 (PC)',
    description: '1000 PC + 赠 200 PC，立省 ¥20',
    orderType: 'COIN_RECHARGE',
    priceCents: 10000,
    coinsGrant: 1200,
  },
  post_quota_5: {
    skuCode: 'post_quota_5',
    name: '5条永久发帖额度包',
    description: '个人/商家通用发帖加量包，永久有效',
    orderType: 'POST_QUOTA',
    priceCents: 1500,
    quotaGrant: 5,
  },
  post_top_1d: {
    skuCode: 'post_top_1d',
    name: '信息全城置顶 1 天',
    description: '信息流黄金置顶曝光 24 小时',
    orderType: 'POST_TOP',
    priceCents: 990,
    topDays: 1,
  },
  post_top_7d: {
    skuCode: 'post_top_7d',
    name: '信息全城置顶 7 天',
    description: '信息流黄金置顶曝光 7 天（高性价比）',
    orderType: 'POST_TOP',
    priceCents: 4990,
    topDays: 7,
  },
};

const REMARK_ALPHABET = '23456789ABCDEFGHJKLMNPQRSTUVWXYZ';

/** 生成 6 位清晰无歧义的微信扫码转账核对备注码（如 QY7K2M9A） */
export function generatePayRemarkCode(): string {
  const bytes = crypto.randomBytes(6);
  let suffix = '';
  for (let i = 0; i < 6; i++) {
    suffix += REMARK_ALPHABET[bytes[i] % REMARK_ALPHABET.length];
  }
  return `QY${suffix}`;
}

export function generateOutTradeNo(): string {
  const ts = Date.now().toString();
  const rnd = crypto.randomBytes(4).toString('hex').toUpperCase();
  return `QYL${ts}${rnd}`;
}

export function getCommercialSku(skuCode: string): CommercialSku | null {
  return COMMERCIAL_SKUS[skuCode] ?? null;
}

export function listCommercialSkus(): CommercialSku[] {
  return Object.values(COMMERCIAL_SKUS);
}

/** 读取商户在后台配置的微信收款二维码与说明 */
export async function getMerchantWechatQrConfig(): Promise<{
  qrImageUrl: string;
  merchantName: string;
  instructions: string;
  paymentMode: string;
}> {
  const configs = await prisma.systemConfig.findMany({
    where: {
      key: { in: ['merchant_wechat_qr_url', 'merchant_wechat_qr_name', 'merchant_wechat_qr_note'] },
    },
  });
  const map = new Map(configs.map((c) => [c.key, c.value]));
  return {
    qrImageUrl: map.get('merchant_wechat_qr_url') || '',
    merchantName: map.get('merchant_wechat_qr_name') || '清远同城官方收款商户',
    instructions:
      map.get('merchant_wechat_qr_note') ||
      '请使用微信扫描二维码完成付款，付款备注请填写订单核对码，点击“我已完成付款”后客服收到付款即刻为您开通！',
    paymentMode: env.paymentMode,
  };
}

/**
 * 创建微信二维码收款订单（金额严格由服务端 SKU 决定）
 */
export async function createQrPaymentOrder(params: {
  userId: string;
  skuCode: string;
  targetPostId?: string;
}) {
  const sku = getCommercialSku(params.skuCode);
  if (!sku) {
    throw new ApiError(400, `无效的商品套餐编码: ${params.skuCode}`);
  }

  // 若购买帖子置顶，严格校验帖子归属权（彻底堵死跨用户置顶 IDOR）
  if (sku.orderType === 'POST_TOP') {
    if (!params.targetPostId) {
      throw new ApiError(400, '购买置顶套餐必须指定目标信息 ID');
    }
    const post = await prisma.post.findUnique({ where: { id: params.targetPostId } });
    if (!post) throw new ApiError(404, '目标信息不存在');
    if (post.userId !== params.userId) {
      throw new ApiError(403, '无权为他人发布的信息购买置顶');
    }
  }

  // 复用同一用户 5 分钟以上有效期的同套餐未付款 PENDING 订单，避免反复点开弹窗产生重复空单
  const reusableCutoff = new Date(Date.now() + 5 * 60 * 1000);
  const existingPending = await prisma.billingOrder.findFirst({
    where: {
      userId: params.userId,
      skuCode: sku.skuCode,
      status: 'PENDING',
      expiresAt: { gt: reusableCutoff },
    },
    orderBy: { createdAt: 'desc' },
  });

  const existingMeta = (existingPending?.metadata ?? null) as { targetPostId?: string | null } | null;
  const canReuse =
    existingPending &&
    (existingMeta?.targetPostId ?? null) === (params.targetPostId ?? null);

  const order = canReuse
    ? existingPending
    : await prisma.billingOrder.create({
        data: {
          outTradeNo: generateOutTradeNo(),
          userId: params.userId,
          type: sku.orderType,
          skuCode: sku.skuCode,
          amountCents: sku.priceCents,
          status: 'PENDING',
          payChannel: env.paymentMode,
          payRemarkCode: generatePayRemarkCode(),
          expiresAt: new Date(Date.now() + 30 * 60 * 1000),
          metadata: {
            skuName: sku.name,
            targetPostId: params.targetPostId ?? null,
          },
        },
      });

  const qrConfig = await getMerchantWechatQrConfig();

  return {
    orderId: order.id,
    outTradeNo: order.outTradeNo,
    skuCode: sku.skuCode,
    skuName: sku.name,
    amountCents: order.amountCents,
    amountYuan: (order.amountCents / 100).toFixed(2),
    payRemarkCode: order.payRemarkCode,
    status: order.status,
    expiresAt: order.expiresAt,
    wechatQr: qrConfig,
  };
}

/**
 * 用户扫码转账后提交付款确认/截图凭证（严禁用户端直接置为 PAID，仅置为 AWAITING_VERIFY 并即时推送后台提醒）
 */
export async function submitUserPaymentProof(params: {
  orderId: string;
  userId: string;
  paymentProofUrl?: string;
}) {
  const order = await prisma.billingOrder.findUnique({
    where: { id: params.orderId },
    include: { user: { select: { id: true, nickname: true, phone: true } } },
  });
  if (!order) throw new ApiError(404, '支付订单不存在');
  if (order.userId !== params.userId) throw new ApiError(403, '无权操作他人订单');
  if (order.status === 'PAID') {
    return { orderId: order.id, status: 'PAID', message: '订单已完成开通' };
  }
  if (order.status === 'REJECTED' || order.status === 'EXPIRED') {
    throw new ApiError(400, `订单已处于 ${order.status} 状态，请重新下单`);
  }
  if (order.expiresAt && order.expiresAt < new Date()) {
    await prisma.billingOrder.update({ where: { id: order.id }, data: { status: 'EXPIRED' } });
    throw new ApiError(400, '订单已超时关闭，请重新发起支付');
  }

  const updated = await prisma.billingOrder.update({
    where: { id: order.id },
    data: {
      status: 'AWAITING_VERIFY',
      paymentProofUrl: params.paymentProofUrl ?? order.paymentProofUrl,
    },
  });

  // 实时通知在线管理后台与原生 Android 管理端，实现“收到付款、秒级确认开通”
  const amountYuan = (updated.amountCents / 100).toFixed(2);
  emitAdminEvent({
    type: 'NEW_PAYMENT_PROOF',
    channel: 'PAYMENT_URGENT',
    severity: 'WARNING',
    title: `微信收款待核销 ¥${amountYuan}`,
    body: `${order.user.nickname || '用户'} 已提交付款凭证 · 核销码 ${updated.payRemarkCode}`,
    route: 'approvals/payments',
    targetId: updated.id,
    payload: {
      orderId: updated.id,
      outTradeNo: updated.outTradeNo,
      payRemarkCode: updated.payRemarkCode,
      skuCode: updated.skuCode,
      amountCents: updated.amountCents,
      userNickname: order.user.nickname,
      createdAt: updated.updatedAt,
    },
  });

  return {
    orderId: updated.id,
    status: updated.status,
    payRemarkCode: updated.payRemarkCode,
    message: '已通知商户核对收款，核实到账后将立即为您开通会员/权益',
  };
}

/**
 * 管理员/财务核实微信收款到账后点击“确认收款” → 单事务原子 CAS 幂等开通全部权益 + WS 实时推送客户端
 */
export async function confirmPaymentAndActivate(params: {
  orderId: string;
  adminId: string;
  ip?: string;
  userAgent?: string;
}) {
  const result = await prisma.$transaction(async (tx: Prisma.TransactionClient) => {
    const order = await tx.billingOrder.findUnique({ where: { id: params.orderId } });
    if (!order) throw new ApiError(404, '支付订单不存在');
    if (order.status === 'PAID') {
      throw new ApiError(409, '该订单已完成核销开通，请勿重复操作');
    }
    if (!['PENDING', 'AWAITING_VERIFY'].includes(order.status)) {
      throw new ApiError(400, `订单当前状态 (${order.status}) 不允许核销`);
    }

    const sku = order.skuCode ? getCommercialSku(order.skuCode) : null;
    if (!sku) {
      throw new ApiError(400, `订单关联 SKU (${order.skuCode}) 无效`);
    }

    const now = new Date();
    // 原子 CAS 抢占核销权，杜绝并发双发权益
    const cas = await tx.billingOrder.updateMany({
      where: {
        id: order.id,
        status: { in: ['PENDING', 'AWAITING_VERIFY'] },
      },
      data: {
        status: 'PAID',
        verifiedByAdminId: params.adminId,
        verifiedAt: now,
      },
    });
    if (cas.count === 0) {
      throw new ApiError(409, '订单已被其他管理员核销处理');
    }

    let summaryText = sku.name;
    let newMembershipTier: string | undefined;
    let newMembershipUntil: Date | undefined;

    if (sku.orderType === 'MEMBERSHIP_VIP' || sku.orderType === 'MEMBERSHIP_MERCHANT') {
      const user = await tx.user.findUnique({ where: { id: order.userId } });
      if (!user) throw new ApiError(404, '订单所属用户不存在');

      const baseDate = user.membershipUntil && user.membershipUntil > now ? user.membershipUntil : now;
      const endAt = new Date(baseDate.getTime() + (sku.durationDays ?? 30) * 86_400_000);
      newMembershipTier = sku.membershipTier!;
      newMembershipUntil = endAt;

      await tx.user.update({
        where: { id: order.userId },
        data: {
          membershipTier: newMembershipTier,
          membershipUntil: endAt,
          vipExpireAt: endAt,
        },
      });

      await tx.subscription.create({
        data: {
          userId: order.userId,
          tier: newMembershipTier,
          amountCents: order.amountCents,
          orderId: order.id,
          startAt: now,
          endAt,
        },
      });

      if (sku.vipCardsBonus && sku.vipCardsBonus > 0) {
        const mw = await tx.merchantWallet.upsert({
          where: { merchantId: order.userId },
          create: { merchantId: order.userId, retailCards: 0, vipCards: sku.vipCardsBonus },
          update: { vipCards: { increment: sku.vipCardsBonus } },
        });
        await tx.cardTransaction.create({
          data: {
            userId: order.userId,
            type: 'ADD',
            amount: sku.vipCardsBonus,
            retailBefore: mw.retailCards,
            retailAfter: mw.retailCards,
            vipBefore: mw.vipCards - sku.vipCardsBonus,
            vipAfter: mw.vipCards,
            reason: `核销开通 ${sku.name} 赠送曝光卡`,
          },
        });
      }
      summaryText = `已立即开通【${sku.name}】，有效期至 ${endAt.toISOString().slice(0, 10)}`;
    } else if (sku.orderType === 'COIN_RECHARGE' && sku.coinsGrant) {
      await userWalletService.rewardCoins(
        order.userId,
        sku.coinsGrant,
        'RECHARGE',
        order.id,
        `微信扫码核销充值 ${sku.name}`,
        order.amountCents,
        tx,
      );
      summaryText = `已入账 ${sku.coinsGrant} 清远币（PC）`;
    } else if (sku.orderType === 'POST_QUOTA' && sku.quotaGrant) {
      await tx.user.update({
        where: { id: order.userId },
        data: { paidQuota: { increment: sku.quotaGrant } },
      });
      await tx.quotaLedger.create({
        data: {
          userId: order.userId,
          changeAmount: sku.quotaGrant,
          reason: `ORDER_${order.outTradeNo}`,
        },
      });
      summaryText = `已到账 ${sku.quotaGrant} 条永久发帖额度`;
    } else if (sku.orderType === 'POST_TOP' && sku.topDays) {
      const meta = (order.metadata ?? {}) as { targetPostId?: string };
      if (!meta.targetPostId) throw new ApiError(400, '订单缺少置顶帖子 ID');
      const post = await tx.post.findUnique({ where: { id: meta.targetPostId } });
      if (!post || post.userId !== order.userId) {
        throw new ApiError(400, '目标信息不存在或归属异常');
      }
      const baseEnd = post.topExpireAt && post.topExpireAt > now ? post.topExpireAt : now;
      const topExpireAt = new Date(baseEnd.getTime() + sku.topDays * 86_400_000);
      await tx.post.update({
        where: { id: post.id },
        data: { isTop: true, topScope: 'CITY', topExpireAt, refreshedAt: now },
      });
      await tx.promotionTask.create({
        data: {
          postId: post.id,
          userId: order.userId,
          type: 'TOP',
          scope: 'CITY',
          status: 'ACTIVE',
          startTime: now,
          endTime: topExpireAt,
          config: { orderId: order.id, days: sku.topDays },
        },
      });
      summaryText = `您的信息已置顶 ${sku.topDays} 天`;
    }

    await tx.notification.create({
      data: {
        userId: order.userId,
        type: 'payment',
        title: '收款已确认，权益已即时开通',
        content: `${summaryText}（单号 ${order.outTradeNo}）。`,
      },
    });

    await tx.adminAuditLog.create({
      data: {
        adminId: params.adminId,
        targetType: 'ORDER',
        targetId: order.id,
        actionType: 'CONFIRM_PAYMENT',
        reason: `确认微信收款 ${order.payRemarkCode || order.outTradeNo}（${(order.amountCents / 100).toFixed(2)}元）`,
        afterJson: JSON.stringify({ status: 'PAID', skuCode: order.skuCode, summaryText }),
        ip: params.ip,
        userAgent: params.userAgent,
      },
    });

    return {
      orderId: order.id,
      outTradeNo: order.outTradeNo,
      userId: order.userId,
      skuCode: sku.skuCode,
      skuName: sku.name,
      amountCents: order.amountCents,
      summaryText,
      membershipTier: newMembershipTier,
      membershipUntil: newMembershipUntil,
    };
  });

  // 即时通过 WebSocket 推送到用户端，客户端立即刷新会员与钱包状态
  pushToUser(result.userId, {
    event: 'PAYMENT_CONFIRMED',
    data: {
      orderId: result.orderId,
      outTradeNo: result.outTradeNo,
      skuCode: result.skuCode,
      skuName: result.skuName,
      summaryText: result.summaryText,
      membershipTier: result.membershipTier,
      membershipUntil: result.membershipUntil,
    },
  });

  return result;
}

/** 管理员驳回未到账/凭证异常的收款订单 */
export async function rejectPaymentOrder(params: {
  orderId: string;
  adminId: string;
  reason: string;
  ip?: string;
  userAgent?: string;
}) {
  const order = await prisma.$transaction(async (tx) => {
    const existing = await tx.billingOrder.findUnique({ where: { id: params.orderId } });
    if (!existing) throw new ApiError(404, '支付订单不存在');
    if (existing.status === 'PAID') throw new ApiError(409, '已核销订单不可驳回');

    const updated = await tx.billingOrder.update({
      where: { id: existing.id },
      data: {
        status: 'REJECTED',
        verifiedByAdminId: params.adminId,
        verifiedAt: new Date(),
        rejectReason: params.reason,
      },
    });

    await tx.notification.create({
      data: {
        userId: existing.userId,
        type: 'payment',
        title: '收款核对未通过',
        content: `订单 ${existing.outTradeNo} 未核实到款，原因：${params.reason}`,
      },
    });

    await tx.adminAuditLog.create({
      data: {
        adminId: params.adminId,
        targetType: 'ORDER',
        targetId: existing.id,
        actionType: 'REJECT_PAYMENT',
        reason: params.reason,
        ip: params.ip,
        userAgent: params.userAgent,
      },
    });

    return updated;
  });

  pushToUser(order.userId, {
    event: 'PAYMENT_REJECTED',
    data: { orderId: order.id, reason: params.reason },
  });

  return order;
}

/** 预留微信支付 V3 官方回调验签入口（未来接入企业商户号启用） */
export async function verifyWechatV3Webhook(): Promise<never> {
  throw new ApiError(501, '当前运行于商户微信收款二维码核销模式，微信支付 V3 自动回调尚未启用');
}
