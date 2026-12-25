import { useEffect, useState } from 'react';
import { Search, Coins, Ban, CheckCircle } from 'lucide-react';
import api from '../utils/axios';

interface UserRow {
  id: string;
  phone: string;
  nickname: string;
  role: string;
  status: string;
  membershipTier: string;
  membershipUntil: string | null;
  realNameStatus: string;
  idCardMasked: string | null;
  freeQuota: number;
  paidQuota: number;
  createdAt: string;
  wallet?: { coinBalance: number; totalRechargedCents: number } | null;
}

export default function UserManagement() {
  const [query, setQuery] = useState('');
  const [debouncedQ, setDebouncedQ] = useState('');
  const [page, setPage] = useState(1);
  const [total, setTotal] = useState(0);
  const [users, setUsers] = useState<UserRow[]>([]);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    const t = setTimeout(() => {
      setDebouncedQ(query);
      setPage(1);
    }, 350);
    return () => clearTimeout(t);
  }, [query]);

  const load = async () => {
    setLoading(true);
    try {
      const res = await api.get('/admin/users', {
        params: { q: debouncedQ.trim() || undefined, page, pageSize: 20 },
      });
      setUsers(res.data.data?.items ?? []);
      setTotal(res.data.data?.total ?? 0);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, [debouncedQ, page]);

  const handleStatus = async (u: UserRow, nextStatus: 'active' | 'muted' | 'banned') => {
    const reason =
      nextStatus === 'active'
        ? '解除限制'
        : window.prompt(`确认将【${u.nickname}】设为 ${nextStatus}？请输入原因：`, '违反清远同城社区规范');
    if (reason === null) return;
    try {
      await api.put(`/admin/users/${u.id}/status`, { status: nextStatus, reason });
      alert('用户状态已实时生效（若封禁已同步断开其全部在线会话并下架帖子）');
      load();
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '操作失败');
    }
  };

  const handleAdjustCoins = async (u: UserRow) => {
    const deltaStr = window.prompt(`请输入【${u.nickname}】的清远币（PC）增减整数（正数发放，负数扣除）：`, '100');
    if (!deltaStr) return;
    const deltaCoins = Number(deltaStr);
    if (!Number.isInteger(deltaCoins) || deltaCoins === 0) {
      alert('请输入非零整数');
      return;
    }
    const reason = window.prompt('请输入审计调账原因（必填，记入不可篡改财务日志）：', '人工客服补偿/核销');
    if (!reason || reason.trim().length < 2) return;
    try {
      await api.put(`/admin/users/${u.id}/coins`, { deltaCoins, reason: reason.trim() });
      alert('调账成功并已记入审计日志');
      load();
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '调账失败');
    }
  };

  const handleQuota = async (u: UserRow) => {
    const paidStr = window.prompt(`设置【${u.nickname}】的永久付费发帖加量包数量（非负整数）：`, String(u.paidQuota));
    if (paidStr === null) return;
    const paidQuota = Number(paidStr);
    if (!Number.isInteger(paidQuota) || paidQuota < 0) {
      alert('配额必须是非负整数');
      return;
    }
    try {
      await api.put(`/admin/users/${u.id}/quota`, { paidQuota });
      load();
    } catch (err: unknown) {
      alert((err as { response?: { data?: { message?: string } } }).response?.data?.message || '更新失败');
    }
  };

  return (
    <div className="md-card">
      <div className="flex items-center justify-between flex-wrap gap-3 mb-4">
        <div className="flex items-center gap-2">
          <Search size={16} color="var(--text-secondary)" />
          <input
            className="md-input"
            style={{ width: 280 }}
            placeholder="搜索用户昵称或手机号（自动防抖）"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
          />
        </div>
        <span className="text-muted">共 {total} 位有效用户</span>
      </div>

      <div className="md-table-wrap">
        <table className="md-table">
          <thead>
            <tr>
              <th>用户 / 手机号</th>
              <th>身份与实名</th>
              <th>会员与有效期</th>
              <th>清远币 / 加量配额</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            {loading ? (
              <tr><td colSpan={6} className="text-muted">加载中...</td></tr>
            ) : users.length === 0 ? (
              <tr><td colSpan={6} className="text-muted">暂无用户</td></tr>
            ) : (
              users.map((u) => (
                <tr key={u.id}>
                  <td>
                    <div><strong>{u.nickname}</strong></div>
                    <div className="text-muted font-mono" style={{ fontSize: 12 }}>{u.phone}</div>
                  </td>
                  <td>
                    <span className="md-pill md-pill-blue">{u.role}</span>{' '}
                    <span className={`md-pill ${u.realNameStatus === 'verified' ? 'md-pill-green' : 'md-pill-gray'}`}>
                      实名: {u.realNameStatus}
                    </span>
                  </td>
                  <td>
                    <div><strong>{u.membershipTier}</strong></div>
                    <div className="text-muted" style={{ fontSize: 12 }}>
                      {u.membershipUntil ? `至 ${u.membershipUntil.slice(0, 10)}` : '-'}
                    </div>
                  </td>
                  <td>
                    <div>{u.wallet?.coinBalance ?? 0} PC</div>
                    <div className="text-muted" style={{ fontSize: 12 }}>加量额度：{u.paidQuota}</div>
                  </td>
                  <td>
                    <span className={`md-pill ${u.status === 'active' ? 'md-pill-green' : u.status === 'muted' ? 'md-pill-yellow' : 'md-pill-red'}`}>
                      {u.status}
                    </span>
                  </td>
                  <td>
                    <div className="flex gap-2 flex-wrap">
                      <button className="md-btn md-btn-tonal md-btn-sm" onClick={() => handleAdjustCoins(u)}>
                        <Coins size={13} /> 调清远币
                      </button>
                      <button className="md-btn md-btn-outline md-btn-sm" onClick={() => handleQuota(u)}>
                        配额
                      </button>
                      {u.status !== 'banned' ? (
                        <button className="md-btn md-btn-danger md-btn-sm" onClick={() => handleStatus(u, 'banned')}>
                          <Ban size={13} /> 封禁
                        </button>
                      ) : (
                        <button className="md-btn md-btn-success md-btn-sm" onClick={() => handleStatus(u, 'active')}>
                          <CheckCircle size={13} /> 解封
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

      <div className="flex items-center justify-between mt-4">
        <span className="text-muted">第 {page} 页</span>
        <div className="flex gap-2">
          <button className="md-btn md-btn-outline md-btn-sm" disabled={page <= 1} onClick={() => setPage((p) => p - 1)}>上一页</button>
          <button className="md-btn md-btn-outline md-btn-sm" disabled={page * 20 >= total} onClick={() => setPage((p) => p + 1)}>下一页</button>
        </div>
      </div>
    </div>
  );
}
