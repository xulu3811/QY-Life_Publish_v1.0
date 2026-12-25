import { Router } from 'express';
import fs from 'node:fs';
import os from 'node:os';
import bcrypt from 'bcryptjs';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAdminAuth, requireAdminRole } from '../middleware/auth.js';
import { getAuthorizedAdminDevicesSummary } from '../middleware/adminDeviceGuard.js';
import { loginLimiter } from '../middleware/rateLimit.js';
import { signAdminToken, signPrivateFileToken } from '../lib/jwt.js';
import {
  buildOtpAuthUri,
  generateTotpSecret,
  verifyTotpCode,
} from '../lib/totp.js';
import {
  decryptSensitiveField,
  encryptSensitiveField,
  verifyEvidenceChain,
} from '../lib/crypto.js';
import {
  createAdminWsTicket,
  invalidateAdminAuthState,
  invalidateUserAuthState,
  isRedisAvailable,
} from '../lib/redis.js';
import {
  disconnectAdminSockets,
  disconnectAllUserSockets,
  disconnectUserSockets,
  getOnlineStats,
} from '../realtime/hub.js';
import { getAdminEventsSince } from '../services/adminEvents.js';
import {
  confirmPaymentAndActivate,
  getCommercialSku,
  getMerchantWechatQrConfig,
  rejectPaymentOrder,
} from '../services/payment.js';
import { userWalletService } from '../services/UserWalletService.js';
import {
  BUILTIN_SENSITIVE_WORDS,
  dfaEngine,
  SENSITIVE_CATEGORIES,
  SENSITIVE_CATEGORY_CODES,
} from '../services/dfa.js';
import { moderateContent } from '../services/moderation.js';
import { SchemaEngine } from '../services/schema_engine.js';
import { deletePrivateFileSafe } from './upload.js';
import { getPublishPolicy, updatePublishPolicy } from '../services/publishPolicy.js';
import {
  aggregateCategoryStats,
  batchPublishedPostsSchema,
  buildPostUpdatePatch,
  buildPublishedPostsOrderBy,
  buildPublishedPostsWhere,
  resolveCategoryHierarchy,
  updatePublishedPostSchema,
  type CategoryMetaRow,
} from '../services/publishedPostsAdmin.js';
import { QINGYUAN_DISTRICTS } from '../data/qingyuan-geo.js';
import { env } from '../config/env.js';

const router = Router();

const ADMIN_PASSWORD_REGEX = /^(?=.*[A-Za-z])(?=.*\d)[\x21-\x7E]{8,64}$/;
const CATEGORY_ID_REGEX = /^[a-zA-Z0-9_]{2,64}$/;

function safeParseJsonArray(raw: string): string[] {
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.filter((x): x is string => typeof x === 'string') : [];
  } catch {
    return [];
  }
}

function buildPrivatePreviewUrl(fileKey: string | null | undefined, adminId: string): string | null {
  if (!fileKey) return null;
  if (fileKey.startsWith('http://') || fileKey.startsWith('https://')) return fileKey;
  const tok = signPrivateFileToken(fileKey, adminId, 300);
  return `${env.publicBaseUrl}/api/upload/private/${tok}`;
}

// ==================== 管理员登录（独立 AdminUser + 真实 RFC 6238 TOTP） ====================

router.post(
  '/login',
  loginLimiter,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        username: z.string().trim().min(1).max(50),
        password: z.string().min(1).max(64),
        totp: z.string().trim().optional(),
      })
      .parse(req.body);

    const admin = await prisma.adminUser.findUnique({ where: { username: body.username } });
    if (!admin || !admin.isActive) {
      throw new ApiError(401, '账号或密码错误');
    }

    const valid = await bcrypt.compare(body.password, admin.password);
    if (!valid) {
      throw new ApiError(401, '账号或密码错误');
    }

    // 开启了 TOTP 双因子认证的管理员必须完成真实动态口令校验
    if (admin.totpEnabled && admin.totpSecret) {
      if (!body.totp) {
        const tempToken = signAdminToken({
          sub: admin.id,
          username: admin.username,
          role: admin.role,
          tokenVersion: admin.tokenVersion,
          mfaVerified: false,
        });
        return ok(res, { requireTotp: true, tempToken }, '请输入 6 位双因子动态口令');
      }

      const secret = decryptSensitiveField(admin.totpSecret);
      if (!verifyTotpCode(secret, body.totp, 1)) {
        throw new ApiError(401, '双因子动态口令（TOTP）不正确或已过期');
      }
    }

    await prisma.adminUser.update({
      where: { id: admin.id },
      data: { lastLoginAt: new Date(), lastLoginIp: req.adminDeviceId ? `${req.ip || ''} [${req.adminDeviceId}]` : req.ip || '' },
    });

    const token = signAdminToken({
      sub: admin.id,
      username: admin.username,
      role: admin.role,
      tokenVersion: admin.tokenVersion,
      mfaVerified: true,
    });

    return ok(
      res,
      {
        requireTotp: false,
        token,
        admin: {
          id: admin.id,
          username: admin.username,
          role: admin.role,
          totpEnabled: admin.totpEnabled,
        },
      },
      '管理员登录成功',
    );
  }),
);

// ==================== 以下接口全部强制要求独立管理员 JWT ====================
router.use(requireAdminAuth);

/** GET /api/admin/me */
router.get(
  '/me',
  asyncHandler(async (req, res) => {
    const admin = await prisma.adminUser.findUnique({
      where: { id: req.adminId! },
      select: { id: true, username: true, role: true, totpEnabled: true, lastLoginAt: true, lastLoginIp: true },
    });
    if (!admin) throw new ApiError(404, '管理员不存在');
    return ok(res, {
      ...admin,
      currentDevice: req.adminDeviceId
        ? { id: req.adminDeviceId, label: req.adminDeviceName ?? req.adminDeviceId }
        : null,
    });
  }),
);

/** GET /api/admin/security/authorized-devices — 查看当前 3 台授权硬件设备清单与当前终端命中状态 */
router.get(
  '/security/authorized-devices',
  asyncHandler(async (req, res) => {
    return ok(res, {
      enforced: env.adminDeviceLockEnabled,
      currentDeviceId: req.adminDeviceId ?? null,
      currentDeviceLabel: req.adminDeviceName ?? null,
      devices: getAuthorizedAdminDevicesSummary(req.adminDeviceId),
    });
  }),
);

/** POST /api/admin/ws-ticket — 签发 30 秒一次性管理端 WebSocket 握手票据 */
router.post(
  '/ws-ticket',
  asyncHandler(async (req, res) => {
    const ticket = await createAdminWsTicket(req.adminId!, 30);
    return ok(res, { ticket, expiresIn: 30 });
  }),
);

/** GET /api/admin/events/unread — 差量补拉断网期间待审批/运维告警事件 + 权威待办计数 */
router.get(
  '/events/unread',
  asyncHandler(async (req, res) => {
    const sinceSeq = Number(req.query.sinceSeq ?? 0) || 0;
    const limit = Number(req.query.limit ?? 50) || 50;
    const [inbox, pendingPayments, pendingPosts, pendingKyc, pendingMerchants, pendingReports] = await Promise.all([
      getAdminEventsSince(sinceSeq, limit),
      prisma.billingOrder.count({ where: { status: 'AWAITING_VERIFY' } }),
      prisma.post.count({ where: { status: 'PENDING_MANUAL' } }),
      prisma.userKycRecord.count({ where: { status: 'PENDING' } }),
      prisma.merchantCertification.count({ where: { status: 'PENDING_REVIEW' } }),
      prisma.report.count({ where: { status: 'PENDING' } }),
    ]);

    return ok(res, {
      latestSeq: inbox.latestSeq,
      events: inbox.events,
      pendingCounts: {
        payments: pendingPayments,
        posts: pendingPosts,
        kyc: pendingKyc,
        merchants: pendingMerchants,
        reports: pendingReports,
        total: pendingPayments + pendingPosts + pendingKyc + pendingMerchants + pendingReports,
      },
    });
  }),
);

// ==================== TOTP 双因子认证与安全中心 ====================

/** POST /api/admin/security/totp/setup — 生成新 TOTP 密钥（验证通过后才启用） */
router.post(
  '/security/totp/setup',
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        accountName: z.string().trim().min(1).max(100).optional(),
      })
      .parse(req.body ?? {});

    const admin = await prisma.adminUser.findUnique({ where: { id: req.adminId! } });
    if (!admin) throw new ApiError(404, '管理员不存在');

    const secret = generateTotpSecret();
    const accountLabel = body.accountName || admin.username;
    const otpauthUri = buildOtpAuthUri(accountLabel, secret, '清远同城管理台');

    await prisma.adminUser.update({
      where: { id: admin.id },
      data: { totpSecret: encryptSensitiveField(secret) },
    });

    return ok(
      res,
      { secret, otpauthUri, accountName: accountLabel },
      '请使用 Google / Microsoft Authenticator 扫描二维码或录入密钥，随后提交 6 位动态码完成绑定',
    );
  }),
);

/** POST /api/admin/security/totp/verify — 核验 6 位 TOTP 并签发 mfaVerified=true 完整令牌 */
router.post(
  '/security/totp/verify',
  asyncHandler(async (req, res) => {
    const { totp } = z.object({ totp: z.string().trim().regex(/^\d{6}$/, '请输入 6 位数字动态口令') }).parse(req.body);
    const admin = await prisma.adminUser.findUnique({ where: { id: req.adminId! } });
    if (!admin || !admin.totpSecret) {
      throw new ApiError(400, '尚未初始化 TOTP 密钥');
    }

    const secret = decryptSensitiveField(admin.totpSecret);
    if (!verifyTotpCode(secret, totp, 1)) {
      throw new ApiError(401, '动态口令校验失败，请检查设备时间并重试');
    }

    if (!admin.totpEnabled) {
      await prisma.adminUser.update({ where: { id: admin.id }, data: { totpEnabled: true } });
      await invalidateAdminAuthState(admin.id);
    }

    const token = signAdminToken({
      sub: admin.id,
      username: admin.username,
      role: admin.role,
      tokenVersion: admin.tokenVersion,
      mfaVerified: true,
    });

    return ok(res, { token, totpEnabled: true }, '双因子认证验证通过');
  }),
);

/** POST /api/admin/security/password — 修改管理员密码并递增 tokenVersion 踢出旧会话 */
router.post(
  '/security/password',
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        oldPassword: z.string().min(1),
        newPassword: z.string().regex(ADMIN_PASSWORD_REGEX, '新密码须为 8-64 位且同时包含字母与数字'),
      })
      .parse(req.body);

    const admin = await prisma.adminUser.findUnique({ where: { id: req.adminId! } });
    if (!admin) throw new ApiError(404, '管理员不存在');

    const match = await bcrypt.compare(body.oldPassword, admin.password);
    if (!match) throw new ApiError(400, '原密码不正确');

    const newHash = await bcrypt.hash(body.newPassword, 12);
    const updated = await prisma.adminUser.update({
      where: { id: admin.id },
      data: { password: newHash, tokenVersion: { increment: 1 } },
    });
    await invalidateAdminAuthState(admin.id);
    disconnectAdminSockets(admin.id, '管理员密码已修改，旧设备连接已强制下线');

    const token = signAdminToken({
      sub: updated.id,
      username: updated.username,
      role: updated.role,
      tokenVersion: updated.tokenVersion,
      mfaVerified: true,
    });
    return ok(res, { token }, '管理员密码修改成功，其他会话已失效');
  }),
);

/** POST /api/admin/security/force-logout-all — 真·全局强制下线（递增全部用户 tokenVersion + 断开全部 WS） */
router.post(
  '/security/force-logout-all',
  requireAdminRole('superadmin'),
  asyncHandler(async (req, res) => {
    const reason = z.object({ reason: z.string().max(200).default('管理员触发全站紧急会话吊销') }).parse(req.body ?? {}).reason;

    const affected = await prisma.user.updateMany({
      data: { tokenVersion: { increment: 1 } },
    });
    const disconnectedSockets = disconnectAllUserSockets(reason);

    await prisma.adminAuditLog.create({
      data: {
        adminId: req.adminId!,
        targetType: 'SYSTEM',
        targetId: 'ALL_USERS',
        actionType: 'FORCE_LOGOUT_ALL',
        reason,
        afterJson: JSON.stringify({ affectedUsers: affected.count, disconnectedSockets }),
        ip: req.ip,
      },
    });

    return ok(
      res,
      { affectedUsers: affected.count, disconnectedSockets },
      `已强制吊销 ${affected.count} 个用户会话并断开 ${disconnectedSockets} 条在线连接`,
    );
  }),
);

// ==================== 实时运营驾驶舱 & 无 Shell 系统监控 ====================

/** GET /api/admin/dashboard — 与 Admin-Web Dashboard.tsx 字段 100% 对齐的真实统计 */
router.get(
  '/dashboard',
  asyncHandler(async (_req, res) => {
    const now = new Date();
    const todayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate());
    const sevenDaysAgo = new Date(todayStart.getTime() - 6 * 86_400_000);

    const [
      totalUsers,
      newUsers,
      totalMembers,
      verifiedUsers,
      verifiedMerchants,
      todayPosts,
      pendingPosts,
      pendingKyc,
      pendingMerchants,
      pendingPayments,
      pendingReports,
      revenueAgg,
      recentUsers,
      recentPosts,
      recentPaidOrders,
    ] = await Promise.all([
      prisma.user.count({ where: { deletedAt: null } }),
      prisma.user.count({ where: { deletedAt: null, createdAt: { gte: todayStart } } }),
      prisma.user.count({ where: { membershipTier: { not: 'free' }, membershipUntil: { gt: now } } }),
      prisma.user.count({ where: { realNameStatus: 'verified' } }),
      prisma.merchantCertification.count({ where: { status: 'APPROVED' } }),
      prisma.post.count({ where: { createdAt: { gte: todayStart }, status: { not: 'DRAFT' } } }),
      prisma.post.count({ where: { status: 'PENDING_MANUAL' } }),
      prisma.userKycRecord.count({ where: { status: 'PENDING' } }),
      prisma.merchantCertification.count({ where: { status: 'PENDING_REVIEW' } }),
      prisma.billingOrder.count({ where: { status: 'AWAITING_VERIFY' } }),
      prisma.report.count({ where: { status: 'PENDING' } }),
      prisma.billingOrder.aggregate({ where: { status: 'PAID' }, _sum: { amountCents: true } }),
      prisma.user.findMany({ where: { createdAt: { gte: sevenDaysAgo } }, select: { createdAt: true } }),
      prisma.post.findMany({ where: { createdAt: { gte: sevenDaysAgo }, status: { not: 'DRAFT' } }, select: { createdAt: true } }),
      prisma.billingOrder.findMany({
        where: { status: 'PAID', verifiedAt: { gte: sevenDaysAgo } },
        select: { verifiedAt: true, amountCents: true },
      }),
    ]);

    const dayBuckets = new Map<string, { date: string; newUsers: number; posts: number; revenueYuan: number }>();
    for (let i = 6; i >= 0; i--) {
      const d = new Date(todayStart.getTime() - i * 86_400_000);
      const key = `${d.getMonth() + 1}/${d.getDate()}`;
      dayBuckets.set(key, { date: key, newUsers: 0, posts: 0, revenueYuan: 0 });
    }
    const fmtKey = (dt: Date) => `${dt.getMonth() + 1}/${dt.getDate()}`;
    for (const u of recentUsers) {
      const b = dayBuckets.get(fmtKey(u.createdAt));
      if (b) b.newUsers += 1;
    }
    for (const p of recentPosts) {
      const b = dayBuckets.get(fmtKey(p.createdAt));
      if (b) b.posts += 1;
    }
    for (const o of recentPaidOrders) {
      if (!o.verifiedAt) continue;
      const b = dayBuckets.get(fmtKey(o.verifiedAt));
      if (b) b.revenueYuan = Number((b.revenueYuan + o.amountCents / 100).toFixed(2));
    }

    const revenueCents = revenueAgg._sum.amountCents ?? 0;
    const pendingReviews = pendingPosts + pendingKyc + pendingMerchants + pendingPayments + pendingReports;
    const kycPercentage = totalUsers > 0 ? Number(((verifiedUsers / totalUsers) * 100).toFixed(1)) : 0;

    return ok(res, {
      totalUsers,
      newUsers,
      totalMembers,
      kycPercentage,
      verifiedMerchants,
      todayPosts,
      revenueCents,
      revenue: Number((revenueCents / 100).toFixed(2)),
      pendingReviews,
      online: getOnlineStats(),
      details: {
        posts: pendingPosts,
        kyc: pendingKyc,
        merchants: pendingMerchants,
        payments: pendingPayments,
        reports: pendingReports,
      },
      trendData: Array.from(dayBuckets.values()),
    });
  }),
);

/** GET /api/admin/server-status — 使用 Node 原生 API 获取宿主机状态（零 child_process Shell 派生） */
router.get(
  '/server-status',
  asyncHandler(async (_req, res) => {
    const totalMem = os.totalmem();
    const freeMem = os.freemem();
    const usedMem = totalMem - freeMem;
    const memUsagePct = Number(((usedMem / totalMem) * 100).toFixed(1));

    let diskUsagePct = 0;
    let diskFreeGb = 0;
    let diskTotalGb = 0;
    try {
      const stats = fs.statfsSync(process.platform === 'win32' ? 'C:\\' : '/');
      const totalBytes = stats.blocks * stats.bsize;
      const freeBytes = stats.bavail * stats.bsize;
      diskTotalGb = Number((totalBytes / 1024 ** 3).toFixed(1));
      diskFreeGb = Number((freeBytes / 1024 ** 3).toFixed(1));
      diskUsagePct = totalBytes > 0 ? Number((((totalBytes - freeBytes) / totalBytes) * 100).toFixed(1)) : 0;
    } catch {
      /* ignore */
    }

    const procMem = process.memoryUsage();
    return ok(res, {
      hostname: os.hostname(),
      platform: os.platform(),
      uptimeSeconds: Math.floor(os.uptime()),
      processUptimeSeconds: Math.floor(process.uptime()),
      loadAvg: os.loadavg().map((n) => Number(n.toFixed(2))),
      memory: {
        totalMb: Math.round(totalMem / 1024 ** 2),
        usedMb: Math.round(usedMem / 1024 ** 2),
        usagePct: memUsagePct,
        nodeRssMb: Math.round(procMem.rss / 1024 ** 2),
      },
      disk: {
        totalGb: diskTotalGb,
        freeGb: diskFreeGb,
        usagePct: diskUsagePct,
      },
      redisConnected: isRedisAvailable(),
      online: getOnlineStats(),
      paymentMode: env.paymentMode,
      aiModerationEnabled: env.aiModerationEnabled,
    });
  }),
);

// ==================== 平台发布管控策略（未实名用户发布「商品/服务」实时开关） ====================

router.get(
  '/config/publish-policy',
  asyncHandler(async (_req, res) => {
    return ok(res, await getPublishPolicy());
  }),
);

router.put(
  '/config/publish-policy',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        requireRealNameForServicePublish: z.boolean(),
      })
      .parse(req.body);

    const updated = await updatePublishPolicy({
      requireRealNameForServicePublish: body.requireRealNameForServicePublish,
      adminId: req.adminId!,
      ip: req.ip,
    });

    const msg = updated.requireRealNameForServicePublish
      ? '已开启实名发布管控：禁止未实名认证用户发布「商品/服务」'
      : '已关闭实名发布限制：允许未实名认证用户发布「商品/服务」并提交审批中心';

    return ok(res, updated, msg);
  }),
);

// ==================== 商户微信收款二维码配置与秒级核销开通台 ====================

router.get(
  '/payments/wechat-qr',
  requireAdminRole('finance', 'admin'),
  asyncHandler(async (_req, res) => {
    return ok(res, await getMerchantWechatQrConfig());
  }),
);

router.put(
  '/payments/wechat-qr',
  requireAdminRole('finance', 'admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        qrImageUrl: z.string().trim().url('请输入有效的收款码图片地址'),
        merchantName: z.string().trim().min(1).max(60).optional(),
        instructions: z.string().trim().min(1).max(500).optional(),
      })
      .parse(req.body);

    const entries: Array<[string, string]> = [['merchant_wechat_qr_url', body.qrImageUrl]];
    if (body.merchantName) entries.push(['merchant_wechat_qr_name', body.merchantName]);
    if (body.instructions) entries.push(['merchant_wechat_qr_note', body.instructions]);

    await prisma.$transaction([
      ...entries.map(([key, value]) =>
        prisma.systemConfig.upsert({ where: { key }, create: { key, value }, update: { value } }),
      ),
      prisma.adminAuditLog.create({
        data: {
          adminId: req.adminId!,
          targetType: 'CONFIG',
          targetId: 'merchant_wechat_qr',
          actionType: 'UPDATE_CONFIG',
          reason: '更新商户微信收款二维码配置',
          afterJson: JSON.stringify(body),
          ip: req.ip,
        },
      }),
    ]);

    return ok(res, await getMerchantWechatQrConfig(), '商户微信收款二维码已保存');
  }),
);

router.get(
  '/payments/orders',
  requireAdminRole('finance', 'admin'),
  asyncHandler(async (req, res) => {
    const status = typeof req.query.status === 'string' ? req.query.status.trim() : '';
    const q = typeof req.query.q === 'string' ? req.query.q.trim() : '';
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 20) || 20), 50);

    const where = {
      ...(status && status !== 'ALL' ? { status } : {}),
      ...(q
        ? {
            OR: [
              { payRemarkCode: { contains: q, mode: 'insensitive' as const } },
              { outTradeNo: { contains: q, mode: 'insensitive' as const } },
            ],
          }
        : {}),
    };

    const [orders, total] = await Promise.all([
      prisma.billingOrder.findMany({
        where,
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: {
          user: { select: { id: true, nickname: true, phone: true, membershipTier: true } },
          verifiedByAdmin: { select: { id: true, username: true } },
        },
      }),
      prisma.billingOrder.count({ where }),
    ]);

    return ok(res, {
      items: orders.map((o) => {
        const meta = (o.metadata ?? null) as { skuName?: string } | null;
        const skuName = meta?.skuName || (o.skuCode ? getCommercialSku(o.skuCode)?.name : undefined) || o.skuCode || '';
        return {
          ...o,
          orderType: o.type,
          skuName,
          amountYuan: (o.amountCents / 100).toFixed(2),
          paymentProofPreviewUrl: buildPrivatePreviewUrl(o.paymentProofUrl, req.adminId!),
        };
      }),
      total,
      page,
      pageSize,
    });
  }),
);

router.post(
  '/payments/orders/:id/confirm',
  requireAdminRole('finance', 'admin'),
  asyncHandler(async (req, res) => {
    const result = await confirmPaymentAndActivate({
      orderId: req.params.id,
      adminId: req.adminId!,
      ip: req.ip,
      userAgent: req.get('user-agent'),
    });
    return ok(res, result, '已确认收款并实时开通对应会员/权益');
  }),
);

router.post(
  '/payments/orders/:id/reject',
  requireAdminRole('finance', 'admin'),
  asyncHandler(async (req, res) => {
    const { reason } = z.object({ reason: z.string().trim().min(2).max(200) }).parse(req.body);
    const order = await rejectPaymentOrder({
      orderId: req.params.id,
      adminId: req.adminId!,
      reason,
      ip: req.ip,
      userAgent: req.get('user-agent'),
    });
    return ok(res, order, '已驳回收款核验订单');
  }),
);

// ==================== 信息内容审核（分页 + 安全 JSON.parse + 统一大写枚举） ====================

router.get(
  '/posts',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const status = typeof req.query.status === 'string' ? req.query.status.trim().toUpperCase() : 'PENDING_MANUAL';
    const q = typeof req.query.q === 'string' ? req.query.q.trim() : '';
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 20) || 20), 50);

    const where = {
      ...(status && status !== 'ALL' ? { status } : {}),
      ...(q
        ? {
            OR: [
              { title: { contains: q, mode: 'insensitive' as const } },
              { description: { contains: q, mode: 'insensitive' as const } },
            ],
          }
        : {}),
    };

    const [items, total] = await Promise.all([
      prisma.post.findMany({
        where,
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: {
          user: { select: { id: true, nickname: true, phone: true, realNameStatus: true } },
        },
      }),
      prisma.post.count({ where }),
    ]);

    return ok(res, {
      items: items.map((p) => ({
        ...p,
        price: p.priceCents !== null ? Number((p.priceCents / 100).toFixed(2)) : null,
        images: safeParseJsonArray(p.images),
      })),
      total,
      page,
      pageSize,
    });
  }),
);

router.post(
  '/posts/:id/audit',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        action: z.enum(['APPROVE', 'REJECT', 'TAKE_DOWN']),
        reason: z.string().trim().max(200).optional(),
      })
      .parse(req.body);

    const nextStatus =
      body.action === 'APPROVE' ? 'PUBLISHED' : body.action === 'REJECT' ? 'REJECTED' : 'TAKEN_DOWN';
    const auditAction =
      body.action === 'APPROVE' ? 'APPROVE_POST' : body.action === 'REJECT' ? 'REJECT_POST' : 'TAKE_DOWN_POST';

    const post = await prisma.$transaction(async (tx) => {
      const updated = await tx.post.update({
        where: { id: req.params.id },
        data: {
          status: nextStatus,
          reviewNote: body.reason ?? null,
          ...(nextStatus !== 'PUBLISHED' ? { isTop: false, topExpireAt: null } : {}),
        },
      });
      await tx.notification.create({
        data: {
          userId: updated.userId,
          type: 'review',
          title: nextStatus === 'PUBLISHED' ? '信息审核已通过' : '信息审核未通过/已下架',
          content:
            nextStatus === 'PUBLISHED'
              ? `您发布的信息《${updated.title}》已通过审核并上线展示。`
              : `您发布的信息《${updated.title}》未通过或已被下架，原因：${body.reason || '违反社区规范'}。`,
        },
      });
      await tx.adminAuditLog.create({
        data: {
          adminId: req.adminId!,
          targetType: 'POST',
          targetId: updated.id,
          actionType: auditAction,
          reason: body.reason,
          ip: req.ip,
        },
      });
      return updated;
    });

    return ok(res, { id: post.id, status: post.status }, '审核操作已完成');
  }),
);

// ==================== 已发布「商品/服务」全量治理中心（分类查询 / 多维筛选 / 修改 / 单条与批量删减） ====================

function formatAdminPublishedPost(
  p: {
    id: string;
    userId: string;
    publisherType: string;
    merchantId: string | null;
    listingType: string;
    postType: string;
    likeCount: number;
    viewCount: number;
    contactRevealCount: number;
    category: string;
    categoryId: string | null;
    title: string;
    description: string;
    priceType: string;
    priceCents: number | null;
    priceMinCents: number | null;
    priceMaxCents: number | null;
    priceUnit: string | null;
    contactPhone: string | null;
    contactWechat: string | null;
    images: string;
    province: string | null;
    city: string | null;
    district: string | null;
    town: string | null;
    streetAddress: string | null;
    attributes: unknown;
    status: string;
    reviewNote: string | null;
    marketingHook: string | null;
    isFeatured: boolean;
    isUrgent: boolean;
    isTop: boolean;
    topScope: string | null;
    topExpireAt: Date | null;
    isShadowBanned: boolean;
    refreshedAt: Date;
    expireAt: Date | null;
    createdAt: Date;
    updatedAt: Date;
    user?: { id: string; nickname: string; phone: string; realNameStatus: string; role: string } | null;
    merchant?: { id: string; name: string } | null;
  },
  categories: CategoryMetaRow[],
) {
  const catInfo = resolveCategoryHierarchy(categories, p.categoryId || p.category);
  return {
    id: p.id,
    userId: p.userId,
    publisherType: p.publisherType,
    merchantId: p.merchantId,
    listingType: p.listingType,
    postType: p.postType,
    status: p.status,
    title: p.title,
    description: p.description,
    category: p.category,
    categoryId: p.categoryId || p.category,
    categoryName: catInfo.categoryName,
    parentCategoryId: catInfo.parentCategoryId,
    parentCategoryName: catInfo.parentCategoryName,
    priceType: p.priceType,
    priceCents: p.priceCents,
    price: p.priceCents !== null ? Number((p.priceCents / 100).toFixed(2)) : null,
    priceMinCents: p.priceMinCents,
    priceMin: p.priceMinCents !== null ? Number((p.priceMinCents / 100).toFixed(2)) : null,
    priceMaxCents: p.priceMaxCents,
    priceMax: p.priceMaxCents !== null ? Number((p.priceMaxCents / 100).toFixed(2)) : null,
    priceUnit: p.priceUnit,
    district: p.district,
    town: p.town,
    streetAddress: p.streetAddress,
    contactPhone: p.contactPhone,
    contactWechat: p.contactWechat,
    images: safeParseJsonArray(p.images),
    attributes: p.attributes ?? {},
    marketingHook: p.marketingHook,
    reviewNote: p.reviewNote,
    isTop: p.isTop,
    topScope: p.topScope,
    topExpireAt: p.topExpireAt,
    isFeatured: p.isFeatured,
    isUrgent: p.isUrgent,
    isShadowBanned: p.isShadowBanned,
    viewCount: p.viewCount,
    likeCount: p.likeCount,
    contactRevealCount: p.contactRevealCount,
    refreshedAt: p.refreshedAt,
    expireAt: p.expireAt,
    createdAt: p.createdAt,
    updatedAt: p.updatedAt,
    user: p.user ?? null,
    merchant: p.merchant ?? null,
  };
}

async function loadCategoryMetaRows(): Promise<CategoryMetaRow[]> {
  return prisma.category.findMany({
    select: { id: true, name: true, parentId: true, isLeaf: true, isActive: true, sortOrder: true },
    orderBy: [{ sortOrder: 'asc' }, { id: 'asc' }],
  });
}

router.get(
  '/published-posts/meta',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (_req, res) => {
    const categories = await loadCategoryMetaRows();
    const districts = QINGYUAN_DISTRICTS.map((d) => ({
      code: d.code,
      name: d.name,
      towns: d.towns.map((t) => t.name),
    }));
    return ok(res, { categories, districts });
  }),
);

router.get(
  '/published-posts',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 20) || 20), 50);
    const minPriceRaw = req.query.minPrice !== undefined && req.query.minPrice !== '' ? Number(req.query.minPrice) : undefined;
    const maxPriceRaw = req.query.maxPrice !== undefined && req.query.maxPrice !== '' ? Number(req.query.maxPrice) : undefined;

    const categories = await loadCategoryMetaRows();
    const where = buildPublishedPostsWhere(
      {
        status: typeof req.query.status === 'string' ? req.query.status : 'PUBLISHED',
        parentCategory: typeof req.query.parentCategory === 'string' ? req.query.parentCategory : undefined,
        category: typeof req.query.category === 'string' ? req.query.category : undefined,
        listingType: typeof req.query.listingType === 'string' ? req.query.listingType : undefined,
        publisherType: typeof req.query.publisherType === 'string' ? req.query.publisherType : undefined,
        district: typeof req.query.district === 'string' ? req.query.district : undefined,
        town: typeof req.query.town === 'string' ? req.query.town : undefined,
        tag: typeof req.query.tag === 'string' ? req.query.tag : undefined,
        q: typeof req.query.q === 'string' ? req.query.q : undefined,
        minPrice: Number.isFinite(minPriceRaw) ? minPriceRaw : undefined,
        maxPrice: Number.isFinite(maxPriceRaw) ? maxPriceRaw : undefined,
      },
      categories,
    );
    const orderBy = buildPublishedPostsOrderBy(typeof req.query.sortBy === 'string' ? req.query.sortBy : 'latest');

    const publishedBaseWhere = {
      postType: 'CLASSIFIED' as const,
      category: { not: 'sys_dynamic' },
      status: 'PUBLISHED',
    };

    const [items, total, catGroups, listingGroups, topCount, featuredCount, shadowBannedCount] = await Promise.all([
      prisma.post.findMany({
        where,
        orderBy,
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: {
          user: { select: { id: true, nickname: true, phone: true, realNameStatus: true, role: true } },
          merchant: { select: { id: true, name: true } },
        },
      }),
      prisma.post.count({ where }),
      prisma.post.groupBy({
        by: ['category'],
        where: publishedBaseWhere,
        _count: { _all: true },
      }),
      prisma.post.groupBy({
        by: ['listingType'],
        where: publishedBaseWhere,
        _count: { _all: true },
      }),
      prisma.post.count({ where: { ...publishedBaseWhere, isTop: true } }),
      prisma.post.count({ where: { ...publishedBaseWhere, isFeatured: true } }),
      prisma.post.count({ where: { ...publishedBaseWhere, isShadowBanned: true } }),
    ]);

    const { byParentCategory, byCategory } = aggregateCategoryStats(categories, catGroups);
    let goodsCount = 0;
    let serviceCount = 0;
    for (const lg of listingGroups) {
      if (lg.listingType === 'SERVICE') serviceCount += lg._count._all;
      else goodsCount += lg._count._all;
    }

    return ok(res, {
      items: items.map((p) => formatAdminPublishedPost(p, categories)),
      total,
      page,
      pageSize,
      hasMore: page * pageSize < total,
      stats: {
        totalPublished: goodsCount + serviceCount,
        goodsCount,
        serviceCount,
        topCount,
        featuredCount,
        shadowBannedCount,
        byParentCategory,
        byCategory,
      },
    });
  }),
);

router.get(
  '/published-posts/:id',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const [post, categories] = await Promise.all([
      prisma.post.findUnique({
        where: { id: req.params.id },
        include: {
          user: { select: { id: true, nickname: true, phone: true, realNameStatus: true, role: true } },
          merchant: { select: { id: true, name: true } },
        },
      }),
      loadCategoryMetaRows(),
    ]);
    if (!post) throw new ApiError(404, '商品/服务信息不存在');
    return ok(res, formatAdminPublishedPost(post, categories));
  }),
);

router.put(
  '/published-posts/:id',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const body = updatePublishedPostSchema.parse(req.body ?? {});
    const existing = await prisma.post.findUnique({
      where: { id: req.params.id },
    });
    if (!existing) throw new ApiError(404, '商品/服务信息不存在');
    if (existing.postType !== 'CLASSIFIED') {
      throw new ApiError(400, '该记录不是商品/服务分类信息，无法在此模块编辑');
    }

    let validCategoryId: string | undefined;
    if (body.category !== undefined) {
      const cat = await prisma.category.findUnique({ where: { id: body.category }, select: { id: true } });
      if (!cat) throw new ApiError(400, `目标分类不存在：${body.category}`);
      validCategoryId = cat.id;
    }

    const { data, changedFields } = buildPostUpdatePatch(existing, body, validCategoryId);
    if (changedFields.length === 0) {
      const categories = await loadCategoryMetaRows();
      const unchanged = await prisma.post.findUnique({
        where: { id: existing.id },
        include: {
          user: { select: { id: true, nickname: true, phone: true, realNameStatus: true, role: true } },
          merchant: { select: { id: true, name: true } },
        },
      });
      return ok(res, formatAdminPublishedPost(unchanged!, categories), '信息内容未发生变更');
    }

    const beforeSnapshot = {
      title: existing.title,
      category: existing.category,
      listingType: existing.listingType,
      priceType: existing.priceType,
      priceCents: existing.priceCents,
      district: existing.district,
      town: existing.town,
      status: existing.status,
      isTop: existing.isTop,
      isFeatured: existing.isFeatured,
      isUrgent: existing.isUrgent,
      isShadowBanned: existing.isShadowBanned,
      imagesCount: safeParseJsonArray(existing.images).length,
    };

    const updated = await prisma.$transaction(async (tx) => {
      const saved = await tx.post.update({
        where: { id: existing.id },
        data,
        include: {
          user: { select: { id: true, nickname: true, phone: true, realNameStatus: true, role: true } },
          merchant: { select: { id: true, name: true } },
        },
      });

      const afterSnapshot = {
        title: saved.title,
        category: saved.category,
        listingType: saved.listingType,
        priceType: saved.priceType,
        priceCents: saved.priceCents,
        district: saved.district,
        town: saved.town,
        status: saved.status,
        isTop: saved.isTop,
        isFeatured: saved.isFeatured,
        isUrgent: saved.isUrgent,
        isShadowBanned: saved.isShadowBanned,
        imagesCount: safeParseJsonArray(saved.images).length,
        changedFields,
      };

      await tx.adminAuditLog.create({
        data: {
          adminId: req.adminId!,
          targetType: 'POST',
          targetId: saved.id,
          actionType: 'UPDATE_POST',
          reason: body.reason || `修改已发布商品/服务信息（变更字段：${changedFields.join(', ')}）`,
          beforeJson: JSON.stringify(beforeSnapshot),
          afterJson: JSON.stringify(afterSnapshot),
          ip: req.ip,
        },
      });

      if (body.notifyUser || (body.status && body.status !== existing.status)) {
        const statusDesc =
          saved.status === 'TAKEN_DOWN'
            ? '已被平台下架'
            : saved.status === 'PAUSED'
              ? '已被平台暂停展示'
              : '信息内容已由平台运营人员更新维护';
        await tx.notification.create({
          data: {
            userId: saved.userId,
            type: 'review',
            title: '您发布的商品/服务信息已更新',
            content: `您发布的《${saved.title}》${statusDesc}${body.reason ? `，说明：${body.reason}` : ''}。`,
          },
        });
      }

      return saved;
    });

    const categories = await loadCategoryMetaRows();
    return ok(res, formatAdminPublishedPost(updated, categories), '已保存修改并记录审计日志');
  }),
);

router.delete(
  '/published-posts/:id',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const queryReason = typeof req.query.reason === 'string' ? req.query.reason.trim() : '';
    const bodyReason =
      req.body && typeof req.body === 'object' && typeof (req.body as { reason?: unknown }).reason === 'string'
        ? (req.body as { reason: string }).reason.trim()
        : '';
    const reason = (bodyReason || queryReason || '管理员执行商品/服务信息永久删减').slice(0, 200);

    const existing = await prisma.post.findUnique({ where: { id: req.params.id } });
    if (!existing) throw new ApiError(404, '商品/服务信息不存在或已被删除');
    if (existing.postType !== 'CLASSIFIED') {
      throw new ApiError(400, '该记录不是商品/服务分类信息');
    }

    const beforeSnapshot = {
      id: existing.id,
      userId: existing.userId,
      title: existing.title,
      description: existing.description.slice(0, 500),
      category: existing.category,
      listingType: existing.listingType,
      priceCents: existing.priceCents,
      district: existing.district,
      town: existing.town,
      status: existing.status,
      images: safeParseJsonArray(existing.images),
      createdAt: existing.createdAt,
    };

    await prisma.$transaction(async (tx) => {
      await tx.notification.create({
        data: {
          userId: existing.userId,
          type: 'review',
          title: '您发布的商品/服务信息已被移除',
          content: `您发布的信息《${existing.title}》已被平台管理员删除，原因：${reason}。`,
        },
      });
      await tx.report.updateMany({
        where: { targetType: 'POST', targetId: existing.id, status: 'PENDING' },
        data: { status: 'RESOLVED', handledBy: req.adminId!, handleNote: `目标信息已删除：${reason}` },
      });
      await tx.adminAuditLog.create({
        data: {
          adminId: req.adminId!,
          targetType: 'POST',
          targetId: existing.id,
          actionType: 'DELETE_POST',
          reason,
          beforeJson: JSON.stringify(beforeSnapshot),
          ip: req.ip,
        },
      });
      await tx.post.delete({ where: { id: existing.id } });
    });

    return ok(res, { id: existing.id, deleted: true }, '已永久删除该商品/服务信息并记入审计存证');
  }),
);

router.post(
  '/published-posts/batch',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const body = batchPublishedPostsSchema.parse(req.body ?? {});
    const uniqueIds = Array.from(new Set(body.ids));

    const targets = await prisma.post.findMany({
      where: { id: { in: uniqueIds }, postType: 'CLASSIFIED' },
      select: { id: true, userId: true, title: true, category: true, listingType: true, status: true },
    });
    if (targets.length === 0) {
      throw new ApiError(404, '未找到可操作的商品/服务信息');
    }

    let validCategoryId: string | undefined;
    if (body.action === 'SET_CATEGORY') {
      const cat = await prisma.category.findUnique({ where: { id: body.category! }, select: { id: true, name: true } });
      if (!cat) throw new ApiError(400, `目标分类不存在：${body.category}`);
      validCategoryId = cat.id;
    }

    const foundIds = targets.map((t) => t.id);
    const reason = body.reason || `批量执行 ${body.action}（共 ${foundIds.length} 条）`;

    const affectedCount = await prisma.$transaction(async (tx) => {
      if (body.action === 'TAKE_DOWN') {
        const updated = await tx.post.updateMany({
          where: { id: { in: foundIds } },
          data: { status: 'TAKEN_DOWN', isTop: false, topExpireAt: null, reviewNote: reason },
        });
        await tx.notification.createMany({
          data: targets.map((t) => ({
            userId: t.userId,
            type: 'review',
            title: '您发布的信息已被下架',
            content: `您发布的信息《${t.title}》已被管理员下架，原因：${reason}。`,
          })),
        });
        await tx.adminAuditLog.create({
          data: {
            adminId: req.adminId!,
            targetType: 'POST',
            targetId: foundIds.slice(0, 5).join(','),
            actionType: 'TAKE_DOWN_POST',
            reason,
            beforeJson: JSON.stringify(targets),
            afterJson: JSON.stringify({ action: 'TAKE_DOWN', affectedCount: updated.count }),
            ip: req.ip,
          },
        });
        return updated.count;
      }

      if (body.action === 'RESTORE') {
        const updated = await tx.post.updateMany({
          where: { id: { in: foundIds } },
          data: { status: 'PUBLISHED', reviewNote: null },
        });
        await tx.adminAuditLog.create({
          data: {
            adminId: req.adminId!,
            targetType: 'POST',
            targetId: foundIds.slice(0, 5).join(','),
            actionType: 'APPROVE_POST',
            reason,
            beforeJson: JSON.stringify(targets),
            afterJson: JSON.stringify({ action: 'RESTORE', affectedCount: updated.count }),
            ip: req.ip,
          },
        });
        return updated.count;
      }

      if (body.action === 'SET_CATEGORY') {
        const updated = await tx.post.updateMany({
          where: { id: { in: foundIds } },
          data: { category: validCategoryId!, categoryId: validCategoryId! },
        });
        await tx.adminAuditLog.create({
          data: {
            adminId: req.adminId!,
            targetType: 'POST',
            targetId: foundIds.slice(0, 5).join(','),
            actionType: 'UPDATE_POST',
            reason,
            beforeJson: JSON.stringify(targets),
            afterJson: JSON.stringify({ action: 'SET_CATEGORY', category: validCategoryId, affectedCount: updated.count }),
            ip: req.ip,
          },
        });
        return updated.count;
      }

      if (body.action === 'SET_LISTING_TYPE') {
        const updated = await tx.post.updateMany({
          where: { id: { in: foundIds } },
          data: { listingType: body.listingType! },
        });
        await tx.adminAuditLog.create({
          data: {
            adminId: req.adminId!,
            targetType: 'POST',
            targetId: foundIds.slice(0, 5).join(','),
            actionType: 'UPDATE_POST',
            reason,
            beforeJson: JSON.stringify(targets),
            afterJson: JSON.stringify({ action: 'SET_LISTING_TYPE', listingType: body.listingType, affectedCount: updated.count }),
            ip: req.ip,
          },
        });
        return updated.count;
      }

      // DELETE
      await tx.notification.createMany({
        data: targets.map((t) => ({
          userId: t.userId,
          type: 'review',
          title: '您发布的信息已被移除',
          content: `您发布的信息《${t.title}》已被管理员删除，原因：${reason}。`,
        })),
      });
      await tx.report.updateMany({
        where: { targetType: 'POST', targetId: { in: foundIds }, status: 'PENDING' },
        data: { status: 'RESOLVED', handledBy: req.adminId!, handleNote: `目标信息已批量删除：${reason}` },
      });
      await tx.adminAuditLog.create({
        data: {
          adminId: req.adminId!,
          targetType: 'POST',
          targetId: foundIds.slice(0, 5).join(','),
          actionType: 'DELETE_POST',
          reason,
          beforeJson: JSON.stringify(targets),
          afterJson: JSON.stringify({ action: 'DELETE', affectedCount: foundIds.length }),
          ip: req.ip,
        },
      });
      const deleted = await tx.post.deleteMany({ where: { id: { in: foundIds } } });
      return deleted.count;
    });

    return ok(res, { affectedCount, action: body.action }, `批量操作已完成（共处理 ${affectedCount} 条）`);
  }),
);

// ==================== 实名 KYC 审核（私有签名预览 + 驳回物理销毁原图） ====================

router.get(
  '/kyc',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const status = typeof req.query.status === 'string' ? req.query.status.trim().toUpperCase() : 'PENDING';
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 20) || 20), 50);

    const where = status === 'ALL' ? {} : { status };
    const [records, total] = await Promise.all([
      prisma.userKycRecord.findMany({
        where,
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: {
          user: { select: { id: true, nickname: true, phone: true, realNameStatus: true } },
        },
      }),
      prisma.userKycRecord.count({ where }),
    ]);

    return ok(res, {
      items: records.map((r) => ({
        id: r.id,
        userId: r.userId,
        user: r.user,
        realName: r.realNameEncrypted ? decryptSensitiveField(r.realNameEncrypted) : '',
        idCardMasked: r.idCardMasked,
        status: r.status,
        reviewNote: r.reviewNote,
        createdAt: r.createdAt,
        frontPreviewUrl: r.status === 'PENDING' ? buildPrivatePreviewUrl(r.frontPrivateKey, req.adminId!) : null,
        backPreviewUrl: r.status === 'PENDING' ? buildPrivatePreviewUrl(r.backPrivateKey, req.adminId!) : null,
        handheldPreviewUrl: r.status === 'PENDING' ? buildPrivatePreviewUrl(r.handheldPrivateKey, req.adminId!) : null,
      })),
      total,
      page,
      pageSize,
    });
  }),
);

router.post(
  '/kyc/:id/audit',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        action: z.enum(['APPROVE', 'REJECT']),
        reason: z.string().trim().max(200).optional(),
      })
      .parse(req.body);

    const record = await prisma.userKycRecord.findUnique({ where: { id: req.params.id } });
    if (!record) throw new ApiError(404, '实名审核记录不存在');

    if (body.action === 'APPROVE') {
      await prisma.$transaction([
        prisma.userKycRecord.update({
          where: { id: record.id },
          data: { status: 'APPROVED', reviewedByAdminId: req.adminId!, reviewedAt: new Date(), reviewNote: body.reason ?? null },
        }),
        prisma.user.update({
          where: { id: record.userId },
          data: {
            realNameStatus: 'verified',
            realNameEncrypted: record.realNameEncrypted,
            idCardHmac: record.idCardHmac,
            idCardMasked: record.idCardMasked,
          },
        }),
        prisma.notification.create({
          data: {
            userId: record.userId,
            type: 'review',
            title: '实名认证已通过',
            content: '您的实名认证已通过审核，现已解锁全站分类信息发布权限。',
          },
        }),
        prisma.adminAuditLog.create({
          data: {
            adminId: req.adminId!,
            targetType: 'KYC',
            targetId: record.id,
            actionType: 'APPROVE_REAL_NAME',
            reason: body.reason,
            ip: req.ip,
          },
        }),
      ]);
      return ok(res, { status: 'APPROVED' }, '已通过实名认证');
    }

    // 驳回后立即物理删除私有证件照并清空键引用，遵守最小留存原则
    deletePrivateFileSafe(record.frontPrivateKey);
    deletePrivateFileSafe(record.backPrivateKey);
    deletePrivateFileSafe(record.handheldPrivateKey);

    await prisma.$transaction([
      prisma.userKycRecord.update({
        where: { id: record.id },
        data: {
          status: 'REJECTED',
          frontPrivateKey: null,
          backPrivateKey: null,
          handheldPrivateKey: null,
          reviewedByAdminId: req.adminId!,
          reviewedAt: new Date(),
          reviewNote: body.reason || '证件模糊或信息不符',
        },
      }),
      prisma.user.update({
        where: { id: record.userId },
        data: { realNameStatus: 'rejected' },
      }),
      prisma.notification.create({
        data: {
          userId: record.userId,
          type: 'review',
          title: '实名认证未通过',
          content: `您的实名认证未通过，原因：${body.reason || '证件模糊或信息不符'}，请重新上传。`,
        },
      }),
      prisma.adminAuditLog.create({
        data: {
          adminId: req.adminId!,
          targetType: 'KYC',
          targetId: record.id,
          actionType: 'REJECT_REAL_NAME',
          reason: body.reason,
          ip: req.ip,
        },
      }),
    ]);

    return ok(res, { status: 'REJECTED' }, '已驳回实名申请并销毁原始证件照');
  }),
);

// ==================== 认证商家蓝 V 入驻审核与门店管理 ====================

router.get(
  '/merchants/certify',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const status = typeof req.query.status === 'string' ? req.query.status.trim().toUpperCase() : 'PENDING_REVIEW';
    const items = await prisma.merchantCertification.findMany({
      where: status === 'ALL' ? {} : { status: status as never },
      orderBy: { createdAt: 'desc' },
      take: 50,
      include: { user: { select: { id: true, nickname: true, phone: true } } },
    });

    return ok(
      res,
      items.map((c) => ({
        ...c,
        storePhotos: safeParseJsonArray(c.storePhotos),
        licensePreviewUrl: buildPrivatePreviewUrl(c.businessLicenseKey, req.adminId!),
      })),
    );
  }),
);

router.post(
  '/merchants/certify/:id/audit',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        action: z.enum(['APPROVE', 'REJECT', 'REVOKE']),
        reason: z.string().trim().max(200).optional(),
      })
      .parse(req.body);

    const cert = await prisma.merchantCertification.findUnique({ where: { id: req.params.id } });
    if (!cert) throw new ApiError(404, '商家入驻申请不存在');

    if (body.action === 'APPROVE') {
      const expireAt = new Date(Date.now() + 365 * 86_400_000);
      await prisma.$transaction(async (tx) => {
        await tx.merchantCertification.update({
          where: { id: cert.id },
          data: { status: 'APPROVED', rejectReason: null, expireAt, lastConfirmedAt: new Date() },
        });
        await tx.user.update({
          where: { id: cert.userId },
          data: { role: 'MERCHANT_VERIFIED' },
        });
        const existingMerchant = await tx.merchant.findFirst({ where: { ownerId: cert.userId } });
        if (!existingMerchant) {
          const photos = safeParseJsonArray(cert.storePhotos);
          await tx.merchant.create({
            data: {
              ownerId: cert.userId,
              name: cert.storeName,
              category: cert.categoryId,
              phone: cert.contactPhone,
              logo: photos[0] || '',
              banner: photos[0] || '',
              description: `${cert.storeName}（清远同城蓝V认证商家）`,
              address: '广东省清远市',
              province: '广东省',
              city: '清远市',
              status: 'active',
            },
          });
        }
        await tx.adminAuditLog.create({
          data: {
            adminId: req.adminId!,
            targetType: 'MERCHANT',
            targetId: cert.id,
            actionType: 'APPROVE_MERCHANT',
            reason: body.reason,
            ip: req.ip,
          },
        });
      });
      return ok(res, { status: 'APPROVED' }, '已批准商家蓝 V 认证并同步生成认证主页');
    }

    const nextStatus = body.action === 'REJECT' ? 'REJECTED' : 'REVOKED';
    await prisma.$transaction([
      prisma.merchantCertification.update({
        where: { id: cert.id },
        data: { status: nextStatus, rejectReason: body.reason || '资质不符合要求' },
      }),
      prisma.user.update({
        where: { id: cert.userId },
        data: { role: 'USER_PERSONAL' },
      }),
      prisma.merchant.updateMany({
        where: { ownerId: cert.userId },
        data: { status: 'offline' },
      }),
      prisma.adminAuditLog.create({
        data: {
          adminId: req.adminId!,
          targetType: 'MERCHANT',
          targetId: cert.id,
          actionType: body.action === 'REJECT' ? 'REJECT_MERCHANT' : 'REVOKE_MERCHANT',
          reason: body.reason,
          ip: req.ip,
        },
      }),
    ]);

    return ok(res, { status: nextStatus }, body.action === 'REJECT' ? '已驳回入驻申请' : '已吊销商家蓝 V 认证');
  }),
);

router.get(
  '/merchants',
  asyncHandler(async (_req, res) => {
    const items = await prisma.merchant.findMany({
      orderBy: { createdAt: 'desc' },
      take: 100,
    });
    return ok(res, items);
  }),
);

router.patch(
  '/merchants/:id/status',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const { status } = z.object({ status: z.enum(['active', 'offline']) }).parse(req.body);
    const updated = await prisma.merchant.update({ where: { id: req.params.id }, data: { status } });
    return ok(res, updated);
  }),
);

// ==================== 用户治理（零 passwordHash 泄露、封号秒级断连下架、审计调币） ====================

router.get(
  '/users',
  asyncHandler(async (req, res) => {
    const q = typeof req.query.q === 'string' ? req.query.q.trim() : '';
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 20) || 20), 50);

    const where = {
      deletedAt: null,
      ...(q
        ? {
            OR: [
              { nickname: { contains: q, mode: 'insensitive' as const } },
              { phone: { contains: q } },
            ],
          }
        : {}),
    };

    const [items, total] = await Promise.all([
      prisma.user.findMany({
        where,
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        select: {
          id: true,
          phone: true,
          nickname: true,
          avatar: true,
          role: true,
          status: true,
          membershipTier: true,
          membershipUntil: true,
          realNameStatus: true,
          idCardMasked: true,
          freeQuota: true,
          paidQuota: true,
          createdAt: true,
          wallet: { select: { coinBalance: true, totalRechargedCents: true } },
        },
      }),
      prisma.user.count({ where }),
    ]);

    return ok(res, { items, total, page, pageSize });
  }),
);

router.put(
  '/users/:id/status',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        status: z.enum(['active', 'muted', 'banned']),
        reason: z.string().trim().max(200).optional(),
      })
      .parse(req.body);

    const userId = req.params.id;
    await prisma.$transaction(async (tx) => {
      await tx.user.update({
        where: { id: userId },
        data: {
          status: body.status,
          ...(body.status === 'banned' ? { tokenVersion: { increment: 1 } } : {}),
        },
      });
      if (body.status === 'banned') {
        await tx.post.updateMany({
          where: { userId, status: 'PUBLISHED' },
          data: { status: 'TAKEN_DOWN', isTop: false, topExpireAt: null, reviewNote: body.reason || '账号封禁联动下架' },
        });
      }
      await tx.adminAuditLog.create({
        data: {
          adminId: req.adminId!,
          targetType: 'USER',
          targetId: userId,
          actionType: body.status === 'banned' ? 'BAN_USER' : 'UNBAN_USER',
          reason: body.reason || `状态变更为 ${body.status}`,
          ip: req.ip,
        },
      });
    });

    await invalidateUserAuthState(userId);
    if (body.status === 'banned') {
      disconnectUserSockets(userId, '您的账号因违规已被管理员封禁');
    }
    return ok(res, { userId, status: body.status }, '用户状态已更新并实时生效');
  }),
);

router.put(
  '/users/:id/coins',
  requireAdminRole('finance'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        deltaCoins: z.number().int().min(-100_000).max(100_000).refine((n) => n !== 0, '调整值不能为 0'),
        reason: z.string().trim().min(2, '财务调账必须填写明确原因').max(200),
      })
      .parse(req.body);

    const userId = req.params.id;
    const balanceAfter = await prisma.$transaction(async (tx) => {
      const resCoin =
        body.deltaCoins > 0
          ? await userWalletService.rewardCoins(userId, body.deltaCoins, 'ADMIN_ADJUST', undefined, body.reason, 0, tx)
          : await userWalletService.consumeCoins(userId, Math.abs(body.deltaCoins), 'ADMIN_ADJUST', undefined, body.reason, tx);

      await tx.adminAuditLog.create({
        data: {
          adminId: req.adminId!,
          targetType: 'USER',
          targetId: userId,
          actionType: 'ADJUST_COINS',
          reason: body.reason,
          afterJson: JSON.stringify({ deltaCoins: body.deltaCoins, balanceAfter: resCoin.balanceAfter }),
          ip: req.ip,
        },
      });
      return resCoin.balanceAfter;
    });

    return ok(res, { userId, coinBalance: balanceAfter }, '清远币调账已记入审计账本');
  }),
);

router.put(
  '/users/:id/quota',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        freeQuota: z.number().int().min(0).max(1000).optional(),
        paidQuota: z.number().int().min(0).max(10000).optional(),
      })
      .parse(req.body);

    const updated = await prisma.user.update({
      where: { id: req.params.id },
      data: {
        ...(body.freeQuota !== undefined ? { freeQuota: body.freeQuota } : {}),
        ...(body.paidQuota !== undefined ? { paidQuota: body.paidQuota } : {}),
      },
      select: { id: true, freeQuota: true, paidQuota: true },
    });
    return ok(res, updated, '配额已更新');
  }),
);

// ==================== 分类与免发版动态 Schema 管理 ====================

router.get(
  '/categories',
  asyncHandler(async (_req, res) => {
    const list = await prisma.category.findMany({ orderBy: [{ sortOrder: 'asc' }, { createdAt: 'asc' }] });
    return ok(
      res,
      list.map((c) => ({
        ...c,
        resolvedSchema: SchemaEngine.resolveCategorySchema(c.id, c.attributeSchema),
      })),
    );
  }),
);

router.post(
  '/categories',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        id: z.string().regex(CATEGORY_ID_REGEX, '分类 ID 仅允许 2-64 位字母、数字与下划线'),
        name: z.string().trim().min(1).max(40),
        parentId: z.string().nullable().optional(),
        iconUrl: z.string().max(300).optional(),
        sortOrder: z.number().int().default(0),
        isLeaf: z.boolean().default(false),
        isActive: z.boolean().default(true),
        isHot: z.boolean().default(false),
        attributeSchema: z.string().default('[]'),
      })
      .parse(req.body);

    // 校验 attributeSchema JSON 合法性
    try {
      const parsed = JSON.parse(body.attributeSchema);
      if (!Array.isArray(parsed)) throw new Error();
    } catch {
      throw new ApiError(400, 'attributeSchema 必须是合法的 JSON 数组');
    }

    const created = await prisma.category.create({ data: body });
    return ok(res, created, '分类已创建');
  }),
);

router.put(
  '/categories/:id',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        name: z.string().trim().min(1).max(40).optional(),
        iconUrl: z.string().max(300).nullable().optional(),
        sortOrder: z.number().int().optional(),
        isLeaf: z.boolean().optional(),
        isActive: z.boolean().optional(),
        isHot: z.boolean().optional(),
        attributeSchema: z.string().optional(),
      })
      .parse(req.body);

    if (body.attributeSchema !== undefined) {
      try {
        const parsed = JSON.parse(body.attributeSchema);
        if (!Array.isArray(parsed)) throw new Error();
      } catch {
        throw new ApiError(400, 'attributeSchema 必须是合法的 JSON 数组');
      }
    }

    const updated = await prisma.category.update({ where: { id: req.params.id }, data: body });
    return ok(res, updated, '分类已更新');
  }),
);

router.delete(
  '/categories/:id',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    await prisma.category.delete({ where: { id: req.params.id } });
    return ok(res, { deleted: true });
  }),
);

// ==================== 敏感词热更新、合规模拟检测、举报工单、审计日志与聊天存证链验真 ====================

const SensitiveCategoryEnum = z.enum(SENSITIVE_CATEGORY_CODES);

router.get(
  '/sensitive-words/meta',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (_req, res) => {
    const grouped = await prisma.sensitiveWord.groupBy({
      by: ['category'],
      _count: { _all: true },
    });
    const counts: Record<string, number> = {};
    for (const c of SENSITIVE_CATEGORIES) counts[c.code] = 0;
    let totalDb = 0;
    for (const g of grouped) {
      counts[g.category] = g._count._all;
      totalDb += g._count._all;
    }
    return ok(res, {
      categories: SENSITIVE_CATEGORIES,
      counts,
      totalDb,
      totalBuiltin: BUILTIN_SENSITIVE_WORDS.length,
      activeEngineWords: dfaEngine.getActiveWordCount(),
    });
  }),
);

router.get(
  '/sensitive-words',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const category = typeof req.query.category === 'string' ? req.query.category.trim().toUpperCase() : '';
    const q = typeof req.query.q === 'string' ? req.query.q.trim() : '';
    const levelNum = req.query.level ? Number(req.query.level) : undefined;
    const words = await prisma.sensitiveWord.findMany({
      where: {
        ...(category && category !== 'ALL' ? { category } : {}),
        ...(levelNum && [1, 2, 3].includes(levelNum) ? { level: levelNum } : {}),
        ...(q ? { word: { contains: q, mode: 'insensitive' } } : {}),
      },
      orderBy: [{ level: 'desc' }, { createdAt: 'desc' }],
    });
    return ok(res, words);
  }),
);

router.post(
  '/sensitive-words',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        word: z.string().trim().min(1).max(40),
        category: SensitiveCategoryEnum.default('GENERAL'),
        level: z.number().int().min(1).max(3).default(2),
      })
      .parse(req.body);

    const created = await prisma.sensitiveWord.upsert({
      where: { word: body.word },
      create: body,
      update: { category: body.category, level: body.level },
    });
    await dfaEngine.reload();
    return ok(res, created, '敏感词已入库并实时热重载生效');
  }),
);

router.post(
  '/sensitive-words/batch',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        words: z.union([z.array(z.string()), z.string()]),
        category: SensitiveCategoryEnum.default('GENERAL'),
        level: z.number().int().min(1).max(3).default(2),
      })
      .parse(req.body);

    const rawList = Array.isArray(body.words)
      ? body.words
      : body.words.split(/[\r\n,，;；]+/);

    const uniqueWords = Array.from(
      new Set(rawList.map((w) => w.trim()).filter((w) => w.length >= 1 && w.length <= 40)),
    ).slice(0, 500);

    if (uniqueWords.length === 0) {
      throw new ApiError(400, '请提供至少 1 个有效敏感词（1~40 字）');
    }

    let importedCount = 0;
    for (const word of uniqueWords) {
      await prisma.sensitiveWord.upsert({
        where: { word },
        create: { word, category: body.category, level: body.level },
        update: { category: body.category, level: body.level },
      });
      importedCount += 1;
    }

    await dfaEngine.reload();
    await prisma.adminAuditLog.create({
      data: {
        adminId: req.adminId!,
        targetType: 'SENSITIVE_WORD',
        targetId: body.category,
        actionType: 'UPDATE_CONFIG',
        reason: `批量导入 ${importedCount} 个 [${body.category}] L${body.level} 敏感词`,
        ip: req.ip || null,
      },
    });

    return ok(
      res,
      { importedCount, activeEngineWords: dfaEngine.getActiveWordCount() },
      `已批量入库 ${importedCount} 个敏感词并实时热重载生效`,
    );
  }),
);

router.post(
  '/sensitive-words/test',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        title: z.string().max(120).optional().default(''),
        content: z.string().max(4000).optional().default(''),
        categoryId: z.string().max(64).optional(),
      })
      .parse(req.body ?? {});

    if (!body.title.trim() && !body.content.trim()) {
      throw new ApiError(400, '请输入待检测的标题或正文内容');
    }
    const result = moderateContent(body.title, body.content, body.categoryId, {
      skipCategoryRiskCheck: !body.categoryId,
    });
    return ok(res, result, result.pass ? '合规检测通过' : '命中违规拦截策略');
  }),
);

router.delete(
  '/sensitive-words/:id',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    await prisma.sensitiveWord.delete({ where: { id: req.params.id } });
    await dfaEngine.reload();
    return ok(res, { deleted: true }, '已移除敏感词并热重载词库');
  }),
);

router.get(
  '/moderation-logs',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 30) || 30), 100);
    const levelNum = req.query.level ? Number(req.query.level) : undefined;
    const where = {
      ...(levelNum && [1, 2, 3].includes(levelNum) ? { level: levelNum } : {}),
    };
    const [items, total] = await Promise.all([
      prisma.moderationLog.findMany({
        where,
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: {
          user: { select: { id: true, nickname: true, phone: true } },
        },
      }),
      prisma.moderationLog.count({ where }),
    ]);
    return ok(res, { items, total, page, pageSize });
  }),
);

router.get(
  '/reports',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const status = typeof req.query.status === 'string' ? req.query.status.toUpperCase() : 'PENDING';
    const items = await prisma.report.findMany({
      where: status === 'ALL' ? {} : { status },
      orderBy: { createdAt: 'desc' },
      take: 50,
      include: { reporter: { select: { id: true, nickname: true } } },
    });
    return ok(res, items);
  }),
);

router.post(
  '/reports/:id/resolve',
  requireAdminRole('auditor', 'admin'),
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        status: z.enum(['RESOLVED', 'INVALID']),
        note: z.string().trim().max(200).optional(),
        takeDownTarget: z.boolean().default(false),
      })
      .parse(req.body);

    const report = await prisma.report.update({
      where: { id: req.params.id },
      data: { status: body.status, handledBy: req.adminId!, handleNote: body.note ?? null },
    });

    if (body.takeDownTarget && report.targetType === 'POST') {
      await prisma.post.updateMany({
        where: { id: report.targetId },
        data: { status: 'TAKEN_DOWN', isTop: false, topExpireAt: null, reviewNote: body.note || '举报核实违规下架' },
      });
    }

    return ok(res, report, '举报工单已处置');
  }),
);

router.get(
  '/audit-logs',
  requireAdminRole('admin', 'finance'),
  asyncHandler(async (req, res) => {
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 30) || 30), 100);
    const [items, total] = await Promise.all([
      prisma.adminAuditLog.findMany({
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: { admin: { select: { id: true, username: true, role: true } } },
      }),
      prisma.adminAuditLog.count(),
    ]);
    return ok(res, { items, total, page, pageSize });
  }),
);

/** GET /api/admin/chat/:sessionId/verify-chain — 司法级聊天存证链完整校验 */
router.get(
  '/chat/:sessionId/verify-chain',
  requireAdminRole('admin', 'auditor'),
  asyncHandler(async (req, res) => {
    const messages = await prisma.chatMessage.findMany({
      where: { sessionId: req.params.sessionId },
      orderBy: { seq: 'asc' },
    });
    const report = verifyEvidenceChain(messages);
    return ok(res, { sessionId: req.params.sessionId, ...report });
  }),
);

export default router;
