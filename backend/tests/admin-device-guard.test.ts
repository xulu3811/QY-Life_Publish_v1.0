process.env.NODE_ENV = 'test';

import test from 'node:test';
import assert from 'node:assert/strict';
import { buildEnv } from '../src/config/env.js';
import {
  verifyAdminDeviceRequest,
  type AdminDeviceGuardConfig,
} from '../src/middleware/adminDeviceGuard.js';

const TEST_SECRET = 'f'.repeat(64);
const FP_PC = '48ed315c4c30b072a638492f90ace9c257ef9727';
const FP_S24 = 'cc6d7ca68095b81ddbbe8f99b1a276f015de6506';
const FP_X8 = 'a61bbb4a7d9fc65284980d4eb64125227b23cca7';

const GUARD_CFG: AdminDeviceGuardConfig = {
  enabled: true,
  gatewaySecret: TEST_SECRET,
  allowedCertFps: {
    [FP_PC]: 'pc-seth',
    [FP_S24]: 'phone-s24plus',
    [FP_X8]: 'phone-findx8',
  },
};

test('Admin device lock blocks missing cert, forged headers, and unknown fingerprints', () => {
  // No cert / no headers
  assert.equal(verifyAdminDeviceRequest({}, GUARD_CFG).allowed, false);

  // Forged mTLS headers without matching internal gateway secret
  assert.equal(
    verifyAdminDeviceRequest(
      {
        'x-admin-gateway-secret': 'wrong-secret',
        'x-admin-client-verify': 'SUCCESS',
        'x-admin-client-fp': FP_PC,
      },
      GUARD_CFG,
    ).allowed,
    false,
  );

  // Valid gateway secret but client cert verify != SUCCESS
  assert.equal(
    verifyAdminDeviceRequest(
      {
        'x-admin-gateway-secret': TEST_SECRET,
        'x-admin-client-verify': 'NONE',
        'x-admin-client-fp': FP_PC,
      },
      GUARD_CFG,
    ).allowed,
    false,
  );

  // Valid gateway secret + SUCCESS but unknown 4th device fingerprint
  assert.equal(
    verifyAdminDeviceRequest(
      {
        'x-admin-gateway-secret': TEST_SECRET,
        'x-admin-client-verify': 'SUCCESS',
        'x-admin-client-fp': '0'.repeat(40),
      },
      GUARD_CFG,
    ).allowed,
    false,
  );
});

test('Admin device lock allows the 3 authorized hardware devices and enforces hardware cross-check', () => {
  // 1. PC Seth via desktop browser
  const pcOk = verifyAdminDeviceRequest(
    {
      'x-admin-gateway-secret': TEST_SECRET,
      'x-admin-client-verify': 'SUCCESS',
      'x-admin-client-fp': FP_PC,
      'user-agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0',
    },
    GUARD_CFG,
  );
  assert.equal(pcOk.allowed, true);
  assert.equal(pcOk.deviceId, 'pc-seth');

  // PC Seth cert MUST NOT be accepted on Android app
  const pcOnAndroid = verifyAdminDeviceRequest(
    {
      'x-admin-gateway-secret': TEST_SECRET,
      'x-admin-client-verify': 'SUCCESS',
      'x-admin-client-fp': FP_PC,
      'user-agent': 'QYAdminAndroid/1.2',
      'x-admin-device-manufacturer': 'samsung',
      'x-admin-device-model': 'SM-S926U1',
    },
    GUARD_CFG,
  );
  assert.equal(pcOnAndroid.allowed, false);

  // 2. Samsung S24+ (SM-S926U1)
  const s24Ok = verifyAdminDeviceRequest(
    {
      'x-admin-gateway-secret': TEST_SECRET,
      'x-admin-client-verify': 'SUCCESS',
      'x-admin-client-fp': FP_S24,
      'user-agent': 'QYAdminAndroid/1.2',
      'x-admin-device-manufacturer': 'samsung',
      'x-admin-device-brand': 'samsung',
      'x-admin-device-model': 'SM-S926U1',
    },
    GUARD_CFG,
  );
  assert.equal(s24Ok.allowed, true);
  assert.equal(s24Ok.deviceId, 'phone-s24plus');

  // S24+ cert copied onto Xiaomi phone MUST be rejected
  const s24WrongHw = verifyAdminDeviceRequest(
    {
      'x-admin-gateway-secret': TEST_SECRET,
      'x-admin-client-verify': 'SUCCESS',
      'x-admin-client-fp': FP_S24,
      'user-agent': 'QYAdminAndroid/1.2',
      'x-admin-device-manufacturer': 'Xiaomi',
      'x-admin-device-brand': 'Xiaomi',
      'x-admin-device-model': '23127PN0CC',
    },
    GUARD_CFG,
  );
  assert.equal(s24WrongHw.allowed, false);

  // 3. OPPO Find X8
  const x8Ok = verifyAdminDeviceRequest(
    {
      'x-admin-gateway-secret': TEST_SECRET,
      'x-admin-client-verify': 'SUCCESS',
      'x-admin-client-fp': FP_X8,
      'user-agent': 'QYAdminAndroid/1.2',
      'x-admin-device-manufacturer': 'OPPO',
      'x-admin-device-brand': 'OPPO',
      'x-admin-device-model': 'PKB110',
    },
    GUARD_CFG,
  );
  assert.equal(x8Ok.allowed, true);
  assert.equal(x8Ok.deviceId, 'phone-findx8');

  // Find X8 cert copied onto Samsung phone MUST be rejected
  const x8WrongHw = verifyAdminDeviceRequest(
    {
      'x-admin-gateway-secret': TEST_SECRET,
      'x-admin-client-verify': 'SUCCESS',
      'x-admin-client-fp': FP_X8,
      'user-agent': 'QYAdminAndroid/1.2',
      'x-admin-device-manufacturer': 'samsung',
      'x-admin-device-brand': 'samsung',
      'x-admin-device-model': 'SM-S926U1',
    },
    GUARD_CFG,
  );
  assert.equal(x8WrongHw.allowed, false);
});

test('buildEnv validates ADMIN_GATEWAY_SECRET and ADMIN_ALLOWED_CERT_FPS when lock is enabled', () => {
  assert.throws(
    () =>
      buildEnv({
        NODE_ENV: 'test',
        ADMIN_DEVICE_LOCK_ENABLED: 'true',
        ADMIN_GATEWAY_SECRET: 'short',
      }),
    /ADMIN_GATEWAY_SECRET/,
  );

  assert.throws(
    () =>
      buildEnv({
        NODE_ENV: 'test',
        ADMIN_DEVICE_LOCK_ENABLED: 'true',
        ADMIN_GATEWAY_SECRET: TEST_SECRET,
        ADMIN_ALLOWED_CERT_FPS: '',
      }),
    /ADMIN_ALLOWED_CERT_FPS/,
  );

  const parsed = buildEnv({
    NODE_ENV: 'test',
    ADMIN_DEVICE_LOCK_ENABLED: 'true',
    ADMIN_GATEWAY_SECRET: TEST_SECRET,
    ADMIN_ALLOWED_CERT_FPS: `pc-seth:${FP_PC},phone-s24plus:${FP_S24},phone-findx8:${FP_X8}`,
  });
  assert.equal(parsed.adminDeviceLockEnabled, true);
  assert.equal(parsed.adminAllowedCertFps[FP_PC], 'pc-seth');
  assert.equal(parsed.adminAllowedCertFps[FP_S24], 'phone-s24plus');
  assert.equal(parsed.adminAllowedCertFps[FP_X8], 'phone-findx8');
});
