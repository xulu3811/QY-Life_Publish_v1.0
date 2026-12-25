import crypto from 'node:crypto';
import { prisma } from '../lib/prisma.js';
import { pushToAdmins } from '../realtime/hub.js';

export type AdminEventType =
  | 'OPS_ALERT'
  | 'MODERATION_ALERT'
  | 'NEW_PAYMENT_PROOF'
  | 'NEW_PENDING_POST'
  | 'NEW_PENDING_KYC'
  | 'NEW_PENDING_MERCHANT'
  | 'NEW_PENDING_REPORT';

export type AdminNotifyChannel = 'OPS_CRITICAL' | 'PAYMENT_URGENT' | 'AUDIT_PENDING';
export type AdminEventSeverity = 'CRITICAL' | 'WARNING' | 'INFO';

export interface AdminRealtimeEvent {
  seq: number;
  id: string;
  type: AdminEventType;
  channel: AdminNotifyChannel;
  severity: AdminEventSeverity;
  title: string;
  body: string;
  route: string;
  targetId?: string;
  createdAt: string;
  payload?: Record<string, unknown>;
}

const INBOX_CONFIG_KEY = 'admin_event_inbox';
const MAX_INBOX_SIZE = 200;

let latestSeq = 0;
let eventInbox: AdminRealtimeEvent[] = [];
let hydrated = false;
let hydratingPromise: Promise<void> | null = null;

async function ensureHydrated(): Promise<void> {
  if (hydrated || process.env.NODE_ENV === 'test') {
    hydrated = true;
    return;
  }
  if (hydratingPromise) return hydratingPromise;
  hydratingPromise = (async () => {
    try {
      const row = await prisma.systemConfig.findUnique({ where: { key: INBOX_CONFIG_KEY } });
      if (row?.value) {
        const parsed = JSON.parse(row.value) as { latestSeq?: number; events?: AdminRealtimeEvent[] };
        if (typeof parsed.latestSeq === 'number' && parsed.latestSeq > latestSeq) {
          latestSeq = parsed.latestSeq;
        }
        if (Array.isArray(parsed.events)) {
          const existingIds = new Set(eventInbox.map((e) => e.id));
          const merged = [
            ...parsed.events.filter((e) => e && typeof e.seq === 'number' && !existingIds.has(e.id)),
            ...eventInbox,
          ]
            .sort((a, b) => a.seq - b.seq)
            .slice(-MAX_INBOX_SIZE);
          eventInbox = merged;
          if (merged.length > 0 && merged[merged.length - 1].seq > latestSeq) {
            latestSeq = merged[merged.length - 1].seq;
          }
        }
      }
    } catch {
      /* fallback cleanly to memory */
    } finally {
      hydrated = true;
      hydratingPromise = null;
    }
  })();
  return hydratingPromise;
}

function persistInboxAsync(): void {
  if (process.env.NODE_ENV === 'test') return;
  const serialized = JSON.stringify({ latestSeq, events: eventInbox.slice(-MAX_INBOX_SIZE) });
  prisma.systemConfig
    .upsert({
      where: { key: INBOX_CONFIG_KEY },
      create: { key: INBOX_CONFIG_KEY, value: serialized },
      update: { value: serialized },
    })
    .catch(() => {});
}

export interface EmitAdminEventInput {
  type: AdminEventType;
  channel: AdminNotifyChannel;
  severity: AdminEventSeverity;
  title: string;
  body: string;
  route: string;
  targetId?: string;
  payload?: Record<string, unknown>;
}

/**
 * 统一发射管理端实时通知：
 * 1. 写入单调递增 seq 的 200 条离线补偿收件箱（支持手机断网/切网后差量补拉不漏单）；
 * 2. 推送兼容旧版 Web 监听器的具名事件（NEW_PAYMENT_PROOF / OPS_ALERT 等）与原生 Android 统一的 ADMIN_EVENT。
 */
export function emitAdminEvent(input: EmitAdminEventInput): AdminRealtimeEvent {
  latestSeq += 1;
  const entry: AdminRealtimeEvent = {
    seq: latestSeq,
    id: crypto.randomUUID(),
    type: input.type,
    channel: input.channel,
    severity: input.severity,
    title: input.title,
    body: input.body,
    route: input.route,
    targetId: input.targetId,
    createdAt: new Date().toISOString(),
    payload: input.payload,
  };

  eventInbox.push(entry);
  if (eventInbox.length > MAX_INBOX_SIZE) {
    eventInbox = eventInbox.slice(-MAX_INBOX_SIZE);
  }
  persistInboxAsync();

  // 1) 向后兼容 Web 控制台既有事件名
  pushToAdmins({
    event: input.type,
    seq: entry.seq,
    data: input.payload ?? entry,
  });

  // 2) 向原生 Android 管理端推送统一结构化事件包
  pushToAdmins({
    event: 'ADMIN_EVENT',
    seq: entry.seq,
    data: entry,
  });

  return entry;
}

export async function getAdminEventsSince(
  sinceSeq = 0,
  limit = 50,
): Promise<{ latestSeq: number; events: AdminRealtimeEvent[] }> {
  await ensureHydrated();
  const safeSince = Number.isFinite(sinceSeq) && sinceSeq >= 0 ? Math.floor(sinceSeq) : 0;
  const safeLimit = Math.min(100, Math.max(1, Math.floor(limit) || 50));
  const matched = eventInbox.filter((e) => e.seq > safeSince).slice(-safeLimit);
  return { latestSeq, events: matched };
}

export function resetAdminEventsForTests(): void {
  latestSeq = 0;
  eventInbox = [];
  hydrated = true;
}

export async function removeAdminEventById(id: string): Promise<void> {
  await ensureHydrated();
  const next = eventInbox.filter((e) => e.id !== id);
  if (next.length !== eventInbox.length) {
    eventInbox = next;
    persistInboxAsync();
  }
}
