import React, { useEffect, useState } from 'react';
import QRCode from 'qrcode';
import { ShieldCheck, KeyRound, LogOut, Lock, Copy, Check, RefreshCw, Laptop, Smartphone } from 'lucide-react';
import api, { ADMIN_TOKEN_KEY } from '../utils/axios';

interface AuthorizedDeviceItem {
  id: string;
  label: string;
  platform: 'windows-pc' | 'android-phone';
  hardwareSummary: string;
  certCn: string;
  fingerprintShort: string;
  configured: boolean;
  isCurrentSession: boolean;
}

export function SystemSecurity() {
  const [totpEnabled, setTotpEnabled] = useState(false);
  const [accountName, setAccountName] = useState('');
  const [boundAccount, setBoundAccount] = useState('');
  const [setupSecret, setSetupSecret] = useState('');
  const [setupUri, setSetupUri] = useState('');
  const [qrDataUrl, setQrDataUrl] = useState('');
  const [copied, setCopied] = useState(false);
  const [initLoading, setInitLoading] = useState(false);
  const [verifyCode, setVerifyCode] = useState('');

  const [oldPassword, setOldPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [loading, setLoading] = useState(false);

  const [deviceLockEnforced, setDeviceLockEnforced] = useState<boolean>(false);
  const [authorizedDevices, setAuthorizedDevices] = useState<AuthorizedDeviceItem[]>([]);

  useEffect(() => {
    api.get('/admin/me').then((r) => {
      setTotpEnabled(Boolean(r.data.data?.totpEnabled));
    }).catch(() => {});
    api.get('/admin/security/authorized-devices').then((r) => {
      setDeviceLockEnforced(Boolean(r.data.data?.enforced));
      setAuthorizedDevices(Array.isArray(r.data.data?.devices) ? r.data.data.devices : []);
    }).catch(() => {});
  }, []);

  const handleInitTotp = async () => {
    setInitLoading(true);
    try {
      const payload = accountName.trim() ? { accountName: accountName.trim() } : {};
      const res = await api.post('/admin/security/totp/setup', payload);
      const { secret, otpauthUri, accountName: resolvedAccount } = res.data.data as {
        secret: string;
        otpauthUri: string;
        accountName?: string;
      };
      const dataUrl = await QRCode.toDataURL(otpauthUri, {
        width: 220,
        margin: 2,
        errorCorrectionLevel: 'M',
        color: { dark: '#111827', light: '#FFFFFF' },
      });
      setSetupSecret(secret);
      setSetupUri(otpauthUri);
      setBoundAccount(resolvedAccount || accountName.trim() || 'qy_admin');
      setQrDataUrl(dataUrl);
      setCopied(false);
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '初始化失败');
    } finally {
      setInitLoading(false);
    }
  };

  const handleResetSetup = () => {
    setSetupSecret('');
    setSetupUri('');
    setBoundAccount('');
    setQrDataUrl('');
    setVerifyCode('');
    setCopied(false);
  };

  const handleCopySecret = async () => {
    if (!setupSecret) return;
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        await navigator.clipboard.writeText(setupSecret);
      } else {
        const ta = document.createElement('textarea');
        ta.value = setupSecret;
        ta.style.position = 'fixed';
        ta.style.opacity = '0';
        document.body.appendChild(ta);
        ta.select();
        document.execCommand('copy');
        document.body.removeChild(ta);
      }
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      alert('复制失败，请手动选中 Base32 密钥复制');
    }
  };

  const handleVerifyTotp = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const res = await api.post('/admin/security/totp/verify', { totp: verifyCode.trim() });
      if (res.data.data?.token) {
        localStorage.setItem(ADMIN_TOKEN_KEY, res.data.data.token);
      }
      setTotpEnabled(true);
      handleResetSetup();
      alert('RFC 6238 双因子动态口令已正式启用！下次登录将强校验 6 位动态码。');
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '动态口令核验失败');
    }
  };

  const handleChangePassword = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!/^(?=.*[A-Za-z])(?=.*\d)[\x21-\x7E]{8,64}$/.test(newPassword)) {
      alert('新密码须为 8-64 位且同时包含字母与数字');
      return;
    }
    setLoading(true);
    try {
      const res = await api.post('/admin/security/password', { oldPassword, newPassword });
      if (res.data.data?.token) {
        localStorage.setItem(ADMIN_TOKEN_KEY, res.data.data.token);
      }
      setOldPassword('');
      setNewPassword('');
      alert('管理员密码修改成功，旧会话已全部失效');
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '修改失败');
    } finally {
      setLoading(false);
    }
  };

  const handleForceLogoutAll = async () => {
    const okConfirm = window.confirm('危险操作：将立即递增全站所有 C 端用户的 tokenVersion 并断开全部活跃 WebSocket，确认执行？');
    if (!okConfirm) return;
    try {
      const res = await api.post('/admin/security/force-logout-all', { reason: '管理员控制台紧急全站会话吊销' });
      alert(res.data.message || '全站会话已强制吊销');
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '操作失败（仅 superadmin 可执行）');
    }
  };

  return (
    <div className="flex-col gap-4">
      {/* Authorized Hardware Device Whitelist (mTLS) */}
      <div className="md-card flex-col gap-3">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <ShieldCheck size={20} color="var(--g-blue)" />
            <h3 style={{ fontSize: 16 }}>清远运营台硬件设备白名单（mTLS 专属准入）</h3>
          </div>
          <span className={`md-pill ${deviceLockEnforced ? 'md-pill-green' : 'md-pill-yellow'}`}>
            {deviceLockEnforced ? '已开启 3 终端强制锁定' : '未启用强制锁定'}
          </span>
        </div>
        <p className="text-muted">
          网关 TLS 层与后端中间件双重强制校验客户端硬件证书指纹及终端型号。除下方 3 台授权硬件外，其余所有设备访问管理台均被直接阻断，仅限普通用户（个人/商家）身份访问。
        </p>
        <div className="md-grid md-grid-3" style={{ gap: 12 }}>
          {authorizedDevices.map((dev) => (
            <div
              key={dev.id}
              style={{
                border: dev.isCurrentSession ? '1.5px solid var(--g-blue)' : '1px solid var(--border-color)',
                borderRadius: 12,
                padding: 12,
                background: dev.isCurrentSession ? 'rgba(26, 115, 232, 0.05)' : 'var(--bg-color)',
              }}
            >
              <div className="flex items-center justify-between gap-2" style={{ marginBottom: 6 }}>
                <div className="flex items-center gap-2" style={{ fontWeight: 600, fontSize: 14 }}>
                  {dev.platform === 'windows-pc' ? <Laptop size={16} color="var(--g-blue)" /> : <Smartphone size={16} color="var(--g-blue)" />}
                  <span>{dev.label}</span>
                </div>
                {dev.isCurrentSession && <span className="md-pill md-pill-green">当前会话终端</span>}
              </div>
              <div className="text-muted" style={{ fontSize: 12, lineHeight: 1.5 }}>
                {dev.hardwareSummary}
              </div>
              <div className="text-muted font-mono" style={{ fontSize: 11, marginTop: 6 }}>
                CN: {dev.certCn} · 指纹: {dev.fingerprintShort}
              </div>
            </div>
          ))}
        </div>
      </div>

      <div className="md-grid md-grid-2">
      {/* Real RFC 6238 TOTP Setup */}
      <div className="md-card flex-col gap-4">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <KeyRound size={20} color="var(--g-blue)" />
            <h3 style={{ fontSize: 16 }}>双因子认证（RFC 6238 TOTP）</h3>
          </div>
          <span className={`md-pill ${totpEnabled ? 'md-pill-green' : 'md-pill-yellow'}`}>
            {totpEnabled ? '已启用强校验' : '未启用'}
          </span>
        </div>

        <p className="text-muted">
          绑定 Google / Microsoft Authenticator 后，管理员登录必须提交服务端实时核验的 6 位动态口令。二维码由浏览器本地离线生成，密钥绝不经过第三方服务。
        </p>

        {!setupSecret ? (
          <div className="flex-col gap-3">
            <div className="flex-col gap-1">
              <label className="text-muted" style={{ fontSize: 12, fontWeight: 600 }}>
                验证器显示账号（可选）
              </label>
              <input
                type="text"
                className="md-input"
                maxLength={100}
                placeholder="验证器显示账号（可选，例如 xl246122@gmail.com，留空默认当前管理员名）"
                value={accountName}
                onChange={(e) => setAccountName(e.target.value)}
              />
            </div>
            <button className="md-btn md-btn-primary" disabled={initLoading} onClick={handleInitTotp}>
              <ShieldCheck size={15} />
              {initLoading ? '正在生成二维码...' : totpEnabled ? '重新轮换 TOTP 密钥' : '生成 TOTP 绑定二维码'}
            </button>
          </div>
        ) : (
          <form onSubmit={handleVerifyTotp} className="flex-col gap-3">
            {qrDataUrl && (
              <div
                className="flex-col items-center gap-2"
                style={{
                  border: '1px solid var(--border-color)',
                  borderRadius: 12,
                  padding: 16,
                  background: '#FFFFFF',
                  textAlign: 'center',
                }}
              >
                <img
                  src={qrDataUrl}
                  alt="Google Authenticator 绑定二维码"
                  width={220}
                  height={220}
                  style={{ display: 'block', borderRadius: 6 }}
                />
                <div style={{ fontSize: 13, fontWeight: 600, color: '#111827' }}>
                  清远同城管理台 · {boundAccount}
                </div>
                <div className="text-muted" style={{ fontSize: 12, lineHeight: 1.5 }}>
                  1. 打开 Google Authenticator → 2. 点击右下角「+」扫描二维码 → 3. 在下方输入 6 位动态数字完成绑定
                </div>
              </div>
            )}

            <div style={{ background: 'var(--bg-color)', padding: 12, borderRadius: 10 }}>
              <div className="flex items-center justify-between gap-2">
                <span className="text-muted" style={{ fontSize: 12 }}>
                  无法扫码？手动录入 Base32 密钥：
                </span>
                <button
                  type="button"
                  className="md-btn md-btn-outline md-btn-sm"
                  onClick={handleCopySecret}
                >
                  {copied ? <Check size={13} /> : <Copy size={13} />}
                  {copied ? '已复制' : '复制密钥'}
                </button>
              </div>
              <div className="font-mono" style={{ fontWeight: 700, fontSize: 15, marginTop: 6, letterSpacing: '0.06em', wordBreak: 'break-all' }}>
                {setupSecret}
              </div>
              <div className="text-muted font-mono" style={{ fontSize: 11, marginTop: 6, wordBreak: 'break-all' }}>
                {setupUri}
              </div>
            </div>

            <input
              className="md-input font-mono"
              inputMode="numeric"
              maxLength={6}
              placeholder="输入验证器显示的 6 位动态数字"
              value={verifyCode}
              onChange={(e) => setVerifyCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
              required
            />
            <div className="flex gap-2">
              <button type="submit" className="md-btn md-btn-success" style={{ flex: 1 }}>
                核验并正式启用 TOTP
              </button>
              <button type="button" className="md-btn md-btn-outline" onClick={handleResetSetup}>
                <RefreshCw size={14} /> 取消 / 重置
              </button>
            </div>
          </form>
        )}
      </div>

      {/* Password & Emergency Circuit Breaker */}
      <div className="flex-col gap-4">
        <div className="md-card flex-col gap-3">
          <div className="flex items-center gap-2">
            <Lock size={18} color="var(--g-blue)" />
            <h3 style={{ fontSize: 16 }}>修改管理员登录密码</h3>
          </div>
          <form onSubmit={handleChangePassword} className="flex-col gap-3">
            <input type="password" className="md-input" placeholder="当前密码" value={oldPassword} onChange={(e) => setOldPassword(e.target.value)} required />
            <input type="password" className="md-input" placeholder="新密码（8-64 位，含字母与数字）" value={newPassword} onChange={(e) => setNewPassword(e.target.value)} required />
            <button type="submit" disabled={loading} className="md-btn md-btn-primary">
              {loading ? '提交中...' : '更新密码并踢出其他会话'}
            </button>
          </form>
        </div>

        <div className="md-card flex-col gap-3" style={{ borderColor: '#F5C2C0' }}>
          <div className="flex items-center gap-2">
            <LogOut size={18} color="var(--g-red)" />
            <h3 style={{ fontSize: 16, color: 'var(--g-red)' }}>紧急全站会话熔断（真吊销 JWT）</h3>
          </div>
          <p className="text-muted">
            仅限 <code>superadmin</code> 执行：立即递增全库用户 <code>tokenVersion</code> 并断开全部活跃 WebSocket 连接。
          </p>
          <button className="md-btn md-btn-danger" onClick={handleForceLogoutAll}>
            立即执行全站强制下线
          </button>
        </div>
      </div>
      </div>
    </div>
  );
}
