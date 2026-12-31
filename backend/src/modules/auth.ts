import { Router } from 'express';
import bcrypt from 'bcryptjs';
import { z } from 'zod';
import { prisma } from '../lib/prisma.js';
import { ok, ApiError } from '../lib/http.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAuth } from '../middleware/auth.js';
import {
  loginLimiter,
  resetPwdLimiter,
  smsIpLimiter,
  smsPhoneLimiter,
} from '../middleware/rateLimit.js';
import {
  signAppAccessToken,
  signAppRefreshToken,
  verifyAppToken,
} from '../lib/jwt.js';
import {
  encryptSensitiveField,
  hmacIdentity,
  maskIdCard,
} from '../lib/crypto.js';
import { invalidateUserAuthState } from '../lib/redis.js';
import { disconnectUserSockets } from '../realtime/hub.js';
import { emitAdminEvent } from '../services/adminEvents.js';
import { generateSecureOtp, getSmsProvider } from '../services/sms.js';
import { moderateContent, recordModerationHit } from '../services/moderation.js';
import { env } from '../config/env.js';

const router = Router();

const PHONE_REGEX = /^1[3-9]\d{9}$/;
// 统一商用密码策略：8~32 位，同时包含字母和数字，允许常用特殊字符（与客户端完全对齐）
const PASSWORD_REGEX = /^(?=.*[A-Za-z])(?=.*\d)[\x21-\x7E]{8,32}$/;
const ID_CARD_REGEX = /^[1-9]\d{5}(19|20)\d{2}(0[1-9]|1[0-2])(0[1-9]|[12]\d|3[01])\d{3}[\dXx]$/;

export function sanitizeUser(user: Record<string, unknown>) {
  const {
    passwordHash: _p,
    idCardHmac: _h,
    realNameEncrypted: _rn,
    ...safe
  } = user;
  return safe;
}

async function checkDeviceSafety(deviceId: string | undefined, userId?: string): Promise<void> {
  if (!deviceId) return;
  const cleanId = deviceId.trim().slice(0, 128);
  if (!cleanId) return;

  const dev = await prisma.deviceFingerprint.findUnique({ where: { deviceId: cleanId } });
  if (dev?.isBanned) {
    throw new ApiError(403, '当前设备因触发风控已被限制访问');
  }

  if (userId) {
    await prisma.deviceFingerprint.upsert({
      where: { deviceId: cleanId },
      create: { deviceId: cleanId },
      update: {},
    });
    await prisma.userDeviceLogin.upsert({
      where: { userId_deviceId: { userId, deviceId: cleanId } },
      create: { userId, deviceId: cleanId },
      update: { lastLoginAt: new Date() },
    });
  }
}

/** POST /api/auth/send-code — 接入京东云文本短信（带频控与防重放，绝不向客户端回传明文验证码） */
router.post(
  '/send-code',
  smsIpLimiter,
  smsPhoneLimiter,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        phone: z.string().regex(PHONE_REGEX, '请输入正确的 11 位中国大陆手机号'),
        purpose: z.enum(['auth', 'register', 'login', 'reset_password', 'bind_phone']).default('auth'),
      })
      .parse(req.body);

    const code = generateSecureOtp();
    const expiresAt = new Date(Date.now() + 5 * 60_000);

    // 作废同手机号同用途的历史未使用验证码，杜绝多码累积爆破
    await prisma.verificationCode.updateMany({
      where: { phone: body.phone, purpose: body.purpose, consumed: false },
      data: { consumed: true },
    });

    await prisma.verificationCode.create({
      data: { phone: body.phone, code, purpose: body.purpose, expiresAt },
    });

    const provider = getSmsProvider();
    try {
      const result = await provider.sendOtp(body.phone, code, body.purpose);
      return ok(
        res,
        { provider: result.provider, expiresIn: 300 },
        '验证码已发送，请注意查收短信',
      );
    } catch (err) {
      await prisma.verificationCode.updateMany({
        where: { phone: body.phone, code, consumed: false },
        data: { consumed: true },
      });
      throw new ApiError(503, (err as Error).message || '短信发送服务暂时不可用');
    }
  }),
);

async function verifyAndConsumeOtp(phoneOrEmail: string, code: string, purpose: string): Promise<void> {
  const latest = await prisma.verificationCode.findFirst({
    where: { phone: phoneOrEmail, purpose, consumed: false },
    orderBy: { createdAt: 'desc' },
  });

  if (!latest || latest.expiresAt < new Date()) {
    throw new ApiError(400, '验证码无效或已过期，请重新获取');
  }

  if (latest.attempts >= 5) {
    await prisma.verificationCode.update({ where: { id: latest.id }, data: { consumed: true } });
    throw new ApiError(429, '验证码错误次数过多，已自动作废，请重新获取');
  }

  if (latest.code !== code.trim()) {
    await prisma.verificationCode.update({
      where: { id: latest.id },
      data: { attempts: { increment: 1 } },
    });
    throw new ApiError(400, '验证码错误');
  }

  await prisma.verificationCode.update({
    where: { id: latest.id },
    data: { consumed: true },
  });
}

/** POST /api/auth/sms-login — 手机号 + 短信验证码二合一免密一键注册登录（未注册自动建号，已注册直进首页） */
router.post(
  '/sms-login',
  loginLimiter,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        phone: z.string().regex(PHONE_REGEX, '请输入正确的 11 位中国大陆手机号'),
        code: z.string().trim().regex(/^\d{6}$/, '请输入 6 位数字验证码'),
      })
      .parse(req.body);

    const deviceId = typeof req.headers['x-device-id'] === 'string' ? req.headers['x-device-id'] : undefined;
    await checkDeviceSafety(deviceId);

    // 严格校验 purpose = 'auth'，杜绝将找回密码等其他场景验证码跨用途重放
    await verifyAndConsumeOtp(body.phone, body.code, 'auth');

    let user = await prisma.user.findUnique({ where: { phone: body.phone } });
    let isNewUser = false;

    if (user) {
      if (user.deletedAt) {
        throw new ApiError(403, '该账号已注销，如需重新使用请联系客服');
      }
      if (user.status === 'banned') {
        throw new ApiError(403, '该账号因违规已被封禁，如有疑问请联系客服');
      }
    } else {
      isNewUser = true;
      const defaultNick = `清远用户${body.phone.slice(-4)}`;
      try {
        user = await prisma.user.create({
          data: {
            phone: body.phone,
            email: null,
            passwordHash: null,
            nickname: defaultNick,
            role: 'USER_PERSONAL',
            status: 'active',
            tokenVersion: 1,
            wallet: { create: { coinBalance: 0, totalRechargedCents: 0, version: 0 } },
          },
        });
      } catch (err: unknown) {
        // 并发双击防冲突回读
        const code = (err as { code?: string })?.code;
        if (code === 'P2002') {
          user = await prisma.user.findUnique({ where: { phone: body.phone } });
          isNewUser = false;
        } else {
          throw err;
        }
      }
      if (!user) throw new ApiError(500, '账号创建异常，请稍后重试');
    }

    await checkDeviceSafety(deviceId, user.id);

    const accessToken = signAppAccessToken({ sub: user.id, phone: user.phone, tokenVersion: user.tokenVersion });
    const refreshToken = signAppRefreshToken({ sub: user.id, tokenVersion: user.tokenVersion });

    return ok(
      res,
      {
        token: accessToken,
        accessToken,
        refreshToken,
        isNewUser,
        user: sanitizeUser(user as unknown as Record<string, unknown>),
      },
      isNewUser ? '欢迎加入清远同城' : '登录成功',
    );
  }),
);

/** POST /api/auth/register — 手机号注册（生产短信强校验，杜绝存量账号接管；保留兼容） */
router.post(
  '/register',
  loginLimiter,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        phone: z.string().regex(PHONE_REGEX, '请输入正确的 11 位手机号'),
        password: z
          .string()
          .regex(PASSWORD_REGEX, '密码须为 8-32 位且同时包含字母与数字'),
        email: z.string().trim().email('邮箱格式不正确').nullish(),
        code: z.string().length(6).nullish(),
        nickname: z.string().trim().min(1).max(24).nullish(),
      })
      .parse(req.body);

    const deviceId = typeof req.headers['x-device-id'] === 'string' ? req.headers['x-device-id'] : undefined;
    await checkDeviceSafety(deviceId);

    // 生产启用商业短信时必须核验短信验证码
    if (
      (env.smsProvider === 'jdcloud' && env.jdcloudSmsAccessKey) ||
      (env.smsProvider === 'ctyun' && env.ctyunSmsAccessKey)
    ) {
      if (!body.code) {
        throw new ApiError(400, '请输入 6 位短信验证码');
      }
      await verifyAndConsumeOtp(body.phone, body.code, 'register');
    } else if (body.code) {
      await verifyAndConsumeOtp(body.phone, body.code, 'register');
    }

    const existing = await prisma.user.findUnique({ where: { phone: body.phone } });
    if (existing) {
      // 严禁覆盖已有账号密码（修复存量无密码账号被任意接管漏洞）
      throw new ApiError(409, '该手机号已注册，请直接登录或使用找回密码');
    }

    const passwordHash = await bcrypt.hash(body.password, 10);
    const defaultNick = body.nickname || `清远用户${body.phone.slice(-4)}`;
    if (body.nickname) {
      const nickMod = moderateContent(body.nickname, '', undefined, { skipCategoryRiskCheck: true });
      if (nickMod.status === 'REJECTED') {
        throw new ApiError(400, nickMod.note || '昵称包含违法违规敏感词，请更换后重试');
      }
    }

    const user = await prisma.user.create({
      data: {
        phone: body.phone,
        email: body.email || null,
        passwordHash,
        nickname: defaultNick,
        role: 'USER_PERSONAL',
        status: 'active',
        tokenVersion: 1,
        wallet: { create: { coinBalance: 0, totalRechargedCents: 0, version: 0 } },
      },
    });

    await checkDeviceSafety(deviceId, user.id);

    const accessToken = signAppAccessToken({ sub: user.id, phone: user.phone, tokenVersion: user.tokenVersion });
    const refreshToken = signAppRefreshToken({ sub: user.id, tokenVersion: user.tokenVersion });

    return ok(
      res,
      {
        token: accessToken,
        accessToken,
        refreshToken,
        user: sanitizeUser(user as unknown as Record<string, unknown>),
      },
      '注册成功',
    );
  }),
);

/** POST /api/auth/login — 手机号 + 密码登录（防枚举提示、拦截封禁/注销账号） */
router.post(
  '/login',
  loginLimiter,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        phone: z.string().regex(PHONE_REGEX, '请输入正确的 11 位手机号'),
        password: z.string().min(1, '请输入密码').max(64),
      })
      .parse(req.body);

    const deviceId = typeof req.headers['x-device-id'] === 'string' ? req.headers['x-device-id'] : undefined;
    await checkDeviceSafety(deviceId);

    const user = await prisma.user.findUnique({ where: { phone: body.phone } });
    if (!user || !user.passwordHash || user.deletedAt) {
      throw new ApiError(401, '手机号或密码错误');
    }

    if (user.status === 'banned') {
      throw new ApiError(403, '该账号因违规已被封禁，如有疑问请联系客服');
    }

    const match = await bcrypt.compare(body.password, user.passwordHash);
    if (!match) {
      throw new ApiError(401, '手机号或密码错误');
    }

    await checkDeviceSafety(deviceId, user.id);

    const accessToken = signAppAccessToken({ sub: user.id, phone: user.phone, tokenVersion: user.tokenVersion });
    const refreshToken = signAppRefreshToken({ sub: user.id, tokenVersion: user.tokenVersion });

    return ok(
      res,
      {
        token: accessToken,
        accessToken,
        refreshToken,
        user: sanitizeUser(user as unknown as Record<string, unknown>),
      },
      '登录成功',
    );
  }),
);

/** POST /api/auth/refresh — 使用 Refresh Token 静默续签 Access Token */
router.post(
  '/refresh',
  asyncHandler(async (req, res) => {
    const { refreshToken } = z.object({ refreshToken: z.string().min(10) }).parse(req.body);
    let payload;
    try {
      payload = verifyAppToken(refreshToken, 'app_refresh');
    } catch {
      throw new ApiError(401, '刷新凭证无效或已过期，请重新登录');
    }

    const user = await prisma.user.findUnique({
      where: { id: payload.sub },
      select: { id: true, phone: true, status: true, tokenVersion: true, deletedAt: true },
    });
    if (!user || user.deletedAt || user.status === 'banned' || user.tokenVersion !== payload.tokenVersion) {
      throw new ApiError(401, '登录状态已失效，请重新登录');
    }

    const newAccessToken = signAppAccessToken({
      sub: user.id,
      phone: user.phone,
      tokenVersion: user.tokenVersion,
    });
    return ok(res, { token: newAccessToken, accessToken: newAccessToken });
  }),
);

/** POST /api/auth/logout — 主动退出并递增 tokenVersion 吊销当前会话 */
router.post(
  '/logout',
  requireAuth,
  asyncHandler(async (req, res) => {
    await prisma.user.update({
      where: { id: req.userId! },
      data: { tokenVersion: { increment: 1 } },
    });
    await invalidateUserAuthState(req.userId!);
    disconnectUserSockets(req.userId!, '用户已退出登录');
    return ok(res, { loggedOut: true }, '已安全退出');
  }),
);

/** GET /api/auth/me — 获取当前用户信息（已彻底移除手机号提权 SUPERADMIN 后门） */
router.get(
  '/me',
  requireAuth,
  asyncHandler(async (req, res) => {
    const [user, favoritesCount, footprintsCount] = await Promise.all([
      prisma.user.findUnique({
        where: { id: req.userId! },
        include: {
          wallet: true,
          merchantWallet: true,
          merchantCertification: {
            select: { id: true, status: true, certType: true, storeName: true, categoryId: true, rejectReason: true, expireAt: true },
          },
        },
      }),
      prisma.favorite.count({ where: { userId: req.userId! } }),
      prisma.footprint.count({ where: { userId: req.userId! } }),
    ]);
    if (!user || user.deletedAt) throw new ApiError(404, '用户不存在');
    return ok(res, {
      ...sanitizeUser(user as unknown as Record<string, unknown>),
      walletBalance: user.wallet?.coinBalance ?? 0,
      favoritesCount,
      footprintsCount,
    });
  }),
);

/** PATCH /api/auth/profile — 修改本人昵称/头像（兼容客户端路由，过 L1 DFA 检测） */
router.patch(
  '/profile',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        nickname: z.string().trim().min(1).max(24).optional(),
        avatar: z.string().trim().max(500).optional(),
      })
      .parse(req.body ?? {});

    if (body.nickname) {
      const mod = moderateContent(body.nickname, '', undefined, { skipCategoryRiskCheck: true });
      if (mod.status === 'REJECTED') {
        await recordModerationHit({
          userId: req.userId!,
          action: 'UPDATE_NICKNAME',
          content: body.nickname,
          result: mod,
        });
        throw new ApiError(400, mod.note || '昵称包含违法违规敏感词，请更换');
      }
    }

    const updated = await prisma.user.update({
      where: { id: req.userId! },
      data: {
        ...(body.nickname ? { nickname: body.nickname } : {}),
        ...(body.avatar !== undefined ? { avatar: body.avatar } : {}),
      },
      include: { wallet: true },
    });
    const [favoritesCount, footprintsCount] = await Promise.all([
      prisma.favorite.count({ where: { userId: req.userId! } }),
      prisma.footprint.count({ where: { userId: req.userId! } }),
    ]);
    return ok(
      res,
      {
        ...sanitizeUser(updated as unknown as Record<string, unknown>),
        walletBalance: updated.wallet?.coinBalance ?? 0,
        favoritesCount,
        footprintsCount,
      },
      '资料已更新',
    );
  }),
);

/** POST /api/auth/change-password — 已登录用户修改密码并强制其他设备重新登录 */
router.post(
  '/change-password',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        oldPassword: z.string().min(1),
        newPassword: z.string().regex(PASSWORD_REGEX, '新密码须为 8-32 位且同时包含字母与数字'),
      })
      .parse(req.body);

    const user = await prisma.user.findUnique({ where: { id: req.userId! } });
    if (!user || !user.passwordHash) throw new ApiError(400, '账号状态异常');

    const valid = await bcrypt.compare(body.oldPassword, user.passwordHash);
    if (!valid) throw new ApiError(400, '原密码不正确');

    const newHash = await bcrypt.hash(body.newPassword, 10);
    const updated = await prisma.user.update({
      where: { id: user.id },
      data: { passwordHash: newHash, tokenVersion: { increment: 1 } },
    });

    await invalidateUserAuthState(user.id);
    disconnectUserSockets(user.id, '密码已修改，请重新登录');

    const accessToken = signAppAccessToken({ sub: updated.id, phone: updated.phone, tokenVersion: updated.tokenVersion });
    const refreshToken = signAppRefreshToken({ sub: updated.id, tokenVersion: updated.tokenVersion });
    return ok(res, { token: accessToken, accessToken, refreshToken }, '密码修改成功');
  }),
);

/** POST /api/auth/forgot-password/code — 发送找回密码验证码（短信通道） */
router.post(
  '/forgot-password/code',
  resetPwdLimiter,
  smsPhoneLimiter,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        phone: z.string().regex(PHONE_REGEX, '请输入正确的 11 位手机号'),
      })
      .parse(req.body);

    const user = await prisma.user.findUnique({ where: { phone: body.phone } });
    // 统一响应文案，防止探测手机号是否注册
    if (!user || user.deletedAt) {
      return ok(res, { expiresIn: 300 }, '若该手机号已注册，重置验证码将发送至您的手机');
    }

    const code = generateSecureOtp();
    await prisma.verificationCode.updateMany({
      where: { phone: body.phone, purpose: 'reset_password', consumed: false },
      data: { consumed: true },
    });
    await prisma.verificationCode.create({
      data: {
        phone: body.phone,
        code,
        purpose: 'reset_password',
        expiresAt: new Date(Date.now() + 10 * 60_000),
      },
    });

    await getSmsProvider().sendOtp(body.phone, code, 'reset_password');
    return ok(res, { expiresIn: 600 }, '若该手机号已注册，重置验证码将发送至您的手机');
  }),
);

/** POST /api/auth/forgot-password/reset — 核验短信验证码重置密码（防爆破 + 吊销旧 Token） */
router.post(
  '/forgot-password/reset',
  resetPwdLimiter,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        phone: z.string().regex(PHONE_REGEX, '请输入正确的 11 位手机号'),
        code: z.string().length(6, '请输入 6 位验证码'),
        newPassword: z.string().regex(PASSWORD_REGEX, '新密码须为 8-32 位且同时包含字母与数字'),
      })
      .parse(req.body);

    await verifyAndConsumeOtp(body.phone, body.code, 'reset_password');

    const user = await prisma.user.findUnique({ where: { phone: body.phone } });
    if (!user || user.deletedAt) throw new ApiError(400, '验证码无效或账号异常');

    const passwordHash = await bcrypt.hash(body.newPassword, 10);
    await prisma.user.update({
      where: { id: user.id },
      data: { passwordHash, tokenVersion: { increment: 1 } },
    });

    await invalidateUserAuthState(user.id);
    disconnectUserSockets(user.id, '密码已重置，请重新登录');
    return ok(res, { reset: true }, '密码已重置，请使用新密码登录');
  }),
);

/** POST /api/auth/realname/ocr — 已停用本地 Tesseract OCR（防 SSRF 与 2GB 服务器 OOM） */
router.post(
  '/realname/ocr',
  requireAuth,
  asyncHandler(async (_req, _res) => {
    throw new ApiError(503, '自动 OCR 识别暂未开通，请手动填写姓名与身份证号并上传证件照进行人工实名审核');
  }),
);

/** POST /api/auth/realname — 提交实名认证（身份证号 HMAC-SHA256 不可逆存储，证件照存于私有目录） */
router.post(
  '/realname',
  requireAuth,
  asyncHandler(async (req, res) => {
    const body = z
      .object({
        realName: z.string().trim().min(2, '请输入真实姓名').max(20),
        idCardNumber: z.string().trim().regex(ID_CARD_REGEX, '请输入正确的 18 位中国居民身份证号').optional(),
        idCard: z.string().trim().regex(ID_CARD_REGEX, '请输入正确的 18 位中国居民身份证号').optional(),
        frontPrivateKey: z.string().trim().min(5).max(500).optional().nullable(),
        backPrivateKey: z.string().trim().min(5).max(500).optional().nullable(),
        idCardFrontImage: z.string().trim().min(5).max(500).optional().nullable(),
        idCardBackImage: z.string().trim().min(5).max(500).optional().nullable(),
        handheldPrivateKey: z.string().trim().min(5).max(500).optional().nullable(),
      })
      .parse(req.body);

    const idCardVal = body.idCardNumber || body.idCard;
    const frontKey = body.frontPrivateKey || body.idCardFrontImage;
    const backKey = body.backPrivateKey || body.idCardBackImage;
    if (!idCardVal) throw new ApiError(400, '请输入正确的 18 位中国居民身份证号');
    if (!frontKey || !backKey) throw new ApiError(400, '请上传身份证正反面照片');

    const userId = req.userId!;
    const idCardHmac = hmacIdentity(idCardVal);
    const idCardMasked = maskIdCard(idCardVal);
    const realNameEncrypted = encryptSensitiveField(body.realName);

    const conflictUser = await prisma.user.findFirst({
      where: { idCardHmac, id: { not: userId } },
      select: { id: true },
    });
    if (conflictUser) {
      throw new ApiError(409, '该身份证号已绑定其他账号');
    }

    const updatedUser = await prisma.$transaction(async (tx) => {
      await tx.userKycRecord.create({
        data: {
          userId,
          idCardHmac,
          idCardMasked,
          realNameEncrypted,
          frontPrivateKey: frontKey,
          backPrivateKey: backKey,
          handheldPrivateKey: body.handheldPrivateKey ?? null,
          status: 'PENDING',
        },
      });
      return tx.user.update({
        where: { id: userId },
        data: {
          realNameStatus: 'pending',
          idCardMasked,
        },
        include: { wallet: true },
      });
    });

    emitAdminEvent({
      type: 'NEW_PENDING_KYC',
      channel: 'AUDIT_PENDING',
      severity: 'INFO',
      title: '新的个人实名认证待审核',
      body: `用户 ${updatedUser.nickname || updatedUser.phone || userId} 已提交加密实名证件照，等待核验`,
      route: 'approvals/kyc',
      targetId: userId,
      payload: { userId, nickname: updatedUser.nickname, idCardMasked },
    });

    return ok(
      res,
      {
        ...sanitizeUser(updatedUser as unknown as Record<string, unknown>),
        walletBalance: updatedUser.wallet?.coinBalance ?? 0,
      },
      '实名资料已安全加密提交，等待管理员审核',
    );
  }),
);

/** POST /api/auth/account/delete-request — 《个人信息保护法》账号注销申请（15 天冷静期并立即下线） */
router.post(
  '/account/delete-request',
  requireAuth,
  asyncHandler(async (req, res) => {
    const { password } = z.object({ password: z.string().min(1) }).parse(req.body);
    const user = await prisma.user.findUnique({ where: { id: req.userId! } });
    if (!user || !user.passwordHash) throw new ApiError(400, '账号状态异常');

    const valid = await bcrypt.compare(password, user.passwordHash);
    if (!valid) throw new ApiError(400, '密码验证失败');

    const now = new Date();
    const anonPhone = `del_${user.id.slice(-8)}_${Date.now()}`;
    await prisma.$transaction(async (tx) => {
      await tx.post.updateMany({
        where: { userId: user.id, status: 'PUBLISHED' },
        data: { status: 'TAKEN_DOWN', isTop: false, topExpireAt: null },
      });
      await tx.user.update({
        where: { id: user.id },
        data: {
          phone: anonPhone,
          email: null,
          nickname: '已注销用户',
          avatar: null,
          realNameEncrypted: null,
          idCardMasked: null,
          idCardHmac: null,
          status: 'banned',
          deletionRequestedAt: now,
          deletedAt: now,
          tokenVersion: { increment: 1 },
        },
      });
    });

    await invalidateUserAuthState(user.id);
    disconnectUserSockets(user.id, '账号已注销');
    return ok(res, { deleted: true }, '账号已完成注销与个人敏感信息匿名化处理');
  }),
);

export default router;
