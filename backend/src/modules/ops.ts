import { Router } from 'express';
import { z } from 'zod';
import { ok } from '../lib/http.js';
import { prisma } from '../lib/prisma.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAdminAuth, requireAdminRole } from '../middleware/auth.js';
import {
  acknowledgeAlert,
  acknowledgeAllAlerts,
  clearAlertHistory,
  collectServerSecuritySnapshot,
  collectServiceStatusSnapshot,
  evaluateOpsAlerts,
  getAlertHistory,
  getOpsAlertRules,
  readOpsLogs,
  resetPm2RestartCounters,
  saveOpsAlertRules,
  type AlertCategory,
  type OpsLogSource,
} from '../services/opsMonitor.js';

const router = Router();
router.use(requireAdminAuth);

const rulesUpdateSchema = z.object({
  cpuLoadPerCoreWarn: z.number().min(0.2).max(16).optional(),
  cpuLoadPerCoreCrit: z.number().min(0.5).max(32).optional(),
  memUsageWarnPct: z.number().min(30).max(98).optional(),
  memUsageCritPct: z.number().min(40).max(99).optional(),
  diskUsageWarnPct: z.number().min(30).max(98).optional(),
  diskUsageCritPct: z.number().min(40).max(99).optional(),
  sshFail1hWarn: z.number().int().min(5).max(5000).optional(),
  sshFail1hCrit: z.number().int().min(10).max(10000).optional(),
  tlsCertDaysWarn: z.number().int().min(3).max(180).optional(),
  dbLatencyWarnMs: z.number().int().min(20).max(10000).optional(),
  api5xxRateWarnPct: z.number().min(0.5).max(100).optional(),
  heapUsageWarnPct: z.number().min(40).max(98).optional(),
  eventLoopLagWarnMs: z.number().int().min(20).max(5000).optional(),
  pm2RestartsWarn: z.number().int().min(1).max(200).optional(),
  alertOnRedisDown: z.boolean().optional(),
});

/** GET /api/admin/ops/server-security — 服务器安全监控全量实时快照与安全预警 */
router.get(
  '/server-security',
  asyncHandler(async (_req, res) => {
    const [serverSnap, serviceSnap, rules, history] = await Promise.all([
      collectServerSecuritySnapshot(),
      collectServiceStatusSnapshot(),
      getOpsAlertRules(),
      getAlertHistory(),
    ]);
    const allAlerts = evaluateOpsAlerts(serverSnap, serviceSnap, rules);
    const serverAlerts = allAlerts.filter((a) => a.category === 'SERVER');
    const serverHistory = history.filter((a) => a.category === 'SERVER');

    return ok(res, {
      snapshot: serverSnap,
      alerts: serverAlerts,
      history: serverHistory,
      rules,
    });
  }),
);

/** GET /api/admin/ops/service-status — 程序与依赖服务实时状态探活与服务故障预警 */
router.get(
  '/service-status',
  asyncHandler(async (_req, res) => {
    const [serverSnap, serviceSnap, rules, history] = await Promise.all([
      collectServerSecuritySnapshot(),
      collectServiceStatusSnapshot(),
      getOpsAlertRules(),
      getAlertHistory(),
    ]);
    const allAlerts = evaluateOpsAlerts(serverSnap, serviceSnap, rules);
    const serviceAlerts = allAlerts.filter((a) => a.category === 'SERVICE');
    const serviceHistory = history.filter((a) => a.category === 'SERVICE');

    return ok(res, {
      snapshot: serviceSnap,
      alerts: serviceAlerts,
      history: serviceHistory,
      rules,
    });
  }),
);

/** GET /api/admin/ops/alerts — 全站服务器+程序服务实时告警汇总（供侧边栏角标与顶栏预警条轮询） */
router.get(
  '/alerts',
  asyncHandler(async (_req, res) => {
    const [serverSnap, serviceSnap, rules, history] = await Promise.all([
      collectServerSecuritySnapshot(),
      collectServiceStatusSnapshot(),
      getOpsAlertRules(),
      getAlertHistory(),
    ]);
    const active = evaluateOpsAlerts(serverSnap, serviceSnap, rules);
    const serverAlertCount = active.filter((a) => a.category === 'SERVER').length;
    const serviceAlertCount = active.filter((a) => a.category === 'SERVICE').length;
    const criticalCount = active.filter((a) => a.severity === 'CRITICAL').length;

    return ok(res, {
      active,
      history,
      activeCount: active.length,
      criticalCount,
      serverAlertCount,
      serviceAlertCount,
    });
  }),
);

/** GET /api/admin/ops/rules — 获取预警阈值配置 */
router.get(
  '/rules',
  asyncHandler(async (_req, res) => {
    const rules = await getOpsAlertRules();
    return ok(res, rules);
  }),
);

/** PUT /api/admin/ops/rules — 更新服务器与服务故障预警阈值 */
router.put(
  '/rules',
  requireAdminRole('superadmin', 'admin'),
  asyncHandler(async (req, res) => {
    const body = rulesUpdateSchema.parse(req.body ?? {});
    const before = await getOpsAlertRules();
    const updated = await saveOpsAlertRules(body);

    await prisma.adminAuditLog.create({
      data: {
        adminId: req.adminId!,
        targetType: 'CONFIG',
        targetId: 'ops_alert_rules',
        actionType: 'UPDATE_CONFIG',
        reason: '更新服务器安全与程序服务故障预警阈值',
        beforeJson: JSON.stringify(before),
        afterJson: JSON.stringify(updated),
        ip: req.ip || '',
      },
    });

    return ok(res, updated, '预警阈值配置已保存生效');
  }),
);

/** POST /api/admin/ops/alerts/ack-all — 一键确认全部历史告警 */
router.post(
  '/alerts/ack-all',
  requireAdminRole('superadmin', 'admin'),
  asyncHandler(async (req, res) => {
    const admin = await prisma.adminUser.findUnique({
      where: { id: req.adminId! },
      select: { username: true },
    });
    const count = await acknowledgeAllAlerts(admin?.username || 'admin');
    return ok(res, { acknowledgedCount: count }, `已确认 ${count} 条历史预警`);
  }),
);

/** POST /api/admin/ops/alerts/:id/ack — 确认单条告警 */
router.post(
  '/alerts/:id/ack',
  requireAdminRole('superadmin', 'admin'),
  asyncHandler(async (req, res) => {
    const admin = await prisma.adminUser.findUnique({
      where: { id: req.adminId! },
      select: { username: true },
    });
    const updated = await acknowledgeAlert(req.params.id, admin?.username || 'admin');
    return ok(res, { acknowledged: updated }, updated ? '告警已标记为已处理' : '该告警无需重复确认');
  }),
);

/** DELETE /api/admin/ops/alerts/history — 清理已确认或全部历史告警 */
router.delete(
  '/alerts/history',
  requireAdminRole('superadmin', 'admin'),
  asyncHandler(async (req, res) => {
    const rawScope = typeof req.query.scope === 'string' ? req.query.scope.toLowerCase() : 'acknowledged';
    const scope: 'acknowledged' | 'all' = rawScope === 'all' ? 'all' : 'acknowledged';
    const rawCat = typeof req.query.category === 'string' ? req.query.category.toUpperCase() : '';
    const category: AlertCategory | undefined =
      rawCat === 'SERVER' || rawCat === 'SERVICE' ? rawCat : undefined;

    const removedCount = await clearAlertHistory(scope, category);

    await prisma.adminAuditLog.create({
      data: {
        adminId: req.adminId!,
        targetType: 'CONFIG',
        targetId: 'ops_alert_history',
        actionType: 'UPDATE_CONFIG',
        reason: `清理历史告警记录（scope=${scope}, category=${category || 'ALL'}, removed=${removedCount}）`,
        ip: req.ip || '',
      },
    });

    return ok(
      res,
      { removedCount, scope, category: category || 'ALL' },
      removedCount > 0 ? `已清理 ${removedCount} 条历史预警记录` : '没有可清理的历史预警记录',
    );
  }),
);

/** POST /api/admin/ops/pm2/reset — 一键重置 PM2 进程重启计数器并确认关联告警 */
router.post(
  '/pm2/reset',
  requireAdminRole('superadmin', 'admin'),
  asyncHandler(async (req, res) => {
    const admin = await prisma.adminUser.findUnique({
      where: { id: req.adminId! },
      select: { username: true },
    });
    const result = await resetPm2RestartCounters(admin?.username || 'admin');

    await prisma.adminAuditLog.create({
      data: {
        adminId: req.adminId!,
        targetType: 'SYSTEM',
        targetId: 'pm2:qylife-api',
        actionType: 'UPDATE_CONFIG',
        reason: '重置 PM2 进程重启计数器并确认关联告警',
        afterJson: JSON.stringify(result),
        ip: req.ip || '',
      },
    });

    return ok(res, result, result.ok ? 'PM2 进程重启计数器已归零' : result.detail);
  }),
);

const LOG_SOURCE_ENUM = z.enum([
  'auth',
  'fail2ban',
  'nginx_error',
  'pm2_out',
  'pm2_error',
  'api_errors',
  'admin_audit',
]);

/** GET /api/admin/ops/logs — 安全白名单实时日志查询（自动脱敏 JWT/密码） */
router.get(
  '/logs',
  asyncHandler(async (req, res) => {
    const source = LOG_SOURCE_ENUM.parse(req.query.source || 'api_errors') as OpsLogSource;
    const lines = Math.min(500, Math.max(10, Number(req.query.lines || 100) || 100));
    const keyword = typeof req.query.keyword === 'string' ? req.query.keyword.slice(0, 80) : '';
    const rawLevel = typeof req.query.level === 'string' ? req.query.level.toUpperCase() : 'ALL';
    const level: 'ALL' | 'ERROR' | 'WARN' = rawLevel === 'ERROR' || rawLevel === 'WARN' ? rawLevel : 'ALL';

    const result = await readOpsLogs({ source, lines, keyword, level });
    return ok(res, result);
  }),
);

export default router;
