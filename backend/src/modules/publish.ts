import { Router } from 'express';
import crypto from 'node:crypto';
import { z } from 'zod';
import { Prisma } from '@prisma/client';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { optionalAuth, requireAuth } from '../middleware/auth.js';
import { getUserMonthlyQuotaSummary, requireQuota } from '../middleware/quota.js';
import { contactRevealLimiter } from '../middleware/rateLimit.js';
import { moderateStructuredPost, recordModerationHit } from '../services/moderation.js';
import { SchemaEngine } from '../services/schema_engine.js';
import { matchNearestTownship } from '../data/qingyuan-geo.js';
import { getPresetsAndTemplates } from '../data/publish-presets.js';
import { emitAdminEvent } from '../services/adminEvents.js';
import { getPublishPolicy } from '../services/publishPolicy.js';

const router = Router();

const IDLE_CATEGORY_PREFIXES = ['cat_1_idle'];

function parseImagesSafe(raw: string): string[] {
  try {
    const arr = JSON.parse(raw);
    return Array.isArray(arr) ? arr.filter((x): x is string => typeof x === 'string') : [];
  } catch {
    return [];
  }
}

/** 公开信息流安全脱敏：严禁暴露 user.phone 与原始 contactPhone/contactWechat */
function formatPublicPost(post: {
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
  attributes: Prisma.JsonValue;
  status: string;
  reviewNote: string | null;
  sellerType: string;
  topic: string | null;
  isUrgent: boolean;
  isTop: boolean;
  topScope: string | null;
  topExpireAt: Date | null;
  refreshedAt: Date;
  expireAt: Date | null;
  createdAt: Date;
  user?: { id: string; nickname: string; avatar: string | null; realNameStatus: string; role: string } | null;
  merchant?: { id: string; name: string; logo: string; district: string | null; town: string | null } | null;
}, includeContactForOwner = false) {
  return {
    id: post.id,
    userId: post.userId,
    publisherType: post.publisherType,
    merchantId: post.merchantId,
    listingType: post.listingType,
    postType: post.postType,
    likeCount: post.likeCount,
    viewCount: post.viewCount,
    contactRevealCount: post.contactRevealCount,
    category: post.category,
    categoryId: post.categoryId,
    title: post.title,
    description: post.description,
    priceType: post.priceType,
    priceCents: post.priceCents,
    price: post.priceCents !== null ? Number((post.priceCents / 100).toFixed(2)) : null,
    priceMinCents: post.priceMinCents,
    priceMaxCents: post.priceMaxCents,
    priceUnit: post.priceUnit,
    hasContactPhone: Boolean(post.contactPhone),
    hasContactWechat: Boolean(post.contactWechat),
    contactPhone: includeContactForOwner ? post.contactPhone : undefined,
    contactWechat: includeContactForOwner ? post.contactWechat : undefined,
    images: parseImagesSafe(post.images),
    province: post.province,
    city: post.city,
    district: post.district,
    town: post.town,
    streetAddress: post.streetAddress,
    attributes: post.attributes,
    status: post.status,
    reviewNote: includeContactForOwner ? post.reviewNote : undefined,
    sellerType: post.sellerType,
    topic: post.topic,
    isUrgent: post.isUrgent,
    isTop: post.isTop && (!post.topExpireAt || post.topExpireAt > new Date()),
    topScope: post.topScope,
    topExpireAt: post.topExpireAt,
    refreshedAt: post.refreshedAt,
    expireAt: post.expireAt,
    createdAt: post.createdAt,
    user: post.user
      ? {
          ...post.user,
          isMerchant: post.user.role === 'MERCHANT_VERIFIED',
          authLabel:
            post.user.role === 'MERCHANT_VERIFIED'
              ? '认证商家'
              : post.user.realNameStatus === 'verified'
                ? '已实名个人'
                : '清远用户',
          identityType: post.user.role === 'MERCHANT_VERIFIED' ? 'MERCHANT_VERIFIED' : 'NORMAL',
        }
      : undefined,
    merchant: post.merchant ?? undefined,
  };
}

const postBodySchema = z.object({
  category: z.string().min(1).max(64),
  categoryId: z.string().max(64).optional(),
  title: z.string().trim().max(80).optional().default(''),
  description: z.string().trim().max(3000).optional().default(''),
  publisherType: z.enum(['INDIVIDUAL', 'MERCHANT']).default('INDIVIDUAL'),
  merchantId: z.string().optional().nullable(),
  listingType: z.enum(['GOODS', 'SERVICE']).default('GOODS'),
  postType: z
    .enum(['CLASSIFIED', 'MOMENT', 'COMMERCE'])
    .default('CLASSIFIED')
    .transform((v) => (v === 'COMMERCE' ? 'CLASSIFIED' : v)),
  priceType: z.enum(['EXACT', 'RANGE', 'NEGOTIABLE', 'FREE']).default('EXACT'),
  price: z.number().min(0).max(100_000_000).nullable().optional(),
  priceCents: z.number().int().min(0).nullable().optional(),
  priceMinCents: z.number().int().min(0).nullable().optional(),
  priceMaxCents: z.number().int().min(0).nullable().optional(),
  priceUnit: z.string().max(20).optional(),
  contactPhone: z.string().trim().max(20).optional().nullable(),
  contactWechat: z.string().trim().max(40).optional().nullable(),
  images: z.array(z.string().min(5).max(500)).max(9).default([]),
  province: z.string().max(40).optional().nullable().transform((v) => v || '广东省'),
  city: z.string().max(40).optional().nullable().transform((v) => v || '清远市'),
  district: z.string().max(40).optional().nullable(),
  town: z.string().max(60).optional().nullable(),
  streetAddress: z.string().max(200).optional().nullable(),
  attributes: z.record(z.unknown()).default({}),
  topic: z.string().max(40).optional().nullable(),
  useUrgentTag: z.boolean().default(false),
  isDraft: z.boolean().default(false),
});

/** GET /api/posts/publish-policy — 查询当前「商品/服务」实名发布管控策略（与管理端实时同步） */
router.get(
  '/publish-policy',
  optionalAuth,
  asyncHandler(async (_req, res) => {
    const policy = await getPublishPolicy();
    return ok(res, policy);
  }),
);

/** GET /api/posts/presets — 获取 3D 预设封面图库与高频场景发布模版 */
router.get(
  '/presets',
  optionalAuth,
  asyncHandler(async (req, res) => {
    const category = typeof req.query.category === 'string' ? req.query.category.trim() : undefined;
    return ok(res, getPresetsAndTemplates(category));
  }),
);

/** GET /api/posts/drafts — 获取当前用户的云端草稿箱列表 */
router.get(
  '/drafts',
  requireAuth,
  asyncHandler(async (req, res) => {
    const rows = await prisma.post.findMany({
      where: { userId: req.userId!, status: 'DRAFT' },
      orderBy: { updatedAt: 'desc' },
      take: 30,
      include: {
        user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
        merchant: { select: { id: true, name: true, logo: true, district: true, town: true } },
      },
    });
    const formatted = rows.map((p) => formatPublicPost(p, true));
    return ok(res, { list: formatted, items: formatted, total: formatted.length });
  }),
);

/** GET /api/posts/quota — 查询当前用户月度发帖额度与加量包（同时兼容旧版 used/limit/remaining 与 V2 字段） */
router.get(
  '/quota',
  requireAuth,
  asyncHandler(async (req, res) => {
    const summary = await getUserMonthlyQuotaSummary(req.userId!);
    return ok(res, {
      used: summary.usedThisMonth,
      limit: summary.monthlyLimit,
      remaining: summary.totalAvailable,
      tier: summary.effectiveTier,
      monthlyLimit: summary.monthlyLimit,
      usedThisMonth: summary.usedThisMonth,
      remainingMonthly: summary.remainingMonthly,
      paidQuota: summary.paidQuota,
      totalAvailable: summary.totalAvailable,
    });
  }),
);

/** POST /api/posts — 发布分类信息或保存草稿（8 态标准 FSM、校验商家归属防 IDOR、L1 DFA 审核） */
router.post(
  '/',
  requireAuth,
  requireQuota,
  asyncHandler(async (req, res) => {
    const body = postBodySchema.parse(req.body);
    const userId = req.userId!;
    const summary = await getUserMonthlyQuotaSummary(userId);
    const user = summary.user;

    const isMerchantApproved =
      user.merchantCertification?.status === 'APPROVED' || user.role === 'MERCHANT_VERIFIED';
    const isVerifiedUser = user.realNameStatus === 'verified' || isMerchantApproved;
    const isServiceOrGoodsPost = body.postType !== 'MOMENT';

    let forceManualApprovalForUnverified = false;
    if (!body.isDraft && !isVerifiedUser) {
      if (isServiceOrGoodsPost) {
        const policy = await getPublishPolicy();
        if (policy.requireRealNameForServicePublish) {
          throw new ApiError(403, '平台已开启实名发布管控：未实名认证用户暂不可发布「商品/服务」，请先完成实名认证');
        }
        // 开关关闭时允许未实名用户发布「商品/服务」，但统一提交至审批中心人工审核
        forceManualApprovalForUnverified = true;
      } else {
        throw new ApiError(403, '未实名认证用户暂不可公开对外发布，请先完成实名认证');
      }
    }

    // 严格校验商家归属权，杜绝冒充任意商家发帖（IDOR）
    let resolvedMerchantId: string | null = null;
    if (body.publisherType === 'MERCHANT') {
      if (!isMerchantApproved) {
        throw new ApiError(403, '请先通过认证商家蓝 V 审核后再以商家身份发布');
      }
      if (body.merchantId) {
        const merchant = await prisma.merchant.findUnique({ where: { id: body.merchantId } });
        if (!merchant) throw new ApiError(404, '指定的商家不存在');
        if (merchant.ownerId !== userId) {
          throw new ApiError(403, '无权以他人商家身份发布信息');
        }
        resolvedMerchantId = merchant.id;
      }
    }

    const effectiveCategoryId = body.categoryId || body.category;
    if (!body.isDraft && body.description.length < 2) {
      throw new ApiError(400, '详情描述至少 2 个字');
    }
    if (!body.isDraft && IDLE_CATEGORY_PREFIXES.some((p) => effectiveCategoryId.startsWith(p)) && body.images.length === 0) {
      throw new ApiError(400, '个人闲置类信息请至少上传 1 张实拍图片或选择 1 张 3D 预设示意图');
    }

    const catRow = await prisma.category.findUnique({
      where: { id: effectiveCategoryId },
      select: { id: true, attributeSchema: true },
    });

    const attrCheck = SchemaEngine.validateAttributes(
      effectiveCategoryId,
      body.attributes,
      catRow?.attributeSchema,
      !body.isDraft,
    );
    if (!attrCheck.valid) {
      const reasons = [
        attrCheck.missingFields.length ? `缺少必填属性：${attrCheck.missingFields.join('、')}` : '',
        attrCheck.invalidFields.length ? `属性格式不合法：${attrCheck.invalidFields.join('、')}` : '',
      ].filter(Boolean);
      throw new ApiError(400, reasons.join('；'));
    }

    const effectiveTitle =
      body.title && body.title.length >= 2
        ? body.title
        : body.isDraft
          ? body.title || '未命名草稿'
          : body.postType === 'MOMENT'
            ? body.description.slice(0, 30)
            : (() => {
                throw new ApiError(400, '标题至少 2 个字');
              })();

    const textHash = crypto
      .createHash('sha256')
      .update(`${userId}:${effectiveTitle}:${body.description}`)
      .digest('hex');

    if (!body.isDraft) {
      const recentDup = await prisma.post.findFirst({
        where: {
          userId,
          textHash,
          createdAt: { gte: new Date(Date.now() - 24 * 3600_000) },
          status: { notIn: ['REJECTED', 'TAKEN_DOWN', 'DRAFT'] },
        },
        select: { id: true },
      });
      if (recentDup) {
        throw new ApiError(409, '24 小时内请勿重复发布相同内容，可直接对原帖执行“擦亮刷新”');
      }
    }

    const moderation = body.isDraft
      ? { pass: true, status: 'DRAFT' as const, note: undefined, matchedWords: [] as string[], level: 0 }
      : moderateStructuredPost({
          title: effectiveTitle,
          description: body.description,
          streetAddress: body.streetAddress,
          topic: body.topic,
          contactWechat: body.contactWechat,
          attributes: body.attributes,
          categoryId: effectiveCategoryId,
        });

    // 命中拦截红线时立即阻断：记录不可篡改审核日志并触发高危告警，绝不扣减用户付费额度或写入脏帖
    if (moderation.status === 'REJECTED') {
      await recordModerationHit({
        userId,
        action: 'PUBLISH_POST',
        content: `${effectiveTitle} ${body.description}`,
        result: moderation,
      });
      throw new ApiError(400, moderation.note || '发布内容包含违法违规敏感词，严禁发布');
    }

    const finalStatus =
      !body.isDraft && forceManualApprovalForUnverified && moderation.status === 'PUBLISHED'
        ? 'PENDING_MANUAL'
        : moderation.status;
    const finalReviewNote =
      !body.isDraft && forceManualApprovalForUnverified
        ? moderation.note || '未实名认证用户发布「商品/服务」，已提交审批中心等待管理员审核'
        : moderation.note ?? null;

    const priceCents =
      body.priceCents !== undefined
        ? body.priceCents
        : body.price !== undefined && body.price !== null
          ? Math.round(body.price * 100)
          : null;

    const now = new Date();
    const expireAt = new Date(now.getTime() + 30 * 86_400_000);

    const created = await prisma.$transaction(async (tx) => {
      // 若本月免费额度已满且非草稿，原子扣减付费加量额度
      if (!body.isDraft && summary.remainingMonthly <= 0) {
        const deduct = await tx.user.updateMany({
          where: { id: userId, paidQuota: { gte: 1 } },
          data: { paidQuota: { decrement: 1 } },
        });
        if (deduct.count === 0) {
          throw new ApiError(403, '发帖额度不足，请先购买加量包或开通会员');
        }
        await tx.quotaLedger.create({
          data: { userId, changeAmount: -1, reason: 'POST_CONSUME' },
        });
      }

      if (moderation.matchedWords && moderation.matchedWords.length > 0) {
        const catPrefix =
          'categoryLabels' in moderation && moderation.categoryLabels?.length
            ? `[${moderation.categoryLabels.join('/')}] `
            : '';
        await tx.moderationLog.create({
          data: {
            userId,
            action: 'PUBLISH_POST',
            content: `${effectiveTitle} ${body.description}`.slice(0, 500),
            matchedWords: `${catPrefix}${moderation.matchedWords.join(',')}`.slice(0, 480),
            level: moderation.level ?? 1,
            result: moderation.status,
          },
        });
      }

      return tx.post.create({
        data: {
          userId,
          publisherType: body.publisherType,
          sellerType: body.publisherType,
          merchantId: resolvedMerchantId,
          listingType: body.listingType,
          postType: body.postType,
          category: body.category,
          categoryId: catRow?.id ?? null,
          title: effectiveTitle,
          description: body.description,
          priceType: body.priceType,
          priceCents,
          priceMinCents: body.priceMinCents ?? null,
          priceMaxCents: body.priceMaxCents ?? null,
          priceUnit: body.priceUnit ?? null,
          contactPhone: body.contactPhone ?? null,
          contactWechat: body.contactWechat ?? null,
          images: JSON.stringify(body.images),
          province: body.province,
          city: body.city,
          district: body.district ?? null,
          town: body.town ?? null,
          streetAddress: body.streetAddress ?? null,
          attributes: body.attributes as Prisma.InputJsonValue,
          topic: body.topic ?? null,
          isUrgent: false,
          status: finalStatus,
          reviewNote: finalReviewNote,
          textHash,
          refreshedAt: now,
          expireAt,
        },
        include: {
          user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
          merchant: { select: { id: true, name: true, logo: true, district: true, town: true } },
        },
      });
    });

    if (finalStatus === 'PENDING_MANUAL') {
      emitAdminEvent({
        type: 'NEW_PENDING_POST',
        channel: 'AUDIT_PENDING',
        severity: 'INFO',
        title: forceManualApprovalForUnverified ? '未实名用户发布商品/服务待审' : '新信息进入人工待审队列',
        body: `《${created.title.slice(0, 28)}》(${created.category}) 等待审批`,
        route: 'approvals/posts',
        targetId: created.id,
        payload: { postId: created.id, title: created.title, category: created.category, unverifiedUser: forceManualApprovalForUnverified },
      });
    }

    const msg =
      finalStatus === 'DRAFT'
        ? '草稿已保存'
        : finalStatus === 'PENDING_MANUAL'
          ? '已提交至审批中心，正在等待管理员审核'
          : '发布成功';

    return ok(res, formatPublicPost(created, true), msg);
  }),
);

/** GET /api/posts — 商业级信息流检索（零手机号泄露、清远区县乡镇筛选、离线坐标归属优先、原生 JSONB 过滤） */
router.get(
  '/',
  optionalAuth,
  asyncHandler(async (req, res) => {
    const q = typeof req.query.q === 'string' ? req.query.q.trim() : '';
    const category = typeof req.query.category === 'string' ? req.query.category.trim() : '';
    const publisherType = typeof req.query.publisherType === 'string' ? req.query.publisherType.trim() : '';
    const publisherId = typeof req.query.publisherId === 'string' ? req.query.publisherId.trim() : '';
    const listingType = typeof req.query.listingType === 'string' ? req.query.listingType.trim().toUpperCase() : '';
    const postType = typeof req.query.postType === 'string' ? req.query.postType.trim().toUpperCase() : '';
    const mine = req.query.mine === 'true';
    const district = typeof req.query.district === 'string' ? req.query.district.trim() : '';
    const town = typeof req.query.town === 'string' ? req.query.town.trim() : '';
    const sortBy = typeof req.query.sortBy === 'string' ? req.query.sortBy.trim() : 'latest';
    const minPrice = req.query.minPrice !== undefined ? Number(req.query.minPrice) : undefined;
    const maxPrice = req.query.maxPrice !== undefined ? Number(req.query.maxPrice) : undefined;
    const lat = req.query.lat !== undefined ? Number(req.query.lat) : undefined;
    const lng = req.query.lng !== undefined ? Number(req.query.lng) : undefined;
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 20) || 20), 50);

    const where: Prisma.PostWhereInput = {};

    if (mine) {
      if (!req.userId) throw new ApiError(401, '请先登录查看我的发布');
      where.userId = req.userId;
      if (typeof req.query.status === 'string' && req.query.status && req.query.status.toUpperCase() !== 'ALL') {
        const st = req.query.status.toUpperCase();
        if (st === 'PENDING') {
          where.status = { in: ['PENDING_AUTO', 'PENDING_MANUAL'] };
        } else if (st === 'ARCHIVED') {
          where.status = { in: ['PAUSED', 'EXPIRED', 'TAKEN_DOWN', 'REJECTED'] };
        } else {
          where.status = st;
        }
      }
    } else {
      where.status = 'PUBLISHED';
      where.isShadowBanned = false;
      if (publisherId) where.userId = publisherId;
    }

    if (postType === 'MOMENT' || category === 'sys_dynamic') {
      where.OR = [{ postType: 'MOMENT' }, { category: 'sys_dynamic' }];
    } else {
      if (postType === 'CLASSIFIED') {
        where.postType = 'CLASSIFIED';
      }
      if (category && category !== 'all') {
        where.OR = [
          { category },
          { categoryId: category },
          { category: { startsWith: `${category}_` } },
          { categoryId: { startsWith: `${category}_` } },
        ];
      }
    }
    if (publisherType === 'INDIVIDUAL' || publisherType === 'MERCHANT') {
      where.publisherType = publisherType;
    }
    if (listingType === 'GOODS' || listingType === 'SERVICE') {
      where.listingType = listingType;
    }

    let resolvedDistrict = district;
    let resolvedTown = town;
    if (!resolvedDistrict && !resolvedTown && Number.isFinite(lat) && Number.isFinite(lng) && sortBy === 'nearby') {
      const matched = matchNearestTownship(lat!, lng!);
      resolvedDistrict = matched.district;
    }
    if (resolvedDistrict) where.district = resolvedDistrict;
    if (resolvedTown) where.town = resolvedTown;

    if (q) {
      const qCond: Prisma.PostWhereInput = {
        OR: [
          { title: { contains: q, mode: 'insensitive' } },
          { description: { contains: q, mode: 'insensitive' } },
          { town: { contains: q, mode: 'insensitive' } },
        ],
      };
      where.AND = Array.isArray(where.AND) ? [...where.AND, qCond] : [qCond];
    }

    if (Number.isFinite(minPrice) || Number.isFinite(maxPrice)) {
      where.priceCents = {
        ...(Number.isFinite(minPrice) ? { gte: Math.round(minPrice! * 100) } : {}),
        ...(Number.isFinite(maxPrice) ? { lte: Math.round(maxPrice! * 100) } : {}),
      };
    }

    // 原生 Prisma JSONB path 筛选，彻底消除 32,767 参数限制
    if (typeof req.query.attrFilter === 'string' && req.query.attrFilter.trim()) {
      try {
        const filterObj = JSON.parse(req.query.attrFilter) as Record<string, unknown>;
        const jsonAnds: Prisma.PostWhereInput[] = [];
        for (const [k, v] of Object.entries(filterObj)) {
          if (!/^[a-zA-Z0-9_]{1,40}$/.test(k) || v === '' || v === null || v === undefined) continue;
          jsonAnds.push({ attributes: { path: [k], equals: v as Prisma.InputJsonValue } });
        }
        if (jsonAnds.length) {
          where.AND = Array.isArray(where.AND) ? [...where.AND, ...jsonAnds] : jsonAnds;
        }
      } catch {
        /* ignore malformed filter JSON */
      }
    }

    const orderBy: Prisma.PostOrderByWithRelationInput[] =
      sortBy === 'price_asc'
        ? [{ isTop: 'desc' }, { priceCents: 'asc' }, { refreshedAt: 'desc' }]
        : sortBy === 'price_desc'
          ? [{ isTop: 'desc' }, { priceCents: 'desc' }, { refreshedAt: 'desc' }]
          : [{ isTop: 'desc' }, { refreshedAt: 'desc' }, { createdAt: 'desc' }];

    const [items, total] = await Promise.all([
      prisma.post.findMany({
        where,
        orderBy,
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: {
          user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
          merchant: { select: { id: true, name: true, logo: true, district: true, town: true } },
        },
      }),
      prisma.post.count({ where }),
    ]);

    const formatted = items.map((p) => formatPublicPost(p, mine));
    return ok(res, {
      list: formatted,
      items: formatted,
      total,
      page,
      pageSize,
      hasMore: page * pageSize < total,
    });
  }),
);

/** GET /api/posts/favorites — 我的收藏 */
router.get(
  '/favorites',
  requireAuth,
  asyncHandler(async (req, res) => {
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 20) || 20), 50);
    const [rows, total] = await Promise.all([
      prisma.favorite.findMany({
        where: { userId: req.userId! },
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: {
          post: {
            include: {
              user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
              merchant: { select: { id: true, name: true, logo: true, district: true, town: true } },
            },
          },
        },
      }),
      prisma.favorite.count({ where: { userId: req.userId! } }),
    ]);

    const formatted = rows.map((r) => formatPublicPost(r.post, r.post.userId === req.userId));
    return ok(res, {
      list: formatted,
      items: formatted,
      total,
      page,
      pageSize,
    });
  }),
);

/** GET /api/posts/footprints & DELETE /api/posts/footprints — 我的浏览足迹 */
router.get(
  '/footprints',
  requireAuth,
  asyncHandler(async (req, res) => {
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 20) || 20), 50);
    const [rows, total] = await Promise.all([
      prisma.footprint.findMany({
        where: { userId: req.userId! },
        orderBy: { viewedAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: {
          post: {
            include: {
              user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
              merchant: { select: { id: true, name: true, logo: true, district: true, town: true } },
            },
          },
        },
      }),
      prisma.footprint.count({ where: { userId: req.userId! } }),
    ]);
    const formatted = rows.map((r) => formatPublicPost(r.post, r.post.userId === req.userId));
    return ok(res, {
      list: formatted,
      items: formatted,
      total,
      page,
      pageSize,
    });
  }),
);

router.delete(
  '/footprints',
  requireAuth,
  asyncHandler(async (req, res) => {
    await prisma.footprint.deleteMany({ where: { userId: req.userId! } });
    return ok(res, { cleared: true }, '浏览足迹已清空');
  }),
);

/** GET /api/posts/discover — 发现页分类精选 */
router.get(
  '/discover',
  optionalAuth,
  asyncHandler(async (req, res) => {
    const categoryId = typeof req.query.categoryId === 'string' ? req.query.categoryId : undefined;
    const posts = await prisma.post.findMany({
      where: {
        status: 'PUBLISHED',
        isShadowBanned: false,
        ...(categoryId
          ? {
              OR: [
                { category: categoryId },
                { categoryId },
                { category: { startsWith: `${categoryId}_` } },
                { categoryId: { startsWith: `${categoryId}_` } },
              ],
            }
          : {}),
      },
      orderBy: [{ isTop: 'desc' }, { refreshedAt: 'desc' }],
      take: 20,
      include: {
        user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
        merchant: { select: { id: true, name: true, logo: true, district: true, town: true } },
      },
    });
    const formatted = posts.map((p) => formatPublicPost(p, false));
    return ok(res, [{ categoryId: categoryId || 'all', categoryName: '清远精选推荐', title: '清远精选推荐', posts: formatted, items: formatted }]);
  }),
);

/** GET /api/posts/:id — 信息详情（绝不直接返回发布者登录手机号；记录浏览量与足迹） */
router.get(
  '/:id',
  optionalAuth,
  asyncHandler(async (req, res) => {
    const post = await prisma.post.findUnique({
      where: { id: req.params.id },
      include: {
        user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
        merchant: { select: { id: true, name: true, logo: true, district: true, town: true } },
      },
    });
    if (!post) throw new ApiError(404, '信息不存在');

    const isOwner = req.userId === post.userId;
    if (post.status !== 'PUBLISHED' && !isOwner) {
      throw new ApiError(404, '该信息已下架或正在审核中');
    }

    await prisma.post.update({ where: { id: post.id }, data: { viewCount: { increment: 1 } } });
    if (req.userId && !isOwner) {
      await prisma.footprint.upsert({
        where: { userId_postId: { userId: req.userId, postId: post.id } },
        create: { userId: req.userId, postId: post.id },
        update: { viewedAt: new Date() },
      });
    }

    const isFavorited = req.userId
      ? Boolean(await prisma.favorite.findUnique({ where: { userId_postId: { userId: req.userId, postId: post.id } } }))
      : false;
    const isFollowing =
      req.userId && req.userId !== post.userId
        ? Boolean(await prisma.follow.findUnique({ where: { followerId_followingId: { followerId: req.userId, followingId: post.userId } } }))
        : false;

    return ok(res, { ...formatPublicPost(post, isOwner), isFavorite: isFavorited, isFavorited, isFollowing });
  }),
);

/** POST /api/posts/:id/contact-reveal — 受频控与鉴权保护的看号接口（防爬虫扫号 + 商家留资统计） */
router.post(
  '/:id/contact-reveal',
  requireAuth,
  contactRevealLimiter,
  asyncHandler(async (req, res) => {
    const channel = z
      .object({ channel: z.enum(['PHONE', 'WECHAT']).default('PHONE') })
      .parse(req.body ?? {}).channel;

    const post = await prisma.post.findUnique({
      where: { id: req.params.id },
      select: { id: true, userId: true, status: true, contactPhone: true, contactWechat: true },
    });
    if (!post || post.status !== 'PUBLISHED') {
      throw new ApiError(404, '信息不存在或已下架');
    }

    const value = channel === 'PHONE' ? post.contactPhone : post.contactWechat;
    if (!value) {
      throw new ApiError(404, channel === 'PHONE' ? '发布者未公开联系电话，请使用站内微聊联系' : '发布者未公开微信号，请使用站内微聊联系');
    }

    if (req.userId !== post.userId) {
      await prisma.$transaction([
        prisma.contactRevealLog.create({
          data: {
            postId: post.id,
            viewerUserId: req.userId!,
            publisherUserId: post.userId,
            channel,
          },
        }),
        prisma.post.update({
          where: { id: post.id },
          data: { contactRevealCount: { increment: 1 } },
        }),
      ]);
    }

    return ok(res, { channel, value });
  }),
);

/** POST /api/posts/:id/refresh — 擦亮刷新帖子（修复崩溃，且严禁复活违规/驳回帖） */
router.post(
  '/:id/refresh',
  requireAuth,
  asyncHandler(async (req, res) => {
    const post = await prisma.post.findUnique({ where: { id: req.params.id } });
    if (!post) throw new ApiError(404, '信息不存在');
    if (post.userId !== req.userId) throw new ApiError(403, '只能擦亮自己发布的信息');
    if (!['PUBLISHED', 'EXPIRED'].includes(post.status)) {
      throw new ApiError(400, `当前状态 (${post.status}) 不可直接擦亮，违规或待审信息须经审核`);
    }

    const now = new Date();
    const updated = await prisma.post.update({
      where: { id: post.id },
      data: {
        status: 'PUBLISHED',
        refreshedAt: now,
        expireAt: new Date(now.getTime() + 30 * 86_400_000),
      },
      include: {
        user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
        merchant: { select: { id: true, name: true, logo: true, district: true, town: true } },
      },
    });
    return ok(res, formatPublicPost(updated, true), '信息已擦亮并重新展示');
  }),
);

/** PATCH / PUT /api/posts/:id/status — 发布者自主暂停/标记已成交或重新上架 */
const updatePostStatusHandler = asyncHandler(async (req, res) => {
  const rawInput = String((req.body as { status?: string })?.status ?? '').trim().toUpperCase();
  const statusMap: Record<string, 'PAUSED' | 'PUBLISHED'> = {
    PAUSED: 'PAUSED',
    ARCHIVED: 'PAUSED',
    REMOVED: 'PAUSED',
    PUBLISHED: 'PUBLISHED',
    PENDING_REVIEW: 'PUBLISHED',
  };
  const status = statusMap[rawInput];
  if (!status) throw new ApiError(400, '不支持的状态变更');
  const post = await prisma.post.findUnique({ where: { id: req.params.id } });
  if (!post) throw new ApiError(404, '信息不存在');
  if (post.userId !== req.userId) throw new ApiError(403, '无权操作他人信息');

  if (status === 'PUBLISHED' && post.status !== 'PAUSED') {
    throw new ApiError(400, '仅支持将已暂停的信息重新上架，违规下架或审核中信息不可自助上架');
  }
  if (status === 'PAUSED' && post.status !== 'PUBLISHED') {
    throw new ApiError(400, '当前状态不可标记为暂停/已成交');
  }

  const updated = await prisma.post.update({
    where: { id: post.id },
    data: { status, ...(status === 'PAUSED' ? { isTop: false } : {}) },
    include: {
      user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
      merchant: { select: { id: true, name: true, logo: true, district: true, town: true } },
    },
  });
  return ok(res, formatPublicPost(updated, true), status === 'PAUSED' ? '已标记暂停/已成交' : '已重新上架');
});

router.patch('/:id/status', requireAuth, updatePostStatusHandler);
router.put('/:id/status', requireAuth, updatePostStatusHandler);

/** PUT /api/posts/:id — 编辑信息（移除 COMMERCE 非法枚举，重新过 L1 DFA 审核） */
router.put(
  '/:id',
  requireAuth,
  asyncHandler(async (req, res) => {
    const existing = await prisma.post.findUnique({ where: { id: req.params.id } });
    if (!existing) throw new ApiError(404, '信息不存在');
    if (existing.userId !== req.userId) throw new ApiError(403, '只能修改自己发布的信息');
    if (existing.status === 'TAKEN_DOWN') {
      throw new ApiError(403, '因严重违规被强制下架的信息不允许编辑重发');
    }

    const body = postBodySchema.partial().parse(req.body);
    const nextIsDraft = body.isDraft === true;
    const isPublishingDraft = existing.status === 'DRAFT' && !nextIsDraft;
    const nextCat = body.category ?? existing.category;
    const effectiveCategoryId = body.categoryId || nextCat;
    const nextTitleRaw = body.title !== undefined ? body.title : existing.title;
    const nextDesc = body.description !== undefined ? body.description : existing.description;
    const nextImages = body.images ?? parseImagesSafe(existing.images);
    const nextAttributes = (body.attributes ?? (existing.attributes as Record<string, unknown> | null) ?? {}) as Record<string, unknown>;

    const catRow = await prisma.category.findUnique({
      where: { id: effectiveCategoryId },
      select: { id: true, attributeSchema: true },
    });

    let summary: Awaited<ReturnType<typeof getUserMonthlyQuotaSummary>> | null = null;
    let forceManualApprovalForUnverified = false;
    if (!nextIsDraft) {
      if (nextDesc.length < 2) {
        throw new ApiError(400, '详情描述至少 2 个字');
      }
      if (existing.postType !== 'MOMENT' && nextTitleRaw.trim().length < 2) {
        throw new ApiError(400, '标题至少 2 个字');
      }
      if (IDLE_CATEGORY_PREFIXES.some((p) => effectiveCategoryId.startsWith(p)) && nextImages.length === 0) {
        throw new ApiError(400, '个人闲置类信息请至少上传 1 张实拍图片或选择 1 张 3D 预设示意图');
      }
      const attrCheck = SchemaEngine.validateAttributes(
        effectiveCategoryId,
        nextAttributes,
        catRow?.attributeSchema,
        true,
      );
      if (!attrCheck.valid) {
        const reasons = [
          attrCheck.missingFields.length ? `缺少必填属性：${attrCheck.missingFields.join('、')}` : '',
          attrCheck.invalidFields.length ? `属性格式不合法：${attrCheck.invalidFields.join('、')}` : '',
        ].filter(Boolean);
        throw new ApiError(400, reasons.join('；'));
      }
      if (isPublishingDraft) {
        summary = await getUserMonthlyQuotaSummary(req.userId!);
        const user = summary.user;
        if (user.status === 'muted') {
          throw new ApiError(403, '当前账号处于禁言状态，暂不可发布信息');
        }
        const isMerchantApproved =
          user.merchantCertification?.status === 'APPROVED' || user.role === 'MERCHANT_VERIFIED';
        const isVerifiedUser = user.realNameStatus === 'verified' || isMerchantApproved;
        if (!isVerifiedUser) {
          if (existing.postType !== 'MOMENT') {
            const policy = await getPublishPolicy();
            if (policy.requireRealNameForServicePublish) {
              throw new ApiError(403, '平台已开启实名发布管控：未实名认证用户暂不可发布「商品/服务」，请先完成实名认证');
            }
            forceManualApprovalForUnverified = true;
          } else {
            throw new ApiError(403, '未实名认证用户暂不可公开对外发布，请先完成实名认证');
          }
        }
        if (summary.totalAvailable <= 0) {
          throw new ApiError(
            403,
            `本月免费发帖额度（${summary.monthlyLimit} 条）已用完，请开通 VIP 会员或购买发帖额度包`,
          );
        }
      } else if (existing.postType !== 'MOMENT') {
        const editor = await prisma.user.findUnique({
          where: { id: req.userId! },
          select: { realNameStatus: true, role: true, merchantCertification: { select: { status: true } } },
        });
        const isEditorVerified =
          editor?.realNameStatus === 'verified' ||
          editor?.role === 'MERCHANT_VERIFIED' ||
          editor?.merchantCertification?.status === 'APPROVED';
        if (!isEditorVerified) {
          const policy = await getPublishPolicy();
          if (policy.requireRealNameForServicePublish) {
            throw new ApiError(403, '平台已开启实名发布管控：未实名认证用户暂不可公开修改发布「商品/服务」，请先完成实名认证');
          }
          forceManualApprovalForUnverified = true;
        }
      }
    }

    const nextTitle = nextTitleRaw.trim() || (nextIsDraft ? '未命名草稿' : nextDesc.slice(0, 30));
    const moderation = nextIsDraft
      ? { pass: true, status: 'DRAFT' as const, note: undefined, matchedWords: [] as string[], level: 0 }
      : moderateStructuredPost({
          title: nextTitle,
          description: nextDesc,
          streetAddress: body.streetAddress !== undefined ? body.streetAddress : existing.streetAddress,
          topic: existing.topic,
          contactWechat: body.contactWechat !== undefined ? body.contactWechat : existing.contactWechat,
          attributes: nextAttributes,
          categoryId: effectiveCategoryId,
        });

    if (moderation.status !== 'DRAFT' && moderation.matchedWords && moderation.matchedWords.length > 0) {
      await recordModerationHit({
        userId: req.userId!,
        action: 'UPDATE_POST',
        content: `${nextTitle} ${nextDesc}`,
        result: moderation,
        targetId: existing.id,
      });
    }

    if (moderation.status === 'REJECTED') {
      throw new ApiError(400, moderation.note || '修改内容包含违法违规敏感词，严禁发布');
    }

    const finalStatus =
      !nextIsDraft && forceManualApprovalForUnverified && moderation.status === 'PUBLISHED'
        ? 'PENDING_MANUAL'
        : moderation.status;
    const finalReviewNote =
      !nextIsDraft && forceManualApprovalForUnverified
        ? moderation.note || '未实名认证用户发布「商品/服务」，已提交审批中心等待管理员审核'
        : moderation.note ?? null;

    const nextPriceCents =
      body.priceCents !== undefined
        ? body.priceCents
        : body.price !== undefined && body.price !== null
          ? Math.round(body.price * 100)
          : existing.priceCents;

    const now = new Date();
    const updated = await prisma.$transaction(async (tx) => {
      if (isPublishingDraft && summary && summary.remainingMonthly <= 0) {
        const deduct = await tx.user.updateMany({
          where: { id: req.userId!, paidQuota: { gte: 1 } },
          data: { paidQuota: { decrement: 1 } },
        });
        if (deduct.count === 0) {
          throw new ApiError(403, '发帖额度不足，请先购买加量包或开通会员');
        }
        await tx.quotaLedger.create({
          data: { userId: req.userId!, changeAmount: -1, reason: 'POST_CONSUME' },
        });
      }

      return tx.post.update({
        where: { id: existing.id },
        data: {
          category: nextCat,
          categoryId: catRow?.id ?? existing.categoryId,
          title: nextTitle,
          description: nextDesc,
          priceType: body.priceType ?? existing.priceType,
          priceCents: nextPriceCents,
          priceMinCents: body.priceMinCents !== undefined ? body.priceMinCents : existing.priceMinCents,
          priceMaxCents: body.priceMaxCents !== undefined ? body.priceMaxCents : existing.priceMaxCents,
          priceUnit: body.priceUnit !== undefined ? body.priceUnit : existing.priceUnit,
          contactPhone: body.contactPhone !== undefined ? body.contactPhone : existing.contactPhone,
          contactWechat: body.contactWechat !== undefined ? body.contactWechat : existing.contactWechat,
          images: body.images ? JSON.stringify(body.images) : existing.images,
          province: body.province ?? existing.province,
          city: body.city ?? existing.city,
          district: body.district !== undefined ? body.district : existing.district,
          town: body.town !== undefined ? body.town : existing.town,
          streetAddress: body.streetAddress !== undefined ? body.streetAddress : existing.streetAddress,
          attributes: nextAttributes as Prisma.InputJsonValue,
          status: finalStatus,
          reviewNote: finalReviewNote,
          ...(isPublishingDraft
            ? { refreshedAt: now, expireAt: new Date(now.getTime() + 30 * 86_400_000) }
            : {}),
        },
        include: {
          user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
          merchant: { select: { id: true, name: true, logo: true, district: true, town: true } },
        },
      });
    });

    if (finalStatus === 'PENDING_MANUAL') {
      emitAdminEvent({
        type: 'NEW_PENDING_POST',
        channel: 'AUDIT_PENDING',
        severity: 'INFO',
        title: forceManualApprovalForUnverified ? '未实名用户商品/服务待复审' : '编辑后的信息进入待审队列',
        body: `《${updated.title.slice(0, 28)}》(${updated.category}) 等待复审`,
        route: 'approvals/posts',
        targetId: updated.id,
        payload: { postId: updated.id, title: updated.title, category: updated.category, unverifiedUser: forceManualApprovalForUnverified },
      });
    }

    const msg =
      finalStatus === 'DRAFT'
        ? '草稿已更新'
        : finalStatus === 'PENDING_MANUAL'
          ? '已提交至审批中心，正在等待管理员审核'
          : isPublishingDraft
            ? '发布成功'
            : '修改成功';

    return ok(res, formatPublicPost(updated, true), msg);
  }),
);

/** DELETE /api/posts/:id — 删除自己发布的信息 */
router.delete(
  '/:id',
  requireAuth,
  asyncHandler(async (req, res) => {
    const post = await prisma.post.findUnique({ where: { id: req.params.id } });
    if (!post) throw new ApiError(404, '信息不存在');
    if (post.userId !== req.userId) throw new ApiError(403, '只能删除自己发布的信息');
    await prisma.post.delete({ where: { id: post.id } });
    return ok(res, { deleted: true }, '已删除');
  }),
);

/** POST /api/posts/:id/favorite — 收藏/取消收藏 */
router.post(
  '/:id/favorite',
  requireAuth,
  asyncHandler(async (req, res) => {
    const postId = req.params.id;
    const userId = req.userId!;
    const post = await prisma.post.findUnique({ where: { id: postId }, select: { id: true, likeCount: true } });
    if (!post) throw new ApiError(404, '信息不存在');

    const existing = await prisma.favorite.findUnique({
      where: { userId_postId: { userId, postId } },
    });

    if (existing) {
      const [, updated] = await prisma.$transaction([
        prisma.favorite.delete({ where: { id: existing.id } }),
        prisma.post.update({
          where: { id: postId },
          data: { likeCount: Math.max(0, post.likeCount - 1) },
          select: { likeCount: true },
        }),
      ]);
      return ok(res, { isFavorite: false, favorited: false, likeCount: updated.likeCount });
    }
    const [, updated] = await prisma.$transaction([
      prisma.favorite.create({ data: { userId, postId } }),
      prisma.post.update({
        where: { id: postId },
        data: { likeCount: { increment: 1 } },
        select: { likeCount: true },
      }),
    ]);
    return ok(res, { isFavorite: true, favorited: true, likeCount: updated.likeCount });
  }),
);

/** POST /api/posts/:id/report — 举报违规信息（达到 3 名不同用户举报自动转入待复审冻结熔断） */
router.post(
  '/:id/report',
  requireAuth,
  asyncHandler(async (req, res) => {
    const { reason } = z.object({ reason: z.string().trim().min(2).max(300) }).parse(req.body);
    const postId = req.params.id;
    const post = await prisma.post.findUnique({ where: { id: postId } });
    if (!post) throw new ApiError(404, '信息不存在');

    const dup = await prisma.report.findFirst({
      where: { reporterId: req.userId!, targetType: 'POST', targetId: postId, status: 'PENDING' },
    });
    if (dup) throw new ApiError(409, '您已举报过该信息，管理员正在处理中');

    await prisma.report.create({
      data: {
        reporterId: req.userId!,
        targetType: 'POST',
        targetId: postId,
        reason,
      },
    });

    const pendingCount = await prisma.report.count({
      where: { targetType: 'POST', targetId: postId, status: 'PENDING' },
    });
    if (pendingCount >= 3 && post.status === 'PUBLISHED') {
      await prisma.post.update({
        where: { id: postId },
        data: { status: 'PENDING_MANUAL', reviewNote: '触发多人举报自动熔断，待人工复审' },
      });
    }

    emitAdminEvent({
      type: 'NEW_PENDING_REPORT',
      channel: 'AUDIT_PENDING',
      severity: pendingCount >= 3 ? 'WARNING' : 'INFO',
      title: pendingCount >= 3 ? '信息触发多人举报自动熔断' : '收到新的违规举报待处理',
      body: `《${post.title.slice(0, 24)}》举报原因：${reason.slice(0, 40)}`,
      route: 'approvals/reports',
      targetId: postId,
      payload: { postId, reason, pendingCount },
    });

    return ok(res, { reported: true }, '举报已提交，感谢共建清远纯净同城环境');
  }),
);

export default router;
