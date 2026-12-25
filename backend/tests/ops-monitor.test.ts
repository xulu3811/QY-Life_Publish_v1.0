import test from 'node:test';
import assert from 'node:assert/strict';
import {
  auditListeningPorts,
  DEFAULT_OPS_ALERT_RULES,
  evaluateOpsAlerts,
  getHttpApiMetricsSnapshot,
  recordHttpMetricSample,
  redactLogLine,
  resetOpsMetricsForTests,
  type ServerSecuritySnapshot,
  type ServiceStatusSnapshot,
} from '../src/services/opsMonitor.js';

test('Ops log redactor strips Bearer tokens, JWTs, and password parameters', () => {
  const sample =
    'Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJ1MSJ9.abcdef1234567890 password=SuperSecret123';
  const cleaned = redactLogLine(sample);
  assert.ok(!cleaned.includes('SuperSecret123'));
  assert.ok(!cleaned.includes('eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9'));
  assert.ok(cleaned.includes('[REDACTED]'));
});

test('Listening port auditor flags publicly exposed internal ports as HIGH risk', () => {
  const ssOut = [
    'State  Recv-Q Send-Q Local Address:Port Peer Address:Port',
    'LISTEN 0 511 0.0.0.0:443 0.0.0.0:*',
    'LISTEN 0 120 127.0.0.1:5432 0.0.0.0:*',
    'LISTEN 0 511 0.0.0.0:6379 0.0.0.0:*',
  ].join('\n');
  const audited = auditListeningPorts(ssOut);
  const pg = audited.find((p) => p.port === 5432);
  const redis = audited.find((p) => p.port === 6379);
  const https = audited.find((p) => p.port === 443);

  assert.equal(pg?.risk, 'SAFE');
  assert.equal(pg?.exposure, 'LOCAL');
  assert.equal(redis?.risk, 'HIGH');
  assert.equal(redis?.exposure, 'PUBLIC');
  assert.equal(https?.risk, 'SAFE');
});

test('HTTP rolling metrics ring buffer computes 5xx error rate and P95 latency accurately', () => {
  resetOpsMetricsForTests();
  const now = Date.now();
  for (let i = 0; i < 18; i++) {
    recordHttpMetricSample({ method: 'GET', path: '/api/posts', status: 200, latencyMs: 30 + i * 2, ip: '127.0.0.1', nowMs: now });
  }
  recordHttpMetricSample({ method: 'POST', path: '/api/posts', status: 500, latencyMs: 1200, ip: '127.0.0.1', nowMs: now });
  recordHttpMetricSample({ method: 'GET', path: '/api/health', status: 502, latencyMs: 500, ip: '127.0.0.1', nowMs: now });

  const snap = getHttpApiMetricsSnapshot(now);
  assert.equal(snap.window15mRequests, 20);
  assert.equal(snap.window15m2xx, 18);
  assert.equal(snap.window15m5xx, 2);
  assert.equal(snap.error5xxRatePct, 10);
  assert.equal(snap.recentSlowCount, 1);
  assert.ok(snap.p95LatencyMs >= 500);
});

test('Alert engine triggers SERVER and SERVICE fault alerts accurately based on thresholds', () => {
  const serverSnap: ServerSecuritySnapshot = {
    collectedAt: new Date().toISOString(),
    hostname: 'qy-prod',
    platform: 'Linux x64',
    kernel: '6.8',
    uptimeSeconds: 86400,
    cpu: { cores: 2, model: 'Xeon', usagePct: 90, load1m: 5.5, load5m: 4.0, load15m: 3.0, loadPerCore: 2.75 },
    memory: { totalMb: 2048, usedMb: 1920, availableMb: 128, usagePct: 93.8, swapTotalMb: 0, swapUsedMb: 0 },
    disk: { mount: '/', totalGb: 50, usedGb: 46, freeGb: 4, usagePct: 92 },
    network: { rxMb: 100, txMb: 200, establishedTcp: 12 },
    daemons: [
      { name: 'fail2ban', label: 'Fail2Ban', status: 'inactive', active: false, required: true },
      { name: 'nginx', label: 'Nginx', status: 'active', active: true, required: true },
    ],
    listeningPorts: [{ address: '0.0.0.0', port: 5432, exposure: 'PUBLIC', serviceHint: 'PostgreSQL', risk: 'HIGH', note: '' }],
    intrusion: {
      authLogReadable: true,
      fail2banLogReadable: true,
      sshFailed24h: 250,
      sshFailed1h: 120,
      fail2banBans24h: 15,
      recentBannedIps: [],
      topAttackIps: [],
      recentLogins: [],
    },
  };

  const serviceSnap: ServiceStatusSnapshot = {
    collectedAt: new Date().toISOString(),
    api: {
      status: 'UP',
      pid: 1234,
      nodeVersion: 'v22.0.0',
      uptimeSeconds: 3600,
      rssMb: 520,
      heapUsedMb: 450,
      heapTotalMb: 460,
      heapLimitMb: 512,
      heapUsagePct: 87.9,
      eventLoopLagMs: 180,
      pm2: {
        available: true,
        name: 'qylife-api',
        status: 'online',
        restarts: 8,
        unstableRestarts: 6,
        exitCode: 1,
        execPath: '/srv/qylife/backend/dist/index.js',
        pmUptimeMs: Date.now(),
      },
    },
    postgres: { available: false, latencyMs: null, databaseSizeMb: null, activeConnections: null, counts: { users: 0, posts: 0, orders: 0, messages: 0 }, error: 'ECONNREFUSED' },
    redis: { available: false, latencyMs: null, usedMemoryHuman: '-', connectedClients: 0, dbSize: 0, keyspaceHits: 0, keyspaceMisses: 0, version: '-' },
    nginx: {
      active: true,
      status: 'active',
      tls: { available: true, subject: 'CN=43.163.203.127', issuer: 'CA', san: 'IP:43.163.203.127', validFrom: '', validTo: '', daysRemaining: 5 },
    },
    realtime: { onlineUsers: 1, onlineAdmins: 1, totalSockets: 2 },
    http: { totalRequests: 100, window15mRequests: 40, window15m2xx: 36, window15m4xx: 0, window15m5xx: 4, error5xxRatePct: 10, avgLatencyMs: 50, p95LatencyMs: 200, recentSlowCount: 0 },
    runtimeConfig: { paymentMode: 'wechat_qr_manual', aiModerationEnabled: false, nodeEnv: 'production' },
  };

  const alerts = evaluateOpsAlerts(serverSnap, serviceSnap, DEFAULT_OPS_ALERT_RULES);
  const keys = new Set(alerts.map((a) => a.key));

  assert.ok(keys.has('server_cpu_crit'));
  assert.ok(keys.has('server_mem_crit'));
  assert.ok(keys.has('server_disk_crit'));
  assert.ok(keys.has('security_ssh_burst_crit'));
  assert.ok(keys.has('security_port_exposed'));
  assert.ok(keys.has('daemon_down_fail2ban'));
  assert.ok(keys.has('service_pg_down'));
  assert.ok(keys.has('service_tls_expiry'));
  assert.ok(keys.has('service_api_5xx'));
  assert.ok(keys.has('service_heap_high'));
  assert.ok(keys.has('service_eventloop_lag'));
  assert.ok(keys.has('service_pm2_restarts'));
});

test('Alert engine produces zero false positives for healthy low-heap process and planned PM2 deploys', () => {
  const healthyServer: ServerSecuritySnapshot = {
    collectedAt: new Date().toISOString(),
    hostname: 'qy-prod',
    platform: 'Linux x64',
    kernel: '6.8',
    uptimeSeconds: 86400,
    cpu: { cores: 2, model: 'Xeon', usagePct: 12, load1m: 0.3, load5m: 0.25, load15m: 0.2, loadPerCore: 0.15 },
    memory: { totalMb: 2048, usedMb: 750, availableMb: 1298, usagePct: 36.6, swapTotalMb: 0, swapUsedMb: 0 },
    disk: { mount: '/', totalGb: 50, usedGb: 10, freeGb: 40, usagePct: 20 },
    network: { rxMb: 10, txMb: 20, establishedTcp: 4 },
    daemons: [
      { name: 'fail2ban', label: 'Fail2Ban', status: 'active', active: true, required: true },
      { name: 'nginx', label: 'Nginx', status: 'active', active: true, required: true },
    ],
    listeningPorts: [{ address: '127.0.0.1', port: 5432, exposure: 'LOCAL', serviceHint: 'PostgreSQL', risk: 'SAFE', note: '' }],
    intrusion: {
      authLogReadable: true,
      fail2banLogReadable: true,
      sshFailed24h: 10,
      sshFailed1h: 2,
      fail2banBans24h: 3,
      recentBannedIps: [],
      topAttackIps: [],
      recentLogins: [],
    },
  };

  const healthyService: ServiceStatusSnapshot = {
    collectedAt: new Date().toISOString(),
    api: {
      status: 'UP',
      pid: 352891,
      nodeVersion: 'v22.22.1',
      uptimeSeconds: 1800,
      rssMb: 136,
      heapUsedMb: 22,
      heapTotalMb: 24,
      heapLimitMb: 512,
      heapUsagePct: 4.3,
      eventLoopLagMs: 12,
      pm2: {
        available: true,
        name: 'qylife-api',
        status: 'online',
        restarts: 12,
        unstableRestarts: 0,
        exitCode: 0,
        execPath: '/srv/qylife/backend/dist/index.js',
        pmUptimeMs: Date.now(),
      },
    },
    postgres: { available: true, latencyMs: 15, databaseSizeMb: 10.3, activeConnections: 3, counts: { users: 1, posts: 3, orders: 0, messages: 0 } },
    redis: { available: true, latencyMs: 2, usedMemoryHuman: '946K', connectedClients: 1, dbSize: 3, keyspaceHits: 100, keyspaceMisses: 2, version: '8.0.5' },
    nginx: {
      active: true,
      status: 'active',
      tls: { available: true, subject: 'CN=43.163.203.127', issuer: 'CA', san: 'IP:43.163.203.127', validFrom: '', validTo: '', daysRemaining: 824 },
    },
    realtime: { onlineUsers: 1, onlineAdmins: 1, totalSockets: 2 },
    http: { totalRequests: 50, window15mRequests: 30, window15m2xx: 30, window15m4xx: 0, window15m5xx: 0, error5xxRatePct: 0, avgLatencyMs: 6, p95LatencyMs: 40, recentSlowCount: 0 },
    runtimeConfig: { paymentMode: 'wechat_qr_manual', aiModerationEnabled: false, nodeEnv: 'production' },
  };

  const alerts = evaluateOpsAlerts(healthyServer, healthyService, DEFAULT_OPS_ALERT_RULES);
  assert.equal(alerts.length, 0);
});
