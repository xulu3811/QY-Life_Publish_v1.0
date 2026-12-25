import { useCallback, useEffect, useState } from 'react';
import {
  ShieldCheck,
  AlertTriangle,
  Cpu,
  HardDrive,
  Network,
  RefreshCw,
  Download,
  Terminal,
  CheckCircle2,
  Sliders,
  Lock,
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

interface ServerSecuritySnapshot {
  collectedAt: string;
  hostname: string;
  platform: string;
  kernel: string;
  uptimeSeconds: number;
  cpu: { cores: number; model: string; usagePct: number; load1m: number; load5m: number; load15m: number; loadPerCore: number };
  memory: { totalMb: number; usedMb: number; availableMb: number; usagePct: number; swapTotalMb: number; swapUsedMb: number };
  disk: { mount: string; totalGb: number; usedGb: number; freeGb: number; usagePct: number };
  network: { rxMb: number; txMb: number; establishedTcp: number };
  daemons: Array<{ name: string; label: string; status: string; active: boolean; required: boolean }>;
  listeningPorts: Array<{ address: string; port: number; exposure: 'LOCAL' | 'PUBLIC'; serviceHint: string; risk: 'SAFE' | 'HIGH'; note: string }>;
  intrusion: {
    authLogReadable: boolean;
    fail2banLogReadable: boolean;
    sshFailed24h: number;
    sshFailed1h: number;
    fail2banBans24h: number;
    recentBannedIps: Array<{ ip: string; jail: string; time: string }>;
    topAttackIps: Array<{ ip: string; count: number }>;
    recentLogins: Array<{ time: string; user: string; ip: string; method: string }>;
  };
}

interface OpsAlertRules {
  cpuLoadPerCoreWarn: number;
  cpuLoadPerCoreCrit: number;
  memUsageWarnPct: number;
  memUsageCritPct: number;
  diskUsageWarnPct: number;
  diskUsageCritPct: number;
  sshFail1hWarn: number;
  sshFail1hCrit: number;
  tlsCertDaysWarn: number;
}

interface LogResponse {
  source: string;
  label: string;
  readable: boolean;
  totalMatched: number;
  lines: string[];
  updatedAt: string;
}

function formatUptime(sec: number): string {
  const d = Math.floor(sec / 86400);
  const h = Math.floor((sec % 86400) / 3600);
  const m = Math.floor((sec % 3600) / 60);
  return d > 0 ? `${d}天 ${h}小时 ${m}分` : `${h}小时 ${m}分`;
}

function barColor(pct: number, warn = 80, crit = 90): string {
  if (pct >= crit) return 'var(--g-red)';
  if (pct >= warn) return 'var(--g-yellow)';
  return 'var(--g-blue)';
}

export default function ServerSecurityMonitor() {
  const [tab, setTab] = useState<'overview' | 'alerts' | 'logs'>('overview');
  const [snap, setSnap] = useState<ServerSecuritySnapshot | null>(null);
  const [alerts, setAlerts] = useState<OpsAlertItem[]>([]);
  const [history, setHistory] = useState<OpsAlertItem[]>([]);
  const [rules, setRules] = useState<OpsAlertRules | null>(null);
  const [loading, setLoading] = useState(true);
  const [refreshSec, setRefreshSec] = useState<number>(15);
  const [savingRules, setSavingRules] = useState(false);
  const [toast, setToast] = useState<string>('');

  // Log viewer state
  const [logSource, setLogSource] = useState<'auth' | 'fail2ban' | 'nginx_error' | 'admin_audit'>('auth');
  const [logKeyword, setLogKeyword] = useState('');
  const [logLevel, setLogLevel] = useState<'ALL' | 'ERROR' | 'WARN'>('ALL');
  const [logLines, setLogLines] = useState(100);
  const [logData, setLogData] = useState<LogResponse | null>(null);
  const [loadingLogs, setLoadingLogs] = useState(false);

  const showToast = (msg: string) => {
    setToast(msg);
    setTimeout(() => setToast(''), 3500);
  };

  const fetchMonitor = useCallback(async () => {
    try {
      const res = await api.get('/admin/ops/server-security');
      const d = res.data.data;
      setSnap(d.snapshot);
      setAlerts(d.alerts || []);
      setHistory(d.history || []);
      setRules((prev) => prev || d.rules);
    } catch (err) {
      console.error('Load server security failed:', err);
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
      console.error('Load security logs failed:', err);
    } finally {
      setLoadingLogs(false);
    }
  }, [logSource, logLines, logKeyword, logLevel]);

  useEffect(() => {
    fetchMonitor();
  }, [fetchMonitor]);

  useEffect(() => {
    if (tab === 'logs') fetchLogs();
  }, [tab, fetchLogs]);

  useEffect(() => {
    if (refreshSec <= 0) return;
    const t = setInterval(() => {
      fetchMonitor();
      if (tab === 'logs') fetchLogs();
    }, refreshSec * 1000);
    return () => clearInterval(t);
  }, [refreshSec, tab, fetchMonitor, fetchLogs]);

  const notifyAlertsUpdated = () => {
    window.dispatchEvent(new Event('ops-alerts-updated'));
  };

  const handleSaveRules = async () => {
    if (!rules) return;
    setSavingRules(true);
    try {
      const res = await api.put('/admin/ops/rules', rules);
      setRules(res.data.data);
      showToast('服务器安全预警阈值已保存并立即生效');
      fetchMonitor();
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
      showToast('告警已标记处理');
      fetchMonitor();
      notifyAlertsUpdated();
    } catch {
      showToast('操作失败');
    }
  };

  const handleAckAll = async () => {
    try {
      const res = await api.post('/admin/ops/alerts/ack-all');
      showToast(res.data.message || '已全部确认');
      fetchMonitor();
      notifyAlertsUpdated();
    } catch {
      showToast('批量确认失败');
    }
  };

  const handleClearHistory = async () => {
    try {
      const res = await api.delete('/admin/ops/alerts/history', {
        params: { scope: 'acknowledged', category: 'SERVER' },
      });
      showToast(res.data.message || '已清理已确认历史记录');
      fetchMonitor();
      notifyAlertsUpdated();
    } catch {
      showToast('清理历史记录失败');
    }
  };

  const exportLogFile = () => {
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
    return <div className="md-card text-muted">正在采集服务器安全基线与入侵防护数据...</div>;
  }

  return (
    <div className="flex-col gap-5">
      {/* Top Toolbar */}
      <div className="md-card flex items-center justify-between flex-wrap gap-3" style={{ padding: '14px 20px' }}>
        <div className="flex items-center gap-3 flex-wrap">
          <ShieldCheck size={20} color="var(--g-blue)" />
          <strong>{snap?.hostname || '-'}</strong>
          <span className="md-pill md-pill-gray font-mono">{snap?.platform} · {snap?.kernel}</span>
          <span className="text-muted">已连续运行：{snap ? formatUptime(snap.uptimeSeconds) : '-'}</span>
          {alerts.length > 0 ? (
            <span className="md-pill md-pill-red">当前异常预警：{alerts.length} 条</span>
          ) : (
            <span className="md-pill md-pill-green">安全基线正常</span>
          )}
        </div>
        <div className="flex items-center gap-2">
          <select
            className="md-select"
            style={{ padding: '6px 10px', fontSize: 12 }}
            value={refreshSec}
            onChange={(e) => setRefreshSec(Number(e.target.value))}
          >
            <option value={0}>手动刷新</option>
            <option value={10}>每 10 秒刷新</option>
            <option value={15}>每 15 秒刷新</option>
            <option value={30}>每 30 秒刷新</option>
          </select>
          <button
            className="md-btn md-btn-tonal md-btn-sm"
            onClick={() => {
              fetchMonitor();
              if (tab === 'logs') fetchLogs();
            }}
          >
            <RefreshCw size={14} /> 立即采集
          </button>
        </div>
      </div>

      {toast && (
        <div className="md-card" style={{ background: 'var(--g-green-light)', color: 'var(--g-green)', padding: '10px 16px', borderColor: 'var(--g-green)' }}>
          {toast}
        </div>
      )}

      {/* Active Server / Security Fault Alert Banner */}
      {alerts.length > 0 && (
        <div className="md-card flex-col gap-3" style={{ borderColor: 'var(--g-red)', background: '#FFF8F7' }}>
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-2" style={{ color: 'var(--g-red)', fontWeight: 700 }}>
              <AlertTriangle size={18} />
              <span>检测到 {alerts.length} 项服务器故障 / 安全预警</span>
            </div>
            <button className="md-btn md-btn-outline md-btn-sm" onClick={() => setTab('alerts')}>
              查看阈值与历史
            </button>
          </div>
          {alerts.map((a) => (
            <div
              key={a.id}
              className="flex items-center justify-between flex-wrap gap-2"
              style={{ background: '#fff', padding: '10px 14px', borderRadius: 10, border: '1px solid #F6D5D3' }}
            >
              <div>
                <span className={`md-pill ${a.severity === 'CRITICAL' ? 'md-pill-red' : 'md-pill-yellow'}`} style={{ marginRight: 8 }}>
                  {a.severity === 'CRITICAL' ? '严重' : '警告'}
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
        <button className={`md-tab ${tab === 'overview' ? 'active' : ''}`} onClick={() => setTab('overview')}>
          实时安全态势
        </button>
        <button className={`md-tab ${tab === 'alerts' ? 'active' : ''}`} onClick={() => setTab('alerts')}>
          故障预警与阈值 ({alerts.length})
        </button>
        <button className={`md-tab ${tab === 'logs' ? 'active' : ''}`} onClick={() => setTab('logs')}>
          安全与系统日志
        </button>
      </div>

      {/* TAB 1: Overview */}
      {tab === 'overview' && snap && (
        <>
          <div className="md-grid md-grid-4">
            <div className="md-card flex-col gap-2">
              <div className="flex items-center justify-between">
                <span className="text-muted">CPU 算力与负载</span>
                <Cpu size={18} color="var(--g-blue)" />
              </div>
              <div style={{ fontSize: 26, fontWeight: 700 }}>{snap.cpu.usagePct}%</div>
              <div className="md-progress-track">
                <div className="md-progress-fill" style={{ width: `${Math.min(100, snap.cpu.usagePct)}%`, background: barColor(snap.cpu.usagePct) }} />
              </div>
              <div className="text-muted font-mono" style={{ fontSize: 12 }}>
                {snap.cpu.cores} 核 · Load {snap.cpu.load1m} / {snap.cpu.load5m} / {snap.cpu.load15m}
              </div>
            </div>

            <div className="md-card flex-col gap-2">
              <div className="flex items-center justify-between">
                <span className="text-muted">物理内存 / Swap</span>
                <Cpu size={18} color="var(--g-green)" />
              </div>
              <div style={{ fontSize: 26, fontWeight: 700 }}>{snap.memory.usagePct}%</div>
              <div className="md-progress-track">
                <div
                  className="md-progress-fill"
                  style={{
                    width: `${Math.min(100, snap.memory.usagePct)}%`,
                    background: barColor(snap.memory.usagePct, rules?.memUsageWarnPct, rules?.memUsageCritPct),
                  }}
                />
              </div>
              <div className="text-muted" style={{ fontSize: 12 }}>
                已用 {snap.memory.usedMb} / {snap.memory.totalMb} MB · Swap {snap.memory.swapUsedMb}/{snap.memory.swapTotalMb} MB
              </div>
            </div>

            <div className="md-card flex-col gap-2">
              <div className="flex items-center justify-between">
                <span className="text-muted">磁盘空间 ({snap.disk.mount})</span>
                <HardDrive size={18} color="#9A6700" />
              </div>
              <div style={{ fontSize: 26, fontWeight: 700 }}>{snap.disk.usagePct}%</div>
              <div className="md-progress-track">
                <div
                  className="md-progress-fill"
                  style={{
                    width: `${Math.min(100, snap.disk.usagePct)}%`,
                    background: barColor(snap.disk.usagePct, rules?.diskUsageWarnPct, rules?.diskUsageCritPct),
                  }}
                />
              </div>
              <div className="text-muted" style={{ fontSize: 12 }}>
                已用 {snap.disk.usedGb} GB · 剩余 {snap.disk.freeGb} / {snap.disk.totalGb} GB
              </div>
            </div>

            <div className="md-card flex-col gap-2">
              <div className="flex items-center justify-between">
                <span className="text-muted">24h 入侵拦截态势</span>
                <Lock size={18} color="var(--g-red)" />
              </div>
              <div style={{ fontSize: 26, fontWeight: 700, color: snap.intrusion.sshFailed1h >= (rules?.sshFail1hWarn ?? 30) ? 'var(--g-red)' : 'var(--text-primary)' }}>
                {snap.intrusion.sshFailed24h}
              </div>
              <div className="text-muted" style={{ fontSize: 12 }}>
                近 1h 爆破 {snap.intrusion.sshFailed1h} 次 · Fail2Ban 封禁 {snap.intrusion.fail2banBans24h} 次
              </div>
              <div className="text-muted" style={{ fontSize: 12 }}>
                <Network size={12} style={{ verticalAlign: 'middle' }} /> TCP 活跃 {snap.network.establishedTcp} · 收/发 {snap.network.rxMb}/{snap.network.txMb} MB
              </div>
            </div>
          </div>

          {/* Daemons + Listening Ports Audit */}
          <div className="md-grid md-grid-2">
            <div className="md-card">
              <h3 className="mb-3" style={{ fontSize: 16 }}>安全与系统守护进程状态</h3>
              <div className="md-table-wrap">
                <table className="md-table">
                  <thead>
                    <tr>
                      <th>服务名称</th>
                      <th>系统单元</th>
                      <th>运行状态</th>
                    </tr>
                  </thead>
                  <tbody>
                    {snap.daemons.map((d) => (
                      <tr key={d.name}>
                        <td><strong>{d.label}</strong></td>
                        <td className="font-mono text-muted">{d.name}</td>
                        <td>
                          <span className={`md-pill ${d.active ? 'md-pill-green' : d.status === 'dev-local' ? 'md-pill-gray' : 'md-pill-red'}`}>
                            {d.active ? '运行正常 (active)' : d.status}
                          </span>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>

            <div className="md-card">
              <h3 className="mb-3" style={{ fontSize: 16 }}>监听端口暴露安全审计</h3>
              <div className="md-table-wrap">
                <table className="md-table">
                  <thead>
                    <tr>
                      <th>端口</th>
                      <th>绑定地址</th>
                      <th>服务标识</th>
                      <th>暴露面 / 风险</th>
                    </tr>
                  </thead>
                  <tbody>
                    {snap.listeningPorts.length === 0 ? (
                      <tr><td colSpan={4} className="text-muted">暂无端口采集数据</td></tr>
                    ) : (
                      snap.listeningPorts.map((p) => (
                        <tr key={`${p.exposure}:${p.port}`}>
                          <td className="font-mono"><strong>{p.port}</strong></td>
                          <td className="font-mono text-muted">{p.address}</td>
                          <td>{p.serviceHint}</td>
                          <td>
                            <span className={`md-pill ${p.risk === 'HIGH' ? 'md-pill-red' : p.exposure === 'LOCAL' ? 'md-pill-green' : 'md-pill-blue'}`}>
                              {p.risk === 'HIGH' ? '高危公网暴露' : p.exposure === 'LOCAL' ? '仅本地回环' : '公网接入'}
                            </span>
                          </td>
                        </tr>
                      ))
                    )}
                  </tbody>
                </table>
              </div>
            </div>
          </div>

          {/* Attack IPs + Recent SSH Logins */}
          <div className="md-grid md-grid-2">
            <div className="md-card">
              <h3 className="mb-3" style={{ fontSize: 16 }}>24 小时高频攻击来源 IP & Fail2Ban 封禁</h3>
              <div className="md-table-wrap">
                <table className="md-table">
                  <thead>
                    <tr>
                      <th>攻击源 IP</th>
                      <th>失败探测次数</th>
                      <th>处置状态</th>
                    </tr>
                  </thead>
                  <tbody>
                    {snap.intrusion.topAttackIps.length === 0 ? (
                      <tr><td colSpan={3} className="text-muted">过去 24 小时未检测到恶意 SSH 爆破 IP</td></tr>
                    ) : (
                      snap.intrusion.topAttackIps.map((item) => {
                        const banned = snap.intrusion.recentBannedIps.some((b) => b.ip === item.ip);
                        return (
                          <tr key={item.ip}>
                            <td className="font-mono">{item.ip}</td>
                            <td><strong>{item.count}</strong> 次</td>
                            <td>
                              <span className={`md-pill ${banned ? 'md-pill-red' : 'md-pill-yellow'}`}>
                                {banned ? 'Fail2Ban 已封禁' : '已拦截 (密钥模式)'}
                              </span>
                            </td>
                          </tr>
                        );
                      })
                    )}
                  </tbody>
                </table>
              </div>
            </div>

            <div className="md-card">
              <h3 className="mb-3" style={{ fontSize: 16 }}>最近 SSH 合法登录审计记录</h3>
              <div className="md-table-wrap">
                <table className="md-table">
                  <thead>
                    <tr>
                      <th>时间</th>
                      <th>登录用户</th>
                      <th>来源 IP</th>
                      <th>方式</th>
                    </tr>
                  </thead>
                  <tbody>
                    {snap.intrusion.recentLogins.length === 0 ? (
                      <tr><td colSpan={4} className="text-muted">暂无 SSH 登录记录</td></tr>
                    ) : (
                      snap.intrusion.recentLogins.map((l, idx) => (
                        <tr key={`${l.time}-${idx}`}>
                          <td className="font-mono text-muted" style={{ fontSize: 12 }}>{l.time.replace('T', ' ').slice(0, 19)}</td>
                          <td><strong>{l.user}</strong></td>
                          <td className="font-mono">{l.ip}</td>
                          <td><span className="md-pill md-pill-green">{l.method}</span></td>
                        </tr>
                      ))
                    )}
                  </tbody>
                </table>
              </div>
            </div>
          </div>
        </>
      )}

      {/* TAB 2: Alerts & Rules */}
      {tab === 'alerts' && rules && (
        <div className="flex-col gap-5">
          <div className="md-card">
            <div className="flex items-center justify-between mb-4">
              <div className="flex items-center gap-2">
                <Sliders size={18} color="var(--g-blue)" />
                <h3 style={{ fontSize: 16 }}>服务器故障与安全预警阈值配置</h3>
              </div>
              <button className="md-btn md-btn-primary md-btn-sm" disabled={savingRules} onClick={handleSaveRules}>
                {savingRules ? '保存中...' : '保存预警阈值'}
              </button>
            </div>
            <div className="md-grid md-grid-3">
              <label className="flex-col gap-2">
                <span className="text-muted">CPU 单核负载警告阈值</span>
                <input className="md-input" type="number" step="0.1" value={rules.cpuLoadPerCoreWarn} onChange={(e) => setRules({ ...rules, cpuLoadPerCoreWarn: Number(e.target.value) })} />
              </label>
              <label className="flex-col gap-2">
                <span className="text-muted">CPU 单核负载严重阈值</span>
                <input className="md-input" type="number" step="0.1" value={rules.cpuLoadPerCoreCrit} onChange={(e) => setRules({ ...rules, cpuLoadPerCoreCrit: Number(e.target.value) })} />
              </label>
              <label className="flex-col gap-2">
                <span className="text-muted">内存警告 / 严重阈值 (%)</span>
                <div className="flex gap-2">
                  <input className="md-input w-full" type="number" value={rules.memUsageWarnPct} onChange={(e) => setRules({ ...rules, memUsageWarnPct: Number(e.target.value) })} />
                  <input className="md-input w-full" type="number" value={rules.memUsageCritPct} onChange={(e) => setRules({ ...rules, memUsageCritPct: Number(e.target.value) })} />
                </div>
              </label>
              <label className="flex-col gap-2">
                <span className="text-muted">磁盘警告 / 严重阈值 (%)</span>
                <div className="flex gap-2">
                  <input className="md-input w-full" type="number" value={rules.diskUsageWarnPct} onChange={(e) => setRules({ ...rules, diskUsageWarnPct: Number(e.target.value) })} />
                  <input className="md-input w-full" type="number" value={rules.diskUsageCritPct} onChange={(e) => setRules({ ...rules, diskUsageCritPct: Number(e.target.value) })} />
                </div>
              </label>
              <label className="flex-col gap-2">
                <span className="text-muted">SSH 1小时爆破警告 / 严重次数</span>
                <div className="flex gap-2">
                  <input className="md-input w-full" type="number" value={rules.sshFail1hWarn} onChange={(e) => setRules({ ...rules, sshFail1hWarn: Number(e.target.value) })} />
                  <input className="md-input w-full" type="number" value={rules.sshFail1hCrit} onChange={(e) => setRules({ ...rules, sshFail1hCrit: Number(e.target.value) })} />
                </div>
              </label>
              <label className="flex-col gap-2">
                <span className="text-muted">HTTPS 证书到期预警天数</span>
                <input className="md-input" type="number" value={rules.tlsCertDaysWarn} onChange={(e) => setRules({ ...rules, tlsCertDaysWarn: Number(e.target.value) })} />
              </label>
            </div>
          </div>

          <div className="md-card">
            <div className="flex items-center justify-between flex-wrap gap-2 mb-3">
              <h3 style={{ fontSize: 16 }}>服务器安全预警历史记录</h3>
              <div className="flex items-center gap-2">
                <button className="md-btn md-btn-outline md-btn-sm" onClick={handleAckAll}>
                  <CheckCircle2 size={14} /> 一键全部确认
                </button>
                <button className="md-btn md-btn-outline md-btn-sm" onClick={handleClearHistory}>
                  <Trash2 size={14} /> 清理已确认历史
                </button>
              </div>
            </div>
            <div className="md-table-wrap">
              <table className="md-table">
                <thead>
                  <tr>
                    <th>触发时间</th>
                    <th>级别</th>
                    <th>预警事项</th>
                    <th>指标值 / 阈值</th>
                    <th>处理状态</th>
                  </tr>
                </thead>
                <tbody>
                  {history.length === 0 ? (
                    <tr><td colSpan={5} className="text-muted">暂无历史服务器故障或安全预警记录</td></tr>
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

      {/* TAB 3: Security Logs */}
      {tab === 'logs' && (
        <div className="md-card flex-col gap-4">
          <div className="flex items-center justify-between flex-wrap gap-3">
            <div className="flex items-center gap-2 flex-wrap">
              {(
                [
                  ['auth', 'SSH 鉴权日志'],
                  ['fail2ban', 'Fail2Ban 封禁日志'],
                  ['nginx_error', 'Nginx 错误日志'],
                  ['admin_audit', '后台操作审计日志'],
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
            <button className="md-btn md-btn-outline md-btn-sm" onClick={exportLogFile} disabled={!logData?.lines?.length}>
              <Download size={14} /> 导出 .log
            </button>
          </div>

          <div className="flex items-center gap-2 flex-wrap">
            <input
              className="md-input"
              style={{ flex: 1, minWidth: 220 }}
              placeholder="输入 IP、关键词过滤日志（已自动脱敏密钥与令牌）..."
              value={logKeyword}
              onChange={(e) => setLogKeyword(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter') fetchLogs();
              }}
            />
            <select className="md-select" value={logLevel} onChange={(e) => setLogLevel(e.target.value as 'ALL' | 'ERROR' | 'WARN')}>
              <option value="ALL">全部级别</option>
              <option value="ERROR">仅错误/拦截</option>
              <option value="WARN">仅警告/封禁</option>
            </select>
            <select className="md-select" value={logLines} onChange={(e) => setLogLines(Number(e.target.value))}>
              <option value={50}>最近 50 行</option>
              <option value={100}>最近 100 行</option>
              <option value={200}>最近 200 行</option>
              <option value={500}>最近 500 行</option>
            </select>
            <button className="md-btn md-btn-primary md-btn-sm" onClick={fetchLogs} disabled={loadingLogs}>
              <Terminal size={14} /> {loadingLogs ? '查询中...' : '查询日志'}
            </button>
          </div>

          <div className="text-muted" style={{ fontSize: 12 }}>
            数据源：{logData?.label || '-'} · 匹配 {logData?.totalMatched ?? 0} 条 · 更新于 {logData?.updatedAt?.replace('T', ' ').slice(0, 19) || '-'}
          </div>

          <div className="md-log-terminal">
            {logData?.lines?.length ? (
              logData.lines.map((line, i) => {
                const low = line.toLowerCase();
                const color =
                  low.includes('error') || low.includes('crit') || low.includes('failed')
                    ? '#FCA5A5'
                    : low.includes('ban ') || low.includes('warn') || low.includes('invalid')
                      ? '#FDE68A'
                      : '#E2E8F0';
                return (
                  <div key={i} style={{ color }}>
                    {line}
                  </div>
                );
              })
            ) : (
              <div style={{ color: '#94A3B8' }}>暂无匹配日志记录</div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}
