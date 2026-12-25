import { useCallback, useEffect, useState } from 'react';
import {
  Activity,
  Database,
  Server,
  ShieldCheck,
  Wifi,
  Gauge,
  AlertTriangle,
  RefreshCw,
  Download,
  Sliders,
  CheckCircle2,
  Terminal,
  RotateCcw,
  Trash2,
} from 'lucide-react';
import api from '../utils/axios';

interface OpsAlertItem {
  id: string;
  key: string;
  category: 'SERVER' | 'SERVICE';
  severity: 'CRITICAL' | 'WARNING';
  title: string;
  detail: string;
  metricValue: string;
  threshold: string;
  triggeredAt: string;
  acknowledged?: boolean;
  acknowledgedBy?: string | null;
}

interface ServiceStatusSnapshot {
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
    counts: { users: number; posts: number; orders: number; messages: number };
    error?: string;
  };
  redis: {
    available: boolean;
    latencyMs: number | null;
    usedMemoryHuman: string;
    connectedClients: number;
    dbSize: number;
    keyspaceHits: number;
    keyspaceMisses: number;
    version: string;
  };
  nginx: {
    active: boolean;
    status: string;
    tls: { available: boolean; subject: string; issuer: string; san: string; validFrom: string; validTo: string; daysRemaining: number | null };
  };
  realtime: { onlineUsers: number; onlineAdmins: number; totalSockets: number };
  http: {
    totalRequests: number;
    window15mRequests: number;
    window15m2xx: number;
    window15m4xx: number;
    window15m5xx: number;
    error5xxRatePct: number;
    avgLatencyMs: number;
    p95LatencyMs: number;
    recentSlowCount: number;
  };
  runtimeConfig: { paymentMode: string; aiModerationEnabled: boolean; nodeEnv: string };
}

interface ServiceAlertRules {
  dbLatencyWarnMs: number;
  api5xxRateWarnPct: number;
  heapUsageWarnPct: number;
  eventLoopLagWarnMs: number;
  pm2RestartsWarn: number;
  alertOnRedisDown: boolean;
}

interface StructuredApiError {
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

interface LogResponse {
  source: string;
  label: string;
  readable: boolean;
  totalMatched: number;
  entries: StructuredApiError[];
  lines: string[];
  updatedAt: string;
}

function formatDuration(sec: number): string {
  const d = Math.floor(sec / 86400);
  const h = Math.floor((sec % 86400) / 3600);
  const m = Math.floor((sec % 3600) / 60);
  const s = sec % 60;
  if (d > 0) return `${d}天 ${h}小时 ${m}分`;
  if (h > 0) return `${h}小时 ${m}分`;
  return `${m}分 ${s}秒`;
}

export default function ServiceStatusMonitor() {
  const [tab, setTab] = useState<'probes' | 'alerts' | 'logs'>('probes');
  const [snap, setSnap] = useState<ServiceStatusSnapshot | null>(null);
  const [alerts, setAlerts] = useState<OpsAlertItem[]>([]);
  const [history, setHistory] = useState<OpsAlertItem[]>([]);
  const [rules, setRules] = useState<ServiceAlertRules | null>(null);
  const [loading, setLoading] = useState(true);
  const [refreshSec, setRefreshSec] = useState<number>(10);
  const [savingRules, setSavingRules] = useState(false);
  const [resettingPm2, setResettingPm2] = useState(false);
  const [toast, setToast] = useState('');

  const notifyAlertsUpdated = () => {
    window.dispatchEvent(new Event('ops-alerts-updated'));
  };

  // Log viewer state
  const [logSource, setLogSource] = useState<'api_errors' | 'pm2_out' | 'pm2_error' | 'nginx_error'>('api_errors');
  const [logKeyword, setLogKeyword] = useState('');
  const [logLevel, setLogLevel] = useState<'ALL' | 'ERROR' | 'WARN'>('ALL');
  const [logLines, setLogLines] = useState(100);
  const [logData, setLogData] = useState<LogResponse | null>(null);
  const [loadingLogs, setLoadingLogs] = useState(false);

  const showToast = (msg: string) => {
    setToast(msg);
    setTimeout(() => setToast(''), 3500);
  };

  const fetchStatus = useCallback(async () => {
    try {
      const res = await api.get('/admin/ops/service-status');
      const d = res.data.data;
      setSnap(d.snapshot);
      setAlerts(d.alerts || []);
      setHistory(d.history || []);
      setRules((prev) => prev || d.rules);
    } catch (err) {
      console.error('Load service status failed:', err);
    } finally {
      setLoading(false);
    }
  }, []);

  const fetchLogs = useCallback(async () => {
    setLoadingLogs(true);
    try {
      const res = await api.get('/admin/ops/logs', {
        params: { source: logSource, lines: logLines, keyword: logKeyword, level: logLevel },
      });
      setLogData(res.data.data);
    } catch (err) {
      console.error('Load service logs failed:', err);
    } finally {
      setLoadingLogs(false);
    }
  }, [logSource, logLines, logKeyword, logLevel]);

  useEffect(() => {
    fetchStatus();
  }, [fetchStatus]);

  useEffect(() => {
    if (tab === 'logs') fetchLogs();
  }, [tab, fetchLogs]);

  useEffect(() => {
    if (refreshSec <= 0) return;
    const t = setInterval(() => {
      fetchStatus();
      if (tab === 'logs') fetchLogs();
    }, refreshSec * 1000);
    return () => clearInterval(t);
  }, [refreshSec, tab, fetchStatus, fetchLogs]);

  const handleSaveRules = async () => {
    if (!rules) return;
    setSavingRules(true);
    try {
      const res = await api.put('/admin/ops/rules', rules);
      setRules(res.data.data);
      showToast('程序服务故障预警阈值已保存生效');
      fetchStatus();
      notifyAlertsUpdated();
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : '保存阈值失败');
    } finally {
      setSavingRules(false);
    }
  };

  const handleAck = async (id: string) => {
    try {
      await api.post(`/admin/ops/alerts/${encodeURIComponent(id)}/ack`);
      showToast('故障告警已标记已处理');
      fetchStatus();
      notifyAlertsUpdated();
    } catch {
      showToast('操作失败');
    }
  };

  const handleAckAll = async () => {
    try {
      const res = await api.post('/admin/ops/alerts/ack-all');
      showToast(res.data.message || '已全部确认');
      fetchStatus();
      notifyAlertsUpdated();
    } catch {
      showToast('批量确认失败');
    }
  };

  const handleResetPm2 = async () => {
    setResettingPm2(true);
    try {
      const res = await api.post('/admin/ops/pm2/reset');
      showToast(res.data.message || 'PM2 进程重启计数器已归零');
      await fetchStatus();
      notifyAlertsUpdated();
    } catch {
      showToast('重置 PM2 计数器失败');
    } finally {
      setResettingPm2(false);
    }
  };

  const handleClearHistory = async (scope: 'acknowledged' | 'all') => {
    try {
      const res = await api.delete('/admin/ops/alerts/history', {
        params: { scope, category: 'SERVICE' },
      });
      showToast(res.data.message || '历史预警已清理');
      await fetchStatus();
      notifyAlertsUpdated();
    } catch {
      showToast('清理历史预警失败');
    }
  };

  const exportLogs = () => {
    if (!logData?.lines?.length) return;
    const blob = new Blob([logData.lines.join('\n')], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `qylife-${logSource}-${new Date().toISOString().slice(0, 19).replace(/:/g, '-')}.log`;
    a.click();
    URL.revokeObjectURL(url);
  };

  if (loading && !snap) {
    return <div className="md-card text-muted">正在探活后端 API、PostgreSQL、Redis 与 Nginx 服务状态...</div>;
  }

  const allHealthy =
    snap &&
    snap.postgres.available &&
    snap.redis.available &&
    (snap.nginx.active || snap.nginx.status === 'dev-local') &&
    alerts.length === 0;

  const redisHitRate =
    snap && snap.redis.keyspaceHits + snap.redis.keyspaceMisses > 0
      ? ((snap.redis.keyspaceHits / (snap.redis.keyspaceHits + snap.redis.keyspaceMisses)) * 100).toFixed(1)
      : '100.0';

  return (
    <div className="flex-col gap-5">
      {/* Top Toolbar */}
      <div className="md-card flex items-center justify-between flex-wrap gap-3" style={{ padding: '14px 20px' }}>
        <div className="flex items-center gap-3 flex-wrap">
          <Activity size={20} color="var(--g-blue)" />
          <strong>程序与依赖服务实时探活</strong>
          <span className={`md-pill ${allHealthy ? 'md-pill-green' : 'md-pill-red'}`}>
            {allHealthy ? '全部核心服务健康' : `发现 ${alerts.length} 项服务故障预警`}
          </span>
          <span className="text-muted font-mono" style={{ fontSize: 12 }}>
            采样时间：{snap?.collectedAt.replace('T', ' ').slice(0, 19)}
          </span>
        </div>
        <div className="flex items-center gap-2">
          <select
            className="md-select"
            style={{ padding: '6px 10px', fontSize: 12 }}
            value={refreshSec}
            onChange={(e) => setRefreshSec(Number(e.target.value))}
          >
            <option value={0}>手动刷新</option>
            <option value={5}>每 5 秒探活</option>
            <option value={10}>每 10 秒探活</option>
            <option value={30}>每 30 秒探活</option>
          </select>
          <button
            className="md-btn md-btn-tonal md-btn-sm"
            onClick={() => {
              fetchStatus();
              if (tab === 'logs') fetchLogs();
            }}
          >
            <RefreshCw size={14} /> 立即探活
          </button>
        </div>
      </div>

      {toast && (
        <div className="md-card" style={{ background: 'var(--g-green-light)', color: 'var(--g-green)', padding: '10px 16px', borderColor: 'var(--g-green)' }}>
          {toast}
        </div>
      )}

      {/* Active Service Fault Banner */}
      {alerts.length > 0 && (
        <div className="md-card flex-col gap-3" style={{ borderColor: 'var(--g-red)', background: '#FFF8F7' }}>
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-2" style={{ color: 'var(--g-red)', fontWeight: 700 }}>
              <AlertTriangle size={18} />
              <span>程序服务故障预警（{alerts.length} 条）</span>
            </div>
            <div className="flex items-center gap-2 flex-wrap">
              <button
                className="md-btn md-btn-outline md-btn-sm"
                onClick={() => {
                  setLogSource('pm2_error');
                  setTab('logs');
                }}
              >
                <Terminal size={14} /> 查看 PM2 错误日志
              </button>
              {alerts.some((a) => a.key === 'service_pm2_restarts') && (
                <button
                  className="md-btn md-btn-tonal md-btn-sm"
                  disabled={resettingPm2}
                  onClick={handleResetPm2}
                >
                  <RotateCcw size={14} /> {resettingPm2 ? '重置中...' : '一键重置 PM2 计数'}
                </button>
              )}
              <button className="md-btn md-btn-outline md-btn-sm" onClick={() => setTab('alerts')}>
                配置阈值与处理
              </button>
            </div>
          </div>
          {alerts.map((a) => (
            <div
              key={a.id}
              className="flex items-center justify-between flex-wrap gap-2"
              style={{ background: '#fff', padding: '10px 14px', borderRadius: 10, border: '1px solid #F6D5D3' }}
            >
              <div>
                <span className={`md-pill ${a.severity === 'CRITICAL' ? 'md-pill-red' : 'md-pill-yellow'}`} style={{ marginRight: 8 }}>
                  {a.severity === 'CRITICAL' ? '严重故障' : '服务警告'}
                </span>
                <strong>{a.title}</strong>
                <div className="text-muted" style={{ marginTop: 4 }}>{a.detail}</div>
              </div>
              <span className="font-mono text-muted" style={{ fontSize: 12 }}>
                当前 {a.metricValue}（阈值 {a.threshold}）
              </span>
            </div>
          ))}
        </div>
      )}

      {/* Sub Tabs */}
      <div className="md-tabs" style={{ marginBottom: 0 }}>
        <button className={`md-tab ${tab === 'probes' ? 'active' : ''}`} onClick={() => setTab('probes')}>
          核心服务探活矩阵
        </button>
        <button className={`md-tab ${tab === 'alerts' ? 'active' : ''}`} onClick={() => setTab('alerts')}>
          服务故障预警 ({alerts.length})
        </button>
        <button className={`md-tab ${tab === 'logs' ? 'active' : ''}`} onClick={() => setTab('logs')}>
          程序与异常日志中心
        </button>
      </div>

      {/* TAB 1: 6 Core Service Probe Cards */}
      {tab === 'probes' && snap && (
        <div className="md-grid md-grid-3">
          {/* 1. Node.js API & PM2 */}
          <div className="md-card flex-col gap-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Server size={18} color="var(--g-blue)" />
                <h3 style={{ fontSize: 15 }}>qylife-api (Node.js)</h3>
              </div>
              <span className="md-pill md-pill-green">运行中 (PID {snap.api.pid})</span>
            </div>
            <div className="flex-col gap-2" style={{ fontSize: 13 }}>
              <div className="flex justify-between"><span className="text-muted">Node 版本 / 时长</span><strong className="font-mono">{snap.api.nodeVersion} · {formatDuration(snap.api.uptimeSeconds)}</strong></div>
              <div className="flex justify-between">
                <span className="text-muted">V8 堆内存 / 上限</span>
                <strong>已用 {snap.api.heapUsedMb} / 上限 {snap.api.heapLimitMb} MB ({snap.api.heapUsagePct}%)</strong>
              </div>
              <div className="text-muted" style={{ fontSize: 11, marginTop: -4 }}>
                RSS {snap.api.rssMb} MB · 已分配堆页 {snap.api.heapTotalMb} MB
              </div>
              <div className="md-progress-track">
                <div className="md-progress-fill" style={{ width: `${Math.min(100, snap.api.heapUsagePct)}%`, background: snap.api.heapUsagePct >= 85 ? 'var(--g-red)' : 'var(--g-blue)' }} />
              </div>
              <div className="flex justify-between"><span className="text-muted">事件循环延迟</span><strong className="font-mono">{snap.api.eventLoopLagMs} ms</strong></div>
              <div className="flex justify-between items-center gap-2">
                <span className="text-muted">PM2 状态 / 重启</span>
                <div className="flex items-center gap-2">
                  <strong>
                    {snap.api.pm2.status} · 异常崩溃 {snap.api.pm2.unstableRestarts} 次
                  </strong>
                  {(snap.api.pm2.restarts > 0 || snap.api.pm2.unstableRestarts > 0) && (
                    <button
                      className="md-btn md-btn-outline md-btn-sm"
                      style={{ padding: '2px 8px', fontSize: 11 }}
                      disabled={resettingPm2}
                      onClick={handleResetPm2}
                    >
                      <RotateCcw size={11} /> {resettingPm2 ? '重置中' : '重置计数'}
                    </button>
                  )}
                </div>
              </div>
              <div className="text-muted" style={{ fontSize: 11, marginTop: -4 }}>
                累计发版/重启 {snap.api.pm2.restarts} 次{snap.api.pm2.exitCode !== null ? ` · 最近退出码 ${snap.api.pm2.exitCode}` : ''}
              </div>
              <div className="text-muted font-mono" style={{ fontSize: 11, wordBreak: 'break-all' }}>
                入口：{snap.api.pm2.execPath}
              </div>
            </div>
          </div>

          {/* 2. PostgreSQL 18 */}
          <div className="md-card flex-col gap-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Database size={18} color="var(--g-green)" />
                <h3 style={{ fontSize: 15 }}>PostgreSQL 18</h3>
              </div>
              <span className={`md-pill ${snap.postgres.available ? 'md-pill-green' : 'md-pill-red'}`}>
                {snap.postgres.available ? `在线 (${snap.postgres.latencyMs}ms)` : '连接中断'}
              </span>
            </div>
            <div className="flex-col gap-2" style={{ fontSize: 13 }}>
              <div className="flex justify-between"><span className="text-muted">探活延迟 (SELECT 1)</span><strong className="font-mono">{snap.postgres.latencyMs ?? '-'} ms</strong></div>
              <div className="flex justify-between"><span className="text-muted">数据库体积 / 活跃连接</span><strong>{snap.postgres.databaseSizeMb ?? '-'} MB · {snap.postgres.activeConnections ?? '-'} 连接</strong></div>
              <div className="flex justify-between"><span className="text-muted">业务记录数 (用户/信息)</span><strong>{snap.postgres.counts.users} 用户 · {snap.postgres.counts.posts} 条发布</strong></div>
              <div className="flex justify-between"><span className="text-muted">订单 / 私聊存证消息</span><strong>{snap.postgres.counts.orders} 笔订单 · {snap.postgres.counts.messages} 条消息</strong></div>
              {snap.postgres.error && <div style={{ color: 'var(--g-red)', fontSize: 12 }}>错误：{snap.postgres.error}</div>}
            </div>
          </div>

          {/* 3. Redis 8 */}
          <div className="md-card flex-col gap-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Gauge size={18} color="#9A6700" />
                <h3 style={{ fontSize: 15 }}>Redis 缓存与频控</h3>
              </div>
              <span className={`md-pill ${snap.redis.available ? 'md-pill-green' : 'md-pill-yellow'}`}>
                {snap.redis.available ? `在线 (${snap.redis.latencyMs}ms)` : '离线降级'}
              </span>
            </div>
            <div className="flex-col gap-2" style={{ fontSize: 13 }}>
              <div className="flex justify-between"><span className="text-muted">Redis 版本 / 内存</span><strong className="font-mono">v{snap.redis.version} · {snap.redis.usedMemoryHuman}</strong></div>
              <div className="flex justify-between"><span className="text-muted">客户端连接数</span><strong>{snap.redis.connectedClients} 个</strong></div>
              <div className="flex justify-between"><span className="text-muted">缓存键数量 (DBSIZE)</span><strong>{snap.redis.dbSize} keys</strong></div>
              <div className="flex justify-between"><span className="text-muted">缓存命中率</span><strong>{redisHitRate}% ({snap.redis.keyspaceHits}/{snap.redis.keyspaceHits + snap.redis.keyspaceMisses})</strong></div>
            </div>
          </div>

          {/* 4. Nginx & TLS Cert */}
          <div className="md-card flex-col gap-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <ShieldCheck size={18} color="var(--g-blue)" />
                <h3 style={{ fontSize: 15 }}>Nginx HTTPS & 证书</h3>
              </div>
              <span className={`md-pill ${snap.nginx.active ? 'md-pill-green' : snap.nginx.status === 'dev-local' ? 'md-pill-gray' : 'md-pill-red'}`}>
                {snap.nginx.active ? 'active' : snap.nginx.status}
              </span>
            </div>
            <div className="flex-col gap-2" style={{ fontSize: 13 }}>
              <div className="flex justify-between">
                <span className="text-muted">TLS 证书剩余有效期</span>
                <span className={`md-pill ${(snap.nginx.tls.daysRemaining ?? 999) <= 30 ? 'md-pill-red' : 'md-pill-green'}`}>
                  {snap.nginx.tls.daysRemaining !== null ? `${snap.nginx.tls.daysRemaining} 天` : '未检测到证书'}
                </span>
              </div>
              <div className="flex justify-between"><span className="text-muted">到期时间</span><span className="font-mono" style={{ fontSize: 12 }}>{snap.nginx.tls.validTo}</span></div>
              <div className="text-muted font-mono" style={{ fontSize: 11, wordBreak: 'break-all' }}>SAN：{snap.nginx.tls.san}</div>
            </div>
          </div>

          {/* 5. WebSocket & Runtime Config */}
          <div className="md-card flex-col gap-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Wifi size={18} color="var(--g-green)" />
                <h3 style={{ fontSize: 15 }}>WebSocket 实时网关</h3>
              </div>
              <span className="md-pill md-pill-blue">连接数 {snap.realtime.totalSockets}</span>
            </div>
            <div className="flex-col gap-2" style={{ fontSize: 13 }}>
              <div className="flex justify-between"><span className="text-muted">在线 App 用户</span><strong>{snap.realtime.onlineUsers} 人</strong></div>
              <div className="flex justify-between"><span className="text-muted">在线管理员控制台</span><strong>{snap.realtime.onlineAdmins} 端</strong></div>
              <div className="flex justify-between"><span className="text-muted">运行环境 / 支付通道</span><strong className="font-mono">{snap.runtimeConfig.nodeEnv} · {snap.runtimeConfig.paymentMode}</strong></div>
              <div className="flex justify-between"><span className="text-muted">AI 审核开关</span><span className="md-pill md-pill-gray">{snap.runtimeConfig.aiModerationEnabled ? '已启用' : '已关闭（DFA本地审核）'}</span></div>
            </div>
          </div>

          {/* 6. HTTP API Health */}
          <div className="md-card flex-col gap-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <Activity size={18} color="var(--g-blue)" />
                <h3 style={{ fontSize: 15 }}>HTTP 接口健康度 (15m)</h3>
              </div>
              <span className={`md-pill ${snap.http.error5xxRatePct >= 5 ? 'md-pill-red' : 'md-pill-green'}`}>
                5xx 率 {snap.http.error5xxRatePct}%
              </span>
            </div>
            <div className="flex-col gap-2" style={{ fontSize: 13 }}>
              <div className="flex justify-between"><span className="text-muted">15 分钟 / 累计请求</span><strong>{snap.http.window15mRequests} / {snap.http.totalRequests}</strong></div>
              <div className="flex justify-between"><span className="text-muted">状态分布 (2xx / 4xx / 5xx)</span><strong className="font-mono">{snap.http.window15m2xx} / {snap.http.window15m4xx} / {snap.http.window15m5xx}</strong></div>
              <div className="flex justify-between"><span className="text-muted">平均 / P95 响应耗时</span><strong className="font-mono">{snap.http.avgLatencyMs} ms / {snap.http.p95LatencyMs} ms</strong></div>
              <div className="flex justify-between"><span className="text-muted">慢请求 (&gt;=1000ms)</span><strong>{snap.http.recentSlowCount} 次</strong></div>
            </div>
          </div>
        </div>
      )}

      {/* TAB 2: Service Fault Alerts & Rules */}
      {tab === 'alerts' && rules && (
        <div className="flex-col gap-5">
          <div className="md-card">
            <div className="flex items-center justify-between mb-4">
              <div className="flex items-center gap-2">
                <Sliders size={18} color="var(--g-blue)" />
                <h3 style={{ fontSize: 16 }}>程序服务故障预警阈值配置</h3>
              </div>
              <button className="md-btn md-btn-primary md-btn-sm" disabled={savingRules} onClick={handleSaveRules}>
                {savingRules ? '保存中...' : '保存服务阈值'}
              </button>
            </div>
            <div className="md-grid md-grid-3">
              <label className="flex-col gap-2">
                <span className="text-muted">PostgreSQL 探活延迟警告 (ms)</span>
                <input className="md-input" type="number" value={rules.dbLatencyWarnMs} onChange={(e) => setRules({ ...rules, dbLatencyWarnMs: Number(e.target.value) })} />
              </label>
              <label className="flex-col gap-2">
                <span className="text-muted">API 5xx 错误率预警 (%)</span>
                <input className="md-input" type="number" step="0.5" value={rules.api5xxRateWarnPct} onChange={(e) => setRules({ ...rules, api5xxRateWarnPct: Number(e.target.value) })} />
              </label>
              <label className="flex-col gap-2">
                <span className="text-muted">V8 堆内存上限占比预警 (%)</span>
                <input className="md-input" type="number" value={rules.heapUsageWarnPct} onChange={(e) => setRules({ ...rules, heapUsageWarnPct: Number(e.target.value) })} />
              </label>
              <label className="flex-col gap-2">
                <span className="text-muted">事件循环阻塞延迟预警 (ms)</span>
                <input className="md-input" type="number" value={rules.eventLoopLagWarnMs} onChange={(e) => setRules({ ...rules, eventLoopLagWarnMs: Number(e.target.value) })} />
              </label>
              <label className="flex-col gap-2">
                <span className="text-muted">PM2 异常崩溃重启预警次数</span>
                <input className="md-input" type="number" value={rules.pm2RestartsWarn} onChange={(e) => setRules({ ...rules, pm2RestartsWarn: Number(e.target.value) })} />
              </label>
              <label className="flex items-center gap-2" style={{ paddingTop: 22, cursor: 'pointer' }}>
                <input
                  type="checkbox"
                  checked={rules.alertOnRedisDown}
                  onChange={(e) => setRules({ ...rules, alertOnRedisDown: e.target.checked })}
                />
                <span>Redis 离线降级时触发服务预警</span>
              </label>
            </div>
          </div>

          <div className="md-card">
            <div className="flex items-center justify-between flex-wrap gap-2 mb-3">
              <h3 style={{ fontSize: 16 }}>程序服务故障预警历史</h3>
              <div className="flex items-center gap-2 flex-wrap">
                <button className="md-btn md-btn-outline md-btn-sm" onClick={handleAckAll}>
                  <CheckCircle2 size={14} /> 一键全部确认
                </button>
                <button className="md-btn md-btn-outline md-btn-sm" onClick={() => handleClearHistory('acknowledged')}>
                  <Trash2 size={14} /> 清理已确认历史
                </button>
                <button className="md-btn md-btn-outline md-btn-sm" onClick={() => handleClearHistory('all')}>
                  <Trash2 size={14} /> 清空历史记录
                </button>
              </div>
            </div>
            <div className="md-table-wrap">
              <table className="md-table">
                <thead>
                  <tr>
                    <th>触发时间</th>
                    <th>级别</th>
                    <th>服务故障事项</th>
                    <th>指标 / 阈值</th>
                    <th>状态</th>
                  </tr>
                </thead>
                <tbody>
                  {history.length === 0 ? (
                    <tr><td colSpan={5} className="text-muted">暂无历史程序服务故障预警</td></tr>
                  ) : (
                    history.map((h) => (
                      <tr key={h.id}>
                        <td className="font-mono text-muted" style={{ fontSize: 12 }}>{h.triggeredAt.replace('T', ' ').slice(0, 19)}</td>
                        <td>
                          <span className={`md-pill ${h.severity === 'CRITICAL' ? 'md-pill-red' : 'md-pill-yellow'}`}>
                            {h.severity === 'CRITICAL' ? '严重' : '警告'}
                          </span>
                        </td>
                        <td>
                          <strong>{h.title}</strong>
                          <div className="text-muted" style={{ fontSize: 12 }}>{h.detail}</div>
                        </td>
                        <td className="font-mono" style={{ fontSize: 12 }}>{h.metricValue} / {h.threshold}</td>
                        <td>
                          {h.acknowledged ? (
                            <span className="md-pill md-pill-green">已确认 ({h.acknowledgedBy || 'admin'})</span>
                          ) : (
                            <button className="md-btn md-btn-tonal md-btn-sm" onClick={() => handleAck(h.id)}>
                              确认处理
                            </button>
                          )}
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      )}

      {/* TAB 3: Service Logs Center */}
      {tab === 'logs' && (
        <div className="md-card flex-col gap-4">
          <div className="flex items-center justify-between flex-wrap gap-3">
            <div className="flex items-center gap-2 flex-wrap">
              {(
                [
                  ['api_errors', 'API 异常与慢请求'],
                  ['pm2_error', 'PM2 错误日志'],
                  ['pm2_out', 'PM2 标准运行日志'],
                  ['nginx_error', 'Nginx 代理错误日志'],
                ] as const
              ).map(([src, label]) => (
                <button
                  key={src}
                  className={`md-tab ${logSource === src ? 'active' : ''}`}
                  onClick={() => setLogSource(src)}
                >
                  {label}
                </button>
              ))}
            </div>
            <button className="md-btn md-btn-outline md-btn-sm" onClick={exportLogs} disabled={!logData?.lines?.length}>
              <Download size={14} /> 导出 .log
            </button>
          </div>

          <div className="flex items-center gap-2 flex-wrap">
            <input
              className="md-input"
              style={{ flex: 1, minWidth: 220 }}
              placeholder="按接口路径、状态码、IP 或关键字检索..."
              value={logKeyword}
              onChange={(e) => setLogKeyword(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') fetchLogs();
              }}
            />
            <select className="md-select" value={logLevel} onChange={(e) => setLogLevel(e.target.value as 'ALL' | 'ERROR' | 'WARN')}>
              <option value="ALL">全部级别</option>
              <option value="ERROR">仅 5xx / ERROR</option>
              <option value="WARN">仅 4xx / 慢请求</option>
            </select>
            <select className="md-select" value={logLines} onChange={(e) => setLogLines(Number(e.target.value))}>
              <option value={50}>最近 50 条</option>
              <option value={100}>最近 100 条</option>
              <option value={200}>最近 200 条</option>
            </select>
            <button className="md-btn md-btn-primary md-btn-sm" onClick={fetchLogs} disabled={loadingLogs}>
              <Terminal size={14} /> {loadingLogs ? '查询中...' : '刷新日志'}
            </button>
          </div>

          {logSource === 'api_errors' ? (
            <div className="md-table-wrap">
              <table className="md-table">
                <thead>
                  <tr>
                    <th>时间</th>
                    <th>状态</th>
                    <th>接口请求</th>
                    <th>耗时</th>
                    <th>来源 IP</th>
                    <th>说明</th>
                  </tr>
                </thead>
                <tbody>
                  {!logData?.entries?.length ? (
                    <tr><td colSpan={6} className="text-muted">当前无 API 异常或慢请求记录，接口运行平稳</td></tr>
                  ) : (
                    logData.entries.map((e) => (
                      <tr key={e.id}>
                        <td className="font-mono text-muted" style={{ fontSize: 12 }}>{e.time.replace('T', ' ').slice(0, 19)}</td>
                        <td>
                          <span className={`md-pill ${e.status >= 500 ? 'md-pill-red' : 'md-pill-yellow'}`}>
                            {e.status}
                          </span>
                        </td>
                        <td className="font-mono" style={{ fontSize: 12 }}><strong>{e.method}</strong> {e.path}</td>
                        <td className="font-mono" style={{ color: e.latencyMs >= 1000 ? 'var(--g-red)' : 'inherit' }}>{e.latencyMs} ms</td>
                        <td className="font-mono text-muted" style={{ fontSize: 12 }}>{e.ip}</td>
                        <td className="text-muted" style={{ fontSize: 12 }}>{e.message}</td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          ) : (
            <div className="md-log-terminal">
              {logData?.lines?.length ? (
                logData.lines.map((line, i) => {
                  const low = line.toLowerCase();
                  const color =
                    low.includes('error') || low.includes('exception') || low.includes('fatal')
                      ? '#FCA5A5'
                      : low.includes('warn')
                        ? '#FDE68A'
                        : '#E2E8F0';
                  return (
                    <div key={i} style={{ color }}>
                      {line}
                    </div>
                  );
                })
              ) : (
                <div style={{ color: '#94A3B8' }}>暂无日志输出</div>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
