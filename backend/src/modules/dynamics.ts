import { Router } from 'express';
import crypto from 'node:crypto';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { optionalAuth, requireAuth } from '../middleware/auth.js';
import { moderateContent, recordModerationHit } from '../services/moderation.js';

const router = Router();

const DURATION_MAP: Record<string, number> = {
  emergency: 3,
  gossip: 7,
  carpool: 3,
  car_rental: 7,
  help: 7,
};

/** POST /api/dynamics — 发布同城动态（修复原 req.user.id 必崩与 fail-open 漏洞） */
router.post(
  '/',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        category: z.string().trim().min(1).max(40),
        content: z.string().trim().min(2).max(1000),
        images: z.array(z.string().min(5).max(500)).max(9).default([]),
        province: z.string().max(40).default('广东省'),
        city: z.string().max(40).default('清远市'),
        district: z.string().max(40).optional(),
        town: z.string().max(60).optional(),
        streetAddress: z.string().max(200).optional(),
        userRequestedDuration: z.number().int().min(1).max(30).optional(),
      })
      .parse(req.body);

    const userId = req.userId!;
    const days = body.userRequestedDuration ?? DURATION_MAP[body.category] ?? 7;
    const expiresAt = new Date(Date.now() + days * 86_400_000);

    const mod = moderateContent(
      body.content,
      body.streetAddress ?? '',
      undefined,
      { skipCategoryRiskCheck: true },
    );
    if (mod.matchedWords && mod.matchedWords.length > 0) {
      await recordModerationHit({
        userId,
        action: 'PUBLISH_DYNAMIC',
        content: `${body.content} ${body.streetAddress ?? ''}`.trim(),
        result: mod,
      });
    }

    if (mod.status === 'REJECTED') {
      throw new ApiError(400, mod.note || '动态内容包含违法违规敏感词，严禁发布');
    }

    const evidenceHash = crypto
      .createHash('sha256')
      .update(JSON.stringify([userId, body.category, body.content, Date.now()]))
      .digest('hex');

    const dynamic = await prisma.dynamicPost.create({
      data: {
        userId,
        category: body.category,
        content: body.content,
        images: JSON.stringify(body.images),
        province: body.province,
        city: body.city,
        district: body.district ?? null,
        town: body.town ?? null,
        streetAddress: body.streetAddress ?? null,
        status: mod.status,
        reviewNote: mod.note ?? null,
        expiresAt,
        evidenceHash,
      },
      include: {
        user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true } },
      },
    });

    return ok(
      res,
      {
        ...dynamic,
        images: body.images,
      },
      mod.status === 'PENDING_MANUAL' ? '动态已提交人工复审' : '动态发布成功',
    );
  }),
);

/** GET /api/dynamics — 获取同城动态列表（分页上限 50，不泄露手机号） */
router.get(
  '/',
  optionalAuth,
  asyncHandler(async (req, res) => {
    const category = typeof req.query.category === 'string' ? req.query.category.trim() : '';
    const district = typeof req.query.district === 'string' ? req.query.district.trim() : '';
    const town = typeof req.query.town === 'string' ? req.query.town.trim() : '';
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const pageSize = Math.min(Math.max(1, Number(req.query.pageSize ?? 20) || 20), 50);

    const where = {
      status: 'PUBLISHED',
      expiresAt: { gt: new Date() },
      ...(category && category !== 'all' ? { category } : {}),
      ...(district ? { district } : {}),
      ...(town ? { town } : {}),
    };

    const [items, total] = await Promise.all([
      prisma.dynamicPost.findMany({
        where,
        orderBy: { createdAt: 'desc' },
        skip: (page - 1) * pageSize,
        take: pageSize,
        include: {
          user: { select: { id: true, nickname: true, avatar: true, realNameStatus: true } },
        },
      }),
      prisma.dynamicPost.count({ where }),
    ]);

    const formatted = items.map((d) => {
      let imgs: string[] = [];
      try {
        const parsed = JSON.parse(d.images);
        if (Array.isArray(parsed)) imgs = parsed;
      } catch {
        imgs = [];
      }
      return {
        ...d,
        title: d.content.slice(0, 30),
        description: d.content,
        postType: 'MOMENT',
        images: imgs,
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

/** DELETE /api/dynamics/:id — 删除本人动态 */
router.delete(
  '/:id',
  requireAuth,
  asyncHandler(async (req, res) => {
    const existing = await prisma.dynamicPost.findUnique({ where: { id: req.params.id } });
    if (!existing) throw new ApiError(404, '动态不存在');
    if (existing.userId !== req.userId) throw new ApiError(403, '只能删除自己发布的动态');
    await prisma.dynamicPost.update({ where: { id: existing.id }, data: { status: 'DELETED' } });
    return ok(res, { deleted: true }, '已删除');
  }),
);

export default router;
