import test from 'node:test';
import assert from 'node:assert/strict';
import {
  consumeAdminWsTicket,
  createAdminWsTicket,
  resetLocalCacheForTests,
} from '../src/lib/redis.js';
import {
  emitAdminEvent,
  getAdminEventsSince,
  resetAdminEventsForTests,
} from '../src/services/adminEvents.js';

test('One-time Admin WS ticket is single-use and rejects replay', async () => {
  resetLocalCacheForTests();
  const ticket = await createAdminWsTicket('admin-super-1', 30);
  assert.match(ticket, /^[a-f0-9]{48}$/);

  const first = await consumeAdminWsTicket(ticket);
  assert.equal(first, 'admin-super-1');

  const replay = await consumeAdminWsTicket(ticket);
  assert.equal(replay, null);

  const invalid = await consumeAdminWsTicket('not-valid');
  assert.equal(invalid, null);
});

test('Admin real-time event inbox assigns monotonic seq and replays missed events cleanly', async () => {
  resetAdminEventsForTests();

  const e1 = emitAdminEvent({
    type: 'NEW_PAYMENT_PROOF',
    channel: 'PAYMENT_URGENT',
    severity: 'WARNING',
    title: '微信收款待核销 ¥29.90',
    body: '核销码 QY1234',
    route: 'approvals/payments',
    targetId: 'order-1',
  });
  const e2 = emitAdminEvent({
    type: 'NEW_PENDING_KYC',
    channel: 'AUDIT_PENDING',
    severity: 'INFO',
    title: '新的个人实名认证待审核',
    body: '用户提交身份证件',
    route: 'approvals/kyc',
    targetId: 'user-1',
  });
  const e3 = emitAdminEvent({
    type: 'OPS_ALERT',
    channel: 'OPS_CRITICAL',
    severity: 'CRITICAL',
    title: '服务器内存告警',
    body: '95%',
    route: 'ops/server',
    targetId: 'alert-1',
  });

  assert.equal(e1.seq, 1);
  assert.equal(e2.seq, 2);
  assert.equal(e3.seq, 3);

  const since0 = await getAdminEventsSince(0, 50);
  assert.equal(since0.latestSeq, 3);
  assert.equal(since0.events.length, 3);

  const since1 = await getAdminEventsSince(1, 50);
  assert.equal(since1.latestSeq, 3);
  assert.deepEqual(
    since1.events.map((e) => e.type),
    ['NEW_PENDING_KYC', 'OPS_ALERT'],
  );

  const since3 = await getAdminEventsSince(3, 50);
  assert.equal(since3.events.length, 0);
});
