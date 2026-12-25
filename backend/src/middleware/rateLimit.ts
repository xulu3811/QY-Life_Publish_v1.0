import type { NextFunction, Request, Response } from 'express';
import { ApiError } from '../lib/http.js';
import { incrRateLimitCounter } from '../lib/redis.js';

export interface RateLimitOptions {
  keyPrefix: string;
  windowSec: number;
  max: number;
  message?: string;
  keyGenerator?: (req: Request) => string;
}

function getClientIp(req: Request): string {
  const xff = req.headers['x-forwarded-for'];
  if (typeof xff === 'string' && xff.trim()) {
    return xff.split(',')[0].trim();
  }
  const realIp = req.headers['x-real-ip'];
  if (typeof realIp === 'string' && realIp.trim()) {
    return realIp.trim();
  }
  return req.ip || req.socket.remoteAddress || 'unknown';
}

export function createRateLimiter(options: RateLimitOptions) {
  const {
    keyPrefix,
    windowSec,
    max,
    message = '操作过于频繁，请稍后再试',
    keyGenerator = (req) => getClientIp(req),
  } = options;

  return (req: Request, res: Response, next: NextFunction) => {
    const identity = keyGenerator(req) || 'anonymous';
    const key = `rl:${keyPrefix}:${identity}`;
    incrRateLimitCounter(key, windowSec)
      .then(({ count, ttlSec }) => {
        res.setHeader('X-RateLimit-Limit', String(max));
        res.setHeader('X-RateLimit-Remaining', String(Math.max(0, max - count)));
        if (count > max) {
          res.setHeader('Retry-After', String(ttlSec));
          return next(new ApiError(429, message));
        }
        next();
      })
      .catch(next);
  };
}

/** 登录与后台登录防爆破限流：单 IP+账号 10 分钟内最多 10 次 */
export const loginLimiter = createRateLimiter({
  keyPrefix: 'login',
  windowSec: 600,
  max: 10,
  message: '登录尝试过于频繁，请 10 分钟后再试',
  keyGenerator: (req) => {
    const acct = String(req.body?.phone || req.body?.username || '').trim().toLowerCase();
    return `${getClientIp(req)}:${acct}`;
  },
});

/** 短信发送限流：单手机号 60 秒 1 次 */
export const smsPhoneLimiter = createRateLimiter({
  keyPrefix: 'sms_phone',
  windowSec: 60,
  max: 1,
  message: '验证码发送过于频繁，请 60 秒后再试',
  keyGenerator: (req) => String(req.body?.phone || req.body?.email || getClientIp(req)).trim().toLowerCase(),
});

/** 短信发送 IP 限流：单 IP 10 分钟最多 8 次 */
export const smsIpLimiter = createRateLimiter({
  keyPrefix: 'sms_ip',
  windowSec: 600,
  max: 8,
  message: '当前网络请求验证码过于频繁，请稍后再试',
});

/** 找回密码限流：单 IP 15 分钟最多 5 次 */
export const resetPwdLimiter = createRateLimiter({
  keyPrefix: 'reset_pwd',
  windowSec: 900,
  max: 5,
  message: '密码重置请求过于频繁，请 15 分钟后再试',
});

/** 上传限流：单用户 10 分钟最多 30 次 */
export const uploadLimiter = createRateLimiter({
  keyPrefix: 'upload',
  windowSec: 600,
  max: 30,
  message: '上传过于频繁，请稍后再试',
  keyGenerator: (req) => req.userId || req.adminId || getClientIp(req),
});

/** 联系方式查看防爬虫限流：单实名用户 24 小时最多查看 20 次 */
export const contactRevealLimiter = createRateLimiter({
  keyPrefix: 'contact_reveal',
  windowSec: 86_400,
  max: 20,
  message: '今日查看联系方式次数已达上限，请使用站内微聊联系',
  keyGenerator: (req) => req.userId || getClientIp(req),
});

/** 全站基础防护限流：单 IP 每分钟 300 次 */
export const generalApiLimiter = createRateLimiter({
  keyPrefix: 'api_global',
  windowSec: 60,
  max: 300,
  message: '请求过于频繁，请稍后再试',
});
