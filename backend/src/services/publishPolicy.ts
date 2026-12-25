import { prisma } from '../lib/prisma.js';
import { broadcastToAll, pushToAdmins } from '../realtime/hub.js';

export const PUBLISH_REQUIRE_REALNAME_KEY = 'publish_require_realname_for_service';
const DEFAULT_REQUIRE_REALNAME = true;
const CACHE_TTL_MS = 5_000;

export interface PublishPolicyConfig {
  requireRealNameForServicePublish: boolean;
  updatedAt: string | null;
}

let cachedPolicy: { value: PublishPolicyConfig; expiresAt: number } | null = null;

export function parsePolicyBool(raw: string | null | undefined, fallback = DEFAULT_REQUIRE_REALNAME): boolean {
  if (raw === null || raw === undefined) return fallback;
  const normalized = raw.trim().toLowerCase();
  if (normalized === 'false' || normalized === '0' || normalized === 'off' || normalized === 'no') {
    return false;
  }
  if (normalized === 'true' || normalized === '1' || normalized === 'on' || normalized === 'yes') {
    return true;
  }
  return fallback;
}

export function clearPublishPolicyCache(): void {
  cachedPolicy = null;
}

/** 读取「未实名用户是否禁止发布商品/服务」全局策略（默认 true = 禁止未实名用户发布） */
export async function getPublishPolicy(forceRefresh = false): Promise<PublishPolicyConfig> {
  const now = Date.now();
  if (!forceRefresh && cachedPolicy && cachedPolicy.expiresAt > now) {
    return cachedPolicy.value;
  }

  const row = await prisma.systemConfig.findUnique({
    where: { key: PUBLISH_REQUIRE_REALNAME_KEY },
  });

  const value: PublishPolicyConfig = {
    requireRealNameForServicePublish: parsePolicyBool(row?.value, DEFAULT_REQUIRE_REALNAME),
    updatedAt: row?.updatedAt ? row.updatedAt.toISOString() : null,
  };

  cachedPolicy = { value, expiresAt: now + CACHE_TTL_MS };
  return value;
}

/** 更新策略并写入管理员审计日志，同时通过 WebSocket 实时广播至全部 C 端与管理端 */
export async function updatePublishPolicy(params: {
  requireRealNameForServicePublish: boolean;
  adminId: string;
  ip?: string | null;
}): Promise<PublishPolicyConfig> {
  const before = await getPublishPolicy(true);
  const strValue = params.requireRealNameForServicePublish ? 'true' : 'false';

  const [saved] = await prisma.$transaction([
    prisma.systemConfig.upsert({
      where: { key: PUBLISH_REQUIRE_REALNAME_KEY },
      create: { key: PUBLISH_REQUIRE_REALNAME_KEY, value: strValue },
      update: { value: strValue },
    }),
    prisma.adminAuditLog.create({
      data: {
        adminId: params.adminId,
        targetType: 'CONFIG',
        targetId: 'publish_policy',
        actionType: 'UPDATE_CONFIG',
        reason: params.requireRealNameForServicePublish
          ? '开启实名发布管控：禁止未实名用户发布「商品/服务」'
          : '关闭实名发布限制：允许未实名用户发布「商品/服务」并提交审批中心',
        beforeJson: JSON.stringify(before),
        afterJson: JSON.stringify({ requireRealNameForServicePublish: params.requireRealNameForServicePublish }),
        ip: params.ip ?? null,
      },
    }),
  ]);

  const next: PublishPolicyConfig = {
    requireRealNameForServicePublish: params.requireRealNameForServicePublish,
    updatedAt: saved.updatedAt.toISOString(),
  };
  cachedPolicy = { value: next, expiresAt: Date.now() + CACHE_TTL_MS };

  // 实时全端同步（C 端清远同城 App + 其余已登录管理端终端）
  const eventPayload = { event: 'PUBLISH_POLICY_UPDATED', data: next };
  broadcastToAll(eventPayload);
  pushToAdmins(eventPayload);

  return next;
}
