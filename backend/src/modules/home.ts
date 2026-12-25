import { Router } from 'express';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { QINGYUAN_DISTRICTS, matchNearestTownship } from '../data/qingyuan-geo.js';

const router = Router();

/** GET /api/home/banners — 首页启用的 Banner 轮播图 */
router.get(
  '/banners',
  asyncHandler(async (_req, res) => {
    const banners = await prisma.banner.findMany({
      where: { isActive: true },
      orderBy: { sortOrder: 'asc' },
    });
    return ok(res, banners);
  }),
);

/** GET /api/home/qingyuan-geo — 清远市 8 区县 85 乡镇离线行政区划树与中心坐标 */
router.get(
  '/qingyuan-geo',
  asyncHandler(async (_req, res) => {
    return ok(res, {
      province: '广东省',
      city: '清远市',
      districts: QINGYUAN_DISTRICTS,
    });
  }),
);

/** GET /api/home/resolve-town?lat=&lng= — 零第三方地图 SDK，离线坐标秒级解析清远所属区县乡镇 */
router.get(
  '/resolve-town',
  asyncHandler(async (req, res) => {
    const lat = Number(req.query.lat);
    const lng = Number(req.query.lng);
    if (!Number.isFinite(lat) || !Number.isFinite(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
      throw new ApiError(400, '请提供有效的经纬度坐标');
    }
    return ok(res, matchNearestTownship(lat, lng));
  }),
);

/** GET /api/home/matrix — 首页严选商家与热门信息矩阵（已修复大写 PUBLISHED，零手机号泄露） */
router.get(
  '/matrix',
  asyncHandler(async (req, res) => {
    const district = typeof req.query.district === 'string' ? req.query.district.trim() : '';
    const town = typeof req.query.town === 'string' ? req.query.town.trim() : '';

    const [featuredPosts, topMerchants, hotCategories] = await Promise.all([
      prisma.post.findMany({
        where: {
          status: 'PUBLISHED',
          isShadowBanned: false,
          ...(district ? { district } : {}),
          ...(town ? { town } : {}),
        },
        orderBy: [{ isTop: 'desc' }, { refreshedAt: 'desc' }],
        take: 12,
        select: {
          id: true,
          title: true,
          category: true,
          priceType: true,
          priceCents: true,
          priceUnit: true,
          images: true,
          district: true,
          town: true,
          isTop: true,
          isUrgent: true,
          refreshedAt: true,
          user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true, role: true } },
        },
      }),
      prisma.merchant.findMany({
        where: { status: 'active', ...(district ? { district } : {}) },
        orderBy: { rating: 'desc' },
        take: 8,
        select: {
          id: true,
          name: true,
          logo: true,
          banner: true,
          rating: true,
          category: true,
          district: true,
          town: true,
        },
      }),
      prisma.category.findMany({
        where: { isActive: true, parentId: null },
        orderBy: { sortOrder: 'asc' },
        take: 10,
        select: { id: true, name: true, icon: true, iconUrl: true, isHot: true },
      }),
    ]);

    const formattedPosts = featuredPosts.map((p) => {
      let images: string[] = [];
      try {
        const parsed = JSON.parse(p.images);
        if (Array.isArray(parsed)) images = parsed;
      } catch {
        images = [];
      }
      return {
        ...p,
        description: '',
        status: 'PUBLISHED',
        createdAt: p.refreshedAt,
        price: p.priceCents !== null ? Number((p.priceCents / 100).toFixed(2)) : null,
        images,
      };
    });

    return ok(res, {
      featuredMerchants: formattedPosts,
      specialOffers: [],
      hotCategories,
      topMerchants,
      featuredPosts: formattedPosts,
    });
  }),
);

export default router;
