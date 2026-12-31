process.env.NODE_ENV = 'test';

import test from 'node:test';
import assert from 'node:assert/strict';
import type { Request, Response } from 'express';
import { buildEnv } from '../src/config/env.js';
import {
  signAppAccessToken,
  signAppRefreshToken,
  verifyAppToken,
  signAdminToken,
  verifyAdminToken,
  signPrivateFileToken,
  verifyPrivateFileToken,
} from '../src/lib/jwt.js';
import { generateTotpSecret, buildOtpAuthUri, generateTotpCode, verifyTotpCode } from '../src/lib/totp.js';
import {
  encryptChatMessage,
  decryptChatMessage,
  decryptChatMessageStrict,
  encryptSensitiveField,
  decryptSensitiveField,
  hmacIdentity,
  maskIdCard,
  generateEvidenceHash,
  verifyEvidenceChain,
} from '../src/lib/crypto.js';
import { createWsTicket, consumeWsTicket, resetLocalCacheForTests } from '../src/lib/redis.js';
import { createRateLimiter } from '../src/middleware/rateLimit.js';
import { requireAdminRole } from '../src/middleware/auth.js';
import { ApiError } from '../src/lib/http.js';
import { CtyunSmsProvider, JdCloudSmsProvider, generateSecureOtp, signJdCloudRequest } from '../src/services/sms.js';

test('Production env fail-fast rejects missing, short, placeholder, or reused secrets', () => {
  assert.throws(() => buildEnv({ NODE_ENV: 'production' }), /APP_JWT_SECRET/);

  assert.throws(
    () =>
      buildEnv({
        NODE_ENV: 'production',
        APP_JWT_SECRET: 'dev-secret-change-me-12345678901234567890',
        ADMIN_JWT_SECRET: 'a'.repeat(40),
        CHAT_SECRET_KEY: 'b'.repeat(40),
        KYC_PEPPER: 'c'.repeat(40),
      }),
    /forbidden placeholder/,
  );

  // Reject identical APP_JWT_SECRET and ADMIN_JWT_SECRET
  assert.throws(
    () =>
      buildEnv({
        NODE_ENV: 'production',
        APP_JWT_SECRET: 'x'.repeat(48),
        ADMIN_JWT_SECRET: 'x'.repeat(48),
        CHAT_SECRET_KEY: 'y'.repeat(48),
        KYC_PEPPER: 'z'.repeat(48),
      }),
    /must be distinct/,
  );

  // Valid production secrets succeed with expected defaults
  const valid = buildEnv({
    NODE_ENV: 'production',
    APP_JWT_SECRET: 'a1'.repeat(24),
    ADMIN_JWT_SECRET: 'b2'.repeat(24),
    CHAT_SECRET_KEY: 'c3'.repeat(24),
    KYC_PEPPER: 'd4'.repeat(24),
  });
  assert.equal(valid.isProd, true);
  assert.equal(valid.aiModerationEnabled, false);
  assert.equal(valid.paymentMode, 'wechat_qr_manual');
  assert.equal(valid.smsProvider, 'jdcloud');
  assert.equal(valid.publicBaseUrl, 'https://117.72.178.31');
});

test('Dual-track JWT strictly isolates app access, app refresh, admin, and private file tokens', () => {
  const appAccess = signAppAccessToken({ sub: 'u_1', phone: '13800138000', tokenVersion: 2 });
  const appRefresh = signAppRefreshToken({ sub: 'u_1', tokenVersion: 2 });
  const adminTok = signAdminToken({
    sub: 'adm_1',
    username: 'root',
    role: 'superadmin',
    tokenVersion: 1,
    mfaVerified: true,
  });

  const decodedApp = verifyAppToken(appAccess, 'app_access');
  assert.equal(decodedApp.sub, 'u_1');
  assert.equal(decodedApp.tokenVersion, 2);

  // Cross-scope & cross-secret rejection
  assert.throws(() => verifyAppToken(appAccess, 'app_refresh'));
  assert.throws(() => verifyAppToken(appRefresh, 'app_access'));
  assert.throws(() => verifyAdminToken(appAccess));
  assert.throws(() => verifyAppToken(adminTok, 'app_access'));

  const decodedAdmin = verifyAdminToken(adminTok);
  assert.equal(decodedAdmin.sub, 'adm_1');
  assert.equal(decodedAdmin.mfaVerified, true);

  const fileTok = signPrivateFileToken('kyc/u_1/front.webp', 'adm_1', 300);
  const decodedFile = verifyPrivateFileToken(fileTok);
  assert.equal(decodedFile.fileKey, 'kyc/u_1/front.webp');
  assert.equal(decodedFile.adminId, 'adm_1');
  assert.throws(() => verifyAdminToken(fileTok));
});

test('RFC 6238 TOTP generates and verifies codes with ±1 window and rejects invalid codes', () => {
  const secret = generateTotpSecret();
  assert.match(secret, /^[A-Z2-7]{32}$/);
  const uri = buildOtpAuthUri('admin_root', secret);
  assert.ok(uri.startsWith('otpauth://totp/'));
  assert.ok(uri.includes(`secret=${secret}`));

  const now = 1_765_000_000_000;
  const codeNow = generateTotpCode(secret, now);
  const codePrev = generateTotpCode(secret, now - 30_000);
  const codeTooOld = generateTotpCode(secret, now - 90_000);

  assert.equal(verifyTotpCode(secret, codeNow, 1, now), true);
  assert.equal(verifyTotpCode(secret, codePrev, 1, now), true);
  if (codeTooOld !== codeNow && codeTooOld !== codePrev) {
    assert.equal(verifyTotpCode(secret, codeTooOld, 1, now), false);
  }
  assert.equal(verifyTotpCode(secret, 'abcdef', 1, now), false);
  assert.equal(verifyTotpCode(secret, '12345', 1, now), false);
});

test('AES-256-GCM encryption, PII encryption, HMAC identity, and SHA-256 evidence chain verification', () => {
  const c1 = encryptChatMessage('清远租房|3室2厅');
  const c2 = encryptChatMessage('清远租房|3室2厅');
  assert.notEqual(c1, c2, 'Random 96-bit IV must produce unique ciphertexts');
  assert.equal(decryptChatMessageStrict(c1), '清远租房|3室2厅');

  // Tamper ciphertext byte
  const tampered = c1.slice(0, -2) + (c1.endsWith('ff') ? '00' : 'ff');
  assert.throws(() => decryptChatMessageStrict(tampered));
  assert.equal(decryptChatMessage(tampered), '[加密对话已受损或被非法篡改]');

  // PII field encryption
  const encName = encryptSensitiveField('张三');
  assert.notEqual(encName, '张三');
  assert.equal(decryptSensitiveField(encName), '张三');

  // Irreversible HMAC identity + mask
  const idCard = '44180219900101123x';
  const h1 = hmacIdentity(idCard);
  const h2 = hmacIdentity('44180219900101123X');
  assert.equal(h1, h2);
  assert.equal(h1.length, 64);
  assert.equal(maskIdCard(idCard), '4418**********123X');

  // Evidence chain valid + tamper detection
  const t1 = new Date('2026-12-14T10:00:00.000Z');
  const t2 = new Date('2026-12-14T10:01:00.000Z');
  const msg1Plain = '你好|请问这套房还在吗？';
  const msg2Plain = '在的，今天可以看房';
  const hash1 = generateEvidenceHash({
    sessionId: 'sess_1',
    seq: 1,
    senderId: 'u_1',
    timestamp: t1,
    plaintext: msg1Plain,
    prevHash: null,
  });
  const hash2 = generateEvidenceHash({
    sessionId: 'sess_1',
    seq: 2,
    senderId: 'u_2',
    timestamp: t2,
    plaintext: msg2Plain,
    prevHash: hash1,
  });

  const chain = [
    { sessionId: 'sess_1', seq: 1, senderId: 'u_1', createdAt: t1, content: encryptChatMessage(msg1Plain), isEncrypted: true, evidenceHash: hash1 },
    { sessionId: 'sess_1', seq: 2, senderId: 'u_2', createdAt: t2, content: encryptChatMessage(msg2Plain), isEncrypted: true, evidenceHash: hash2 },
  ];
  assert.deepEqual(verifyEvidenceChain(chain), { valid: true, checkedCount: 2 });

  // Tamper content in message 1 -> chain breaks at seq 1
  const tamperedChain = [
    { ...chain[0], content: encryptChatMessage('篡改后的内容') },
    chain[1],
  ];
  const badRes = verifyEvidenceChain(tamperedChain);
  assert.equal(badRes.valid, false);
  assert.equal(badRes.brokenAtSeq, 1);

  // Delete message 1 -> sequence gap detected
  const gapRes = verifyEvidenceChain([chain[1]]);
  assert.equal(gapRes.valid, false);
  assert.equal(gapRes.brokenAtSeq, 2);
});

test('One-time WS ticket is single-use and rejects replay', async () => {
  resetLocalCacheForTests();
  const ticket = await createWsTicket('u_42', 30);
  assert.equal(await consumeWsTicket(ticket), 'u_42');
  assert.equal(await consumeWsTicket(ticket), null);
  assert.equal(await consumeWsTicket('invalid_short_ticket'), null);
});

test('Sliding-window rate limiter blocks requests exceeding max threshold', async () => {
  resetLocalCacheForTests();
  const limiter = createRateLimiter({ keyPrefix: 'unit_test', windowSec: 60, max: 2 });

  const invoke = () =>
    new Promise<unknown>((resolve) => {
      const headers: Record<string, string> = {};
      const req = { ip: '10.0.0.1', headers: {}, socket: { remoteAddress: '10.0.0.1' } } as unknown as Request;
      const res = {
        setHeader: (k: string, v: string) => {
          headers[k] = v;
        },
      } as unknown as Response;
      limiter(req, res, (err?: unknown) => resolve({ err, headers }));
    });

  const r1 = (await invoke()) as { err?: unknown; headers: Record<string, string> };
  const r2 = (await invoke()) as { err?: unknown; headers: Record<string, string> };
  const r3 = (await invoke()) as { err?: unknown; headers: Record<string, string> };

  assert.equal(r1.err, undefined);
  assert.equal(r2.err, undefined);
  assert.ok(r3.err instanceof ApiError);
  assert.equal((r3.err as ApiError).status, 429);
  assert.ok(Number(r3.headers['Retry-After']) >= 1);
});

test('RBAC middleware enforces 4-tier admin roles', () => {
  const financeOnly = requireAdminRole('finance');

  const runRole = (role: string) => {
    let captured: unknown;
    const req = { isAdmin: true, adminRole: role } as unknown as Request;
    financeOnly(req, {} as Response, (err?: unknown) => {
      captured = err;
    });
    return captured;
  };

  assert.equal(runRole('superadmin'), undefined);
  assert.equal(runRole('finance'), undefined);
  const auditorErr = runRole('auditor');
  assert.ok(auditorErr instanceof ApiError);
  assert.equal((auditorErr as ApiError).status, 403);
});

test('JD Cloud & CTYun SMS generator, JDCLOUD2-HMAC-SHA256 signer & config guard', async () => {
  const otp = generateSecureOtp();
  assert.match(otp, /^\d{6}$/);

  const jd = new JdCloudSmsProvider();
  await assert.rejects(() => jd.sendOtp('13800138000', otp, 'auth'), /京东云短信服务尚未配置密钥或模板/);

  const signed = signJdCloudRequest({
    method: 'POST',
    host: 'sms.jdcloud-api.com',
    canonicalUri: '/v1/regions/cn-north-1/batchSend',
    contentType: 'application/json',
    body: JSON.stringify({ templateId: 'mb_test', signId: 'qm_test', phoneList: ['13800138000'], params: ['123456'] }),
    region: 'cn-north-1',
    service: 'sms',
    accessKey: 'JDC_TEST_ACCESS_KEY',
    secretKey: 'JDC_TEST_SECRET_KEY',
    date: new Date('2026-12-31T04:00:00Z'),
    nonce: '00000000-0000-4000-8000-000000000001',
  });
  assert.equal(signed['x-jdcloud-algorithm'], 'JDCLOUD2-HMAC-SHA256');
  assert.equal(signed['x-jdcloud-date'], '20261231T040000Z');
  assert.equal(signed['x-jdcloud-nonce'], '00000000-0000-4000-8000-000000000001');
  assert.match(
    signed.Authorization,
    /^JDCLOUD2-HMAC-SHA256 Credential=JDC_TEST_ACCESS_KEY\/20261231\/cn-north-1\/sms\/jdcloud2_request, SignedHeaders=content-type;host;x-jdcloud-date;x-jdcloud-nonce, Signature=[0-9a-f]{64}$/,
  );

  // Same inputs yield identical deterministic signature
  const signedAgain = signJdCloudRequest({
    method: 'POST',
    host: 'sms.jdcloud-api.com',
    canonicalUri: '/v1/regions/cn-north-1/batchSend',
    contentType: 'application/json',
    body: JSON.stringify({ templateId: 'mb_test', signId: 'qm_test', phoneList: ['13800138000'], params: ['123456'] }),
    region: 'cn-north-1',
    service: 'sms',
    accessKey: 'JDC_TEST_ACCESS_KEY',
    secretKey: 'JDC_TEST_SECRET_KEY',
    date: new Date('2026-12-31T04:00:00Z'),
    nonce: '00000000-0000-4000-8000-000000000001',
  });
  assert.equal(signed.Authorization, signedAgain.Authorization);

  const ctyun = new CtyunSmsProvider();
  await assert.rejects(() => ctyun.sendOtp('13800138000', otp, 'login'), /中国电信短信服务未配置完整/);
});
