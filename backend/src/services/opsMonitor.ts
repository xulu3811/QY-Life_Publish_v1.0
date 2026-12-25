import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import v8 from 'node:v8';
import { execFile } from 'node:child_process';
import { monitorEventLoopDelay } from 'node:perf_hooks';
import { promisify } from 'node:util';
import type { NextFunction, Request, Response } from 'express';
import { prisma } from '../lib/prisma.js';
import { getRedisHealthMetrics, type RedisHealthMetrics } from '../lib/redis.js';
import { getOnlineStats } from '../realtime/hub.js';
import { emitAdminEvent } from './adminEvents.js';
import { env } from '../config/env.js';

const execFileAsync = promisify(execFile);

// ==================== Alert Rules & Types ====================

export interface OpsAlertRules {
  cpuLoadPerCoreWarn: number;
  cpuLoadPerCoreCrit: number;
  memUsageWarnPct: number;
  memUsageCritPct: number;
  diskUsageWarnPct: number;
  diskUsageCritPct: number;
  sshFail1hWarn: number;
  sshFail1hCrit: number;
  tlsCertDaysWarn: number;
  dbLatencyWarnMs: number;
  api5xxRateWarnPct: number;
  heapUsageWarnPct: number;
  eventLoopLagWarnMs: number;
  pm2RestartsWarn: number;
  alertOnRedisDown: boolean;
}

export const DEFAULT_OPS_ALERT_RULES: OpsAlertRules = {
  cpuLoadPerCoreWarn: 1.5,
  cpuLoadPerCoreCrit: 2.5,
  memUsageWarnPct: 80,
  memUsageCritPct: 92,
  diskUsageWarnPct: 80,
  diskUsageCritPct: 90,
  sshFail1hWarn: 30,
  sshFail1hCrit: 100,
  tlsCertDaysWarn: 30,
  dbLatencyWarnMs: 200,
  api5xxRateWarnPct: 5,
  heapUsageWarnPct: 85,
  eventLoopLagWarnMs: 150,
  pm2RestartsWarn: 5,
  alertOnRedisDown: true,
};

export type AlertSeverity = 'CRITICAL' | 'WARNING';
export type AlertCategory = 'SERVER' | 'SERVICE';

export interface OpsAlertItem {
  id: string;
  key: string;
  category: AlertCategory;
  severity: AlertSeverity;
  title: string;
  detail: string;
  metricValue: string;
  threshold: string;
  triggeredAt: string;
  acknowledged?: boolean;
  acknowledgedBy?: string | null;
  acknowledgedAt?: string | null;
}

export interface ListeningPortAudit {
  address: string;
  port: number;
  exposure: 'LOCAL' | 'PUBLIC';
  serviceHint: string;
  risk: 'SAFE' | 'HIGH';
  note: string;
}

export interface AttackIpStat {
  ip: string;
  count: number;
}

export interface SshLoginRecord {
  time: string;
  user: string;
  ip: string;
  method: string;
}

export interface DaemonStatusItem {
  name: string;
  label: string;
  status: string;
  active: boolean;
  required: boolean;
}

export interface ServerSecuritySnapshot {
  collectedAt: string;
  hostname: string;
  platform: string;
  kernel: string;
  uptimeSeconds: number;
  cpu: {
    cores: number;
    model: string;
    usagePct: number;
    load1m: number;
    load5m: number;
    load15m: number;
    loadPerCore: number;
  };
  memory: {
    totalMb: number;
    usedMb: number;
    availableMb: number;
    usagePct: number;
    swapTotalMb: number;
    swapUsedMb: number;
  };
  disk: {
    mount: string;
    totalGb: number;
    usedGb: number;
    freeGb: number;
    usagePct: number;
  };
  network: {
    rxMb: number;
    txMb: number;
    establishedTcp: number;
  };
  daemons: DaemonStatusItem[];
  listeningPorts: ListeningPortAudit[];
  intrusion: {
    authLogReadable: boolean;
    fail2banLogReadable: boolean;
    sshFailed24h: number;
    sshFailed1h: number;
    fail2banBans24h: number;
    recentBannedIps: Array<{ ip: string; jail: string; time: string }>;
    topAttackIps: AttackIpStat[];
    recentLogins: SshLoginRecord[];
  };
}

export interface HttpApiMetricsSnapshot {
  totalRequests: number;
  window15mRequests: number;
  window15m2xx: number;
  window15m4xx: number;
  window15m5xx: number;
  error5xxRatePct: number;
  avgLatencyMs: number;
  p95LatencyMs: number;
  recentSlowCount: number;
}

export interface StructuredApiErrorEntry {
  id: string;
  time: string;
  level: 'ERROR' | 'WARN';
  method: string;
  path: string;
  status: number;
  latencyMs: number;
  ip: string;
  message: string;
}

export interface ServiceStatusSnapshot {
  collectedAt: string;
  api: {
    status: 'UP';
    pid: number;
    nodeVersion: string;
    uptimeSeconds: number;
    rssMb: number;
    heapUsedMb: number;
    heapTotalMb: number;
    heapLimitMb: number;
    heapUsagePct: number;
    eventLoopLagMs: number;
    pm2: {
      available: boolean;
      name: string;
      status: string;
      restarts: number;
      unstableRestarts: number;
      exitCode: number | null;
      execPath: string;
      pmUptimeMs: number | null;
    };
  };
  postgres: {
    available: boolean;
    latencyMs: number | null;
    databaseSizeMb: number | null;
    activeConnections: number | null;
    counts: {
      users: number;
      posts: number;
      orders: number;
      messages: number;
    };
    error?: string;
  };
  redis: RedisHealthMetrics;
  nginx: {
    active: boolean;
    status: string;
    tls: {
      available: boolean;
      subject: string;
      issuer: string;
      san: string;
      validFrom: string;
      validTo: string;
      daysRemaining: number | null;
    };
  };
  realtime: {
    onlineUsers: number;
    onlineAdmins: number;
    totalSockets: number;
  };
  http: HttpApiMetricsSnapshot;
  runtimeConfig: {
    paymentMode: string;
    aiModerationEnabled: boolean;
    nodeEnv: string;
  };
}

// ==================== Event-Loop Lag & HTTP Ring Buffer ====================

const elMonitor = monitorEventLoopDelay({ resolution: 20 });
elMonitor.enable();

interface RequestSample {
  ts: number;
  status: number;
  latencyMs: number;
}

const REQUEST_WINDOW_MS = 15 * 60 * 1000;
const MAX_SAMPLES = 2000;
const MAX_ERROR_LOGS = 200;

let totalRequestsCount = 0;
const requestSamples: RequestSample[] = [];
const structuredApiErrors: StructuredApiErrorEntry[] = [];

/** 日志敏感信息自动脱敏（严禁泄露 JWT、密码、密钥或令牌） */
export function redactLogLine(line: string): string {
  return line
    .replace(/Bearer\s+[A-Za-z0-9\-._~+/]+=*/gi, 'Bearer [REDACTED]')
    .replace(/eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}/g, '[JWT_REDACTED]')
    .replace(/(password|passwd|secret|token|authorization|apikey|api_key)\s*[:=]\s*["']?[^\s,"'&}]+/gi, '$1=[REDACTED]');
}

export function recordHttpMetricSample(input: {
  method: string;
  path: string;
  status: number;
  latencyMs: number;
  ip: string;
  message?: string;
  nowMs?: number;
}): void {
  const now = input.nowMs ?? Date.now();
  totalRequestsCount += 1;
  requestSamples.push({ ts: now, status: input.status, latencyMs: input.latencyMs });
  if (requestSamples.length > MAX_SAMPLES) {
    requestSamples.splice(0, requestSamples.length - MAX_SAMPLES);
  }

  if (input.status >= 400 || input.latencyMs >= 1000) {
    const cleanPath = redactLogLine(input.path).slice(0, 200);
    structuredApiErrors.unshift({
      id: `${now}-${crypto.randomBytes(3).toString('hex')}`,
      time: new Date(now).toISOString(),
      level: input.status >= 500 ? 'ERROR' : 'WARN',
      method: input.method,
      path: cleanPath,
      status: input.status,
      latencyMs: Math.round(input.latencyMs),
      ip: input.ip || '-',
      message: redactLogLine(
        input.message || (input.status >= 500 ? '服务端内部错误' : input.latencyMs >= 1000 ? '接口慢响应预警' : '客户端请求异常'),
      ).slice(0, 240),
    });
    if (structuredApiErrors.length > MAX_ERROR_LOGS) {
      structuredApiErrors.length = MAX_ERROR_LOGS;
    }
  }
}

export function getHttpApiMetricsSnapshot(nowMs = Date.now()): HttpApiMetricsSnapshot {
  const cutoff = nowMs - REQUEST_WINDOW_MS;
  while (requestSamples.length > 0 && requestSamples[0].ts < cutoff) {
    requestSamples.shift();
  }
  const n = requestSamples.length;
  let c2xx = 0;
  let c4xx = 0;
  let c5xx = 0;
  let slow = 0;
  let sumLatency = 0;
  const latencies: number[] = [];

  for (const s of requestSamples) {
    sumLatency += s.latencyMs;
    latencies.push(s.latencyMs);
    if (s.status >= 500) c5xx += 1;
    else if (s.status >= 400) c4xx += 1;
    else c2xx += 1;
    if (s.latencyMs >= 1000) slow += 1;
  }

  latencies.sort((a, b) => a - b);
  const p95 = n > 0 ? Math.round(latencies[Math.min(n - 1, Math.floor(n * 0.95))]) : 0;
  const avg = n > 0 ? Math.round(sumLatency / n) : 0;
  const err5xxRate = n > 0 ? Number(((c5xx / n) * 100).toFixed(2)) : 0;

  return {
    totalRequests: totalRequestsCount,
    window15mRequests: n,
    window15m2xx: c2xx,
    window15m4xx: c4xx,
    window15m5xx: c5xx,
    error5xxRatePct: err5xxRate,
    avgLatencyMs: avg,
    p95LatencyMs: p95,
    recentSlowCount: slow,
  };
}

export function resetOpsMetricsForTests(): void {
  totalRequestsCount = 0;
  requestSamples.length = 0;
  structuredApiErrors.length = 0;
}

/** 轻量无侵入 Express 请求遥测中间件 */
export function opsRequestMetricsMiddleware(req: Request, res: Response, next: NextFunction): void {
  const startNs = process.hrtime.bigint();
  res.on('finish', () => {
    const latencyMs = Number(process.hrtime.bigint() - startNs) / 1_000_000;
    const rawPath = req.originalUrl || req.url || '/';
    // 跳过静态资源与监控轮询自身的低价值噪声统计（但依然记录 5xx）
    const isOpsPolling = rawPath.startsWith('/api/admin/ops');
    if (isOpsPolling && res.statusCode < 400 && latencyMs < 1000) return;

    recordHttpMetricSample({
      method: req.method,
      path: rawPath,
      status: res.statusCode,
      latencyMs,
      ip: req.ip || req.socket.remoteAddress || '-',
    });
  });
  next();
}

// ==================== Native Safe System Probes ====================

async function safeExecFile(cmd: string, args: string[], timeoutMs = 3000): Promise<string | null> {
  if (process.platform === 'win32' || process.env.NODE_ENV === 'test') {
    return null;
  }
  try {
    const { stdout } = await execFileAsync(cmd, args, {
      timeout: timeoutMs,
      maxBuffer: 1024 * 1024,
      windowsHide: true,
    });
    return stdout.trim();
  } catch (err: unknown) {
    // systemctl is-active exits non-zero with stdout 'inactive'/'failed'
    if (err && typeof err === 'object' && 'stdout' in err && typeof (err as { stdout?: unknown }).stdout === 'string') {
      const out = ((err as { stdout: string }).stdout || '').trim();
      if (out) return out;
    }
    return null;
  }
}

let prevCpuIdle = 0;
let prevCpuTotal = 0;
let lastValidCpuPct: number | null = null;

function sampleCpuUsagePct(load1m: number, cores: number): number {
  try {
    const stat = fs.readFileSync('/proc/stat', 'utf8');
    const line = stat.split('\n')[0] || '';
    const parts = line.trim().split(/\s+/).slice(1).map(Number);
    if (parts.length >= 4 && parts.every(Number.isFinite)) {
      const idle = parts[3] + (parts[4] || 0);
      const total = parts.reduce((a, b) => a + b, 0);
      if (prevCpuTotal > 0 && total > prevCpuTotal) {
        const diffIdle = idle - prevCpuIdle;
        const diffTotal = total - prevCpuTotal;
        // 仅当采样窗口累计 >= 50 jiffies (~0.5s) 时更新差值，避免并发请求毫秒级采样触发虚假 100% 尖峰
        if (diffTotal >= 50) {
          prevCpuIdle = idle;
          prevCpuTotal = total;
          lastValidCpuPct = Number(
            Math.max(0, Math.min(100, ((diffTotal - diffIdle) / diffTotal) * 100)).toFixed(1),
          );
          return lastValidCpuPct;
        }
        if (lastValidCpuPct !== null) {
          return lastValidCpuPct;
        }
      } else {
        prevCpuIdle = idle;
        prevCpuTotal = total;
      }
    }
  } catch {
    /* non-Linux fallback */
  }
  return Number(Math.min(100, (load1m / Math.max(1, cores)) * 100).toFixed(1));
}

function readMemoryStats() {
  try {
    const raw = fs.readFileSync('/proc/meminfo', 'utf8');
    const getKb = (name: string) => {
      const m = raw.match(new RegExp(`^${name}:\\s+(\\d+)\\s+kB`, 'm'));
      return m ? Number(m[1]) : 0;
    };
    const totalKb = getKb('MemTotal');
    const availKb = getKb('MemAvailable') || getKb('MemFree');
    const swapTotalKb = getKb('SwapTotal');
    const swapFreeKb = getKb('SwapFree');
    if (totalKb > 0) {
      const usedKb = Math.max(0, totalKb - availKb);
      return {
        totalMb: Math.round(totalKb / 1024),
        usedMb: Math.round(usedKb / 1024),
        availableMb: Math.round(availKb / 1024),
        usagePct: Number(((usedKb / totalKb) * 100).toFixed(1)),
        swapTotalMb: Math.round(swapTotalKb / 1024),
        swapUsedMb: Math.round(Math.max(0, swapTotalKb - swapFreeKb) / 1024),
      };
    }
  } catch {
    /* fallback */
  }
  const total = os.totalmem();
  const free = os.freemem();
  const used = Math.max(0, total - free);
  return {
    totalMb: Math.round(total / 1024 / 1024),
    usedMb: Math.round(used / 1024 / 1024),
    availableMb: Math.round(free / 1024 / 1024),
    usagePct: Number(((used / Math.max(1, total)) * 100).toFixed(1)),
    swapTotalMb: 0,
    swapUsedMb: 0,
  };
}

function readDiskStats() {
  const mount = process.platform === 'win32' ? 'C:\\' : '/';
  try {
    const statfs = fs.statfsSync(mount);
    const total = Number(statfs.blocks) * Number(statfs.bsize);
    const free = Number(statfs.bavail) * Number(statfs.bsize);
    const used = Math.max(0, total - free);
    return {
      mount,
      totalGb: Number((total / 1024 ** 3).toFixed(1)),
      usedGb: Number((used / 1024 ** 3).toFixed(1)),
      freeGb: Number((free / 1024 ** 3).toFixed(1)),
      usagePct: total > 0 ? Number(((used / total) * 100).toFixed(1)) : 0,
    };
  } catch {
    return { mount, totalGb: 0, usedGb: 0, freeGb: 0, usagePct: 0 };
  }
}

function readNetworkStats() {
  let rxBytes = 0;
  let txBytes = 0;
  let establishedTcp = 0;
  try {
    const dev = fs.readFileSync('/proc/net/dev', 'utf8');
    for (const line of dev.split('\n').slice(2)) {
      const m = line.trim().match(/^([^:]+):\s*(\d+)\s+\d+\s+\d+\s+\d+\s+\d+\s+\d+\s+\d+\s+\d+\s+(\d+)/);
      if (!m) continue;
      if (m[1].trim() === 'lo') continue;
      rxBytes += Number(m[2]) || 0;
      txBytes += Number(m[3]) || 0;
    }
  } catch {
    /* ignore */
  }
  try {
    const tcp = fs.readFileSync('/proc/net/tcp', 'utf8');
    for (const line of tcp.split('\n').slice(1)) {
      const cols = line.trim().split(/\s+/);
      if (cols[3] === '01') establishedTcp += 1; // 01 = ESTABLISHED
    }
  } catch {
    /* ignore */
  }
  return {
    rxMb: Number((rxBytes / 1024 / 1024).toFixed(1)),
    txMb: Number((txBytes / 1024 / 1024).toFixed(1)),
    establishedTcp,
  };
}

const SENSITIVE_INTERNAL_PORTS: Record<number, string> = {
  5432: 'PostgreSQL',
  6379: 'Redis',
  4000: 'Node.js API',
  3306: 'MySQL',
  27017: 'MongoDB',
};

const KNOWN_PUBLIC_PORTS: Record<number, string> = {
  22: 'SSH (密钥登录)',
  80: 'HTTP (重定向HTTPS)',
  443: 'Nginx HTTPS',
  53: 'DNS Resolver',
};

/** 解析 `ss -tln` 输出并审计高危内网端口公网暴露情况 */
export function auditListeningPorts(ssOutput: string): ListeningPortAudit[] {
  const seen = new Set<string>();
  const results: ListeningPortAudit[] = [];

  for (const rawLine of ssOutput.split('\n')) {
    const line = rawLine.trim();
    if (!line || line.startsWith('State') || !line.startsWith('LISTEN')) continue;
    const cols = line.split(/\s+/);
    const localAddrPort = cols[3];
    if (!localAddrPort) continue;

    const lastColon = localAddrPort.lastIndexOf(':');
    if (lastColon === -1) continue;
    const rawAddr = localAddrPort.slice(0, lastColon).replace(/^\[|\]$/g, '');
    const port = Number(localAddrPort.slice(lastColon + 1));
    if (!Number.isInteger(port) || port <= 0) continue;

    const isLocal =
      rawAddr === '127.0.0.1' ||
      rawAddr === '::1' ||
      rawAddr.startsWith('127.');
    const exposure: 'LOCAL' | 'PUBLIC' = isLocal ? 'LOCAL' : 'PUBLIC';
    const dedupKey = `${exposure}:${port}`;
    if (seen.has(dedupKey)) continue;
    seen.add(dedupKey);

    const isSensitive = port in SENSITIVE_INTERNAL_PORTS;
    const serviceHint = SENSITIVE_INTERNAL_PORTS[port] || KNOWN_PUBLIC_PORTS[port] || `TCP/${port}`;
    const risk: 'SAFE' | 'HIGH' = isSensitive && exposure === 'PUBLIC' ? 'HIGH' : 'SAFE';
    const note =
      risk === 'HIGH'
        ? '高危：敏感内部服务暴露于公网，须立即绑定至 127.0.0.1'
        : exposure === 'LOCAL'
          ? '仅本地回环监听（安全隔离）'
          : '标准公网接入端口';

    results.push({ address: rawAddr, port, exposure, serviceHint, risk, note });
  }

  return results.sort((a, b) => a.port - b.port);
}

/** 从大文件末尾安全读取最多 maxBytes 字节，杜绝 OOM */
function readFileTailSafe(filePath: string, maxBytes = 512 * 1024): { readable: boolean; content: string } {
  try {
    const stat = fs.statSync(filePath);
    const size = stat.size;
    if (size === 0) return { readable: true, content: '' };
    const readSize = Math.min(size, maxBytes);
    const fd = fs.openSync(filePath, 'r');
    try {
      const buf = Buffer.alloc(readSize);
      fs.readSync(fd, buf, 0, readSize, size - readSize);
      return { readable: true, content: buf.toString('utf8') };
    } finally {
      fs.closeSync(fd);
    }
  } catch {
    return { readable: false, content: '' };
  }
}

function parseLogTimestampMs(line: string, now = new Date()): number | null {
  // ISO 8601 (Ubuntu 24/26 rsyslog: 2026-12-15T10:12:03.123456+08:00 or fail2ban: 2026-12-15 10:12:03,123)
  const iso = line.match(/^(\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}:\d{2}(?:[.,]\d+)?(?:Z|[+-]\d{2}:?\d{2})?)/);
  if (iso) {
    const normalized = iso[1].replace(',', '.').replace(' ', 'T');
    const parsed = Date.parse(normalized);
    if (Number.isFinite(parsed)) return parsed;
  }
  // Classic syslog: Dec 15 10:12:03
  const classic = line.match(/^([A-Z][a-z]{2}\s+\d{1,2}\s+\d{2}:\d{2}:\d{2})/);
  if (classic) {
    const parsed = Date.parse(`${classic[1]} ${now.getFullYear()}`);
    if (Number.isFinite(parsed)) return parsed;
  }
  return null;
}

function analyzeIntrusionLogs() {
  const now = Date.now();
  const cutoff24h = now - 24 * 3600_000;
  const cutoff1h = now - 3600_000;

  const authTail = readFileTailSafe('/var/log/auth.log', 512 * 1024);
  const f2bTail = readFileTailSafe('/var/log/fail2ban.log', 256 * 1024);

  let sshFailed24h = 0;
  let sshFailed1h = 0;
  const ipCounts = new Map<string, number>();
  const recentLogins: SshLoginRecord[] = [];

  if (authTail.readable && authTail.content) {
    for (const line of authTail.content.split('\n')) {
      if (!line) continue;
      const ts = parseLogTimestampMs(line);
      const within24h = ts === null || ts >= cutoff24h;
      const within1h = ts !== null && ts >= cutoff1h;

      if (
        within24h &&
        (line.includes('Failed password') ||
          line.includes('Invalid user') ||
          line.includes('Connection closed by authenticating user') ||
          line.includes('maximum authentication attempts exceeded'))
      ) {
        sshFailed24h += 1;
        if (within1h) sshFailed1h += 1;
        const ipMatch = line.match(/from\s+([0-9a-fA-F.:]+)/);
        if (ipMatch) {
          const ip = ipMatch[1];
          ipCounts.set(ip, (ipCounts.get(ip) || 0) + 1);
        }
      } else if (line.includes('Accepted ')) {
        const m = line.match(/Accepted\s+(\S+)\s+for\s+(\S+)\s+from\s+([0-9a-fA-F.:]+)/);
        if (m) {
          recentLogins.push({
            time: ts ? new Date(ts).toISOString() : line.slice(0, 19),
            method: m[1],
            user: m[2],
            ip: m[3],
          });
        }
      }
    }
  }

  let fail2banBans24h = 0;
  const recentBannedIps: Array<{ ip: string; jail: string; time: string }> = [];
  if (f2bTail.readable && f2bTail.content) {
    for (const line of f2bTail.content.split('\n')) {
      if (!line.includes('Ban ')) continue;
      const m = line.match(/\[([^\]]+)\]\s+Ban\s+([0-9a-fA-F.:]+)/);
      if (!m) continue;
      const ts = parseLogTimestampMs(line);
      if (ts === null || ts >= cutoff24h) {
        fail2banBans24h += 1;
      }
      recentBannedIps.push({
        jail: m[1],
        ip: m[2],
        time: ts ? new Date(ts).toISOString() : line.slice(0, 19),
      });
    }
  }

  const topAttackIps: AttackIpStat[] = Array.from(ipCounts.entries())
    .sort((a, b) => b[1] - a[1])
    .slice(0, 10)
    .map(([ip, count]) => ({ ip, count }));

  return {
    authLogReadable: authTail.readable,
    fail2banLogReadable: f2bTail.readable,
    sshFailed24h,
    sshFailed1h,
    fail2banBans24h,
    recentBannedIps: recentBannedIps.slice(-15).reverse(),
    topAttackIps,
    recentLogins: recentLogins.slice(-10).reverse(),
  };
}

function readTlsCertificateInfo() {
  const certPath = '/etc/nginx/ssl/qylife_fullchain.pem';
  try {
    const pem = fs.readFileSync(certPath, 'utf8');
    const cert = new crypto.X509Certificate(pem);
    const validToMs = Date.parse(cert.validTo);
    const daysRemaining = Number.isFinite(validToMs)
      ? Math.floor((validToMs - Date.now()) / 86_400_000)
      : null;
    return {
      available: true,
      subject: cert.subject.replace(/\n/g, ', '),
      issuer: cert.issuer.replace(/\n/g, ', '),
      san: cert.subjectAltName || '-',
      validFrom: cert.validFrom,
      validTo: cert.validTo,
      daysRemaining,
    };
  } catch {
    return {
      available: false,
      subject: '-',
      issuer: '-',
      san: '-',
      validFrom: '-',
      validTo: '-',
      daysRemaining: null,
    };
  }
}

async function checkDaemonStatuses(): Promise<DaemonStatusItem[]> {
  const targets: Array<{ name: string; label: string; required: boolean }> = [
    { name: 'nginx', label: 'Nginx HTTPS 反向代理', required: true },
    { name: 'postgresql', label: 'PostgreSQL 数据库', required: true },
    { name: 'redis-server', label: 'Redis 内存缓存', required: true },
    { name: 'fail2ban', label: 'Fail2Ban 入侵封禁', required: true },
    { name: 'ufw', label: 'UFW 系统防火墙', required: true },
    { name: 'ssh', label: 'OpenSSH 服务', required: false },
  ];

  const statuses = await Promise.all(
    targets.map(async (t) => {
      const out = await safeExecFile('systemctl', ['is-active', t.name]);
      const st = out || (process.platform === 'win32' ? 'dev-local' : 'unknown');
      return {
        name: t.name,
        label: t.label,
        status: st,
        active: st === 'active',
        required: t.required,
      };
    }),
  );
  return statuses;
}

async function readPm2Status() {
  const out = await safeExecFile('pm2', ['jlist'], 4000);
  if (!out) {
    return {
      available: false,
      name: 'qylife-api',
      status: process.platform === 'win32' ? 'dev-local' : 'unknown',
      restarts: 0,
      unstableRestarts: 0,
      exitCode: null,
      execPath: process.argv[1] || '-',
      pmUptimeMs: null,
    };
  }
  try {
    const arr = JSON.parse(out) as Array<{
      name?: string;
      pm2_env?: {
        status?: string;
        restart_time?: number;
        unstable_restarts?: number;
        exit_code?: number;
        pm_exec_path?: string;
        pm_uptime?: number;
      };
    }>;
    const app = arr.find((a) => a.name === 'qylife-api') || arr[0];
    if (!app) {
      return {
        available: false,
        name: 'qylife-api',
        status: 'not_found',
        restarts: 0,
        unstableRestarts: 0,
        exitCode: null,
        execPath: '-',
        pmUptimeMs: null,
      };
    }
    return {
      available: true,
      name: app.name || 'qylife-api',
      status: app.pm2_env?.status || 'unknown',
      restarts: Number(app.pm2_env?.restart_time) || 0,
      unstableRestarts: Number(app.pm2_env?.unstable_restarts) || 0,
      exitCode: typeof app.pm2_env?.exit_code === 'number' ? app.pm2_env.exit_code : null,
      execPath: app.pm2_env?.pm_exec_path || '-',
      pmUptimeMs: app.pm2_env?.pm_uptime ?? null,
    };
  } catch {
    return {
      available: false,
      name: 'qylife-api',
      status: 'parse_error',
      restarts: 0,
      unstableRestarts: 0,
      exitCode: null,
      execPath: '-',
      pmUptimeMs: null,
    };
  }
}

// ==================== Snapshots ====================

export async function collectServerSecuritySnapshot(): Promise<ServerSecuritySnapshot> {
  const cpus = os.cpus();
  const cores = Math.max(1, cpus.length);
  const [l1, l5, l15] = os.loadavg().map((n) => Number(n.toFixed(2)));
  const [daemons, ssOut] = await Promise.all([
    checkDaemonStatuses(),
    safeExecFile('ss', ['-tln']),
  ]);

  return {
    collectedAt: new Date().toISOString(),
    hostname: os.hostname(),
    platform: `${os.type()} ${os.arch()}`,
    kernel: os.release(),
    uptimeSeconds: Math.round(os.uptime()),
    cpu: {
      cores,
      model: cpus[0]?.model?.trim() || 'Unknown CPU',
      usagePct: sampleCpuUsagePct(l1, cores),
      load1m: l1,
      load5m: l5,
      load15m: l15,
      loadPerCore: Number((l1 / cores).toFixed(2)),
    },
    memory: readMemoryStats(),
    disk: readDiskStats(),
    network: readNetworkStats(),
    daemons,
    listeningPorts: ssOut ? auditListeningPorts(ssOut) : [],
    intrusion: analyzeIntrusionLogs(),
  };
}

export async function collectServiceStatusSnapshot(): Promise<ServiceStatusSnapshot> {
  const mem = process.memoryUsage();
  const heapUsedMb = Math.round(mem.heapUsed / 1024 / 1024);
  const heapTotalMb = Math.round(mem.heapTotal / 1024 / 1024);
  const heapLimitMb = Math.max(1, Math.round(v8.getHeapStatistics().heap_size_limit / 1024 / 1024));
  const heapUsagePct = Number(((heapUsedMb / heapLimitMb) * 100).toFixed(1));
  const lagMs = Number((elMonitor.mean / 1_000_000).toFixed(2));
  elMonitor.reset();

  const [pgProbe, redisMetrics, nginxOut, pm2Info] = await Promise.all([
    (async () => {
      const t0 = Date.now();
      try {
        await prisma.$queryRaw`SELECT 1`;
        const latencyMs = Date.now() - t0;
        const [sizeRows, connRows, users, posts, orders, messages] = await Promise.all([
          prisma.$queryRaw<Array<{ size_bytes: bigint }>>`SELECT pg_database_size(current_database()) AS size_bytes`.catch(() => []),
          prisma.$queryRaw<Array<{ cnt: number }>>`SELECT count(*)::int AS cnt FROM pg_stat_activity WHERE datname = current_database()`.catch(() => []),
          prisma.user.count().catch(() => 0),
          prisma.post.count().catch(() => 0),
          prisma.billingOrder.count().catch(() => 0),
          prisma.chatMessage.count().catch(() => 0),
        ]);
        const sizeBytes = sizeRows[0]?.size_bytes ? Number(sizeRows[0].size_bytes) : null;
        return {
          available: true,
          latencyMs,
          databaseSizeMb: sizeBytes !== null ? Number((sizeBytes / 1024 / 1024).toFixed(2)) : null,
          activeConnections: connRows[0]?.cnt ?? null,
          counts: { users, posts, orders, messages },
        };
      } catch (err: unknown) {
        return {
          available: false,
          latencyMs: null,
          databaseSizeMb: null,
          activeConnections: null,
          counts: { users: 0, posts: 0, orders: 0, messages: 0 },
          error: err instanceof Error ? err.message : 'Database unreachable',
        };
      }
    })(),
    getRedisHealthMetrics(),
    safeExecFile('systemctl', ['is-active', 'nginx']),
    readPm2Status(),
  ]);

  const nginxStatus = nginxOut || (process.platform === 'win32' ? 'dev-local' : 'unknown');

  return {
    collectedAt: new Date().toISOString(),
    api: {
      status: 'UP',
      pid: process.pid,
      nodeVersion: process.version,
      uptimeSeconds: Math.round(process.uptime()),
      rssMb: Math.round(mem.rss / 1024 / 1024),
      heapUsedMb,
      heapTotalMb,
      heapLimitMb,
      heapUsagePct,
      eventLoopLagMs: Number.isFinite(lagMs) && lagMs >= 0 ? lagMs : 0,
      pm2: pm2Info,
    },
    postgres: pgProbe,
    redis: redisMetrics,
    nginx: {
      active: nginxStatus === 'active',
      status: nginxStatus,
      tls: readTlsCertificateInfo(),
    },
    realtime: getOnlineStats(),
    http: getHttpApiMetricsSnapshot(),
    runtimeConfig: {
      paymentMode: env.paymentMode,
      aiModerationEnabled: env.aiModerationEnabled,
      nodeEnv: env.nodeEnv,
    },
  };
}

// ==================== Alert Rules, Evaluation & History ====================

const RULES_CONFIG_KEY = 'ops_alert_rules';
const HISTORY_CONFIG_KEY = 'ops_alert_history';
const MAX_ALERT_HISTORY = 100;

export async function getOpsAlertRules(): Promise<OpsAlertRules> {
  try {
    const row = await prisma.systemConfig.findUnique({ where: { key: RULES_CONFIG_KEY } });
    if (row?.value) {
      const parsed = JSON.parse(row.value) as Partial<OpsAlertRules>;
      return { ...DEFAULT_OPS_ALERT_RULES, ...parsed };
    }
  } catch {
    /* fallback */
  }
  return { ...DEFAULT_OPS_ALERT_RULES };
}

export async function saveOpsAlertRules(next: Partial<OpsAlertRules>): Promise<OpsAlertRules> {
  const current = await getOpsAlertRules();
  const merged: OpsAlertRules = { ...current, ...next };
  await prisma.systemConfig.upsert({
    where: { key: RULES_CONFIG_KEY },
    create: { key: RULES_CONFIG_KEY, value: JSON.stringify(merged) },
    update: { value: JSON.stringify(merged) },
  });
  return merged;
}

export async function getAlertHistory(): Promise<OpsAlertItem[]> {
  try {
    const row = await prisma.systemConfig.findUnique({ where: { key: HISTORY_CONFIG_KEY } });
    if (row?.value) {
      const parsed = JSON.parse(row.value);
      if (Array.isArray(parsed)) return parsed as OpsAlertItem[];
    }
  } catch {
    /* ignore */
  }
  return [];
}

async function saveAlertHistory(list: OpsAlertItem[]): Promise<void> {
  const trimmed = list.slice(0, MAX_ALERT_HISTORY);
  await prisma.systemConfig.upsert({
    where: { key: HISTORY_CONFIG_KEY },
    create: { key: HISTORY_CONFIG_KEY, value: JSON.stringify(trimmed) },
    update: { value: JSON.stringify(trimmed) },
  });
}

export async function acknowledgeAlert(alertId: string, adminUsername: string): Promise<boolean> {
  const history = await getAlertHistory();
  let updated = false;
  const now = new Date().toISOString();
  const next = history.map((a) => {
    if (a.id === alertId || a.key === alertId) {
      updated = true;
      return { ...a, acknowledged: true, acknowledgedBy: adminUsername, acknowledgedAt: now };
    }
    return a;
  });
  if (updated) {
    await saveAlertHistory(next);
  }
  return updated;
}

export async function acknowledgeAllAlerts(adminUsername: string): Promise<number> {
  const history = await getAlertHistory();
  const now = new Date().toISOString();
  let count = 0;
  const next = history.map((a) => {
    if (!a.acknowledged) {
      count += 1;
      return { ...a, acknowledged: true, acknowledgedBy: adminUsername, acknowledgedAt: now };
    }
    return a;
  });
  await saveAlertHistory(next);
  return count;
}

/** 安全执行 `pm2 reset qylife-api` 清零重启计数并确认关联 PM2 历史告警（固定参数，零命令注入） */
export async function resetPm2RestartCounters(
  adminUsername: string,
): Promise<{ ok: boolean; restartsAfter: number; unstableRestartsAfter: number; detail: string }> {
  if (process.platform === 'win32') {
    await acknowledgeAlert('service_pm2_restarts', adminUsername);
    alertCooldownMap.delete('service_pm2_restarts');
    return { ok: true, restartsAfter: 0, unstableRestartsAfter: 0, detail: '本地开发环境已模拟重置' };
  }

  await safeExecFile('pm2', ['reset', 'qylife-api'], 5000);
  await acknowledgeAlert('service_pm2_restarts', adminUsername);
  alertCooldownMap.delete('service_pm2_restarts');
  const pm2 = await readPm2Status();
  const ok = pm2.restarts === 0 && pm2.unstableRestarts === 0;
  return {
    ok,
    restartsAfter: pm2.restarts,
    unstableRestartsAfter: pm2.unstableRestarts,
    detail: ok
      ? 'PM2 进程重启计数器已归零'
      : `执行后当前累计重启 ${pm2.restarts} 次、异常崩溃 ${pm2.unstableRestarts} 次`,
  };
}

/** 清理告警历史记录（支持仅清理已确认或全部，以及按 SERVER/SERVICE 分类过滤） */
export async function clearAlertHistory(
  scope: 'acknowledged' | 'all' = 'acknowledged',
  category?: AlertCategory,
): Promise<number> {
  const history = await getAlertHistory();
  const remaining = history.filter((item) => {
    const categoryMatch = !category || item.category === category;
    if (!categoryMatch) return true;
    if (scope === 'all') return false;
    return !item.acknowledged;
  });
  const removedCount = history.length - remaining.length;
  if (removedCount > 0) {
    await saveAlertHistory(remaining);
  }
  return removedCount;
}

/** 根据实时服务器与服务快照评估全部故障与安全预警（纯函数，可直接单测） */
export function evaluateOpsAlerts(
  serverSnap: ServerSecuritySnapshot,
  serviceSnap: ServiceStatusSnapshot,
  rules: OpsAlertRules,
): OpsAlertItem[] {
  const alerts: OpsAlertItem[] = [];
  const nowIso = new Date().toISOString();
  const push = (
    key: string,
    category: AlertCategory,
    severity: AlertSeverity,
    title: string,
    detail: string,
    metricValue: string,
    threshold: string,
  ) => {
    alerts.push({
      id: `${key}:${Date.now()}`,
      key,
      category,
      severity,
      title,
      detail,
      metricValue,
      threshold,
      triggeredAt: nowIso,
      acknowledged: false,
    });
  };

  // --- SERVER & SECURITY ALERTS ---
  if (serverSnap.cpu.loadPerCore >= rules.cpuLoadPerCoreCrit) {
    push(
      'server_cpu_crit',
      'SERVER',
      'CRITICAL',
      '服务器 CPU 负载严重过载',
      `单核 1 分钟平均负载已达 ${serverSnap.cpu.loadPerCore}（总负载 ${serverSnap.cpu.load1m} / ${serverSnap.cpu.cores} 核），请立即排查高耗进程`,
      `${serverSnap.cpu.loadPerCore} /核`,
      `>= ${rules.cpuLoadPerCoreCrit}`,
    );
  } else if (serverSnap.cpu.loadPerCore >= rules.cpuLoadPerCoreWarn) {
    push(
      'server_cpu_warn',
      'SERVER',
      'WARNING',
      '服务器 CPU 负载偏高',
      `单核 1 分钟平均负载达 ${serverSnap.cpu.loadPerCore}，建议关注业务高峰资源占用`,
      `${serverSnap.cpu.loadPerCore} /核`,
      `>= ${rules.cpuLoadPerCoreWarn}`,
    );
  }

  if (serverSnap.memory.usagePct >= rules.memUsageCritPct) {
    push(
      'server_mem_crit',
      'SERVER',
      'CRITICAL',
      '服务器内存使用率告急',
      `当前内存已使用 ${serverSnap.memory.usedMb} / ${serverSnap.memory.totalMb} MB (${serverSnap.memory.usagePct}%)，存在 OOM 风险`,
      `${serverSnap.memory.usagePct}%`,
      `>= ${rules.memUsageCritPct}%`,
    );
  } else if (serverSnap.memory.usagePct >= rules.memUsageWarnPct) {
    push(
      'server_mem_warn',
      'SERVER',
      'WARNING',
      '服务器内存使用率偏高',
      `当前内存已使用 ${serverSnap.memory.usedMb} / ${serverSnap.memory.totalMb} MB (${serverSnap.memory.usagePct}%)`,
      `${serverSnap.memory.usagePct}%`,
      `>= ${rules.memUsageWarnPct}%`,
    );
  }

  if (serverSnap.disk.usagePct >= rules.diskUsageCritPct) {
    push(
      'server_disk_crit',
      'SERVER',
      'CRITICAL',
      '根分区磁盘空间严重不足',
      `磁盘 ${serverSnap.disk.mount} 使用率已达 ${serverSnap.disk.usagePct}%，仅剩 ${serverSnap.disk.freeGb} GB，请立即清理日志或扩容`,
      `${serverSnap.disk.usagePct}%`,
      `>= ${rules.diskUsageCritPct}%`,
    );
  } else if (serverSnap.disk.usagePct >= rules.diskUsageWarnPct) {
    push(
      'server_disk_warn',
      'SERVER',
      'WARNING',
      '根分区磁盘空间预警',
      `磁盘 ${serverSnap.disk.mount} 使用率达 ${serverSnap.disk.usagePct}%（剩余 ${serverSnap.disk.freeGb} GB）`,
      `${serverSnap.disk.usagePct}%`,
      `>= ${rules.diskUsageWarnPct}%`,
    );
  }

  if (serverSnap.intrusion.sshFailed1h >= rules.sshFail1hCrit) {
    push(
      'security_ssh_burst_crit',
      'SERVER',
      'CRITICAL',
      '检测到高频 SSH 暴力破解攻击',
      `过去 1 小时拦截 ${serverSnap.intrusion.sshFailed1h} 次 SSH 异常认证尝试，建议核查 Fail2Ban 封禁规则`,
      `${serverSnap.intrusion.sshFailed1h} 次/时`,
      `>= ${rules.sshFail1hCrit}`,
    );
  } else if (serverSnap.intrusion.sshFailed1h >= rules.sshFail1hWarn) {
    push(
      'security_ssh_burst_warn',
      'SERVER',
      'WARNING',
      'SSH 异常探测频次升高',
      `过去 1 小时出现 ${serverSnap.intrusion.sshFailed1h} 次 SSH 失败登录尝试`,
      `${serverSnap.intrusion.sshFailed1h} 次/时`,
      `>= ${rules.sshFail1hWarn}`,
    );
  }

  const exposedPorts = serverSnap.listeningPorts.filter((p) => p.risk === 'HIGH');
  if (exposedPorts.length > 0) {
    push(
      'security_port_exposed',
      'SERVER',
      'CRITICAL',
      '检测到敏感内网端口公网暴露',
      `以下敏感服务正在公网地址监听：${exposedPorts.map((p) => `${p.serviceHint}(${p.address}:${p.port})`).join('、')}`,
      `${exposedPorts.length} 个高危端口`,
      '必须绑定 127.0.0.1',
    );
  }

  for (const d of serverSnap.daemons) {
    if (d.required && d.status !== 'active' && d.status !== 'dev-local') {
      const isSecurity = d.name === 'fail2ban' || d.name === 'ufw';
      push(
        `daemon_down_${d.name}`,
        isSecurity ? 'SERVER' : 'SERVICE',
        'CRITICAL',
        `${d.label} 服务异常停止`,
        `systemd 探活返回状态为 "${d.status}"，请立即登录排查并恢复服务`,
        d.status,
        'active',
      );
    }
  }

  // --- PROGRAM SERVICE ALERTS ---
  if (!serviceSnap.postgres.available) {
    push(
      'service_pg_down',
      'SERVICE',
      'CRITICAL',
      'PostgreSQL 数据库连接中断',
      `数据库探活失败：${serviceSnap.postgres.error || '无法建立连接'}`,
      '离线',
      '在线',
    );
  } else if ((serviceSnap.postgres.latencyMs ?? 0) >= rules.dbLatencyWarnMs) {
    push(
      'service_pg_slow',
      'SERVICE',
      'WARNING',
      'PostgreSQL 查询延迟偏高',
      `SELECT 1 探活延迟达 ${serviceSnap.postgres.latencyMs} ms，请检查慢查询或连接池负载`,
      `${serviceSnap.postgres.latencyMs} ms`,
      `>= ${rules.dbLatencyWarnMs} ms`,
    );
  }

  if (rules.alertOnRedisDown && !serviceSnap.redis.available && env.nodeEnv !== 'test') {
    push(
      'service_redis_down',
      'SERVICE',
      'WARNING',
      'Redis 缓存服务离线（已自动降级本地内存）',
      'Redis PING 未响应，限流与 Auth 缓存已退化为进程内降级模式，请尽快恢复 redis-server',
      '离线降级',
      '在线',
    );
  }

  if (serviceSnap.nginx.tls.available && serviceSnap.nginx.tls.daysRemaining !== null && serviceSnap.nginx.tls.daysRemaining <= rules.tlsCertDaysWarn) {
    push(
      'service_tls_expiry',
      'SERVICE',
      serviceSnap.nginx.tls.daysRemaining <= 7 ? 'CRITICAL' : 'WARNING',
      'HTTPS TLS 证书即将过期',
      `当前证书剩余有效期仅 ${serviceSnap.nginx.tls.daysRemaining} 天（到期日：${serviceSnap.nginx.tls.validTo}），请及时签发更新`,
      `${serviceSnap.nginx.tls.daysRemaining} 天`,
      `<= ${rules.tlsCertDaysWarn} 天`,
    );
  }

  if (serviceSnap.http.window15mRequests >= 20 && serviceSnap.http.error5xxRatePct >= rules.api5xxRateWarnPct) {
    push(
      'service_api_5xx',
      'SERVICE',
      'CRITICAL',
      'API 5xx 服务端异常率超标',
      `近 15 分钟共 ${serviceSnap.http.window15mRequests} 次请求中出现 ${serviceSnap.http.window15m5xx} 次 5xx 错误（${serviceSnap.http.error5xxRatePct}%）`,
      `${serviceSnap.http.error5xxRatePct}%`,
      `>= ${rules.api5xxRateWarnPct}%`,
    );
  }

  if (serviceSnap.api.heapUsagePct >= rules.heapUsageWarnPct) {
    push(
      'service_heap_high',
      'SERVICE',
      'WARNING',
      'Node.js V8 堆内存占比偏高',
      `当前 V8 堆内存使用 ${serviceSnap.api.heapUsedMb} / 上限 ${serviceSnap.api.heapLimitMb} MB (${serviceSnap.api.heapUsagePct}%)，已分配堆页 ${serviceSnap.api.heapTotalMb} MB`,
      `${serviceSnap.api.heapUsagePct}%`,
      `>= ${rules.heapUsageWarnPct}%`,
    );
  }

  if (serviceSnap.api.eventLoopLagMs >= rules.eventLoopLagWarnMs) {
    push(
      'service_eventloop_lag',
      'SERVICE',
      'WARNING',
      'Node.js 事件循环出现阻塞延迟',
      `当前事件循环平均延迟 ${serviceSnap.api.eventLoopLagMs} ms，可能存在同步重计算阻塞`,
      `${serviceSnap.api.eventLoopLagMs} ms`,
      `>= ${rules.eventLoopLagWarnMs} ms`,
    );
  }

  if (serviceSnap.api.pm2.available) {
    if (serviceSnap.api.pm2.status !== 'online') {
      push(
        'service_pm2_offline',
        'SERVICE',
        'CRITICAL',
        'PM2 后端进程未处于在线状态',
        `qylife-api 当前 PM2 状态为 "${serviceSnap.api.pm2.status}"，请立即排查进程退出原因`,
        serviceSnap.api.pm2.status,
        'online',
      );
    } else if (
      serviceSnap.api.pm2.unstableRestarts >= rules.pm2RestartsWarn ||
      (serviceSnap.api.pm2.exitCode !== null &&
        serviceSnap.api.pm2.exitCode !== 0 &&
        serviceSnap.api.pm2.restarts >= rules.pm2RestartsWarn)
    ) {
      push(
        'service_pm2_restarts',
        'SERVICE',
        'WARNING',
        'PM2 进程异常崩溃重启次数偏多',
        `qylife-api 异常崩溃重启达 ${serviceSnap.api.pm2.unstableRestarts} 次（累计重启 ${serviceSnap.api.pm2.restarts} 次，最近退出码 ${serviceSnap.api.pm2.exitCode ?? 0}），请结合 PM2 错误日志排查崩溃原因`,
        `${serviceSnap.api.pm2.unstableRestarts} 次异常`,
        `>= ${rules.pm2RestartsWarn} 次`,
      );
    }
  }

  return alerts;
}

// ==================== Safe Allow-Listed Log Reader ====================

export type OpsLogSource =
  | 'auth'
  | 'fail2ban'
  | 'nginx_error'
  | 'pm2_out'
  | 'pm2_error'
  | 'api_errors'
  | 'admin_audit';

const FILE_LOG_SOURCES: Record<Exclude<OpsLogSource, 'api_errors' | 'admin_audit'>, { path: string; label: string }> = {
  auth: { path: '/var/log/auth.log', label: 'SSH 系统鉴权日志' },
  fail2ban: { path: '/var/log/fail2ban.log', label: 'Fail2Ban 入侵封禁日志' },
  nginx_error: { path: '/var/log/nginx/error.log', label: 'Nginx 错误日志' },
  pm2_out: { path: '/home/ubuntu/.pm2/logs/qylife-api-out-0.log', label: 'PM2 标准运行日志' },
  pm2_error: { path: '/home/ubuntu/.pm2/logs/qylife-api-error-0.log', label: 'PM2 进程错误日志' },
};

export async function readOpsLogs(params: {
  source: OpsLogSource;
  lines?: number;
  keyword?: string;
  level?: 'ALL' | 'ERROR' | 'WARN';
}) {
  const limit = Math.min(500, Math.max(10, params.lines || 100));
  const kw = (params.keyword || '').trim().toLowerCase();
  const level = params.level || 'ALL';

  if (params.source === 'api_errors') {
    const filtered = structuredApiErrors.filter((item) => {
      if (level !== 'ALL' && item.level !== level) return false;
      if (kw) {
        const hay = `${item.method} ${item.path} ${item.status} ${item.ip} ${item.message}`.toLowerCase();
        if (!hay.includes(kw)) return false;
      }
      return true;
    });
    const sliced = filtered.slice(0, limit);
    return {
      source: params.source,
      label: 'API 异常与慢请求日志（实时内存环）',
      readable: true,
      totalMatched: filtered.length,
      entries: sliced,
      lines: sliced.map(
        (e) => `[${e.time}] [${e.level}] ${e.method} ${e.path} -> ${e.status} (${e.latencyMs}ms) ip=${e.ip} ${e.message}`,
      ),
      updatedAt: new Date().toISOString(),
    };
  }

  if (params.source === 'admin_audit') {
    const rows = await prisma.adminAuditLog.findMany({
      orderBy: { createdAt: 'desc' },
      take: limit,
      include: { admin: { select: { username: true, role: true } } },
    });
    const formatted = rows
      .map((r) => ({
        id: r.id,
        time: r.createdAt.toISOString(),
        level: 'INFO',
        admin: r.admin.username,
        actionType: r.actionType,
        targetType: r.targetType,
        targetId: r.targetId,
        reason: r.reason || '',
        ip: r.ip || '-',
      }))
      .filter((item) => {
        if (!kw) return true;
        return `${item.admin} ${item.actionType} ${item.targetType} ${item.targetId} ${item.reason} ${item.ip}`
          .toLowerCase()
          .includes(kw);
      });
    return {
      source: params.source,
      label: '后台管理操作审计日志（PostgreSQL）',
      readable: true,
      totalMatched: formatted.length,
      entries: formatted,
      lines: formatted.map(
        (e) => `[${e.time}] [${e.admin}] ${e.actionType} ${e.targetType}#${e.targetId} ip=${e.ip} ${e.reason}`,
      ),
      updatedAt: new Date().toISOString(),
    };
  }

  const meta = FILE_LOG_SOURCES[params.source];
  const tail = readFileTailSafe(meta.path, 512 * 1024);
  if (!tail.readable) {
    return {
      source: params.source,
      label: meta.label,
      readable: false,
      totalMatched: 0,
      entries: [],
      lines: [`[提示] 当前环境无法读取 ${meta.path}（仅在 Linux 生产服务器生效）`],
      updatedAt: new Date().toISOString(),
    };
  }

  const allLines = tail.content
    .split('\n')
    .filter((l) => l.trim().length > 0)
    .map((l) => redactLogLine(l));

  const matched = allLines.filter((l) => {
    const low = l.toLowerCase();
    if (level === 'ERROR' && !(low.includes('error') || low.includes('crit') || low.includes('failed') || low.includes('ban '))) {
      return false;
    }
    if (level === 'WARN' && !(low.includes('warn') || low.includes('notice') || low.includes('invalid') || low.includes('ban '))) {
      return false;
    }
    if (kw && !low.includes(kw)) return false;
    return true;
  });

  const sliced = matched.slice(-limit).reverse();
  return {
    source: params.source,
    label: meta.label,
    readable: true,
    totalMatched: matched.length,
    entries: [],
    lines: sliced,
    updatedAt: new Date().toISOString(),
  };
}

// ==================== 60s Background Fault Watchdog ====================

const alertCooldownMap = new Map<string, number>();
const ALERT_COOLDOWN_MS = 15 * 60 * 1000;
let watchdogTimer: ReturnType<typeof setInterval> | null = null;

export function startOpsMonitorWatchdog(): void {
  if (process.env.NODE_ENV === 'test' || watchdogTimer) return;

  const runCheck = async () => {
    try {
      const [serverSnap, serviceSnap, rules] = await Promise.all([
        collectServerSecuritySnapshot(),
        collectServiceStatusSnapshot(),
        getOpsAlertRules(),
      ]);
      const active = evaluateOpsAlerts(serverSnap, serviceSnap, rules);
      if (active.length === 0) return;

      const now = Date.now();
      const newlyTriggered: OpsAlertItem[] = [];
      for (const item of active) {
        const lastSent = alertCooldownMap.get(item.key) || 0;
        if (now - lastSent >= ALERT_COOLDOWN_MS) {
          alertCooldownMap.set(item.key, now);
          newlyTriggered.push(item);
        }
      }

      if (newlyTriggered.length > 0) {
        const history = await getAlertHistory();
        await saveAlertHistory([...newlyTriggered, ...history]);
        for (const alert of newlyTriggered) {
          emitAdminEvent({
            type: 'OPS_ALERT',
            channel: 'OPS_CRITICAL',
            severity: alert.severity,
            title: alert.title,
            body: `${alert.detail}（当前 ${alert.metricValue} / 阈值 ${alert.threshold}）`,
            route: alert.category === 'SERVER' ? 'ops/server' : 'ops/service',
            targetId: alert.id,
            payload: alert as unknown as Record<string, unknown>,
          });
        }
      }
    } catch (err) {
      console.error('[OpsWatchdog] Periodic check error:', err);
    }
  };

  // 启动 15 秒后执行首次巡检，之后每 60 秒自动巡检一次
  setTimeout(() => {
    runCheck().catch(() => {});
  }, 15_000);
  watchdogTimer = setInterval(() => {
    runCheck().catch(() => {});
  }, 60_000);
}
