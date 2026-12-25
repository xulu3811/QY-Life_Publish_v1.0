import { Router } from 'express';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';
import { emitAdminEvent } from '../services/adminEvents.js';
import { moderateContent, recordModerationHit } from '../services/moderation.js';

const router = Router();

/** GET /api/merchants — 公开认证商家列表（已移除外卖配送字段与联系电话裸露） */
router.get(
  '/',
  asyncHandler(async (req, res) => {
    const category = typeof req.query.category === 'string' ? req.query.category.trim() : '';
    const district = typeof req.query.district === 'string' ? req.query.district.trim() : '';
    const town = typeof req.query.town === 'string' ? req.query.town.trim() : '';
    const q = typeof req.query.q === 'string' ? req.query.q.trim() : '';
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 20) || 20), 50);

    const where = {
      status: 'active',
      ...(category && category !== 'all' ? { category } : {}),
      ...(district ? { district } : {}),
      ...(town ? { town } : {}),
      ...(q
        ? {
            OR: [
              { name: { contains: q, mode: 'insensitive' as const } },
              { description: { contains: q, mode: 'insensitive' as const } },
            ],
          }
        : {}),
    };

    const [items, total] = await Promise.all([
      prisma.merchant.findMany({
        where,
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        select: {
          id: true,
          name: true,
          rating: true,
          avgPrice: true,
          tags: true,
          logo: true,
          banner: true,
          category: true,
          province: true,
          city: true,
          district: true,
          town: true,
          description: true,
          address: true,
          ownerId: true,
          createdAt: true,
        },
      }),
      prisma.merchant.count({ where }),
    ]);

    const formatted = items.map((m) => {
      let tags: string[] = [];
      try {
        const parsed = JSON.parse(m.tags);
        if (Array.isArray(parsed)) tags = parsed;
      } catch {
        tags = [];
      }
      return {
        ...m,
        distance: 0,
        sales: 0,
        deliveryFee: 0,
        deliveryTime: 0,
        phone: '',
        avgPrice: Number((m.avgPrice / 100).toFixed(2)),
        avgPriceYuan: Number((m.avgPrice / 100).toFixed(2)),
        tags,
      };
    });

    return ok(res, {
      list: formatted,
      items: formatted,
      total,
      page,
      pageSize,
    });
  }),
);

/** GET /api/merchants/recommended — 推荐认证商家 */
router.get(
  '/recommended',
  asyncHandler(async (_req, res) => {
    const items = await prisma.merchant.findMany({
      where: { status: 'active' },
      orderBy: { rating: 'desc' },
      take: 10,
      select: {
        id: true,
        name: true,
        rating: true,
        avgPrice: true,
        tags: true,
        logo: true,
        banner: true,
        category: true,
        province: true,
        city: true,
        district: true,
        town: true,
        description: true,
        address: true,
        ownerId: true,
      },
    });
    return ok(
      res,
      items.map((m) => {
        let tags: string[] = [];
        try {
          const parsed = JSON.parse(m.tags);
          if (Array.isArray(parsed)) tags = parsed;
        } catch {
          tags = [];
        }
        return {
          ...m,
          distance: 0,
          sales: 0,
          deliveryFee: 0,
          deliveryTime: 0,
          phone: '',
          avgPrice: Number((m.avgPrice / 100).toFixed(2)),
          tags,
        };
      }),
    );
  }),
);

/** POST /api/merchants/certify — 提交认证商家蓝 V 入驻申请（营业执照存入私有目录，严格走人工审核） */
router.post(
  '/certify',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        certType: z.enum(['ENTERPRISE', 'INDIVIDUAL']).default('ENTERPRISE'),
        storeName: z.string().trim().min(1).max(60),
        categoryId: z.string().trim().max(64).default(''),
        contactName: z.string().trim().min(1).max(30),
        contactPhone: z.string().trim().min(6).max(20),
        businessLicenseKey: z.string().trim().max(500).optional().nullable(),
        businessLicenseUrl: z.string().trim().max(500).optional().nullable(),
        storePhotos: z.array(z.string().min(5).max(500)).max(6).default([]),
        isDraft: z.boolean().default(false),
      })
      .parse(req.body);

    // 门店名称走全量合规校验；法定联系人字段仅放行普通真实姓名（营业执照核验需要），仍严禁涉政/暴恐/黄赌/脏话等
    const storeMod = moderateContent(body.storeName, '', undefined, { skipCategoryRiskCheck: true });
    if (storeMod.status === 'REJECTED') {
      await recordModerationHit({
        userId: req.userId!,
        action: 'MERCHANT_CERTIFY_STORE',
        content: body.storeName,
        result: storeMod,
      });
      throw new ApiError(400, storeMod.note || '店铺名称包含违法违规敏感词，请修改');
    }
    const contactMod = moderateContent(body.contactName, '', undefined, {
      allowPersonalName: true,
      skipCategoryRiskCheck: true,
    });
    if (contactMod.status === 'REJECTED') {
      await recordModerationHit({
        userId: req.userId!,
        action: 'MERCHANT_CERTIFY_CONTACT',
        content: body.contactName,
        result: contactMod,
      });
      throw new ApiError(400, contactMod.note || '联系人信息包含违法违规敏感词，请修改');
    }

    const licenseKey = (body.businessLicenseKey || body.businessLicenseUrl || '').trim();
    if (!body.isDraft && !licenseKey) {
      throw new ApiError(400, '请上传营业执照照片');
    }
    const nextStatus = body.isDraft ? 'DRAFT' : 'PENDING_REVIEW';

    const cert = await prisma.merchantCertification.upsert({
      where: { userId: req.userId! },
      create: {
        userId: req.userId!,
        status: nextStatus,
        certType: body.certType,
        storeName: body.storeName,
        categoryId: body.categoryId,
        contactName: body.contactName,
        contactPhone: body.contactPhone,
        businessLicenseKey: licenseKey,
        storePhotos: JSON.stringify(body.storePhotos),
      },
      update: {
        status: nextStatus,
        certType: body.certType,
        storeName: body.storeName,
        categoryId: body.categoryId,
        contactName: body.contactName,
        contactPhone: body.contactPhone,
        businessLicenseKey: licenseKey,
        storePhotos: JSON.stringify(body.storePhotos),
        rejectReason: null,
      },
    });

    if (nextStatus === 'PENDING_REVIEW') {
      emitAdminEvent({
        type: 'NEW_PENDING_MERCHANT',
        channel: 'AUDIT_PENDING',
        severity: 'INFO',
        title: '新的商家蓝V认证待审核',
        body: `商户「${cert.storeName}」已提交营业执照与资质，等待蓝V核验`,
        route: 'approvals/merchants',
        targetId: cert.id,
        payload: { certId: cert.id, storeName: cert.storeName, certType: cert.certType },
      });
    }

    return ok(
      res,
      {
        id: cert.id,
        userId: cert.userId,
        status: cert.status,
        certType: cert.certType,
        storeName: cert.storeName,
        categoryId: cert.categoryId,
        contactName: cert.contactName,
        contactPhone: cert.contactPhone,
        businessLicenseUrl: cert.businessLicenseKey || null,
        storePhotos: body.storePhotos,
        rejectReason: cert.rejectReason,
        expireAt: cert.expireAt,
      },
      body.isDraft ? '认证草稿已保存' : '商家蓝 V 认证资料已提交，等待管理员审核',
    );
  }),
);

/** GET /api/merchants/certify/status — 查询本人商家认证进度 */
router.get(
  '/certify/status',
  requireAuth,
  asyncHandler(async (req, res) => {
    const cert = await prisma.merchantCertification.findUnique({
      where: { userId: req.userId! },
      select: {
        id: true,
        userId: true,
        status: true,
        certType: true,
        storeName: true,
        categoryId: true,
        contactName: true,
        contactPhone: true,
        businessLicenseKey: true,
        storePhotos: true,
        rejectReason: true,
        expireAt: true,
        updatedAt: true,
      },
    });
    if (!cert) return ok(res, null);
    let photos: string[] = [];
    try {
      const parsed = JSON.parse(cert.storePhotos);
      if (Array.isArray(parsed)) photos = parsed;
    } catch {
      photos = [];
    }
    return ok(res, {
      id: cert.id,
      userId: cert.userId,
      status: cert.status,
      certType: cert.certType,
      storeName: cert.storeName,
      categoryId: cert.categoryId,
      contactName: cert.contactName,
      contactPhone: cert.contactPhone,
      businessLicenseUrl: cert.businessLicenseKey || null,
      storePhotos: photos,
      rejectReason: cert.rejectReason,
      expireAt: cert.expireAt,
      updatedAt: cert.updatedAt,
    });
  }),
);

/** POST /api/merchants/certify/confirm-active — 商家定期营业打卡续活 */
router.post(
  '/certify/confirm-active',
  requireAuth,
  asyncHandler(async (req, res) => {
    const existing = await prisma.merchantCertification.findUnique({ where: { userId: req.userId! } });
    if (!existing) throw new ApiError(404, '尚未提交商家认证');
    const updated = await prisma.merchantCertification.update({
      where: { id: existing.id },
      data: {
        lastConfirmedAt: new Date(),
        ...(existing.status === 'SUSPENDED' ? { status: 'APPROVED' } : {}),
      },
    });
    let photos: string[] = [];
    try {
      const parsed = JSON.parse(updated.storePhotos);
      if (Array.isArray(parsed)) photos = parsed;
    } catch {
      photos = [];
    }
    return ok(
      res,
      {
        id: updated.id,
        userId: updated.userId,
        status: updated.status,
        certType: updated.certType,
        storeName: updated.storeName,
        categoryId: updated.categoryId,
        contactName: updated.contactName,
        contactPhone: updated.contactPhone,
        businessLicenseUrl: updated.businessLicenseKey || null,
        storePhotos: photos,
        rejectReason: updated.rejectReason,
        expireAt: updated.expireAt,
        lastConfirmedAt: updated.lastConfirmedAt,
      },
      '打卡成功，店铺状态已恢复',
    );
  }),
);

/** POST /api/merchants/certify/ocr — 营业执照 OCR 暂未开通（规范返回 503，引导手动填写） */
router.post(
  '/certify/ocr',
  requireAuth,
  asyncHandler(async (_req, _res) => {
    throw new ApiError(503, '自动 OCR 识别暂未开通，请手动填写店铺与联系人信息并上传营业执照');
  }),
);

/** GET /api/merchants/leads/stats — 商家/卖家获客漏斗统计（信息浏览量、看号留资数、有效咨询统计） */
router.get(
  '/leads/stats',
  requireAuth,
  asyncHandler(async (req, res) => {
    const userId = req.userId!;
    const sevenDaysAgo = new Date(Date.now() - 7 * 86_400_000);

    const [postAgg, recentReveals, totalReveals, chatSessions] = await Promise.all([
      prisma.post.aggregate({
        where: { userId, status: 'PUBLISHED' },
        _count: { id: true },
        _sum: { viewCount: true, contactRevealCount: true },
      }),
      prisma.contactRevealLog.count({
        where: { publisherUserId: userId, createdAt: { gte: sevenDaysAgo } },
      }),
      prisma.contactRevealLog.count({
        where: { publisherUserId: userId },
      }),
      prisma.chatSession.count({
        where: { OR: [{ user1Id: userId }, { user2Id: userId }] },
      }),
    ]);

    return ok(res, {
      activePosts: postAgg._count.id,
      totalViews: postAgg._sum.viewCount ?? 0,
      totalContactReveals: totalReveals,
      last7DaysContactReveals: recentReveals,
      chatLeadSessions: chatSessions,
    });
  }),
);

/** GET /api/merchants/:id — 商家门店详情（零手机号直接裸露） */
router.get(
  '/:id',
  asyncHandler(async (req, res) => {
    const merchant = await prisma.merchant.findUnique({
      where: { id: req.params.id },
      select: {
        id: true,
        name: true,
        rating: true,
        avgPrice: true,
        tags: true,
        logo: true,
        banner: true,
        category: true,
        province: true,
        city: true,
        district: true,
        town: true,
        description: true,
        address: true,
        ownerId: true,
        createdAt: true,
      },
    });
    if (!merchant) throw new ApiError(404, '商家不存在');

    const posts = await prisma.post.findMany({
      where: { merchantId: merchant.id, status: 'PUBLISHED', isShadowBanned: false },
      orderBy: [{ isTop: 'desc' }, { refreshedAt: 'desc' }],
      take: 20,
      select: {
        id: true,
        title: true,
        priceType: true,
        priceCents: true,
        priceUnit: true,
        images: true,
        district: true,
        town: true,
        createdAt: true,
      },
    });

    let tags: string[] = [];
    try {
      const parsed = JSON.parse(merchant.tags);
      if (Array.isArray(parsed)) tags = parsed;
    } catch {
      tags = [];
    }

    return ok(res, {
      ...merchant,
      distance: 0,
      sales: 0,
      deliveryFee: 0,
      deliveryTime: 0,
      phone: '',
      avgPrice: Number((merchant.avgPrice / 100).toFixed(2)),
      tags,
      posts,
    });
  }),
);

export default router;
