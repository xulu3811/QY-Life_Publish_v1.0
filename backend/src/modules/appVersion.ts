import { Router } from 'express';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAdminAuth, requireAdminRole } from '../middleware/auth.js';
import { broadcastToAll } from '../realtime/hub.js';

/** 仅允许 https:// 协议，彻底杜绝 javascript: XSS 与明文 HTTP 劫持 */
const httpsUrlSchema = z
  .string()
  .trim()
  .url('请输入合法的 HTTPS 下载链接')
  .refine((u) => /^https:\/\/[^\s]+$/i.test(u), '下载地址必须强制使用 https:// 协议');

/** 公开路由：挂在 /api/app */
export const publicAppVersionRouter = Router();

publicAppVersionRouter.get(
  '/version',
  asyncHandler(async (_req, res) => {
    const version = await prisma.appVersion.findFirst({
      where: { isActive: true },
      orderBy: { versionCode: 'desc' },
    });
    return ok(res, version ?? null, version ? '获取成功' : '暂无可用版本');
  }),
);

/** 管理端路由：挂在 /api/admin（严禁再暴露在 /api/app 下） */
export const adminAppVersionRouter = Router();

adminAppVersionRouter.use(requireAdminAuth);

adminAppVersionRouter.get(
  '/versions',
  asyncHandler(async (req, res) => {
    const page = Math.max(1, Number(req.query.page ?? 1) || 1);
    const limit = Math.min(Math.max(1, Number(req.query.limit ?? 20) || 20), 50);

    const [versions, total] = await Promise.all([
      prisma.appVersion.findMany({
        orderBy: { versionCode: 'desc' },
        skip: (page - 1) * limit,
        take: limit,
      }),
      prisma.appVersion.count(),
    ]);

    return ok(res, { versions, total, page, limit });
  }),
);

adminAppVersionRouter.post(
  '/version',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const data = z
      .object({
        versionName: z.string().trim().min(1).max(30),
        versionCode: z.number().int().positive(),
        downloadUrl: httpsUrlSchema,
        releaseNotes: z.string().trim().min(1).max(2000),
        isForced: z.boolean().default(false),
        isActive: z.boolean().default(true),
        fileSize: z.number().int().positive().optional(),
        sha256: z.string().regex(/^[a-fA-F0-9]{64}$/, 'SHA-256 必须为 64 位十六进制校验和'),
        md5: z.string().regex(/^[a-fA-F0-9]{32}$/).optional(),
      })
      .parse(req.body);

    const version = await prisma.$transaction(async (tx) => {
      if (data.isActive) {
        await tx.appVersion.updateMany({
          where: { isActive: true, versionCode: { lt: data.versionCode } },
          data: { isActive: false },
        });
      }
      const created = await tx.appVersion.create({ data });
      await tx.adminAuditLog.create({
        data: {
          adminId: req.adminId!,
          targetType: 'APP_VERSION',
          targetId: created.id,
          actionType: 'PUBLISH_APP_VERSION',
          reason: `发布版本 v${created.versionName} (${created.versionCode})`,
          afterJson: JSON.stringify({ versionName: created.versionName, sha256: created.sha256, isForced: created.isForced }),
          ip: req.ip,
        },
      });
      return created;
    });

    if (version.isActive) {
      broadcastToAll({ event: 'APP_UPDATE_AVAILABLE', data: version });
    }
    return ok(res, version, '安全版本发布成功');
  }),
);

adminAppVersionRouter.patch(
  '/versions/:id',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const data = z
      .object({
        isActive: z.boolean().optional(),
        isForced: z.boolean().optional(),
        releaseNotes: z.string().trim().min(1).max(2000).optional(),
        downloadUrl: httpsUrlSchema.optional(),
        sha256: z.string().regex(/^[a-fA-F0-9]{64}$/).optional(),
      })
      .parse(req.body);

    const version = await prisma.$transaction(async (tx) => {
      if (data.isActive === true) {
        await tx.appVersion.updateMany({ where: { isActive: true }, data: { isActive: false } });
      }
      return tx.appVersion.update({ where: { id: req.params.id }, data });
    });

    if (data.isActive === true) {
      broadcastToAll({ event: 'APP_UPDATE_AVAILABLE', data: version });
    }
    return ok(res, version, '版本更新成功');
  }),
);

adminAppVersionRouter.delete(
  '/versions/:id',
  requireAdminRole('admin'),
  asyncHandler(async (req, res) => {
    const existing = await prisma.appVersion.findUnique({ where: { id: req.params.id } });
    if (!existing) throw new ApiError(404, '版本不存在');
    if (existing.isActive) throw new ApiError(400, '无法删除当前激活版本，请先切换其他版本');
    await prisma.appVersion.delete({ where: { id: existing.id } });
    return ok(res, null, '已删除');
  }),
);

export default publicAppVersionRouter;
