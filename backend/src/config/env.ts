import dotenv from 'dotenv';
import path from 'node:path';

dotenv.config();

const FORBIDDEN_SECRET_PATTERNS = [
  'dev-secret',
  'change-me',
  'please-change',
  'lslife-super-secret',
  'default-key',
  '123456',
];

export type SmsProviderType = 'jdcloud' | 'ctyun' | 'dev_console';
export type PaymentModeType = 'wechat_qr_manual' | 'wechat_v3';

export function resolveSecret(
  rawEnv: NodeJS.ProcessEnv,
  key: string,
  devFallback: string,
  isProd: boolean,
): string {
  const val = (rawEnv[key] ?? '').trim();
  if (isProd) {
    if (!val || val.length < 32) {
      throw new Error(`[Security] Production startup aborted: ${key} must be set and >= 32 characters.`);
    }
    const lower = val.toLowerCase();
    for (const bad of FORBIDDEN_SECRET_PATTERNS) {
      if (lower.includes(bad)) {
        throw new Error(`[Security] Production startup aborted: ${key} contains forbidden placeholder "${bad}".`);
      }
    }
    return val;
  }

  if (!val) {
    if (rawEnv.NODE_ENV !== 'test') {
      console.warn(`[DEV WARNING] ${key} is unset; using development-only ephemeral fallback. Never use in production.`);
    }
    return devFallback;
  }
  return val;
}

export function buildEnv(rawEnv: NodeJS.ProcessEnv = process.env) {
  const nodeEnv = rawEnv.NODE_ENV ?? 'development';
  const isProd = nodeEnv === 'production';

  const appJwtSecret = resolveSecret(
    rawEnv,
    'APP_JWT_SECRET',
    '__dev_only_app_jwt_secret_not_for_prod_0123456789__',
    isProd,
  );
  const adminJwtSecret = resolveSecret(
    rawEnv,
    'ADMIN_JWT_SECRET',
    '__dev_only_admin_jwt_secret_not_for_prod_9876543210__',
    isProd,
  );
  const chatSecretKey = resolveSecret(
    rawEnv,
    'CHAT_SECRET_KEY',
    '__dev_only_chat_aes_secret_not_for_prod_abcdef0123__',
    isProd,
  );
  const kycPepper = resolveSecret(
    rawEnv,
    'KYC_PEPPER',
    '__dev_only_kyc_hmac_pepper_not_for_prod_fedcba9876__',
    isProd,
  );

  if (isProd && appJwtSecret === adminJwtSecret) {
    throw new Error('[Security] Production startup aborted: APP_JWT_SECRET and ADMIN_JWT_SECRET must be distinct.');
  }
  if (isProd && (chatSecretKey === appJwtSecret || chatSecretKey === adminJwtSecret)) {
    throw new Error('[Security] Production startup aborted: CHAT_SECRET_KEY must be independent from JWT secrets.');
  }

  const publicBaseUrl = (rawEnv.PUBLIC_BASE_URL ?? 'https://117.72.178.31').trim().replace(/\/+$/, '');
  const defaultOrigins = isProd
    ? [publicBaseUrl]
    : [publicBaseUrl, 'http://localhost:5173', 'http://127.0.0.1:5173', 'http://localhost:4000'];

  const corsOrigins = rawEnv.CORS_ORIGINS
    ? rawEnv.CORS_ORIGINS.split(',').map((s) => s.trim()).filter(Boolean)
    : defaultOrigins;

  const smsProviderRaw = (rawEnv.SMS_PROVIDER ?? (isProd ? 'jdcloud' : 'dev_console')).trim().toLowerCase();
  const smsProvider: SmsProviderType =
    smsProviderRaw === 'jdcloud' ? 'jdcloud' : smsProviderRaw === 'ctyun' ? 'ctyun' : 'dev_console';

  const paymentModeRaw = (rawEnv.PAYMENT_MODE ?? 'wechat_qr_manual').trim().toLowerCase();
  const paymentMode: PaymentModeType = paymentModeRaw === 'wechat_v3' ? 'wechat_v3' : 'wechat_qr_manual';

  // Admin Hardware Device Lock (mTLS + Hardware Fingerprint Whitelist)
  const adminDeviceLockEnabled = (rawEnv.ADMIN_DEVICE_LOCK_ENABLED ?? 'false').trim().toLowerCase() === 'true';
  const adminGatewaySecret = (rawEnv.ADMIN_GATEWAY_SECRET ?? '').trim();
  const adminAllowedCertFps: Record<string, string> = {};
  const rawCertFps = (rawEnv.ADMIN_ALLOWED_CERT_FPS ?? '').trim();
  if (rawCertFps) {
    for (const pair of rawCertFps.split(',')) {
      const idx = pair.indexOf(':');
      if (idx > 0) {
        const deviceId = pair.slice(0, idx).trim();
        const fp = pair.slice(idx + 1).trim().toLowerCase().replace(/:/g, '');
        if (deviceId && /^[0-9a-f]{40,64}$/.test(fp)) {
          adminAllowedCertFps[fp] = deviceId;
        }
      }
    }
  }
  if (adminDeviceLockEnabled) {
    if (adminGatewaySecret.length < 32) {
      throw new Error(
        '[Security] Startup aborted: ADMIN_GATEWAY_SECRET must be >= 32 characters when ADMIN_DEVICE_LOCK_ENABLED=true.',
      );
    }
    if (Object.keys(adminAllowedCertFps).length === 0) {
      throw new Error(
        '[Security] Startup aborted: ADMIN_ALLOWED_CERT_FPS must define at least one authorized hardware certificate fingerprint.',
      );
    }
  }

  return {
    nodeEnv,
    isProd,
    port: Number(rawEnv.PORT ?? 4000),
    publicBaseUrl,
    corsOrigins,

    // Dual-track JWT & encryption secrets
    appJwtSecret,
    appJwtAccessExpiresIn: rawEnv.APP_JWT_ACCESS_EXPIRES_IN ?? '2h',
    appJwtRefreshExpiresIn: rawEnv.APP_JWT_REFRESH_EXPIRES_IN ?? '30d',
    adminJwtSecret,
    adminJwtExpiresIn: rawEnv.ADMIN_JWT_EXPIRES_IN ?? '8h',
    chatSecretKey,
    kycPepper,

    // Admin hardware device lock
    adminDeviceLockEnabled,
    adminGatewaySecret,
    adminAllowedCertFps,

    // SMS (JD Cloud SMS default in production; CTYun kept as fallback)
    smsProvider,
    jdcloudSmsRegion: (rawEnv.JDCLOUD_SMS_REGION ?? 'cn-north-1').trim(),
    jdcloudSmsEndpoint: (rawEnv.JDCLOUD_SMS_ENDPOINT ?? 'https://sms.jdcloud-api.com').trim().replace(/\/+$/, ''),
    jdcloudSmsAccessKey: (rawEnv.JDCLOUD_SMS_ACCESS_KEY ?? '').trim(),
    jdcloudSmsSecretKey: (rawEnv.JDCLOUD_SMS_SECRET_KEY ?? '').trim(),
    jdcloudSmsSignId: (rawEnv.JDCLOUD_SMS_SIGN_ID ?? '').trim(),
    jdcloudSmsTemplateId: (rawEnv.JDCLOUD_SMS_TEMPLATE_ID ?? '').trim(),
    ctyunSmsEndpoint: rawEnv.CTYUN_SMS_ENDPOINT ?? 'https://sms-global.ctapi.ctyun.cn/sms/api/v1',
    ctyunSmsAccessKey: rawEnv.CTYUN_SMS_ACCESS_KEY ?? '',
    ctyunSmsSecretKey: rawEnv.CTYUN_SMS_SECRET_KEY ?? '',
    ctyunSmsSignName: rawEnv.CTYUN_SMS_SIGN_NAME ?? '清远同城',
    ctyunSmsTemplateCode: rawEnv.CTYUN_SMS_TEMPLATE_CODE ?? '',

    // Moderation (L1 DFA enabled; AI moderation disabled by default)
    contentModerationEnabled: (rawEnv.CONTENT_MODERATION_ENABLED ?? 'true') === 'true',
    aiModerationEnabled: (rawEnv.AI_MODERATION_ENABLED ?? 'false') === 'true',
    aiProvider: rawEnv.AI_PROVIDER ?? 'disabled',
    aiApiKey: rawEnv.AI_API_KEY ?? '',
    aiModel: rawEnv.AI_MODEL ?? 'qwen-plus',

    // Payment (WeChat Merchant QR + admin verification default)
    paymentMode,

    // Infrastructure
    redisUrl: rawEnv.REDIS_URL ?? 'redis://127.0.0.1:6379',
    redisPassword: rawEnv.REDIS_PASSWORD ?? '',
    privateStorageDir: path.resolve(rawEnv.PRIVATE_STORAGE_DIR ?? path.resolve(process.cwd(), 'storage/private')),
  };
}

export const env = buildEnv(process.env);
