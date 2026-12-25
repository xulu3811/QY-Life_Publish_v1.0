import crypto from 'node:crypto';
import type { IncomingHttpHeaders } from 'node:http';
import type { NextFunction, Request, Response } from 'express';
import { env } from '../config/env.js';
import { ApiError } from '../lib/http.js';

export type AuthorizedAdminDeviceId = 'pc-seth' | 'phone-s24plus' | 'phone-findx8';

export interface AuthorizedAdminDeviceProfile {
  id: AuthorizedAdminDeviceId;
  label: string;
  platform: 'windows-pc' | 'android-phone';
  hardwareSummary: string;
  certCn: string;
  allowAndroidApp: boolean;
  /** 当 Android 管理端上报硬件头时执行二次交叉核验 */
  verifyAndroidHardware?: (manufacturer: string, brand: string, model: string) => boolean;
}

export const AUTHORIZED_ADMIN_DEVICE_PROFILES: Record<AuthorizedAdminDeviceId, AuthorizedAdminDeviceProfile> = {
  'pc-seth': {
    id: 'pc-seth',
    label: '本机电脑 Seth (Windows 11)',
    platform: 'windows-pc',
    hardwareSummary: 'B760M-HDV/M.2 · i5-13400F · DeviceID 12538A84-****-BAF22',
    certCn: 'qy-admin-pc-seth',
    allowAndroidApp: false,
  },
  'phone-s24plus': {
    id: 'phone-s24plus',
    label: '三星 Galaxy S24+ (SM-S926U1)',
    platform: 'android-phone',
    hardwareSummary: 'SM-S926U1 · SN R5CX711**** · IMEI 350822******421',
    certCn: 'qy-admin-phone-s24plus',
    allowAndroidApp: true,
    verifyAndroidHardware: (manufacturer, brand, model) => {
      const m = manufacturer.toLowerCase();
      const b = brand.toLowerCase();
      const mod = model.trim().toUpperCase();
      return (m.includes('samsung') || b.includes('samsung')) && mod === 'SM-S926U1';
    },
  },
  'phone-findx8': {
    id: 'phone-findx8',
    label: 'OPPO Find X8',
    platform: 'android-phone',
    hardwareSummary: 'OPPO Find X8 · SN F6WOMNJ**** · IMEI 861929******559 · MAC 4c:92:**:db:1d',
    certCn: 'qy-admin-phone-findx8',
    allowAndroidApp: true,
    verifyAndroidHardware: (manufacturer, brand) => {
      const m = manufacturer.toLowerCase();
      const b = brand.toLowerCase();
      return m.includes('oppo') || b.includes('oppo');
    },
  },
};

export interface AdminDeviceGuardConfig {
  enabled: boolean;
  gatewaySecret: string;
  allowedCertFps: Record<string, string>; // lowercase fingerprint -> deviceId
}

export interface AdminDeviceVerifyResult {
  allowed: boolean;
  deviceId?: AuthorizedAdminDeviceId;
  deviceLabel?: string;
  reason?: string;
}

export const UNAUTHORIZED_DEVICE_MESSAGE =
  '未授权硬件设备：清远运营台仅授权指定 3 台终端访问，其他设备仅限普通用户（个人/商家）身份使用';

function headerValue(headers: IncomingHttpHeaders, key: string): string {
  const val = headers[key.toLowerCase()];
  if (Array.isArray(val)) return String(val[0] ?? '').trim();
  return typeof val === 'string' ? val.trim() : '';
}

function timingSafeStringEqual(a: string, b: string): boolean {
  const bufA = Buffer.from(a, 'utf8');
  const bufB = Buffer.from(b, 'utf8');
  if (bufA.length !== bufB.length || bufA.length === 0) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

export function verifyAdminDeviceRequest(
  headers: IncomingHttpHeaders,
  config: AdminDeviceGuardConfig = {
    enabled: env.adminDeviceLockEnabled,
    gatewaySecret: env.adminGatewaySecret,
    allowedCertFps: env.adminAllowedCertFps,
  },
): AdminDeviceVerifyResult {
  if (!config.enabled) {
    return { allowed: true };
  }

  // 1. 强校验 Nginx 网关内部防伪密钥，杜绝客户端直连绕过或伪造头
  const gatewaySecret = headerValue(headers, 'x-admin-gateway-secret');
  if (!timingSafeStringEqual(gatewaySecret, config.gatewaySecret)) {
    return { allowed: false, reason: 'missing_or_invalid_gateway_secret' };
  }

  // 2. 强校验 Nginx mTLS 证书验证结果
  const clientVerify = headerValue(headers, 'x-admin-client-verify');
  if (clientVerify !== 'SUCCESS') {
    return { allowed: false, reason: `mtls_verify_failed:${clientVerify || 'NONE'}` };
  }

  // 3. 强校验客户端证书指纹是否在 3 台唯一硬件白名单中
  const rawFp = headerValue(headers, 'x-admin-client-fp').toLowerCase().replace(/:/g, '');
  if (!rawFp) {
    return { allowed: false, reason: 'missing_client_cert_fingerprint' };
  }
  const matchedId = config.allowedCertFps[rawFp] as AuthorizedAdminDeviceId | undefined;
  if (!matchedId || !(matchedId in AUTHORIZED_ADMIN_DEVICE_PROFILES)) {
    return { allowed: false, reason: 'cert_fingerprint_not_in_whitelist' };
  }

  const profile = AUTHORIZED_ADMIN_DEVICE_PROFILES[matchedId];

  // 4. 硬件归属二次交叉校验（防止将授权证书迁移至其他硬件型号）
  const userAgent = headerValue(headers, 'user-agent');
  const devManufacturer = headerValue(headers, 'x-admin-device-manufacturer');
  const devBrand = headerValue(headers, 'x-admin-device-brand');
  const devModel = headerValue(headers, 'x-admin-device-model');
  const isAndroidAdminClient =
    userAgent.includes('QYAdminAndroid') ||
    devManufacturer.length > 0 ||
    devBrand.length > 0 ||
    devModel.length > 0;

  if (isAndroidAdminClient) {
    if (!profile.allowAndroidApp) {
      return { allowed: false, reason: `pc_cert_rejected_on_android:${matchedId}` };
    }
    if (profile.verifyAndroidHardware) {
      const hwOk = profile.verifyAndroidHardware(devManufacturer, devBrand, devModel);
      if (!hwOk) {
        return {
          allowed: false,
          reason: `android_hardware_mismatch:${matchedId}:${devManufacturer}/${devBrand}/${devModel}`,
        };
      }
    }
  }

  return {
    allowed: true,
    deviceId: profile.id,
    deviceLabel: profile.label,
  };
}

export function requireAuthorizedAdminDevice(req: Request, _res: Response, next: NextFunction) {
  const result = verifyAdminDeviceRequest(req.headers);
  if (!result.allowed) {
    console.warn(
      JSON.stringify({
        event: 'ADMIN_DEVICE_BLOCKED',
        reason: result.reason,
        ip: req.ip,
        method: req.method,
        path: req.originalUrl,
        ua: req.headers['user-agent'] ?? '',
        time: new Date().toISOString(),
      }),
    );
    return next(new ApiError(403, UNAUTHORIZED_DEVICE_MESSAGE));
  }

  if (result.deviceId) {
    req.adminDeviceId = result.deviceId;
    req.adminDeviceName = result.deviceLabel;
  }
  return next();
}

export function getAuthorizedAdminDevicesSummary(currentDeviceId?: string) {
  const fpByDevice: Record<string, string> = {};
  for (const [fp, devId] of Object.entries(env.adminAllowedCertFps)) {
    fpByDevice[devId] = fp;
  }

  return Object.values(AUTHORIZED_ADMIN_DEVICE_PROFILES).map((p) => {
    const fp = fpByDevice[p.id] ?? '';
    return {
      id: p.id,
      label: p.label,
      platform: p.platform,
      hardwareSummary: p.hardwareSummary,
      certCn: p.certCn,
      fingerprintShort: fp ? `${fp.slice(0, 8)}…${fp.slice(-6)}` : '未配置',
      configured: Boolean(fp),
      isCurrentSession: currentDeviceId === p.id,
    };
  });
}
