import { Router } from 'express';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';

const router = Router();

const addressSchema = z.object({
  name: z.string().trim().min(1).max(30),
  phone: z.string().trim().min(6).max(20),
  tag: z.string().trim().max(20).default('家'),
  province: z.string().trim().max(40).default('广东省'),
  city: z.string().trim().max(40).default('清远市'),
  district: z.string().trim().max(40).optional(),
  town: z.string().trim().max(60).optional(),
  address: z.string().trim().min(2).max(200),
  isDefault: z.boolean().default(false),
});

/** GET /api/addresses — 我的常用联系地址 */
router.get(
  '/',
  requireAuth,
  asyncHandler(async (req, res) => {
    const items = await prisma.address.findMany({
      where: { userId: req.userId! },
      orderBy: [{ isDefault: 'desc' }, { createdAt: 'desc' }],
    });
    return ok(res, items);
  }),
);

/** POST /api/addresses — 新增常用地址（已彻底移除旧经纬度字段，对齐四级行政区划） */
router.post(
  '/',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = addressSchema.parse(req.body);
    const created = await prisma.$transaction(async (tx) => {
      if (body.isDefault) {
        await tx.address.updateMany({ where: { userId: req.userId! }, data: { isDefault: false } });
      }
      return tx.address.create({
        data: { ...body, userId: req.userId! },
      });
    });
    return ok(res, created, '地址已保存');
  }),
);

/** PUT /api/addresses/:id — 更新常用地址 */
router.put(
  '/:id',
  requireAuth,
  asyncHandler(async (req, res) => {
    const existing = await prisma.address.findUnique({ where: { id: req.params.id } });
    if (!existing || existing.userId !== req.userId) {
      throw new ApiError(404, '地址不存在');
    }
    const body = addressSchema.partial().parse(req.body);
    const updated = await prisma.$transaction(async (tx) => {
      if (body.isDefault) {
        await tx.address.updateMany({ where: { userId: req.userId! }, data: { isDefault: false } });
      }
      return tx.address.update({ where: { id: existing.id }, data: body });
    });
    return ok(res, updated, '地址已更新');
  }),
);

/** DELETE /api/addresses/:id — 删除常用地址 */
router.delete(
  '/:id',
  requireAuth,
  asyncHandler(async (req, res) => {
    const existing = await prisma.address.findUnique({ where: { id: req.params.id } });
    if (!existing || existing.userId !== req.userId) {
      throw new ApiError(404, '地址不存在');
    }
    await prisma.address.delete({ where: { id: existing.id } });
    return ok(res, { deleted: true });
  }),
);

export default router;
