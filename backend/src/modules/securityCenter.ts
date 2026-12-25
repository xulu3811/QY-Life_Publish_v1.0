import { Router } from 'express';
import { z } from 'zod';
import { ok } from '../lib/http.js';
import { prisma } from '../lib/prisma.js';
import { asyncHandler } from '../middleware/error.js';
import { requireAdminAuth, requireAdminRole } from '../middleware/auth.js';
import {
  analyzeSystemOptimization,
  executeSystemCleanup,
  getScanHistory,
  getServerSecurityLogs,
  refreshIntegrityBaseline,
  runSecurityScan,
} from '../services/securityCenter.js';

const router = Router();
router.use(requireAdminAuth);

/** GET /api/admin/security-center/overview — 安全卫士全景概览（最近扫描 + 优化空间 + 威胁日志摘要） */
router.get(
  '/overview',
  asyncHandler(async (_req, res) => {
    const [scanHistory, optimizePreview, securityLogs] = await Promise.all([
      getScanHistory(),
      analyzeSystemOptimization(),
      getServerSecurityLogs({ source: 'web_threats', lines: 30 }),
    ]);

    return ok(res, {
      latestScan: scanHistory[0] ?? null,
      scanHistory: scanHistory.slice(0, 10),
      optimizePreview,
      webThreatSummary: securityLogs.webThreatSummary,
      sshSummary: securityLogs.sshSummary,
    });
  }),
);

/** POST /api/admin/security-center/scan — 立即触发全盘木马病毒、进程后门与代码完整性深度扫描 */
router.post(
  '/scan',
  requireAdminRole('superadmin', 'admin'),
  asyncHandler(async (req, res) => {
    const report = await runSecurityScan();

    await prisma.adminAuditLog.create({
      data: {
        adminId: req.adminId!,
        targetType: 'SYSTEM',
        targetId: report.id,
        actionType: 'UPDATE_CONFIG',
        reason: `执行服务器木马病毒与完整性扫描（得分 ${report.score}，检出 ${report.threats.length} 项）`,
        afterJson: JSON.stringify({
          score: report.score,
          status: report.status,
          scannedFiles: report.scannedFiles,
          scannedProcesses: report.scannedProcesses,
          threats: report.threats.length,
        }),
        ip: req.ip || '',
      },
    });

    return ok(res, report, report.summary);
  }),
);

/** POST /api/admin/security-center/baseline/refresh — 发版后重新锁定核心代码 SHA-256 防篡改基线 */
router.post(
  '/baseline/refresh',
  requireAdminRole('superadmin', 'admin'),
  asyncHandler(async (req, res) => {
    const checks = await refreshIntegrityBaseline();

    await prisma.adminAuditLog.create({
      data: {
        adminId: req.adminId!,
        targetType: 'SYSTEM',
        targetId: 'security_integrity_baseline',
        actionType: 'UPDATE_CONFIG',
        reason: `刷新服务器核心代码防篡改 SHA-256 基线（${checks.length} 项）`,
        ip: req.ip || '',
      },
    });

    return ok(res, { integrityChecks: checks }, '核心代码防篡改基线已重新锁定');
  }),
);

/** GET /api/admin/security-center/optimize/preview — 预览系统优化项与安全可释放空间（零误删边界） */
router.get(
  '/optimize/preview',
  asyncHandler(async (_req, res) => {
    const preview = await analyzeSystemOptimization();
    return ok(res, preview);
  }),
);

const cleanBodySchema = z.object({
  targets: z
    .array(z.enum(['npm_cache', 'pm2_logs', 'tmp_files', 'orphan_uploads', 'db_vacuum_cleanup']))
    .min(1, '请至少勾选一项清理优化目标'),
});

/** POST /api/admin/security-center/optimize/clean — 执行所选白名单垃圾清理与 PostgreSQL 在线优化 */
router.post(
  '/optimize/clean',
  requireAdminRole('superadmin', 'admin'),
  asyncHandler(async (req, res) => {
    const { targets } = cleanBodySchema.parse(req.body ?? {});
    const result = await executeSystemCleanup(targets);

    await prisma.adminAuditLog.create({
      data: {
        adminId: req.adminId!,
        targetType: 'SYSTEM',
        targetId: 'system_optimizer',
        actionType: 'UPDATE_CONFIG',
        reason: `执行服务器系统优化与垃圾清理（释放 ${result.totalFreedMb} MB，目标：${targets.join(',')}）`,
        afterJson: JSON.stringify(result),
        ip: req.ip || '',
      },
    });

    return ok(res, result, `系统优化完成，共安全释放 ${result.totalFreedMb} MB 空间`);
  }),
);

const LOG_SRC_ENUM = z.enum(['web_threats', 'auth', 'fail2ban', 'nginx_error', 'admin_audit']);

/** GET /api/admin/security-center/logs — 服务器安全日志全景（Web 攻击探测/SSH/Fail2Ban/Nginx/审计） */
router.get(
  '/logs',
  asyncHandler(async (req, res) => {
    const source = LOG_SRC_ENUM.parse(req.query.source || 'web_threats');
    const lines = Math.min(300, Math.max(10, Number(req.query.lines || 100) || 100));
    const keyword = typeof req.query.keyword === 'string' ? req.query.keyword.slice(0, 80) : '';
    const rawLevel = typeof req.query.level === 'string' ? req.query.level.toUpperCase() : 'ALL';
    const level: 'ALL' | 'ERROR' | 'WARN' = rawLevel === 'ERROR' || rawLevel === 'WARN' ? rawLevel : 'ALL';

    const data = await getServerSecurityLogs({ source, lines, keyword, level });
    return ok(res, data);
  }),
);

export default router;
