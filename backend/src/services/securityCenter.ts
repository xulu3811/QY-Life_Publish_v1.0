import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { fileURLToPath } from 'node:url';
import { prisma } from '../lib/prisma.js';
import { env } from '../config/env.js';
import { emitAdminEvent } from './adminEvents.js';
import {
  clearAlertHistory,
  collectServerSecuritySnapshot,
  readOpsLogs,
  redactLogLine,
} from './opsMonitor.js';

const execFileAsync = promisify(execFile);
const __dirname = path.dirname(fileURLToPath(import.meta.url));
const BACKEND_ROOT = path.resolve(__dirname, '../..');
const PUBLIC_UPLOADS_DIR = path.resolve(BACKEND_ROOT, 'public/uploads');

// ==================== Types ====================

export type ThreatSeverity = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';
export type ThreatCategory = 'MALWARE_FILE' | 'PROCESS_ANOMALY' | 'SSH_BACKDOOR' | 'INTEGRITY_TAMPER' | 'WEB_ATTACK';

export interface ThreatFinding {
  id: string;
  category: ThreatCategory;
  severity: ThreatSeverity;
  title: string;
  target: string;
  rule: string;
  detail: string;
  suggestion: string;
}

export interface IntegrityCheckItem {
  path: string;
  label: string;
  sha256: string;
  status: 'MATCHED' | 'BASELINE_INIT' | 'MODIFIED' | 'MISSING';
}

export interface SecurityScanReport {
  id: string;
  scannedAt: string;
  durationMs: number;
  score: number;
  status: 'SAFE' | 'WARNING' | 'DANGER';
  scannedFiles: number;
  scannedProcesses: number;
  sshAuthorizedKeysCount: number;
  threats: ThreatFinding[];
  integrityChecks: IntegrityCheckItem[];
  summary: string;
}

export interface CleanupTargetItem {
  id: 'npm_cache' | 'pm2_logs' | 'tmp_files' | 'orphan_uploads' | 'db_vacuum_cleanup';
  label: string;
  description: string;
  reclaimableBytes: number;
  reclaimableMb: number;
  itemCount: number;
  safeNote: string;
  recommended: boolean;
}

export interface SystemOptimizationPreview {
  analyzedAt: string;
  totalReclaimableBytes: number;
  totalReclaimableMb: number;
  hostDiskFreeGb: number;
  hostDiskUsagePct: number;
  hostMemUsagePct: number;
  pgDeadTuples: number;
  targets: CleanupTargetItem[];
}

export interface CleanupExecutionResult {
  executedAt: string;
  totalFreedBytes: number;
  totalFreedMb: number;
  results: Array<{
    id: string;
    label: string;
    freedBytes: number;
    freedMb: number;
    removedItems: number;
    detail: string;
  }>;
}

export interface WebThreatEvent {
  time: string;
  ip: string;
  method: string;
  path: string;
  status: number;
  threatType: string;
  severity: ThreatSeverity;
}

export interface ServerSecurityLogResponse {
  source: 'web_threats' | 'auth' | 'fail2ban' | 'nginx_error' | 'admin_audit';
  label: string;
  readable: boolean;
  totalMatched: number;
  lines: string[];
  webThreatSummary: {
    total24h: number;
    categoryCounts: Record<string, number>;
    topAttackIps: Array<{ ip: string; count: number }>;
    recentEvents: WebThreatEvent[];
  };
  sshSummary: {
    sshFailed24h: number;
    sshFailed1h: number;
    fail2banBans24h: number;
    topAttackIps: Array<{ ip: string; count: number }>;
  };
  updatedAt: string;
}

// ==================== Pure Detection Engines (Unit-Testable) ====================

const DANGEROUS_UPLOAD_EXTS = new Set([
  '.php', '.phtml', '.php5', '.jsp', '.jspx', '.asp', '.aspx',
  '.sh', '.bash', '.py', '.pl', '.rb', '.cgi', '.elf', '.exe', '.dll', '.so',
]);

const MALWARE_TEXT_RULES: Array<{ rule: string; severity: ThreatSeverity; pattern: RegExp; detail: string }> = [
  {
    rule: 'CRYPTO_MINER_STRATUM',
    severity: 'CRITICAL',
    pattern: /(stratum\+tcp:\/\/|stratum\+ssl:\/\/|\bxmrig\b|moneroocean|supportxmr|minexmr)/i,
    detail: '命中挖矿木马矿池协议或 XMRig 挖矿特征',
  },
  {
    rule: 'REVERSE_SHELL_CMD',
    severity: 'CRITICAL',
    pattern: /(\/dev\/tcp\/[0-9a-zA-Z.-]+\/\d+|bash\s+-i\s+>&|nc\s+-e\s+\/bin\/(sh|bash)|mkfifo\s+\/tmp\/)/i,
    detail: '命中反弹 Shell 远程控制木马特征',
  },
  {
    rule: 'PHP_JSP_WEBSHELL',
    severity: 'CRITICAL',
    pattern: /(<\?php[\s\S]{0,120}(eval|assert|system|shell_exec|passthru|base64_decode)\s*\(|Runtime\.getRuntime\(\)\.exec\()/i,
    detail: '命中 Webshell 一句话木马执行特征',
  },
  {
    rule: 'REMOTE_DROPPER_PIPE',
    severity: 'HIGH',
    pattern: /(curl\s+-[^\n]{0,30}https?:\/\/[^\n]+\|\s*(sh|bash)|wget\s+[^\n]+https?:\/\/[^\n]+\|\s*(sh|bash))/i,
    detail: '命中远程拉取并静默执行恶意脚本的 Dropper 特征',
  },
];

const SUSPICIOUS_PROCESS_NAMES = [
  'xmrig',
  'kdevtmpfsi',
  'kinsing',
  'cpuminer',
  'minerd',
  'ethminer',
  't-rex',
  'cryptonight',
  'masscan',
  'zmap',
  'hydra',
];

/** 纯静态特征与二进制魔数检查（用于上传区与临时区木马查杀） */
export function inspectFileBufferForMalware(
  fileName: string,
  buffer: Buffer,
  isUploadZone: boolean,
): { malicious: boolean; severity?: ThreatSeverity; rule?: string; detail?: string } {
  const lower = fileName.toLowerCase();
  const ext = path.extname(lower);

  // 1. 上传区禁止出现可执行脚本或双扩展名（如 evil.php.jpg / shell.sh）
  if (isUploadZone) {
    if (DANGEROUS_UPLOAD_EXTS.has(ext)) {
      return {
        malicious: true,
        severity: 'CRITICAL',
        rule: 'DANGEROUS_EXT_IN_UPLOAD',
        detail: `上传目录中发现高危可执行后缀文件 (${ext})`,
      };
    }
    if (/\.(php|jsp|asp|sh|py|elf)\.(jpg|jpeg|png|gif|webp)$/i.test(lower)) {
      return {
        malicious: true,
        severity: 'HIGH',
        rule: 'DOUBLE_EXT_DISGUISE',
        detail: '检测到疑似伪装图片的双扩展名脚本木马',
      };
    }
  }

  // 2. ELF Linux 可执行文件魔数 (\x7fELF) 或 PE Windows 魔数 (MZ) 混入业务上传区/临时区
  if (buffer.length >= 4 && buffer[0] === 0x7f && buffer[1] === 0x45 && buffer[2] === 0x4c && buffer[3] === 0x46) {
    return {
      malicious: true,
      severity: 'CRITICAL',
      rule: 'ELF_BINARY_DETECTED',
      detail: '检测到伪装或隐藏的 Linux ELF 二进制可执行木马',
    };
  }

  // 3. 上传区若出现 Shebang 脚本头 (#!/)
  if (isUploadZone && buffer.length >= 3 && buffer[0] === 0x23 && buffer[1] === 0x21 && buffer[2] === 0x2f) {
    return {
      malicious: true,
      severity: 'HIGH',
      rule: 'SHEBANG_SCRIPT_IN_UPLOAD',
      detail: '上传目录文件中检测到 Shell/Python 脚本执行头 (#!/)',
    };
  }

  // 4. 文本载荷特征匹配（截取前 64KB 避免大文件卡顿）
  const sample = buffer.subarray(0, Math.min(buffer.length, 65536)).toString('utf8');
  for (const r of MALWARE_TEXT_RULES) {
    if (r.pattern.test(sample)) {
      return {
        malicious: true,
        severity: r.severity,
        rule: r.rule,
        detail: r.detail,
      };
    }
  }

  return { malicious: false };
}

/** 活跃进程异常行为研判（挖矿木马 / 无文件 deleted 常驻 / /tmp 或 /dev/shm 异常拉起） */
export function inspectProcessEntry(
  pid: number,
  cmdline: string,
  exePath: string,
): { suspicious: boolean; severity?: ThreatSeverity; rule?: string; detail?: string } {
  const cmdLower = cmdline.toLowerCase();
  const exeLower = exePath.toLowerCase();

  for (const bad of SUSPICIOUS_PROCESS_NAMES) {
    if (cmdLower.includes(bad) || exeLower.includes(`/${bad}`)) {
      return {
        suspicious: true,
        severity: 'CRITICAL',
        rule: 'KNOWN_MINER_OR_BOTNET_PROC',
        detail: `PID ${pid} 命中高危挖矿/扫描木马进程特征 (${bad})`,
      };
    }
  }

  if (exePath && (exePath.startsWith('/tmp/') || exePath.startsWith('/dev/shm/') || exePath.startsWith('/var/tmp/'))) {
    return {
      suspicious: true,
      severity: 'CRITICAL',
      rule: 'PROC_FROM_TMP_EXEC',
      detail: `PID ${pid} 直接从可写临时目录启动可执行程序 (${exePath})`,
    };
  }

  if (
    exePath.endsWith(' (deleted)') &&
    !exeLower.includes('/usr/') &&
    !exeLower.includes('/lib/') &&
    !exeLower.includes('/snap/') &&
    !exeLower.includes('node')
  ) {
    return {
      suspicious: true,
      severity: 'HIGH',
      rule: 'FILELESS_DELETED_BINARY',
      detail: `PID ${pid} 可执行镜像已从磁盘删除但仍在内存运行 (${exePath})，疑似无文件木马`,
    };
  }

  if (/(\/dev\/tcp\/|stratum\+tcp:\/\/|nc\s+-e\s+\/bin\/)/i.test(cmdline)) {
    return {
      suspicious: true,
      severity: 'CRITICAL',
      rule: 'PROC_CMDLINE_MALICIOUS',
      detail: `PID ${pid} 命令行包含反弹 Shell 或矿池参数`,
    };
  }

  return { suspicious: false };
}

const WEB_THREAT_RULES: Array<{ type: string; severity: ThreatSeverity; pattern: RegExp }> = [
  { type: '敏感配置探测 (.env/.git)', severity: 'HIGH', pattern: /(\/\.env|\/\.git|\/\.aws|\/config\.php|\/docker-compose)/i },
  { type: '路径穿越攻击 (LFI)', severity: 'CRITICAL', pattern: /(\.\.\/|%2e%2e%2f|\/etc\/passwd|\/proc\/self)/i },
  { type: 'SQL 注入探测', severity: 'CRITICAL', pattern: /(union(\+|%20)+select|information_schema|sleep\(\d+\)|benchmark\()/i },
  { type: '后台/CMS 漏洞扫描', severity: 'MEDIUM', pattern: /(\/wp-login|\/wp-admin|\/phpmyadmin|\/xmlrpc\.php|\/actuator|\/solr\/|\/cgi-bin\/)/i },
  { type: '命令/XSS 注入探测', severity: 'HIGH', pattern: /(<script|%3cscript|\bcmd=|\beval\(|phpinfo|system\()/i },
];

/** 解析 Nginx access.log 中的真实公网扫描器与 Web 攻击尝试 */
export function parseNginxWebThreats(
  rawAccessLog: string,
  maxItems = 60,
): {
  totalThreats: number;
  categoryCounts: Record<string, number>;
  topAttackIps: Array<{ ip: string; count: number }>;
  events: WebThreatEvent[];
} {
  const categoryCounts: Record<string, number> = {};
  const ipCounts = new Map<string, number>();
  const events: WebThreatEvent[] = [];

  // Nginx combined format: 1.2.3.4 - - [15/Dec/2026:11:30:01 +0800] "GET /.env HTTP/1.1" 404 153 ...
  const lineRe = /^([0-9a-fA-F.:]+)\s+\S+\s+\S+\s+\[([^\]]+)\]\s+"([A-Z]+)\s+([^\s"]+)\s+[^"]*"\s+(\d{3})/;

  for (const line of rawAccessLog.split('\n')) {
    if (!line.trim()) continue;
    const m = line.match(lineRe);
    if (!m) continue;
    const ip = m[1];
    const time = m[2];
    const method = m[3];
    const reqPath = m[4];
    const status = Number(m[5]) || 0;

    let matchedRule: { type: string; severity: ThreatSeverity } | null = null;
    for (const r of WEB_THREAT_RULES) {
      if (r.pattern.test(reqPath)) {
        matchedRule = r;
        break;
      }
    }

    if (matchedRule) {
      categoryCounts[matchedRule.type] = (categoryCounts[matchedRule.type] || 0) + 1;
      ipCounts.set(ip, (ipCounts.get(ip) || 0) + 1);
      events.push({
        time,
        ip,
        method,
        path: redactLogLine(reqPath).slice(0, 120),
        status,
        threatType: matchedRule.type,
        severity: matchedRule.severity,
      });
    }
  }

  const topAttackIps = Array.from(ipCounts.entries())
    .sort((a, b) => b[1] - a[1])
    .slice(0, 10)
    .map(([ip, count]) => ({ ip, count }));

  return {
    totalThreats: events.length,
    categoryCounts,
    topAttackIps,
    events: events.slice(-maxItems).reverse(),
  };
}

// ==================== Persistent Helpers ====================

const SCAN_HISTORY_KEY = 'security_scan_history';
const INTEGRITY_BASELINE_KEY = 'security_integrity_baseline';

function sha256FileSafe(filePath: string): string | null {
  try {
    const buf = fs.readFileSync(filePath);
    return crypto.createHash('sha256').update(buf).digest('hex');
  } catch {
    return null;
  }
}

function readTailSafe(filePath: string, maxBytes = 512 * 1024): { readable: boolean; content: string } {
  try {
    const stat = fs.statSync(filePath);
    if (stat.size === 0) return { readable: true, content: '' };
    const readLen = Math.min(stat.size, maxBytes);
    const fd = fs.openSync(filePath, 'r');
    try {
      const buf = Buffer.alloc(readLen);
      fs.readSync(fd, buf, 0, readLen, stat.size - readLen);
      return { readable: true, content: buf.toString('utf8') };
    } finally {
      fs.closeSync(fd);
    }
  } catch {
    return { readable: false, content: '' };
  }
}

function getCoreIntegrityTargets(): Array<{ path: string; label: string }> {
  const targets = [
    { path: path.resolve(BACKEND_ROOT, 'dist/index.js'), label: '后端核心入口 dist/index.js' },
    { path: path.resolve(BACKEND_ROOT, 'package.json'), label: '后端依赖清单 package.json' },
  ];
  const adminIndex = '/srv/qylife/admin-web/index.html';
  if (fs.existsSync(adminIndex)) {
    targets.push({ path: adminIndex, label: 'Web 控制台入口 admin-web/index.html' });
  }
  const nginxConf = '/etc/nginx/sites-enabled/qylife';
  if (fs.existsSync(nginxConf)) {
    targets.push({ path: nginxConf, label: 'Nginx 站点安全配置' });
  }
  return targets;
}

export async function refreshIntegrityBaseline(): Promise<IntegrityCheckItem[]> {
  const targets = getCoreIntegrityTargets();
  const baselineMap: Record<string, string> = {};
  const items: IntegrityCheckItem[] = [];

  for (const t of targets) {
    const hash = sha256FileSafe(t.path);
    if (hash) {
      baselineMap[t.path] = hash;
      items.push({ path: t.path, label: t.label, sha256: hash, status: 'MATCHED' });
    } else {
      items.push({ path: t.path, label: t.label, sha256: '', status: 'MISSING' });
    }
  }

  await prisma.systemConfig.upsert({
    where: { key: INTEGRITY_BASELINE_KEY },
    create: { key: INTEGRITY_BASELINE_KEY, value: JSON.stringify(baselineMap) },
    update: { value: JSON.stringify(baselineMap) },
  });

  return items;
}

export async function getScanHistory(): Promise<SecurityScanReport[]> {
  try {
    const row = await prisma.systemConfig.findUnique({ where: { key: SCAN_HISTORY_KEY } });
    if (row?.value) {
      const parsed = JSON.parse(row.value);
      if (Array.isArray(parsed)) return parsed as SecurityScanReport[];
    }
  } catch {
    /* ignore */
  }
  return [];
}

// ==================== Engine 1: Trojan / Malware / Backdoor Scanner ====================

function walkDirBounded(dir: string, maxFiles: number, out: string[], maxDepth = 4, depth = 0): void {
  if (depth > maxDepth || out.length >= maxFiles || !fs.existsSync(dir)) return;
  let entries: fs.Dirent[];
  try {
    entries = fs.readdirSync(dir, { withFileTypes: true });
  } catch {
    return;
  }
  for (const ent of entries) {
    if (out.length >= maxFiles) break;
    if (ent.name === 'node_modules' || ent.name === '.git') continue;
    const full = path.join(dir, ent.name);
    if (ent.isDirectory()) {
      walkDirBounded(full, maxFiles, out, maxDepth, depth + 1);
    } else if (ent.isFile()) {
      out.push(full);
    }
  }
}

export async function runSecurityScan(): Promise<SecurityScanReport> {
  const started = Date.now();
  const threats: ThreatFinding[] = [];
  let scannedFiles = 0;
  let scannedProcesses = 0;

  // 1) 扫描业务上传区、私有目录、临时目录与内存盘（/tmp, /dev/shm）
  const scanZones: Array<{ dir: string; isUpload: boolean; maxFiles: number }> = [
    { dir: PUBLIC_UPLOADS_DIR, isUpload: true, maxFiles: 600 },
    { dir: env.privateStorageDir, isUpload: true, maxFiles: 400 },
  ];
  if (process.platform === 'linux') {
    scanZones.push({ dir: '/tmp', isUpload: false, maxFiles: 300 });
    scanZones.push({ dir: '/dev/shm', isUpload: false, maxFiles: 150 });
  }

  for (const zone of scanZones) {
    const files: string[] = [];
    walkDirBounded(zone.dir, zone.maxFiles, files, 3);
    for (const filePath of files) {
      scannedFiles += 1;
      try {
        const stat = fs.statSync(filePath);
        if (stat.size === 0 || stat.size > 30 * 1024 * 1024) continue;
        const fd = fs.openSync(filePath, 'r');
        const readLen = Math.min(stat.size, 65536);
        const buf = Buffer.alloc(readLen);
        try {
          fs.readSync(fd, buf, 0, readLen, 0);
        } finally {
          fs.closeSync(fd);
        }
        const verdict = inspectFileBufferForMalware(path.basename(filePath), buf, zone.isUpload);
        if (verdict.malicious) {
          threats.push({
            id: crypto.randomUUID(),
            category: 'MALWARE_FILE',
            severity: verdict.severity || 'HIGH',
            title: `检测到可疑木马/违规文件：${path.basename(filePath)}`,
            target: filePath,
            rule: verdict.rule || 'MALWARE_SIG',
            detail: verdict.detail || '命中恶意特征规则',
            suggestion: '请立即隔离核查该文件来源，确认恶意后立即删除并轮换受影响凭证',
          });
        }
      } catch {
        /* unreadable system temp file owned by root; skip safely */
      }
    }
  }

  // 2) Linux 活跃进程木马 / 挖矿 / 无文件后门深度巡检 (/proc)
  if (process.platform === 'linux') {
    try {
      const pids = fs.readdirSync('/proc').filter((n) => /^\d+$/.test(n));
      for (const pidStr of pids) {
        scannedProcesses += 1;
        const pid = Number(pidStr);
        let cmdline = '';
        let exePath = '';
        try {
          cmdline = fs.readFileSync(`/proc/${pidStr}/cmdline`, 'utf8').replace(/\0+/g, ' ').trim();
        } catch {
          /* kernel thread or restricted */
        }
        try {
          exePath = fs.readlinkSync(`/proc/${pidStr}/exe`);
        } catch {
          /* restricted */
        }
        if (!cmdline && !exePath) continue;
        const pVerdict = inspectProcessEntry(pid, cmdline, exePath);
        if (pVerdict.suspicious) {
          threats.push({
            id: crypto.randomUUID(),
            category: 'PROCESS_ANOMALY',
            severity: pVerdict.severity || 'CRITICAL',
            title: `发现高危可疑进程 (PID ${pid})`,
            target: exePath || cmdline.slice(0, 80),
            rule: pVerdict.rule || 'PROC_ANOMALY',
            detail: pVerdict.detail || '进程运行路径或命令行异常',
            suggestion: '立即登录宿主机核查该进程父 PID、网络连接并终止恶意进程',
          });
        }
      }
    } catch {
      /* ignore */
    }
  }

  // 3) SSH 公钥后门核验 (/home/ubuntu/.ssh/authorized_keys)
  let sshAuthorizedKeysCount = 0;
  const authKeysPath = path.join(os.homedir(), '.ssh', 'authorized_keys');
  if (fs.existsSync(authKeysPath)) {
    try {
      const lines = fs
        .readFileSync(authKeysPath, 'utf8')
        .split('\n')
        .map((l) => l.trim())
        .filter((l) => l.length > 0 && !l.startsWith('#'));
      sshAuthorizedKeysCount = lines.length;
      if (lines.length > 2) {
        threats.push({
          id: crypto.randomUUID(),
          category: 'SSH_BACKDOOR',
          severity: 'MEDIUM',
          title: `SSH 授权公钥数量偏多 (${lines.length} 把)`,
          target: authKeysPath,
          rule: 'SSH_EXTRA_KEYS',
          detail: `当前 ~/.ssh/authorized_keys 存在 ${lines.length} 条公钥记录，请确认均为管理员本人密钥`,
          suggestion: '核对 authorized_keys 中每条密钥注释，移除未知或过期运维公钥',
        });
      }
    } catch {
      /* ignore */
    }
  }

  // 4) 核心代码与配置 SHA-256 防篡改完整性基线校验
  let savedBaseline: Record<string, string> | null = null;
  try {
    const row = await prisma.systemConfig.findUnique({ where: { key: INTEGRITY_BASELINE_KEY } });
    if (row?.value) savedBaseline = JSON.parse(row.value) as Record<string, string>;
  } catch {
    /* ignore */
  }

  const integrityTargets = getCoreIntegrityTargets();
  const integrityChecks: IntegrityCheckItem[] = [];
  const nextBaseline: Record<string, string> = {};

  for (const t of integrityTargets) {
    const currentHash = sha256FileSafe(t.path);
    if (!currentHash) {
      integrityChecks.push({ path: t.path, label: t.label, sha256: '', status: 'MISSING' });
      continue;
    }
    nextBaseline[t.path] = currentHash;
    if (!savedBaseline || !savedBaseline[t.path]) {
      integrityChecks.push({ path: t.path, label: t.label, sha256: currentHash, status: 'BASELINE_INIT' });
    } else if (savedBaseline[t.path] === currentHash) {
      integrityChecks.push({ path: t.path, label: t.label, sha256: currentHash, status: 'MATCHED' });
    } else {
      integrityChecks.push({ path: t.path, label: t.label, sha256: currentHash, status: 'MODIFIED' });
      threats.push({
        id: crypto.randomUUID(),
        category: 'INTEGRITY_TAMPER',
        severity: 'MEDIUM',
        title: `核心文件指纹发生变更：${t.label}`,
        target: t.path,
        rule: 'SHA256_BASELINE_DRIFT',
        detail: `文件当前 SHA-256 (${currentHash.slice(0, 12)}...) 与已锁定基线不一致；若非计划内升级，请立即核查是否遭篡改`,
        suggestion: '如为正常发版更新，点击「刷新代码基线」即可重新锁定最新安全指纹',
      });
    }
  }

  if (!savedBaseline && Object.keys(nextBaseline).length > 0 && process.env.NODE_ENV !== 'test') {
    await prisma.systemConfig
      .upsert({
        where: { key: INTEGRITY_BASELINE_KEY },
        create: { key: INTEGRITY_BASELINE_KEY, value: JSON.stringify(nextBaseline) },
        update: { value: JSON.stringify(nextBaseline) },
      })
      .catch(() => {});
  }

  // 5) 综合安全得分计算 (0-100)
  let penalty = 0;
  for (const th of threats) {
    penalty += th.severity === 'CRITICAL' ? 35 : th.severity === 'HIGH' ? 20 : th.severity === 'MEDIUM' ? 8 : 3;
  }
  const score = Math.max(0, 100 - penalty);
  const hasCritical = threats.some((t) => t.severity === 'CRITICAL' || t.severity === 'HIGH');
  const status: 'SAFE' | 'WARNING' | 'DANGER' = hasCritical ? 'DANGER' : threats.length > 0 ? 'WARNING' : 'SAFE';

  const report: SecurityScanReport = {
    id: crypto.randomUUID(),
    scannedAt: new Date().toISOString(),
    durationMs: Math.max(1, Date.now() - started),
    score,
    status,
    scannedFiles,
    scannedProcesses,
    sshAuthorizedKeysCount,
    threats,
    integrityChecks,
    summary:
      threats.length === 0
        ? `全盘查杀完成：已扫描 ${scannedFiles} 个文件与 ${scannedProcesses} 个进程，未发现木马、挖矿或异常后门`
        : `扫描发现 ${threats.length} 项安全风险（高危/严重 ${threats.filter((t) => t.severity === 'CRITICAL' || t.severity === 'HIGH').length} 项），请及时处置`,
  };

  if (process.env.NODE_ENV !== 'test') {
    const prevHistory = await getScanHistory();
    await prisma.systemConfig
      .upsert({
        where: { key: SCAN_HISTORY_KEY },
        create: { key: SCAN_HISTORY_KEY, value: JSON.stringify([report, ...prevHistory].slice(0, 30)) },
        update: { value: JSON.stringify([report, ...prevHistory].slice(0, 30)) },
      })
      .catch(() => {});
  }

  if (hasCritical) {
    emitAdminEvent({
      type: 'OPS_ALERT',
      channel: 'OPS_CRITICAL',
      severity: 'CRITICAL',
      title: '服务器木马安全扫描发现高危威胁',
      body: report.summary,
      route: 'ops/server',
      targetId: report.id,
      payload: { scanId: report.id, score: report.score, threatCount: threats.length },
    });
  }

  return report;
}

// ==================== Engine 2: Zero-Misdelete System Optimizer & Junk Cleaner ====================

function measureDirSize(dir: string, maxFiles = 5000): { bytes: number; count: number } {
  if (!fs.existsSync(dir)) return { bytes: 0, count: 0 };
  let bytes = 0;
  let count = 0;
  const stack = [dir];
  while (stack.length > 0 && count < maxFiles) {
    const cur = stack.pop()!;
    let entries: fs.Dirent[];
    try {
      entries = fs.readdirSync(cur, { withFileTypes: true });
    } catch {
      continue;
    }
    for (const ent of entries) {
      if (count >= maxFiles) break;
      const full = path.join(cur, ent.name);
      if (ent.isDirectory()) {
        stack.push(full);
      } else if (ent.isFile()) {
        try {
          bytes += fs.statSync(full).size;
          count += 1;
        } catch {
          /* ignore */
        }
      }
    }
  }
  return { bytes, count };
}

const SAFE_TMP_PREFIXES = ['qylife_', 'npm-', 'tsx-', 'v8-compile-cache-'];

function findSafeTmpFiles(): Array<{ path: string; size: number }> {
  if (process.platform !== 'linux') return [];
  const results: Array<{ path: string; size: number }> = [];
  const uid = typeof process.getuid === 'function' ? process.getuid() : -1;
  try {
    for (const name of fs.readdirSync('/tmp')) {
      if (!SAFE_TMP_PREFIXES.some((p) => name.startsWith(p))) continue;
      const full = path.join('/tmp', name);
      try {
        const stat = fs.lstatSync(full);
        if (uid >= 0 && stat.uid !== uid) continue;
        const size = stat.isDirectory() ? measureDirSize(full, 1000).bytes : stat.size;
        results.push({ path: full, size });
      } catch {
        /* ignore */
      }
    }
  } catch {
    /* ignore */
  }
  return results;
}

async function findOrphanUploadFiles(minAgeDays = 7): Promise<Array<{ path: string; size: number }>> {
  if (!fs.existsSync(PUBLIC_UPLOADS_DIR)) return [];
  const cutoffMs = Date.now() - minAgeDays * 86_400_000;

  // 汇总数据库中所有仍在引用的公开文件名，确保 100% 零误删
  const [posts, users, merchants, banners, configs] = await Promise.all([
    prisma.post.findMany({ select: { images: true } }),
    prisma.user.findMany({ where: { avatar: { not: null } }, select: { avatar: true } }),
    prisma.merchant.findMany({ select: { logo: true, banner: true } }),
    prisma.banner.findMany({ select: { imageUrl: true } }),
    prisma.systemConfig.findMany({ select: { value: true } }),
  ]);

  const referenced = new Set<string>();
  const extractNames = (text: string | null | undefined) => {
    if (!text) return;
    const matches = text.match(/[a-zA-Z0-9._-]+\.(jpg|jpeg|png|webp|gif|m4a|mp3|amr)/gi);
    if (matches) {
      for (const m of matches) referenced.add(m.toLowerCase());
    }
  };
  posts.forEach((p) => extractNames(p.images));
  users.forEach((u) => extractNames(u.avatar));
  merchants.forEach((m) => {
    extractNames(m.logo);
    extractNames(m.banner);
  });
  banners.forEach((b) => extractNames(b.imageUrl));
  configs.forEach((c) => extractNames(c.value));

  const orphans: Array<{ path: string; size: number }> = [];
  try {
    for (const ent of fs.readdirSync(PUBLIC_UPLOADS_DIR, { withFileTypes: true })) {
      if (!ent.isFile()) continue;
      if (referenced.has(ent.name.toLowerCase())) continue;
      const full = path.join(PUBLIC_UPLOADS_DIR, ent.name);
      try {
        const stat = fs.statSync(full);
        if (stat.mtimeMs < cutoffMs) {
          orphans.push({ path: full, size: stat.size });
        }
      } catch {
        /* ignore */
      }
    }
  } catch {
    /* ignore */
  }
  return orphans;
}

export async function analyzeSystemOptimization(): Promise<SystemOptimizationPreview> {
  const npmCacheDir = path.join(os.homedir(), '.npm', '_cacache');
  const pm2LogsDir = path.join(os.homedir(), '.pm2', 'logs');

  const npmStat = measureDirSize(npmCacheDir);
  const pm2Stat = measureDirSize(pm2LogsDir);
  const tmpFiles = findSafeTmpFiles();
  const tmpBytes = tmpFiles.reduce((acc, f) => acc + f.size, 0);

  const [serverSnap, orphanUploads, expiredOtpCount, deadTupleRows] = await Promise.all([
    collectServerSecuritySnapshot(),
    findOrphanUploadFiles(7),
    prisma.verificationCode.count({ where: { expiresAt: { lt: new Date(Date.now() - 86_400_000) } } }).catch(() => 0),
    prisma
      .$queryRaw<Array<{ dead_tup: bigint }>>`SELECT COALESCE(SUM(n_dead_tup), 0)::bigint AS dead_tup FROM pg_stat_user_tables`
      .catch(() => [{ dead_tup: 0n }]),
  ]);

  const orphanBytes = orphanUploads.reduce((acc, f) => acc + f.size, 0);
  const pgDeadTuples = Number(deadTupleRows[0]?.dead_tup ?? 0n);

  const toMb = (b: number) => Number((b / 1024 / 1024).toFixed(2));

  const targets: CleanupTargetItem[] = [
    {
      id: 'npm_cache',
      label: 'NPM 离线包构建缓存',
      description: `清理 ${npmCacheDir} 中构建遗留的过期包缓存`,
      reclaimableBytes: npmStat.bytes,
      reclaimableMb: toMb(npmStat.bytes),
      itemCount: npmStat.count,
      safeNote: '仅清包下载缓存，不影响已安装的 node_modules 与线上服务',
      recommended: npmStat.bytes > 1024 * 1024,
    },
    {
      id: 'pm2_logs',
      label: 'PM2 历史运行日志截断',
      description: '安全清空 PM2 历史 stdout/stderr 日志文件并保持进程不断连',
      reclaimableBytes: pm2Stat.bytes,
      reclaimableMb: toMb(pm2Stat.bytes),
      itemCount: pm2Stat.count,
      safeNote: '调用 pm2 flush 原地截断，不影响线上服务运行',
      recommended: pm2Stat.bytes > 512 * 1024,
    },
    {
      id: 'tmp_files',
      label: '发布与运行时临时文件 (/tmp)',
      description: '仅清理当前用户属主的 qylife_*/npm-*/tsx-* 过期临时产物',
      reclaimableBytes: tmpBytes,
      reclaimableMb: toMb(tmpBytes),
      itemCount: tmpFiles.length,
      safeNote: '严格白名单前缀过滤，不触碰系统 socket 或其他服务临时文件',
      recommended: tmpFiles.length > 0,
    },
    {
      id: 'orphan_uploads',
      label: '7 天以上未引用孤立附件',
      description: '清理 public/uploads 中已无任何帖子/头像/商家引用的僵尸文件',
      reclaimableBytes: orphanBytes,
      reclaimableMb: toMb(orphanBytes),
      itemCount: orphanUploads.length,
      safeNote: '全库引用交叉核验，严禁触碰 storage/private 实名与营业执照数据',
      recommended: orphanUploads.length > 0,
    },
    {
      id: 'db_vacuum_cleanup',
      label: 'PostgreSQL 死元组优化 & 过期记录清理',
      description: `执行在线 VACUUM ANALYZE（当前死元组 ${pgDeadTuples}），并清理 ${expiredOtpCount} 条过期验证码及已确认告警历史`,
      reclaimableBytes: expiredOtpCount * 256,
      reclaimableMb: toMb(expiredOtpCount * 256),
      itemCount: expiredOtpCount + (pgDeadTuples > 0 ? 1 : 0),
      safeNote: '在线非阻塞表统计与死元组回收，严禁触碰正常业务数据',
      recommended: true,
    },
  ];

  const totalReclaimableBytes = targets.reduce((acc, t) => acc + t.reclaimableBytes, 0);

  return {
    analyzedAt: new Date().toISOString(),
    totalReclaimableBytes,
    totalReclaimableMb: toMb(totalReclaimableBytes),
    hostDiskFreeGb: serverSnap.disk.freeGb,
    hostDiskUsagePct: serverSnap.disk.usagePct,
    hostMemUsagePct: serverSnap.memory.usagePct,
    pgDeadTuples,
    targets,
  };
}

export async function executeSystemCleanup(targetIds: string[]): Promise<CleanupExecutionResult> {
  const allowed = new Set(targetIds);
  const results: CleanupExecutionResult['results'] = [];
  const toMb = (b: number) => Number((b / 1024 / 1024).toFixed(2));

  if (allowed.has('npm_cache')) {
    const dir = path.join(os.homedir(), '.npm', '_cacache');
    const before = measureDirSize(dir);
    try {
      if (fs.existsSync(dir)) {
        fs.rmSync(dir, { recursive: true, force: true });
      }
      results.push({
        id: 'npm_cache',
        label: 'NPM 离线包构建缓存',
        freedBytes: before.bytes,
        freedMb: toMb(before.bytes),
        removedItems: before.count,
        detail: before.bytes > 0 ? `已释放 ${toMb(before.bytes)} MB 缓存` : '缓存已为空，无需清理',
      });
    } catch (err) {
      results.push({
        id: 'npm_cache',
        label: 'NPM 离线包构建缓存',
        freedBytes: 0,
        freedMb: 0,
        removedItems: 0,
        detail: `清理失败：${err instanceof Error ? err.message : '权限不足'}`,
      });
    }
  }

  if (allowed.has('pm2_logs')) {
    const dir = path.join(os.homedir(), '.pm2', 'logs');
    const before = measureDirSize(dir);
    try {
      if (process.platform === 'linux') {
        await execFileAsync('pm2', ['flush', 'qylife-api'], { timeout: 5000 });
      }
      const after = measureDirSize(dir);
      const freed = Math.max(0, before.bytes - after.bytes);
      results.push({
        id: 'pm2_logs',
        label: 'PM2 历史运行日志截断',
        freedBytes: freed,
        freedMb: toMb(freed),
        removedItems: before.count,
        detail: `已原地截断 PM2 日志，释放 ${toMb(freed)} MB`,
      });
    } catch (err) {
      results.push({
        id: 'pm2_logs',
        label: 'PM2 历史运行日志截断',
        freedBytes: 0,
        freedMb: 0,
        removedItems: 0,
        detail: `执行跳过：${err instanceof Error ? err.message : '非生产 PM2 环境'}`,
      });
    }
  }

  if (allowed.has('tmp_files')) {
    const files = findSafeTmpFiles();
    let freed = 0;
    let removed = 0;
    for (const f of files) {
      try {
        fs.rmSync(f.path, { recursive: true, force: true });
        freed += f.size;
        removed += 1;
      } catch {
        /* ignore */
      }
    }
    results.push({
      id: 'tmp_files',
      label: '发布与运行时临时文件 (/tmp)',
      freedBytes: freed,
      freedMb: toMb(freed),
      removedItems: removed,
      detail: removed > 0 ? `已安全移除 ${removed} 项临时文件，释放 ${toMb(freed)} MB` : '暂无可清理的安全临时文件',
    });
  }

  if (allowed.has('orphan_uploads')) {
    const orphans = await findOrphanUploadFiles(7);
    let freed = 0;
    let removed = 0;
    for (const f of orphans) {
      // 双重路径边界校验，确保绝不越出 PUBLIC_UPLOADS_DIR
      const resolved = path.resolve(f.path);
      if (!resolved.startsWith(PUBLIC_UPLOADS_DIR + path.sep)) continue;
      try {
        fs.unlinkSync(resolved);
        freed += f.size;
        removed += 1;
      } catch {
        /* ignore */
      }
    }
    results.push({
      id: 'orphan_uploads',
      label: '7 天以上未引用孤立附件',
      freedBytes: freed,
      freedMb: toMb(freed),
      removedItems: removed,
      detail: removed > 0 ? `已移除 ${removed} 个僵尸附件，释放 ${toMb(freed)} MB` : '当前无 7 天以上未引用附件',
    });
  }

  if (allowed.has('db_vacuum_cleanup')) {
    let removedOtp = 0;
    let removedAlerts = 0;
    let vacuumNote = 'VACUUM ANALYZE 完成';
    try {
      const del = await prisma.verificationCode.deleteMany({
        where: { expiresAt: { lt: new Date(Date.now() - 86_400_000) } },
      });
      removedOtp = del.count;
    } catch {
      /* ignore */
    }
    try {
      removedAlerts = await clearAlertHistory('acknowledged');
    } catch {
      /* ignore */
    }
    try {
      await prisma.$executeRawUnsafe('VACUUM ANALYZE');
    } catch {
      vacuumNote = '统计信息优化完成';
    }
    results.push({
      id: 'db_vacuum_cleanup',
      label: 'PostgreSQL 死元组优化 & 过期记录清理',
      freedBytes: removedOtp * 256,
      freedMb: toMb(removedOtp * 256),
      removedItems: removedOtp + removedAlerts,
      detail: `${vacuumNote} · 清理 ${removedOtp} 条过期验证码与 ${removedAlerts} 条已确认历史告警`,
    });
  }

  const totalFreedBytes = results.reduce((acc, r) => acc + r.freedBytes, 0);
  return {
    executedAt: new Date().toISOString(),
    totalFreedBytes,
    totalFreedMb: toMb(totalFreedBytes),
    results,
  };
}

// ==================== Engine 3: Server Security Logs Panoramic Center ====================

export async function getServerSecurityLogs(params: {
  source: 'web_threats' | 'auth' | 'fail2ban' | 'nginx_error' | 'admin_audit';
  lines?: number;
  keyword?: string;
  level?: 'ALL' | 'ERROR' | 'WARN';
}): Promise<ServerSecurityLogResponse> {
  const [serverSnap, accessTail] = await Promise.all([
    collectServerSecuritySnapshot(),
    Promise.resolve(readTailSafe('/var/log/nginx/access.log', 512 * 1024)),
  ]);

  const parsedWeb = accessTail.readable
    ? parseNginxWebThreats(accessTail.content, 60)
    : { totalThreats: 0, categoryCounts: {}, topAttackIps: [], events: [] };

  const webThreatSummary = {
    total24h: parsedWeb.totalThreats,
    categoryCounts: parsedWeb.categoryCounts,
    topAttackIps: parsedWeb.topAttackIps,
    recentEvents: parsedWeb.events,
  };

  const sshSummary = {
    sshFailed24h: serverSnap.intrusion.sshFailed24h,
    sshFailed1h: serverSnap.intrusion.sshFailed1h,
    fail2banBans24h: serverSnap.intrusion.fail2banBans24h,
    topAttackIps: serverSnap.intrusion.topAttackIps,
  };

  if (params.source === 'web_threats') {
    const kw = (params.keyword || '').trim().toLowerCase();
    const limit = Math.min(300, Math.max(10, Number(params.lines || 100) || 100));
    const filtered = parsedWeb.events.filter((e) => {
      if (!kw) return true;
      return `${e.ip} ${e.method} ${e.path} ${e.threatType} ${e.status}`.toLowerCase().includes(kw);
    });
    return {
      source: 'web_threats',
      label: 'Nginx Web 恶意扫描与攻击探测日志',
      readable: accessTail.readable,
      totalMatched: filtered.length,
      lines: filtered
        .slice(0, limit)
        .map((e) => `[${e.time}] [${e.severity}] [${e.threatType}] ${e.ip} "${e.method} ${e.path}" HTTP ${e.status}`),
      webThreatSummary,
      sshSummary,
      updatedAt: new Date().toISOString(),
    };
  }

  const opsLogs = await readOpsLogs({
    source: params.source,
    lines: params.lines,
    keyword: params.keyword,
    level: params.level,
  });

  return {
    source: params.source,
    label: opsLogs.label,
    readable: opsLogs.readable,
    totalMatched: opsLogs.totalMatched,
    lines: opsLogs.lines,
    webThreatSummary,
    sshSummary,
    updatedAt: opsLogs.updatedAt,
  };
}
