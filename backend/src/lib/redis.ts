import crypto from 'node:crypto';
import Redis from 'ioredis';
import { env } from '../config/env.js';

export interface CachedUserAuthState {
  status: string;
  tokenVersion: number;
  deletedAt: string | null;
}

export interface CachedAdminAuthState {
  role: string;
  isActive: boolean;
  tokenVersion: number;
  totpEnabled: boolean;
}

interface LocalCacheEntry<T> {
  value: T;
  expiresAt: number;
}

const localStore = new Map<string, LocalCacheEntry<string>>();
const localWindowCounts = new Map<string, { count: number; expiresAt: number }>();

let redisClient: Redis | null = null;
let redisReady = false;

function getRedis(): Redis | null {
  if (process.env.NODE_ENV === 'test' || process.env.REDIS_DISABLED === 'true' || env.nodeEnv === 'test') {
    return null;
  }
  if (!redisClient) {
    redisClient = new Redis(env.redisUrl, {
      password: env.redisPassword || undefined,
      lazyConnect: true,
      maxRetriesPerRequest: 1,
      enableOfflineQueue: false,
      retryStrategy: (times) => Math.min(times * 500, 5000),
    });
    redisClient.on('ready', () => {
      redisReady = true;
    });
    redisClient.on('error', () => {
      redisReady = false;
    });
    redisClient.on('close', () => {
      redisReady = false;
    });
    redisClient.connect().catch(() => {
      redisReady = false;
    });
  }
  return redisReady ? redisClient : null;
}

export function isRedisAvailable(): boolean {
  return redisReady && redisClient !== null;
}

export interface RedisHealthMetrics {
  available: boolean;
  latencyMs: number | null;
  usedMemoryHuman: string;
  connectedClients: number;
  dbSize: number;
  keyspaceHits: number;
  keyspaceMisses: number;
  version: string;
}

function parseRedisInfoField(raw: string, key: string): string {
  const m = raw.match(new RegExp(`^${key}:([^\\r\\n]+)`, 'm'));
  return m ? m[1].trim() : '';
}

export async function getRedisHealthMetrics(): Promise<RedisHealthMetrics> {
  let client = getRedis();
  if (!client && redisClient) {
    await new Promise<void>((resolve) => {
      const target = redisClient;
      if (!target || redisReady) {
        resolve();
        return;
      }
      const done = () => {
        clearTimeout(timer);
        target.off('ready', done);
        target.off('error', done);
        target.off('close', done);
        resolve();
      };
      const timer = setTimeout(done, 1500);
      target.once('ready', done);
      target.once('error', done);
      target.once('close', done);
      if (redisReady) done();
    });
    client = getRedis();
  }
  if (!client) {
    return {
      available: false,
      latencyMs: null,
      usedMemoryHuman: '-',
      connectedClients: 0,
      dbSize: 0,
      keyspaceHits: 0,
      keyspaceMisses: 0,
      version: '-',
    };
  }
  const t0 = Date.now();
  try {
    await client.ping();
    const latencyMs = Date.now() - t0;
    const [memInfo, statsInfo, clientsInfo, serverInfo, dbSize] = await Promise.all([
      client.info('memory').catch(() => ''),
      client.info('stats').catch(() => ''),
      client.info('clients').catch(() => ''),
      client.info('server').catch(() => ''),
      client.dbsize().catch(() => 0),
    ]);
    return {
      available: true,
      latencyMs,
      usedMemoryHuman: parseRedisInfoField(memInfo, 'used_memory_human') || '-',
      connectedClients: Number(parseRedisInfoField(clientsInfo, 'connected_clients')) || 0,
      dbSize: Number(dbSize) || 0,
      keyspaceHits: Number(parseRedisInfoField(statsInfo, 'keyspace_hits')) || 0,
      keyspaceMisses: Number(parseRedisInfoField(statsInfo, 'keyspace_misses')) || 0,
      version: parseRedisInfoField(serverInfo, 'redis_version') || '-',
    };
  } catch {
    return {
      available: false,
      latencyMs: null,
      usedMemoryHuman: '-',
      connectedClients: 0,
      dbSize: 0,
      keyspaceHits: 0,
      keyspaceMisses: 0,
      version: '-',
    };
  }
}

async function cacheGet(key: string): Promise<string | null> {
  const client = getRedis();
  if (client) {
    try {
      return await client.get(key);
    } catch {
      /* fall through to local cache */
    }
  }
  const entry = localStore.get(key);
  if (!entry) return null;
  if (Date.now() > entry.expiresAt) {
    localStore.delete(key);
    return null;
  }
  return entry.value;
}

async function cacheSet(key: string, value: string, ttlSec: number): Promise<void> {
  const client = getRedis();
  if (client) {
    try {
      await client.set(key, value, 'EX', ttlSec);
      return;
    } catch {
      /* fall through */
    }
  }
  localStore.set(key, { value, expiresAt: Date.now() + ttlSec * 1000 });
}

async function cacheDel(key: string): Promise<void> {
  const client = getRedis();
  if (client) {
    try {
      await client.del(key);
    } catch {
      /* ignore */
    }
  }
  localStore.delete(key);
}

const AUTH_CACHE_TTL_SEC = 300;

export async function getCachedUserAuthState(
  userId: string,
  loader: () => Promise<CachedUserAuthState | null>,
): Promise<CachedUserAuthState | null> {
  const key = `auth:user:${userId}`;
  const hit = await cacheGet(key);
  if (hit) {
    try {
      return JSON.parse(hit) as CachedUserAuthState;
    } catch {
      /* fall through */
    }
  }
  const loaded = await loader();
  if (loaded) {
    await cacheSet(key, JSON.stringify(loaded), AUTH_CACHE_TTL_SEC);
  }
  return loaded;
}

export async function invalidateUserAuthState(userId: string): Promise<void> {
  await cacheDel(`auth:user:${userId}`);
}

export async function getCachedAdminAuthState(
  adminId: string,
  loader: () => Promise<CachedAdminAuthState | null>,
): Promise<CachedAdminAuthState | null> {
  const key = `auth:admin:${adminId}`;
  const hit = await cacheGet(key);
  if (hit) {
    try {
      return JSON.parse(hit) as CachedAdminAuthState;
    } catch {
      /* fall through */
    }
  }
  const loaded = await loader();
  if (loaded) {
    await cacheSet(key, JSON.stringify(loaded), AUTH_CACHE_TTL_SEC);
  }
  return loaded;
}

export async function invalidateAdminAuthState(adminId: string): Promise<void> {
  await cacheDel(`auth:admin:${adminId}`);
}

/** 签发 30 秒一次性 WebSocket 握手票据（避免在 URL 中传输长效 JWT） */
export async function createWsTicket(userId: string, ttlSec = 30): Promise<string> {
  const ticket = crypto.randomBytes(24).toString('hex');
  await cacheSet(`ws:ticket:${ticket}`, userId, ttlSec);
  return ticket;
}

/** 原子消费一次性 WebSocket 握手票据（用完即焚） */
export async function consumeWsTicket(ticket: string): Promise<string | null> {
  if (!ticket || !/^[a-f0-9]{48}$/.test(ticket)) return null;
  const key = `ws:ticket:${ticket}`;
  const client = getRedis();
  if (client) {
    try {
      return await client.getdel(key);
    } catch {
      /* fall through */
    }
  }
  const entry = localStore.get(key);
  localStore.delete(key);
  if (!entry || Date.now() > entry.expiresAt) return null;
  return entry.value;
}

/** 签发 30 秒一次性管理端 WebSocket 握手票据（避免在 WSS URL 中暴露长效 Admin JWT） */
export async function createAdminWsTicket(adminId: string, ttlSec = 30): Promise<string> {
  const ticket = crypto.randomBytes(24).toString('hex');
  await cacheSet(`ws:admin_ticket:${ticket}`, adminId, ttlSec);
  return ticket;
}

/** 原子消费一次性管理端 WebSocket 握手票据（用完即焚） */
export async function consumeAdminWsTicket(ticket: string): Promise<string | null> {
  if (!ticket || !/^[a-f0-9]{48}$/.test(ticket)) return null;
  const key = `ws:admin_ticket:${ticket}`;
  const client = getRedis();
  if (client) {
    try {
      return await client.getdel(key);
    } catch {
      /* fall through */
    }
  }
  const entry = localStore.get(key);
  localStore.delete(key);
  if (!entry || Date.now() > entry.expiresAt) return null;
  return entry.value;
}

/** 分布式定时任务防重锁（Redis SET NX PX，离线时退化为进程内锁） */
export async function acquireDistributedLock(key: string, ttlMs: number): Promise<boolean> {
  const lockKey = `lock:${key}`;
  const token = crypto.randomBytes(8).toString('hex');
  const client = getRedis();
  if (client) {
    try {
      const res = await client.set(lockKey, token, 'PX', ttlMs, 'NX');
      return res === 'OK';
    } catch {
      /* fall through */
    }
  }
  const existing = localStore.get(lockKey);
  if (existing && Date.now() < existing.expiresAt) {
    return false;
  }
  localStore.set(lockKey, { value: token, expiresAt: Date.now() + ttlMs });
  return true;
}

/** 固定/滑动窗口计数（供 rateLimit 中间件调用） */
export async function incrRateLimitCounter(key: string, windowSec: number): Promise<{ count: number; ttlSec: number }> {
  const client = getRedis();
  if (client) {
    try {
      const count = await client.incr(key);
      if (count === 1) {
        await client.expire(key, windowSec);
        return { count, ttlSec: windowSec };
      }
      const ttl = await client.ttl(key);
      return { count, ttlSec: ttl > 0 ? ttl : windowSec };
    } catch {
      /* fall through */
    }
  }
  const now = Date.now();
  const current = localWindowCounts.get(key);
  if (!current || now >= current.expiresAt) {
    localWindowCounts.set(key, { count: 1, expiresAt: now + windowSec * 1000 });
    return { count: 1, ttlSec: windowSec };
  }
  current.count += 1;
  return { count: current.count, ttlSec: Math.max(1, Math.ceil((current.expiresAt - now) / 1000)) };
}

export function resetLocalCacheForTests(): void {
  localStore.clear();
  localWindowCounts.clear();
}

export async function closeRedis(): Promise<void> {
  if (redisClient) {
    try {
      redisClient.disconnect();
    } catch {
      /* ignore */
    }
    redisClient = null;
    redisReady = false;
  }
}
