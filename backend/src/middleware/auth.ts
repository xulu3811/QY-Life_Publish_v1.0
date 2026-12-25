import type { NextFunction, Request, Response } from 'express';
import { verifyAdminToken, verifyAppToken } from '../lib/jwt.js';
import { ApiError } from '../lib/http.js';
import { prisma } from '../lib/prisma.js';
import { getCachedAdminAuthState, getCachedUserAuthState } from '../lib/redis.js';

declare global {
  // eslint-disable-next-line @typescript-eslint/no-namespace
  namespace Express {
    interface Request {
      userId?: string;
      userPhone?: string;
      isAdmin?: boolean;
      adminId?: string;
      adminUsername?: string;
      adminRole?: string;
      adminMfaVerified?: boolean;
      adminDeviceId?: string;
      adminDeviceName?: string;
    }
  }
}

export type AdminRole = 'superadmin' | 'admin' | 'auditor' | 'finance';

async function loadUserAuth(userId: string) {
  return getCachedUserAuthState(userId, async () => {
    const user = await prisma.user.findUnique({
      where: { id: userId },
      select: { status: true, tokenVersion: true, deletedAt: true },
    });
    if (!user) return null;
    return {
      status: user.status,
      tokenVersion: user.tokenVersion,
      deletedAt: user.deletedAt ? user.deletedAt.toISOString() : null,
    };
  });
}

async function loadAdminAuth(adminId: string) {
  return getCachedAdminAuthState(adminId, async () => {
    const admin = await prisma.adminUser.findUnique({
      where: { id: adminId },
      select: { role: true, isActive: true, tokenVersion: true, totpEnabled: true },
    });
    if (!admin) return null;
    return admin;
  });
}

/** C 端强制鉴权：仅接受 app_access JWT，并实时校验封禁、注销与 tokenVersion 吊销状态 */
export function requireAuth(req: Request, _res: Response, next: NextFunction) {
  const header = req.headers.authorization;
  if (!header?.startsWith('Bearer ')) {
    return next(new ApiError(401, '未登录或登录已过期'));
  }

  let payload;
  try {
    payload = verifyAppToken(header.slice(7), 'app_access');
  } catch {
    return next(new ApiError(401, '登录凭证无效或已过期'));
  }

  loadUserAuth(payload.sub)
    .then((state) => {
      if (!state || state.deletedAt) {
        return next(new ApiError(401, '账号不存在或已注销'));
      }
      if (state.status === 'banned') {
        return next(new ApiError(403, '账号已被封禁，禁止访问'));
      }
      if (state.tokenVersion !== payload.tokenVersion) {
        return next(new ApiError(401, '登录状态已失效，请重新登录'));
      }
      req.userId = payload.sub;
      req.userPhone = payload.phone;
      next();
    })
    .catch(next);
}

const MFA_EXEMPT_ADMIN_PATHS = new Set([
  '/security/totp/setup',
  '/security/totp/verify',
  '/me',
]);

/** 管理后台强制鉴权：严格独立 ADMIN_JWT_SECRET + AdminUser 表 + tokenVersion + TOTP 校验（严禁 C 端 Token 混用） */
export function requireAdminAuth(req: Request, _res: Response, next: NextFunction) {
  const header = req.headers.authorization;
  if (!header?.startsWith('Bearer ')) {
    return next(new ApiError(401, '未登录或管理员会话已过期'));
  }

  let payload;
  try {
    payload = verifyAdminToken(header.slice(7));
  } catch {
    return next(new ApiError(401, '管理员凭证无效或已过期'));
  }

  loadAdminAuth(payload.sub)
    .then((admin) => {
      if (!admin || !admin.isActive) {
        return next(new ApiError(403, '管理员账号不存在或已停用'));
      }
      if (admin.tokenVersion !== payload.tokenVersion) {
        return next(new ApiError(401, '管理员会话已失效，请重新登录'));
      }
      if (admin.totpEnabled && !payload.mfaVerified && !MFA_EXEMPT_ADMIN_PATHS.has(req.path)) {
        return next(new ApiError(403, '请先完成双因子动态口令（TOTP）验证'));
      }
      req.userId = payload.sub;
      req.adminId = payload.sub;
      req.adminUsername = payload.username;
      req.isAdmin = true;
      req.adminRole = admin.role;
      req.adminMfaVerified = payload.mfaVerified;
      next();
    })
    .catch(next);
}

/** 细粒度 4 级 RBAC 拦截中间件（superadmin 拥有全部权限） */
export function requireAdminRole(...allowedRoles: AdminRole[]) {
  return (req: Request, _res: Response, next: NextFunction) => {
    if (!req.isAdmin || !req.adminRole) {
      return next(new ApiError(403, '需要管理员权限'));
    }
    if (req.adminRole === 'superadmin' || allowedRoles.includes(req.adminRole as AdminRole)) {
      return next();
    }
    return next(new ApiError(403, `权限不足：当前角色 (${req.adminRole}) 无权执行该操作`));
  };
}

/** C 端可选鉴权：仅有效、未封禁、未吊销的 app_access Token 挂载 userId */
export function optionalAuth(req: Request, _res: Response, next: NextFunction) {
  const header = req.headers.authorization;
  if (!header?.startsWith('Bearer ')) {
    return next();
  }

  let payload;
  try {
    payload = verifyAppToken(header.slice(7), 'app_access');
  } catch {
    return next();
  }

  loadUserAuth(payload.sub)
    .then((state) => {
      if (state && !state.deletedAt && state.status !== 'banned' && state.tokenVersion === payload.tokenVersion) {
        req.userId = payload.sub;
        req.userPhone = payload.phone;
      }
      next();
    })
    .catch(() => next());
}
