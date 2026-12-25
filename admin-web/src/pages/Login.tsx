import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Lock, User, KeyRound, ShieldCheck } from 'lucide-react';
import api, { ADMIN_PROFILE_KEY, ADMIN_TOKEN_KEY } from '../utils/axios';

export default function Login() {
  const navigate = useNavigate();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [totp, setTotp] = useState('');
  const [requireTotp, setRequireTotp] = useState(false);
  const [errorMsg, setErrorMsg] = useState('');
  const [loading, setLoading] = useState(false);

  const handleLogin = async (e: React.FormEvent) => {
    e.preventDefault();
    setErrorMsg('');

    if (!username.trim() || !password) {
      setErrorMsg('请输入管理员账号与密码');
      return;
    }
    if (requireTotp && !/^\d{6}$/.test(totp.trim())) {
      setErrorMsg('请输入 6 位数字双因子动态口令');
      return;
    }

    setLoading(true);
    try {
      const payload = requireTotp
        ? { username: username.trim(), password, totp: totp.trim() }
        : { username: username.trim(), password };

      const res = await api.post('/admin/login', payload);
      const data = res.data?.data;

      if (data?.requireTotp) {
        setRequireTotp(true);
        setLoading(false);
        return;
      }

      if (!data?.token) {
        setErrorMsg('登录响应缺少有效令牌，请检查后端服务');
        setLoading(false);
        return;
      }

      localStorage.setItem(ADMIN_TOKEN_KEY, data.token);
      if (data.admin) {
        localStorage.setItem(ADMIN_PROFILE_KEY, JSON.stringify(data.admin));
      }
      navigate('/dashboard', { replace: true });
    } catch (err: unknown) {
      const axiosErr = err as { response?: { data?: { message?: string } } };
      setErrorMsg(axiosErr.response?.data?.message || '登录失败，请检查账号密码或动态口令');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="flex items-center justify-center min-h-screen" style={{ background: 'var(--bg-color)', padding: 16 }}>
      <div className="md-card flex-col" style={{ width: '100%', maxWidth: 420, padding: '40px 36px' }}>
        <div className="flex-col items-center mb-4" style={{ textAlign: 'center', gap: 10 }}>
          <div
            style={{
              width: 56,
              height: 56,
              borderRadius: 16,
              background: 'var(--g-blue-light)',
              color: 'var(--g-blue)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
            }}
          >
            <ShieldCheck size={28} />
          </div>
          <h1 style={{ fontSize: 22 }}>清远同城 · 商业管控台</h1>
          <p className="text-muted">V2.0 商业正式版 · 独立双轨鉴权与 TOTP 保护</p>
        </div>

        {errorMsg && (
          <div
            style={{
              background: 'var(--g-red-light)',
              color: 'var(--g-red)',
              padding: '10px 14px',
              borderRadius: 10,
              fontSize: 13,
              marginBottom: 16,
            }}
          >
            {errorMsg}
          </div>
        )}

        <form onSubmit={handleLogin} className="flex-col gap-4">
          {!requireTotp ? (
            <>
              <div className="flex-col gap-2">
                <label className="text-muted" style={{ fontWeight: 600 }}>管理员账号</label>
                <div className="flex items-center" style={{ position: 'relative' }}>
                  <User size={16} style={{ position: 'absolute', left: 12, color: 'var(--text-secondary)' }} />
                  <input
                    type="text"
                    className="md-input w-full"
                    style={{ paddingLeft: 38 }}
                    placeholder="请输入管理员用户名"
                    value={username}
                    onChange={(e) => setUsername(e.target.value)}
                    autoComplete="username"
                    required
                  />
                </div>
              </div>

              <div className="flex-col gap-2">
                <label className="text-muted" style={{ fontWeight: 600 }}>登录密码</label>
                <div className="flex items-center" style={{ position: 'relative' }}>
                  <Lock size={16} style={{ position: 'absolute', left: 12, color: 'var(--text-secondary)' }} />
                  <input
                    type="password"
                    className="md-input w-full"
                    style={{ paddingLeft: 38 }}
                    placeholder="请输入管理员密码"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    autoComplete="current-password"
                    required
                  />
                </div>
              </div>
            </>
          ) : (
            <div className="flex-col gap-2">
              <label className="text-muted" style={{ fontWeight: 600 }}>双因子动态口令（Authenticator 6 位数字）</label>
              <div className="flex items-center" style={{ position: 'relative' }}>
                <KeyRound size={16} style={{ position: 'absolute', left: 12, color: 'var(--text-secondary)' }} />
                <input
                  type="text"
                  inputMode="numeric"
                  maxLength={6}
                  className="md-input w-full font-mono"
                  style={{ paddingLeft: 38, letterSpacing: '0.35em', fontSize: 18 }}
                  placeholder="000000"
                  value={totp}
                  onChange={(e) => setTotp(e.target.value.replace(/\D/g, '').slice(0, 6))}
                  autoFocus
                  required
                />
              </div>
              <button
                type="button"
                className="md-btn md-btn-outline md-btn-sm mt-3"
                onClick={() => {
                  setRequireTotp(false);
                  setTotp('');
                }}
              >
                返回修改账号密码
              </button>
            </div>
          )}

          <button type="submit" disabled={loading} className="md-btn md-btn-primary w-full" style={{ padding: '11px 16px', fontSize: 14 }}>
            {loading ? '正在安全校验...' : requireTotp ? '核验动态口令并进入' : '安全登录'}
          </button>
        </form>
      </div>
    </div>
  );
}
