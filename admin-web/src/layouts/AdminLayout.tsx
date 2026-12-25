import { useCallback, useEffect, useState } from 'react';
import { Outlet, useNavigate, useLocation } from 'react-router-dom';
import {
  LayoutDashboard,
  Users,
  MessageSquareWarning,
  Settings,
  LogOut,
  UserCheck,
  Store,
  Layers,
  PackageOpen,
  QrCode,
  ShieldAlert,
  BellRing,
  ShieldCheck,
  Activity,
  AlertTriangle,
  PackageCheck,
} from 'lucide-react';
import api, {
  ADMIN_PROFILE_KEY,
  ADMIN_TOKEN_KEY,
  fetchAdminWsUrl,
  getStoredAdminProfile,
} from '../utils/axios';
import '../index.css';

interface LivePaymentAlert {
  orderId: string;
  payRemarkCode?: string;
  amountCents: number;
  userNickname?: string;
}

interface LiveOpsAlert {
  id: string;
  category: 'SERVER' | 'SERVICE';
  severity: 'CRITICAL' | 'WARNING';
  title: string;
  detail: string;
}

const menuItems = [
  { path: '/dashboard', label: '运营驾驶舱', icon: <LayoutDashboard size={18} /> },
  { path: '/payments', label: '微信收款核销', icon: <QrCode size={18} /> },
  { path: '/content', label: '信息内容审核', icon: <MessageSquareWarning size={18} /> },
  { path: '/published-posts', label: '已发布商品/服务', icon: <PackageCheck size={18} /> },
  { path: '/kyc', label: '个人实名审核', icon: <UserCheck size={18} /> },
  { path: '/merchants', label: '商家蓝V管理', icon: <Store size={18} /> },
  { path: '/users', label: '用户与配额', icon: <Users size={18} /> },
  { path: '/categories', label: '类目与动态表单', icon: <Layers size={18} /> },
  { path: '/governance', label: '风控与存证审计', icon: <ShieldAlert size={18} /> },
  { path: '/app-version', label: '安全 OTA 发版', icon: <PackageOpen size={18} /> },
];

const opsMenuItems = [
  { path: '/server-security', label: '服务器安全监控', icon: <ShieldCheck size={18} />, alertKey: 'server' as const },
  { path: '/service-status', label: '程序服务状态', icon: <Activity size={18} />, alertKey: 'service' as const },
];

export default function AdminLayout() {
  const navigate = useNavigate();
  const location = useLocation();
  const profile = getStoredAdminProfile();
  const [liveAlert, setLiveAlert] = useState<LivePaymentAlert | null>(null);
  const [liveOpsAlert, setLiveOpsAlert] = useState<LiveOpsAlert | null>(null);
  const [opsAlertCounts, setOpsAlertCounts] = useState<{ server: number; service: number }>({ server: 0, service: 0 });

  const loadAlerts = useCallback(() => {
    api
      .get('/admin/ops/alerts')
      .then((res) => {
        const d = res.data.data;
        if (!d) return;
        setOpsAlertCounts({
          server: Number(d.serverAlertCount) || 0,
          service: Number(d.serviceAlertCount) || 0,
        });
        if (Array.isArray(d.active) && d.active.length > 0) {
          const top = d.active.find((a: LiveOpsAlert) => a.severity === 'CRITICAL') || d.active[0];
          setLiveOpsAlert(top);
        } else {
          setLiveOpsAlert(null);
        }
      })
      .catch(() => {});
  }, []);

  useEffect(() => {
    loadAlerts();
    const poll = setInterval(loadAlerts, 30000);
    window.addEventListener('ops-alerts-updated', loadAlerts);
    return () => {
      clearInterval(poll);
      window.removeEventListener('ops-alerts-updated', loadAlerts);
    };
  }, [loadAlerts]);

  useEffect(() => {
    let cancelled = false;
    let ws: WebSocket | null = null;
    let timer: ReturnType<typeof setInterval> | null = null;

    fetchAdminWsUrl()
      .then((wsUrl) => {
        if (cancelled || !wsUrl) return;
        ws = new WebSocket(wsUrl);
        ws.onopen = () => {
          timer = setInterval(() => {
            if (ws?.readyState === WebSocket.OPEN) {
              ws.send(JSON.stringify({ action: 'ping' }));
            }
          }, 25000);
        };
        ws.onmessage = (evt) => {
          try {
            const msg = JSON.parse(evt.data);
            if (msg.event === 'NEW_PAYMENT_PROOF' && msg.data) {
              setLiveAlert(msg.data as LivePaymentAlert);
            } else if (msg.event === 'OPS_ALERT' && msg.data) {
              const alert = msg.data as LiveOpsAlert;
              setLiveOpsAlert(alert);
              loadAlerts();
            } else if (msg.event === 'FORCE_LOGOUT') {
              localStorage.removeItem(ADMIN_TOKEN_KEY);
              localStorage.removeItem(ADMIN_PROFILE_KEY);
              navigate('/login', { replace: true });
            }
          } catch {
            /* ignore */
          }
        };
      })
      .catch(() => {});

    return () => {
      cancelled = true;
      if (timer) clearInterval(timer);
      ws?.close();
    };
  }, [loadAlerts, navigate]);

  const handleLogout = () => {
    localStorage.removeItem(ADMIN_TOKEN_KEY);
    localStorage.removeItem(ADMIN_PROFILE_KEY);
    navigate('/login', { replace: true });
  };

  const currentTitle =
    [...menuItems, ...opsMenuItems].find((i) => location.pathname.startsWith(i.path))?.label || '系统安全设置';

  return (
    <div className="layout-container">
      <aside className="md-sidebar">
        <div className="md-sidebar-header">
          <div
            style={{
              width: 40,
              height: 40,
              borderRadius: 12,
              background: 'var(--g-blue)',
              color: '#fff',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              fontWeight: 700,
              fontSize: 16,
            }}
          >
            清远
          </div>
          <div>
            <h2 style={{ fontSize: 16 }}>清远同城 V2.0</h2>
            <span className="text-muted" style={{ fontSize: 12 }}>商业运营控制台</span>
          </div>
        </div>

        <nav className="md-nav">
          {menuItems.map((item) => {
            const isActive = location.pathname.startsWith(item.path);
            return (
              <button
                key={item.path}
                onClick={() => navigate(item.path)}
                className={`md-nav-item ${isActive ? 'active' : ''}`}
              >
                {item.icon}
                {item.label}
              </button>
            );
          })}

          <div style={{ margin: '10px 0', borderTop: '1px solid var(--border-color)' }} />
          <div className="text-muted" style={{ fontSize: 11, fontWeight: 600, padding: '2px 14px 6px' }}>
            运维与安全监控
          </div>

          {opsMenuItems.map((item) => {
            const isActive = location.pathname.startsWith(item.path);
            const badge = opsAlertCounts[item.alertKey];
            return (
              <button
                key={item.path}
                onClick={() => navigate(item.path)}
                className={`md-nav-item ${isActive ? 'active' : ''}`}
                style={{ justifyContent: 'space-between' }}
              >
                <span className="flex items-center gap-3">
                  {item.icon}
                  {item.label}
                </span>
                {badge > 0 && (
                  <span className="md-pill md-pill-red" style={{ padding: '1px 7px', fontSize: 11 }}>
                    {badge}
                  </span>
                )}
              </button>
            );
          })}

          <button
            onClick={() => navigate('/settings')}
            className={`md-nav-item ${location.pathname.startsWith('/settings') ? 'active' : ''}`}
          >
            <Settings size={18} />
            系统安全与 TOTP
          </button>
        </nav>
      </aside>

      <div className="md-main">
        {liveOpsAlert && (
          <div className={`md-live-alert ${liveOpsAlert.severity === 'CRITICAL' ? 'md-live-alert-danger' : 'md-live-alert-warn'}`}>
            <div className="flex items-center gap-2">
              <AlertTriangle size={18} />
              <span>
                [{liveOpsAlert.category === 'SERVER' ? '服务器预警' : '程序服务预警'}] <strong>{liveOpsAlert.title}</strong> — {liveOpsAlert.detail}
              </span>
            </div>
            <div className="flex items-center gap-2">
              <button
                className="md-btn md-btn-sm"
                style={{ background: '#fff', color: '#B3261E' }}
                onClick={() => {
                  const target = liveOpsAlert.category === 'SERVER' ? '/server-security' : '/service-status';
                  setLiveOpsAlert(null);
                  navigate(target);
                }}
              >
                立即排查
              </button>
              <button
                className="md-btn md-btn-sm"
                style={{ background: 'rgba(255,255,255,0.2)', color: '#fff' }}
                onClick={() => setLiveOpsAlert(null)}
              >
                忽略
              </button>
            </div>
          </div>
        )}
        {liveAlert && (
          <div className="md-live-alert">
            <div className="flex items-center gap-2">
              <BellRing size={18} />
              <span>
                收到新微信付款待核销：{liveAlert.userNickname || '用户'} · 金额 ¥
                {(liveAlert.amountCents / 100).toFixed(2)} · 核对码{' '}
                <strong className="font-mono">{liveAlert.payRemarkCode}</strong>
              </span>
            </div>
            <div className="flex items-center gap-2">
              <button
                className="md-btn md-btn-sm"
                style={{ background: '#fff', color: '#137333' }}
                onClick={() => {
                  setLiveAlert(null);
                  navigate('/payments');
                }}
              >
                立即核销开通
              </button>
              <button
                className="md-btn md-btn-sm"
                style={{ background: 'rgba(255,255,255,0.2)', color: '#fff' }}
                onClick={() => setLiveAlert(null)}
              >
                关闭
              </button>
            </div>
          </div>
        )}

        <header className="md-topbar">
          <h1 style={{ fontSize: 19 }}>{currentTitle}</h1>
          <div className="flex items-center gap-4">
            <span className="text-muted font-mono" style={{ fontSize: 12 }}>
              节点：{window.location.host}
            </span>
            <span className="md-pill md-pill-blue">
              {profile?.username || 'admin'} ({profile?.role || 'admin'})
            </span>
            <button className="md-btn md-btn-outline md-btn-sm" onClick={handleLogout}>
              <LogOut size={14} /> 退出
            </button>
          </div>
        </header>

        <main className="md-content">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
