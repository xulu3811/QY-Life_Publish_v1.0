import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  ResponsiveContainer,
  LineChart,
  Line,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  Legend,
} from 'recharts';
import { Users, FileText, Coins, AlertCircle, Cpu, HardDrive, Activity } from 'lucide-react';
import api from '../utils/axios';

interface DashboardData {
  totalUsers: number;
  newUsers: number;
  totalMembers: number;
  kycPercentage: number;
  verifiedMerchants: number;
  todayPosts: number;
  revenueCents: number;
  revenue: number;
  pendingReviews: number;
  online: { onlineUsers: number; onlineAdmins: number; totalSockets: number };
  details: {
    posts: number;
    kyc: number;
    merchants: number;
    payments: number;
    reports: number;
  };
  trendData: Array<{ date: string; newUsers: number; posts: number; revenueYuan: number }>;
}

interface ServerStatus {
  hostname: string;
  uptimeSeconds: number;
  processUptimeSeconds: number;
  loadAvg: number[];
  memory: { totalMb: number; usedMb: number; usagePct: number; nodeRssMb: number };
  disk: { totalGb: number; freeGb: number; usagePct: number };
  redisConnected: boolean;
  online: { onlineUsers: number; onlineAdmins: number; totalSockets: number };
  paymentMode: string;
  aiModerationEnabled: boolean;
}

export default function Dashboard() {
  const navigate = useNavigate();
  const [stats, setStats] = useState<DashboardData | null>(null);
  const [server, setServer] = useState<ServerStatus | null>(null);
  const [loading, setLoading] = useState(true);

  const loadAll = async () => {
    try {
      const [dashRes, srvRes] = await Promise.all([
        api.get('/admin/dashboard'),
        api.get('/admin/server-status'),
      ]);
      setStats(dashRes.data.data);
      setServer(srvRes.data.data);
    } catch (err) {
      console.error('Failed to fetch dashboard:', err);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadAll();
    const timer = setInterval(() => {
      api.get('/admin/server-status').then((r) => setServer(r.data.data)).catch(() => {});
    }, 15000);
    return () => clearInterval(timer);
  }, []);

  if (loading) {
    return <div className="md-card text-muted">正在加载运营驾驶舱实时数据...</div>;
  }

  return (
    <div className="flex-col gap-5">
      {/* 4 Core KPI Cards */}
      <div className="md-grid md-grid-4">
        <div className="md-card flex-col gap-2">
          <div className="flex items-center justify-between">
            <span className="text-muted">累计用户 / 今日新增</span>
            <Users size={18} color="var(--g-blue)" />
          </div>
          <div style={{ fontSize: 28, fontWeight: 700 }}>{stats?.totalUsers ?? 0}</div>
          <div className="text-muted">今日新增：+{stats?.newUsers ?? 0} · 实名率 {stats?.kycPercentage ?? 0}%</div>
        </div>

        <div className="md-card flex-col gap-2">
          <div className="flex items-center justify-between">
            <span className="text-muted">今日信息发布</span>
            <FileText size={18} color="var(--g-green)" />
          </div>
          <div style={{ fontSize: 28, fontWeight: 700 }}>{stats?.todayPosts ?? 0}</div>
          <div className="text-muted">有效会员 {stats?.totalMembers ?? 0} · 蓝V商家 {stats?.verifiedMerchants ?? 0}</div>
        </div>

        <div className="md-card flex-col gap-2">
          <div className="flex items-center justify-between">
            <span className="text-muted">累计已核销营收</span>
            <Coins size={18} color="#9A6700" />
          </div>
          <div style={{ fontSize: 28, fontWeight: 700, color: 'var(--g-green)' }}>
            ¥{(stats?.revenue ?? 0).toFixed(2)}
          </div>
          <div className="text-muted">待核销微信收款：{stats?.details.payments ?? 0} 笔</div>
        </div>

        <div className="md-card flex-col gap-2">
          <div className="flex items-center justify-between">
            <span className="text-muted">全站待办积压</span>
            <AlertCircle size={18} color="var(--g-red)" />
          </div>
          <div style={{ fontSize: 28, fontWeight: 700, color: (stats?.pendingReviews ?? 0) > 0 ? 'var(--g-red)' : 'var(--text-primary)' }}>
            {stats?.pendingReviews ?? 0}
          </div>
          <div className="text-muted">实时在线用户：{stats?.online.onlineUsers ?? 0}</div>
        </div>
      </div>

      {/* Quick Pending Queue Shortcuts */}
      <div className="md-card">
        <h3 className="mb-3" style={{ fontSize: 16 }}>待审核与收款核销快捷队列</h3>
        <div className="flex flex-wrap gap-3">
          <button className="md-btn md-btn-success" onClick={() => navigate('/payments')}>
            微信收款待核销 ({stats?.details.payments ?? 0})
          </button>
          <button className="md-btn md-btn-tonal" onClick={() => navigate('/content')}>
            待审分类信息 ({stats?.details.posts ?? 0})
          </button>
          <button className="md-btn md-btn-tonal" onClick={() => navigate('/kyc')}>
            待审个人实名 ({stats?.details.kyc ?? 0})
          </button>
          <button className="md-btn md-btn-tonal" onClick={() => navigate('/merchants')}>
            待审蓝V商家 ({stats?.details.merchants ?? 0})
          </button>
          <button className="md-btn md-btn-outline" onClick={() => navigate('/governance')}>
            待处理举报 ({stats?.details.reports ?? 0})
          </button>
        </div>
      </div>

      {/* 7-Day Trend Chart + Server Real Telemetry */}
      <div className="md-grid md-grid-2">
        <div className="md-card">
          <h3 className="mb-4" style={{ fontSize: 16 }}>近 7 日业务增长趋势</h3>
          <div style={{ width: '100%', height: 280 }}>
            <ResponsiveContainer>
              <LineChart data={stats?.trendData ?? []}>
                <CartesianGrid strokeDasharray="3 3" stroke="#E8ECF2" />
                <XAxis dataKey="date" />
                <YAxis yAxisId="left" allowDecimals={false} />
                <YAxis yAxisId="right" orientation="right" />
                <Tooltip />
                <Legend />
                <Line yAxisId="left" type="monotone" dataKey="newUsers" name="新增用户" stroke="#1A73E8" strokeWidth={2} />
                <Line yAxisId="left" type="monotone" dataKey="posts" name="发布信息" stroke="#1E8E3E" strokeWidth={2} />
                <Line yAxisId="right" type="monotone" dataKey="revenueYuan" name="核销营收(元)" stroke="#F9AB00" strokeWidth={2} />
              </LineChart>
            </ResponsiveContainer>
          </div>
        </div>

        <div className="md-card flex-col gap-4">
          <div className="flex items-center justify-between flex-wrap gap-2">
            <h3 style={{ fontSize: 16 }}>服务器实时健康度（无 Shell 原生采集）</h3>
            <div className="flex items-center gap-2">
              <span className={`md-pill ${server?.redisConnected ? 'md-pill-green' : 'md-pill-yellow'}`}>
                Redis: {server?.redisConnected ? '在线' : '本地降级'}
              </span>
              <button className="md-btn md-btn-tonal md-btn-sm" onClick={() => navigate('/server-security')}>
                安全监控 &gt;
              </button>
              <button className="md-btn md-btn-outline md-btn-sm" onClick={() => navigate('/service-status')}>
                服务状态 &gt;
              </button>
            </div>
          </div>

          <div className="flex-col gap-3">
            <div className="flex items-center justify-between">
              <span className="flex items-center gap-2 text-muted"><Cpu size={15} /> 宿主机内存</span>
              <strong>{server ? `${server.memory.usedMb} / ${server.memory.totalMb} MB (${server.memory.usagePct}%)` : '-'}</strong>
            </div>
            <div className="flex items-center justify-between">
              <span className="flex items-center gap-2 text-muted"><Activity size={15} /> Node.js 进程 RSS</span>
              <strong>{server ? `${server.memory.nodeRssMb} MB` : '-'}</strong>
            </div>
            <div className="flex items-center justify-between">
              <span className="flex items-center gap-2 text-muted"><HardDrive size={15} /> 根分区磁盘</span>
              <strong>{server ? `剩余 ${server.disk.freeGb} / ${server.disk.totalGb} GB (${server.disk.usagePct}%)` : '-'}</strong>
            </div>
            <div className="flex items-center justify-between">
              <span className="text-muted">系统负载 (1m/5m/15m)</span>
              <span className="font-mono">{server?.loadAvg.join(' / ') ?? '-'}</span>
            </div>
            <div className="flex items-center justify-between">
              <span className="text-muted">支付通道 / AI 审核开关</span>
              <span>
                <span className="md-pill md-pill-blue">{server?.paymentMode || 'wechat_qr_manual'}</span>{' '}
                <span className="md-pill md-pill-gray">AI审核: {server?.aiModerationEnabled ? '开启' : '关闭'}</span>
              </span>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
